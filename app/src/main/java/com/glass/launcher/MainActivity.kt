package com.glass.launcher

import android.widget.ScrollView
import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.Bitmap
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Glass Launcher.
 *
 *  - Free-form home grid (HomeGrid): app icons + widgets, drag to move, drop on Remove/Info/Uninstall.
 *  - Dock: drag apps in, out and around.
 *  - Widgets: built-in One UI-style cards + any system widget through AppWidgetHost.
 *  - Drawer: real behind-window blur on Android 12+, tint fallback elsewhere.
 */
class MainActivity : Activity() {

    private class Payload(val app: AppEntry?, val item: HomeItem?, val fromDock: Boolean, val src: View?)

    private companion object {
        const val REQ_BIND = 11
        const val REQ_CONFIG = 12
        const val HOST_ID = 1024
        const val DOCK_MAX = 5
    }

    private lateinit var root: FrameLayout
    private lateinit var home: View
    private lateinit var grid: HomeGrid
    private lateinit var dock: LinearLayout
    private lateinit var searchSlot: FrameLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var sbHint: TextView
    private lateinit var sbIcon: ImageView
    private lateinit var sbMic: ImageView
    private var searchWidgetView: View? = null
    private var appliedSearchId = -2
    private var pendingSearch = false
    private lateinit var drawer: View
    private lateinit var appGrid: GridView
    private lateinit var searchBox: EditText
    private lateinit var dragBar: View
    private lateinit var tRemove: View
    private lateinit var tInfo: View
    private lateinit var tUninstall: View
    private lateinit var adapter: AppAdapter
    private lateinit var host: AppWidgetHost
    private lateinit var awm: AppWidgetManager

    private val tint = ColorDrawable(Color.rgb(8, 10, 18))
    private var allApps: List<AppEntry> = emptyList()
    private var progress = 0f
    private var drawerOpen = false
    private var useBlur = false
    private var animator: ValueAnimator? = null

    // settings (reloaded in onResume)
    private var blurDp = 36
    private var tintBlur = 110
    private var tintFlat = 215
    private var lockLayout = false
    private var doubleTapLock = false
    private var swipeDownNotif = false

    private var payload: Payload? = null
    private val loc = IntArray(2)
    private var lastX = 0f
    private var lastY = 0f
    private var lastCell = intArrayOf(0, 0)
    private var pendingWidgetId = -1
    private var homeBuilt = false
    private var firstLoadDone = false
    private var appsRequested = false
    private var appliedIconKey = ""
    private var appliedGlass = -1
    private val heldItems = mutableListOf<HomeItem>()

    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val reload = Runnable { loadApps() }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handler.removeCallbacks(reload)
            handler.postDelayed(reload, 300) // coalesce bursts of package events
        }
    }

    private val flingDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (grid.isResizing || payload != null) return false
                if (abs(vy) < abs(vx) || abs(vy) < 1200f) return false
                if (!drawerOpen && vy < 0) { openDrawer(false); return true }
                if (drawerOpen && vy > 0 && appGridAtTop()) { closeDrawer(); return true }
                if (!drawerOpen && vy > 0 && swipeDownNotif && (e1?.rawY ?: 0f) < root.height * 0.5f) {
                    expandNotifications()
                    return true
                }
                return false
            }
        })
    }

    private val gridGestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (doubleTapLock) lockScreen()
                return true
            }
        })
    }

    // =========================================================== lifecycle

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge, transparent system bars
        window.setBackgroundDrawable(tint)
        tint.alpha = 0
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }

        setContentView(R.layout.activity_main)
        root = findViewById(R.id.root)
        home = findViewById(R.id.home)
        grid = findViewById(R.id.home_grid)
        dock = findViewById(R.id.dock)
        searchSlot = findViewById(R.id.search_slot)
        searchBar = findViewById(R.id.search_bar)
        sbHint = findViewById(R.id.sb_hint)
        sbIcon = findViewById(R.id.sb_icon)
        sbMic = findViewById(R.id.sb_mic)
        drawer = findViewById(R.id.drawer)
        appGrid = findViewById(R.id.grid)
        searchBox = findViewById(R.id.search_box)
        dragBar = findViewById(R.id.drag_bar)
        tRemove = findViewById(R.id.t_remove)
        tInfo = findViewById(R.id.t_info)
        tUninstall = findViewById(R.id.t_uninstall)

        awm = AppWidgetManager.getInstance(this)
        host = AppWidgetHost(this, HOST_ID)

        root.setOnApplyWindowInsetsListener { v, w ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = w.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                )
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                v.setPadding(w.systemWindowInsetLeft, w.systemWindowInsetTop, w.systemWindowInsetRight, w.systemWindowInsetBottom)
            }
            w
        }

        // ---- app drawer
        adapter = AppAdapter(this)
        appGrid.adapter = adapter
        appGrid.setOnItemClickListener { _, v, pos, _ -> launch(adapter.getItem(pos), v) }
        appGrid.setOnItemLongClickListener { _, v, pos, _ ->
            // long press = start dragging; the drawer slides away so the home screen is reachable
            if (startDrag(v, Payload(adapter.getItem(pos), null, false, null))) closeDrawer()
            true
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { adapter.filter(s?.toString().orEmpty()) }
        })
        searchBox.setOnEditorActionListener { _, _, _ ->
            if (adapter.count > 0) launch(adapter.getItem(0), null)
            true
        }
        findViewById<View>(R.id.settings_btn).setOnClickListener { openSettings(null) }
        searchBar.setOnClickListener { onSearchTap() }
        searchBar.setOnLongClickListener { showSearchMenu(); true }
        sbMic.setOnClickListener { onMicTap() }

        // ---- home grid
        grid.onChanged = { saveHome() }
        grid.onDeselect = { grid.select(null) }
        grid.setOnTouchListener { _, ev ->
            lastX = ev.rawX
            lastY = ev.rawY
            gridGestures.onTouchEvent(ev)
            false
        }
        grid.setOnLongClickListener {
            grid.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            lastCell = cellAtScreen(lastX, lastY)
            showHomeMenu(lastX, lastY)
            true
        }

        root.setOnDragListener { _, e -> onDrag(e) }

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiver(pkgReceiver, f)

        applySettings()
        buildHome() // widgets show immediately; app icons join once the app list has loaded
        loadApps()

        // First launch: try to replace the built-in bar with Google's own search widget (asks once)
        val sp = prefs()
        if (!sp.getBoolean("sb_auto_done", false) && sp.getInt("sb_widget_id", -1) == -1) {
            sp.edit().putBoolean("sb_auto_done", true).apply()
            handler.post { chooseGoogleSearchWidget(true) }
        }
    }

    override fun onStart() {
        super.onStart()
        try { host.startListening() } catch (e: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        applySettings()
    }

    override fun onStop() {
        try { host.stopListening() } catch (e: Exception) { }
        super.onStop()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        flingDetector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home button pressed while we're already the launcher
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (drawerOpen) closeDrawer()
            grid.select(null)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (drawerOpen) closeDrawer() else grid.select(null)
        // A launcher never finishes on Back
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> {
                if (resultCode == RESULT_OK && pendingWidgetId != -1) {
                    configureOrAdd(pendingWidgetId)
                } else {
                    discardPending()
                }
            }
            REQ_CONFIG -> {
                val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
                if (resultCode == RESULT_OK && id != -1) finishWidget(id) else discardPending()
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(reload)
        animator?.cancel()
        try { unregisterReceiver(pkgReceiver) } catch (e: Exception) { }
        io.shutdown()
        super.onDestroy()
    }

    // ============================================================ settings

    private fun applySettings() {
        val p = prefs()
        val cols = p.getInt("grid_cols", 4)
        val rows = p.getInt("grid_rows", 6)
        val gridChanged = cols != grid.cols || rows != grid.rows
        grid.cols = cols
        grid.rows = rows

        searchSlot.visibility = if (p.getBoolean("show_search", true)) View.VISIBLE else View.GONE
        applySearchBar(p)
        dock.visibility = if (p.getBoolean("show_dock", true)) View.VISIBLE else View.GONE
        lockLayout = p.getBoolean("lock_layout", false)
        doubleTapLock = p.getBoolean("double_tap_lock", false)
        swipeDownNotif = p.getBoolean("swipe_down_notif", false)

        adapter.showLabels = p.getBoolean("drawer_labels", true)
        val dc = p.getInt("drawer_cols", 0)
        appGrid.numColumns = if (dc == 0) (resources.displayMetrics.widthPixels / dp(88)).coerceIn(4, 8) else dc

        // glass style (Clear / Frost / Foggy) sets how strong the drawer blur and tint are
        val gs = Glass.style(this)
        val factor = floatArrayOf(0.6f, 1f, 1.5f)[gs]
        blurDp = (intArrayOf(0, 16, 36, 60)[p.getInt("blur_level", 2).coerceIn(0, 3)] * factor).toInt()
        tintBlur = intArrayOf(40, 110, 150)[gs]
        tintFlat = intArrayOf(150, 215, 235)[gs]

        val styleChanged = gs != appliedGlass
        if (styleChanged) {
            appliedGlass = gs
            dock.background = Glass.make(this, 30f)
            searchBox.background = Glass.make(this, 100f)
            findViewById<View>(R.id.settings_btn).background = Glass.make(this, 100f)
        }
        if ((gridChanged || styleChanged) && homeBuilt) buildHome()
        val iconKey = (p.getString("icon_pack", "") ?: "") + "|" + p.getBoolean("icon_fallback", true)
        if (appsRequested && iconKey != appliedIconKey) loadApps()
        if (drawerOpen) {
            useBlur = blurAvailable()
            setProgress(progress)
        }
    }

    private fun blurAvailable(): Boolean =
        Build.VERSION.SDK_INT >= 31 && blurDp > 0 && windowManager.isCrossWindowBlurEnabled

    private fun openSettings(page: String?) {
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            if (page != null) putExtra("page", page)
        })
    }

    // ================================================================ apps

    private fun loadApps() {
        if (io.isShutdown) return
        val p = prefs()
        val packPkg = p.getString("icon_pack", "") ?: ""
        val fallback = p.getBoolean("icon_fallback", true)
        appsRequested = true
        appliedIconKey = "$packPkg|$fallback"
        io.execute {
            val pm = packageManager
            val pack = if (packPkg.isNotEmpty()) IconPack.load(this, packPkg) else null
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(q, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map {
                    val ai = it.activityInfo
                    val cn = ComponentName(ai.packageName, ai.name)
                    val original = it.loadIcon(pm)
                    val icon = if (pack == null) original
                    else pack.lookup(cn) ?: pack.wrap(original, cn.flattenToString(), fallback)
                    AppEntry(it.loadLabel(pm).toString(), ai.packageName, cn, icon)
                }
                .sortedBy { it.key }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (packPkg.isNotEmpty() && pack == null) toast("That icon pack isn't supported")
                allApps = list
                adapter.submit(list)
                if (!firstLoadDone) {
                    firstLoadDone = true
                    addHeldApps()
                } else {
                    buildHome()
                }
                rebuildDock()
            }
        }
    }

    private fun launch(app: AppEntry, from: View?) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            val opts = from?.let {
                ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle()
            }
            startActivity(i, opts)
        } catch (e: Exception) {
            toast("Can't open ${app.label}")
        }
    }

    private fun appFor(item: HomeItem): AppEntry? =
        allApps.firstOrNull { it.component.flattenToString() == item.data }

    // ============================================================ home grid

    private fun defaultItems(): MutableList<HomeItem> =
        mutableListOf(HomeItem(HomeItem.newId(), HomeItem.BUILTIN, "clock", 0, 0, 4, 2))

    /**
     * Rebuild every home view from the saved layout. Widgets are placed right away; app icons are
     * held until the app list has loaded, so nothing is lost and the clock never waits for it.
     */
    private fun buildHome() {
        grid.clearItems()
        heldItems.clear()
        val saved = Store.loadItems(this) ?: defaultItems()
        for (item in saved) {
            item.sx = item.sx.coerceIn(1, grid.cols)
            item.sy = item.sy.coerceIn(1, grid.rows)
            if (item.type == HomeItem.APP && !firstLoadDone) {
                heldItems.add(item)
                continue
            }
            val spot = grid.findSpot(
                item.cx.coerceIn(0, grid.cols - item.sx),
                item.cy.coerceIn(0, grid.rows - item.sy),
                item.sx, item.sy, null
            )
            val view = if (spot != null) viewFor(item) else null
            if (spot == null || view == null) {
                if (item.type == HomeItem.SYSTEM) {
                    val id = item.data.toIntOrNull()
                    if (id != null) {
                        try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
                    }
                }
                continue
            }
            item.cx = spot[0]
            item.cy = spot[1]
            grid.addItem(view, item)
        }
        homeBuilt = true
        saveHome()
    }

    /** First app load finished: add the app icons that were waiting, leaving widgets untouched. */
    private fun addHeldApps() {
        val held = heldItems.toList()
        heldItems.clear()
        for (item in held) {
            val view = viewFor(item) ?: continue
            val spot = grid.findSpot(
                item.cx.coerceIn(0, grid.cols - item.sx),
                item.cy.coerceIn(0, grid.rows - item.sy),
                item.sx, item.sy, null
            ) ?: continue
            item.cx = spot[0]
            item.cy = spot[1]
            grid.addItem(view, item)
        }
        saveHome()
    }

    private fun saveHome() {
        Store.saveItems(this, grid.items() + heldItems)
    }

    private fun viewFor(item: HomeItem): View? {
        val app = if (item.type == HomeItem.APP) appFor(item) else null
        val content: View? = when (item.type) {
            HomeItem.APP -> app?.let { appView(it) }
            HomeItem.BUILTIN -> Builtin.create(this, item.data)
            else -> systemWidgetView(item)
        }
        if (content == null) return null

        val frame = ItemFrame(this) { f -> onItemLong(f, item, app) }
        if (item.type == HomeItem.APP) {
            frame.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            frame.setOnClickListener { app?.let { a -> launch(a, frame) } }
        } else {
            frame.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        return frame
    }

    private fun appView(app: AppEntry): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_app, null)
        v.findViewById<ImageView>(R.id.icon)
            .setImageDrawable(app.icon.constantState?.newDrawable()?.mutate() ?: app.icon)
        v.findViewById<TextView>(R.id.label).text = app.label
        return v
    }

    private fun systemWidgetView(item: HomeItem): View? {
        val id = item.data.toIntOrNull() ?: return null
        val info = awm.getAppWidgetInfo(id)
        if (info == null) {
            try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
            return null
        }
        return try {
            val hv = host.createView(this, id, info)
            trackSize(hv)
            hv
        } catch (e: Exception) {
            null
        }
    }

    private fun onItemLong(frame: View, item: HomeItem, app: AppEntry?) {
        if (lockLayout) {
            toast("Home screen layout is locked")
            return
        }
        startDrag(frame, Payload(app, item, false, frame))
    }

    private fun addAppItem(app: AppEntry, cx: Int, cy: Int) {
        val item = HomeItem(HomeItem.newId(), HomeItem.APP, app.component.flattenToString(), cx, cy, 1, 1)
        val v = viewFor(item) ?: return
        grid.addItem(v, item)
        saveHome()
    }

    private fun removeHomeItem(item: HomeItem) {
        grid.removeItem(item.id)
        if (item.type == HomeItem.SYSTEM) {
            val id = item.data.toIntOrNull()
            if (id != null) {
                try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
            }
        }
        saveHome()
    }

    // ================================================================ dock

    private fun defaultDock(): List<String> {
        val pm = packageManager
        val intents = listOf(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:")),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        return intents
            .mapNotNull { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }
            .filter { p -> allApps.any { it.pkg == p } }
            .distinct()
    }

    private fun dockPkgs(): List<String> =
        prefs().getString("dock", null)?.split(",")?.filter { it.isNotEmpty() } ?: defaultDock()

    private fun saveDock(list: List<String>) {
        prefs().edit().putString("dock", list.joinToString(",")).apply()
    }

    private fun rebuildDock() {
        dock.removeAllViews()
        val apps = dockPkgs().mapNotNull { p -> allApps.firstOrNull { it.pkg == p } }.take(DOCK_MAX)
        for (app in apps) {
            val iv = ImageView(this)
            iv.layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
            iv.setPadding(dp(6), dp(6), dp(6), dp(6))
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            // separate instance: a Drawable shared with the grid would fight over its bounds
            iv.setImageDrawable(app.icon.constantState?.newDrawable()?.mutate() ?: app.icon)
            iv.contentDescription = app.label
            iv.setOnClickListener { launch(app, iv) }
            iv.setOnLongClickListener {
                if (lockLayout) toast("Home screen layout is locked")
                else startDrag(iv, Payload(app, null, true, iv))
                true
            }
            dock.addView(iv)
        }
    }

    private fun dropOnDock(x: Float, p: Payload) {
        val app = p.app ?: return
        val list = dockPkgs().toMutableList()
        if (p.fromDock) {
            list.remove(app.pkg)
        } else {
            if (list.contains(app.pkg)) { toast("Already in the dock"); return }
            if (list.size >= DOCK_MAX) { toast("Dock is full"); return }
        }
        dock.getLocationOnScreen(loc)
        val frac = (x - loc[0]) / dock.width.coerceAtLeast(1)
        val idx = (frac * (list.size + 1)).toInt().coerceIn(0, list.size)
        list.add(idx, app.pkg)
        saveDock(list)
        p.item?.let { removeHomeItem(it) }
        rebuildDock()
    }

    // ========================================================= drag & drop

    private fun startDrag(v: View, p: Payload): Boolean {
        payload = p
        val clip = ClipData(
            ClipDescription("glass-item", arrayOf("application/x-glass-item")),
            ClipData.Item("glass")
        )
        val started = v.startDragAndDrop(clip, View.DragShadowBuilder(v), null, 0)
        if (started) {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            p.src?.visibility = View.INVISIBLE
        } else {
            payload = null
        }
        return started
    }

    private fun onDrag(e: DragEvent): Boolean {
        val p = payload
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                if (p == null) return false
                showDragBar(p)
                return true
            }
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (p != null) hover(e.x, e.y, p)
                return true
            }
            DragEvent.ACTION_DROP -> {
                if (p != null) drop(e.x, e.y, p)
                return true
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                grid.clearHint()
                return true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                endDrag()
                return true
            }
        }
        return true
    }

    private fun showDragBar(p: Payload) {
        tRemove.visibility = if (p.item != null || p.fromDock) View.VISIBLE else View.GONE
        val isApp = p.app != null
        tInfo.visibility = if (isApp) View.VISIBLE else View.GONE
        tUninstall.visibility = if (isApp) View.VISIBLE else View.GONE
        for (t in listOf(tRemove, tInfo, tUninstall)) t.alpha = 0.75f
        dragBar.visibility = View.VISIBLE
    }

    private fun endDrag() {
        dragBar.visibility = View.GONE
        grid.clearHint()
        payload?.src?.visibility = View.VISIBLE
        payload = null
    }

    private fun targetAt(x: Float, y: Float): View? =
        listOf(tRemove, tInfo, tUninstall).firstOrNull { hit(it, x, y) }

    private fun hit(v: View, x: Float, y: Float): Boolean {
        if (v.visibility != View.VISIBLE) return false
        v.getLocationOnScreen(loc)
        return x >= loc[0] && x <= loc[0] + v.width && y >= loc[1] && y <= loc[1] + v.height
    }

    /** Where the dragged thing would land (cx, cy, sx, sy), or null when the page has no room. */
    private fun placement(x: Float, y: Float, p: Payload): IntArray? {
        val item = p.item
        val sx = item?.sx ?: 1
        val sy = item?.sy ?: 1
        grid.getLocationOnScreen(loc)
        val gx = x - loc[0] - grid.paddingLeft
        val gy = y - loc[1] - grid.paddingTop
        val dx = (gx / grid.cellW - sx / 2f).roundToInt().coerceIn(0, grid.cols - sx)
        val dy = (gy / grid.cellH - sy / 2f).roundToInt().coerceIn(0, grid.rows - sy)
        val spot = grid.findSpot(dx, dy, sx, sy, item?.id) ?: return null
        return intArrayOf(spot[0], spot[1], sx, sy)
    }

    private fun hover(ex: Float, ey: Float, p: Payload) {
        root.getLocationOnScreen(loc)
        val x = ex + loc[0]
        val y = ey + loc[1]
        val t = targetAt(x, y)
        for (v in listOf(tRemove, tInfo, tUninstall)) v.alpha = if (v === t) 1f else 0.75f
        if (t == null && hit(grid, x, y)) {
            val s = placement(x, y, p)
            if (s != null) grid.showHint(s[0], s[1], s[2], s[3]) else grid.clearHint()
        } else {
            grid.clearHint()
        }
    }

    private fun drop(ex: Float, ey: Float, p: Payload) {
        root.getLocationOnScreen(loc)
        val x = ex + loc[0]
        val y = ey + loc[1]
        val pkg = p.app?.pkg
        val t = targetAt(x, y)
        when {
            t === tRemove -> {
                val item = p.item
                if (item != null) {
                    removeHomeItem(item)
                } else if (p.fromDock && pkg != null) {
                    saveDock(dockPkgs() - pkg)
                    rebuildDock()
                }
            }
            t === tInfo -> {
                if (pkg != null) safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
            }
            t === tUninstall -> {
                if (pkg != null) safeStart(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)))
            }
            p.app != null && dock.visibility == View.VISIBLE && hit(dock, x, y) -> dropOnDock(x, p)
            hit(grid, x, y) -> dropOnGrid(x, y, p)
        }
    }

    private fun dropOnGrid(x: Float, y: Float, p: Payload) {
        val s = placement(x, y, p)
        if (s == null) {
            toast("No space here")
            return
        }
        val item = p.item
        if (item != null) {
            val same = item.cx == s[0] && item.cy == s[1]
            item.cx = s[0]
            item.cy = s[1]
            grid.requestLayout()
            saveHome()
            // dropping a widget back where it was = "select it" so the resize handle shows
            if (same && item.isWidget) {
                grid.select(item.id)
                toast("Drag the corner dot to resize")
            }
        } else {
            val app = p.app ?: return
            if (p.fromDock) {
                saveDock(dockPkgs() - app.pkg)
                rebuildDock()
            }
            addAppItem(app, s[0], s[1])
        }
    }

    // ============================================================== widgets

    private fun showWidgetPicker() {
        if (lockLayout) {
            toast("Home screen layout is locked")
            return
        }
        val pm = packageManager
        val providers = awm.installedProviders.sortedBy { it.loadLabel(pm).lowercase() }
        val exec = Executors.newFixedThreadPool(2)

        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(14), dp(4), dp(14), dp(14))
        val scroll = ScrollView(this)
        scroll.addView(list, MATCH_PARENT, WRAP_CONTENT)

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Widgets")
            .setView(scroll)
            .setOnDismissListener { exec.shutdownNow() }
            .create()

        // One card per widget: name, source app, then its preview underneath.
        fun addRow(name: String, sub: String, onPick: () -> Unit): ImageView {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.background = Glass.make(this, 20f)
            card.setPadding(dp(14), dp(12), dp(14), dp(14))
            card.isClickable = true
            card.setOnClickListener {
                dialog.dismiss()
                onPick()
            }

            val t = TextView(this)
            t.text = name
            t.setTextColor(Color.WHITE)
            t.textSize = 15f
            t.maxLines = 1
            card.addView(t, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

            val s = TextView(this)
            s.text = sub
            s.setTextColor(Color.argb(170, 255, 255, 255))
            s.textSize = 12f
            s.maxLines = 1
            card.addView(s, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

            val iv = ImageView(this)
            iv.adjustViewBounds = true
            iv.maxHeight = dp(150)
            iv.scaleType = ImageView.ScaleType.FIT_START
            iv.setPadding(dp(10), dp(10), dp(10), dp(10))
            val back = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(107, 122, 153), Color.rgb(74, 86, 117))
            )
            back.cornerRadius = dp(16).toFloat()
            iv.background = back
            val ilp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            ilp.topMargin = dp(10)
            card.addView(iv, ilp)

            val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            lp.bottomMargin = dp(10)
            list.addView(card, lp)
            return iv
        }

        for (b in Builtin.all) {
            val iv = addRow(b.label, "Glass Launcher") { addBuiltinWidget(b) }
            val size = if (b.key == "clock") Pair(300, 120) else Pair(140, 140)
            iv.setImageBitmap(renderView(Builtin.create(this, b.key), dp(size.first), dp(size.second)))
        }
        for (pi in providers) {
            val iv = addRow(pi.loadLabel(pm), appLabel(pi.provider.packageName)) { addSystemWidget(pi) }
            exec.execute {
                val d = try { pi.loadPreviewImage(this, 0) } catch (e: Exception) { null }
                runOnUiThread { if (dialog.isShowing) showProviderPreview(iv, pi, d) }
            }
        }
        dialog.show()
    }

    /** The widget's own preview image; for newer widgets that only ship a preview layout, inflate that. */
    private fun showProviderPreview(iv: ImageView, pi: AppWidgetProviderInfo, d: Drawable?) {
        if (d != null) {
            iv.setImageDrawable(d)
            return
        }
        if (Build.VERSION.SDK_INT >= 31 && pi.previewLayout != 0) {
            try {
                val pctx = createPackageContext(pi.provider.packageName, 0)
                val v = LayoutInflater.from(pctx).inflate(pi.previewLayout, null)
                val w = if (pi.minWidth > 0) pi.minWidth else dp(160)
                val h = if (pi.minHeight > 0) pi.minHeight else dp(80)
                iv.setImageBitmap(renderView(v, w, h))
                return
            } catch (e: Exception) {
                // fall back to the icon below
            }
        }
        try { iv.setImageDrawable(pi.loadIcon(this, 0)) } catch (e: Exception) { }
    }

    /** Draws a view that isn't on screen into a bitmap (used for widget previews). */
    private fun renderView(v: View, wPx: Int, hPx: Int): Bitmap {
        val ws = View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
        v.measure(ws, hs)
        v.layout(0, 0, wPx, hPx)
        v.measure(ws, hs) // second pass: text sizes are set in onSizeChanged
        v.layout(0, 0, wPx, hPx)
        val b = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        return b
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString()
    } catch (e: Exception) {
        pkg
    }

    /** Find room for a sx x sy block near the last long-press, shrinking it if the page is crowded. */
    private fun placeNew(sx0: Int, sy0: Int): IntArray? {
        val w0 = sx0.coerceIn(1, grid.cols)
        val h0 = sy0.coerceIn(1, grid.rows)
        for (h in h0 downTo 1) {
            for (w in w0 downTo 1) {
                val s = grid.findSpot(lastCell[0], lastCell[1], w, h, null)
                if (s != null) return intArrayOf(s[0], s[1], w, h)
            }
        }
        return null
    }

    private fun addBuiltinWidget(spec: Builtin.Spec) {
        val s = placeNew(spec.sx, spec.sy)
        if (s == null) {
            toast("No space on the home screen")
            return
        }
        val item = HomeItem(HomeItem.newId(), HomeItem.BUILTIN, spec.key, s[0], s[1], s[2], s[3])
        val v = viewFor(item) ?: return
        grid.addItem(v, item)
        saveHome()
    }

    private fun addSystemWidget(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingWidgetId = id
        if (awm.bindAppWidgetIdIfAllowed(id, info.provider)) {
            configureOrAdd(id)
        } else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, REQ_BIND)
            } catch (e: Exception) {
                toast("Can't add this widget")
                discardPending()
            }
        }
    }

    private fun configureOrAdd(id: Int) {
        val info = awm.getAppWidgetInfo(id)
        if (info == null) {
            discardPending()
            return
        }
        if (info.configure != null) {
            try {
                host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null)
                return
            } catch (e: Exception) {
                // fall through and add without configuring
            }
        }
        finishWidget(id)
    }

    private fun finishWidget(id: Int) {
        if (pendingSearch) {
            pendingSearch = false
            setSearchWidget(id)
        } else {
            addSystemWidgetItem(id)
        }
    }

    private fun addSystemWidgetItem(id: Int) {
        val info = awm.getAppWidgetInfo(id)
        if (info == null) {
            discardPending()
            return
        }
        val cw = if (grid.cellW > 0f) grid.cellW else dp(80).toFloat()
        val ch = if (grid.cellH > 0f) grid.cellH else dp(80).toFloat()
        val sx = ceil(info.minWidth / cw).toInt()
        val sy = ceil(info.minHeight / ch).toInt()
        val s = placeNew(sx, sy)
        if (s == null) {
            toast("No space on the home screen")
            discardPending()
            return
        }
        val item = HomeItem(HomeItem.newId(), HomeItem.SYSTEM, id.toString(), s[0], s[1], s[2], s[3])
        val v = viewFor(item)
        if (v == null) {
            discardPending()
            return
        }
        grid.addItem(v, item)
        pendingWidgetId = -1
        saveHome()
    }

    private fun discardPending() {
        pendingSearch = false
        if (pendingWidgetId != -1) {
            try { host.deleteAppWidgetId(pendingWidgetId) } catch (e: Exception) { }
            pendingWidgetId = -1
        }
    }

    // ======================================================== home popup menu

    private fun cellAtScreen(x: Float, y: Float): IntArray {
        grid.getLocationOnScreen(loc)
        val cx = ((x - loc[0] - grid.paddingLeft) / grid.cellW).toInt().coerceIn(0, grid.cols - 1)
        val cy = ((y - loc[1] - grid.paddingTop) / grid.cellH).toInt().coerceIn(0, grid.rows - 1)
        return intArrayOf(cx, cy)
    }

    private fun showHomeMenu(x: Float, y: Float) {
        showPopup(
            x, y,
            listOf(
                "Wallpaper" to { openWallpaperPicker() },
                "Home screen settings" to { openSettings("home") },
                "Widgets" to { showWidgetPicker() }
            )
        )
    }

    private fun showSearchMenu() {
        searchSlot.getLocationOnScreen(loc)
        val x = loc[0] + searchSlot.width / 2f
        val y = loc[1].toFloat()
        val entries = mutableListOf<Pair<String, () -> Unit>>(
            "Customize search bar" to { openSettings("search") }
        )
        if (prefs().getInt("sb_widget_id", -1) != -1) {
            entries.add("Use built-in search bar" to { removeSearchWidget() })
        } else {
            entries.add("Use Google search widget" to { chooseGoogleSearchWidget() })
        }
        showPopup(x, y, entries)
    }

    private fun showPopup(x: Float, y: Float, entries: List<Pair<String, () -> Unit>>) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundResource(R.drawable.glass_popup)
        box.setPadding(dp(6), dp(6), dp(6), dp(6))

        val pw = PopupWindow(box, dp(240), WRAP_CONTENT, true)
        pw.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        pw.elevation = dp(10).toFloat()

        for (entry in entries) {
            val t = TextView(this)
            t.text = entry.first
            t.setTextColor(Color.WHITE)
            t.textSize = 15f
            t.gravity = Gravity.CENTER_VERTICAL
            t.setPadding(dp(16), 0, dp(16), 0)
            t.setBackgroundResource(R.drawable.row_press)
            t.isClickable = true
            t.setOnClickListener {
                pw.dismiss()
                entry.second.invoke()
            }
            box.addView(t, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
        }

        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val sw = resources.displayMetrics.widthPixels
        val px = (x - dp(120)).toInt().coerceIn(dp(8), sw - dp(248))
        val h = box.measuredHeight
        val py = (if (y - h - dp(24) > dp(60)) y - h - dp(24) else y + dp(24)).toInt()
        pw.showAtLocation(root, Gravity.NO_GRAVITY, px, py)
    }

    private fun openWallpaperPicker() {
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
        } catch (e: Exception) {
            toast("No wallpaper picker found")
        }
    }

    // ================================================================ gestures

    private fun lockScreen() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val cn = ComponentName(this, LockAdmin::class.java)
        if (dpm != null && dpm.isAdminActive(cn)) {
            dpm.lockNow()
        } else {
            toast("Turn on double tap in Settings > Gestures")
        }
    }

    private fun expandNotifications() {
        try {
            val sbm = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sbm)
        } catch (e: Exception) {
            // not supported on this device; ignore
        }
    }

    // ================================================================= drawer

    private fun openDrawer(focusSearch: Boolean) {
        grid.select(null)
        animateDrawer(true)
        if (focusSearch) {
            searchBox.requestFocus()
            searchBox.post {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun closeDrawer() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(searchBox.windowToken, 0)
        searchBox.clearFocus()
        animateDrawer(false)
    }

    private fun animateDrawer(open: Boolean) {
        drawerOpen = open
        useBlur = blurAvailable()
        animator?.cancel()
        val a = ValueAnimator.ofFloat(progress, if (open) 1f else 0f)
        a.duration = 260
        a.interpolator = DecelerateInterpolator(1.5f)
        a.addUpdateListener { setProgress(it.animatedValue as Float) }
        if (!open) {
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!drawerOpen) {
                        searchBox.setText("")
                        appGrid.setSelection(0)
                    }
                }
            })
        }
        animator = a
        a.start()
    }

    /** p: 0 = home, 1 = drawer fully open. Drives slide, fade, tint and blur together. */
    private fun setProgress(p: Float) {
        progress = p
        drawer.visibility = if (p <= 0f) View.GONE else View.VISIBLE
        drawer.alpha = p
        drawer.translationY = (1f - p) * dp(120)
        home.alpha = 1f - p
        tint.alpha = (p * (if (useBlur) tintBlur else tintFlat)).toInt()
        if (Build.VERSION.SDK_INT >= 31) {
            window.setBackgroundBlurRadius(if (useBlur) (p * dp(blurDp)).toInt() else 0)
        }
    }

    private fun appGridAtTop(): Boolean {
        if (appGrid.childCount == 0) return true
        return appGrid.firstVisiblePosition == 0 && appGrid.getChildAt(0).top >= appGrid.paddingTop
    }

    // ============================================================= search bar

    /** Applies the customisable built-in bar: shape, colour, opacity, height, mic, hint. */
    private fun applySearchBar(p: SharedPreferences) {
        val shape = p.getInt("sb_shape", 0).coerceIn(0, 2)
        val colorMode = p.getInt("sb_color", 0).coerceIn(0, 2)
        val mult = floatArrayOf(1f, 0.75f, 0.5f)[p.getInt("sb_opacity", 0).coerceIn(0, 2)]

        val bg = GradientDrawable()
        bg.cornerRadius = dp(intArrayOf(100, 18, 6)[shape]).toFloat()
        val fg: Int
        when (colorMode) {
            1 -> { // white
                bg.setColor(Color.argb((235 * mult).toInt(), 255, 255, 255))
                bg.setStroke(dp(1), Color.argb((50 * mult).toInt(), 0, 0, 0))
                fg = Color.rgb(60, 64, 67)
            }
            2 -> { // dark
                bg.setColor(Color.argb((150 * mult).toInt(), 14, 16, 24))
                bg.setStroke(dp(1), Color.argb((110 * mult).toInt(), 255, 255, 255))
                fg = Color.argb(235, 255, 255, 255)
            }
            else -> { // glass
                bg.orientation = GradientDrawable.Orientation.TOP_BOTTOM
                val gp = Glass.params(this)
                bg.colors = intArrayOf(
                    Color.argb((gp.top * mult).toInt(), 255, 255, 255),
                    Color.argb((gp.bottom * mult).toInt(), 255, 255, 255)
                )
                bg.setStroke(dp(1), Color.argb((gp.rim * mult).toInt(), 255, 255, 255))
                fg = Color.argb(225, 255, 255, 255)
            }
        }
        searchBar.background = bg
        searchBar.layoutParams.height = dp(p.getInt("sb_height", 52))
        searchBar.requestLayout()
        sbHint.text = p.getString("sb_hint", "Search")
        sbHint.setTextColor(fg)
        sbIcon.setColorFilter(fg)
        sbMic.setColorFilter(fg)
        sbMic.visibility = if (p.getBoolean("sb_mic", true)) View.VISIBLE else View.GONE
        applySearchWidget()
    }

    private fun onSearchTap() {
        val engine = prefs().getInt("sb_engine", 0)
        if (engine == 3) {
            openDrawer(true)
            return
        }
        if (engine == 0) {
            val g = packageManager.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")
            if (g != null) {
                g.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                safeStart(g)
                return
            }
        }
        val urls = arrayOf("https://www.google.com", "https://duckduckgo.com", "https://www.bing.com")
        safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(urls[engine.coerceIn(0, 2)])))
    }

    private fun onMicTap() {
        try {
            startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("No voice search available")
        }
    }

    /** Keeps an AppWidgetHostView told how big it is (dp), so widgets can pick the right layout. */
    private fun trackSize(hv: AppWidgetHostView) {
        hv.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val d = resources.displayMetrics.density
            val w = ((r - l) / d).toInt()
            val h = ((b - t) / d).toInt()
            val key = "$w x $h"
            if (hv.tag != key) {
                hv.tag = key
                hv.updateAppWidgetSize(null, w, h, w, h)
            }
        }
    }

    /** Shows Google's own Search widget in the slot (if chosen), otherwise the built-in bar. */
    private fun applySearchWidget() {
        val id = prefs().getInt("sb_widget_id", -1)
        if (id == appliedSearchId) return
        appliedSearchId = id
        searchWidgetView?.let { searchSlot.removeView(it) }
        searchWidgetView = null
        searchBar.visibility = View.VISIBLE
        if (id == -1) return
        val info = awm.getAppWidgetInfo(id)
        if (info == null) {
            prefs().edit().remove("sb_widget_id").apply()
            appliedSearchId = -1
            return
        }
        try {
            val hv = host.createView(this, id, info)
            trackSize(hv)
            val frame = ItemFrame(this) { showSearchMenu() }
            frame.addView(hv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            searchSlot.addView(frame, FrameLayout.LayoutParams(MATCH_PARENT, maxOf(dp(56), info.minHeight)))
            searchWidgetView = frame
            searchBar.visibility = View.GONE
        } catch (e: Exception) {
            // keep the built-in bar
        }
    }

    private fun chooseGoogleSearchWidget(silent: Boolean = false) {
        val pm = packageManager
        val info = awm.installedProviders.firstOrNull {
            it.provider.packageName == "com.google.android.googlequicksearchbox" &&
                it.loadLabel(pm).contains("search", ignoreCase = true)
        }
        if (info == null) {
            if (!silent) toast("Google search widget not found. Install or update the Google app.")
            return
        }
        pendingSearch = true
        addSystemWidget(info)
    }

    private fun setSearchWidget(id: Int) {
        val old = prefs().getInt("sb_widget_id", -1)
        if (old != -1 && old != id) {
            try { host.deleteAppWidgetId(old) } catch (e: Exception) { }
        }
        prefs().edit().putInt("sb_widget_id", id).putBoolean("show_search", true).apply()
        pendingWidgetId = -1
        appliedSearchId = -2
        searchSlot.visibility = View.VISIBLE
        applySearchWidget()
    }

    private fun removeSearchWidget() {
        val old = prefs().getInt("sb_widget_id", -1)
        if (old != -1) {
            try { host.deleteAppWidgetId(old) } catch (e: Exception) { }
        }
        prefs().edit().remove("sb_widget_id").apply()
        appliedSearchId = -2
        applySearchWidget()
    }

    // ================================================================ helpers

    private fun safeStart(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { toast("Not available") }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
