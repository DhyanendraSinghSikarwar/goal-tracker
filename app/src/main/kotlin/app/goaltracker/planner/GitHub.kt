package app.goaltracker.planner

import app.goaltracker.core.GitHubLink
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Reads public plans. It only ever sends GET, only to GitHub's two read addresses, and never signs in. */
object GitHub {
    private const val MAX_BYTES = 2_000_000

    class Failure(message: String) : IOException(message)

    /** The Markdown files of a repo or folder. */
    fun list(link: GitHubLink): List<String> {
        val o = JSONObject(get(link.listUrl))
        val tree = o.getJSONArray("tree")
        val prefix = if (link.path.isEmpty()) "" else link.path.trimEnd('/') + "/"
        return (0 until tree.length()).map { tree.getJSONObject(it) }
            .filter { it.getString("type") == "blob" }.map { it.getString("path") }
            .filter { it.startsWith(prefix) && it.lowercase().endsWith(".md") }
    }

    fun read(link: GitHubLink, path: String = link.path): String = get(link.rawUrl(path))

    fun get(url: String): String {
        if (!GitHubLink.mayRead(url)) throw Failure("The app only reads from GitHub.")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("User-Agent", "GoalTracker")
            when (val code = c.responseCode) {
                200 -> Unit
                404 -> throw Failure("Nothing public was found at this link. Check the link, and that the repo is public.")
                403, 429 -> throw Failure("GitHub is limiting requests right now. Try again in an hour.")
                else -> throw Failure("GitHub answered with an error ($code). Try again later.")
            }
            val bytes = c.inputStream.use { it.readNBytesCompat(MAX_BYTES + 1) }
            if (bytes.size > MAX_BYTES) throw Failure("This file is too big for a plan.")
            return bytes.decodeToString()
        } catch (e: Failure) {
            throw e
        } catch (_: IOException) {
            throw Failure("Couldn’t reach GitHub. Check your internet connection.")
        } finally {
            c.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16_384)
        while (out.size() < max) { val n = read(buf, 0, minOf(buf.size, max - out.size())); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }
}
