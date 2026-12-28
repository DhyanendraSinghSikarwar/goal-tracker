package app.goaltracker.core

import kotlin.math.pow

enum class Theme { PHONE, LIGHT, DARK }

/** The colour of what stands out. PHONE takes the colour of the wallpaper, on Android 12 and later. */
enum class Accent(val label: String, val color: Int) {
    YELLOW("Yellow", 0xFFC21A), GREEN("Green", 0x57C785), BLUE("Blue", 0x6EA8FF), PINK("Pink", 0xFF8FB8), PURPLE("Purple", 0xB79CFF), PHONE("My phone’s", 0xFFC21A)
}

enum class TextSize(val label: String, val scale: Float) { SMALL("Small", 0.9f), NORMAL("Normal", 1f), LARGE("Large", 1.15f) }

/** How a day is laid out. What a session can do is the same in each one. */
enum class DayStyle(val label: String, val about: String, val group: Group = Group.SHAPES) {
    FULL("Full day", "Everything in order: sessions, fixed hours and free time", Group.WHOLE),
    SHORT("Short list", "One line for each session. A tap shows all of it"),
    FOCUS("Now and next", "The session of the moment in large, the others below", Group.NOW),
    GRID("Time grid", "As in a calendar: blocks as long as they take"),
    CLOCK("Day clock", "24 hours as a ring, and one session under it"),
    CALM("Calm full day", "The full day without frames. What is over gets small", Group.WHOLE),
    LINE("Day line", "One line through the day. What is over folds away", Group.WHOLE),
    PARTS("Parts of the day", "Morning, afternoon and evening, with a circle to tick", Group.WHOLE),
    STRIP("Week on top", "All seven days on top, and the day in a clear list", Group.WHOLE),
    NOW("Now, next, later", "What is on, how long it has left, and what follows", Group.NOW),
    CARDS("Cards", "Colored cards, the one of now in large", Group.NOW);

    /** How the layouts are sorted where the person chooses one. */
    enum class Group(val label: String) { WHOLE("The whole day"), NOW("Now first"), SHAPES("Shorter, or as a picture") }
}

/** How the app looks. It is saved with everything else. */
data class Look(val theme: Theme = Theme.PHONE, val accent: Accent = Accent.YELLOW, val text: TextSize = TextSize.NORMAL, val day: DayStyle = DayStyle.FULL)

/** One goal's colours: a strong one for bars, a quiet one behind text, and the text on it. */
data class Tone(val dot: Int, val fill: Int, val text: Int)

/**
 * Every colour of the app, worked out from the theme and one accent, so that text can always be read.
 * Colours are 0xRRGGBB. The names say what a colour is for, never what it looks like.
 */
class Palette(val dark: Boolean, accent: Int) {
    /** The page, and cards that lie on coloured ground. */
    val paper = if (dark) 0x151410 else 0xFFFFFF
    val card = if (dark) 0x312E26 else 0xFFFFFF
    val pale = if (dark) 0x23211B else 0xF5F3EC
    val line = if (dark) 0x3A372E else 0xE4E1D8
    val ink = if (dark) 0xF4F1E8 else 0x17150E
    /** Text on [ink] and on [red]. */
    val onInk = if (dark) 0x17150E else 0xFFFFFF
    val muted = if (dark) 0xB4AFA2 else 0x5F5B50
    /** The accent at full strength, for bars and for marks on [ink]. */
    val vivid = if (dark) readable(accent, paper, 3.0, 0xFFFFFF) else readable(accent, ink, 6.0, 0xFFFFFF)
    /** The accent as the ground for text in [ink]. */
    val accent = if (dark) readable(blend(accent, paper, .38), ink, 6.0, paper) else vivid
    /** A breath of the accent. */
    val cream = if (dark) readable(blend(accent, paper, .16), muted, 4.5, paper) else blend(vivid, 0xFFFFFF, .13)
    val red = if (dark) 0xFF9785 else 0xC62F1B
    val rose = if (dark) 0x47211A else 0xFBE0DB
    val onRose = if (dark) 0xFFC9BF else 0x8D1C0C
    val sleep = if (dark) 0x2E2B22 else 0x39352A
    val onSleep = 0xFFFFFF
    val sleepDot = if (dark) 0x6B6656 else 0x39352A
    val fixed = if (dark) 0x3A372E else 0xE4E1D8
    val fixedDot = if (dark) 0x857F6E else 0xA7A293
    val dashed = if (dark) 0x57523F else 0xCFCABC

    val tones: List<Tone> = TONES.map { t -> if (!dark) t else blend(t.dot, paper, .30).let { f -> Tone(readable(t.dot, paper, 3.0, 0xFFFFFF), f, readable(blend(t.dot, 0xFFFFFF, .35), f, 7.0, 0xFFFFFF)) } }

    companion object {
        private val TONES = listOf(
            Tone(0x2F66E0, 0xD9E6FF, 0x12347F), Tone(0x0F8F7E, 0xC9EDE6, 0x064A41), Tone(0xC92A75, 0xFBD9E8, 0x7A0F42), Tone(0xE06A10, 0xFFDFC4, 0x7A3500),
            Tone(0x6F5BD0, 0xE3DEF8, 0x3A2A8C), Tone(0x5B7F16, 0xE2EEC4, 0x33490A), Tone(0x0E7FA8, 0xCDEBF6, 0x07445B),
        )

        private fun part(c: Int, shift: Int) = c shr shift and 0xFF

        /** [share] of [a], the rest of [b]. */
        fun blend(a: Int, b: Int, share: Double): Int = listOf(16, 8, 0).fold(0) { out, s -> out or ((part(a, s) * share + part(b, s) * (1 - share) + 0.5).toInt() shl s) }

        private fun light(c: Int): Double = listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722).sumOf { (s, w) -> (part(c, s) / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) } * w }

        /** How far two colours stand apart, from 1 to 21. Small text needs 4.5. */
        fun contrast(a: Int, b: Int): Double { val x = light(a); val y = light(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

        /** [c], moved [towards] a colour in small steps until it stands apart enough from [other]. */
        private fun readable(c: Int, other: Int, enough: Double, towards: Int): Int {
            var out = c
            var step = 0
            while (contrast(out, other) < enough && step++ < 40) out = blend(towards, out, .08)
            return out
        }
    }
}
