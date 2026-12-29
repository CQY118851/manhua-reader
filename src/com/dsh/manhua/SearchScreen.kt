package com.dsh.manhua

import android.app.AlertDialog
import android.view.Gravity
import android.widget.GridView
import android.widget.LinearLayout
import org.json.JSONArray

/** 搜索结果页（漫画/小说）与搜索源选择弹窗（Kotlin 重构） */
object SearchScreen {

    @JvmStatic
    fun showSearchResults(a: MainActivity, key: String, items: JSONArray) {
        a.navLevel = 1
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, "搜索：$key（${items.length()}）", Runnable { a.showShelf(null) }))
        if (items.length() == 0) {
            val e = LinearLayout(a)
            e.gravity = Gravity.CENTER
            e.setPadding(0, UiKit.dp(a, 70f), 0, 0)
            e.addView(UiKit.text(a, "没有找到结果", 15f, Theme.dim))
            page.addView(e, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            val gv = GridView(a)
            gv.setBackgroundColor(Theme.bg)
            gv.numColumns = a.cols
            gv.horizontalSpacing = UiKit.dp(a, 10f)
            gv.verticalSpacing = UiKit.dp(a, 12f)
            gv.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 4f), UiKit.dp(a, 10f), UiKit.dp(a, 16f))
            gv.clipToPadding = false
            a.searchData = items
            a.searchAdapter = BookAdapter(a, items, false)
            gv.adapter = a.searchAdapter
            page.addView(gv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        a.showPage(page)
    }

    @JvmStatic
    fun showNovelResults(a: MainActivity, key: String, data: JSONArray) {
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, "「$key」", Runnable { a.showShelf(null) }))
        val hint = UiKit.text(a, "找到 ${data.length()} 本 · 数据来自 " + (if ("all" == a.novelSid) "全部源" else Novels.nameOf(a.novelSid)), 12f, Theme.dim)
        hint.setPadding(UiKit.dp(a, 14f), 0, UiKit.dp(a, 14f), UiKit.dp(a, 8f))
        page.addView(hint)
        if (data.length() == 0) {
            val empty = LinearLayout(a)
            empty.gravity = Gravity.CENTER_HORIZONTAL
            empty.setPadding(UiKit.dp(a, 24f), UiKit.dp(a, 60f), UiKit.dp(a, 24f), 0)
            empty.addView(UiKit.text(a, "没搜到，换个关键词试试", 15f, Theme.dim))
            page.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            val gv = GridView(a)
            gv.setBackgroundColor(Theme.bg)
            gv.numColumns = a.cols
            gv.horizontalSpacing = UiKit.dp(a, 10f)
            gv.verticalSpacing = UiKit.dp(a, 12f)
            gv.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), UiKit.dp(a, 16f))
            gv.clipToPadding = false
            gv.adapter = BookAdapter(a, data, false, true)
            a.novelGrid = gv
            a.novelData = data
            page.addView(gv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        a.showPage(page)
    }

    @JvmStatic
    fun updateNovelResults(a: MainActivity, data: JSONArray) {
        val g = a.novelGrid ?: return
        a.novelData = data
        g.adapter = BookAdapter(a, data, false, true)
    }

    @JvmStatic
    fun pickSearchSource(a: MainActivity) {
        val names = ArrayList<String>()
        val vals = ArrayList<String>()
        names.add("全部图源"); vals.add("all")
        names.add("◯ 包子漫画"); vals.add("◯ 包子漫画")
        val arr = a.store.sources.list()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null) { names.add(o.optString("name")); vals.add(o.optString("name")) }
        }
        AlertDialog.Builder(a)
            .setTitle("选择搜索源")
            .setItems(names.toTypedArray()) { _, w ->
                a.searchSrc = vals[w]
                a.showShelf(null)
            }.show()
    }

    @JvmStatic
    fun pickNovelSource(a: MainActivity) {
        val names = Array(Novels.NAMES.size + 1) { if (it == 0) "全部源" else Novels.NAMES[it - 1] }
        val ids = Array(Novels.NAMES.size + 1) { if (it == 0) "all" else Novels.IDS[it - 1] }
        var cur = 0
        for (i in ids.indices) if (ids[i] == a.novelSid) cur = i
        AlertDialog.Builder(a)
            .setTitle("小说搜索源")
            .setSingleChoiceItems(names, cur) { d, w ->
                a.novelSid = ids[w]
                d.dismiss()
                a.showShelf(null)
            }.show()
    }
}
