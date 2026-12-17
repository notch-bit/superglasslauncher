package com.glass.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Free-form home screen: a cols x rows grid. Every child is an [ItemFrame] whose position and
 * span come from its [HomeItem]. Also draws the drop hint and the resize frame + handle.
 */
class HomeGrid @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    class LP(val item: HomeItem) :
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    var cols = 4
    var rows = 6

    /** Called after a resize gesture finishes (persist the layout). */
    var onChanged: (() -> Unit)? = null

    /** Called when the user taps outside the selected widget (leave resize mode). */
    var onDeselect: (() -> Unit)? = null

    var selectedId: String? = null
        private set
    var isResizing = false
        private set

    private val density = resources.displayMetrics.density
    private val inset = (4 * density).toInt()
    private val handleR = 11 * density

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255) }
    private var hint: IntArray? = null

    val cellW: Float get() = (width - paddingLeft - paddingRight).toFloat() / cols
    val cellH: Float get() = (height - paddingTop - paddingBottom).toFloat() / rows
    fun cellLeft(cx: Int): Float = paddingLeft + cx * cellW
    fun cellTop(cy: Int): Float = paddingTop + cy * cellH

    // ------------------------------------------------------------------ items

    fun addItem(view: View, item: HomeItem) {
        addView(view, LP(item))
    }

    fun items(): List<HomeItem> {
        val out = ArrayList<HomeItem>(childCount)
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams
            if (lp is LP) out.add(lp.item)
        }
        return out
    }

    fun viewOf(id: String): View? {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            if (lp is LP && lp.item.id == id) return c
        }
        return null
    }

    fun removeItem(id: String) {
        viewOf(id)?.let { removeView(it) }
        if (selectedId == id) select(null)
    }

    fun clearItems() {
        removeAllViews()
        selectedId = null
        isResizing = false
        hint = null
    }

    fun isFree(cx: Int, cy: Int, sx: Int, sy: Int, ignore: String?): Boolean {
        if (cx < 0 || cy < 0 || cx + sx > cols || cy + sy > rows) return false
        for (o in items()) {
            if (o.id == ignore) continue
            if (cx < o.cx + o.sx && o.cx < cx + sx && cy < o.cy + o.sy && o.cy < cy + sy) return false
        }
        return true
    }

    /** Nearest free top-left cell to (cx, cy) for a sx x sy block, or null if the page is full. */
    fun findSpot(cx: Int, cy: Int, sx: Int, sy: Int, ignore: String?): IntArray? {
        var best: IntArray? = null
        var bestD = Int.MAX_VALUE
        for (y in 0..(rows - sy)) {
            for (x in 0..(cols - sx)) {
                if (isFree(x, y, sx, sy, ignore)) {
                    val d = abs(x - cx) + abs(y - cy)
                    if (d < bestD) {
                        bestD = d
                        best = intArrayOf(x, y)
                    }
                }
            }
        }
        return best
    }

    // -------------------------------------------------- selection / drop hint

    fun select(id: String?) {
        selectedId = id
        isResizing = false
        invalidate()
    }

    fun showHint(cx: Int, cy: Int, sx: Int, sy: Int) {
        hint = intArrayOf(cx, cy, sx, sy)
        invalidate()
    }

    fun clearHint() {
        if (hint != null) {
            hint = null
            invalidate()
        }
    }

    private fun selectionRect(): RectF? {
        val id = selectedId ?: return null
        val v = viewOf(id) ?: return null
        return RectF(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val h = hint
        if (h != null) {
            val l = cellLeft(h[0]) + inset
            val t = cellTop(h[1]) + inset
            val r = cellLeft(h[0] + h[2]) - inset
            val b = cellTop(h[1] + h[3]) - inset
            canvas.drawRoundRect(RectF(l, t, r, b), 24 * density, 24 * density, hintPaint)
        }
        val s = selectionRect()
        if (s != null) {
            canvas.drawRoundRect(s, 28 * density, 28 * density, strokePaint)
            canvas.drawCircle(s.right, s.bottom, handleR, fillPaint)
        }
    }

    // ----------------------------------------------------------------- layout

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = View.MeasureSpec.getSize(widthSpec)
        val h = View.MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / cols
        val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as LP
            val cwid = max((lp.item.sx * cw).toInt() - 2 * inset, 0)
            val chei = max((lp.item.sy * ch).toInt() - 2 * inset, 0)
            c.measure(
                View.MeasureSpec.makeMeasureSpec(cwid, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(chei, View.MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as LP
            val x = cellLeft(lp.item.cx).toInt() + inset
            val y = cellTop(lp.item.cy).toInt() + inset
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?): Boolean = p is LP

    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams =
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    // ------------------------------------------------------------------ touch

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && selectedId != null) {
            val r = selectionRect()
            if (r != null && hypot(ev.x - r.right, ev.y - r.bottom) <= 28 * density) {
                isResizing = true
                return true
            }
            if (r == null || !r.contains(ev.x, ev.y)) onDeselect?.invoke()
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (isResizing) {
            val id = selectedId
            val item = items().firstOrNull { it.id == id }
            if (item == null) {
                isResizing = false
                return false
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val nsx = ((ev.x - cellLeft(item.cx)) / cellW).roundToInt().coerceIn(1, cols - item.cx)
                    val nsy = ((ev.y - cellTop(item.cy)) / cellH).roundToInt().coerceIn(1, rows - item.cy)
                    if ((nsx != item.sx || nsy != item.sy) && isFree(item.cx, item.cy, nsx, nsy, item.id)) {
                        item.sx = nsx
                        item.sy = nsy
                        requestLayout()
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isResizing = false
                    onChanged?.invoke()
                }
            }
            return true
        }
        return super.onTouchEvent(ev)
    }
}

/**
 * Wrapper for every home item. Detects its own long press (even when the child, such as a
 * system widget, consumes touches) and hands it to [onLong].
 */
class ItemFrame(ctx: Context, private val onLong: (ItemFrame) -> Unit) : FrameLayout(ctx) {

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val trigger = Runnable {
        fired = true
        onLong(this)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                postDelayed(trigger, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(trigger)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(trigger)
        }
        return fired
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(trigger)
        }
        return super.onTouchEvent(ev) || fired
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(trigger)
        super.onDetachedFromWindow()
    }
}
