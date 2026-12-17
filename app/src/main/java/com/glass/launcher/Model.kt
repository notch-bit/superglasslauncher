package com.glass.launcher

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One thing placed on the home screen: an app icon, a built-in widget or a system (AppWidget) widget. */
class HomeItem(
    val id: String,
    val type: Int,
    /** APP: flattened component. BUILTIN: widget key. SYSTEM: appWidgetId as text. */
    val data: String,
    var cx: Int,
    var cy: Int,
    var sx: Int,
    var sy: Int
) {
    val isWidget: Boolean get() = type != APP

    companion object {
        const val APP = 0
        const val BUILTIN = 1
        const val SYSTEM = 2
        fun newId(): String = UUID.randomUUID().toString()
    }
}

fun Context.prefs(): SharedPreferences = getSharedPreferences("launcher", Context.MODE_PRIVATE)

object Store {
    private const val KEY = "home_items"

    fun loadItems(ctx: Context): MutableList<HomeItem>? {
        val s = ctx.prefs().getString(KEY, null) ?: return null
        val out = mutableListOf<HomeItem>()
        try {
            val a = JSONArray(s)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(
                    HomeItem(
                        o.getString("id"), o.getInt("t"), o.getString("d"),
                        o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h")
                    )
                )
            }
        } catch (e: Exception) {
            return null
        }
        return out
    }

    fun saveItems(ctx: Context, items: List<HomeItem>) {
        val a = JSONArray()
        for (item in items) {
            a.put(
                JSONObject()
                    .put("id", item.id).put("t", item.type).put("d", item.data)
                    .put("x", item.cx).put("y", item.cy).put("w", item.sx).put("h", item.sy)
            )
        }
        ctx.prefs().edit().putString(KEY, a.toString()).apply()
    }
}
