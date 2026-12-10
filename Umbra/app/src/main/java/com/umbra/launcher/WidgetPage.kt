package com.umbra.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import kotlin.math.max

/**
 * Swipe right from Home: your widgets (like a language app's streak), one under the other.
 * Widgets are drawn by their own apps. They only exist while this page is open, so they cost nothing the rest of the time.
 */
class WidgetLayer(private val a: Activity, private val onClose: () -> Unit) {
    val view = FrameLayout(a)
    private val host = AppWidgetHost(a.applicationContext, HOST_ID)
    private val awm = AppWidgetManager.getInstance(a.applicationContext)
    private val col = a.vbox()
    private val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
    var isOpen = false; private set
    private var choosing = false
    private var editing = false
    private var pendingId = -1

    init {
        view.setBackgroundColor(Ui.BG)
        view.visibility = View.GONE
        view.isClickable = true
        col.setPadding(a.dp(16), a.dp(24), a.dp(16), a.dp(40))
        scroll.addView(col)
        view.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun open() {
        if (!isOpen) {
            isOpen = true
            runCatching { host.startListening() }
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationX = -a.dpf(60)
            view.animate().alpha(1f).translationX(0f).setDuration(200).setInterpolator(Ui.EASE).start()
        }
        choosing = false; editing = false
        build()
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        isOpen = false
        val done = { view.visibility = View.GONE; col.removeAllViews(); runCatching { host.stopListening() }; Unit }
        if (!animate) { done(); return }
        view.animate().alpha(0f).translationX(-a.dpf(60)).setDuration(160).withEndAction(done).start()
    }

    /** Back closes the widget list or edit mode first. */
    fun back(): Boolean {
        if (choosing || editing) { choosing = false; editing = false; build(); return true }
        return false
    }

    // ---- saved widgets ----

    private fun ids(): List<Int> = App.prefs.getString("widget_ids", "")!!.split(',').mapNotNull { it.toIntOrNull() }
    private fun save(ids: List<Int>) = App.prefs.edit().putString("widget_ids", ids.joinToString(",")).apply()

    private fun build() {
        col.removeAllViews()
        scroll.scrollTo(0, 0)
        if (choosing) { buildChooser(); return }
        col.addView(a.hbox().apply {
            addView(a.text("Widgets", 34f, Ui.TEXT, Ui.SERIF), lp(0, WRAP, 1f))
            if (ids().isNotEmpty()) addView(a.text(if (editing) "Done" else "Edit", 14f, Ui.DIM, Ui.MEDIUM).apply {
                setPadding(a.dp(12), a.dp(8), a.dp(4), a.dp(8))
                pressable { editing = !editing; build() }
            })
        }, lp().margins(l = a.dp(6), b = a.dp(16)))

        val width = a.resources.displayMetrics.widthPixels - a.dp(32)
        val kept = ArrayList<Int>()
        for (id in ids()) {
            val info = awm.getAppWidgetInfo(id)
            if (info == null) { runCatching { host.deleteAppWidgetId(id) }; continue } // its app was removed
            kept += id
            col.addView(widgetCard(id, info, width), lp().margins(b = a.dp(14)))
        }
        if (kept != ids()) save(kept)

        col.addView(a.text("+  Add widget", 14f, Ui.DIM).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = a.dpf(22); setStroke(a.dp(1), 0x2EFFFFFF, a.dpf(6), a.dpf(5))
            }
            pressable { choosing = true; build() }
        }, lp(MATCH, a.dp(64)))
    }

    private fun widgetCard(id: Int, info: AppWidgetProviderInfo, width: Int): View {
        // Same rows a normal Android home screen gives it (about 84 dp each), never smaller than it asks for.
        val d0 = a.resources.displayMetrics.density
        val rows = if (Build.VERSION.SDK_INT >= 31 && info.targetCellHeight > 0) info.targetCellHeight
            else max(1, ((info.minHeight / d0 + 30) / 70).toInt())
        val height = max(info.minHeight, a.dp(84 * rows))
        val box = FrameLayout(a).apply {
            background = a.pill(0xFF141416.toInt(), 22)
            clipToOutline = true
        }
        val hv = host.createView(a.applicationContext, id, info)
        val d = a.resources.displayMetrics.density
        if (Build.VERSION.SDK_INT >= 31) {
            hv.updateAppWidgetSize(Bundle(), listOf(SizeF(width / d, height / d)))
        } else {
            @Suppress("DEPRECATION")
            hv.updateAppWidgetSize(null, (width / d).toInt(), (height / d).toInt(), (width / d).toInt(), (height / d).toInt())
        }
        box.addView(hv, FrameLayout.LayoutParams(MATCH, height))
        if (editing) {
            val bar = a.hbox(Gravity.CENTER).apply { setBackgroundColor(0xB3000000.toInt()); isClickable = true }
            val list = ids()
            if (list.indexOf(id) > 0) bar.addView(editPill("Move up") {
                val l = list.toMutableList(); val i = l.indexOf(id); l.removeAt(i); l.add(i - 1, id); save(l); build()
            }, lp(WRAP, WRAP).margins(r = a.dp(8)))
            bar.addView(editPill("Remove") {
                runCatching { host.deleteAppWidgetId(id) }; save(ids() - id); build()
            }, lp(WRAP, WRAP))
            box.addView(bar, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        return box
    }

    private fun editPill(label: String, onClick: () -> Unit) = a.text(label, 14f, Ui.TEXT, Ui.MEDIUM).apply {
        background = a.pill(0xFF2A2A2E.toInt())
        setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
        pressable { onClick() }
    }

    // ---- choosing a widget ----

    private fun buildChooser() {
        col.addView(a.hbox().apply {
            addView(a.text("‹", 30f, Ui.TEXT).apply { setPadding(a.dp(6), 0, a.dp(16), a.dp(4)); pressable { back() } })
            addView(a.text("Add widget", 30f, Ui.TEXT, Ui.SERIF))
        }, lp().margins(b = a.dp(12)))
        val list = a.vbox()
        col.addView(list, lp())
        val pm = a.packageManager
        App.bg.execute {
            val rows = runCatching { awm.installedProviders }.getOrDefault(emptyList()).map { p ->
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p.provider.packageName, 0)).toString() }.getOrDefault(p.provider.packageName)
                Triple(app, p.loadLabel(pm) ?: "", p)
            }.sortedWith(compareBy({ it.first.lowercase() }, { it.second.lowercase() }))
            a.runOnUiThread {
                if (!isOpen || !choosing) return@runOnUiThread
                var last = ""
                for ((app, label, p) in rows) {
                    if (app != last) {
                        list.addView(a.text(app, 12f, Ui.FAINT, Ui.MEDIUM), lp().margins(l = a.dp(6), t = a.dp(18), b = a.dp(6)))
                        last = app
                    }
                    list.addView(chooserRow(label, p), lp().margins(b = a.dp(6)))
                }
                if (rows.isEmpty()) list.addView(a.text("No widgets found.", 14f, Ui.DIM))
            }
        }
    }

    private fun chooserRow(label: String, p: AppWidgetProviderInfo): View = a.hbox().apply {
        background = a.card(18)
        setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        addView(ImageView(a).apply {
            runCatching { setImageDrawable(p.loadIcon(a, a.resources.displayMetrics.densityDpi)) }
        }, lp(a.dp(32), a.dp(32)))
        val d = a.resources.displayMetrics.density
        val cells = "${max(1, ((p.minWidth / d + 30) / 70).toInt())} × ${max(1, ((p.minHeight / d + 30) / 70).toInt())}"
        addView(a.vbox().apply {
            addView(a.text(label, 15f, Ui.TEXT))
            addView(a.text(cells, 12f, Ui.FAINT))
        }, lp(0, WRAP, 1f).margins(l = a.dp(14)))
        pressable(0.98f) { add(p) }
    }

    private fun add(p: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        if (awm.bindAppWidgetIdIfAllowed(id, p.profile, p.provider, null)) { configure(id, p); return }
        // Android asks once per app: "Allow Umbra to create widgets and access their data?"
        pendingId = id
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.profile)
        runCatching { a.startActivityForResult(ask, REQ_BIND) }.onFailure { host.deleteAppWidgetId(id); pendingId = -1 }
    }

    /** Some widgets ask a question first (which language, which city). */
    private fun configure(id: Int, p: AppWidgetProviderInfo) {
        val optional = Build.VERSION.SDK_INT >= 31 && (p.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
        if (p.configure != null && !optional) {
            pendingId = id
            runCatching { host.startAppWidgetConfigureActivityForResult(a, id, 0, REQ_CONFIG, null) }
                .onFailure { pendingId = -1; added(id) }
        } else added(id)
    }

    private fun added(id: Int) {
        save(ids() + id)
        open()
    }

    /** Called from Home's onActivityResult. True when it was one of ours. */
    fun onResult(req: Int, ok: Boolean): Boolean {
        if (req != REQ_BIND && req != REQ_CONFIG) return false
        val id = pendingId; pendingId = -1
        if (id < 0) return true
        if (!ok) { runCatching { host.deleteAppWidgetId(id) }; open(); return true }
        if (req == REQ_BIND) {
            val info = awm.getAppWidgetInfo(id)
            if (info == null) { runCatching { host.deleteAppWidgetId(id) }; return true }
            configure(id, info)
        } else added(id)
        return true
    }

    companion object {
        const val HOST_ID = 0x554D
        const val REQ_BIND = 4101
        const val REQ_CONFIG = 4102
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
