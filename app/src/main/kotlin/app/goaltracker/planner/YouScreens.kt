package app.goaltracker.planner

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.goaltracker.core.Accent
import app.goaltracker.core.Cards
import app.goaltracker.core.JobStage
import app.goaltracker.core.Look
import app.goaltracker.core.Profile
import app.goaltracker.core.Range
import app.goaltracker.core.Settings
import app.goaltracker.core.TextSize
import app.goaltracker.core.Theme
import app.goaltracker.core.Updates
import app.goaltracker.core.Words
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate

/** The person: who they are, their plans, what they have done, the tools, and the way to each group of settings. Nothing here leaves the phone. */
class YouScreen(app: MainActivity) : Screen(app) {
    override val tab = Icon.YOU

    override fun build(): View = ui.run {
        val p = state.profile
        val body = column().apply {
            val left = p.date?.let { it.toEpochDay() - today.toEpochDay() }
            val goal = listOfNotNull(p.goal.ifEmpty { null }, p.date?.let { d -> Words.dateYear(d, today) + when { left!! > 1 -> ", in $left days"; left == 1L -> ", tomorrow"; left == 0L -> ", today"; else -> "" } }).joinToString("\n")
            add(row(avatar(app, p, 64), column(text(p.name.ifEmpty { "Add your name" }, 20f, Weight.HEAVY), text(goal.ifEmpty { "And your main goal, if you like" }, 15f), gap = 2).grow(), icon(Icon.NEXT, Colors.INK, 20), gap = 14)
                .box(Colors.ACCENT, 20).pad(16, 16).tap("Your profile") { app.show(ProfileScreen(app)) })
            val plans = state.plans.size
            add(row(icon(Icon.PLANS), column(text("Plans", 17f, Weight.BOLD), text(if (plans == 0) "Add your first plan" else "Upload, add or remove", 14.5f), gap = 1).grow(), if (plans > 0) pill("$plans", Colors.CARD).fit() else null, icon(Icon.NEXT, Colors.INK, 20), gap = 14)
                .box(Colors.PALE, 20).pad(16, 14).tap("Plans") { app.show(PlansScreen(app)) }, 10)
            val t = planner.totals()
            val numbers = listOf(number(t.sessions, if (t.sessions == 1) "session done" else "sessions done"), number(t.minutes / 60, if (t.minutes / 60 == 1) "hour" else "hours"), number(t.goals, if (t.goals == 1) "goal finished" else "goals finished"))
            // Side by side, or under each other when the text is large.
            add(if (bigText) column(*numbers.onEach { it.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }.toTypedArray(), gap = 8) else row(*numbers.toTypedArray(), gap = 8), 10)

            add(heading("Tools"), 24)
            val due = Cards.due(state, today).size; val open = state.jobs.count { it.stage != JobStage.OVER }
            add(group(
                entry(Icon.CARDS, "Flashcards", when { state.cards.isEmpty() -> "None yet"; due == 0 -> "Nothing today"; else -> "$due for today" }) { app.show(CardsScreen(app)) },
                entry(Icon.WORK, "Applications", if (state.jobs.isEmpty()) "None yet" else "$open open") { app.show(JobsScreen(app)) },
                entry(Icon.PHONE, "Phone use", if (PhoneUse.on(app)) "Time in your apps" else "Off") { app.show(PhoneUseScreen(app)) }), 8)

            add(heading("Settings"), 24)
            val ready = if (Updater.available(app)) Updater.pending(app) else null
            add(group(
                entry(Icon.TODAY, "Your day", "Hours, days off, holidays, clock") { app.show(DaySettingsScreen(app)) },
                entry(Icon.LOOK, "Appearance", "Day layout, theme, colour, text size") { app.show(AppearanceScreen(app)) },
                entry(Icon.BELL, "Alerts", "Sessions, morning, evening, quiet hours") { app.show(AlertSettingsScreen(app)) },
                AutoBackup.failed(app).let { bad -> entry(Icon.SAVE, "Backup and data", if (bad) "The automatic backup stopped" else "Save, restore, delete", if (bad) Colors.RED else Colors.MUTED) { app.show(DataScreen(app)) } },
                entry(Icon.HELP, "Help and about", if (ready != null) "Version ${ready.name} is ready" else "Answers, updates, version ${app.version()}", if (ready != null) Colors.INK else Colors.MUTED) { app.show(MoreScreen(app)) }), 8)
        }
        frame("You", null, body)
    }

    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("profile", Context.MODE_PRIVATE)
        fun asksName(app: MainActivity) = app.state.profile.name.isEmpty() && !prefs(app).getBoolean("asked", false)
        fun nameAsked(c: Context) = prefs(c).edit().putBoolean("asked", true).apply()
    }

    private fun number(n: Int, what: String) = ui.run { column(text("$n", 26f, Weight.HEAVY), text(what, 13f)).box(Colors.PALE, 16).pad(12, 10).apply { layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f) } }
}

/** Everything about the shape of a day. */
class DaySettingsScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val s = state.settings
        fun set(change: (Settings) -> Settings) = app.change(null) { it.copy(settings = change(it.settings)) }
        frame("Your day", null, column(
            group(setting("Hours and days off", "Sleep, office") { app.show(HoursScreen(app, false)) }, setting("Holidays", s.calendar?.label ?: "None") { app.show(HolidaysScreen(app)) }),
            group(choices("First day of the week", listOf(DayOfWeek.MONDAY to "Mon", DayOfWeek.SATURDAY to "Sat", DayOfWeek.SUNDAY to "Sun"), s.weekStart) { d -> set { it.copy(weekStart = d) } },
                choices("Clock", listOf(false to "6:30 PM", true to "18:30"), s.clock24) { on -> set { it.copy(clock24 = on) } }), gap = 14), back = app::back)
    }
}

/** How the app looks. */
class AppearanceScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        fun look(change: (Look) -> Look) = app.change(null) { it.copy(look = change(it.look)) }
        val colours = Flow(app, 8, 8).apply { for (a in Accent.entries) if (a != Accent.PHONE) addView(swatch(a) { look { it.copy(accent = a) } }) else if (Build.VERSION.SDK_INT >= 31) addView((if (state.look.accent == a) pill(a.label, Colors.INK, Colors.ON_INK) { } else pill(a.label, Colors.CARD) { look { it.copy(accent = a) } }).apply { isSelected = state.look.accent == a }) }
        val widgets = AppWidgetManager.getInstance(app)
        frame("Appearance", null, column(
            group(setting("Day layout", state.look.day.label) { Sheets.layouts(app) }),
            group(choices("Theme", listOf(Theme.PHONE to "As my phone", Theme.LIGHT to "Light", Theme.DARK to "Dark"), state.look.theme) { t -> look { it.copy(theme = t) } },
                column(text("Colour", 16f, Weight.BOLD), colours, gap = 8).pad(16, 12),
                choices("Text size", TextSize.entries.map { it to it.label }, state.look.text) { t -> look { it.copy(text = t) } }),
            if (widgets?.isRequestPinAppWidgetSupported == true) group(setting("Home screen", "Add the next session") { widgets.requestPinAppWidget(ComponentName(app, NextWidget::class.java), null, null) }) else null, gap = 14), back = app::back)
    }

    private fun swatch(a: Accent, action: () -> Unit) = ui.run {
        val on = state.look.accent == a
        FrameLayout(app).apply {
            background = shape(Colors.PAPER, 24, if (on) Colors.INK else Colors.LINE, if (on) 3 else 1); pad(6, 6)
            addView(View(app).apply { background = shape(Colors.full(a.color), 20) }, FrameLayout.LayoutParams(dp(36), dp(36)))
            isSelected = on
        }.tap("${a.label}${if (on) ", chosen" else ""}", action)
    }
}

/** Every message the app can send, and when it stays silent. */
class AlertSettingsScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val s = state.settings
        fun set(change: (Settings) -> Settings) = app.change(null) { it.copy(settings = change(it.settings)) }
        val body = column().apply {
            add(heading("Each session"))
            add(group(stepper("Alert before", s.alertMinutes, 0..60, 5, { if (it == 0) "at start" else "$it min" }) { n -> set { it.copy(alertMinutes = n) } },
                toggle("Ask me after each session", s.askAfter) { on -> set { it.copy(askAfter = on) } }), 8)
            add(heading("Each day"), 22)
            add(group(toggle("Plan of the day in the morning", s.morning != null) { on -> set { it.copy(morning = if (on) it.sleep.to else null) }; app.refresh() },
                s.morning?.let { m -> setting("It comes at", Words.time(m)) { pickTime(m) { t -> set { it.copy(morning = t) } } } },
                toggle("Three questions in the evening", s.evening != null) { on -> set { it.copy(evening = if (on) (it.sleep.from - 30 + 1440) % 1440 else null) }; app.refresh() },
                s.evening?.let { m -> setting("They come at", Words.time(m)) { pickTime(m) { t -> set { it.copy(evening = t) } } } }), 8)
            if (s.evening != null) add(second("Answer them now") { app.show(EveningScreen(app)) }, 8)
            add(heading("Silence and sound"), 22)
            add(group(setting("Quiet hours", s.quiet?.let { "${Words.time(it.from)} to ${Words.time(it.to)}" } ?: "Off") { Sheets.quiet(app) },
                setting("Sound and vibration", "In your phone’s settings") { app.openSounds() }), 8)
        }
        frame("Alerts", null, body, back = app::back)
    }
}

/** Keeping, bringing back and deleting what is in the app. */
class DataScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        frame("Backup and data", null, column(
            group(setting("Automatic backup", when { AutoBackup.failed(app) -> "Stopped"; AutoBackup.folder(app) == null -> "Off"; AutoBackup.savedOn(app) == today -> "Saved today"; else -> "On" }) { Sheets.backups(app) }),
            group(setting("Save a backup", "All plans and marks") { app.saveBackup() }, setting("Restore a backup", "Replaces what is here") { app.pickBackup() }),
            group(setting("Delete everything", "Start again", Colors.RED) { Sheets.deleteAll(app) }),
            note("Everything is on this phone only. A backup is a file that you keep where you like."), gap = 14), back = app::back)
    }
}

/** What is about the app itself. */
class MoreScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        frame("Help and about", null, group(
            setting("Help", "Questions and answers") { app.show(HelpScreen(app)) },
            if (Updater.available(app)) setting("App updates", Updater.pending(app)?.let { "Version ${it.name} is ready" } ?: "You have ${app.version()}") { app.show(UpdateScreen(app)); Updater.check(app) } else null,
            setting("About", "Version ${app.version()}") { app.show(AboutScreen(app)) }), back = app::back)
    }
}

/** The picture, or the first letter of the name. */
fun Ui.avatar(app: MainActivity, p: Profile, size: Int): View {
    val pic = p.picture?.let { Pictures.read(it) }
    val v: View = if (pic != null) ImageView(app).apply { setImageBitmap(pic) }
    else FrameLayout(app).apply {
        background = shape(Colors.CARD, size / 2)
        addView(if (p.name.isEmpty()) icon(Icon.YOU, Colors.INK, size / 2) else text(p.name.take(1).uppercase(), size / 2.4f, Weight.HEAVY), FrameLayout.LayoutParams(if (p.name.isEmpty()) dp(size / 2) else WRAP_CONTENT, if (p.name.isEmpty()) dp(size / 2) else WRAP_CONTENT, Gravity.CENTER))
    }
    v.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    return v
}

/** Everything here is optional. It is saved with the plans, so a backup holds it too. */
class ProfileScreen(app: MainActivity) : Screen(app) {
    // Kept here while the person types, because the picture and the date come from other windows.
    private var draft = app.state.profile

    fun picture(data: String) { draft = draft.copy(picture = data); app.refresh() }

    override fun build(): View = ui.run {
        val body = column(gap = 10).apply {
            add(row(avatar(app, draft, 88), column(second(if (draft.picture == null) "Choose a picture" else "Another picture") { app.pickPicture() }, if (draft.picture != null) second("Remove it") { draft = draft.copy(picture = null); app.refresh() } else null, gap = 8).grow(), gap = 16))
            add(text("Name", 15f, Weight.SEMI), 18)
            add(field("What should the app call you?", draft.name, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) { draft = draft.copy(name = it) }, 6)
            add(text("Your main goal", 15f, Weight.SEMI), 16)
            add(field("For example, pass the exam", draft.goal) { draft = draft.copy(goal = it) }, 6)
            add(setting("By", draft.date?.let { Words.dateYear(it, today) } ?: "No date") { pickDate(draft.date ?: today.plusMonths(3), today) { draft = draft.copy(date = it); app.refresh() } }, 12)
            if (draft.date != null) add(second("No date") { draft = draft.copy(date = null); app.refresh() }, 8)
            add(note("All of this is optional. It stays on this phone and in your backup files."), 14)
        }
        frame("Your profile", null, body, main("Save") { val d = draft.copy(name = draft.name.trim(), goal = draft.goal.trim()); app.back(); app.change("Profile saved") { it.copy(profile = d) } }, app::back)
    }
}

class AboutScreen(app: MainActivity) : Screen(app) {
    override fun build(): View = ui.run {
        val repo = Updates.repo(app.asset("updates.txt"))
        frame("About", null, column(
            column(text("Goal Tracker", 24f, Weight.HEAVY), text("Version ${app.version()}")).box(Colors.ACCENT, 20).pad(18, 16),
            text("It turns your plan into a day with set times, and shows how far each finish date moves."),
            note("Your plans, marks and profile stay on this phone. There is no account, no ads and no tracking. The app goes online only to read plans and its own updates from GitHub."),
            note("Phone use is off until you turn it on. Its times stay on this phone too, and are not in the backups."),
            if (repo == null) null else setting("Code and versions", "On GitHub") { app.openWeb("https://github.com/$repo") },
            note("Font: Figtree, under the SIL Open Font License."), gap = 14), back = app::back)
    }
}

/** Profile pictures as text, small enough to be saved with everything else. */
object Pictures {
    private const val SIDE = 256

    fun load(c: Context, uri: Uri): String {
        val big = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(maxOf(1, minOf(info.size.width, info.size.height) / SIDE))
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            o.inJustDecodeBounds = false; o.inSampleSize = maxOf(1, minOf(o.outWidth, o.outHeight) / SIDE)
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }!!
        }
        return write(big)
    }

    /** The middle square, made small. */
    fun write(b: Bitmap): String {
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        val out = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(square, SIDE, SIDE, true).compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** The picture as a circle. */
    fun read(s: String): Bitmap? = runCatching {
        val b = Base64.decode(s, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        Bitmap.createBitmap(b.width, b.width, Bitmap.Config.ARGB_8888).also { Canvas(it).drawCircle(b.width / 2f, b.width / 2f, b.width / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }) }
    }.getOrNull()
}
