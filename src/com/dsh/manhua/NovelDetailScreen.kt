package com.dsh.manhua

import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 小说详情页（Kotlin 重构）：头部信息 + 操作按钮 + 可搜索目录列表。
 */
object NovelDetailScreen {

    @JvmStatic
    fun show(a: MainActivity, d: JSONObject, chapters: JSONArray) {
        a.navLevel = 1
        a.navMode = "novel"
        a.curNovelBook = d
        a.curNovelChapters = chapters
        a.pageRerender = null
        val saved = a.novelPosOf(d, chapters)

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, d.optString("name", "小说"), Runnable { a.showShelf(null) }))

        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(UiKit.dp(a, 12f), UiKit.dp(a, 8f), UiKit.dp(a, 12f), UiKit.dp(a, 8f))

        val head = UiKit.row(a)
        head.gravity = Gravity.TOP
        val cover = ImageView(a)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.background = UiKit.roundBg(a, Theme.bg2, 12f)
        val cv = d.optString("cover", "")
        if (cv.isNotEmpty()) a.loader.load(cv, d.optString("ref", ""), cover, 0)
        head.addView(cover, LinearLayout.LayoutParams(UiKit.dp(a, 100f), UiKit.dp(a, 133f)))

        val info = LinearLayout(a)
        info.orientation = LinearLayout.VERTICAL
        info.setPadding(UiKit.dp(a, 14f), 0, 0, 0)
        val nm = UiKit.text(a, d.optString("name", ""), 17f, Theme.text)
        nm.maxLines = 3
        info.addView(nm)
        val au = d.optString("author", "")
        if (au.isNotEmpty()) {
            val av = UiKit.text(a, au, 13f, Theme.dim)
            av.setPadding(0, UiKit.dp(a, 6f), 0, 0)
            info.addView(av)
        }
        val src = d.optString("source", "")
        var offN = 0
        try {
            val of0 = File(a.novelOfflineDir(), Store.bookHash(d.optString("url", ""))).listFiles()
            if (of0 != null) for (f0 in of0) {
                if (!f0.isFile || f0.length() <= 20) continue
                if ("failed.txt" == f0.name) continue
                offN++
            }
        } catch (e: Exception) { }
        var totalBytes = 0L
        try {
            val ofB = File(a.novelOfflineDir(), Store.bookHash(d.optString("url", ""))).listFiles()
            if (ofB != null) for (fB in ofB) if (fB.isFile) totalBytes += fB.length()
        } catch (e: Exception) { }
        val sizeHint = if (totalBytes > 0) " · 约 " + maxOf(1L, totalBytes / 2600) + " 千字" else ""
        val sc = UiKit.text(a, src + " · 共 " + chapters.length() + " 章" +
                (if (offN > 0) " · 已存 $offN" else "") + sizeHint, 12f, Theme.accent)
        sc.setPadding(0, UiKit.dp(a, 6f), 0, 0)
        info.addView(sc)
        if (saved > 0) {
            val pg = UiKit.text(a, "上次读到第 ${saved + 1} 章 ›", 12f, Theme.accent)
            pg.setPadding(0, UiKit.dp(a, 6f), 0, 0)
            pg.setOnClickListener { a.openNovelChapter(d, chapters, saved) }
            info.addView(pg)
        }
        head.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(head)

        val introTxt = d.optString("intro", "")
        if (introTxt.isNotEmpty()) {
            val intro = UiKit.text(a, introTxt, 13f, Theme.text2)
            intro.setPadding(0, UiKit.dp(a, 14f), 0, 0)
            intro.setLineSpacing(UiKit.dp(a, 4f).toFloat(), 1f)
            body.addView(intro)
        }

        // ---- 主操作：阅读 / 加入书架 ----
        val acts = UiKit.row(a)
        acts.setPadding(0, UiKit.dp(a, 16f), 0, 0)
        val read = UiKit.button(a, if (chapters.length() == 0) "暂无章节" else if (saved > 0) "继续阅读" else "开始阅读", true)
        if (chapters.length() == 0) read.alpha = 0.5f
        read.setOnClickListener {
            if (chapters.length() == 0) { a.toast("这本书在该源没有章节，换个源试试"); return@setOnClickListener }
            a.openNovelChapter(d, chapters, if (saved > 0 && saved < chapters.length()) saved else 0)
        }
        acts.addView(read, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f))

        val inShelf = a.novelInShelf(d.optString("url"))
        val add = UiKit.smallButton(a, if (inShelf) "已在书架" else "加入书架", false)
        add.setOnClickListener {
            val o = JSONObject()
            try {
                val kt = d.keys()
                while (kt.hasNext()) {
                    val k = kt.next()
                    o.put(k, d.get(k))
                }
                o.put("chapterCount", chapters.length())
                o.put("ts", System.currentTimeMillis())
            } catch (e: Exception) { }
            a.store.addNovelShelf(o)
            a.toast("已加入小说书架")
            a.showNovelDetail(d, chapters)
        }
        val alp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        alp.leftMargin = UiKit.dp(a, 8f)
        acts.addView(add, alp)
        body.addView(acts)

        // ---- 次级操作行：换源 / 全部章节 / 离线 / 移出 ----
        val acts3 = UiKit.row(a)
        acts3.setPadding(0, UiKit.dp(a, 10f), 0, UiKit.dp(a, 4f))
        val chgSrc = UiKit.smallButton(a, "换源", false)
        chgSrc.setOnClickListener { a.switchNovelSource(d) }
        acts3.addView(chgSrc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val cslp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        cslp.leftMargin = UiKit.dp(a, 8f)
        val tocBtn = UiKit.smallButton(a, "全部章节", false)
        tocBtn.setOnClickListener { a.showNovelToc(d, chapters) }
        acts3.addView(tocBtn, cslp)
        val dlNovel = UiKit.smallButton(a, "⬇ 离线", false)
        dlNovel.setOnClickListener { a.downloadNovelDialog(d, chapters) }
        val dlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        dlp.leftMargin = UiKit.dp(a, 8f)
        acts3.addView(dlNovel, dlp)
        if (inShelf) {
            val rm = UiKit.smallButton(a, "移出书架", false)
            rm.setOnClickListener {
                a.store.removeNovelShelf(d.optString("url"))
                a.toast("已移出小说书架")
                a.showNovelDetail(d, chapters)
            }
            val rlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            rlp.leftMargin = UiKit.dp(a, 8f)
            acts3.addView(rm, rlp)
        }
        body.addView(acts3)

        // ---- 目录 ----
        val listTitle = UiKit.text(a, if (chapters.length() == 0) "该源暂无章节" else "目录 · 共 ${chapters.length()} 章", 14f, Theme.text)
        listTitle.setPadding(0, UiKit.dp(a, 16f), 0, UiKit.dp(a, 6f))
        body.addView(listTitle)

        val cls = ListView(a)
        cls.setDivider(null)
        cls.setDividerHeight(UiKit.dp(a, 6f))
        cls.setBackgroundColor(Theme.bg)
        val tocArr = chapters
        val tocNames = Array(chapters.length()) { "" }
        val haveOff = HashSet<String>()
        try {
            val ofs = File(a.novelOfflineDir(), Store.bookHash(d.optString("url", ""))).listFiles()
            if (ofs != null) for (of in ofs) {
                if (of.isFile && of.length() > 20) haveOff.add(of.name)
            }
        } catch (e: Exception) { }
        for (i in 0 until chapters.length()) {
            val c = chapters.optJSONObject(i)
            var tname = c?.optString("name", "") ?: ""
            if (tname.isEmpty()) tname = "第${i + 1}章"
            val have = c != null && haveOff.contains(Store.bookHash(c.optString("url", "")) + ".txt")
            tocNames[i] = "${i + 1}. $tname" + if (have) "  ✓" else ""
        }
        val shownIdx = ArrayList<Int>()
        for (i in tocNames.indices) shownIdx.add(i)
        val tocAdp = object : BaseAdapter() {
            override fun getCount(): Int = shownIdx.size
            override fun getItem(p: Int): Any = tocNames[shownIdx[p]]
            override fun getItemId(p: Int): Long = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
                val t = (if (convertView is TextView) convertView else TextView(a))
                t.text = tocNames[shownIdx[p]]
                t.setTextSize(14f)
                t.setTextColor(Theme.text2)
                t.isSingleLine = true
                t.ellipsize = TextUtils.TruncateAt.END
                t.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 13f), UiKit.dp(a, 10f), UiKit.dp(a, 13f))
                t.background = UiKit.roundBg(a, Theme.card, 10f)
                return t
            }
        }
        cls.adapter = tocAdp

        val tocSearch = EditText(a)
        tocSearch.hint = "在目录里搜…"
        UiKit.inputStyle(a, tocSearch)
        tocSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim() ?: ""
                shownIdx.clear()
                for (i in tocNames.indices) {
                    if (q.isEmpty() || tocNames[i].contains(q)) shownIdx.add(i)
                }
                tocAdp.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) { }
        })
        body.addView(tocSearch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val cur = a.novelPosOf(d, chapters)
        if (cur in 0 until chapters.length()) cls.setSelection(maxOf(0, cur - 3))
        cls.setOnItemClickListener { pv, v, pos, id2 ->
            try {
                val real = if (pos in 0 until shownIdx.size) shownIdx[pos] else pos
                a.openNovelChapter(d, tocArr, real)
            } catch (e: Exception) { }
        }
        body.addView(cls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        page.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }
}
