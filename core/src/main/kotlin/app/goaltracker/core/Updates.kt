package app.goaltracker.core

import java.net.URI
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** One published version of the app, as the list of versions describes it. */
data class Release(
    val code: Int,
    val name: String,
    val date: LocalDate?,
    val file: String,
    val size: Long,
    val sha256: String,
    val minSdk: Int,
    val notes: List<String>,
)

/**
 * Reads the list of published versions (versions.json, written by tools/publish-update.py) and says
 * which one a phone should be offered. Anything odd in the list is refused, never repaired.
 */
object Updates {
    const val LIST = "versions.json"
    private const val APP = "goal-tracker"
    private const val HOUR = 60 * 60 * 1000L
    private const val DAY = 24 * HOUR
    private const val MAX = 100_000_000L
    private val FILE = Regex("[A-Za-z0-9][A-Za-z0-9._-]*\\.apk")
    private val SHA = Regex("[0-9a-f]{64}")

    /** Newest first. Throws [IllegalArgumentException] when the text isn't a list of versions. */
    fun parse(text: String): List<Release> = try {
        val o = JSONObject(text)
        require(o.getString("app") == APP)
        val a = o.getJSONArray("versions")
        (0 until a.length()).map { read(a.getJSONObject(it)) }.sortedByDescending { it.code }.also { l -> require(l.map { it.code }.toSet().size == l.size) }
    } catch (e: Exception) { throw IllegalArgumentException("The list of versions can’t be read.", e) }

    private fun read(o: JSONObject): Release {
        val r = Release(
            o.getInt("code"), o.getString("name"), o.optString("date").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), o.getString("file"), o.getLong("size"),
            o.getString("sha256").lowercase(), o.optInt("minSdk", 26), (o.optJSONArray("notes") ?: JSONArray()).let { n -> (0 until n.length()).map(n::getString) },
        )
        require(r.code > 0 && r.name.isNotBlank() && FILE.matches(r.file) && ".." !in r.file && SHA.matches(r.sha256) && r.size in 1..MAX)
        return r
    }

    /** The version to offer, or null when the phone has the newest one it can run, or the person skipped it. */
    fun offer(list: List<Release>, installed: Int, sdk: Int, skipped: Int = 0): Release? =
        list.filter { it.code > installed && it.minSdk <= sdk }.maxByOrNull { it.code }?.takeIf { it.code != skipped }

    /** By itself it looks once a day, and once an hour at most when the app is opened. A clock that was set back counts as due. */
    fun due(last: Long, now: Long, opened: Boolean = false): Boolean = now - last >= (if (opened) HOUR else DAY - HOUR) || now < last

    /**
     * The folder the versions are read from. [setting] is "owner/repo@branch" on GitHub, or a whole
     * address for a test. Without a branch it is main. Lines that start with # are remarks. Null means that this copy has no updates.
     */
    fun folder(setting: String): String? {
        val s = setting.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        Regex("([A-Za-z0-9-]+/[A-Za-z0-9._-]+)(?:@([A-Za-z0-9._-]+))?").matchEntire(s)?.let { return "https://raw.githubusercontent.com/${it.groupValues[1]}/${it.groupValues[2].ifEmpty { "main" }}/" }
        return s.takeIf { it.startsWith("http") }?.let { if (it.endsWith("/")) it else "$it/" }
    }

    /** "owner/repo" from the same setting, for a link to it. Null for a test address. */
    fun repo(setting: String): String? = folder(setting)?.takeIf { mayRead(it) }?.split('/')?.let { "${it[3]}/${it[4]}" }

    /** Updates come from GitHub over a safe connection. A [test] build may also read from the computer that runs its emulator. */
    fun mayRead(url: String, test: Boolean = false): Boolean = try {
        URI(url).let { it.userInfo == null && (it.scheme == "https" && it.host == "raw.githubusercontent.com" && it.port == -1 || test && it.scheme == "http" && it.host == "10.0.2.2") }
    } catch (_: Exception) { false }
}
