package app.goaltracker.planner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import app.goaltracker.core.AppState
import app.goaltracker.core.StateJson
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Saves plans and marks by itself in a folder the person chose: one file a day, the last seven days.
 * It writes when the app is left and something changed. The folder can be one that another app syncs.
 */
object AutoBackup {
    private const val KEEP = 7
    private val NAME = Regex("goal-tracker-\\d{4}-\\d{2}-\\d{2}\\.json")
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Tests put their own in place of these.
    internal var run: (() -> Unit) -> Unit = { worker.execute(it) }
    internal var write: (Context, Uri, String, String) -> Unit = ::writeFile

    private fun prefs(c: Context) = c.getSharedPreferences("backup", Context.MODE_PRIVATE)

    fun folder(c: Context): Uri? = prefs(c).getString("folder", null)?.let(Uri::parse)
    fun folderName(c: Context): String = folder(c)?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfterLast(':').ifEmpty { null } }.getOrNull() } ?: "your folder"
    fun savedOn(c: Context): LocalDate? = prefs(c).getString("saved", null)?.let(LocalDate::parse)
    fun failed(c: Context): Boolean = folder(c) != null && prefs(c).getBoolean("failed", false)

    /** Offered once, when there is progress to lose. */
    fun offer(c: Context, state: AppState): Boolean = folder(c) == null && state.marks.size >= 5 && !c.getSharedPreferences("backup-offer", Context.MODE_PRIVATE).getBoolean("no", false)
    fun noOffer(c: Context) = c.getSharedPreferences("backup-offer", Context.MODE_PRIVATE).edit().putBoolean("no", true).apply()

    fun use(c: Context, folder: Uri, done: (Boolean) -> Unit) {
        off(c)
        c.contentResolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs(c).edit().putString("folder", folder.toString()).commit()
        save(c, Store.get(c), done)
    }

    fun off(c: Context) {
        folder(c)?.let { runCatching { c.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        prefs(c).edit().clear().commit()
    }

    fun save(context: Context, state: AppState, done: (Boolean) -> Unit = {}) {
        val c = context.applicationContext
        val to = folder(c) ?: return
        if (!state.setUp) return
        run {
            val text = StateJson.write(state)
            val p = prefs(c)
            if (p.getInt("hash", 0) == text.hashCode() && !p.getBoolean("failed", false)) return@run
            val today = LocalDate.now()
            val ok = runCatching { write(c, to, "goal-tracker-$today.json", text) }.isSuccess
            if (folder(c) != to) return@run
            if (ok) p.edit().putString("saved", today.toString()).putInt("hash", text.hashCode()).putBoolean("failed", false).apply() else p.edit().putBoolean("failed", true).apply()
            main.post { done(ok) }
        }
    }

    private fun writeFile(c: Context, folder: Uri, name: String, text: String) {
        val r = c.contentResolver
        val root = DocumentsContract.getTreeDocumentId(folder)
        val files = HashMap<String, Uri>()
        r.query(DocumentsContract.buildChildDocumentsUriUsingTree(folder, root), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)!!.use {
            while (it.moveToNext()) { val n = it.getString(1) ?: continue; if (NAME.matches(n)) files[n] = DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(0)) }
        }
        val file = files[name] ?: DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(folder, root), "application/json", name)!!
        r.openOutputStream(file, "wt")!!.use { it.write(text.toByteArray()) }
        // Only this app's own daily files are ever deleted.
        for (old in (files.keys + name).sortedDescending().drop(KEEP)) runCatching { DocumentsContract.deleteDocument(r, files.getValue(old)) }
    }

    /** For tests only. */
    internal fun forget() { run = { worker.execute(it) }; write = ::writeFile }
}
