package com.glass.launcher

import android.widget.FrameLayout
import android.graphics.drawable.GradientDrawable
import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Settings, sorted into sections: Home screen, Gestures, App drawer, Glass effect, About. */
class SettingsActivity : Activity() {

    private companion object {
        const val REQ_ADMIN = 21
        const val VERSION = "1.0.0"
    }

    private lateinit var content: LinearLayout
    private lateinit var title: TextView
    private var page = "main"
    private var direct = false // opened straight into a section (from the home long-press menu)

    private val admin by lazy { ComponentName(this, LockAdmin::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The home screen shows through; blur + tint make this page read as a glass sheet.
        var tintAlpha = 228
        if (Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled) {
            tintAlpha = 170
            window.setBackgroundBlurRadius(dp(30))
        }
        window.setBackgroundDrawable(ColorDrawable(Color.argb(tintAlpha, 8, 10, 18)))

        val rootLayout = LinearLayout(this)
        rootLayout.orientation = LinearLayout.VERTICAL

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), dp(8), dp(16), dp(8))

        val back = TextView(this)
        back.text = "‹"
        back.textSize = 34f
        back.setTextColor(Color.WHITE)
        back.setPadding(dp(14), 0, dp(14), dp(4))
        back.setOnClickListener { goBack() }
        header.addView(back)

        title = TextView(this)
        title.textSize = 22f
        title.setTextColor(Color.WHITE)
        header.addView(title)
        rootLayout.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(16), dp(8), dp(16), dp(24))
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT)
        rootLayout.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(rootLayout)

        val start = intent.getStringExtra("page")
        if (start != null) {
            page = start
            direct = true
        }
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (page != "main" && !direct) {
            page = "main"
            render()
        } else {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ADMIN) {
            val dpm = getSystemService(DevicePolicyManager::class.java)
            if (dpm != null && dpm.isAdminActive(admin)) {
                prefs().edit().putBoolean("double_tap_lock", true).apply()
            }
            render()
        }
    }

    // ================================================================ pages

    private fun render() {
        content.removeAllViews()
        when (page) {
            "home" -> {
                title.text = "Home screen"
                choice("Grid columns", "grid_cols", 4, arrayOf("4", "5", "6"), intArrayOf(4, 5, 6))
                choice("Grid rows", "grid_rows", 6, arrayOf("5", "6", "7"), intArrayOf(5, 6, 7))
                toggle("Show dock", "Row of favourite apps at the bottom", "show_dock", true)
                toggle("Lock home screen layout", "Stop icons and widgets being moved or removed", "lock_layout", false)
                action("Reset home screen", "Restore the default layout and dock") { confirmReset() }
            }
            "search" -> {
                title.text = "Search bar"
                toggle("Show search bar", "Under the dock on the home screen", "show_search", true)
                choice("Tap action", "sb_engine", 0, arrayOf("Google", "DuckDuckGo", "Bing", "App drawer search"), intArrayOf(0, 1, 2, 3))
                choice("Shape", "sb_shape", 0, arrayOf("Pill", "Rounded", "Square"), intArrayOf(0, 1, 2))
                choice("Colour", "sb_color", 0, arrayOf("Glass", "White", "Dark"), intArrayOf(0, 1, 2))
                choice("Opacity", "sb_opacity", 0, arrayOf("100%", "75%", "50%"), intArrayOf(0, 1, 2))
                choice("Height", "sb_height", 52, arrayOf("Compact", "Normal", "Large"), intArrayOf(44, 52, 60))
                toggle("Show mic button", "Voice search shortcut", "sb_mic", true)
                action("Hint text", prefs().getString("sb_hint", "Search")) { editHint() }
                info(
                    "Google Search widget",
                    "Long-press the search bar on the home screen and choose Use Google search widget to swap in Google's own bar (needs the Google app). You customise that one inside the Google app."
                )
            }
            "gestures" -> {
                title.text = "Gestures"
                toggle(
                    "Double tap to lock screen",
                    "Double tap empty space on the home screen. Asks for device-admin permission (lock only).",
                    "double_tap_lock", false
                ) { on -> guardLock(on) }
                toggle(
                    "Swipe down for notifications",
                    "Pull the notification shade from the home screen. May not work on every device.",
                    "swipe_down_notif", false
                )
                info("Swipe up", "Swiping up on the home screen always opens the app drawer.")
            }
            "drawer" -> {
                title.text = "App drawer"
                choice("Columns", "drawer_cols", 0, arrayOf("Auto", "4", "5", "6"), intArrayOf(0, 4, 5, 6))
                toggle("Show app names", "Labels under icons in the drawer", "drawer_labels", true)
            }
            "icons" -> {
                title.text = "Icons"
                val packs = IconPack.list(this)
                val cur = prefs().getString("icon_pack", "") ?: ""
                val curLabel = packs.firstOrNull { it.first == cur }?.second ?: "System default"
                row("Icon pack", curLabel, chevron()) { showPackDialog(packs, cur) }
                toggle("Theme unsupported apps", "Apply the pack's backgrounds to apps it has no icon for", "icon_fallback", true)
                if (packs.isEmpty()) {
                    info("No icon packs found", "Install an ADW, Nova, Apex or GO-style icon pack, then come back here.")
                } else {
                    info("Compatible packs", "ADW, Nova, Apex and GO-style icon packs.")
                }
            }
            "glass" -> {
                title.text = "Glass effect"
                stylePicker()
                choice("Blur strength", "blur_level", 2, arrayOf("Off", "Low", "Medium", "High"), intArrayOf(0, 1, 2, 3))
                info(
                    "About the styles",
                    "Clear: almost see-through with a crisp edge. Frost: light milky glass. Foggy: thick, misty glass with extra blur. Real blur needs Android 12+ with window blur on."
                )
            }
            "about" -> {
                title.text = "About"
                info("Glass Launcher", "A lightweight launcher with a frosted-glass look.")
                info("Version", VERSION)
                info("Made by", "notch-bit")
            }
            else -> {
                page = "main"
                title.text = "Settings"
                nav("Home screen", "Grid, search bar, dock, layout", "home")
                nav("Search bar", "Style, engine, Google widget", "search")
                nav("Gestures", "Double tap, swipes", "gestures")
                nav("App drawer", "Columns and labels", "drawer")
                nav("Icons", "Icon packs", "icons")
                nav("Glass effect", "Blur strength and tint", "glass")
                nav("About", "Version and credits", "about")
            }
        }
    }

    private fun showPackDialog(packs: List<Pair<String, String>>, current: String) {
        val labels = arrayOf("System default") + packs.map { it.second }
        val idx = if (current.isEmpty()) 0 else (packs.indexOfFirst { it.first == current } + 1).coerceAtLeast(0)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Icon pack")
            .setSingleChoiceItems(labels, idx) { d, which ->
                prefs().edit().putString("icon_pack", if (which == 0) "" else packs[which - 1].first).apply()
                d.dismiss()
                render()
            }
            .show()
    }

    /** Three tappable previews of the glass styles over a colourful backdrop. */
    private fun stylePicker() {
        val cur = Glass.style(this)
        val names = arrayOf("Clear", "Frost", "Foggy")
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        for (i in 0..2) {
            val cell = FrameLayout(this)
            val back = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(255, 138, 91), Color.rgb(123, 91, 255))
            )
            back.cornerRadius = dp(20).toFloat()
            if (i == cur) back.setStroke(dp(3), Color.WHITE)
            cell.background = back

            val g = TextView(this)
            g.text = names[i]
            g.gravity = Gravity.CENTER
            g.setTextColor(Color.WHITE)
            g.textSize = 14f
            g.background = Glass.make(this, 16f, false, i)
            val glp = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            glp.setMargins(dp(10), dp(10), dp(10), dp(10))
            cell.addView(g, glp)

            cell.setOnClickListener {
                prefs().edit().putInt("glass_style", i).apply()
                render()
            }
            val lp = LinearLayout.LayoutParams(0, dp(96), 1f)
            if (i < 2) lp.marginEnd = dp(10)
            box.addView(cell, lp)
        }
        val blp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        blp.bottomMargin = dp(10)
        content.addView(box, blp)
    }

    private fun guardLock(on: Boolean): Boolean {
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return false
        if (on) {
            if (dpm.isAdminActive(admin)) return true
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                .putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Used only to lock the screen when you double tap the home screen."
                )
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, REQ_ADMIN)
            } catch (e: Exception) {
                Toast.makeText(this, "Not available on this device", Toast.LENGTH_SHORT).show()
            }
            return false // switch turns on after permission is granted (see onActivityResult)
        }
        // Switching off also drops the permission so the app can be uninstalled normally.
        try { dpm.removeActiveAdmin(admin) } catch (e: Exception) { }
        return true
    }

    private fun editHint() {
        val et = EditText(this)
        et.setSingleLine()
        et.setText(prefs().getString("sb_hint", "Search"))
        et.setSelection(et.text.length)
        et.setTextColor(Color.WHITE)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Hint text")
            .setView(et)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val v = et.text.toString().trim()
                prefs().edit().putString("sb_hint", if (v.isEmpty()) "Search" else v).apply()
                render()
            }
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Reset home screen?")
            .setMessage("Removes all icons and widgets from the home screen and restores the default dock.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                prefs().edit().remove("home_items").remove("dock").apply()
                Toast.makeText(this, "Home screen reset", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // ============================================================== row helpers

    private fun row(titleText: String, sub: String?, trailing: View?, onClick: (() -> Unit)?): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(18), dp(14), dp(18), dp(14))
        r.background = Glass.make(this, 20f)

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val t = TextView(this)
        t.text = titleText
        t.setTextColor(Color.WHITE)
        t.textSize = 16f
        texts.addView(t)
        if (!sub.isNullOrEmpty()) {
            val s = TextView(this)
            s.text = sub
            s.setTextColor(Color.argb(170, 255, 255, 255))
            s.textSize = 13f
            texts.addView(s)
        }
        r.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (trailing != null) r.addView(trailing)
        if (onClick != null) {
            r.isClickable = true
            r.setOnClickListener { onClick() }
        }
        val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        lp.bottomMargin = dp(10)
        content.addView(r, lp)
        return r
    }

    private fun chevron(): View {
        val c = TextView(this)
        c.text = "›"
        c.textSize = 24f
        c.setTextColor(Color.argb(150, 255, 255, 255))
        return c
    }

    private fun nav(t: String, sub: String, target: String) {
        row(t, sub, chevron()) {
            page = target
            render()
        }
    }

    private fun info(t: String, sub: String) {
        row(t, sub, null, null)
    }

    private fun action(t: String, sub: String?, onClick: () -> Unit) {
        row(t, sub, null, onClick)
    }

    private fun toggle(t: String, sub: String, key: String, def: Boolean, guard: ((Boolean) -> Boolean)? = null) {
        val sw = Switch(this)
        sw.isChecked = prefs().getBoolean(key, def)
        sw.setOnCheckedChangeListener { _, on ->
            if (guard == null || guard(on)) {
                prefs().edit().putBoolean(key, on).apply()
            } else {
                render() // rebuild so the switch shows the real saved value
            }
        }
        row(t, sub, sw) { sw.toggle() }
    }

    private fun choice(t: String, key: String, def: Int, labels: Array<String>, values: IntArray) {
        val cur = prefs().getInt(key, def)
        val idx = values.indexOf(cur).coerceAtLeast(0)
        row(t, labels[idx], chevron()) {
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(t)
                .setSingleChoiceItems(labels, idx) { d, which ->
                    prefs().edit().putInt(key, values[which]).apply()
                    d.dismiss()
                    render()
                }
                .show()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
