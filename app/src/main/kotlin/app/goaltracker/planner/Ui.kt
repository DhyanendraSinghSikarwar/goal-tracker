package app.goaltracker.planner

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StrikethroughSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.goaltracker.core.Goal
import app.goaltracker.core.Words
import java.time.DayOfWeek
import java.time.LocalDate

object Colors {
    val INK = Color.parseColor("#17150E")
    val MUTED = Color.parseColor("#5F5B50")
    val LINE = Color.parseColor("#E4E1D8")
    val PALE = Color.parseColor("#F5F3EC")
    val YELLOW = Color.parseColor("#FFC21A")
    val CREAM = Color.parseColor("#FFF8E0")
    val RED = Color.parseColor("#C62F1B")
    val ROSE = Color.parseColor("#FBE0DB")
    val SLEEP = Color.parseColor("#39352A")
    val FIXED = Color.parseColor("#E4E1D8")
    val FIXED_DOT = Color.parseColor("#A7A293")

    class Tone(val dot: Int, val fill: Int, val text: Int)

    private fun tone(dot: String, fill: String, text: String) = Tone(Color.parseColor(dot), Color.parseColor(fill), Color.parseColor(text))

    private val TONES = listOf(
        tone("#2F66E0", "#D9E6FF", "#12347F"), tone("#0F8F7E", "#C9EDE6", "#064A41"), tone("#C92A75", "#FBD9E8", "#7A0F42"),
        tone("#E06A10", "#FFDFC4", "#7A3500"), tone("#6F5BD0", "#E3DEF8", "#3A2A8C"), tone("#5B7F16", "#E2EEC4", "#33490A"), tone("#0E7FA8", "#CDEBF6", "#07445B"),
    )

    /** Goals get a colour by their order in the app, so it never changes. */
    fun of(goal: Goal, all: List<Goal>): Tone = TONES[maxOf(0, all.indexOfFirst { it.id == goal.id }) % TONES.size]
}

enum class Weight(val file: String) { REGULAR("regular"), SEMI("semibold"), BOLD("bold"), HEAVY("extrabold") }

/** Small building blocks for screens, made from Android's own views so the app needs no libraries. */
class Ui(val context: Context) {
    private val density = context.resources.displayMetrics.density
    fun dp(v: Number): Int = (v.toFloat() * density + 0.5f).toInt()

    fun font(w: Weight): Typeface = fonts.getOrPut(w) { Files.font(context, "fonts/figtree_${w.file}.ttf") }

    fun text(value: CharSequence, size: Float = 16f, weight: Weight = Weight.REGULAR, color: Int = Colors.INK, center: Boolean = false) = TextView(context).apply {
        text = value; textSize = size; typeface = font(weight); setTextColor(color); setLineSpacing(0f, if (size >= 22) 1.0f else 1.12f)
        if (center) gravity = Gravity.CENTER_HORIZONTAL
    }

    /** Lets a screen reader jump from heading to heading. Android 8 doesn't have it. */
    private fun TextView.markHeading() { if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }

    fun title(value: String) = text(value, 26f, Weight.HEAVY).apply { letterSpacing = -0.015f; markHeading() }
    fun heading(value: String) = text(value, 17f, Weight.BOLD).apply { markHeading() }
    fun note(value: CharSequence) = text(value, 14f, color = Colors.MUTED)
    fun strike(value: String): CharSequence = SpannableStringBuilder(value).apply { setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    fun column(vararg views: View?, gap: Int = 0) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; views.filterNotNull().forEach { add(it, gap) } }

    fun LinearLayout.add(v: View, gap: Int = 0): View {
        val first = childCount == 0
        val lp = v.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(if (orientation == LinearLayout.VERTICAL) MATCH_PARENT else WRAP_CONTENT, WRAP_CONTENT)
        if (!first) if (orientation == LinearLayout.VERTICAL) lp.topMargin += dp(gap) else lp.marginStart += dp(gap)
        addView(v, lp)
        return v
    }

    fun row(vararg views: View?, gap: Int = 12) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
        views.filterNotNull().forEach { add(it, gap) }
    }

    fun <T : View> T.grow(): T = apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) }
    fun <T : View> T.top(gap: Int): T = apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(gap) } }
    fun <T : View> T.pad(h: Int, v: Int): T = apply { setPadding(dp(h), dp(v), dp(h), dp(v)) }

    fun shape(fill: Int, radius: Int, stroke: Int? = null, strokeWidth: Int = 2, dashed: Boolean = false) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat()
        if (stroke != null) if (dashed) setStroke(dp(1.5f), stroke, dp(4).toFloat(), dp(3).toFloat()) else setStroke(dp(strokeWidth), stroke)
    }

    fun <T : View> T.box(fill: Int, radius: Int = 16, stroke: Int? = null, dashed: Boolean = false): T = apply { background = shape(fill, radius, stroke, dashed = dashed) }

    fun <T : View> T.tap(label: String? = null, action: () -> Unit): T = apply {
        isClickable = true; isFocusable = true
        (background as? GradientDrawable)?.let { b -> background = RippleDrawable(ColorStateList.valueOf(0x22000000), b, null) }
        if (background == null) background = RippleDrawable(ColorStateList.valueOf(0x18000000), null, shape(Color.WHITE, 12))
        label?.let { contentDescription = it }
        setOnClickListener { action() }
    }

    fun main(label: String, action: () -> Unit) = big(label, Colors.INK, Color.WHITE, action)
    fun second(label: String, action: () -> Unit) = big(label, Colors.PALE, Colors.INK, action)
    private fun big(label: String, fill: Int, ink: Int, action: () -> Unit) = text(label, 16.5f, Weight.BOLD, ink).apply {
        gravity = Gravity.CENTER; minHeight = dp(52); box(fill, 26); pad(16, 8); tap(action = action)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    fun pill(label: String, fill: Int = Colors.PALE, ink: Int = Colors.INK, action: (() -> Unit)? = null) = text(label, 14f, Weight.BOLD, ink).apply {
        gravity = Gravity.CENTER; box(fill, 22)
        if (action == null) pad(10, 4) else { pad(18, 10); minHeight = dp(44); tap(action = action) }
    }

    fun dot(color: Int, size: Int = 12) = View(context).apply { background = shape(color, 4); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)) }
    fun line() = View(context).apply { setBackgroundColor(Colors.LINE); layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)) }
    fun space(h: Int) = View(context).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(h)) }

    /** A row with a name on the left and its value on the right, that opens something. */
    fun setting(name: String, value: CharSequence, action: () -> Unit) = row(text(name, 16f, Weight.BOLD), text(value, 16f).apply { gravity = Gravity.END }.grow())
        .box(Colors.PALE, 14).pad(16, 14).tap("$name, $value", action)

    /** A bar made of coloured parts. Shares are of [total]. */
    fun bar(parts: List<Pair<Int, Float>>, total: Float, height: Int = 16): View = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clip = Path()
        override fun onDraw(c: Canvas) {
            val r = RectF(0f, 0f, width.toFloat(), this.height.toFloat())
            clip.reset(); clip.addRoundRect(r, r.height() / 2, r.height() / 2, Path.Direction.CW); c.clipPath(clip)
            c.drawColor(Colors.PALE)
            var x = 0f
            for ((color, share) in parts) { val w = if (total <= 0) 0f else share / total * width; paint.color = color; c.drawRect(x, 0f, x + w, r.bottom, paint); x += w }
        }
    }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(height)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun fade(color: Int, alpha: Float) = Color.rgb((Color.red(color) * alpha + 255 * (1 - alpha)).toInt(), (Color.green(color) * alpha + 255 * (1 - alpha)).toInt(), (Color.blue(color) * alpha + 255 * (1 - alpha)).toInt())

    fun icon(kind: Icon, color: Int = Colors.INK, size: Int = 24, width: Float = 2f): View = object : View(context) {
        private val d = IconDrawable(kind, color, width)
        override fun onDraw(c: Canvas) { d.setBounds(0, 0, this.width, height); d.draw(c) }
    }.apply { layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun scroll(content: View) = ScrollView(context).apply { isFillViewport = true; clipToPadding = false; addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }

    // ---- inputs ----

    fun field(hint: String, value: String = "", lines: Int = 1, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, typed: (String) -> Unit = {}) = EditText(context).apply {
        setText(value); this.hint = hint; textSize = 16f; typeface = font(Weight.REGULAR); setTextColor(Colors.INK); setHintTextColor(Colors.MUTED)
        box(Color.WHITE, 14, Colors.INK); pad(16, 13)
        inputType = if (lines > 1) type or InputType.TYPE_TEXT_FLAG_MULTI_LINE else type
        if (lines > 1) { minLines = lines; gravity = Gravity.TOP } else isSingleLine = true
        // Kept as it is typed, because the screen is drawn again when the person returns from another app.
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) = typed(s.toString())
        })
    }

    fun stepper(name: String, start: Int, range: IntRange, step: Int = 1, show: (Int) -> String = { "$it" }, change: (Int) -> Unit): View {
        var n = start
        val value = text(show(n), 17f, Weight.BOLD, center = true).apply { minWidth = dp(76); gravity = Gravity.CENTER }
        fun button(sign: String, by: Int, say: String) = text(sign, 22f, Weight.BOLD).apply {
            gravity = Gravity.CENTER; box(Color.WHITE, 22); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            tap(say) { n = (n + by).coerceIn(range); value.text = show(n); change(n) }
        }
        return row(text(name, 16f, Weight.BOLD).grow(), button("–", -step, "Less, $name"), value, button("+", step, "More, $name"), gap = 4).box(Colors.PALE, 14).pad(16, 6)
    }

    fun dayPicker(start: Set<DayOfWeek>, change: (Set<DayOfWeek>) -> Unit): View {
        var on = start
        val r = LinearLayout(context)
        for (d in DayOfWeek.entries) {
            val v = text(Words.day(d).take(2), 14.5f, Weight.BOLD).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).also { if (d != DayOfWeek.MONDAY) it.marginStart = dp(5) } }
            fun paint() { v.box(if (d in on) Colors.INK else Colors.PALE, 14); v.setTextColor(if (d in on) Color.WHITE else Colors.INK); v.isSelected = d in on; v.tap(Words.dayLong(d)) { on = if (d in on) on - d else on + d; paint(); change(on) } }
            paint(); r.addView(v)
        }
        return r
    }

    /** One choice out of a few, side by side. */
    fun <T> choice(options: List<Pair<T, String>>, start: T, change: (T) -> Unit): View {
        val r = LinearLayout(context).apply { box(Colors.PALE, 24); pad(4, 4) }
        val views = options.map { (v, label) -> v to text(label, 15f, Weight.BOLD).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f) } }
        fun paint(now: T) { for ((v, t) in views) { val sel = v == now; t.box(if (sel) Colors.INK else Colors.PALE, 22); t.setTextColor(if (sel) Color.WHITE else Colors.INK); t.isSelected = sel; t.tap { paint(v); change(v) } } }
        paint(start); views.forEach { r.addView(it.second) }
        return r
    }

    fun toggle(name: String, start: Boolean, change: (Boolean) -> Unit): View {
        var on = start
        val state = text("", 15f, Weight.BOLD).apply { gravity = Gravity.CENTER; minWidth = dp(56) }
        val r = row(text(name, 16f, Weight.BOLD).grow(), state).box(Colors.PALE, 14).pad(16, 10)
        fun paint() { state.text = if (on) "On" else "Off"; state.box(if (on) Colors.INK else Color.WHITE, 18); state.pad(12, 8); state.setTextColor(if (on) Color.WHITE else Colors.INK); r.contentDescription = "$name, ${state.text}" }
        paint(); r.tap { on = !on; paint(); change(on) }
        return r
    }

    fun pickTime(start: Int, done: (Int) -> Unit) = TimePickerDialog(context, { _, h, m -> done(h * 60 + m) }, start / 60 % 24, start % 60, Words.clock24).show()

    fun pickDate(start: LocalDate, min: LocalDate? = null, done: (LocalDate) -> Unit) = DatePickerDialog(context, { _, y, m, d -> done(LocalDate.of(y, m + 1, d)) }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
        min?.let { datePicker.minDate = it.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
    }.show()

    companion object {
        private val fonts = HashMap<Weight, Typeface>()
    }
}

enum class Icon(val path: String) {
    UPLOAD("M12 16V4M7 9l5-5 5 5M4 20h16"), PASTE("M9 4h6v4H9zM15 6h4v14H5V6h4M9 13h6M9 17h4"), CLOUD("M4 6h16M4 12h10M4 18h7M19 13v7M16 17l3 3 3-3"), PAGE("M6 3h8l4 4v14H6zM14 3v4h4"),
    TODAY("M4 6h16v14H4zM4 10h16M9 3v4M15 3v4"), WEEK("M5 5v14M12 5v14M19 5v14"), GOALS("M4 19l6-7 4 4 6-10"), PLANS("M6 3h8l4 4v14H6zM9 12h6M9 16h6"),
    YES("M4 13l5 5L20 6"), NO("M6 6l12 12M18 6L6 18"), MOVE("M4 12h15M13 6l6 6-6 6"), BACK("M15 5l-7 7 7 7"), NEXT("M9 5l7 7-7 7"), PLUS("M12 5v14M5 12h14"), SHORT("M12 4a8 8 0 1 0 8 8M12 8v4l3 2"), PART("M4 6l8 6-8 6M17 5v14"),
    LINK("M14 4h6v6M20 4l-9 9M18 14v6H4V6h6"), YOU("M12 8o4M4 21l2-6h12l2 6")
}

/** Draws the small line icons from their path text. Knows only the commands used above. */
class IconDrawable(private val icon: Icon, color: Int, private val stroke: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun draw(canvas: Canvas) {
        val k = bounds.width() / 24f
        paint.strokeWidth = stroke
        canvas.save(); canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(k, k)
        canvas.drawPath(path(icon.path), paint); canvas.restore()
    }

    private fun path(s: String): Path {
        val p = Path()
        val t = Regex("[A-Za-z]|-?\\d*\\.?\\d+").findAll(s).map { it.value }.toList()
        var i = 0; var c = ' '; var x = 0f; var y = 0f
        fun n() = t[i++].toFloat()
        while (i < t.size) {
            if (t[i][0].isLetter()) c = t[i++][0]
            when (c) {
                'M' -> { x = n(); y = n(); p.moveTo(x, y); c = 'L' }
                'L' -> { x = n(); y = n(); p.lineTo(x, y) }
                'l' -> { x += n(); y += n(); p.lineTo(x, y) }
                'H' -> { x = n(); p.lineTo(x, y) }
                'h' -> { x += n(); p.lineTo(x, y) }
                'V' -> { y = n(); p.lineTo(x, y) }
                'v' -> { y += n(); p.lineTo(x, y) }
                'a' -> { val r = n(); n(); n(); n(); n(); val dx = n(); val dy = n(); p.arcTo(RectF(x - r, y, x + r, y + 2 * r), -90f, -270f); x += dx; y += dy }
                'o' -> p.addCircle(x, y, n(), Path.Direction.CW)
                'z' -> p.close()
                else -> i++
            }
        }
        return p
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
