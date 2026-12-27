package app.goaltracker.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Understands a link to a public GitHub repo, folder or file. The app only ever reads:
 * nothing here builds an address that could change something.
 */
data class GitHubLink(val owner: String, val repo: String, val ref: String?, val path: String, val isFile: Boolean) {

    /** Lists every file of the repo at [ref]. */
    val listUrl: String get() = "https://api.github.com/repos/$owner/$repo/git/trees/${enc(ref ?: "HEAD")}?recursive=1"

    fun rawUrl(file: String = path): String =
        "https://raw.githubusercontent.com/$owner/$repo/${encPath(ref ?: "HEAD")}/${encPath(file)}"

    companion object {
        /** Hosts the app may read from. Everything else is refused. */
        val HOSTS = setOf("api.github.com", "raw.githubusercontent.com")

        private val NAME = Regex("[A-Za-z0-9._-]+")

        fun parse(text: String): GitHubLink? {
            var s = text.trim().removeSuffix("/")
            if (s.isEmpty() || s.any { it.isWhitespace() && it != ' ' }) return null
            if (Regex("[A-Za-z0-9_-]+/[A-Za-z0-9._-]+").matches(s)) s = "https://github.com/$s"
            if (!s.contains("://")) s = "https://$s"
            val uri = try { URI(s.replace(" ", "%20")) } catch (_: Exception) { return null }
            val host = uri.host?.lowercase() ?: return null
            val parts = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map { dec(it) }
            if (parts.size < 2 || !NAME.matches(parts[0]) || !NAME.matches(parts[1]) || parts.any { it == ".." }) return null
            val owner = parts[0]
            val repo = parts[1].removeSuffix(".git")
            return when (host) {
                "raw.githubusercontent.com" -> {
                    val rest = if (parts.getOrNull(2) == "refs" && parts.getOrNull(3) == "heads") parts.drop(4) else parts.drop(2)
                    if (rest.size < 2) null else GitHubLink(owner, repo, rest[0].takeIf { it != "HEAD" }, rest.drop(1).joinToString("/"), true)
                }
                "github.com", "www.github.com" -> when (parts.getOrNull(2)) {
                    null -> GitHubLink(owner, repo, null, "", false)
                    "blob", "raw" -> if (parts.size < 5) null else GitHubLink(owner, repo, parts[3], parts.drop(4).joinToString("/"), true)
                    "tree" -> if (parts.size < 4) null else GitHubLink(owner, repo, parts[3], parts.drop(4).joinToString("/"), false)
                    else -> null
                }
                else -> null
            }
        }

        fun mayRead(url: String): Boolean = try { URI(url).let { it.scheme == "https" && it.host in HOSTS && it.userInfo == null && it.port == -1 } } catch (_: Exception) { false }

        private fun dec(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        private fun encPath(s: String) = s.split('/').joinToString("/") { enc(it) }
    }
}
