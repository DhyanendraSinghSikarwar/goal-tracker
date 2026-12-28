package app.goaltracker.planner

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.goaltracker.core.Accent
import app.goaltracker.core.AppState
import app.goaltracker.core.Planner
import app.goaltracker.core.StateJson
import app.goaltracker.core.Theme
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.Executors

/** One screen of the app. [build] is called again after every change, so it must only read the state. */
abstract class Screen(app: MainActivity) {
    /** Android makes a new activity when, say, the text size changes. The screens move over to it. */
    var app: MainActivity = app
        internal set
    val ui: Ui get() = app.ui
    val state: AppState get() = app.state
    val planner: Planner get() = app.planner
    val today: LocalDate get() = planner.today

    abstract fun build(): View

    /** Name of the tab this screen belongs to, or null for a screen without tabs. */
    open val tab: Icon? = null
}

/** The only activity. It holds a stack of screens, one sheet at a time, and an undo bar. */
class MainActivity : Activity() {
    lateinit var ui: Ui
        private set
    private lateinit var root: FrameLayout
    private lateinit var page: FrameLayout
    private val stack = ArrayDeque<Screen>()
    private var sheet: View? = null
    private var undoBar: View? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val ui2 = Handler(Looper.getMainLooper())
    private var cache: Planner? = null

    val state: AppState get() = Store.get(this)

    val planner: Planner
        get() {
            val s = state
            val today = LocalDate.now()
            cache?.let { if (it.state === s && it.today == today) return it }
            return Planner(s, today).also { cache = it }
        }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ui = Ui(this)
        useLook()
        page = FrameLayout(this)
        root = FrameLayout(this).apply { setBackgroundColor(Colors.PAPER); addView(page) }
        setContentView(root)
        // Since Android 15 an app draws under the bars and the keyboard. Before that these are zero.
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener { v, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsets.CONSUMED
        }
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        @Suppress("DEPRECATION", "UNCHECKED_CAST") val kept = lastNonConfigurationInstance as? List<Screen>
        when {
            kept != null -> { kept.forEach { it.app = this }; stack.addAll(kept); refresh(true) }
            state.setUp -> reset(TodayScreen(this))
            saved == null && intent?.action != Intent.ACTION_SEND && GuideScreen.wanted(this) -> reset(GuideScreen(this))
            else -> { reset(StartScreen(this)); if (state.plans.isNotEmpty()) show(HoursScreen(this, true)) }
        }
        // Android closed the app in the background. What was typed comes back.
        newVersionOf = saved?.getInt(VERSION_OF, 0)?.takeIf { it > 0 }
        if (kept == null) saved?.getString(TYPED)?.let { show(PasteScreen(this, it)) }
        Store.damaged?.let { toast("Your saved progress couldn’t be read. A copy of it was kept.") }
        if (saved == null) { Updater.news(this)?.let { Sheets.whatsNew(this, it) }; handle(intent) }
    }

    @Deprecated("Deprecated in Java") override fun onRetainNonConfigurationInstance(): Any = stack.toList()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        newVersionOf?.let { out.putInt(VERSION_OF, it) }
        // Android refuses to keep much more than this.
        (current as? PasteScreen)?.text?.takeIf { it.isNotBlank() && it.length < 200_000 }?.let { out.putString(TYPED, it) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    override fun onResume() {
        super.onResume()
        // The day may have changed, or a notification button may have been used.
        if (stack.isNotEmpty() && sheet == null) refresh()
        if (state.setUp) worker.execute { Alarms.reschedule(applicationContext, Store.get(applicationContext)) }
        Updater.watcher = { if (sheet == null && (current is UpdateScreen || current is TodayScreen || current is YouScreen || current is MoreScreen)) refresh() }
        // Also after coming back from Android's switch for it, and when a phone has dropped the alarm.
        if (PhoneUse.wanted(this)) worker.execute { PhoneUse.look(applicationContext) }
        Updater.schedule(this)
        if (state.setUp) Updater.look(this, opened = true)
    }

    override fun onPause() { Updater.watcher = null; super.onPause() }

    override fun onStop() { AutoBackup.save(this, state); NextWidget.refresh(this); super.onStop() }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    private fun handle(i: Intent) {
        if (i.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION") val file = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            val text = i.getStringExtra(Intent.EXTRA_TEXT)
            if (file != null) openPlan(file) else if (text != null) show(PasteScreen(this, text))
            return
        }
        val where = i.getStringExtra("open") ?: return
        if (!state.setUp) return
        i.removeExtra("open")
        reset(TodayScreen(this))
        when {
            where == "review" -> show(ReviewScreen(this))
            where == "evening" -> show(EveningScreen(this))
            where == "use" -> show(PhoneUseScreen(this))
            where == "update" -> { Alarms.showUpdate(this, null); show(UpdateScreen(this)) }
            where.startsWith("session:") -> near(where.removePrefix("session:"))?.let { Sheets.session(this, it) }
            where.startsWith("timer:") -> near(where.removePrefix("timer:"))?.let { if (it.status == null) { Focus.start(this, it); show(FocusScreen(this, it.slot)) } }
            where.startsWith("goal:") -> where.removePrefix("goal:").toIntOrNull()?.takeIf { state.goal(it) != null }?.let { show(GoalScreen(this, it)) }
        }
    }

    /** The session with this place, from yesterday up to a week ahead. */
    private fun near(slot: String) = (-1L..7L).firstNotNullOfOrNull { n -> planner.sessionsOn(planner.today.plusDays(n)).firstOrNull { it.slot == slot } }

    // ---- the look ----

    private var lookNow: Any? = null

    /** Takes the theme, the accent and the text size from the settings. True when something changed. */
    private fun useLook(): Boolean {
        val l = state.look
        val p = lookOf(this, l)
        val key = Triple(p.dark, p.accent to p.vivid, l.text)
        if (key == lookNow) return false
        lookNow = key
        Colors.use(p)
        ui.textScale = l.text.scale
        @Suppress("DEPRECATION") run { window.statusBarColor = Colors.PAPER; window.navigationBarColor = Colors.PAPER }
        // Dark signs on a light bar. The signs at the bottom can only change since Android 8.1's theme, and by hand since 8.0.
        val signs = if (p.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        @Suppress("DEPRECATION") run { window.decorView.systemUiVisibility = signs }
        return true
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); if (stack.isNotEmpty() && state.look.theme == Theme.PHONE) refresh() }

    // ---- moving between screens ----

    fun show(s: Screen) { closeSheet(); undoBar?.let { root.removeView(it) }; undoBar = null; stack.addLast(s); refresh(true) }

    fun reset(s: Screen) { closeSheet(); stack.clear(); stack.addLast(s); refresh(true) }

    /** Back to a screen of this kind that is open already, or a new one on top of today. */
    inline fun <reified T : Screen> backTo() = backTo { it is T }
    fun backTo(kind: (Screen) -> Boolean) { closeSheet(); while (stack.size > 1 && !kind(stack.last())) stack.removeLast(); if (!kind(stack.last())) stack.addLast(CardsScreen(this)); refresh(true) }

    fun back() {
        if (sheet != null) { closeSheet(); return }
        if (stack.size > 1) { stack.removeLast(); refresh(true) } else if (stack.last() !is TodayScreen && state.setUp) reset(TodayScreen(this)) else finish()
    }

    @Deprecated("Deprecated in Java") override fun onBackPressed() = back()

    val current: Screen get() = stack.last()

    /** Draws the current screen again. Keeps the scroll position unless the screen is new. */
    fun refresh(fresh: Boolean = false) {
        if (useLook()) root.setBackgroundColor(Colors.PAPER)
        val old = if (fresh) null else scroller(page)
        val y = old?.scrollY ?: 0
        val s = stack.last()
        page.removeAllViews()
        page.addView(if (s.tab == null) s.build() else ui.run {
            LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(s.build(), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)); addView(line()); addView(tabs(s.tab!!))
            }
        })
        if (y > 0) scroller(page)?.let { sc -> sc.post { sc.scrollTo(0, y) } }
        if (fresh) hideKeyboard()
    }

    private fun scroller(v: View): android.widget.ScrollView? = when (v) {
        is android.widget.ScrollView -> v
        is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { scroller(v.getChildAt(it)) }
        else -> null
    }

    private fun tabs(on: Icon): View = LinearLayout(this).apply {
        for ((icon, label, make) in listOf<Triple<Icon, String, () -> Screen>>(
            Triple(Icon.TODAY, "Today") { TodayScreen(this@MainActivity) }, Triple(Icon.WEEK, "Week") { WeekScreen(this@MainActivity) },
            Triple(Icon.GOALS, "Goals") { GoalsScreen(this@MainActivity) }, Triple(Icon.YOU, "You") { YouScreen(this@MainActivity) },
        )) {
            val sel = icon == on
            val mark = FrameLayout(this@MainActivity).apply {
                if (sel) background = ui.shape(Colors.ACCENT, 10)
                addView(ui.icon(icon, if (sel) Colors.INK else Colors.MUTED), FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER))
            }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(mark, LinearLayout.LayoutParams(ui.dp(44), ui.dp(32)))
                addView(ui.text(label, 13f, if (sel) Weight.HEAVY else Weight.SEMI, if (sel) Colors.INK else Colors.MUTED, center = true))
                isSelected = sel
                ui.run { tap(label) { reset(make()) } }
            }, LinearLayout.LayoutParams(0, ui.dp(66), 1f))
        }
    }

    // ---- sheets ----

    fun openSheet(content: View) {
        closeSheet()
        hideKeyboard()
        val dim = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); setOnClickListener { closeSheet() } }
        val card = ui.scroll(content).apply { isFillViewport = false; background = ui.shape(Colors.PAPER, 26, if (Colors.palette.dark) Colors.LINE else null, 1); clipToOutline = true; isClickable = true }
        dim.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { topMargin = ui.dp(48); setMargins(ui.dp(8), ui.dp(48), ui.dp(8), ui.dp(8)) })
        sheet = dim
        root.addView(dim)
    }

    fun closeSheet() { sheet?.let { root.removeView(it) }; sheet = null }

    val sheetOpen: Boolean get() = sheet != null

    // ---- changes ----

    /** Saves a change and offers to take it back. */
    fun change(done: String?, action: (AppState) -> AppState) {
        val before = state
        val after = Store.update(this, action)
        closeSheet()
        refresh()
        if (done != null && after != before) undo(done, before)
    }

    private fun undo(message: String, before: AppState) {
        undoBar?.let { root.removeView(it) }
        val bar = ui.run {
            row(text(message, 15f, Weight.SEMI, Colors.ON_INK).grow(), text("Undo", 15f, Weight.BOLD, Colors.ACCENT).apply { gravity = Gravity.CENTER; minHeight = dp(44); minWidth = dp(56) }.tap("Undo") {
                Store.set(this@MainActivity, before); undoBar?.let { root.removeView(it) }; undoBar = null; refresh()
            }).box(Colors.INK, 16).pad(16, 4)
        }
        undoBar = bar
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(ui.dp(12), 0, ui.dp(12), ui.dp(if (current.tab == null) 16 else 78)) })
        ui2.postDelayed({ if (undoBar === bar) { root.removeView(bar); undoBar = null } }, 8000)
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    /** Runs slow work away from the screen, then hands over the result. Nothing happens if the screen is gone. */
    fun <T> background(work: () -> T, done: (Result<T>) -> Unit) {
        worker.execute { val r = runCatching(work); ui2.post { if (!isDestroyed || isChangingConfigurations) done(r) } }
    }

    /** Opens a page in the browser, or in the app that belongs to it. */
    /** False when no app could open it. */
    fun openWeb(url: String): Boolean {
        val u = Uri.parse(url)
        if (u.scheme != "https" && u.scheme != "http") return false
        return try { startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); true } catch (_: ActivityNotFoundException) { toast("This phone has no app that opens web pages."); false }
    }

    fun hideKeyboard() { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0) }

    fun copy(label: String, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        toast("$label copied")
    }

    fun share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    fun asset(name: String): String = Files.text(this, name)

    // ---- files ----

    /** Text on its way to a file. It waits on disk, because Android may close the app while a place is chosen. */
    private val toSave get() = java.io.File(cacheDir, "to-save")

    /** The plan that the next picked file is a new version of. */
    private var newVersionOf: Int? = null

    fun saveBackup() = saveFile("goal-tracker-backup-${LocalDate.now()}.json", "application/json", StateJson.write(state))

    fun openAppSettings() = try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: ActivityNotFoundException) { toast("Open your phone’s settings, then Apps, then Goal Tracker.") }

    fun pickPlan(of: Int? = null) { newVersionOf = of; pickFile() }
    private fun pickFile() = start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_PLAN)
    fun pickCards() = start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_CARDS)
    fun pickBackup() = start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_BACKUP)

    fun pickPicture() = start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PICTURE)

    /** A folder for the automatic backup. Documents is offered first, because Android refuses some others. */
    fun pickFolder() = start(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments"))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_FOLDER)

    fun saveFile(name: String, type: String, text: String) {
        toSave.writeText(text)
        start(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE, name), SAVE)
    }

    private fun start(i: Intent, code: Int) = try { startActivityForResult(i, code) } catch (_: ActivityNotFoundException) { toast("This phone has no app for choosing files.") }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        when (code) {
            PICK_PLAN -> openPlan(uri, newVersionOf)
            PICK_CARDS -> background({ nameOf(uri) to readText(uri) }) { r -> r.onSuccess { (name, text) -> show(CardsCheckScreen(this, name, text)) }.onFailure { toast(it.message ?: "Couldn’t read this file.") } }
            PICK_BACKUP -> background({ readText(uri) }) { r -> r.onSuccess { PlansScreen.restore(this, it) }.onFailure { toast(it.message ?: "Couldn’t read this file.") } }
            PICK_PICTURE -> background({ Pictures.load(this, uri) }) { r -> r.onSuccess { (current as? ProfileScreen)?.picture(it) }.onFailure { toast("Couldn’t open this picture.") } }
            PICK_FOLDER -> AutoBackup.use(this, uri) { ok -> if (!isDestroyed) { closeSheet(); refresh(); toast(if (ok) "Backup saved in ${AutoBackup.folderName(this)}" else "Couldn’t save there. Choose another folder.") } }
            SAVE -> background({ val text = toSave.readBytes(); contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text) }; toSave.delete() }) { r -> toast(if (r.isSuccess) "Saved" else "Couldn’t save the file.") }
        }
    }

    private fun openPlan(uri: Uri, of: Int? = null) = background({ nameOf(uri) to readText(uri) }) { r ->
        r.onSuccess { (name, text) -> CheckScreen.open(this, Draft.file(this, name, text, of)) }.onFailure { toast(it.message ?: "Couldn’t read this file.") }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "plan.md"

    private fun readText(uri: Uri): String {
        val bytes = contentResolver.openInputStream(uri)?.use { s -> s.readBytes() } ?: throw IllegalStateException("Couldn’t read this file.")
        if (bytes.size > 2_000_000) throw IllegalStateException("This file is too big for a plan.")
        if (bytes.any { it == 0.toByte() }) throw IllegalStateException("This isn’t a text file. Choose a file that ends in .md or .txt.")
        return bytes.decodeToString()
    }

    // ---- permissions ----

    enum class AlertTrouble { NOTIFICATIONS, EXACT }

    fun alertTrouble(): AlertTrouble? = when {
        !getSystemService(NotificationManager::class.java).areNotificationsEnabled() -> AlertTrouble.NOTIFICATIONS
        !Alarms.exactAllowed(this) -> AlertTrouble.EXACT
        else -> null
    }

    /** Android itself keeps the sound and vibration of each kind of alert. */
    fun openSounds() = startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    fun askForAlerts() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    fun fixAlerts() {
        when (alertTrouble()) {
            AlertTrouble.NOTIFICATIONS -> startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            AlertTrouble.EXACT -> if (Build.VERSION.SDK_INT >= 31) startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            null -> Unit
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) { refresh() }

    fun version(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

    fun nowMinutes(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

    companion object {
        private const val PICK_PLAN = 1
        private const val PICK_BACKUP = 2
        private const val SAVE = 3
        private const val PICK_FOLDER = 4
        private const val PICK_PICTURE = 5
        private const val PICK_CARDS = 6
        private const val TYPED = "typed"
        private const val VERSION_OF = "version-of"
    }
}
