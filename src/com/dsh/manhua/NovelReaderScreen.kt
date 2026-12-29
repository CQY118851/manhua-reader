package com.dsh.manhua

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentFilter
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小说阅读器（Kotlin 重构）：深色工具栏 + 竖屏滚动 / 横屏单页左右翻页 + 手势/长按菜单。
 */
object NovelReaderScreen {

    @JvmStatic
    fun show(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        val txt = text ?: ""
        val ntoggleRef = arrayOfNulls<Runnable>(1)
        val tapX = floatArrayOf(-1f)
        a.navLevel = 2
        a.navMode = "novel"
        a.curNovelBook = book
        a.curNovelChapters = chapters
        a.curNovelIdx = idx
        var curUrl = ""
        try { curUrl = chapters.getJSONObject(idx).optString("url", "") } catch (e: Exception) { }
        a.saveNovelPos2(book.optString("url"), idx, cname, curUrl)
        try { a.store.addHistory(book.optString("url"), book.optString("name", ""), cname, idx) } catch (e: Exception) { }
        try {
            val rc = a.store.conf()
            rc.put("readCount", rc.optInt("readCount", 0) + 1)
            a.store.saveConf(rc)
        } catch (e: Exception) { }

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)

        // ---------- 顶栏（深色阅读器外壳） ----------
        val bar = UiKit.readerBar(a)
        val back = UiKit.text(a, "‹", 30f, Theme.onDark)
        back.gravity = Gravity.CENTER
        back.width = UiKit.dp(a, 38f)
        back.height = UiKit.dp(a, 38f)
        back.setOnClickListener { a.showNovelDetail(book, chapters) }
        bar.addView(back)

        val pct = if (chapters.length() <= 1) 100 else Math.round((idx + 1) * 100.0 / chapters.length()).toInt()
        val chars = txt.replace("［插图］", "").length
        val minEst = Math.max(1, Math.round(chars / 400f))
        val head = (if (cname.isNullOrEmpty()) "第 ${idx + 1} 章" else cname) +
                "  ${idx + 1}/${chapters.length()} · $pct%" +
                (if (chars > 100) " · 约${minEst}分钟" else "")
        var clockTxt = ""
        try {
            clockTxt = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())
            val bi = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (bi != null) {
                val lv = bi.getIntExtra("level", -1)
                val sc = bi.getIntExtra("scale", 100)
                if (lv >= 0 && sc > 0) clockTxt += " · ${lv * 100 / sc}%"
            }
        } catch (e: Exception) { }
        if (clockTxt.isNotEmpty()) {
            val clockV = UiKit.text(a, clockTxt, 11f, Theme.onDarkDim)
            clockV.setPadding(UiKit.dp(a, 6f), 0, UiKit.dp(a, 8f), 0)
            bar.addView(clockV)
        }
        val title = UiKit.text(a, head, 14f, Theme.onDark)
        title.isSingleLine = true
        title.ellipsize = TextUtils.TruncateAt.END
        title.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), 0)
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val toc = UiKit.readerButton(a, "目录", false)
        toc.setOnClickListener { a.showNovelToc(book, chapters) }
        bar.addView(toc)
        page.addView(bar)

        val dual = a.isDualPage()
        val rerenderN = Runnable { show(a, book, chapters, idx, cname, txt) }
        a.pageRerender = rerenderN

        // 后台预取下一章，翻页更快
        try {
            val nxt = if (idx + 1 < chapters.length()) chapters.optJSONObject(idx + 1) else null
            if (nxt != null) {
                val nu = nxt.optString("url", "")
                val nsid = book.optString("sid", "lnv")
                val bUrl = book.optString("url", "")
                if (nu.isNotEmpty() && !a.novelOfflineFile(bUrl, nu).isFile) {
                    if (a.prefetchPool == null) a.prefetchPool = java.util.concurrent.Executors.newFixedThreadPool(1)
                    a.prefetchPool!!.execute {
                        try { Thread.sleep(400); Novels.content(nsid, nu) } catch (e: Exception) { }
                    }
                }
            }
        } catch (e: Exception) { }

        val sv = ScrollView(a)
        a.curScrollSv = sv
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        val nbBg = a.novelBgColor()
        val nbFg = a.novelFgColor()
        page.setBackgroundColor(nbBg)
        val body = TextView(a)
        body.typeface = a.novelTypeface()
        body.text = txt
        body.setTextSize(a.novelFont.toFloat())
        body.setTextColor(nbFg)
        body.setLineSpacing(UiKit.dp(a, (a.novelLine - 1f) * a.novelFont).toFloat(), 1f)
        body.setPadding(UiKit.dp(a, a.novelPadH.toFloat()), UiKit.dp(a, a.novelPadV.toFloat()),
            UiKit.dp(a, a.novelPadH.toFloat()), UiKit.dp(a, 10f))

        val skipScroll = booleanArrayOf(false)
        if (dual && !txt.contains("［插图］")) {
            // ---------- 横屏：单页左右翻页 ----------
            val per = a.novelPageCapacity()
            val total = Math.max(1, (txt.length + per - 1) / per)
            val cur = intArrayOf(0)
            val pageView = TextView(a)
            pageView.setTextSize(a.novelFont.toFloat())
            pageView.setTextColor(nbFg)
            pageView.setLineSpacing(UiKit.dp(a, (a.novelLine - 1f) * a.novelFont).toFloat(), 1f)
            pageView.setPadding(UiKit.dp(a, a.novelPadH.toFloat()), UiKit.dp(a, a.novelPadV.toFloat()),
                UiKit.dp(a, a.novelPadH.toFloat()), UiKit.dp(a, 8f))

            val pageBox = LinearLayout(a)
            pageBox.orientation = LinearLayout.VERTICAL
            pageBox.addView(pageView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            val pageInfo = UiKit.text(a, "", 12f, Theme.dim)
            pageInfo.gravity = Gravity.CENTER
            pageBox.addView(pageInfo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            val drawP = Runnable {
                pageView.text = a.novelPageText(txt, cur[0], per)
                pageInfo.text = "第 ${cur[0] + 1} / $total 页"
                if (cur[0] > 0) {
                    pageView.alpha = 0f
                    pageView.animate().alpha(1f).setDuration(140).start()
                }
            }
            val fwdP = Runnable {
                if (cur[0] + 1 < total) { cur[0] += 1; drawP.run() }
                else if (idx + 1 < chapters.length()) a.openNovelChapter(book, chapters, idx + 1)
                else a.toast("已经是最后一页")
            }
            val backP = Runnable {
                if (cur[0] > 0) { cur[0] -= 1; drawP.run() }
                else if (idx > 0) a.openNovelChapter(book, chapters, idx - 1)
                else a.toast("已经是第一页")
            }
            pageView.setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN) tapX[0] = e.rawX
                false
            }
            pageView.setOnClickListener {
                val sw = a.resources.displayMetrics.widthPixels
                if (tapX[0] > 0 && tapX[0] < sw * 0.33f) { backP.run(); return@setOnClickListener }
                if (tapX[0] > sw * 0.67f) { fwdP.run(); return@setOnClickListener }
                ntoggleRef[0]?.run()
            }
            drawP.run()
            page.addView(pageBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            skipScroll[0] = true
        } else {
            if (txt.contains("［插图］")) a.addNovelBlocks(col, txt, false) else col.addView(body)
        }

        // ---------- 章节末按钮 ----------
        val endBar = UiKit.row(a)
        endBar.setPadding(UiKit.dp(a, 18f), UiKit.dp(a, 10f), UiKit.dp(a, 18f), UiKit.dp(a, 60f))
        val hasPrev0 = idx > 0
        val hasNext0 = idx + 1 < chapters.length()
        val ePrev = UiKit.smallButton(a, if (hasPrev0) "上一章" else "已是第一章", false)
        if (hasPrev0) ePrev.setOnClickListener { a.openNovelChapter(book, chapters, idx - 1) } else ePrev.alpha = 0.4f
        endBar.addView(ePrev, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val elp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        elp.leftMargin = UiKit.dp(a, 10f)
        val eNext = UiKit.smallButton(a, if (hasNext0) "下一章" else "已是末章", true)
        if (hasNext0) eNext.setOnClickListener { a.openNovelChapter(book, chapters, idx + 1) } else eNext.alpha = 0.4f
        endBar.addView(eNext, elp)
        col.addView(endBar)

        if (!skipScroll[0]) {
            sv.addView(col)
            page.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // ---------- 底部工具栏 ----------
        val foot = UiKit.readerBar(a)
        foot.setPadding(UiKit.dp(a, 8f), UiKit.dp(a, 6f), UiKit.dp(a, 8f), UiKit.dp(a, 10f))
        val prev = UiKit.readerButton(a, "上一章", false)
        prev.setOnClickListener {
            if (idx <= 0) { a.toast("已经是第一章"); return@setOnClickListener }
            a.openNovelChapter(book, chapters, idx - 1)
        }
        if (idx <= 0) prev.alpha = 0.4f
        foot.addView(prev, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val smaller = UiKit.readerButton(a, "A-", false)
        smaller.setOnClickListener {
            if (a.novelFont > 13) a.novelFont -= 1
            body.setTextSize(a.novelFont.toFloat())
            try { val c = a.store.conf(); c.put("novelFont", a.novelFont); a.store.saveConf(c) } catch (e: Exception) { }
            if (dual) { a.pageRerender = null; show(a, book, chapters, idx, cname, txt); return@setOnClickListener }
        }
        val mlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        mlp.leftMargin = UiKit.dp(a, 6f)
        mlp.rightMargin = UiKit.dp(a, 6f)
        foot.addView(smaller, mlp)

        val bigger = UiKit.readerButton(a, "A+", false)
        bigger.setOnClickListener {
            if (a.novelFont < 26) a.novelFont += 1
            body.setTextSize(a.novelFont.toFloat())
            try { val c = a.store.conf(); c.put("novelFont", a.novelFont); a.store.saveConf(c) } catch (e: Exception) { }
            if (dual) { a.pageRerender = null; show(a, book, chapters, idx, cname, txt); return@setOnClickListener }
        }
        foot.addView(bigger)

        val typo = UiKit.readerButton(a, "排版", false)
        typo.setOnClickListener { a.novelTypography(book, chapters, idx, cname, txt) }
        val tlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        tlp.leftMargin = UiKit.dp(a, 6f)
        tlp.rightMargin = UiKit.dp(a, 6f)
        foot.addView(typo, tlp)

        val moreB = UiKit.readerButton(a, "⋯", false)
        moreB.setOnClickListener { a.novelMoreMenu(book, chapters, idx, cname, txt) }
        val mblp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        mblp.leftMargin = UiKit.dp(a, 6f)
        foot.addView(moreB, mblp)

        val next = UiKit.readerButton(a, if (idx + 1 >= chapters.length()) "已是末章" else "下一章", true)
        next.setOnClickListener {
            if (idx + 1 >= chapters.length()) { a.toast("已经是最后一章"); return@setOnClickListener }
            a.openNovelChapter(book, chapters, idx + 1)
        }
        val nlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        nlp.leftMargin = UiKit.dp(a, 6f)
        foot.addView(next, nlp)
        page.addView(foot)

        // ---------- 隐藏/显示上下栏 ----------
        val nhidden = booleanArrayOf(false)
        val ntoggle = Runnable {
            nhidden[0] = !nhidden[0]
            bar.visibility = if (nhidden[0]) View.GONE else View.VISIBLE
            foot.visibility = if (nhidden[0]) View.GONE else View.VISIBLE
            a.applyImmersive(nhidden[0])
        }
        ntoggleRef[0] = ntoggle
        a.curChromeToggle = ntoggle

        // 竖屏：在正文空白处左右滑动翻章
        val chGd = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null || e2 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (Math.abs(dx) < UiKit.dp(a, 70f) || Math.abs(dx) < Math.abs(dy) * 1.6f) return false
                if (dx < 0) {
                    if (idx + 1 < chapters.length()) a.openNovelChapter(book, chapters, idx + 1)
                    else a.toast("已经是最后一章")
                } else {
                    if (idx > 0) a.openNovelChapter(book, chapters, idx - 1)
                    else a.toast("已经是第一章")
                }
                return true
            }
        })
        val scaleGd = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val f = d.scaleFactor
                if (f > 1.08f && a.novelFont < 26) {
                    a.novelFont += 1
                    try { val c = a.store.conf(); c.put("novelFont", a.novelFont); a.store.saveConf(c) } catch (e: Exception) { }
                    body.setTextSize(a.novelFont.toFloat())
                    return true
                }
                if (f < 0.92f && a.novelFont > 13) {
                    a.novelFont -= 1
                    try { val c = a.store.conf(); c.put("novelFont", a.novelFont); a.store.saveConf(c) } catch (e: Exception) { }
                    body.setTextSize(a.novelFont.toFloat())
                    return true
                }
                return false
            }
        })
        sv.setOnTouchListener { _, e ->
            scaleGd.onTouchEvent(e)
            if (!scaleGd.isInProgress) chGd.onTouchEvent(e)
            false
        }

        // 长按正文：本章操作
        sv.setOnLongClickListener {
            val plain = txt.replace("［插图］", "")
            AlertDialog.Builder(a)
                .setTitle("本章操作")
                .setItems(arrayOf("📋 复制本章全文", "📄 查看本章字数", "💾 缓存本章（离线用）")) { _, w ->
                    if (w == 0) {
                        try {
                            val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("chapter", (cname ?: "") + "\n\n" + plain))
                            a.toast("已复制本章（${plain.length} 字）")
                        } catch (e: Exception) { a.toast("复制失败") }
                    } else if (w == 2) {
                        try {
                            val chU = chapters.optJSONObject(idx)?.optString("url", "") ?: ""
                            val f = a.novelOfflineFile(book.optString("url", ""), chU)
                            if (f.isFile) { a.toast("本章已缓存"); return@setItems }
                            f.parentFile?.mkdirs()
                            val fw = FileWriter(f)
                            fw.write(txt)
                            fw.close()
                            a.toast("已缓存本章，离线可读")
                        } catch (e: Exception) { a.toast("缓存失败") }
                    } else {
                        a.toast("本章 ${plain.length} 字，约 ${Math.max(1, Math.round(plain.length / 400f))} 分钟")
                    }
                }.setNegativeButton("取消", null).show()
            true
        }
        val tapToggle = View.OnClickListener { ntoggle.run() }
        body.setOnClickListener(tapToggle)

        // ---------- 底部进度条 ----------
        val pbar = SeekBar(a)
        pbar.max = 1000
        pbar.progress = 0
        pbar.setPadding(0, 0, 0, 0)
        pbar.minimumHeight = UiKit.dp(a, 3f)
        page.addView(pbar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(a, 22f)))
        pbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { }
            override fun onStartTrackingTouch(s: SeekBar?) { }
            override fun onStopTrackingTouch(s: SeekBar?) {
                try {
                    val child = sv.getChildAt(0) ?: return
                    val max = Math.max(0, child.height - sv.height)
                    sv.scrollTo(0, (max.toLong() * (s?.progress ?: 0) / 1000).toInt())
                } catch (e: Exception) { }
            }
        })

        val autoNextFired = booleanArrayOf(false)
        val scrollKey = "sy_" + Store.md5(book.optString("url", "") + "|" + curUrl)
        try {
            val sy0 = a.store.conf().optInt(scrollKey, 0)
            if (sy0 > 0) sv.post { try { sv.scrollTo(0, sy0) } catch (e: Exception) { } }
        } catch (e: Exception) { }

        sv.setOnScrollChangeListener { v, sx, sy, ox, oy ->
            try {
                val child = (v as ScrollView).getChildAt(0) ?: return@setOnScrollChangeListener
                val max = child.height - v.height
                val p = if (max <= 0) 1000 else (1000L * sy / max).toInt()
                pbar.progress = Math.max(0, Math.min(1000, p))
                // 自动下一章：滚到最底部且开关打开
                if (max > 0 && sy >= max - UiKit.dp(a, 30f) && a.store.conf().optBoolean("autoNextChapter", false)
                        && idx + 1 < chapters.length() && !autoNextFired[0]) {
                    autoNextFired[0] = true
                    a.toast("已到底部，即将进入下一章…")
                    a.ui.postDelayed({ a.openNovelChapter(book, chapters, idx + 1) }, 1200)
                }
            } catch (e: Exception) { }
            a.saveScrollDelayed(scrollKey, sy)
        }
        a.showPage(page)
    }
}
