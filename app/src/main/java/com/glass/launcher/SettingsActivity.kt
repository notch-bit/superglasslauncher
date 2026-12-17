package com.glass.launcher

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
                toggle("Show search bar", "Search pill above the dock", "show_search", true)
                toggle("Show dock", "Row of favourite apps at the bottom", "show_dock", true)
                toggle("Lock home screen layout", "Stop icons and widgets being moved or removed", "lock_layout", false)
                action("Reset home screen", "Restore the default layout and dock") { confirmReset() }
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
            "glass" -> {
                title.text = "Glass effect"
                choice("Blur strength", "blur_level", 2, arrayOf("Off", "Low", "Medium", "High"), intArrayOf(0, 1, 2, 3))
                choice("Drawer tint", "tint_level", 1, arrayOf("Light", "Medium", "Dark"), intArrayOf(0, 1, 2))
                info("Note", "Real blur needs Android 12 or newer with window blur enabled. Otherwise a darker tint is used.")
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
                nav("Gestures", "Double tap, swipes", "gestures")
                nav("App drawer", "Columns and labels", "drawer")
                nav("Glass effect", "Blur strength and tint", "glass")
                nav("About", "Version and credits", "about")
            }
        }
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
        r.setBackgroundResource(R.drawable.glass_row)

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

    private fun action(t: String, sub: String, onClick: () -> Unit) {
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
