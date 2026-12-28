package app.goaltracker.planner

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import app.goaltracker.core.Actions
import app.goaltracker.core.AppState
import app.goaltracker.core.StateJson
import app.goaltracker.core.Words
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Trouble.watch(this)
        Alarms.createChannels(this)
    }
}

/** The one place that reads and writes progress. The screens and the notification buttons share it. */
object Store {
    private const val FILE = "state.json"
    private var cached: AppState? = null

    /** Set when the saved file can't be read. It is kept next to a fresh start, never overwritten. */
    var damaged: File? = null
        private set

    @Synchronized
    fun get(context: Context): AppState = cached ?: load(context.applicationContext).also { keep(it) }

    @Synchronized
    fun set(context: Context, state: AppState) {
        if (state == cached) return
        val app = context.applicationContext
        val file = AtomicFile(File(app.filesDir, FILE))
        val out = file.startWrite()
        try {
            out.write(StateJson.write(state).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        keep(state)
        Alarms.reschedule(app, state)
        NextWidget.refresh(app)
    }

    private fun keep(state: AppState) { cached = state; Words.clock24 = state.settings.clock24 }

    fun update(context: Context, change: (AppState) -> AppState): AppState = synchronized(this) { change(get(context)).also { set(context, it) } }

    private fun load(app: Context): AppState {
        val file = AtomicFile(File(app.filesDir, FILE))
        val text = try { file.readFully().decodeToString() } catch (_: FileNotFoundException) { return AppState() }
        return try { Actions.adoptHolidays(StateJson.read(text), LocalDate.now()) } catch (_: IllegalArgumentException) {
            damaged = File(app.filesDir, "state-damaged-${System.currentTimeMillis()}.json").also { it.writeText(text) }
            AppState()
        }
    }

    /** For tests only. */
    @Synchronized
    internal fun forget() { cached = null; Words.clock24 = false; damaged = null }
}
