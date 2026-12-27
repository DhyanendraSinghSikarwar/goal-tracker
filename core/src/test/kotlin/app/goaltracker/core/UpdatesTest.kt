package app.goaltracker.core

import java.time.LocalDate
import kotlin.test.*

class UpdatesTest {
    private val sha = "ab".repeat(32)
    private fun v(code: Int, name: String = "1.$code.0", minSdk: Int = 26, file: String = "goal-tracker-$name.apk", size: Long = 3_000_000, hash: String = sha) =
        """{"code":$code,"name":"$name","date":"2026-12-27","file":"$file","size":$size,"sha256":"$hash","minSdk":$minSdk,"notes":["One","Two"]}"""
    private fun list(vararg v: String, app: String = "goal-tracker") = """{"app":"$app","versions":[${v.joinToString(",")}]}"""

    @Test fun `versions are read, newest first`() {
        val l = Updates.parse(list(v(4), v(6), v(5)))
        assertEquals(listOf(6, 5, 4), l.map { it.code })
        assertEquals(Release(6, "1.6.0", LocalDate.of(2026, 12, 27), "goal-tracker-1.6.0.apk", 3_000_000, sha, 26, listOf("One", "Two")), l.first())
    }

    @Test fun `a list with anything odd in it is refused`() {
        val bad = listOf(
            "", "<html>", "{}", list(v(4), app = "another"), list(v(4), v(4)), list(v(0)), list(v(4, file = "../x.apk")), list(v(4, file = "https://x.org/a.apk")), list(v(4, file = "a/b.apk")),
            list(v(4, file = "x.zip")), list(v(4, hash = "12")), list(v(4, size = 0)), list(v(4, size = 900_000_000)),
        )
        for (b in bad) assertFailsWith<IllegalArgumentException>(b) { Updates.parse(b) }
        assertEquals(emptyList(), Updates.parse(list()))
    }

    @Test fun `only a newer version that runs on this phone is offered`() {
        val l = Updates.parse(list(v(4), v(5), v(6, minSdk = 35)))
        assertEquals(5, Updates.offer(l, 4, 34)?.code)
        assertEquals(6, Updates.offer(l, 4, 35)?.code)
        assertNull(Updates.offer(l, 5, 34)); assertNull(Updates.offer(l, 7, 34)); assertNull(Updates.offer(emptyList(), 1, 34))
        // A skipped version stays away until a newer one is out.
        assertNull(Updates.offer(l, 4, 34, skipped = 5)); assertEquals(6, Updates.offer(l, 4, 35, skipped = 5)?.code)
    }

    @Test fun `it looks once a day`() {
        val hour = 3_600_000L
        assertTrue(Updates.due(0, 100 * hour)); assertFalse(Updates.due(100 * hour, 122 * hour)); assertTrue(Updates.due(100 * hour, 102 * hour, opened = true)); assertFalse(Updates.due(100 * hour, 100 * hour + 60_000, opened = true)); assertTrue(Updates.due(100 * hour, 124 * hour))
        assertTrue(Updates.due(200 * hour, 100 * hour))
    }

    @Test fun `the address is one setting, and other places are refused`() {
        assertEquals("https://raw.githubusercontent.com/anna/app-files/main/", Updates.folder("# where\n\nanna/app-files\n"))
        assertEquals("https://raw.githubusercontent.com/anna/app/updates/", Updates.folder("anna/app@updates"))
        assertEquals("http://10.0.2.2:8088/", Updates.folder("http://10.0.2.2:8088"))
        assertEquals("anna/app", Updates.repo("anna/app@updates")); assertNull(Updates.repo("http://10.0.2.2:8088"))
        assertNull(Updates.folder("# nothing\n")); assertNull(Updates.folder("what is this"))
        assertTrue(Updates.mayRead("https://raw.githubusercontent.com/anna/app-files/main/versions.json"))
        for (u in listOf("http://raw.githubusercontent.com/a/b/main/x", "https://raw.githubusercontent.com:8443/x", "https://me@raw.githubusercontent.com/x", "https://raw.githubusercontent.com.evil.org/x", "http://10.0.2.2:8088/x", "nonsense")) assertFalse(Updates.mayRead(u), u)
        assertTrue(Updates.mayRead("http://10.0.2.2:8088/x", test = true)); assertFalse(Updates.mayRead("http://example.org/x", test = true))
    }
}
