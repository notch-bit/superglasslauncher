package com.glass.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Third-party icon pack support using the de-facto standard (ADW / Nova / Apex / GO): the pack
 * ships an appfilter.xml that maps `ComponentInfo{package/activity}` to a drawable name, and may
 * declare iconback / iconmask / iconupon / scale for apps it has no dedicated icon for.
 */
class IconPack private constructor(
    private val appRes: Resources,
    private val res: Resources,
    private val pkg: String,
    private val map: Map<String, String>,
    private val backs: List<String>,
    private val mask: String?,
    private val upon: String?,
    private val scale: Float
) {

    /** The pack's own icon for this activity, or null if it has none. */
    fun lookup(component: ComponentName): Drawable? {
        val name = map[component.flattenToString()] ?: return null
        return drawable(name)
    }

    /**
     * Icon for an app the pack doesn't cover: the original icon scaled onto one of the pack's
     * backgrounds, optionally masked and overlaid. Returns the original when the pack has none of those.
     */
    fun wrap(original: Drawable, key: String, enabled: Boolean): Drawable {
        if (!enabled || (backs.isEmpty() && mask == null && upon == null)) return original
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        if (backs.isNotEmpty()) {
            val back = drawable(backs[(key.hashCode() and 0x7fffffff) % backs.size])
            if (back != null) {
                back.setBounds(0, 0, size, size)
                back.draw(canvas)
            }
        }

        val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val lc = Canvas(layer)
        val inset = ((1f - scale) * size / 2f).toInt().coerceIn(0, size / 3)
        original.setBounds(inset, inset, size - inset, size - inset)
        original.draw(lc)

        val m = mask?.let { drawable(it) }
        if (m != null) {
            val mp = Paint(Paint.ANTI_ALIAS_FLAG)
            mp.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            lc.drawBitmap(render(m, size), 0f, 0f, mp)
        }
        canvas.drawBitmap(layer, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        val up = upon?.let { drawable(it) }
        if (up != null) {
            up.setBounds(0, 0, size, size)
            up.draw(canvas)
        }
        return BitmapDrawable(appRes, out)
    }

    private fun render(d: Drawable, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(b))
        return b
    }

    private fun drawable(name: String): Drawable? {
        var id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) id = res.getIdentifier(name, "mipmap", pkg)
        if (id == 0) return null
        return try {
            res.getDrawable(id, null)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.gau.go.launcherex.theme",
            "com.novalauncher.THEME",
            "com.anddoes.launcher.THEME"
        )

        /** Installed icon packs as (package, label), sorted by label. */
        fun list(ctx: Context): List<Pair<String, String>> {
            val pm = ctx.packageManager
            val seen = LinkedHashMap<String, String>()
            for (action in ACTIONS) {
                try {
                    for (ri in pm.queryIntentActivities(Intent(action), 0)) {
                        val p = ri.activityInfo.packageName
                        if (!seen.containsKey(p)) {
                            seen[p] = ri.activityInfo.applicationInfo.loadLabel(pm).toString()
                        }
                    }
                } catch (e: Exception) {
                    // ignore this action
                }
            }
            return seen.entries.map { it.key to it.value }.sortedBy { it.second.lowercase() }
        }

        /** Parses the pack's appfilter. Returns null if the pack can't be read or has no mappings. */
        fun load(ctx: Context, pkg: String): IconPack? {
            val res = try {
                ctx.packageManager.getResourcesForApplication(pkg)
            } catch (e: Exception) {
                return null
            }
            val parser = openAppFilter(res, pkg) ?: return null

            val map = HashMap<String, String>()
            val backs = ArrayList<String>()
            var mask: String? = null
            var upon: String? = null
            var scale = 0.8f
            try {
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        when (parser.name) {
                            "item" -> {
                                val comp = parser.getAttributeValue(null, "component")
                                val dr = parser.getAttributeValue(null, "drawable")
                                if (comp != null && dr != null) {
                                    val key = parseComponent(comp)
                                    if (key != null && !map.containsKey(key)) map[key] = dr
                                }
                            }
                            "iconback" -> {
                                for (i in 0 until parser.attributeCount) {
                                    if (parser.getAttributeName(i).startsWith("img")) backs.add(parser.getAttributeValue(i))
                                }
                            }
                            "iconmask" -> mask = firstImg(parser)
                            "iconupon" -> upon = firstImg(parser)
                            "scale" -> {
                                val f = parser.getAttributeValue(null, "factor")?.toFloatOrNull()
                                if (f != null && f > 0f) scale = f.coerceAtMost(1f)
                            }
                        }
                    }
                    ev = parser.next()
                }
            } catch (e: Exception) {
                // keep whatever was parsed before the error
            }
            if (map.isEmpty()) return null
            return IconPack(ctx.resources, res, pkg, map, backs, mask, upon, scale)
        }

        private fun firstImg(parser: XmlPullParser): String? {
            for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeName(i).startsWith("img")) return parser.getAttributeValue(i)
            }
            return null
        }

        private fun openAppFilter(res: Resources, pkg: String): XmlPullParser? {
            try {
                val id = res.getIdentifier("appfilter", "xml", pkg)
                if (id != 0) return res.getXml(id)
            } catch (e: Exception) {
                // try assets next
            }
            try {
                val p = XmlPullParserFactory.newInstance().newPullParser()
                p.setInput(res.assets.open("appfilter.xml"), null)
                return p
            } catch (e: Exception) {
                // not an icon pack we understand
            }
            return null
        }

        /** "ComponentInfo{pkg/cls}" -> "pkg/cls" (expands a leading-dot class name). */
        private fun parseComponent(s: String): String? {
            val a = s.indexOf('{')
            val b = s.indexOf('}')
            if (a < 0 || b <= a) return null
            val inner = s.substring(a + 1, b)
            val slash = inner.indexOf('/')
            if (slash <= 0) return null
            val p = inner.substring(0, slash)
            var c = inner.substring(slash + 1)
            if (c.startsWith(".")) c = p + c
            return "$p/$c"
        }
    }
}
