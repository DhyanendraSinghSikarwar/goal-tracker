package app.goaltracker.planner

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.goaltracker.core.Words
import java.io.File
import java.time.LocalDate

/** Three short pages for someone who opens the app for the first time. The examples are invented. */
class GuideScreen(app: MainActivity, private val again: Boolean = false) : Screen(app) {
    private var page = 0

    private class Page(val title: String, val text: String, val example: Ui.() -> View)

    private val pages = listOf(
        Page("Your goals become a day", "Add a plan, and each session gets a time in the hours you have free. An alert comes before it starts.") {
            column(sample("7 AM", "Practice 4", 0), sample("6:15 PM", "Spanish 12", 1), sample("8 PM", "Run", 2), gap = 8)
        },
        Page("Say how it went", "When a session is over, the app asks if you finished. If you can’t do one, tap it, and it goes to the next session. The rest moves along.") {
            column(text("Did you finish this topic?", 17f, Weight.BOLD), text("Spanish 12", 15f), Flow(app, 8, 8).apply { addView(pill("Yes, completed", Colors.INK, Colors.ON_INK)); addView(pill("No, continue next time", Colors.CARD)) }.top(8), gap = 2).box(Colors.ACCENT, 18).pad(16, 14)
        },
        Page("See when you will finish", "Every goal has a finish date. It moves when you miss a session or do more, so you always know where you stand.") {
            val tone = Colors.palette.tones.first()
            column(row(text("Spanish", 17f, Weight.BOLD).grow(), text("Mar 12", 17f, Weight.BOLD).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }), bar(listOf(Colors.full(tone.dot) to 12f, fade(Colors.full(tone.dot), .5f) to 10f), 40f), note("12 of 40 now"), gap = 8).box(Colors.CARD, 18, Colors.LINE).pad(16, 14)
        },
    )

    private fun Ui.sample(time: String, name: String, tone: Int): View {
        val t = Colors.palette.tones[tone]
        return row(text(time, 13.5f, Weight.SEMI, Colors.MUTED).apply { layoutParams = LinearLayout.LayoutParams(dp(72), WRAP_CONTENT) }, text(name, 16f, Weight.BOLD, Colors.full(t.text)).box(Colors.full(t.fill), 14).pad(14, 11).grow(), gap = 0)
    }

    override fun build(): View = ui.run {
        val p = pages[page]
        val dots = row(*pages.indices.map { dot(if (it == page) Colors.INK else Colors.LINE, if (it == page) 12 else 10) }.toTypedArray(), gap = 8).apply { gravity = Gravity.CENTER; contentDescription = "Page ${page + 1} of ${pages.size}" }
        val body = column().apply { add(p.example(ui).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }, 0); add(text(p.text, 17f), 22) }
        val last = page == pages.lastIndex
        frame(p.title, null, body, column(dots, main(if (last) (if (again) "Good" else "Begin") else "Next") { if (last) end() else { page++; app.refresh(true) } }.top(14), if (last) null else second(if (again) "Close" else "Skip") { end() }, gap = 8),
            if (page > 0) ({ page--; app.refresh(true) }) else if (again) app::back else null)
    }

    private fun end() { seen(app); if (again) app.back() else app.reset(StartScreen(app)) }

    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("guide", Context.MODE_PRIVATE)
        fun wanted(app: MainActivity) = !app.state.setUp && app.state.plans.isEmpty() && !prefs(app).getBoolean("seen", false)
        fun seen(c: Context) = prefs(c).edit().putBoolean("seen", true).apply()
    }
}

/** Questions with short answers. One is open at a time, and most have a button that goes to the right place. */
class HelpScreen(app: MainActivity) : Screen(app) {
    private var open: Int? = null

    private class Entry(val question: String, val answer: String, val button: String? = null, val go: () -> Unit = {})

    private fun entries(): List<Entry> = if (!state.setUp) start() else listOf(
        Entry("I can’t do a session today", "Tap the session, then “I can’t do this one”. It goes to the next session of that goal, and the later ones move by one. A session without an answer does the same by itself.", "Open today") { app.reset(TodayScreen(app)) },
        Entry("I did a session at another time", "Tap the one that is planned, then “I did it already”, and say when. Its place stays, and the next session comes there.", "Open today") { app.reset(TodayScreen(app)) },
        Entry("I need more time for a topic", "Tap the session, then “I need one more session”. The same class comes again the next time. If you stopped halfway, answer “No, continue next time” when the app asks."),
        Entry("A session took longer than planned", "Tap it, then “It took longer”, and set when it ended. If it ran into the next one, the app asks: do the time that is left and add a session for the rest, do all of it later, or leave it out that day."),
        Entry("Can I do two classes at once?", "Yes. Tap the session, then “Do two classes in it”. The finish date comes closer."),
        Entry("Why did my finish date move?", "It counts from the sessions you did in the last 4 weeks. Open a goal to see why it moved and how to catch up.", "Open goals") { app.reset(GoalsScreen(app)) },
        Entry("How do I change my plan?", "Open You, then Plans, and upload a new version of your file. Your marks stay. There is also a prompt that lets Claude or another assistant change the file for you.", "Open plans") { app.show(PlansScreen(app)) },
        Entry("My hours changed", "Sleep, office and other fixed hours are in one place. Your sessions make room for them.", "Hours and days off") { app.show(HoursScreen(app, false)) },
        Entry("Can I learn with flashcards?", "Yes. Write them here, or bring in a text file: a topic after “##”, then “Q:” and “A:” for each card. A card you know comes back after 1, 3, 7, 16, 35 and 90 days. One you missed comes back the next day.", "Open flashcards") { app.show(CardsScreen(app)) },
        Entry("Can I keep my job applications here?", "Yes. Add a company, move it along from “Applied” to “Offer”, and write down what each interview asked. You can copy all questions for a tutor or an assistant.", "Open applications") { app.show(JobsScreen(app)) },
        Entry("What are the questions in the evening?", "Sleep, workout and energy, three taps. After about two weeks “Your week” shows which days go best. They are off until you turn them on under You, in “Alerts”.", "Answer them now") { app.show(EveningScreen(app)) },
        Entry("Can the day look simpler?", "Yes. There are eleven layouts in three groups: the whole day, the session of now first, and shorter ones or pictures such as a clock. Each one keeps all your choices, one tap away. You find them under You, in “Day layout”.", "Choose a layout") { Sheets.layouts(app) },
        Entry("What happens on a holiday?", "A public holiday gets the hours and sessions of your weekend, and your finish dates move along without counting as late. You choose the list. To add or take out one day, tap “Something came up” on that day.", "Holidays") { app.show(HolidaysScreen(app)) },
        Entry("Can it show how long I use my phone?", "Yes. Turn on “Phone use”, and it shows the time in each app by day and by week. You can set a limit for any app and get a warning when you pass it. The times stay on this phone and are not in the backups.", "Phone use") { app.show(PhoneUseScreen(app)) },
        Entry("An alert didn’t come", "Look at the top of Today: it says so when alerts are off. Some phones also stop apps to save battery. In your phone’s settings, open Goal Tracker, then Battery, and choose no limits.", "Open my phone’s settings") { app.openAppSettings() },
        Entry("How do I move to a new phone?", "Save a backup here, send the file to the new phone, install the app there and restore the file. Plans, marks, notes and settings all come along.", "Save a backup") { app.saveBackup() },
        Entry("My phone warns me about the app", "It comes from GitHub and not from the Play Store, so Google Play Protect may not know it yet. The warning is Android’s, and it is your choice to go on or not. If an update is stopped, the version you have keeps working. The app can’t install anything by itself, and it never reads your messages."),
        Entry("Where is my data?", "On this phone, and in the backup files you save. There is no account, and nothing is sent anywhere."),
    )

    private fun start() = listOf(
        Entry("What is a plan?", "A text file with your goals: how many sessions, how long, and on which days. The app reads it and builds your day around it."),
        Entry("I don’t have a file", "Copy the prompt into a chat with Claude or another assistant. It asks about your goals and your hours, and writes the file for you.", "Get the prompt") { Sheets.assistant(app, false) },
        Entry("I used the app on another phone", "Save a backup there, send the file to this phone and restore it here.", "Restore a backup") { app.pickBackup() },
        Entry("Where is my data?", "On this phone, and in the backup files you save. There is no account, and nothing is sent anywhere."),
    )

    override fun build(): View = ui.run {
        val body = column(gap = 8).apply {
            entries().forEachIndexed { i, e ->
                val on = open == i
                val top = row(text(e.question, 16.5f, Weight.BOLD).grow(), text(if (on) "–" else "+", 22f, Weight.BOLD).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
                    .pad(16, 12).tap(e.question) { open = if (on) null else i; app.refresh() }
                add(column(top, if (on) column(text(e.answer), e.button?.let { b -> pill(b, Colors.INK, Colors.ON_INK, e.go).apply { layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) }.also { it.pad(18, 10) } }, gap = 12).pad(16, 0).apply { setPadding(dp(16), dp(2), dp(16), dp(16)) } else null)
                    .box(if (on) Colors.CREAM else Colors.PALE, 16), if (childCount == 0) 0 else 8)
            }
            add(second("Show the short guide again") { app.show(GuideScreen(app, again = true)) }, 18)
            add(heading("Something isn’t working"), 24)
            val fell = Trouble.day(app)
            add(text((if (fell != null) "The app closed by itself on ${Words.date(fell)}. " else "") + "Share the details with the person who looks after the app. They hold the version, your phone’s model and what failed, but none of your goals. You see the text first."), 6)
            add(second("Share the details") { app.share(Trouble.details(app)) }, 10)
        }
        frame("Help", null, body, back = app::back)
    }
}

/** What helps to find a fault. It holds no goal, name or note, and it leaves the phone only when the person shares it. */
object Trouble {
    private fun file(c: Context) = File(c.filesDir, "last-crash.txt")

    /** Notes where the app stopped, then lets Android go on as always. */
    fun watch(c: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before is Keeper) return
        Thread.setDefaultUncaughtExceptionHandler(Keeper(c.applicationContext, before))
    }

    private class Keeper(val c: Context, val before: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) { runCatching { keep(c, e) }; before?.uncaughtException(t, e) }
    }

    /** Only the kinds of error and the places in the code. Messages stay out, because they could quote a plan. */
    fun keep(c: Context, e: Throwable) = file(c).writeText(buildString {
        appendLine(LocalDate.now())
        appendLine("Version ${version(c)}")
        generateSequence(e) { it.cause }.take(4).forEach { x -> appendLine(x.javaClass.name); x.stackTrace.take(14).forEach { appendLine("  $it") } }
    })

    fun day(c: Context): LocalDate? = runCatching { LocalDate.parse(file(c).useLines { it.first() }) }.getOrNull()

    private fun version(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName

    fun details(app: MainActivity): String = buildString {
        appendLine("Goal Tracker ${version(app)}")
        appendLine("Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("${Words.count(app.state.plans.size, "plan")}, ${Words.count(app.state.goals.size, "goal")}, ${Words.count(app.state.marks.size, "mark")}")
        appendLine(when (app.alertTrouble()) { null -> "Alerts are on"; MainActivity.AlertTrouble.NOTIFICATIONS -> "Alerts are off"; else -> "Alerts may come late" })
        if (day(app) != null) { appendLine(); appendLine("The app closed by itself:"); append(file(app).readText()) }
    }.trim()
}
