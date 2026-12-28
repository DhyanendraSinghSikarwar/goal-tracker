package app.goaltracker.planner

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.goaltracker.core.Evening
import app.goaltracker.core.Evenings
import app.goaltracker.core.DayStyle
import app.goaltracker.core.Event
import app.goaltracker.core.Settings
import app.goaltracker.core.HolidayCalendar
import app.goaltracker.core.Accent
import app.goaltracker.core.Actions
import app.goaltracker.core.AppState
import app.goaltracker.core.Look
import app.goaltracker.core.PlanParser
import app.goaltracker.core.Planner
import app.goaltracker.core.Range
import app.goaltracker.core.SourceKind
import app.goaltracker.core.StateJson
import app.goaltracker.core.Status
import app.goaltracker.core.TextSize
import app.goaltracker.core.Theme
import app.goaltracker.core.Updates
import app.goaltracker.core.Usage
import app.goaltracker.core.UseLimit
import app.goaltracker.core.Words
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * Uses the app the way a person does: it taps what is on the screen and reads what is there.
 * With the environment variable SCREENS set to a folder, it also saves a picture of every screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-420dpi", application = App::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AppTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var control: ActivityController<MainActivity>
    private val app: MainActivity get() = control.get()

    private val today: LocalDate = LocalDate.now()
    private val monday: LocalDate = today.minusDays(today.dayOfWeek.value - 1L)
    private fun d(x: LocalDate) = "${x.dayOfMonth} ${listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[x.monthValue - 1]} ${x.year}"

    private val plan = """
        # Plan: Riya
        ## Goal: Spanish classes
        - Sessions: 24
        - Length: 45 min
        - Days: daily
        - Time: 6:15 PM
        - Backup: 15 min at 9 PM
        ### Sessions
        1. Introduce yourself
        2. Talk about your work
        ## Goal: Math practice
        - Sessions: 60
        - Length: 1 h 30 min
        - Days: Mon to Fri
        - Time: 7 AM
        - Needed for: Ready for the exam
        ## Goal: Garden project
        - Sessions: 16
        - Length: 3 h
        - Days: weekends
        - Time: 10 AM
        - Needed for: Ready for the exam
        ## Habit: Gym
        - Length: 1 h
        - Days: Mon, Wed, Fri, Sun
        - Time: 7:15 PM
        ## My day
        - Sleep: 11 PM to 6:30 AM
        - Travel: Mon to Fri, 9 AM to 10 AM
        - Office: Mon to Fri, 10 AM to 6 PM
    """.trimIndent()

    @Before fun start() {
        System.getProperty("app.assets")?.let { assets ->
            // Outside an app package: put the fonts and the texts in one folder.
            val dir = File(System.getProperty("java.io.tmpdir"), "goal-tracker-assets")
            File(assets).copyRecursively(dir, overwrite = true)
            File(System.getProperty("app.texts")!!).copyRecursively(dir, overwrite = true)
            Files.folder = dir
        }
        Store.forget()
        context.filesDir.listFiles()?.forEach { it.delete() }
        Alarms.createChannels(context)
        Updater.forget()
        Updater.run = { } // no test reaches the internet
        AutoBackup.forget(); AutoBackup.run = { it() }
        GuideScreen.seen(context) // it has its own test
        Motion.still = true
    }

    @After fun stop() { if (::control.isInitialized) control.pause().stop().destroy(); Store.forget() }

    // ---- hands and eyes ----

    private fun launch(intent: Intent? = null) { control = Robolectric.buildActivity(MainActivity::class.java, intent).setup(); idle() }
    private fun idle() { shadowOf(Looper.getMainLooper()).idle(); layout() }
    private fun content(): ViewGroup = app.findViewById(android.R.id.content)
    private fun layout() {
        val v = content(); val m = context.resources.displayMetrics
        v.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY)); v.layout(0, 0, m.widthPixels, m.heightPixels)
    }
    private fun all(v: View = content()): Sequence<View> = sequence { if (v.visibility == View.VISIBLE) { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(all(v.getChildAt(i))) } }
    private fun texts() = all().filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun sees(s: String) = texts().any { s in it }
    private fun expect(s: String) = assertTrue("“$s” should be on the screen, which shows: ${texts()}", sees(s))

    /** Taps the last thing on screen with this label, so a sheet wins over the screen under it. */
    private fun tap(label: String) {
        fun clickable(v: View?): View? = when { v == null -> null; v.isClickable && v.hasOnClickListeners() -> v; else -> clickable(v.parent as? View) }
        val v = all().filter { (it is TextView && it.text.toString() == label) || it.contentDescription?.toString() == label }.mapNotNull(::clickable).lastOrNull()
        assertNotNull("Nothing to tap says “$label”. The screen shows: ${texts()}", v)
        v!!.performClick(); idle()
    }

    /** Opens a page of settings under You. */
    private fun settings(page: String) { app.reset(YouScreen(app)); idle(); tapPart("$page, ") }

    private fun tapAny(vararg labels: String) = tap(labels.first { l -> texts().any { it == l } })

    /** Every text must have room, and no two texts next to each other may overlap. */
    private fun shot(name: String) {
        layout()
        for (t in all().filterIsInstance<TextView>()) {
            val l = t.layout ?: continue
            if (t is EditText) continue
            for (i in 0 until l.lineCount) assertTrue("“${t.text}” is cut off on $name", l.getLineMax(i) <= t.width - t.paddingLeft - t.paddingRight + 1.5f && l.getEllipsisCount(i) == 0)
            assertTrue("“${t.text}” is cut off at the bottom on $name", l.height <= t.height - t.paddingTop - t.paddingBottom + 1)
        }
        val dir = System.getProperty("screens").orEmpty().ifEmpty { System.getenv("SCREENS").orEmpty() }
        if (dir.isEmpty()) return
        val v = content()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); File(dir).mkdirs()
        FileOutputStream(File(dir, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun stateWith(text: String = plan, since: LocalDate = today): AppState {
        val s = Actions.usePlan(AppState(settings = Settings(calendar = HolidayCalendar.NONE)), since, "riya.md", SourceKind.FILE, null, PlanParser(since).parse(text)).copy(setUp = true)
        return s
    }
    private fun AppState.g(n: String) = goals.first { it.spec.name == n }

    /** Two weeks of use: everything done, but the last two Spanish classes missed. */
    private fun used(): AppState {
        var s = stateWith(since = today.minusDays(14))
        for (n in 14L downTo 1L) {
            val day = today.minusDays(n)
            for (x in Planner(s, day).sessionsOn(day)) if (x.at != null) s = Actions.mark(s, x, if (x.goal.spec.name == "Spanish classes" && n <= 5) Status.MISSED else Status.DONE)
        }
        return s
    }

    // ---- the story of the first day ----

    @Test fun `the first guide has three pages, can be skipped, and comes once`() {
        fun fresh() = context.getSharedPreferences("guide", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        fresh(); launch(); expect("Your goals become a day"); shot("90-guide-1"); tap("Next"); expect("Say how it went"); shot("91-guide-2"); tap("Next"); expect("See when you will finish"); shot("92-guide-3")
        tap("Back"); expect("Say how it went"); tap("Next"); tap("Begin"); expect("No plan yet")
        control.pause().stop().destroy(); launch(); expect("No plan yet")
        control.pause().stop().destroy(); fresh(); launch(); tap("Skip"); expect("No plan yet")
        // Help is there before the first plan, too.
        tap("Help"); shot("93-help-start"); for (q in listOf("What is a plan?", "I don’t have a file", "I used the app on another phone", "Where is my data?")) { tap(q) }; expect("There is no account"); tap("Back"); expect("No plan yet")
        // A plan that was shared from another app opens at once.
        control.pause().stop().destroy(); fresh(); launch(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "## Goal: Chess")); expect("Paste a plan")
    }

    // ---- layouts ----

    private val busyDay = """
        # Plan: Riya
        ## Goal: Spanish classes
        - Where: [Spanish course page, unit 3](https://example.org/spanish)
        - Sessions: 24
        - Length: 45 min
        - Days: daily
        - Time: 18:15
        ### Sessions
        1. Introduce yourself
        2. Talk about your work
        3. Order food
        4. Ask the way
        ## Goal: Math practice
        - Where: the library, second floor
        - Practise from: [Exercise book, chapter 4](https://example.org/math); [Old exam papers](https://example.org/exams)
        - Sessions: 60
        - Length: 1 h 30 min
        - Days: daily
        - Time: 7:00
        ### Sessions
        1. Fractions
        2. Equations with one unknown
        3. Straight lines
        ## Goal: Piano
        - Sessions: 30
        - Length: 30 min
        - Days: daily
        - Time: 20:00
        ## Habit: Evening walk
        - Length: 30 min
        - Days: daily
        - Time: 21:00
        ## My day
        - Sleep: 11 PM to 6:30 AM
        - Travel: daily, 9 AM to 10 AM
        - Office: daily, 10 AM to 6 PM
    """.trimIndent()

    private fun day(style: DayStyle, on: LocalDate, look: Look = Look()) {
        Store.set(context, Store.get(context).copy(look = look.copy(day = style))); app.reset(TodayScreen(app, on)); idle()
    }

    /** 6:15 PM Spanish 45 min, 8 PM Piano 30 min, 9 PM a walk of 30 min. Spanish runs into the others. */
    @Test fun `a session that takes longer asks about the one it runs into`() {
        val tomorrow = today.plusDays(1)
        fun on(day: LocalDate = tomorrow) = app.planner.sessionsOn(day).filter { it.at != null && it.at!! >= 18 * 60 }.map { "${it.goal.spec.name} ${it.at} ${it.length} ${it.number}" }
        fun openIt() { day(DayStyle.FULL, tomorrow); tap(all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith("Spanish classes 2 at") }); tap(all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith("Make it longer or shorter") }) }
        Store.set(context, stateWith(busyDay)); launch(); openIt(); expect("Change its times"); expect("No finish date moves."); shot("140-times")
        // Nothing in the way: only this session changes.
        tap("1 h more"); assertFalse(sees("was planned for")); tap("Save"); assertEquals(listOf("Spanish classes 1095 105 2", "Piano 1200 30 2", "Evening walk 1260 30 null"), on()); tap("Undo")
        // 15 minutes into Piano: it is asked at once, and the first choice adds a session.
        openIt(); tap("1 h more"); tap("15 min more"); expect("Piano 2 was planned for 8 PM"); expect("Only 15 min of its 30 min are left now"); expect("Do 15 min, and add a session to finish it"); shot("141-runs-into")
        val before = app.planner.forecast(app.state.g("Piano")).onSchedule!!
        tap("Save"); assertEquals(listOf("Spanish classes 1095 120 2", "Piano 1215 15 2", "Evening walk 1260 30 null"), on())
        assertEquals(2, app.planner.sessionsOn(tomorrow.plusDays(1)).first { it.goal.spec.name == "Piano" }.number); assertEquals(before.plusDays(1), app.planner.forecast(app.state.g("Piano")).onSchedule)
        for (style in DayStyle.entries) { day(style, tomorrow); shot("142-longer-${style.name.lowercase()}") }
        app.change(null) { stateWith(busyDay) }
        // All of it later, and what that runs into is asked as well.
        openIt(); repeat(2) { tap("1 h more") }; tap("15 min less"); expect("Its time is gone now"); tap(all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith("Do all of it later") }); expect("Evening walk was planned for 9 PM"); shot("143-later")
        tap("Save"); assertEquals(listOf("Spanish classes 1095 150 2", "Piano 1245 30 2", "Evening walk 1275 30 null"), on())
        // It can be done, and changed after that too.
        app.change(null) { stateWith(busyDay).let { s -> Actions.mark(s, Planner(s, today).sessionsOn(today).first { it.goal.spec.name == "Spanish classes" }, Status.DONE) } }
        Sheets.session(app, app.planner.sessionsOn(today).first { it.goal.spec.name == "Spanish classes" }); idle(); expect("Marked as: Done"); shot("144-marked"); tap("Change its times"); tap("30 min more"); tap("Save"); assertEquals(75, app.state.marks.values.single().length)
    }

    @Test fun `after a shorter session the rest has its place already`() {
        val yesterday = today.minusDays(1)
        val s = stateWith(busyDay, yesterday); val first = Planner(s, yesterday).sessionsOn(yesterday).first { it.goal.spec.name == "Spanish classes" }
        val cut = Actions.retime(s, yesterday, first, first.at!!, 20 * 60 + 15); assertEquals("Piano", cut.overlaps.single().session.goal.spec.name)
        var t = cut.state; for (x in Planner(t, yesterday).sessionsOn(yesterday)) if (x.goal.spec.name != "Piano") t = Actions.mark(t, x, Status.DONE)
        fun ask() { Sheets.session(app, app.planner.sessionsOn(yesterday).first { it.goal.spec.name == "Piano" }); idle() }
        Store.set(context, t); launch(); ask(); expect("This part is done"); assertFalse(all().any { it.contentDescription?.startsWith("No, continue next time. ") == true }); shot("145-part")
        tap("All of it is done. It needs no more sessions"); app.closeSheet(); assertEquals(2, app.planner.sessionsOn(today).first { it.goal.spec.name == "Piano" }.number)
        app.change(null) { t }; ask(); tap(all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith("This part is done") }); app.closeSheet(); assertEquals(1, app.planner.sessionsOn(today).first { it.goal.spec.name == "Piano" }.number); assertEquals(2, app.planner.sessionsOn(today.plusDays(1)).first { it.goal.spec.name == "Piano" }.number)
    }

    /** In each layout every session can be reached, with its place and all its choices. */
    @Test fun `each layout leads to all of a session`() {
        val tomorrow = today.plusDays(1)
        Store.set(context, stateWith(busyDay)); launch()
        for (style in DayStyle.entries) {
            day(style, tomorrow); shot("130-${style.name.lowercase()}")
            for (n in listOf("Spanish classes 2", "Math practice 2", "Piano 2", "Evening walk")) {
                day(style, tomorrow)
                val v = all().mapNotNull { it.contentDescription?.toString() }.firstOrNull { it.startsWith("$n at ") || it.startsWith("$n, ") }
                assertNotNull("$n is missing in $style: ${texts()}", v); tap(v!!)
                if (style == DayStyle.SHORT || style == DayStyle.CLOCK) { shot("131-${style.name.lowercase()}-open"); if (n.startsWith("Math")) { expect("the library, second floor"); expect("Old exam papers"); expect("Equations with one unknown") }; tap("Move, swap or change") }
                expect("Pick another day or time"); expect("I can’t do this one"); if (n.startsWith("Math")) { expect("the library, second floor"); expect("I need one more session"); expect("Do two classes in it"); expect("Swap with another session") }
                app.closeSheet()
            }
        }
    }

    @Test fun `a layout is chosen in You, and stays`() {
        Store.set(context, stateWith(busyDay)); launch()
        assertEquals(DayStyle.FULL, app.state.look.day); for (s in DayStyle.entries) { day(s, today); assertFalse(sees("Change the layout")) }; day(DayStyle.FULL, today); Sheets.layouts(app); idle(); shot("132-choose"); tap("Short list. One line for each session. A tap shows all of it"); assertEquals(DayStyle.SHORT, app.state.look.day); assertFalse(sees("Free, "))
        tap("Undo"); assertEquals(DayStyle.FULL, app.state.look.day)
        settings("Appearance"); tap("Day layout, Full day"); tap("Day clock. 24 hours as a ring, and one session under it"); app.reset(TodayScreen(app)); idle(); expect("0 of 4")
        assertEquals(DayStyle.CLOCK, StateJson.read(StateJson.write(app.state)).look.day)
        // A save from before has the full day.
        assertEquals(DayStyle.FULL, StateJson.read(StateJson.write(app.state).replace(",\"day\":\"CLOCK\"", "")).look.day)
    }

    @Test fun `marks, one open row and holidays work in the short list`() {
        Store.set(context, stateWith(busyDay)); launch(); day(DayStyle.SHORT, today)
        val rows = { n: String -> all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith(n) } }
        // On the next day, because today's topics also stand in the question that comes when a session is over.
        day(DayStyle.SHORT, today.plusDays(1))
        tap(rows("Spanish classes 2")); expect("Talk about your work"); tap(rows("Math practice 2")); expect("Equations with one unknown"); assertFalse(sees("Talk about your work"))
        day(DayStyle.SHORT, today); tap(rows("Math practice 1")); expect("Fractions")
        tap("Completed"); assertEquals(1, app.state.marks.size); shot("133-short-done")
        app.change(null) { Actions.makeHoliday(it, monday.plusDays(9), "Village fair", today) }
        for (style in DayStyle.entries) { day(style, monday.plusDays(9)); expect("Village fair"); expect("A holiday, so this day follows your Saturday") }
        // An appointment is there in each one, too.
        app.change(null) { it.copy(events = listOf(Event(900, "Dentist", today.plusDays(1), 19 * 60 + 5, 19 * 60 + 35))) }
        for (style in DayStyle.entries) { day(style, today.plusDays(1)); assertTrue("$style", all().any { it.contentDescription?.toString() == "Dentist, change" }); shot("134-${style.name.lowercase()}-event") }
    }

    @Test fun `the layouts can be read in dark, in light and with large text`() {
        Store.set(context, used()); launch()
        for (style in DayStyle.entries) for (dark in listOf(false, true)) for (size in listOf(TextSize.NORMAL, TextSize.LARGE)) for (on in listOf(today, today.minusDays(1), today.plusDays(2))) {
            day(style, on, Look(if (dark) Theme.DARK else Theme.LIGHT, Accent.BLUE, size)); shot("135-${style.name.lowercase()}-${if (dark) "dark" else "light"}-${size.name.lowercase()}-${on.toEpochDay() - today.toEpochDay()}")
        }
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) fun `the layouts fit on small phones with large text`() {
        Store.set(context, stateWith(busyDay)); launch()
        for (style in DayStyle.entries) { day(style, today); shot("small-day-${style.name.lowercase()}"); day(style, today.plusDays(1)); all().mapNotNull { it.contentDescription?.toString() }.firstOrNull { it.startsWith("Math practice") }?.let(::tap); shot("small-day-${style.name.lowercase()}-open"); app.closeSheet() }
        Sheets.layouts(app); idle(); shot("small-layouts")
        app.closeSheet(); Sheets.times(app, app.planner.sessionsOn(today.plusDays(1)).first { it.goal.spec.name == "Spanish classes" }); idle(); tap("1 h more"); tap("15 min more"); expect("Do 15 min, and add a session to finish it"); shot("small-times")
        Store.set(context, Store.get(context).copy(look = Look(Theme.DARK))); launch(); Sheets.times(app, app.planner.sessionsOn(today.plusDays(1)).first { it.goal.spec.name == "Spanish classes" }); idle(); tap("1 h more"); tap("15 min more"); shot("small-times-dark")
    }

    @Test fun `movement ends with everything in its place`() {
        Motion.still = false
        Store.set(context, stateWith(busyDay)); launch()
        for (style in DayStyle.entries) {
            day(style, today.plusDays(1)); tap("Next day"); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)); layout()
            for (v in all()) { assertEquals("$style ${v.contentDescription}", 1f, v.alpha); assertEquals(0f, v.translationX); assertEquals(0f, v.translationY) }
        }
        day(DayStyle.SHORT, today.plusDays(1)); tap(all().mapNotNull { it.contentDescription?.toString() }.first { it.startsWith("Math practice") }); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)); layout(); expect("Equations with one unknown")
        for (v in all()) assertEquals(1f, v.alpha)
    }

    // ---- holidays ----

    @Test fun `any day can become a holiday, and stop being one`() {
        val wed = monday.plusDays(9)
        Store.set(context, stateWith()); launch(); app.reset(TodayScreen(app, wed)); idle()
        expect("Math practice 8"); expect("Office")
        tap("Something came up"); tap("It is a holiday. The day follows your Saturday"); expect("${Words.dateLong(wed)}, a holiday"); shot("120-holiday-sheet")
        fields().single().setText("Village fair"); tap("Make it a holiday")
        expect("Village fair"); expect("A holiday, so this day follows your Saturday"); assertFalse(sees("Math practice")); assertFalse(sees("Office")); expect("Garden project"); shot("121-holiday-today")
        assertEquals("Village fair", app.state.settings.holiday(wed)!!.name)
        // Nobody is late because of it, and the day can go back.
        assertTrue(app.state.goals.filter { !it.isHabit }.all { app.planner.forecast(it).daysLateOnSchedule == 0 })
        tap("Undo"); expect("Math practice"); assertNull(app.state.settings.holiday(wed))
        tap("Something came up"); tap("It is a holiday. The day follows your Saturday"); tap("Make it a holiday"); expect("Holiday")
        app.reset(WeekScreen(app, app.state.settings.weekOf(wed))); idle(); expect("Holiday"); shot("122-holiday-week")
        app.reset(MonthScreen(app, wed.withDayOfMonth(1))); idle(); expect("Holidays"); shot("123-holiday-month")
        app.reset(TodayScreen(app, wed)); idle(); tap("Change"); expect("becomes a normal Wednesday again"); shot("124-holiday-out"); tap("Take the holiday out"); expect("Math practice")
    }

    @Test fun `the list of holidays can be chosen, and a day of it taken out and put back`() {
        val s = stateWith(); Store.set(context, s); launch(); settings("Your day"); tap("Holidays, None"); expect("None. Choose a list above")
        tap("Telangana"); assertEquals(HolidayCalendar.TELANGANA, app.state.settings.calendar); shot("125-holidays")
        val first = app.state.settings.holidays(today, today.plusYears(1)).firstOrNull()
        if (first != null) {
            expect(first.name); app.show(HolidaysScreen(app)); idle()
            Sheets.notHoliday(app, first); idle(); tap("Take the holiday out"); expect("Taken out by you"); shot("126-holidays-out"); assertNull(app.state.settings.holiday(first.date))
            tap("Put it back"); assertEquals(first.name, app.state.settings.holiday(first.date)!!.name)
        }
        tap("Sunday"); assertEquals(DayOfWeek.SUNDAY, app.state.settings.holidayAs)
        tap("India, national days"); expect("Republic Day"); tap("None"); expect("None. Choose a list above")
        assertTrue(app.state.goals.filter { !it.isHabit }.all { app.planner.forecast(it).daysLateOnSchedule == 0 })
    }

    @Test fun `an app that is updated gets the holidays once`() {
        val old = StateJson.write(stateWith()).replace("\"calendar\":\"NONE\",", "")
        java.io.File(context.filesDir, "state.json").writeText(old); Store.forget()
        assertEquals(HolidayCalendar.TELANGANA, Store.get(context).settings.calendar)
    }

    @Test fun `a session says where to do it`() {
        val text = """
            ## Goal: Coding
            - Where: [Coding tutor: open the repo practice and say "start"](https://example.org/code)
            - Length: 1 h
            - Days: daily
            - Time: 23:00
            ### Sessions
            1. Joins
               Where: [repo practice, folder a long name of a folder/exercises, file 02_joins.md, part "Joins"](https://example.org/joins)
               Practise from: [Two tables](https://example.org/two)
            2. Windows
        """.trimIndent()
        fun opened() = shadowOf(app).nextStartedActivity?.data?.toString()
        Store.set(context, stateWith(text)); launch()
        val place = "repo practice, folder a long name of a folder/exercises, file 02_joins.md, part \"Joins\""
        expect(place); shot("127-where-today"); tap("Open $place"); assertEquals("https://example.org/joins", opened())
        Sheets.session(app, app.planner.sessionsOn(today).first()); idle(); expect("Where to do it"); expect("What to practise from"); shot("128-where-session"); tap("Open Two tables"); assertEquals("https://example.org/two", opened())
        app.reset(TodayScreen(app, today.plusDays(1))); idle(); expect("Coding tutor: open the repo practice and say \"start\"")
    }

    @Test fun `flashcards come in, are asked and come back`() {
        Store.set(context, stateWith()); launch(); tap("You"); tapPart("Flashcards"); expect("How a file looks"); shot("cards-empty"); tap("Bring cards in"); shot("cards-bring"); tap("Paste the text"); expect("Paste your cards"); tap("Read these cards"); expect("No cards found"); tap("Back"); tap("Back")
        val file = "# Flashcards\n\n## Biology\nQ: What does a cell wall do?\nA: It keeps the shape of a plant cell. Animal cells don’t have one.\n\nQ: Where is the DNA?\nA: In the nucleus.\n\n## Spanish\nQ: How do you say “I would like a coffee”?\nA: Quisiera un café.\nQ: lost"
        app.show(CardsCheckScreen(app, "cards.md", file)); idle(); expect("3 cards"); expect("Lines I couldn’t use"); shot("cards-check"); tap("Use these cards"); expect("3"); expect("new cards"); expect("2 today"); shot("cards")
        tap("Start"); expect("1 of 3"); assertFalse(sees("In the nucleus.")); shot("cards-front"); tap("Show the answer"); shot("cards-back"); tap("Not yet"); expect("Where is the DNA?")
        tap("Show the answer"); tap("I knew it"); expect("2 of 3"); tap("Show the answer"); tap("I knew it"); expect("Once more"); expect("What does a cell wall do?"); tap("Show the answer"); tap("I knew it")
        expect("You knew 2 of 3 at once. The others come back tomorrow."); shot("cards-done"); tap("Good"); expect("0"); assertEquals(listOf(1, 1, 1), app.state.cards.map { it.box }); assertTrue(app.state.cards.all { it.due == LocalDate.now().plusDays(1) })
        tapPart("Biology"); expect("Go through all of them now"); shot("cards-topic"); tap("Go through all of them now"); tap("Show the answer"); tap("I knew it"); assertEquals(listOf(1, 1, 1), app.state.cards.map { it.box }); tap("Back")
        tapPart("Change Where is the DNA?"); expect("It came from cards.md. When you bring that file in again, the words in the file count."); shot("cards-edit"); tap("Delete it"); assertEquals(2, app.state.cards.size); tap("Undo"); assertEquals(3, app.state.cards.size)
        app.show(CardsCheckScreen(app, "cards (1).md", file.replace("In the nucleus.", "Mostly in the nucleus.").replace("Q: lost", "Q: Water?\nA: Agua"))); idle(); expect("1 new, 1 changed"); shot("cards-again"); tap("Use the new version"); assertEquals(4, app.state.cards.size); expect("Flashcards")
        app.reset(TodayScreen(app)); idle(); tap("1 flashcard for today"); expect("new card"); tap("Back"); tap("Undo".takeIf { sees(it) } ?: "Today")
        // A file of cards is never read as a plan, whichever way it comes.
        control.pause().stop().destroy(); launch(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, file)); tap("Read this plan"); expect("Lines I couldn’t use"); expect("Biology")
    }

    @Test fun `applications with interviews and questions`() {
        Store.set(context, stateWith()); launch(); tap("You"); tapPart("Applications"); expect("Keep each company"); shot("jobs-empty"); tap("Add an application"); shot("jobs-add"); tap("Save"); expect("Add an application")
        fun type(hint: String, s: String) { all().filterIsInstance<android.widget.EditText>().last { it.hint == hint }.setText(s); idle() }
        type("Company", "Acme"); type("Role", "Analyst"); tap("Save"); expect("Acme"); expect("Applied"); tapPart("Acme, Analyst"); expect("None yet."); tap("Add an interview")
        type("What they asked, one question on each line", "What is a p-value?\nExplain recall"); type("How it went", "Fine"); shot("jobs-round"); tap("Save"); expect("• Explain recall"); expect("Interviews since ${Words.dateYear(LocalDate.now(), LocalDate.now())}"); shot("jobs-one")
        tap("Copy these questions"); assertTrue(context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.contains("- What is a p-value?"))
        app.reset(TodayScreen(app)); idle(); expect("Interview: Acme"); shot("jobs-today"); app.show(JobsScreen(app)); idle(); expect("Copy all 2 questions"); shot("jobs")
        tapPart("Acme, Analyst"); tap("Over"); expect("Over since"); tap("Change it"); tap("Delete it"); expect("Keep each company"); tap("Undo"); expect("Acme")
    }

    @Test fun `three questions in the evening`() {
        Store.set(context, stateWith()); launch(); settings("Alerts"); tap("Three questions in the evening"); assertNotNull(app.state.settings.evening); tap("Answer them now"); expect("Did you sleep on time last night?"); shot("evening")
        tapPart("Did you sleep on time last night? Yes"); tapPart("How was your energy? Good"); shot("evening-answered"); tap("Save"); assertEquals(true to 3, app.state.evenings.single().let { it.slept to it.energy })
        app.show(ReviewScreen(app)); idle(); expect("1 evening answered."); shot("evening-week")
        val start = LocalDate.now().minusDays(29); Store.set(context, stateWith(since = start)); app.change(null) { s -> (0L..28L).fold(s) { a, n -> val d = start.plusDays(n); val good = n % 3 != 0L; val p = Planner(a, d)
            val b = if (!good) a else p.sessionsOn(d).filter { !it.goal.isHabit }.fold(a) { x, c -> Actions.mark(x, c, Status.DONE) }; Evenings.save(Planner(b, d), Evening(d, good, n % 2 == 0L, 2)) } }
        idle(); expect("After sleeping on time you did 100% of your plan"); shot("evening-look")
    }

    @Test fun `the timer writes down the time that ran`() {
        Store.set(context, stateWith()); launch(); val s = app.planner.sessionsOn(LocalDate.now()).first { !it.goal.isHabit }
        Focus.start(context, s); context.getSharedPreferences("focus", android.content.Context.MODE_PRIVATE).edit().putLong("end", System.currentTimeMillis() + (s.length - 25) * 60_000L - 500).commit()
        Focus.pause(context); Focus.stop(context); assertEquals(listOf(25), Store.get(context).studied.map { it.minutes }); app.show(ReviewScreen(app)); idle(); shot("timer-week")
        Focus.start(context, s); Focus.stop(context, keep = false); assertEquals(1, Store.get(context).studied.size)
    }

    @Test fun `help answers and opens the right place`() {
        Store.set(context, stateWith()); launch(); app.show(HelpScreen(app)); idle(); shot("94-help")
        val asked = texts().filter { it == "My hours changed" || it.endsWith("?") || it.startsWith("I ") || it.startsWith("My ") || it.startsWith("An ") || it.startsWith("A session took") }
        assertEquals(18, asked.size)
        for (q in asked) { tap(q); shot("95-help-${asked.indexOf(q)}") }
        tap("My hours changed"); tap("Hours and days off"); expect("Your fixed hours"); tap("Back"); expect("My hours changed")
        tap("How do I change my plan?"); tap("Open plans"); expect("Add a plan")
        app.show(HelpScreen(app)); idle(); tap("Show the short guide again"); tap("Next"); tap("Next"); tap("Good"); expect("Something isn’t working")
    }

    @Test fun `what failed can be shared without a word of the plans`() {
        Store.set(context, stateWith()); launch()
        assertFalse("closed by itself" in Trouble.details(app))
        Trouble.keep(context, IllegalStateException("Spanish classes", RuntimeException("Riya")))
        val t = Trouble.details(app); assertTrue(t, "IllegalStateException" in t && "RuntimeException" in t && "AppTest" in t && "4 goals" in t)
        assertFalse(t, "Spanish" in t || "Riya" in t)
        app.show(HelpScreen(app)); idle(); expect("The app closed by itself on"); tap("Share the details")
        assertEquals(t, shadowOf(app).nextStartedActivity.let { @Suppress("DEPRECATION") it.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!! }.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun `everything can be deleted and brought back`() {
        val s = used().let { it.copy(profile = it.profile.copy(name = "Riya"), look = it.look.copy(theme = Theme.DARK)) }
        Store.set(context, s); launch(); settings("Backup and data"); tap("Delete everything, Start again"); shot("96-delete"); tap("Delete everything")
        expect("No plan yet"); assertEquals(AppState(look = s.look), app.state); shot("97-deleted"); tap("Undo"); assertEquals(s, app.state)
    }

    private fun fields() = all().filterIsInstance<EditText>().toList()

    @Test fun `a first goal without any file`() {
        launch(); tap("Add one goal. Type its name, days and time. No file needed"); shot("98-goal-form"); tap("Add it"); expect("Add a goal")
        fields()[0].setText("Guitar lessons"); idle(); expect("20 sessions, finished on"); fields()[1].setText("the music room"); fields()[2].setText("Chords\nRhythm"); idle(); tap("More, How many"); expect("21 sessions, finished on")
        shot("99-goal-form-filled"); tap("Add it"); expect("Your fixed hours")
        tap("Back"); expect("21 sessions, finished on"); tap("Add it"); expect("Your fixed hours"); assertEquals(1, app.state.goals.size); tap("Build my day"); assertTrue(app.state.setUp)
        val g = app.state.g("Guitar lessons"); assertEquals(21, g.total); assertEquals(listOf("Chords", "Rhythm"), g.spec.titles); assertEquals("the music room", g.spec.placesOf(1).single().name); assertNotNull(g.target)
        tap("You"); tap("Plans"); expect("Made in the app"); shot("100-own-plan"); tap("Back")
        // A habit, next to it.
        tap("Goals"); tap("Add a goal"); tap("It is a habit"); expect("A habit has no end"); fields().first().setText("Guitar lessons"); idle(); tap("Add it"); expect("Add a goal")
        fields().first().setText("Evening walk"); idle(); shot("101-habit-form"); tap("Add it"); assertTrue(app.state.g("Evening walk").isHabit)
        app.show(GoalScreen(app, g.id)); idle(); shot("102-own-goal"); tap("Name, Guitar lessons"); fields().single().setText("Guitar"); tap("Save"); expect("Guitar"); assertEquals("Guitar", app.state.goal(g.id)!!.spec.name)
        tap("Topics, 2 topics"); shot("103-topics"); fields().single().setText("Tuning\nChords\nRhythm"); tap("Save"); expect("3 topics")
        tap("Remove this goal"); tap("Remove"); assertEquals(1, app.state.goals.size); tap("Undo"); assertEquals(2, app.state.goals.size)
    }

    @Test fun `the month opens any day`() {
        Store.set(context, used()); launch(); tap("Week"); val here = texts().size; tap("Month"); shot("106-month"); assertTrue(here > 0)
        expect(Words.month(today)); val g = app.planner.forecast(app.state.g("Garden project")); val end = g.onSchedule!!
        var m = today.withDayOfMonth(1); while (m.plusMonths(1) <= end) { tap("Next month"); m = m.plusMonths(1) }
        expect(Words.month(end)); expect("Finishes this month"); expect("Garden project"); shot("107-month-end")
        val n = app.planner.sessionsOn(end).size; tap("${Words.dateLong(end)}, $n session${if (n == 1) "" else "s"}"); expect(Words.dateLong(end))
        app.show(MonthScreen(app, end.withDayOfMonth(1))); idle()
        fun week() = all().last { it is TextView && it.text.toString() == "Week" && it.parent.let { p -> p is ViewGroup && (0 until p.childCount).any { i -> (p.getChildAt(i) as? TextView)?.text?.toString() == "Month" } } }
        week().performClick(); idle(); expect("Month")
    }

    @Test fun `small things to do can be ticked, changed and moved`() {
        Store.set(context, stateWith()); launch(); tap("Add something to do"); tap("Save"); expect("Something to do"); fields().single().setText("Call the dentist"); shot("108-todo-sheet"); tap("Save"); expect("Call the dentist")
        tap("Something came up"); tap("Something small to do. It has no time, and stays on the list until it is done"); fields().single().setText("Post the letter to the garden club before the office closes"); tap("Save"); shot("109-todos")
        tap("Done: Call the dentist"); assertEquals(today, app.state.todos.first().done); shot("110-todo-done"); tap("Not done yet: Call the dentist"); assertEquals(null, app.state.todos.first().done)
        tap("Change Call the dentist"); fields().single().setText("Call the doctor"); tap("Save"); expect("Call the doctor"); tap("Change Call the doctor"); tap("Remove it"); assertEquals(1, app.state.todos.size)
        tap("Week"); expect("To do: Post the letter")
    }

    @Test fun `the plan of the day can be turned on`() {
        Store.set(context, stateWith()); launch(); settings("Alerts"); expect("Plan of the day in the morning"); assertEquals(null, app.state.settings.morning)
        tap("Plan of the day in the morning, Off"); expect("It comes at"); assertEquals(app.state.settings.sleep.to, app.state.settings.morning); shot("111-morning")
        Alarms.show(context, Intent().putExtra("key", "day|$today").putExtra("kind", "DAY").putExtra("title", "Today: 2 sessions").putExtra("text", "7 AM Math"))
        val n = shadowOf(context.getSystemService(android.app.NotificationManager::class.java)).allNotifications.last(); assertEquals("Today: 2 sessions", n.extras.getString(android.app.Notification.EXTRA_TITLE))
        tap("Plan of the day in the morning, On"); assertEquals(null, app.state.settings.morning)
    }

    @Test fun `all sessions of a goal`() {
        Store.set(context, used()); launch(); app.show(GoalScreen(app, app.state.g("Math practice").id)); idle()
        val done = app.state.doneNumbers(app.state.g("Math practice")).size; tap("All sessions, $done done"); expect("To do, ${60 - done}"); expect("Session ${done + 1}"); shot("104-sessions")
        tap("Show ${60 - done - 30} more"); expect("Session 60"); tap("Done, $done"); expect("Session 1"); shot("105-sessions-done"); tap("Math practice 1, done"); expect("Take the mark off"); tap("Take the mark off"); tap("Done, ${done - 1}")
        assertFalse(texts().any { it == "Session 1" })
    }

    @Test fun `from an empty app to a planned day`() {
        launch()
        expect("No plan yet"); shot("01-start")
        tap("Start from the template. Change it to your own goals and hours")
        expect("Paste a plan"); shot("02-paste")
        all().filterIsInstance<EditText>().single().setText(plan)
        tap("Read this plan")
        expect("Check your goals"); expect("Spanish classes"); expect("24 sessions · 45 min · every day · 6:15 PM"); shot("04-check")
        tap("Looks right")
        expect("Your fixed hours"); expect("11 PM to 6:30 AM"); shot("05-hours")
        assertFalse(app.state.setUp)
        tap("Build my day")
        assertTrue(app.state.setUp); expect("Today"); expect("Spanish classes 1"); expect("Sleep")
        shot("06-today")
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertTrue("alarms are set", alarms.size > 10)
        assertTrue(alarms.all { it.triggerAtTime > System.currentTimeMillis() - 1000 })
        // Everything is still there after the app is closed.
        val before = app.state
        Store.forget()
        assertEquals(before, Store.get(context))
    }

    @Test fun `a plan with gaps asks for them`() {
        launch(); app.show(PasteScreen(app, "## Goal: Chess\n- Length: 30 min\n- Start: soon")); idle()
        tap("Read this plan")
        expect("Needs you"); expect("How many sessions?"); expect("On which days?"); expect("Line 3"); shot("03-missing")
        tap("Fill in 2 answers first"); assertTrue(app.state.goals.isEmpty())
        repeat(3) { tap("More, How many sessions?") }
        tap("Monday"); tap("Thursday")
        tap("Looks right"); tap("Build my day")
        assertEquals(3, app.state.g("Chess").total); assertEquals(2, app.state.g("Chess").days.size); assertNotNull(app.state.g("Chess").target)
    }

    // ---- where to practise ----

    @Test fun `a session opens the page to practise from`() {
        val links = """
            ## Goal: Coding
            - Length: 45 min
            - Days: daily
            - Time: 11:50 PM
            - Practise from: [The question list](https://example.org/list#easy)
            ### Sessions
            1. Two Sum
               Practise from: [Two Sum](https://example.org/1); [Valid Anagram](https://example.org/2); [Group Anagrams](https://example.org/3); [Top K](https://example.org/4); page 12 of my notebook
            2. Free practice
            ## Goal: Reading
            - Sessions: 5
            - Length: 10 min
            - Days: daily
            - Time: 11:35 PM
            - Practise from: [The book, part 1: how to read a long text on a small phone](https://example.org/book)
        """.trimIndent()
        Store.set(context, stateWith(links)); launch()
        expect("Two Sum, and 5 more"); shot("30-links-today")
        fun opened() = shadowOf(app).nextStartedActivity?.data?.toString()
        // One place opens from the day itself, and several are in the session.
        tap("Open The book, part 1: how to read a long text on a small phone"); assertEquals("https://example.org/book", opened())
        tap("Two Sum, and 5 more"); expect("Where to practise"); shot("31-links-session")
        tap("Open Group Anagrams"); assertEquals("https://example.org/3", opened())
        assertFalse(sees("page 12")); tap("Show 2 more"); expect("page 12 of my notebook"); expect("The question list"); shot("32-links-all")
        app.closeSheet(); idle()
        app.show(GoalScreen(app, app.state.g("Coding").id)); idle(); expect("Next: Two Sum"); shot("33-links-goal")
        // The alert says it too, and leads to the session.
        val slot = Planner(app.state, today).sessionsOn(today).first { it.goal.spec.name == "Coding" }.slot
        control.newIntent(Intent(context, MainActivity::class.java).putExtra("open", "session:$slot")); idle()
        assertTrue(app.sheetOpen); expect("Where to practise")
    }

    // ---- the backup ----

    @Test fun `the backup saves by itself, once for each change`() {
        val files = mutableMapOf<String, String>(); var works = true; var count = 0
        AutoBackup.write = { _, _, name, text -> if (!works) throw IllegalStateException("gone"); files[name] = text; count++ }
        Store.set(context, stateWith()); launch(); settings("Backup and data"); expect("Automatic backup"); tap("Automatic backup, Off"); shot("66-backup-off")
        tap("Choose a folder"); assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, shadowOf(app).nextStartedActivityForResult.intent.action)
        AutoBackup.use(app, android.net.Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments")) {}; idle()
        assertEquals(setOf("goal-tracker-$today.json"), files.keys); assertEquals(app.state, StateJson.read(files.values.single()))
        control.pause().stop(); assertEquals(1, count) // nothing changed
        control.restart().start().resume(); Store.update(context) { Actions.dayOff(it, today.plusDays(3), true) }; control.pause().stop(); assertEquals(2, count)
        assertEquals(app.state, StateJson.read(files.values.single()))
        control.restart().start().resume(); idle(); settings("Backup and data"); tap("Automatic backup, Saved today"); expect("Goes to Documents. Last saved today."); shot("67-backup-on"); app.closeSheet()
        // The folder is gone: it says so, and tries again.
        works = false; Store.update(context) { Actions.dayOff(it, today.plusDays(4), true) }; control.pause().stop(); control.restart().start().resume(); idle()
        app.reset(TodayScreen(app)); idle(); expect("The backup stopped"); works = true; control.pause().stop(); control.restart().start().resume(); idle(); assertFalse(sees("The backup stopped"))
        AutoBackup.off(context); Store.update(context) { Actions.dayOff(it, today.plusDays(5), true) }; control.pause().stop(); assertEquals(3, count)
        control.restart().start().resume()
    }

    @Test fun `the backup is offered once there is something to lose`() {
        Store.set(context, used()); launch(); expect("Keep your progress safe"); shot("67-backup-offer")
        tap("Choose a folder"); expect("Automatic backup"); app.closeSheet(); idle(); tap("No"); assertFalse(sees("Keep your progress safe"))
        control.pause().stop().destroy(); launch(); assertFalse(sees("Keep your progress safe"))
    }

    // ---- timer and notes ----

    /** A plan with one session that is on now, or starts within the day when the test runs near midnight. */
    private fun nowPlan(): String {
        val n = minOf(1440 - 31, java.time.LocalTime.now().let { it.hour * 60 + it.minute })
        return "## Goal: Coding\n- Length: 30 min\n- Days: daily\n- Time: %02d:%02d\n- Practise from: [The list](https://example.org/list)\n### Sessions\n1. Joins\n2. Window functions\n3. Joins again\n## My day\n- Sleep: ${if (n < 720) "10 PM to 10:01 PM" else "3 AM to 3:01 AM"}".format(n / 60, n % 60)
    }

    @Test fun `the timer runs, pauses, and asks at the end`() {
        Store.set(context, stateWith(nowPlan())); launch()
        val s = Planner(app.state, today).sessionsOn(today).single()
        // The alert's Start button starts it at once.
        control.newIntent(Intent(context, MainActivity::class.java).putExtra("open", "timer:${s.slot}")); idle()
        expect("left"); expect("Joins"); expect("The list"); assertTrue(texts().any { Regex("(30:00|29:5\\d)").matches(it) }); shot("A0-timer")
        val note = shown().single { it.extras.getString("android.title") == "Coding 1" }; assertTrue(note.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        fun ends() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == "timer" }
        assertEquals(1, ends().size)
        tap("Pause"); expect("paused"); shot("61-timer-paused"); assertTrue(ends().isEmpty()); assertTrue(Focus.current(context)!!.paused)
        tap("5 min more"); assertTrue(Focus.current(context)!!.left(0) in 34 * 60_000L..35 * 60_000L); tap("Go on"); assertEquals(1, ends().size)
        // It goes on when the app is closed, and Today shows it.
        control.pause().stop().destroy(); launch(); expect("The timer runs"); shot("62-timer-today")
        // The question of the schedule waits for the timer. At its end the app asks.
        AlertReceiver().onReceive(context, alert("ask|${s.slot}", "ASK", s.slot)); assertFalse(shown().any { it.actions?.size == 3 })
        context.getSharedPreferences("focus", 0).edit().putLong("end", System.currentTimeMillis() - 5).commit()
        AlertReceiver().onReceive(context, Intent(context, AlertReceiver::class.java).setAction("timer"))
        assertEquals(null, Focus.current(context)); assertEquals("Did you finish this topic?", shown().single().extras.getString("android.title"))
        // Done before the end.
        app.refresh(); idle(); Focus.start(context, s); app.show(FocusScreen(app, s.slot)); idle(); Store.update(context) { it.copy(look = Look(Theme.DARK)) }; app.refresh(); idle(); shot("A1-timer-dark"); tap("I’m done"); expect("Did you finish this topic?"); tapAny("Yes, completed")
        assertEquals(Status.DONE, app.state.marks[s.slot]!!.status); assertEquals(null, Focus.current(context))
    }

    @Test fun `where you stopped comes back the next time`() {
        Store.set(context, stateWith(nowPlan())); launch()
        all().first { it.contentDescription?.startsWith("Coding 1 at") == true }.performClick(); idle(); expect("Add a note"); shot("63-session")
        rare("ontinue next time."); tapPart("ontinue next time.")
        expect("Where did you stop?"); all().filterIsInstance<EditText>().single().setText("Left joins are done"); shot("64-note"); tap("Save")
        assertEquals("Left joins are done", app.state.notes.single().text)
        app.show(TodayScreen(app, today.plusDays(1))); idle(); expect("Note: Left joins are done"); shot("65-note-next")
        all().first { it.contentDescription?.startsWith("Coding 1 at") == true }.performClick(); idle(); tap("Change the note: Left joins are done")
        all().filterIsInstance<EditText>().single().setText(""); tap("Save"); assertTrue(app.state.notes.isEmpty())
        // No note is fine too.
        Store.set(context, stateWith(nowPlan())); app.reset(TodayScreen(app)); idle()
        all().first { it.contentDescription?.startsWith("Coding 1 at") == true }.performClick(); idle(); rare("ontinue next time."); tapPart("ontinue next time."); tap("No note"); assertFalse(app.sheetOpen)
    }

    // ---- the week and the search ----

    @Test fun `a word finds a session, and the week shows the hours`() {
        Store.set(context, used()); launch()
        tap("Goals"); tap("Find a session")
        val box = all().filterIsInstance<EditText>().single()
        box.setText("introduce"); idle(); expect("Spanish classes 1"); expect("Done, "); shot("68-find")
        box.setText("math"); idle(); expect("These are the first 40"); layout(); box.setText("zebra"); idle(); expect("No session has these words")
        box.setText("garden 9"); idle(); all().first { it.contentDescription?.startsWith("Garden project 9,") == true }.performClick(); idle(); assertTrue(app.sheetOpen); app.closeSheet()
        app.show(ReviewScreen(app)); idle(); expect("Your week"); expect("is behind most"); shot("69-week"); tap("Week before"); expect(" of "); expect("planned"); expect("Week after"); shot("70-week-before")
        Store.update(context) { it.copy(look = Look(Theme.DARK, Accent.GREEN)) }; app.back(); idle(); app.show(ReviewScreen(app)); idle(); shot("70b-week-dark")
    }

    // ---- profile and settings ----

    @Test fun `it asks for a name once and greets with it`() {
        val asks = context.getSharedPreferences("profile", 0)
        Store.set(context, stateWith()); launch(); expect("What should the app call you?"); shot("70-name-asked"); tap("Add my name")
        all().filterIsInstance<EditText>().last().setText(" Riya "); shot("70-name"); tap("Save"); expect("Hi Riya, it’s"); assertFalse(sees("What should the app call you?")); shot("70-greeting")
        control.pause().stop().destroy(); asks.edit().clear().commit(); Store.set(context, stateWith()); launch(); tap("Skip"); assertFalse(sees("What should the app call you?")); assertFalse(sees("Hi "))
        control.pause().stop().destroy(); launch(); assertFalse(sees("What should the app call you?"))
    }

    @Test fun `a profile is optional, stays in the save and shows what was done`() {
        Store.set(context, used()); launch(); tap("You"); expect("Add your name"); shot("71-you-empty")
        tap("Your profile"); shot("72-profile-empty")
        val (name, goal) = all().filterIsInstance<EditText>().toList(); name.setText("Riya "); goal.setText("Pass the exam")
        (app.current as ProfileScreen).picture(Pictures.write(Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { Canvas(this).apply { drawColor(0xFF2F66E0.toInt()); drawCircle(300f, 200f, 120f, android.graphics.Paint().apply { color = 0xFFFFC21A.toInt() }) } })); idle()
        expect("Another picture"); shot("73-profile"); tap("Save")
        assertEquals("Riya", app.state.profile.name); assertEquals("Pass the exam", app.state.profile.goal); assertTrue(app.state.profile.picture!!.length < 60_000)
        expect("Riya"); shot("74-you"); val before = app.state
        Store.forget(); assertEquals(before, Store.get(context))
        val t = app.planner.totals(); assertTrue(t.sessions > 10 && t.minutes > 600); expect("${t.minutes / 60}")
        settings("Help and about"); shot("75-more"); tap("About, Version ${app.version()}"); expect("no tracking"); shot("75-about"); 
        // The debug build reads its updates from the computer, so it has no repo to show.
        if (Updates.repo(Files.text(context, "updates.txt")) == null) assertFalse(sees("On GitHub"))
        else { tap("Code and versions, On GitHub"); assertTrue(shadowOf(app).nextStartedActivity.data.toString().startsWith("https://github.com/")) }
    }

    /** The colour in the corner of a picture, which is the page itself. */
    private fun ground(): Int { layout(); val v = content(); val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); return b.getPixel(3, 3) }

    @Test fun `the theme, the colour and the text size change every screen`() {
        Store.set(context, used()); launch(); assertEquals(0xFFFFFFFF.toInt(), ground())
        settings("Appearance"); tap("Dark"); assertEquals(0xFF151410.toInt(), ground()); shot("90-dark-look"); tap("Back"); assertTrue(sees("Your day")); shot("90-dark-you"); tap("Today"); shot("91-dark-today")
        for (n in listOf("Week", "Goals", "You", "Plans")) { tap(n); shot("92-dark-$n") }; tap("Back")
        app.show(GoalScreen(app, app.state.g("Spanish classes").id)); idle(); shot("93-dark-goal"); app.back(); idle()
        app.reset(TodayScreen(app)); idle(); all().first { it.contentDescription?.startsWith("Spanish classes") == true && it.contentDescription.contains(" at ") }.performClick(); idle(); shot("94-dark-session"); app.closeSheet()
        app.show(UpdateScreen(app)); idle(); shot("95-dark-update"); app.back(); idle()
        settings("Appearance"); tap("Blue"); shot("96-dark-blue"); tap("Light"); shot("97-light-blue"); tap("Green"); tap("Back"); tap("Today"); shot("98-light-green"); settings("Appearance"); tap("Pink"); tap("Large"); shot("99-light-pink-large")
        assertEquals(Look(Theme.LIGHT, Accent.PINK, TextSize.LARGE), app.state.look)
        Store.forget(); assertEquals(Accent.PINK, Store.get(context).look.accent)
    }

    @Test @Config(qualifiers = "w393dp-h851dp-night-420dpi") fun `it follows a phone in dark mode`() {
        Store.set(context, stateWith()); launch(); assertEquals(0xFF151410.toInt(), ground())
        settings("Appearance"); tap("My phone’s"); idle(); tap("Light"); assertEquals(0xFFFFFFFF.toInt(), ground()); tap("As my phone"); assertEquals(0xFF151410.toInt(), ground())
    }

    /** The main page stays short, and every setting is one tap further. */
    @Test fun `the settings are in five groups, and none is missing`() {
        for ((n, look) in listOf("" to Look(), "dark-" to Look(Theme.DARK, Accent.BLUE), "large-" to Look(text = TextSize.LARGE))) {
            Store.set(context, used().let { it.copy(look = look, settings = it.settings.copy(morning = 420, evening = 1380)) }); launch(); app.reset(YouScreen(app)); idle()
            assertEquals(listOf("Your profile", "Plans", "Flashcards", "Applications", "Phone use", "Your day", "Appearance", "Alerts", "Backup and data", "Help and about"),
                all().filter { it.isClickable && it.contentDescription != null }.map { it.contentDescription.toString().substringBefore(",") }.filter { it !in listOf("Today", "Week", "Goals", "You") }.toList())
            shot("set-${n}you")
            for ((page, has) in listOf("Your day" to listOf("Hours and days off", "Holidays", "First day of the week", "Clock"), "Appearance" to listOf("Day layout", "Theme", "Colour", "Text size"),
                "Alerts" to listOf("Alert before", "Ask me after each session", "Plan of the day in the morning", "It comes at", "Three questions in the evening", "They come at", "Answer them now", "Quiet hours", "Sound and vibration"),
                "Backup and data" to listOf("Automatic backup", "Save a backup", "Restore a backup", "Delete everything"), "Help and about" to listOf("Help", "App updates", "About"))) {
                settings(page); for (x in has) expect(x); shot("set-$n${page.lowercase().replace(' ', '-')}"); tap("Back"); expect("Tools")
            }
        }
    }

    @Test fun `settings change what they say`() {
        Store.set(context, stateWith()); launch(); settings("Your day")
        tap("18:30"); assertTrue(app.state.settings.clock24); tap("Back"); tap("Today"); expect("18:15"); assertFalse(sees("6:15 PM")); shot("76-clock24"); settings("Your day"); tap("6:30 PM"); tap("Back"); tap("Today"); expect("6:15 PM")
        settings("Your day"); tap("Sun"); tap("Back"); tap("Week"); expect("This week"); assertEquals("Sun", texts().first { it in setOf("Mon", "Sat", "Sun") }); shot("77-week-sunday")
        settings("Alerts"); tap("Quiet hours, Off"); shot("78-quiet"); tap("Save"); assertEquals(Range(1320, 420), app.state.settings.quiet)
        // An alert in quiet hours comes without a sound.
        val slot = "${app.state.g("Spanish classes").id}|$today"
        Store.update(context) { it.copy(settings = it.settings.copy(quiet = Range(0, 1439))) }; AlertReceiver().onReceive(context, alert("start|$slot", "START", slot)); assertEquals("quiet", shown().last().channelId)
        Store.update(context) { it.copy(settings = it.settings.copy(quiet = null)) }; AlertReceiver().onReceive(context, alert("start|$slot", "START", slot)); assertEquals("before", shown().last().channelId)
        app.refresh(); idle(); tap("More, Alert before"); assertEquals(15, app.state.settings.alertMinutes)
        tap("Sound and vibration, In your phone’s settings"); assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }

    // ---- updates of the app itself ----

    private val file = ByteArray(5000) { (it % 251).toByte() }
    private fun versions(code: Int = 2, hash: String = java.security.MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }) = """{"app":"goal-tracker","versions":[
        {"code":$code,"name":"1.$code.0","date":"2026-12-27","file":"goal-tracker-1.$code.0.apk","size":${file.size},"sha256":"$hash","minSdk":26,"notes":["Every session says where to practise from","The app can update itself"]},
        {"code":1,"name":"1.1.0","date":"2026-12-20","file":"goal-tracker-1.1.0.apk","size":10,"sha256":"${"ab".repeat(32)}","notes":["The first one"]}]}"""

    private fun version(code: Long) { shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).longVersionCode = code }

    private fun serve(list: () -> String) {
        Updater.run = { it() }
        Updater.open = { _, url -> if (url.endsWith("versions.json")) Updater.Answer(-1, list().byteInputStream()) else throw AssertionError("The app must not download $url") }
    }

    @Test fun `a version found while notifications are off is announced once they are on`() {
        version(1); serve { versions() }
        val m = shadowOf(context.getSystemService(NotificationManager::class.java)); m.setNotificationsEnabled(false)
        Store.set(context, stateWith()); launch(); assertTrue(shown().isEmpty()); expect("Version 1.2.0 is ready")
        m.setNotificationsEnabled(true); context.getSharedPreferences("updates", 0).edit().putLong("last", 0).commit(); Updater.look(app, opened = false); idle()
        assertEquals(1, shown().size)
    }

    @Test fun `the app offers an update, and the browser gets it`() {
        version(1); serve { versions() }
        Store.set(context, stateWith()); launch()
        // The look at the start has found it, and says so once.
        val n = shown().single { it.extras.getString("android.title") == "Version 1.2.0 is out" }; assertEquals(listOf("Update"), n.actions.map { it.title.toString() })
        Updater.look(app, opened = true); context.getSharedPreferences("updates", 0).edit().putLong("last", 0).commit(); Updater.look(app, opened = false); idle(); assertEquals(1, shown().size)
        expect("Version 1.2.0 is ready"); shot("40-update-today")
        control.newIntent(shadowOf(n.contentIntent).savedIntent); idle(); expect("App updates"); assertTrue(shown().isEmpty()); app.back(); idle()
        tap("Update"); expect("App updates"); expect("Every session says"); expect("On this phone"); shot("41-update")
        // The app can't install anything itself, or Play Protect blocks it. The browser downloads the file.
        assertFalse(context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().any { "INSTALL" in it })
        tap("Get it in the browser"); val i = shadowOf(app).nextStartedActivity; assertEquals(Intent.ACTION_VIEW, i.action); assertTrue(i.dataString!!, i.dataString!!.endsWith("/goal-tracker-1.2.0.apk"))
        expect("Three taps are left"); shot("42-update-browser"); tap("Open the browser again"); assertEquals(i.dataString, shadowOf(app).nextStartedActivity.dataString)
        tap("Skip version 1.2.0"); assertFalse(sees("Version 1.2.0 is ready"))
        // Under You it is still there.
        tap("You"); shot("45-update-you"); settings("Help and about"); tapPart("App updates, "); expect("Version 1.2.0 is ready")
    }

    @Test fun `new versions can be kept quiet`() {
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        version(1); serve { versions() }; Updater.schedule(context); assertEquals(1, jobs.allPendingJobs.size)
        Updater.automatic(context, false); assertTrue(jobs.allPendingJobs.isEmpty())
        Store.set(context, stateWith()); launch(); assertTrue(shown().isEmpty()); assertFalse(sees("is ready"))
        settings("Help and about"); tapPart("App updates, "); expect("Version 1.2.0 is ready"); assertTrue(shown().isEmpty())
        tap("Tell me about new versions, Off"); assertEquals(1, jobs.allPendingJobs.size)
    }

    @Test fun `without the internet it says so, and only when asked`() {
        version(1); Updater.run = { it() }; Updater.open = { _, _ -> throw Updater.Failure("Couldn’t reach GitHub. Check your internet connection.") }
        Store.set(context, stateWith()); launch(); assertFalse(sees("Couldn’t reach"))
        settings("Help and about"); tapPart("App updates, "); expect("Couldn’t reach GitHub"); shot("46-update-offline")
        serve { versions(code = 2).replace("\"code\":2", "\"code\":9") }; version(9)
        tap("Check for updates"); expect("You have the newest version"); shot("47-update-latest")
    }

    @Test fun `after an update it says once what is new, and everything is still there`() {
        version(1); serve { versions() }
        val s = used(); Store.set(context, s); launch(); control.pause().stop().destroy()
        version(2); Store.forget(); launch()
        expect("New in version 1.2.0"); shot("48-whats-new"); tap("Good"); assertEquals(s, app.state)
        assertFalse(sees("is ready"))
        control.pause().stop().destroy(); launch(); assertFalse(sees("New in version"))
    }

    @Test fun `an assistant gets a prompt for a new schedule or a change`() {
        fun copied() = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        launch(); shot("79-first-start"); tap("Get the prompt to make a schedule. Claude or another assistant asks about your goals and writes the file"); shot("80-assistant"); assertFalse(sees("Change mine")); tap("Copy the prompt")
        assertTrue(copied().startsWith("Help me make a schedule file")); assertTrue("## My day" in copied() && "Practise from" in copied() && "````" !in copied())
        Store.set(context, stateWith()); app.reset(StartScreen(app)); idle(); shot("79-add"); tap("Get the prompt to make a schedule. Claude or another assistant asks about your goals and writes the file"); tap("Change mine"); shot("81-assistant-change"); tap("Send it to another app")
        val sent = shadowOf(app).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!; assertTrue(sent.startsWith("Here is my schedule file"))
        // The example in the same file reads without a problem.
        val example = Regex("```markdown\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).find(Files.text(context, "CREATE_SCHEDULE_PROMPT.md"))!!.groupValues[1]
        val p = PlanParser(LocalDate.of(2026, 12, 27)).parse(example); assertTrue(p.problems.isEmpty()); assertEquals(3, p.goals.size)
    }

    @Test fun `a file without goals explains what to do`() {
        launch(); app.show(PasteScreen(app, "# Notes\nJust text")); idle(); tap("Read this plan")
        expect("No goals found"); shot("03-no-goals")
        val r = Draft.prompt(app, false); assertTrue("## Goal: Spanish classes" in r && "`Sessions`" in r)
    }

    // ---- sessions ----

    @Test fun `missing classes moves the date and catching up brings it back`() {
        Store.set(context, used()); launch()
        tap("Goals"); shot("10-goals"); expect("at your pace")
        app.show(GoalScreen(app, app.state.g("Spanish classes").id)); idle()
        expect("later"); expect("What do you want to do?"); expect("Why: in the last 4 weeks"); shot("11-goal-late")
        val before = app.state
        tap("Use this")
        assertTrue(app.state.extras.isNotEmpty()); expect("nothing else moved"); expect("On time"); expect("In the last 4 weeks"); shot("12-goal-after")
        assertEquals(0, app.planner.forecast(app.state.g("Spanish classes")).daysLateOnSchedule)
        tap("Undo"); assertEquals(before, app.state)
    }

    @Test fun `marking a session from the day`() {
        Store.set(context, stateWith()); launch()
        val name = "Spanish classes 1"
        fun openIt() { val v = all().first { it.contentDescription?.startsWith("$name at") == true }; v.performClick(); idle() }
        openIt(); expect(name); expect("1 day later"); shot("07-mark")
        tapAny("Completed", "Yes, completed"); expect("Close your notes"); shot("08-recall")
        tap("Some of it. Short tests in 3 days and in 17 days")
        assertEquals(2, app.state.tests.size); assertEquals(Status.DONE, app.state.marks.values.single().status)
        openIt(); expect("Marked as: Done"); tap("Take the mark off"); assertTrue(app.state.marks.isEmpty())
        openIt(); rare("Missed"); tapPart("Missed")
        assertEquals(Status.MISSED, app.state.marks.values.single().status); expect("1 day later")
        app.back(); idle(); expect("Today")
    }

    @Test fun `a session that wasn't finished goes on next time`() {
        Store.set(context, stateWith()); launch()
        val name = "Spanish classes 1"
        fun openIt(day: String) { val v = all().first { it.contentDescription?.startsWith("$name at") == true }; v.performClick(); idle(); shot(day) }
        openIt("07b-not-finished"); rare("ontinue next time"); expect("ontinue next time"); expect("You go on with it on "); expect("1 day later")
        val before = app.state
        all().first { it.contentDescription?.contains("ontinue next time.") == true }.performClick(); idle()
        assertEquals(Status.PART, app.state.marks.values.single().status); expect("New finish date"); expect("Continues"); shot("07c-goes-on")
        assertEquals(1, app.planner.forecast(app.state.g("Spanish classes")).daysLateOnSchedule)
        app.show(TodayScreen(app, today.plusDays(1))); idle(); expect("Spanish classes 1"); expect("goes on from last time"); shot("07d-next-day"); app.back(); idle()
        app.show(GoalScreen(app, app.state.g("Spanish classes").id)); idle(); expect("One session wasn’t finished"); expect("0 of 24 done"); shot("07e-goal"); app.back(); idle()
        tap("Week"); expect("Spanish classes, not finished"); tap("Today")
        openIt("07f-take-off"); expect("Marked as: Not finished"); tap("Take the mark off"); assertEquals(before, app.state)
        openIt("07g-again"); rare("ontinue next time."); all().first { it.contentDescription?.contains("ontinue next time.") == true }.performClick(); idle(); tap("Undo"); assertEquals(before, app.state)
        // A habit has nothing to go on with.
        all().first { it.contentDescription?.startsWith("Gym at") == true || it.contentDescription?.startsWith("Math practice 1 at") == true }.performClick(); idle()
        val habit = texts().any { it == "Done" }; rare("ontinue next time.")
        assertEquals(!habit, all().any { it.contentDescription?.contains("ontinue next time.") == true })
    }

    @Test fun `extra classes show the days before saving`() {
        Store.set(context, stateWith()); launch()
        tap("Something came up"); shot("13-came-up")
        tap("A course got more classes. They come at its end, and its finish date moves"); expect("Extra sessions")
        tap("More, Extra"); tap("More, Extra"); expect("+3"); expect("3 days later"); shot("14-extra-classes")
        tap("Save"); assertEquals(27, app.state.g("Spanish classes").total); expect("Spanish classes has 3 more sessions")
    }

    @Test fun `an event makes room in the day`() {
        Store.set(context, stateWith()); launch()
        tap("Something came up"); tap("Something at a certain time. The day makes room for it")
        all().filterIsInstance<EditText>().single().setText("Doctor")
        expect("moves to"); shot("15-event")
        tap("Save"); expect("Doctor"); expect("moved for Doctor"); shot("16-today-event")
        assertEquals("Doctor", app.state.events.single().name)
    }

    /** Before its time is over, a session keeps the rare choices behind More. */
    private fun rare(part: String) { if (all().none { it.contentDescription?.contains(part) == true }) tap("More") }

    private fun tapPart(part: String) { val v = all().lastOrNull { it.contentDescription?.contains(part) == true }; assertNotNull("Nothing says “$part”: ${texts()}", v); v!!.performClick(); idle() }

    @Test fun `when the plan changes, one tap says what to do`() {
        Store.set(context, stateWith()); launch(); val before = app.state
        val tomorrow = today.plusDays(1)
        fun spanish(d: LocalDate) = app.planner.sessionsOn(d).firstOrNull { it.goal.spec.name == "Spanish classes" }
        fun open(d: LocalDate) { Sheets.session(app, spanish(d)!!); idle() }
        // Before the day comes.
        open(tomorrow); val n = spanish(tomorrow)!!.number!!; assertFalse(sees("Completed")); shot("17a-plan-changes")
        tapPart("I can’t do this one. It goes to"); assertEquals(null, spanish(tomorrow)); assertEquals(n, spanish(tomorrow.plusDays(1))!!.number); expect("goes to the next session")
        tap("Next day"); expect("Spanish classes goes to the next session"); shot("17b-moved-on"); tap("Put it back"); assertEquals(before, app.state)
        open(tomorrow); tapPart("I need one more session. The same class comes again"); assertEquals(listOf(n, n), listOf(1L, 2L).map { spanish(today.plusDays(it))!!.number }); tap("Next day"); expect("once more"); shot("17c-once-more")
        open(tomorrow); tapPart("I don’t need the extra session"); assertEquals(before, app.state)
        open(tomorrow); tapPart("Do two classes in it. Finishes"); tap("Today"); tap("Next day"); expect("Spanish classes $n and ${n + 1}"); shot("17d-two"); open(tomorrow); tapPart("Do only one class in it"); assertEquals(before, app.state)
        // Two sessions change places.
        val gym = (1L..6L).map { today.plusDays(it) }.first { d -> spanish(d) != null && app.planner.sessionsOn(d).any { it.goal.spec.name == "Gym" } }
        open(gym); tap("Swap with another session"); shot("17e-swap"); tapPart("Gym, "); shot("17f-swap-two"); tap("Swap"); expect("changed places"); assertEquals(2, app.state.moves.size); tap("Undo")
        // A day that has the goal already offers to do both.
        app.show(TodayScreen(app)); idle()
    }

    @Test fun `a session done early leaves its place to the next one`() {
        Store.set(context, stateWith()); launch(); val before = app.state; val tomorrow = today.plusDays(1)
        fun spanish(d: LocalDate) = app.planner.sessionsOn(d).firstOrNull { it.goal.spec.name == "Spanish classes" && it.status == null }
        val n = spanish(tomorrow)!!.number!!; val slot = spanish(tomorrow)!!.slot
        Sheets.session(app, spanish(tomorrow)!!); idle(); expect("Spanish classes ${n + 1} takes this place"); shot("18-did-already"); tapPart("I did it already. At another time")
        expect("When did you do it?"); tap("Yesterday"); shot("18-when"); tap("Save"); if (sees("Well done")) tap("No tests for this one")
        assertEquals(n + 1, spanish(tomorrow)!!.number); assertEquals(slot, spanish(tomorrow)!!.slot); val m = app.state.marks.values.single(); assertEquals(n, m.number); assertEquals(today.minusDays(1), m.date)
        tap("Undo"); assertEquals(before, app.state)
        // The same from the other layouts, because they open the same sheet.
        app.change(null) { it.copy(look = it.look.copy(day = DayStyle.entries.last())) }; idle(); Sheets.session(app, spanish(tomorrow)!!); idle(); tapPart("I did it already"); expect("When did you do it?"); app.closeSheet()
    }

    @Test fun `a day later the class is planned again until there is an answer`() {
        val s = stateWith().let { s -> s.copy(goals = s.goals.map { it.copy(since = today.minusDays(2)) }) }
        Store.set(context, s); launch(); expect("had no answer yesterday, so it comes again"); expect("If you did it, say yes"); shot("17g-planned-again")
        val g = app.planner.waiting(app.nowMinutes()).first { it.date < today }.goal
        assertEquals(1, app.state.openNumbers(app.state.g(g.spec.name)).first())
    }

    @Test fun `moving one session and moving every one`() {
        Store.set(context, stateWith()); launch()
        val s = app.planner.sessionsOn(today).first { it.goal.spec.name == "Spanish classes" }
        Sheets.session(app, s); idle(); tap(if (sees("Pick another day or time")) "Pick another day or time" else "More"); if (!sees("Save")) tap("Pick another day or time"); shot("17-move"); app.closeSheet(); idle()
        Sheets.session(app, s); idle(); tap("More"); shot("17-more"); tap("Move every ${Words.dayLong(s.date.dayOfWeek)}. To another day or time, from now on"); expect("Every "); tap("Save")
        assertTrue(app.state.moves.isEmpty())
    }

    @Test fun `changing a goal by hand`() {
        Store.set(context, stateWith()); launch(); app.show(GoalScreen(app, app.state.g("Math practice").id)); idle(); shot("18-goal")
        expect("On time")
        app.show(GoalScreen(app, app.state.g("Math practice").id)); idle(); tap("Days, Mon to Fri"); tap("Friday"); expect("later"); shot("19-days"); tap("Save")
        assertEquals(4, app.state.g("Math practice").days.size)
        tap("Backup plan, none yet"); shot("20-backup"); tap("Save"); assertEquals(21 * 60, app.state.g("Math practice").spec.backup!!.at)
        tap("Pause this goal"); assertTrue(app.state.g("Math practice").paused); tap("Start again")
        tap("I did one more today"); assertEquals(1, app.state.doneNumbers(app.state.g("Math practice")).size)
    }

    @Test fun `week, review and plans`() {
        Store.set(context, used()); launch()
        tap("Week"); shot("21-week"); tap("Next week"); tap("Week before"); tap("Week before"); shot("22-last-week")
        tap("Goals"); tap("Look back at your week"); expect("Your week"); shot("23-review"); app.back(); idle()
        tap("You"); shot("24-you"); tap("Plans"); expect("riya.md"); tap("Back"); expect("Your day"); tap("Plans"); expect("riya.md"); shot("24-plans")
        tap("Add a plan"); expect("Your other plans stay"); app.back(); idle()
        app.show(GitHubScreen(app)); idle(); shot("25-github"); tap("Find plans"); expect("isn’t a GitHub link"); app.back(); idle()
        tap("Remove"); expect("Remove riya.md?"); shot("26-confirm"); tap("Remove"); assertTrue(app.state.goals.isEmpty())
    }

    @Test fun `a new version of a plan shows what changes first`() {
        Store.set(context, used()); launch()
        val text = plan.replace("- Sessions: 60", "- Sessions: 65")
        CheckScreen.open(app, Draft.file(app, "riya.md", text)); idle()
        expect("What changed"); expect("60 sessions are now 65"); shot("27-changes")
        val marks = app.state.marks
        tap("Use the new plan"); assertEquals(65, app.state.g("Math practice").total); assertEquals(marks, app.state.marks); assertEquals(1, app.state.plans.size)
        CheckScreen.open(app, Draft.file(app, "riya.md", text)); idle(); expect("Nothing changed")
    }

    @Test fun `a new version brings its hours, and phones may rename the file`() {
        Store.set(context, used()); launch()
        val text = plan.replace("- Office: Mon to Fri, 10 AM to 6 PM", "- Office: Mon to Fri, 9:30 AM to 6 PM")
        CheckScreen.open(app, Draft.file(app, "riya (1).md", text)); idle()
        expect("What changed"); expect("Your fixed hours"); expect("Office: Mon to Fri, 9:30 AM to 6 PM"); shot("27b-hours")
        tap("Use the hours in this file"); expect("The hours in the app stay as they are."); tap("Use the hours in this file")
        val marks = app.state.marks
        tap("Use the new plan"); assertEquals(marks, app.state.marks); assertEquals(1, app.state.plans.size); assertEquals("riya.md", app.state.plans.single().name)
        assertEquals(9 * 60 + 30, app.state.settings.fixed.first { it.name == "Office" }.from)
        val id = app.state.plans.single().id
        assertEquals(id, Draft.file(app, "another name.md", text, id).replaces); assertEquals(null, Draft.file(app, "another name.md", text).replaces)
    }

    @Test fun `a goal with a new name keeps its marks, or starts over`() {
        Store.set(context, used()); launch()
        val old = app.state.g("Math practice"); val marks = app.state.marks
        CheckScreen.open(app, Draft.file(app, "riya.md", plan.replace("## Goal: Math practice", "## Goal: Statistics practice"))); idle()
        expect("Statistics practice"); expect("New name. It was Math practice"); shot("27c-new-name")
        tap("Go on from Math practice, with its marks"); expect("Statistics practice is new"); expect("Math practice is no longer in the plan"); shot("27d-start-over")
        tap("Go on from Math practice, with its marks"); tap("Use the new plan")
        assertEquals(old.id, app.state.g("Statistics practice").id); assertEquals(marks, app.state.marks); assertTrue(app.state.goals.none { it.spec.name == "Math practice" })
    }

    @Test fun `sessions without a mark are asked about`() {
        Store.set(context, stateWith(since = today.minusDays(3))); launch()
        fun open() = app.planner.waiting(app.nowMinutes())
        val s = open().first(); val n = open().size; val all = app.state
        assertTrue(sees("Did you finish this topic?") || sees("Did you do Gym?")); shot("28-unmarked")
        // No answer changes nothing, and it asks again the next time.
        control.pause().stop().destroy(); Store.forget(); launch(); assertEquals(all, app.state); assertEquals(s, open().first())
        // Pass over the habit, to get to a session with a topic.
        while (open().first().goal.isHabit) tap("Yes")
        val topic = open().first(); expect("Did you finish this topic?"); tap("No, continue next time")
        assertEquals(Status.PART, app.state.marks[topic.slot]!!.status); expect("New finish date")
        tap("${open().size - 1} more to answer"); expect("Did you finish these?"); shot("29-unmarked-list")
        val left = open().size; assertTrue(left < n); tap("Yes, completed"); assertEquals(left - 1, open().size)
    }

    // ---- alerts ----

    private fun alert(key: String, kind: String, slot: String?) = Intent(context, AlertReceiver::class.java).putExtra("key", key).putExtra("kind", kind).putExtra("title", "T").putExtra("text", "X").putExtra("slot", slot).putExtra("short", 15)
    private fun shown() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun `alarms come at the minute, ten minutes before`() {
        Store.set(context, stateWith())
        val want = today.plusDays(1).atTime(18, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        val a = alarms.single { it.triggerAtTime == want }
        val i = shadowOf(a.operation).savedIntent
        assertEquals("Spanish classes 2 starts in 10 minutes", i.getStringExtra("title")); assertEquals("6:15 PM to 7 PM. Talk about your work", i.getStringExtra("text"))
        AlertReceiver().onReceive(context, i)
        val n = shown().single(); assertEquals(3, n.actions.size); assertEquals(listOf("Start", "15 min only", "Can’t"), n.actions.map { it.title.toString() })
    }

    @Test fun `buttons on the notification work without opening the app`() {
        Store.set(context, stateWith())
        val slot = "${Store.get(context).g("Spanish classes").id}|$today"
        AlertReceiver().onReceive(context, alert("start|$slot", "START", slot))
        shadowOf(shown().single().actions[2].actionIntent).savedIntent.let { AlertReceiver().onReceive(context, it) }
        assertEquals(Status.MISSED, Store.get(context).marks[slot]!!.status)
        assertTrue("1 day later" in shown().single().extras.getString("android.text")!!)
        // The question afterwards stays away, because the answer is known.
        val count = shown().size; AlertReceiver().onReceive(context, alert("ask|$slot", "ASK", slot)); assertEquals(count, shown().size)
        // The backup plan still comes, and its button counts as the short version.
        AlertReceiver().onReceive(context, alert("backup|$slot", "BACKUP", slot))
        shadowOf(shown().single().actions[0].actionIntent).savedIntent.let { AlertReceiver().onReceive(context, it) }
        assertEquals(Status.SHORT, Store.get(context).marks[slot]!!.status); assertEquals(0, shown().size)
    }

    @Test fun `not finished can be said on the notification`() {
        Store.set(context, stateWith())
        val slot = "${Store.get(context).g("Spanish classes").id}|$today"
        AlertReceiver().onReceive(context, alert("ask|$slot", "ASK", slot))
        assertEquals(listOf("Yes, completed", "Continue next time", "Missed"), shown().single().actions.map { it.title.toString() })
        shadowOf(shown().single().actions[1].actionIntent).savedIntent.let { AlertReceiver().onReceive(context, it) }
        assertEquals(Status.PART, Store.get(context).marks[slot]!!.status)
        assertTrue("You go on with it next time. New finish date" in shown().single().extras.getString("android.text")!!)
        val gym = Store.get(context).goals.first { it.isHabit }.id
        AlertReceiver().onReceive(context, alert("ask|$gym|x", "ASK", "$gym|x")); assertTrue(shown().any { n -> n.actions?.map { it.title.toString() } == listOf("Yes", "Missed") })
    }

    @Test fun `alarms are set again after a restart and cleared when nothing is planned`() {
        Store.set(context, stateWith())
        val m = shadowOf(context.getSystemService(AlarmManager::class.java))
        val n = m.scheduledAlarms.size; assertTrue(n in 10..60)
        RestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED)); assertEquals(n, m.scheduledAlarms.size)
        Store.update(context) { Actions.removePlan(it, it.plans.single().id) }
        assertEquals(0, m.scheduledAlarms.size)
    }

    @Test fun `a damaged save is kept aside, never thrown away`() {
        File(context.filesDir, "state.json").writeText("{broken")
        assertEquals(AppState(), Store.get(context))
        assertEquals("{broken", context.filesDir.listFiles()!!.single { it.name.startsWith("state-damaged") }.readText())
    }

    @Test fun `text shared from another app opens as a plan`() {
        Store.set(context, stateWith()); launch(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "## Goal: Chess"))
        expect("Paste a plan"); assertEquals("## Goal: Chess", all().filterIsInstance<EditText>().single().text.toString())
    }

    private fun box() = all().filterIsInstance<EditText>().single()

    @Test fun `a plan being typed stays when the screen is made anew or the person looks at another app`() {
        launch(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "## Goal: Chess"))
        box().setText(plan)
        control.pause().resume(); idle(); assertEquals(plan, box().text.toString())
        control.recreate(); idle(); expect("Paste a plan"); assertEquals(plan, box().text.toString())
        tap("Read this plan"); control.recreate(); idle(); expect("Check your goals")
        tap("Back"); expect("Paste a plan"); tap("Back"); expect("No plan yet")
    }

    @Test fun `a plan being typed comes back after Android closed the app`() {
        launch(); tap("Paste the text. Copy a plan and paste it here"); box().setText(plan)
        val saved = Bundle(); control.pause().stop().saveInstanceState(saved).destroy(); Store.forget()
        control = Robolectric.buildActivity(MainActivity::class.java).setup(saved); idle()
        assertEquals(plan, box().text.toString())
    }

    @Test fun `going back during the first set-up doesn't add the plan twice`() {
        launch(); tap("Paste the text. Copy a plan and paste it here"); box().setText(plan); tap("Read this plan"); tap("Looks right")
        tap("Back"); expect("Check your goals"); tap("Looks right"); assertEquals(1, app.state.plans.size); assertEquals(4, app.state.goals.size)
        tap("Back"); tap("Back"); tap("Read this plan"); expect("Check your goals"); tap("Looks right"); assertEquals(1, app.state.plans.size)
        val saved = Bundle(); control.pause().stop().saveInstanceState(saved).destroy(); Store.forget()
        launch(); expect("Your fixed hours"); tap("Build my day"); expect("Spanish classes 1"); assertEquals(4, app.state.goals.size)
    }

    @Test fun `a second plan joins the day once`() {
        Store.set(context, stateWith()); launch(); tap("You"); tap("Plans"); tap("Add a plan"); tap("Paste the text. Copy a plan and paste it here")
        box().setText("## Goal: Chess\n- Sessions: 5\n- Length: 30 min\n- Days: daily"); tap("Read this plan"); tap("Looks right"); expect("Your fixed hours")
        tap("Back"); expect("Today"); assertEquals(2, app.state.plans.size); assertEquals(5, app.state.goals.size)
    }

    // ---- time in other apps ----

    private fun install(app: String, name: String) = shadowOf(context.packageManager).run {
        val main = android.content.ComponentName(app, "$app.Main")
        installPackage(android.content.pm.PackageInfo().apply { packageName = app; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = app; this.name = name; nonLocalizedLabel = name } })
        addActivityIfNotPresent(main); addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }
    private fun allowUse(on: Boolean) = shadowOf(context.getSystemService(android.app.AppOpsManager::class.java)).setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName, if (on) android.app.AppOpsManager.MODE_ALLOWED else android.app.AppOpsManager.MODE_IGNORED)
    /** The app was in front from [from] to [to] minutes ago, or still is. */
    private fun useApp(app: String, from: Int, to: Int?) {
        val m = shadowOf(context.getSystemService(android.app.usage.UsageStatsManager::class.java)); val now = System.currentTimeMillis()
        fun event(type: Int, ago: Int) = m.addEvent(org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder.buildEvent().setPackage(app).setClass("$app.Main").setEventType(type).setTimeStamp(now - ago * 60_000L).build())
        event(1, from); if (to != null) event(2, to)
    }
    private fun looks() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == "use" }
    private fun limitMessages() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.filter { it.channelId == "limits" || it.channelId == "quiet" }

    @Test fun `phone use is off until the person turns it on`() {
        install("com.example.video", "Video"); allowUse(false); PhoneUse.forget(context); useApp("com.example.video", 1, null)
        Store.set(context, stateWith()); launch(); tap("You"); tap("Phone use, Off"); expect("Only on this phone"); shot("use-off")
        assertTrue(looks().isEmpty()); assertEquals(Usage(), PhoneUse.read(context))
        tap("Open the setting"); assertEquals(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS, shadowOf(app).nextStartedActivity.action)
        app.refresh(); idle(); expect("Android’s switch is still off")
        allowUse(true); app.refresh(); idle(); expect("in your apps today"); expect("Video")
    }

    @Test fun `phone use shows each app, warns at a limit and leaves nothing in a backup`() {
        // Not close to midnight, where a part of these minutes belongs to the day before.
        val room = LocalDateTime.now().let { it.hour * 60 + it.minute }; if (room < 60) return
        install("com.example.video", "Video"); install("com.example.mail", "Mail"); allowUse(true); PhoneUse.forget(context)
        useApp("com.example.mail", 50, 45); useApp("com.example.video", 40, null)
        Store.set(context, stateWith().let { it.copy(settings = it.settings.copy(quiet = null)) }); launch(); PhoneUse.turnOn(context)
        tap("You"); tap("Phone use, Time in your apps"); expect("45 min"); expect("40 min"); expect("5 min"); shot("use-day")
        assertTrue("no limit, no looking", looks().isEmpty())
        tap(texts().first { it == "Video" }); expect("Limit for a day"); shot("use-limit-empty"); tap("Limit for a day, Off"); expect("30 min"); tap("Limit for a week, Off"); expect("3 h 30"); shot("use-limit"); tap("Save")
        expect("10 min over your limit of 30 min"); shot("use-over"); assertTrue("not at once when it is over already", limitMessages().isEmpty()); assertEquals(1, looks().size)
        val wait = looks().single().triggerAtTime - System.currentTimeMillis(); assertTrue("$wait", wait in 200_000..301_000)
        tap("Week"); expect("in your apps this week"); shot("use-week"); tap("Day")

        PhoneUse.limit(context, "com.example.video", UseLimit(day = 41)); assertTrue(limitMessages().isEmpty())
        val u = PhoneUse.read(context); assertEquals(41, u.limits.getValue("com.example.video").day)
        useApp("com.example.video", 41, null); AlertReceiver().onReceive(context, Intent().setAction("use"))
        val n = limitMessages().single(); assertEquals("Video: 41 min today", n.extras.getString(android.app.Notification.EXTRA_TITLE)); assertEquals("A time limit is reached", n.publicVersion.extras.getString(android.app.Notification.EXTRA_TITLE))
        AlertReceiver().onReceive(context, Intent().setAction("use")); assertEquals("only once", 1, limitMessages().size)

        assertFalse(StateJson.write(app.state).contains("example")); assertTrue(File(context.filesDir, "phone-use.txt").exists())
        app.refresh(); idle(); tap("Set a limit for an app"); expect("Which app?"); expect("Mail"); shot("use-pick"); tap("Cancel")
        tap("Turn it off"); shot("use-turn-off"); tap("Turn it off"); expect("Off"); assertTrue(looks().isEmpty()); assertTrue(PhoneUse.read(context).days.isEmpty()); assertEquals(1, PhoneUse.read(context).limits.size)
        Sheets.deleteAll(app); idle(); tap("Delete everything"); assertFalse(File(context.filesDir, "phone-use.txt").exists())
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) fun `phone use fits on small phones`() {
        install("com.example.video", "A video app with a rather long name"); allowUse(false); PhoneUse.forget(context); useApp("com.example.video", 20, null)
        Store.set(context, stateWith()); launch(); app.show(PhoneUseScreen(app)); idle(); shot("small-use-off")
        allowUse(true); PhoneUse.turnOn(context); PhoneUse.limit(context, "com.example.video", UseLimit(5, 90)); app.refresh(); idle(); shot("small-use"); tap(texts().first { it.startsWith("A video app") }); shot("small-use-limit")
    }

    @Test fun `reading is refused anywhere but GitHub`() {
        val e = runCatching { GitHub.get("https://example.com/a.md") }.exceptionOrNull(); assertTrue(e is GitHub.Failure)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) fun `small phones and large text still fit`() {
        Store.set(context, used()); launch()
        shot("small-today"); tap("Week"); shot("small-week"); tap("Goals"); shot("small-goals")
        app.show(GoalScreen(app, app.state.g("Spanish classes").id)); idle(); shot("small-goal")
        app.show(HoursScreen(app, false)); idle(); shot("small-hours"); app.show(ReviewScreen(app)); idle(); shot("small-review")
        app.reset(PlansScreen(app)); idle(); shot("small-plans"); app.reset(YouScreen(app)); idle(); shot("small-you"); app.show(ProfileScreen(app)); idle(); shot("small-profile"); app.reset(TodayScreen(app)); idle(); Sheets.session(app, app.planner.sessionsOn(today.plusDays(1)).first { it.goal.spec.name == "Spanish classes" }); idle(); shot("small-session"); tap("Swap with another session"); shot("small-swap"); app.closeSheet(); Sheets.session(app, app.planner.sessionsOn(today.plusDays(1)).first { it.goal.spec.name == "Spanish classes" }); idle(); tap("More"); shot("small-more"); app.closeSheet(); idle(); app.reset(PlansScreen(app)); idle(); Sheets.extraClasses(app, null); idle(); shot("small-extra")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) fun `the newer screens fit on small phones too`() {
        Store.set(context, Actions.addTodo(used(), "Post the letter to the garden club before the office closes", today)); launch(); shot("small-todo")
        app.show(GoalForm(app)); idle(); shot("small-form"); app.show(SessionsScreen(app, app.state.g("Spanish classes").id)); idle(); shot("small-sessions"); tap(texts().last { it.startsWith("Done, ") }); shot("small-sessions-done")
        app.reset(MonthScreen(app, today.withDayOfMonth(1))); idle(); shot("small-month")
        app.show(HelpScreen(app)); idle(); for (q in listOf("I can’t do a session today", "An alert didn’t come", "How do I move to a new phone?")) { tap(q); shot("small-help") }
        app.change(null) { Actions.makeHoliday(it, monday.plusDays(9), "The long festival of the garden club", today).let { x -> Actions.holidays(x, today) { h -> h.copy(calendar = HolidayCalendar.INDIA) } } }
        app.show(HolidaysScreen(app)); idle(); shot("small-holidays"); app.reset(TodayScreen(app, monday.plusDays(9))); idle(); shot("small-holiday-today"); app.reset(WeekScreen(app, app.state.settings.weekOf(monday.plusDays(9)))); idle(); shot("small-holiday-week")
        Sheets.holiday(app, monday.plusDays(10)); idle(); shot("small-holiday-sheet"); Sheets.cameUp(app, monday.plusDays(10)); idle(); shot("small-came-up"); app.closeSheet()
        app.show(GuideScreen(app, again = true)); idle(); shot("small-guide-1"); tap("Next"); shot("small-guide-2"); tap("Next"); shot("small-guide-3"); app.reset(TodayScreen(app)); idle(); Sheets.todo(app, null); idle(); shot("small-todo-sheet")
        app.reset(StartScreen(app)); idle(); shot("small-start"); app.reset(YouScreen(app)); idle(); Sheets.deleteAll(app); idle(); shot("small-delete")
    }
}
