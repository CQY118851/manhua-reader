package com.dsh.manhua

import android.graphics.Typeface
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.AbsListView
import android.widget.LinearLayout
import android.widget.ListView
import android.text.TextUtils
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * 漫画阅读器（Kotlin 重构）：深色工具栏 + 单页滚动 / 横屏双页 + 手势（翻页/缩放/长按）。
 */
object ComicReaderScreen {

    @JvmStatic
    fun show(a: MainActivity, name: String?, images: JSONArray) {
        a.navLevel = 2
        a.navMode = "comic"
        a.currentChName = name
        a.currentImages = images

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(0xFF000000.toInt())

        // ---------- 顶栏（深色外壳，文字固定亮色，浅色主题下也可见） ----------
        val bar = UiKit.readerBar(a)
        val backBtn = UiKit.text(a, "‹", 30f, Theme.onDark)
        backBtn.gravity = Gravity.CENTER
        backBtn.width = UiKit.dp(a, 38f)
        backBtn.height = UiKit.dp(a, 38f)
        backBtn.setOnClickListener { a.showShelf(null) }
        bar.addView(backBtn)
        val ttl = UiKit.text(a, name ?: "", 16f, Theme.onDark)
        ttl.isSingleLine = true
        ttl.ellipsize = TextUtils.TruncateAt.END
        ttl.setPadding(UiKit.dp(a, 4f), 0, UiKit.dp(a, 6f), 0)
        bar.addView(ttl, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (a.currentChIdx >= 0 && a.currentChapters.length() > 0) {
            val prev = UiKit.text(a, "上一章", 14f, Theme.onDark)
            prev.setTypeface(null, Typeface.BOLD)
            prev.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 8f), UiKit.dp(a, 10f), UiKit.dp(a, 8f))
            if (a.currentChIdx > 0) prev.setOnClickListener { a.openChapter(a.currentChIdx - 1) }
            else prev.setTextColor(Theme.onDarkDisabled)
            bar.addView(prev)
            val next = UiKit.text(a, "下一章", 14f, Theme.onDark)
            next.setTypeface(null, Typeface.BOLD)
            next.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 8f), UiKit.dp(a, 10f), UiKit.dp(a, 8f))
            if (a.currentChIdx < a.currentChapters.length() - 1) next.setOnClickListener { a.openChapter(a.currentChIdx + 1) }
            else next.setTextColor(Theme.onDarkDisabled)
            bar.addView(next)
        }
        bar.setBackgroundColor(Theme.readerBarAlt)
        page.addView(bar)

        if (images.length() == 0) {
            val e = LinearLayout(a)
            e.gravity = Gravity.CENTER
            e.setPadding(0, UiKit.dp(a, 70f), 0, 0)
            e.addView(UiKit.text(a, "这一章没有图片", 15f, Theme.dim))
            page.addView(e, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
            a.showPage(page)
            return
        }

        val lv = ListView(a)
        a.curComicLv = lv
        lv.setBackgroundColor(android.graphics.Color.BLACK)
        lv.setDivider(null)

        val comicPct = UiKit.text(a, "", 12f, Theme.onDarkDim)
        comicPct.setPadding(UiKit.dp(a, 8f), 0, UiKit.dp(a, 8f), 0)
        bar.addView(comicPct)
        val zoomTag = UiKit.text(a, "", 11f, Theme.info)
        zoomTag.setPadding(UiKit.dp(a, 6f), 0, UiKit.dp(a, 6f), 0)
        bar.addView(zoomTag)
        try {
            val z0 = a.store.conf().optInt("comicZoom", 100)
            if (z0 > 101) zoomTag.text = "$z0%"
        } catch (e: Exception) { }

        val autoRun = booleanArrayOf(false)
        var autoTick: Runnable? = null
        val autoBtn = UiKit.text(a, "▶ 自动", 12f, Theme.onDarkDim)
        autoBtn.setPadding(UiKit.dp(a, 8f), UiKit.dp(a, 4f), UiKit.dp(a, 8f), UiKit.dp(a, 4f))
        autoBtn.setOnClickListener {
            autoRun[0] = !autoRun[0]
            autoBtn.text = if (autoRun[0]) "⏸ 暂停" else "▶ 自动"
            autoBtn.setTextColor(if (autoRun[0]) Theme.accent else Theme.onDarkDim)
            if (autoRun[0]) { autoTick?.let { a.ui.post(it) } }
            else { autoTick?.let { a.ui.removeCallbacks(it) } }
        }
        bar.addView(autoBtn)
        autoTick = Runnable {
            if (!autoRun[0]) return@Runnable
            try {
                if (lv.lastVisiblePosition >= lv.count - 1) {
                    autoRun[0] = false
                    autoBtn.text = "▶ 自动"
                    autoBtn.setTextColor(Theme.onDarkDim)
                    a.toast("本章已到末尾")
                    return@Runnable
                }
                lv.smoothScrollBy(UiKit.dp(a, 160f), 700)
            } catch (e: Exception) { }
            a.ui.postDelayed(autoTick!!, 1500)
        }

        lv.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView?, scrollState: Int) { }
            override fun onScroll(v: AbsListView?, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
                try {
                    val pct = if (totalItemCount <= 1) 100
                    else Math.min(100, Math.round((firstVisibleItem + visibleItemCount) * 100.0 / totalItemCount).toInt())
                    comicPct.text = "$pct%"
                } catch (e: Exception) { }
            }
        })

        // 列表底部：大号上一章/下一章
        val mFoot = UiKit.row(a)
        mFoot.setBackgroundColor(Theme.readerBarBg)
        mFoot.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 12f), UiKit.dp(a, 10f), UiKit.dp(a, 40f))
        val fPrev = UiKit.text(a, if (a.currentChIdx > 0) "上一章" else "已是第一章", 16f, Theme.white)
        fPrev.setTypeface(null, Typeface.BOLD)
        fPrev.gravity = Gravity.CENTER
        fPrev.setPadding(0, UiKit.dp(a, 14f), 0, UiKit.dp(a, 14f))
        fPrev.setBackgroundColor(Theme.readerPanel)
        if (a.currentChIdx > 0) fPrev.setOnClickListener { a.openChapter(a.currentChIdx - 1) }
        else fPrev.setTextColor(Theme.onDarkMuted)
        mFoot.addView(fPrev, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val fNext = UiKit.text(a, if (a.currentChIdx >= 0 && a.currentChIdx < a.currentChapters.length() - 1) "下一章" else "已是末章", 16f, Theme.white)
        fNext.setTypeface(null, Typeface.BOLD)
        fNext.gravity = Gravity.CENTER
        fNext.setPadding(0, UiKit.dp(a, 14f), 0, UiKit.dp(a, 14f))
        fNext.setBackgroundColor(Theme.readerPanel2)
        if (a.currentChIdx >= 0 && a.currentChIdx < a.currentChapters.length() - 1) fNext.setOnClickListener { a.openChapter(a.currentChIdx + 1) }
        else fNext.setTextColor(Theme.onDarkMuted)
        val fnext = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        fnext.leftMargin = UiKit.dp(a, 10f)
        mFoot.addView(fNext, fnext)
        lv.addFooterView(mFoot)

        val dualP = a.isDualPage()
        a.pageRerender = Runnable { show(a, name, images) }
        val botRef = arrayOfNulls<LinearLayout>(1)
        val chromeHidden = booleanArrayOf(false)
        val toggleChrome = Runnable {
            chromeHidden[0] = !chromeHidden[0]
            android.util.Log.i("COMIC_TAP", "toggle -> hidden=" + chromeHidden[0])
            bar.visibility = if (chromeHidden[0]) View.GONE else View.VISIBLE
            botRef[0]?.visibility = if (chromeHidden[0]) View.GONE else View.VISIBLE
            a.applyImmersive(chromeHidden[0])
        }
        a.curChromeToggle = toggleChrome

        var savedZoom = 1f
        try { savedZoom = a.store.conf().optInt("comicZoom", 100) / 100f } catch (e: Exception) { }
        if (savedZoom < 1f || savedZoom > 5f) savedZoom = 1f
        val zoomRef = floatArrayOf(savedZoom)
        val adp = ImageAdapter(a, images, false)
        adp.zoom = savedZoom

        val comicGd = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoomRef[0] > 1.01f) {
                    zoomRef[0] = 1f
                    adp.zoom = 1f
                    for (ci in 0 until lv.childCount) {
                        val cv = lv.getChildAt(ci)
                        cv?.scaleX = 1f
                        cv?.scaleY = 1f
                    }
                    zoomTag.text = ""
                    a.toast("缩放已重置 100%")
                    return true
                }
                return false
            }
            override fun onLongPress(e: MotionEvent) {
                try {
                    var pos = lv.pointToPosition(e.x.toInt(), e.y.toInt())
                    if (pos < 0) pos = lv.firstVisiblePosition
                    a.comicImageMenu(images, pos)
                } catch (ex: Exception) { }
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val sw = a.resources.displayMetrics.widthPixels
                val x = e.rawX
                if (x < sw * 0.3f) {
                    try {
                        val first = lv.firstVisiblePosition
                        lv.setSelection(Math.max(0, first - 1))
                    } catch (ex: Exception) { }
                    return true
                }
                if (x > sw * 0.7f) {
                    try {
                        val last = lv.lastVisiblePosition
                        val total = lv.count
                        lv.setSelection(Math.min(total - 1, Math.max(0, last - 1)))
                    } catch (ex: Exception) { }
                    return true
                }
                toggleChrome.run()
                return true
            }
        })

        val comicScale2 = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomRef[0] = Math.max(1f, Math.min(5f, zoomRef[0] * d.scaleFactor))
                adp.zoom = zoomRef[0]
                for (ci in 0 until lv.childCount) {
                    val cv = lv.getChildAt(ci)
                    cv?.scaleX = zoomRef[0]
                    cv?.scaleY = zoomRef[0]
                }
                zoomTag.text = if (zoomRef[0] > 1.01f) "${Math.round(zoomRef[0] * 100)}%" else ""
                return true
            }
            override fun onScaleEnd(d: ScaleGestureDetector) {
                try { val c = a.store.conf(); c.put("comicZoom", Math.round(zoomRef[0] * 100)); a.store.saveConf(c) } catch (e: Exception) { }
                a.toast("缩放 ${Math.round(zoomRef[0] * 100)}%（双击重置）")
            }
        })

        lv.setOnTouchListener { _, e ->
            comicScale2.onTouchEvent(e)
            if (!comicScale2.isInProgress) comicGd.onTouchEvent(e)
            false
        }

        if (dualP) {
            page.addView(a.dualPager(images, toggleChrome, null), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            lv.adapter = adp
            page.addView(lv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // ---------- 底栏 ----------
        val bottom = UiKit.row(a)
        botRef[0] = bottom
        bottom.setBackgroundColor(Theme.readerBarBg)
        bottom.setPadding(UiKit.dp(a, 8f), UiKit.dp(a, 6f), UiKit.dp(a, 8f), UiKit.dp(a, 6f))
        val pv = UiKit.text(a, "上一章", 15f, Theme.onDark)
        pv.setTypeface(null, Typeface.BOLD)
        pv.gravity = Gravity.CENTER
        pv.setPadding(0, UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f))
        if (a.currentChIdx > 0) pv.setOnClickListener { a.openChapter(a.currentChIdx - 1) }
        else pv.setTextColor(Theme.onDarkMuted)
        bottom.addView(pv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val pg = UiKit.text(a, "${a.currentChIdx + 1} / ${a.currentChapters.length()}", 13f, Theme.onDarkDim)
        pg.gravity = Gravity.CENTER
        pg.setPadding(UiKit.dp(a, 8f), 0, UiKit.dp(a, 8f), 0)
        bottom.addView(pg)
        val ms = UiKit.text(a, "多源", 12.5f, Theme.accent)
        ms.gravity = Gravity.CENTER
        ms.setPadding(UiKit.dp(a, 7f), 0, UiKit.dp(a, 7f), 0)
        ms.setOnClickListener { MultiSourceClean.directStart(a) }
        bottom.addView(ms)
        val adClean = UiKit.text(a, "去广告", 12.5f, Theme.accent)
        adClean.gravity = Gravity.CENTER
        adClean.setPadding(UiKit.dp(a, 5f), 0, UiKit.dp(a, 5f), 0)
        adClean.setOnClickListener { MultiSourceClean.confirmAdCleanCurrent(a) }
        bottom.addView(adClean)
        val nx = UiKit.text(a, "下一章", 15f, Theme.onDark)
        nx.setTypeface(null, Typeface.BOLD)
        nx.gravity = Gravity.CENTER
        nx.setPadding(0, UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f))
        if (a.currentChIdx >= 0 && a.currentChIdx < a.currentChapters.length() - 1) nx.setOnClickListener { a.openChapter(a.currentChIdx + 1) }
        else nx.setTextColor(Theme.onDarkMuted)
        bottom.addView(nx, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        page.addView(bottom)
        a.showPage(page)
    }
}
