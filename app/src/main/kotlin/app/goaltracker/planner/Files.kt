package app.goaltracker.planner

import android.content.Context
import android.graphics.Typeface
import java.io.File

/** Fonts and texts that come with the app. [folder] lets tests read them where no app package exists. */
object Files {
    internal var folder: File? = null

    fun font(context: Context, path: String): Typeface = folder?.let { Typeface.createFromFile(File(it, path)) } ?: Typeface.createFromAsset(context.assets, path)

    fun text(context: Context, path: String): String = folder?.let { File(it, path).readText() } ?: context.assets.open(path).use { it.readBytes().decodeToString() }
}
