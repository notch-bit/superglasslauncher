package com.glass.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable

/**
 * The three glass looks, used by every translucent surface (dock, widgets, search bar, settings rows).
 *
 *  CLEAR - almost see-through, crisp bright edge.
 *  FROST - balanced milky glass (the original look).
 *  FOGGY - thick, misty glass; edge is soft, fill is heavy.
 */
object Glass {
    const val CLEAR = 0
    const val FROST = 1
    const val FOGGY = 2

    class Params(
        val top: Int,        // fill alpha at the top (0..255)
        val bottom: Int,     // fill alpha at the bottom
        val rim: Int,        // outer edge alpha
        val inner: Int,      // faint inner edge alpha (depth)
        val base: Int,       // dark under-layer alpha for flat surfaces
        val widgetBase: Int  // dark under-layer alpha for widgets (keeps text readable)
    )

    private val params = arrayOf(
        Params(top = 36, bottom = 8, rim = 160, inner = 48, base = 0, widgetBase = 14),
        Params(top = 61, bottom = 20, rim = 102, inner = 20, base = 0, widgetBase = 48),
        Params(top = 120, bottom = 85, rim = 64, inner = 34, base = 30, widgetBase = 60)
    )

    fun style(ctx: Context): Int = ctx.prefs().getInt("glass_style", FROST).coerceIn(0, 2)

    fun params(ctx: Context, style: Int = style(ctx)): Params = params[style.coerceIn(0, 2)]

    /** A glass surface with the given corner radius (dp). */
    fun make(ctx: Context, radiusDp: Float, widget: Boolean = false, style: Int = style(ctx)): Drawable {
        val d = ctx.resources.displayMetrics.density
        val p = params(ctx, style)
        val r = radiusDp * d
        val layers = ArrayList<Drawable>()

        val baseAlpha = if (widget) p.widgetBase else p.base
        if (baseAlpha > 0) {
            val base = GradientDrawable()
            base.setColor(Color.argb(baseAlpha, 0, 0, 0))
            base.cornerRadius = r
            layers.add(base)
        }

        val fill = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(p.top, 255, 255, 255), Color.argb(p.bottom, 255, 255, 255))
        )
        fill.cornerRadius = r
        fill.setStroke(d.toInt().coerceAtLeast(1), Color.argb(p.rim, 255, 255, 255))
        layers.add(fill)

        val inner = GradientDrawable()
        inner.setColor(Color.TRANSPARENT)
        inner.cornerRadius = (r - d).coerceAtLeast(0f)
        inner.setStroke(d.toInt().coerceAtLeast(1), Color.argb(p.inner, 255, 255, 255))
        layers.add(inner)

        val ld = LayerDrawable(layers.toTypedArray())
        val inset = d.toInt().coerceAtLeast(1)
        ld.setLayerInset(layers.size - 1, inset, inset, inset, inset)
        return ld
    }
}
