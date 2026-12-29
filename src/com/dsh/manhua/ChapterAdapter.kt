package com.dsh.manhua

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray

/** 漫画详情页章节列表适配器（Kotlin 重构，带离线 ✓ / 已读标记） */
class ChapterAdapter(private val a: MainActivity, private val chapters: JSONArray) : BaseAdapter() {

    override fun getCount(): Int = chapters.length()

    override fun getItem(p: Int): Any? = chapters.optJSONObject(p)

    override fun getItemId(p: Int): Long = p.toLong()

    override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
        val wrap: LinearLayout
        val name: TextView
        val num: TextView
        if (convertView is LinearLayout && convertView.childCount == 2 && convertView.getChildAt(0) is LinearLayout) {
            wrap = convertView
            val line = convertView.getChildAt(0) as LinearLayout
            name = line.getChildAt(0) as TextView
            num = line.getChildAt(1) as TextView
        } else {
            wrap = LinearLayout(a)
            wrap.orientation = LinearLayout.VERTICAL
            val line = UiKit.row(a)
            line.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 12f), UiKit.dp(a, 10f), UiKit.dp(a, 12f))
            line.setBackgroundColor(Theme.bg)
            name = UiKit.text(a, "", 14f, Theme.text)
            line.addView(name, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            num = UiKit.text(a, "", 12f, Theme.dim)
            line.addView(num)
            val divider = View(a)
            divider.setBackgroundColor(Theme.line)
            wrap.addView(line)
            wrap.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(a, 0.7f)))
        }
        val c = chapters.optJSONObject(p)
        var tname = if (c == null) "第${p + 1}话" else c.optString("name", "第${p + 1}话")
        val off = c != null && a.currentBook != null && a.isChapterDone(a.currentBook!!.optString("url"), c.optString("url"))
        if (off) tname += "  ✓"
        else {
            try {
                val cb = a.currentBook
                if (cb != null) {
                    val rcf = a.store.conf()
                    val rkf = "comicRead_" + Store.bookHash(cb.optString("url", ""))
                    if (("," + rcf.optString(rkf, "") + ",").contains(",$p,")) tname += "  ·已读"
                }
            } catch (e: Exception) { }
        }
        name.text = tname
        name.setTextColor(if (p == a.currentChIdx) Theme.accent else Theme.text)
        num.text = (p + 1).toString()
        wrap.setOnClickListener { a.openChapter(p) }
        return wrap
    }
}
