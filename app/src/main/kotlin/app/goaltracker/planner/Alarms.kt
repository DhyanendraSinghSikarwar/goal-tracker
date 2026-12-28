package app.goaltracker.planner

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.goaltracker.core.Actions
import app.goaltracker.core.Alert
import app.goaltracker.core.Alerts
import app.goaltracker.core.AppState
import app.goaltracker.core.Planner
import app.goaltracker.core.Release
import app.goaltracker.core.Status
import app.goaltracker.core.UseWarning
import app.goaltracker.core.Words
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Sets one alarm per coming alert. Everything is set again whenever the schedule changes. */
object Alarms {
    private const val SOON = "before"
    private const val LATER = "after"
    private const val NEW = "versions"
    private const val TIMER = "timer"
    private const val QUIET = "quiet"
    private const val LIMIT = "limits"
    private const val MAX = 60

    fun createChannels(context: Context) {
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(SOON, "Before a session", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel(LATER, "After a session", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(TIMER, "Timer", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel(NEW, "New versions of the app", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(LIMIT, "Time limits for apps", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel(QUIET, "In your quiet hours", NotificationManager.IMPORTANCE_LOW))
    }

    fun exactAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun reschedule(context: Context, state: AppState) {
        val now = LocalDateTime.now()
        val alerts = if (state.setUp) Alerts.upcoming(Planner(state, now.toLocalDate()), now, max = MAX - 1) else emptyList()
        val manager = context.getSystemService(AlarmManager::class.java)
        val exact = exactAllowed(context)
        for (i in 0 until MAX) {
            val a = alerts.getOrNull(i)
            if (a == null) {
                PendingIntent.getBroadcast(context, i, Intent(context, AlertReceiver::class.java), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { manager.cancel(it); it.cancel() }
                continue
            }
            val intent = Intent(context, AlertReceiver::class.java).putExtra("key", a.key).putExtra("kind", a.kind.name).putExtra("title", a.title)
                .putExtra("text", a.text).putExtra("slot", a.slot).putExtra("short", a.shortMinutes ?: 0)
            val pending = PendingIntent.getBroadcast(context, i, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val at = a.time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun show(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val kind = Alert.Kind.valueOf(intent.getStringExtra("kind") ?: return)
        val slot = intent.getStringExtra("slot")
        val mark = slot?.let { Store.get(context).marks[it] }
        // Already answered in the app: nothing left to say.
        if (mark != null && !(kind == Alert.Kind.BACKUP && mark.status == Status.MISSED)) return
        // The timer asks at its own end.
        if (kind == Alert.Kind.ASK && Focus.current(context)?.slot == slot) return
        val short = intent.getIntExtra("short", 0)
        val now = LocalDateTime.now()
        val n = builder(context, if (Store.get(context).settings.quietAt(now.hour * 60 + now.minute)) QUIET else if (kind == Alert.Kind.START || kind == Alert.Kind.BACKUP) SOON else LATER)
            .setContentTitle(intent.getStringExtra("title")).setContentText(intent.getStringExtra("text"))
            .setStyle(Notification.BigTextStyle().bigText(intent.getStringExtra("text")))
            .setContentIntent(open(context, if (kind == Alert.Kind.REVIEW) "review" else if (kind == Alert.Kind.EVENING) "evening" else if ((kind == Alert.Kind.START || kind == Alert.Kind.ASK) && slot != null) "session:$slot" else "today"))
        if (slot != null) when (kind) {
            Alert.Kind.START -> {
                n.addAction(action("Start", open(context, "timer:$slot")))
                if (short > 0) n.addAction(action("$short min only", answer(context, slot, Status.SHORT)))
                n.addAction(action("Can’t", answer(context, slot, Status.MISSED)))
            }
            Alert.Kind.ASK -> {
                val habit = Store.get(context).goal(slot.substringBefore('|').toInt())?.isHabit != false
                n.addAction(action(if (habit) "Yes" else "Yes, completed", answer(context, slot, Status.DONE)))
                if (!habit) n.addAction(action("Continue next time", answer(context, slot, Status.PART)))
                n.addAction(action("Missed", answer(context, slot, Status.MISSED)))
            }
            Alert.Kind.BACKUP -> n.addAction(action("Did it", answer(context, slot, Status.SHORT)))
            else -> Unit
        }
        post(context, tag(slot ?: key), n.build())
    }

    /** One notification per session: the question afterwards replaces the alert before. */
    private fun tag(key: String) = "session|$key"

    /** Asks about one session now, as at the end of its timer. */
    fun ask(context: Context, slot: String) {
        val today = LocalDate.now()
        val planner = Planner(Store.get(context), today)
        val s = (0L..1L).firstNotNullOfOrNull { n -> planner.sessionsOn(today.minusDays(n)).firstOrNull { it.slot == slot } } ?: return
        show(context, Intent().putExtra("key", "ask|$slot").putExtra("kind", Alert.Kind.ASK.name).putExtra("title", Alerts.question(s)).putExtra("text", listOfNotNull(Alerts.label(s), s.title).joinToString(". ")).putExtra("slot", slot))
    }

    /** The running timer among the notifications and on the lock screen. Null takes it away. */
    fun showTimer(context: Context, r: Focus.Run?) {
        val m = context.getSystemService(NotificationManager::class.java)
        if (r == null) { m.cancel(TIMER, 1); return }
        m.cancel(tag(r.slot), 1)
        val n = builder(context, TIMER).setContentTitle(r.name).setAutoCancel(false).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS).setContentIntent(open(context, "timer:${r.slot}"))
        if (r.paused) n.setContentText("Paused").setShowWhen(false) else n.setContentText("Time left").setShowWhen(true).setWhen(r.end).setUsesChronometer(true).setChronometerCountDown(true)
        m.notify(TIMER, 1, n.build())
    }

    /** Says that a new version is out. Null takes the message away. False when Android would not show it. */
    fun showUpdate(context: Context, r: Release?): Boolean {
        val m = context.getSystemService(NotificationManager::class.java)
        if (r == null) { m.cancel(NEW, 1); return true }
        if (!m.areNotificationsEnabled()) return false
        val go = open(context, "update")
        post(context, NEW, builder(context, NEW).setCategory(Notification.CATEGORY_RECOMMENDATION).setContentTitle("Version ${r.name} is out").setContentText(r.notes.firstOrNull() ?: "Your plans and marks stay.")
            .setStyle(Notification.BigTextStyle().bigText(r.notes.joinToString("\n") { "• $it" }.ifEmpty { "Your plans and marks stay." })).setContentIntent(go).addAction(action("Update", go)).build())
        return true
    }

    fun canShowLimits(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).run { areNotificationsEnabled() && getNotificationChannel(LIMIT)?.importance != NotificationManager.IMPORTANCE_NONE }

    /** A limit for an app is passed. A locked screen doesn't say which app. */
    fun showLimit(context: Context, w: UseWarning, name: String) {
        val now = LocalDateTime.now(); val span = if (w.weekly) "this week" else "today"
        val text = if (w.used > w.limit) "${Words.length(w.used - w.limit)} more than you wanted. Time to stop?" else "That is all you wanted to spend there. Time to stop?"
        val quiet = Store.get(context).settings.quietAt(now.hour * 60 + now.minute)
        fun build() = builder(context, if (quiet) QUIET else LIMIT)
        post(context, "limit|${w.app}", build().setContentTitle("$name: ${Words.length(w.used)} $span").setContentText(text).setContentIntent(open(context, "use")).addAction(action("See my time", open(context, "use")))
            .setPublicVersion(build().setContentTitle("A time limit is reached").build()).build())
    }

    /** A button on a notification. It works without opening the app. */
    fun answer(context: Context, intent: Intent) {
        val slot = intent.getStringExtra("slot") ?: return
        val status = Status.valueOf(intent.getStringExtra("status") ?: return)
        val today = LocalDate.now()
        val before = Store.get(context)
        val planner = Planner(before, today)
        val session = (0L..2L).firstNotNullOfOrNull { n -> planner.sessionsOn(today.minusDays(n)).firstOrNull { it.slot == slot } }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (session == null) { manager.cancel(tag(slot), 1); return }
        val after = Store.update(context) { Actions.mark(it, session, status) }
        val goal = after.goal(session.goal.id)
        if (status != Status.MISSED && status != Status.PART || goal == null || goal.isHabit) { manager.cancel(tag(slot), 1); return }
        val f = Planner(after, today).forecast(goal)
        val text = when {
            status == Status.PART -> "You go on with it next time. " + (f.onSchedule?.let { "New finish date: ${Words.date(it)}." } ?: "")
            f.neverAtPace || f.expected == null -> "No finish date at this pace. Tap to plan it."
            f.daysLate == 0 -> "It still finishes on ${Words.date(f.expected!!)}."
            else -> "It now finishes on ${Words.date(f.expected!!)}, ${Words.count(f.daysLate, "day")} later. Tap to catch up."
        }
        post(context, tag(slot), builder(context, LATER).setContentTitle(goal.spec.name).setContentText(text).setContentIntent(open(context, "goal:${goal.id}")).build())
    }

    private fun builder(context: Context, channel: String) = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_alert)
        .setColor(Colors.INK).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)

    private fun post(context: Context, tag: String, n: Notification) = context.getSystemService(NotificationManager::class.java).notify(tag, 1, n)

    private fun action(label: String, intent: PendingIntent) = Notification.Action.Builder(null, label, intent).build()

    fun open(context: Context, where: String): PendingIntent = PendingIntent.getActivity(context, where.hashCode(),
        Intent(context, MainActivity::class.java).putExtra("open", where).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun answer(context: Context, slot: String, status: Status): PendingIntent = PendingIntent.getBroadcast(context, "$slot|$status".hashCode() or 0x40000000,
        Intent(context, AlertReceiver::class.java).setAction("answer").putExtra("slot", slot).putExtra("status", status.name), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "answer" -> Alarms.answer(context, intent)
            "timer" -> Focus.over(context)
            "use" -> PhoneUse.look(context)
            else -> { Alarms.show(context, intent); Alarms.reschedule(context, Store.get(context)); NextWidget.refresh(context) }
        }
    }
}

/** Alarms are lost on a restart, an update or a clock change. This sets them again. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.reschedule(context, Store.get(context))
        Focus.restore(context)
        PhoneUse.look(context)
        NextWidget.refresh(context)
        Updater.schedule(context)
    }
}
