package app.goaltracker.planner

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.AtomicFile
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.goaltracker.core.Usage
import app.goaltracker.core.UseEvent
import app.goaltracker.core.UseLimit
import app.goaltracker.core.Words
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * How long each app is on the screen, read from what Android writes down anyway. It is off until the person turns it on here
 * and in Android's settings. The numbers live in a file of their own, never in [Store], so no backup, log or error report holds them.
 */
object PhoneUse {
    private const val FILE = "phone-use.txt"
    private const val ALARM = 901
    private const val HOUR = 3_600_000L
    /** Android keeps its notes for some days, so the first look can go back this far. */
    private const val BACK = 6L

    private fun prefs(c: Context) = c.getSharedPreferences("phone-use", Context.MODE_PRIVATE)
    private fun file(c: Context) = AtomicFile(File(c.filesDir, FILE))

    /** Android's own switch. */
    fun allowed(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION") val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** The person wants it. It only counts when Android allows it too. */
    fun wanted(c: Context) = prefs(c).getBoolean("on", false)
    fun on(c: Context) = wanted(c) && allowed(c)

    fun turnOn(c: Context) { prefs(c).edit().putBoolean("on", true).apply(); if (allowed(c)) look(c) }

    /** The limits stay for the next time. The times go. */
    fun turnOff(c: Context) { val limits = read(c).limits; prefs(c).edit().clear().apply(); if (limits.isEmpty()) file(c).delete() else write(c, Usage(limits)); alarm(c, null) }

    fun forget(c: Context) { prefs(c).edit().clear().apply(); file(c).delete(); alarm(c, null) }

    fun read(c: Context): Usage = runCatching { Usage.read(file(c).readFully().decodeToString()) }.getOrDefault(Usage())

    private fun write(c: Context, u: Usage) { val f = file(c); val out = f.startWrite(); try { out.write(u.write().toByteArray()); f.finishWrite(out) } catch (e: Exception) { f.failWrite(out); throw e } }

    fun weekFrom(c: Context, day: LocalDate): LocalDate = Store.get(c).settings.weekOf(day)

    /** Counts up to now, warns when a limit is passed, and sets the time of the next look. */
    @Synchronized
    fun look(c: Context): Usage {
        if (!on(c)) { alarm(c, null); return read(c) }
        val now = System.currentTimeMillis(); val today = LocalDate.now(); val week = weekFrom(c, today); val zone = ZoneId.systemDefault()
        val old = read(c)
        // Earlier days are counted once more on the day after, when they are complete.
        val from = if (prefs(c).getString("counted", null) == "$today") today else today.minusDays(BACK)
        val several = Build.VERSION.SDK_INT >= 29
        val events = events(c, from.atStartOfDay(zone).toInstant().toEpochMilli() - 6 * HOUR, now)
        val open = Usage.open(events, now, several)
        var u = old.add(Usage.count(events, from, now, zone, several), today)
        val due = u.due(today, week, open)
        for (w in due) Alarms.showLimit(c, w, name(c, w.app))
        if (due.isNotEmpty()) u = u.told(today, week, due.map { it.app })
        if (u != old) write(c, u)
        if (from != today) prefs(c).edit().putString("counted", "$today").apply()
        alarm(c, u.nextLook(today, week, open))
        return u
    }

    @Synchronized
    fun limit(c: Context, app: String, l: UseLimit) { val today = LocalDate.now(); write(c, look(c).limit(app, l, today, weekFrom(c, today))); look(c) }

    /** Rings only while the phone is awake. With a dark screen no app is in use, so nothing is missed and the battery rests. */
    private fun alarm(c: Context, after: Long?) {
        val m = c.getSystemService(AlarmManager::class.java)
        val p = PendingIntent.getBroadcast(c, ALARM, Intent(c, AlertReceiver::class.java).setAction("use"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (after == null) { m.cancel(p); return }
        val at = System.currentTimeMillis() + after
        if (Alarms.exactAllowed(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC, at, p) else m.setAndAllowWhileIdle(AlarmManager.RTC, at, p)
    }

    private fun events(c: Context, from: Long, to: Long): List<UseEvent> {
        val found = runCatching { c.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) }.getOrNull() ?: return emptyList()
        val hidden = homes(c)
        val out = ArrayList<UseEvent>(); val e = UsageEvents.Event()
        while (found.hasNextEvent()) {
            found.getNextEvent(e)
            val kind = when (e.eventType) { OPENED -> UseEvent.Kind.OPEN; PAUSED, STOPPED, DESTROYED -> UseEvent.Kind.CLOSE; DARK, OFF, STARTED -> UseEvent.Kind.DARK; else -> continue }
            val app = if (kind == UseEvent.Kind.DARK) "" else e.packageName ?: continue
            out += UseEvent(e.timeStamp, kind, app, e.className ?: "")
        }
        // The home screen isn't an app anyone wastes time in, but opening it does end the app before on older Android.
        return if (Build.VERSION.SDK_INT >= 29) out.filter { it.app !in hidden } else out
    }

    /** Android's settings hold a stand-in home screen for the first seconds after a start, with a priority below zero. Settings are an app like any other. */
    private fun homes(c: Context): Set<String> = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).filter { it.priority >= 0 }.map { it.activityInfo.packageName }.toSet()

    /** Every app with an icon, by name. */
    fun apps(c: Context): List<Pair<String, String>> = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.distinct().filter { it != c.packageName }.map { it to name(c, it) }.sortedBy { it.second.lowercase() }

    /** What to show: apps with an icon, or gone from the phone, but not Android's own windows and home screens. */
    fun shown(c: Context, all: Map<String, Long>): List<Pair<String, Long>> {
        val icons = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet(); val homes = homes(c)
        return all.entries.filter { it.key in icons && it.key !in homes && it.value >= Usage.MINUTE }.sortedByDescending { it.value }.map { it.key to it.value }
    }

    fun name(c: Context, app: String): String = runCatching { c.packageManager.run { getApplicationLabel(getApplicationInfo(app, 0)).toString() } }.getOrDefault(app)

    /** Android's page for this switch. Some phones open the list of all apps instead. */
    fun openSetting(app: MainActivity) {
        prefs(app).edit().putBoolean("on", true).apply()
        val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        for (x in listOf(Intent(i).setData(Uri.parse("package:${app.packageName}")), i)) try { app.startActivity(x); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        app.toast("Open your phone’s settings and search for “usage access”.")
    }

    // Android's numbers for what happened. Some have no public name in every version.
    private const val OPENED = 1
    private const val PAUSED = 2
    private const val DARK = 16
    private const val STOPPED = 23
    private const val DESTROYED = 24
    private const val OFF = 26
    private const val STARTED = 27
}

/** The time in each app, for a day or a week, with the limits. */
class PhoneUseScreen(app: MainActivity) : Screen(app) {
    private var weekly = false
    private var day: LocalDate = LocalDate.now()

    private fun time(ms: Long) = Words.length((ms / Usage.MINUTE).toInt())

    override fun build(): View = if (PhoneUse.on(app)) times() else start()

    private fun start(): View = ui.run {
        val body = column().apply {
            add(text("See how long you spend in each app. Set a limit for the ones that take too much of your day, and get a warning when you pass it."))
            add(column(text("Only on this phone", 17f, Weight.BOLD), text("The times are never sent anywhere, and they are not in your backups. It stays off until you turn it on, and you can stop at any time."), gap = 4).box(Colors.PALE, 18).pad(16, 14), 14)
            add(heading("How to turn it on"), 22)
            add(text("Tap the button. Android opens its list for “usage access”. Choose Goal Tracker there, switch it on, and come back."), 6)
            add(main("Open the setting") { PhoneUse.openSetting(app) }, 14)
            if (Build.VERSION.SDK_INT >= 33) add(column(text("Does Android say “Restricted setting”?", 17f, Weight.BOLD),
                text("Newer phones do that for apps that don’t come from the Play Store. After you have seen that message:"),
                text("1. Open the app’s info with the button below."), text("2. Tap the three dots at the top, then “Allow restricted settings”."), text("3. Come back here and open the setting again."),
                second("Open the app’s info") { app.openAppSettings() }.top(6), gap = 6).box(Colors.CREAM, 18, Colors.LINE).pad(16, 14), 20)
            if (PhoneUse.wanted(app)) add(note("Android’s switch is still off, so nothing is counted yet."), 14)
        }
        frame("Phone use", null, body, back = app::back)
    }

    private fun times(): View = ui.run {
        val u = PhoneUse.look(app); val now = LocalDate.now()
        val week = PhoneUse.weekFrom(app, day); val end = minOf(week.plusDays(6), now)
        val all = if (weekly) u.total(week, end) else u.on(day)
        val list = PhoneUse.shown(app, all); val sum = list.sumOf { it.second }
        val body = column().apply {
            add(choice(listOf(false to "Day", true to "Week"), weekly) { w -> weekly = w; app.refresh() })
            val first = u.days.keys.minOrNull() ?: now
            val before = if (weekly) week.minusDays(1) else day.minusDays(1); val after = if (weekly) week.plusDays(7) else day.plusDays(1)
            if (before >= first || after <= now) add(row(if (before >= first) second(if (weekly) "Week before" else "Day before") { day = before; app.refresh() }.grow() else null, if (after <= now) second(if (weekly) "Week after" else "Day after") { day = after; app.refresh() }.grow() else null, gap = 8), 10)
            add(column(text(if (sum < Usage.MINUTE) "0 min" else time(sum), 34f, Weight.HEAVY), text(if (weekly) (if (end == now) "in your apps this week" else "in your apps that week") else if (day == now) "in your apps today" else "in your apps that day")).box(Colors.ACCENT, 20).pad(18, 14), 12)
            if (list.isEmpty()) add(text("Nothing over a minute yet."), 14)
            val most = list.firstOrNull()?.second ?: 1
            for ((a, t) in list) add(line(a, t, most, u, now), 4)

            val rest = u.limits.keys.filter { a -> list.none { it.first == a } }.map { it to PhoneUse.name(app, it) }.sortedBy { it.second.lowercase() }
            if (rest.isNotEmpty()) { add(heading("Other limits"), 22); for ((a, n) in rest) add(setting(n, limits(u.limits.getValue(a))) { limit(a) }, 8) }
            add(main("Set a limit for an app") { pick() }, 20)
            if (u.limits.isNotEmpty()) add(note(if (Alarms.canShowLimits(app)) "The warning comes while you are still in the app, usually within a minute. The app isn’t blocked." else "Notifications are off for Goal Tracker, so no warning can come."), 10)
            if (u.limits.isNotEmpty() && !Alarms.canShowLimits(app)) add(second("Turn notifications on") { app.openSounds() }, 8)
            add(second("Turn it off") { off() }, 10)
        }
        frame("Phone use", if (weekly) (if (week == end) Words.dateLong(week) else "${Words.date(week)} to ${Words.date(end)}") else if (day == now) "Today" else Words.dateLong(day), body, back = app::back)
    }

    private fun limits(l: UseLimit) = listOfNotNull(l.day?.let { "${Words.length(it)} a day" }, l.week?.let { "${Words.length(it)} a week" }).joinToString(", ")

    private fun line(a: String, t: Long, most: Long, u: Usage, now: LocalDate): View = ui.run {
        val name = PhoneUse.name(app, a); val l = u.limits[a]
        // A day is held against the limit for the day, and a week against the one for the week.
        val max = if (weekly) l?.week else l?.day; val used = (t / Usage.MINUTE).toInt(); val over = max != null && used >= max
        val said = when { l == null -> null; max == null -> "Limit ${limits(l)}"; used > max -> "${Words.length(used - max)} over your limit of ${Words.length(max)}"; over -> "At your limit of ${Words.length(max)}"
            (if (weekly) day.let { PhoneUse.weekFrom(app, now) == PhoneUse.weekFrom(app, it) } else day == now) -> "${Words.length(max - used)} left of ${Words.length(max)}"; else -> "Under your limit of ${Words.length(max)}" }
        column(row(text(name, 16f, Weight.BOLD).grow(), text(time(t), 16f, Weight.BOLD).fit()), bar(listOf((if (over) Colors.RED else Colors.VIVID) to t.toFloat()), most.toFloat(), 10), said?.let { text(it, 14f, if (over) Weight.BOLD else Weight.REGULAR, if (over) Colors.RED else Colors.MUTED) }, gap = 6)
            .pad(0, 9).tap(listOfNotNull(name, time(t), said).joinToString(", ")) { limit(a) }
    }

    private fun sheet(build: Ui.() -> View) = app.openSheet(ui.run { build().pad(20, 22) })

    /** The limits of one app. They start with a suggestion, and nothing is kept before "Save". */
    private fun limit(a: String) {
        val l = PhoneUse.read(app).limits[a]; var perDay = l?.day; var perWeek = l?.week; val name = PhoneUse.name(app, a)
        fun draw(): Unit = sheet {
            column(title(name), text("You get a warning when you pass a limit, and again after every ${Usage.AGAIN} minutes more. The app stays open: you decide."),
                toggle("Limit for a day", perDay != null) { on -> perDay = if (on) 30 else null; draw() }.top(10), perDay?.let { n -> stepper("Each day", n, 5..720, 5, Words::length) { perDay = it } },
                toggle("Limit for a week", perWeek != null) { on -> perWeek = if (on) 210 else null; draw() }.top(8), perWeek?.let { n -> stepper("Each week", n, 15..5040, 15, Words::length) { perWeek = it } },
                main("Save") { PhoneUse.limit(app, a, UseLimit(perDay, perWeek)); app.closeSheet(); app.refresh(); if (perDay != null || perWeek != null) app.askForAlerts() }.top(14), second("Cancel") { app.closeSheet() }, gap = 8)
        }
        draw()
    }

    private fun pick() = sheet {
        column(title("Which app?"), gap = 4).apply { for ((a, n) in PhoneUse.apps(app)) add(text(n, 16.5f, Weight.SEMI).apply { minHeight = dp(48); gravity = android.view.Gravity.CENTER_VERTICAL }.tap(n) { limit(a) }, 2); add(second("Cancel") { app.closeSheet() }, 12) }
    }

    private fun off() = sheet {
        column(title("Turn off phone use?"), text("The times on this phone are deleted, and no warning comes. Your limits stay for the next time. Android’s own switch for usage access stays on until you turn it off there."),
            main("Turn it off") { PhoneUse.turnOff(app); app.back(); app.back() }.top(12), second("Cancel") { app.closeSheet() }, gap = 8)
    }
}
