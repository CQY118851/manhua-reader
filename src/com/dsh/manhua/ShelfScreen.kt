package com.dsh.manhua

import android.app.AlertDialog
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.view.inputmethod.EditorInfo
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.text.InputType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 书架页（Kotlin 重构）：漫画书架 + 小说书架。
 */
object ShelfScreen {

    // ======================= 漫画书架 =======================
    @JvmStatic
    fun showComic(a: MainActivity, msg: String?) {
        a.navLevel = 0
        a.navMode = "comic"
        a.pageRerender = null
        if ("novel" == a.shelfMode) { a.showNovelShelf(msg); return }
        val shelf: JSONArray = a.store.shelf()

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)

        // ---- 顶栏 ----
        val bar = UiKit.row(a)
        bar.setBackgroundColor(Theme.bg)
        bar.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 8f), UiKit.dp(a, 6f), UiKit.dp(a, 4f))
        val title = UiKit.text(a, "书架", 20f, Theme.text)
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val md = UiKit.smallButton(a, "小说", false)
        md.setOnClickListener { a.setShelfMode("novel") }
        bar.addView(md)
        val imp = UiKit.smallButton(a, "链接", false)
        imp.setOnClickListener { a.importDialog() }
        bar.addView(imp)
        val dl = UiKit.smallButton(a, "下载", false)
        dl.setOnClickListener { a.showDownloads() }
        bar.addView(dl)
        val set = UiKit.smallButton(a, "⋯", false)
        val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        slp.leftMargin = UiKit.dp(a, 6f)
        set.setOnClickListener {
            AlertDialog.Builder(a)
                .setTitle("书架菜单")
                .setItems(arrayOf("刷新列表", "清理离线内容", "设置", "图源管理", "导入链接")) { d, w ->
                    when (w) {
                        0 -> a.checkUpdates(true)
                        1 -> a.clearOfflineDialog()
                        2 -> a.showSettings()
                        3 -> a.showSources()
                        else -> a.importDialog()
                    }
                }.setNegativeButton("取消", null).show()
        }
        bar.addView(set, slp)
        page.addView(bar)
        page.addView(a.modeSwitch())

        // ---- 顶部统计 ----
        try {
            val comicOff = countComicOffline(a)
            val stat = UiKit.text(a, "藏书 ${shelf.length()} 本 · 离线 $comicOff 话", 11f, Theme.dim)
            stat.setPadding(UiKit.dp(a, 14f), 0, UiKit.dp(a, 14f), UiKit.dp(a, 4f))
            page.addView(stat)
        } catch (e: Exception) { }

        // ---- 搜索行 ----
        val sr = UiKit.row(a)
        sr.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 4f), UiKit.dp(a, 10f), UiKit.dp(a, 10f))
        val input = EditText(a)
        input.hint = "搜索漫画…"
        UiKit.inputStyle(a, input)
        input.setTextSize(15f)
        sr.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val srcBtn = UiKit.smallButton(a, if ("all" == a.searchSrc) "全部源" else a.searchSrc, false)
        srcBtn.maxWidth = UiKit.dp(a, 110f)
        srcBtn.ellipsize = TextUtils.TruncateAt.END
        srcBtn.isSingleLine = true
        srcBtn.setOnClickListener { a.pickSearchSource() }
        val srclp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        srclp.leftMargin = UiKit.dp(a, 6f)
        sr.addView(srcBtn, srclp)

        val go = UiKit.button(a, "搜索", true)
        go.setOnClickListener {
            val k = input.text.toString().trim()
            if (k.isEmpty()) { a.toast("先输入关键词"); return@setOnClickListener }
            a.doSearch(k)
        }
        val glp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        glp.leftMargin = UiKit.dp(a, 6f)
        sr.addView(go, glp)
        page.addView(sr)

        if (msg != null) a.toast(msg)

        if (shelf.length() == 0) {
            val empty = LinearLayout(a)
            empty.orientation = LinearLayout.VERTICAL
            empty.gravity = Gravity.CENTER_HORIZONTAL
            empty.setPadding(UiKit.dp(a, 24f), UiKit.dp(a, 70f), UiKit.dp(a, 24f), 0)
            empty.addView(UiKit.text(a, "书架还是空的", 16f, Theme.dim))
            val s = UiKit.text(a, "上面搜一本漫画，点进详情后加入书架", 13f, Theme.dim)
            s.setPadding(0, UiKit.dp(a, 8f), 0, 0)
            empty.addView(s)
            page.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            val gv = GridView(a)
            gv.setBackgroundColor(Theme.bg)
            gv.numColumns = a.cols
            gv.horizontalSpacing = UiKit.dp(a, 10f)
            gv.verticalSpacing = UiKit.dp(a, 12f)
            gv.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), UiKit.dp(a, 16f))
            gv.clipToPadding = false
            val sorted = JSONArray()
            val hiList = ArrayList<JSONObject>()
            val loList = ArrayList<JSONObject>()
            for (i in 0 until shelf.length()) {
                val o = shelf.optJSONObject(i) ?: continue
                if (o.optInt("unread", 0) > 0) hiList.add(o) else loList.add(o)
            }
            for (o in hiList) sorted.put(o)
            for (o in loList) sorted.put(o)
            gv.adapter = BookAdapter(a, sorted, true)
            page.addView(gv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        a.showPage(page)
    }

    private fun countComicOffline(a: MainActivity): Int {
        var comicOff = 0
        val ds1 = a.offlineDir().listFiles()
        if (ds1 != null) for (d0 in ds1) {
            val chs0 = d0.listFiles()
            if (chs0 != null) comicOff += chs0.size
        }
        return comicOff
    }

    // ======================= 小说书架 =======================
    @JvmStatic
    fun showNovel(a: MainActivity, msg: String?) {
        a.navLevel = 0
        a.navMode = "novel"
        a.pageRerender = null
        val shelf = a.filterShelf(a.sortShelf(a.store.novelShelf()))

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)

        // ---- 顶栏 ----
        val tb = UiKit.row(a)
        tb.setBackgroundColor(Theme.bg)
        tb.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 10f), UiKit.dp(a, 10f), UiKit.dp(a, 2f))
        val t1 = UiKit.text(a, "小说书架", 19f, Theme.text)
        t1.setTypeface(null, android.graphics.Typeface.BOLD)
        tb.addView(t1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val comB = UiKit.smallButton(a, "漫画", false)
        comB.setOnClickListener { a.setShelfMode("comic") }
        tb.addView(comB)
        val impB = UiKit.smallButton(a, "链接", false)
        impB.setOnClickListener { a.importNovelByUrl() }
        tb.addView(impB)
        val dlB = UiKit.smallButton(a, "下载", false)
        dlB.setOnClickListener { a.showDownloads() }
        val dlbp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        dlbp.leftMargin = UiKit.dp(a, 6f)
        tb.addView(dlB, dlbp)
        val setB = UiKit.smallButton(a, "⋯", false)
        setB.setOnClickListener {
            val labels = arrayOf(
                "排序 · ${a.shelfSortName()}",
                "筛选 · ${a.shelfFilterName()}",
                "阅读历史",
                "书签",
                "设置",
                "书源健康检查",
                "清理离线内容",
                "导入链接",
                "下载与缓存"
            )
            AlertDialog.Builder(a)
                .setTitle("书架菜单")
                .setItems(labels) { d, w ->
                    when (w) {
                        0 -> showSortDialog(a)
                        1 -> showFilterDialog(a)
                        2 -> a.showReadHistory()
                        3 -> a.showBookmarks()
                        4 -> a.showSettings()
                        5 -> a.checkSources()
                        6 -> a.clearOfflineDialog()
                        7 -> a.importNovelByUrl()
                        else -> {
                            a.showDownloads()
                        }
                    }
                }.setNegativeButton("取消", null).show()
        }
        val sbp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sbp.leftMargin = UiKit.dp(a, 6f)
        tb.addView(setB, sbp)
        page.addView(tb)
        page.addView(a.modeSwitch())

        // ---- 顶部统计 ----
        try {
            val shN = a.store.novelShelf()
            var offN2 = 0
            val dsN = a.novelOfflineDir().listFiles()
            if (dsN != null) for (dN in dsN) {
                val fsN = dN.listFiles()
                if (fsN != null) for (fN in fsN) {
                    if (!fN.isFile || fN.length() <= 20) continue
                    if ("failed.txt" == fN.name) continue
                    offN2++
                }
            }
            val statN = UiKit.text(a, "藏书 ${shN.length()} 本 · 离线 $offN2 章", 11f, Theme.dim)
            statN.setPadding(UiKit.dp(a, 14f), 0, UiKit.dp(a, 14f), UiKit.dp(a, 4f))
            page.addView(statN)
        } catch (e: Exception) { }

        // ---- 搜索行 ----
        val sr = UiKit.row(a)
        sr.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 2f), UiKit.dp(a, 10f), UiKit.dp(a, 10f))
        val input = EditText(a)
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        input.setOnEditorActionListener { v, actionId, ev ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.keyCode == android.view.KeyEvent.KEYCODE_ENTER)) {
                val k = v.text.toString().trim()
                if (k.isNotEmpty()) a.doNovelSearch(k)
                true
            } else false
        }
        input.hint = "搜小说…"
        UiKit.inputStyle(a, input)
        input.setTextSize(15f)
        sr.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val srcBtn = UiKit.smallButton(a, if ("all" == a.novelSid) "全部源" else Novels.nameOf(a.novelSid), false)
        srcBtn.maxWidth = UiKit.dp(a, 104f)
        srcBtn.ellipsize = TextUtils.TruncateAt.END
        srcBtn.isSingleLine = true
        srcBtn.setOnClickListener { a.pickNovelSource() }
        val srclp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        srclp.leftMargin = UiKit.dp(a, 6f)
        sr.addView(srcBtn, srclp)

        val go = UiKit.button(a, "搜索", true)
        go.setOnClickListener {
            val k = input.text.toString().trim()
            if (k.isEmpty()) { a.toast("先输入关键词"); return@setOnClickListener }
            a.doNovelSearch(k)
        }
        val glp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        glp.leftMargin = UiKit.dp(a, 6f)
        sr.addView(go, glp)
        page.addView(sr)

        // ---- 搜索历史 ----
        try {
            val hist = a.store.searchHistory()
            if (hist.length() > 0) {
                val hs = HorizontalScrollView(a)
                hs.isHorizontalScrollBarEnabled = false
                val hrow = LinearLayout(a)
                hrow.orientation = LinearLayout.HORIZONTAL
                hrow.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), UiKit.dp(a, 6f))
                for (hi in 0 until minOf(10, hist.length())) {
                    val hk = hist.optString(hi, "")
                    if (hk.isEmpty()) continue
                    val hb = UiKit.smallButton(a, hk, false)
                    hb.setTextSize(12f)
                    hb.setOnClickListener { a.doNovelSearch(hk) }
                    val hlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    hlp.rightMargin = UiKit.dp(a, 6f)
                    hrow.addView(hb, hlp)
                }
                val histClr = UiKit.smallButton(a, "清空", false)
                histClr.setTextSize(12f)
                histClr.alpha = 0.6f
                histClr.setOnClickListener { a.store.clearSearchHistory(); a.showNovelShelf(null) }
                hrow.addView(histClr)
                hs.addView(hrow)
                page.addView(hs)
            }
        } catch (e: Exception) { }

        if (msg != null) a.toast(msg)

        if (shelf.length() == 0) {
            val empty = LinearLayout(a)
            empty.orientation = LinearLayout.VERTICAL
            empty.gravity = Gravity.CENTER_HORIZONTAL
            empty.setPadding(UiKit.dp(a, 24f), UiKit.dp(a, 60f), UiKit.dp(a, 24f), 0)
            empty.addView(UiKit.text(a, "小说书架还是空的", 16f, Theme.dim))
            val s1 = UiKit.text(a, "上面搜一本小说，进详情后点「加入书架」", 13f, Theme.dim)
            s1.setPadding(0, UiKit.dp(a, 8f), 0, 0)
            empty.addView(s1)
            val s2 = UiKit.text(a, "轻小说文库只能粘贴书页链接添加", 12f, Theme.dim)
            s2.setPadding(0, UiKit.dp(a, 6f), 0, 0)
            empty.addView(s2)
            page.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            val gv = GridView(a)
            gv.setBackgroundColor(Theme.bg)
            gv.numColumns = a.cols
            gv.horizontalSpacing = UiKit.dp(a, 10f)
            gv.verticalSpacing = UiKit.dp(a, 12f)
            gv.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), UiKit.dp(a, 16f))
            gv.clipToPadding = false
            gv.adapter = BookAdapter(a, shelf, true, true)
            page.addView(gv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        a.showPage(page)
    }

    private fun showSortDialog(a: MainActivity) {
        val opts = arrayOf("最近阅读优先", "最近加入优先", "按书名排序", "按进度排序")
        AlertDialog.Builder(a)
            .setTitle("书架排序")
            .setItems(opts) { d, w ->
                try { val c = a.store.conf(); c.put("shelfSort", w); a.store.saveConf(c) } catch (e: Exception) { }
                a.showNovelShelf(null)
            }.setNegativeButton("取消", null).show()
    }

    private fun showFilterDialog(a: MainActivity) {
        val opts = arrayOf("全部", "在读", "未读", "已读完")
        var curF = 0
        try { curF = a.store.conf().optInt("shelfFilter", 0) } catch (e: Exception) { }
        AlertDialog.Builder(a)
            .setTitle("书架筛选")
            .setSingleChoiceItems(opts, curF) { d, w ->
                try { val c = a.store.conf(); c.put("shelfFilter", w); a.store.saveConf(c) } catch (e: Exception) { }
                d.dismiss()
                a.showNovelShelf(null)
            }
            .setNegativeButton("取消", null).show()
    }
}
