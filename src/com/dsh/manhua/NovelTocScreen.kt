package com.dsh.manhua

import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import org.json.JSONArray
import org.json.JSONObject

/** 小说全部章节页（Kotlin 重构） */
object NovelTocScreen {
    @JvmStatic
    fun show(a: MainActivity, d: JSONObject, chapters: JSONArray) {
        a.navLevel = 2
        a.navMode = "novel"
        a.curNovelBook = d
        a.curNovelChapters = chapters

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, d.optString("name", "目录"), Runnable { a.showShelf(null) }))

        val lv = ListView(a)
        lv.setBackgroundColor(Theme.bg)
        lv.setDivider(null)
        lv.adapter = object : BaseAdapter() {
            override fun getCount(): Int = chapters.length()
            override fun getItem(p: Int): Any? = chapters.optJSONObject(p)
            override fun getItemId(p: Int): Long = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
                val o = chapters.optJSONObject(p)
                val r = UiKit.row(a)
                r.setBackgroundColor(Theme.bg)
                r.setPadding(UiKit.dp(a, 16f), UiKit.dp(a, 14f), UiKit.dp(a, 16f), UiKit.dp(a, 14f))
                val t = UiKit.text(a, o?.optString("name", "") ?: "", 14.5f, Theme.text2)
                t.isSingleLine = true
                t.ellipsize = TextUtils.TruncateAt.END
                r.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                r.addView(UiKit.text(a, (p + 1).toString(), 12f, Theme.dim))
                r.setOnClickListener { a.openNovelChapter(d, chapters, p) }
                return r
            }
        }
        page.addView(lv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }
}
