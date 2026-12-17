package com.glass.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextClock
import kotlin.math.max
import kotlin.math.min

/** Launcher-provided widgets, styled like One UI cards (rounded, translucent, glass rim). */
object Builtin {
    class Spec(val key: String, val label: String, val sx: Int, val sy: Int)

    val all = listOf(
        Spec("clock", "Clock", 4, 2),
        Spec("calendar", "Calendar", 2, 2),
        Spec("battery", "Battery", 2, 2)
    )

    fun spec(key: String): Spec = all.firstOrNull { it.key == key } ?: all[0]

    fun create(ctx: Context, key: String): View = when (key) {
        "calendar" -> CalendarWidget(ctx)
        "battery" -> BatteryWidget(ctx)
        else -> ClockWidget(ctx)
    }
}

/** Digital clock + date. Text scales with the widget size, so resizing it just works. */
class ClockWidget(ctx: Context) : LinearLayout(ctx) {
    private val time = TextClock(ctx)
    private val date = TextClock(ctx)
    private val d = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.glass_widget)

        time.format12Hour = "h:mm"
        time.format24Hour = "HH:mm"
        time.setTextColor(Color.WHITE)
        time.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        time.includeFontPadding = false

        date.format12Hour = "EEEE, d MMMM"
        date.format24Hour = "EEEE, d MMMM"
        date.setTextColor(Color.argb(230, 255, 255, 255))

        addView(time, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(date, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val t = min(h * 0.40f, w * 0.26f)
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, max(t, 14 * d))
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, max(t * 0.26f, 12 * d))
        date.visibility = if (h < 84 * d) GONE else VISIBLE
    }
}

/** Big day number with weekday and month, like the One UI calendar card. */
class CalendarWidget(ctx: Context) : LinearLayout(ctx) {
    private val weekday = TextClock(ctx)
    private val day = TextClock(ctx)
    private val month = TextClock(ctx)
    private val d = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.glass_widget)

        weekday.format12Hour = "EEE"
        weekday.format24Hour = "EEE"
        weekday.setAllCaps(true)
        weekday.setTextColor(Color.rgb(255, 107, 107))
        weekday.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        day.format12Hour = "d"
        day.format24Hour = "d"
        day.setTextColor(Color.WHITE)
        day.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        day.includeFontPadding = false

        month.format12Hour = "MMMM"
        month.format24Hour = "MMMM"
        month.setTextColor(Color.argb(230, 255, 255, 255))

        addView(weekday, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(day, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(month, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val big = min(h * 0.42f, w * 0.42f)
        day.setTextSize(TypedValue.COMPLEX_UNIT_PX, max(big, 18 * d))
        weekday.setTextSize(TypedValue.COMPLEX_UNIT_PX, max(big * 0.28f, 11 * d))
        month.setTextSize(TypedValue.COMPLEX_UNIT_PX, max(big * 0.26f, 11 * d))
        month.visibility = if (h < 90 * d) GONE else VISIBLE
    }
}

/** Battery ring with percentage; updates live while on screen. */
class BatteryWidget(ctx: Context) : View(ctx) {
    private var pct = 0
    private var charging = false
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val rect = RectF()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i != null) update(i)
        }
    }

    init {
        setBackgroundResource(R.drawable.glass_widget)
    }

    private fun update(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        pct = if (scale > 0) level * 100 / scale else 0
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) update(sticky)
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val dim = min(w, h)
        val stroke = dim * 0.09f
        ring.strokeWidth = stroke
        val ringSize = dim * 0.72f
        val cx = w / 2f
        val cy = h / 2f - dim * 0.04f
        rect.set(cx - ringSize / 2f, cy - ringSize / 2f, cx + ringSize / 2f, cy + ringSize / 2f)

        ring.color = Color.argb(60, 255, 255, 255)
        canvas.drawArc(rect, 0f, 360f, false, ring)
        ring.color = if (pct <= 15 && !charging) Color.rgb(255, 90, 95) else Color.rgb(124, 255, 178)
        canvas.drawArc(rect, -90f, 360f * pct / 100f, false, ring)

        text.textSize = ringSize * 0.26f
        canvas.drawText("$pct%", cx, cy + text.textSize * 0.35f, text)
        text.textSize = dim * 0.09f
        canvas.drawText(if (charging) "Charging" else "Battery", cx, h - dim * 0.07f, text)
    }
}
