package app.goaltracker.planner

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.goaltracker.core.Release
import app.goaltracker.core.Updates
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Finds, downloads and installs new versions of the app. It only sends GET, and nothing about the
 * person or their plans. A file is installed when its size, its checksum, its name, its version and its
 * signing key are all right, and Android itself asks before it installs.
 */
object Updater {
    /** Where an update stands. The screens draw it. */
    sealed class Step {
        data object Idle : Step()
        data object Checking : Step()
        data object Latest : Step()
        class Loading(val release: Release, val percent: Int) : Step()
        /** Android hasn't been told yet that this app may install its own updates. */
        class NeedsPermission(val release: Release) : Step()
        class Asking(val release: Release) : Step()
        class Failed(val message: String) : Step()
    }

    class Failure(message: String) : IOException(message)

    /** An answer from the server. [size] is -1 when it doesn't say. */
    class Answer(val size: Long, val body: InputStream)

    var step: Step = Step.Idle
        private set

    /** Called on the main thread after every change of [step]. Set only while the app is on screen. */
    var watcher: (() -> Unit)? = null

    private const val JOB = 7
    private const val PROTECT = "This phone stopped the update. That can be Google Play Protect, which doesn’t know apps from outside the Play Store, or a security setting. Your app stays as it was and goes on working."
    @Volatile private var cancelled = false
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Tests put their own in place of these.
    internal var run: (() -> Unit) -> Unit = { worker.execute(it) }
    internal var open: (Context, String) -> Answer = ::get
    internal var problem: (Context, File, Release) -> String? = ::problemWith
    internal var handOver: (Context, File) -> Unit = ::startInstaller

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private fun folder(c: Context) = Updates.folder(Files.text(c, "updates.txt"))
    private fun set(s: Step) { main.post { step = s; watcher?.invoke() } }

    fun installed(c: Context): Int = code(c.packageManager.getPackageInfo(c.packageName, 0))
    private fun code(p: PackageInfo): Int = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode.toInt() else @Suppress("DEPRECATION") p.versionCode

    /** False in a copy that has no address for updates. */
    fun available(c: Context): Boolean = folder(c) != null

    fun automatic(c: Context): Boolean = prefs(c).getBoolean("auto", true)
    fun automatic(c: Context, on: Boolean) { prefs(c).edit().putBoolean("auto", on).commit(); schedule(c) }

    /** The versions from the last check, newest first. */
    fun known(c: Context): List<Release> = prefs(c).getString("list", null)?.let { runCatching { Updates.parse(it) }.getOrNull() }.orEmpty()

    /** The version to offer, or null. A skipped one comes back when a newer one is out, or when [skippedToo]. */
    fun pending(c: Context, skippedToo: Boolean = false): Release? = Updates.offer(known(c), installed(c), Build.VERSION.SDK_INT, if (skippedToo) 0 else prefs(c).getInt("skip", 0))

    fun skip(c: Context, r: Release) { prefs(c).edit().putInt("skip", r.code).apply(); Alarms.showUpdate(c, null) }

    /** Android starts the daily look, also when the app is closed, and only with a connection. */
    fun schedule(c: Context) {
        val jobs = c.getSystemService(JobScheduler::class.java) ?: return
        if (!available(c) || !automatic(c)) { jobs.cancel(JOB); return }
        if (jobs.getPendingJob(JOB) == null) jobs.schedule(JobInfo.Builder(JOB, ComponentName(c, UpdateJob::class.java)).setPeriodic(24 * 60 * 60 * 1000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    /** The quiet look, once a day, and when the app is opened. It says nothing when it fails. */
    fun look(c: Context, opened: Boolean, done: () -> Unit = {}) {
        if (available(c) && automatic(c) && step !is Step.Loading && Updates.due(prefs(c).getLong("last", 0), System.currentTimeMillis(), opened)) check(c, quiet = true, done) else done()
    }

    fun check(context: Context, quiet: Boolean = false, done: () -> Unit = {}) {
        val c = context.applicationContext
        val from = folder(c)
        if (from == null || step is Step.Loading || step === Step.Checking) { done(); return }
        if (!quiet) { step = Step.Checking; watcher?.invoke() }
        run {
            try {
                val text = open(c, from + Updates.LIST).body.use { it.readBytes().decodeToString() }
                Updates.parse(text)
                prefs(c).edit().putString("list", text).putLong("last", System.currentTimeMillis()).apply()
                // One notification for each version. Someone who looked by hand has seen it already. While Android
                // shows no notifications of this app, the version stays untold, and the next look tries again.
                val r = pending(c)
                if (r != null && prefs(c).getInt("told", 0) != r.code && (!quiet || Alarms.showUpdate(c, r))) prefs(c).edit().putInt("told", r.code).commit()
                if (!quiet) set(if (pending(c, true) == null) Step.Latest else Step.Idle) else main.post { watcher?.invoke() }
            } catch (e: Exception) {
                if (!quiet) set(Step.Failed(e.message ?: "Couldn’t look for updates. Try again later."))
            } finally { main.post(done) }
        }
    }

    /** Downloads [r] when it isn't here yet, checks it, and hands it to Android. */
    fun install(context: Context, r: Release) {
        val c = context.applicationContext
        val from = folder(c) ?: return
        if (step is Step.Loading) return
        cancelled = false
        step = Step.Loading(r, 0)
        watcher?.invoke()
        run {
            try {
                val f = download(c, from, r)
                problem(c, f, r)?.let { f.delete(); throw Failure(it) }
                if (!mayInstall(c)) set(Step.NeedsPermission(r)) else { set(Step.Asking(r)); handOver(c, f) }
            } catch (e: Exception) {
                set(if (cancelled) Step.Idle else Step.Failed((e as? Failure)?.message ?: "The download stopped. Check your internet connection and try again."))
            }
        }
    }

    fun cancel() { cancelled = true }

    fun mayInstall(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()

    private fun dir(c: Context) = File(c.cacheDir, "updates")

    private fun download(c: Context, from: String, r: Release): File {
        val done = File(dir(c).apply { mkdirs() }, r.file)
        if (done.exists() && done.length() == r.size && sha(done) == r.sha256) return done
        dir(c).listFiles()?.forEach { it.delete() }
        if (dir(c).usableSpace < r.size * 3) throw Failure("There isn’t enough room on this phone for the update.")
        val part = File(dir(c), "download.part")
        open(c, from + r.file).body.use { s ->
            part.outputStream().use { out ->
                val buf = ByteArray(32_768)
                var got = 0L
                var shown = 0
                while (true) {
                    if (cancelled) { part.delete(); throw IOException("cancelled") }
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    got += n
                    if (got > r.size) break
                    val p = (got * 100 / r.size).toInt()
                    if (p >= shown + 4) { shown = p; set(Step.Loading(r, p)) }
                }
            }
        }
        if (part.length() != r.size || sha(part) != r.sha256) { part.delete(); throw Failure("The file didn’t arrive whole, so it wasn’t installed. Try again.") }
        if (!part.renameTo(done)) throw Failure("The file couldn’t be saved. Try again.")
        return done
    }

    private fun sha(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(32_768); while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /** Why this file must not be installed, or null when it is a newer copy of this app by the same maker. */
    @Suppress("DEPRECATION", "PackageManagerGetSignatures") // The newer call can't read a file on every Android version. All keys are compared.
    private fun problemWith(c: Context, f: File, r: Release): String? {
        val pm = c.packageManager
        val it = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES) ?: return "The file isn’t an app, so it wasn’t installed."
        val mine = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES)
        return when {
            it.packageName != c.packageName -> "The file is another app, so it wasn’t installed."
            code(it) != r.code || code(it) <= installed(c) -> "The file isn’t a newer version, so it wasn’t installed."
            it.signatures.isNullOrEmpty() || it.signatures!!.toSet() != mine.signatures!!.toSet() -> "The file isn’t signed with this app’s key, so it wasn’t installed."
            else -> null
        }
    }

    private fun startInstaller(c: Context, f: File) {
        val installer = c.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(c.packageName); setSize(f.length()) })
        installer.openSession(id).use { s ->
            s.openWrite("app", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            // Android adds its answer to this message, so it must be changeable. It goes to this app alone.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(c, id, Intent(c, InstallReceiver::class.java), flags).intentSender)
        }
    }

    /** What Android says about the install. */
    fun answer(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> set(Step.Idle)
            // Play Protect can stop an install. Android then says that the check failed, not that the person cancelled.
            PackageInstaller.STATUS_FAILURE_ABORTED -> if (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.contains("VERIFICATION") == true) set(Step.Failed(PROTECT)) else set(Step.Failed("The update wasn’t installed. Your app stays as it was, and you can try again at any time."))
            PackageInstaller.STATUS_FAILURE_STORAGE -> set(Step.Failed("There isn’t enough room on this phone for the update."))
            PackageInstaller.STATUS_FAILURE_BLOCKED -> set(Step.Failed(PROTECT))
            else -> set(Step.Failed("Android couldn’t install the update. Your app stays as it was."))
        }
    }

    /** What changed, once, when the app opens for the first time after an update. Old downloads go. */
    fun news(c: Context): Release? {
        val now = installed(c)
        val seen = prefs(c).getInt("seen", 0)
        if (seen == now) return null
        prefs(c).edit().putInt("seen", now).apply()
        dir(c).listFiles()?.forEach { it.delete() }
        Alarms.showUpdate(c, null)
        return if (seen in 1 until now) known(c).firstOrNull { it.code == now }?.takeIf { it.notes.isNotEmpty() } else null
    }

    private fun get(c: Context, url: String): Answer {
        if (!Updates.mayRead(url, c.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)) throw Failure("This address isn’t allowed, so nothing was downloaded.")
        val h = java.net.URI(url).toURL().openConnection() as HttpURLConnection
        try {
            h.connectTimeout = 15_000
            h.readTimeout = 20_000
            h.instanceFollowRedirects = false
            h.useCaches = false
            h.setRequestProperty("User-Agent", "GoalTracker")
            return when (val code = h.responseCode) {
                200 -> Answer(h.contentLengthLong, h.inputStream)
                404 -> throw Failure("No updates are published yet.")
                else -> throw Failure("GitHub answered with an error ($code). Try again later.")
            }
        } catch (e: Failure) { h.disconnect(); throw e } catch (_: IOException) { h.disconnect(); throw Failure("Couldn’t reach GitHub. Check your internet connection.") }
    }

    /** For tests only. */
    internal fun forget() { step = Step.Idle; watcher = null; cancelled = false; run = { worker.execute(it) }; open = ::get; problem = ::problemWith; handOver = ::startInstaller }
}

/** Looks for a new version once a day. */
class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Updater.look(this, opened = false) { jobFinished(p, false) }; return true }
    override fun onStopJob(p: JobParameters) = false
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.answer(context, intent)
}
