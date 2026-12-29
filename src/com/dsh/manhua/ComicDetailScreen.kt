package com.dsh.manhua

import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * 漫画详情页（Kotlin 重构）。
 */
object ComicDetailScreen {

    @JvmStatic
    fun show(a: MainActivity, d: JSONObject, chapters: JSONArray, src: String, url: String) {
        a.navLevel = 1
        a.navMode = "comic"
        a.currentBook = d
        a.currentChapters = chapters
        a.currentSource = src
        a.currentBookUrl = url

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, d.optString("name", "详情"), Runnable { a.showShelf(null) }))

        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(UiKit.dp(a, 12f), UiKit.dp(a, 8f), UiKit.dp(a, 12f), UiKit.dp(a, 8f))

        // ---- 封面 + 信息 ----
        val head = UiKit.row(a)
        head.gravity = Gravity.TOP
        val cover = ImageView(a)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.background = UiKit.roundBg(a, Theme.bg2, 12f)
        val cv = d.optString("cover", "")
        if (cv.isNotEmpty()) a.loader.load(cv, d.optString("ref", ""), cover, 0)
        head.addView(cover, LinearLayout.LayoutParams(UiKit.dp(a, 118f), UiKit.dp(a, 157f)))

        val info = LinearLayout(a)
        info.orientation = LinearLayout.VERTICAL
        info.setPadding(UiKit.dp(a, 14f), 0, 0, 0)
        val nm = UiKit.text(a, d.optString("name", ""), 18f, Theme.text)
        nm.maxLines = 3
        info.addView(nm)
        val author = d.optString("author", "")
        if (author.isNotEmpty()) {
            val av = UiKit.text(a, author, 13f, Theme.dim)
            av.setPadding(0, UiKit.dp(a, 6f), 0, 0)
            info.addView(av)
        }
        val kind = d.optString("kind", "")
        if (kind.isNotEmpty()) {
            val kv = UiKit.text(a, kind, 11.5f, Theme.dim)
            kv.background = UiKit.roundBg(a, Theme.bg2, 6f)
            kv.setPadding(UiKit.dp(a, 7f), UiKit.dp(a, 2f), UiKit.dp(a, 7f), UiKit.dp(a, 2f))
            val klp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            klp.topMargin = UiKit.dp(a, 6f)
            info.addView(kv, klp)
        }
        val ud = d.optString("updateDate", "")
        var extra = ""
        if (ud.isNotEmpty()) extra = " · 最近更新 " + ud.substring(5)
        val freq = a.estimateFreq(d.optString("url", ""))
        if (freq.isNotEmpty()) extra += " · $freq"
        val cnt = UiKit.text(a, "共 ${chapters.length()} 章$extra", 12f, Theme.dim)
        cnt.setPadding(0, UiKit.dp(a, 6f), 0, 0)
        info.addView(cnt)
        head.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(head)

        val intro = d.optString("intro", "")
        if (intro.isNotEmpty()) {
            val introView = UiKit.text(a, intro, 13f, Theme.text2)
            introView.maxLines = 6
            introView.ellipsize = TextUtils.TruncateAt.END
            introView.setPadding(0, UiKit.dp(a, 12f), 0, 0)
            introView.setOnClickListener {
                if (introView.maxLines == 6) { introView.maxLines = 100; introView.ellipsize = null }
                else { introView.maxLines = 6; introView.ellipsize = TextUtils.TruncateAt.END }
            }
            body.addView(introView)
        }

        // ---- 按钮组 ----
        val resume = a.resumeIndex(url)
        a.currentChIdx = resume
        val acts = UiKit.row(a)
        acts.setPadding(0, UiKit.dp(a, 12f), 0, UiKit.dp(a, 8f))
        val read = UiKit.button(a, if (resume > 0) "继续阅读" else "开始阅读", true)
        read.setOnClickListener { a.openChapter(if (resume > 0) resume else 0) }
        acts.addView(read, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val inShelf = a.inShelf(url)
        val shelfBtn = UiKit.button(a, if (inShelf) "移出书架" else "加入书架", false)
        shelfBtn.setOnClickListener {
            if (a.inShelf(url)) {
                a.store.removeShelf(url)
                a.toast("已移出书架")
            } else {
                a.addToShelf()
                a.toast("已加入书架")
            }
            a.showDetail(a.currentBook!!, a.currentChapters, a.currentSource, url)
        }
        val lp2 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp2.leftMargin = UiKit.dp(a, 8f)
        acts.addView(shelfBtn, lp2)

        val dlBtn = UiKit.button(a, "⬇ 离线", false)
        dlBtn.setOnClickListener { a.downloadDialog() }
        val lp3 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp3.leftMargin = UiKit.dp(a, 8f)
        acts.addView(dlBtn, lp3)
        body.addView(acts)

        // ---- 章节标题 + 跳转 ----
        val chHead = UiKit.row(a)
        chHead.setPadding(0, UiKit.dp(a, 10f), 0, UiKit.dp(a, 6f))
        chHead.addView(UiKit.text(a, "章节 · ${chapters.length()}", 13f, Theme.dim),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val jump = EditText(a)
        jump.hint = "跳到第几话"
        jump.setTextSize(12f)
        jump.inputType = InputType.TYPE_CLASS_NUMBER
        UiKit.inputStyle(a, jump)
        jump.setPadding(UiKit.dp(a, 8f), UiKit.dp(a, 4f), UiKit.dp(a, 8f), UiKit.dp(a, 4f))
        chHead.addView(jump, LinearLayout.LayoutParams(UiKit.dp(a, 86f), LinearLayout.LayoutParams.WRAP_CONTENT))
        val jumpGo = UiKit.smallButton(a, "跳转", true)
        val jglp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        jglp.leftMargin = UiKit.dp(a, 6f)
        jumpGo.setOnClickListener {
            val n = MainActivity.num(jump.text.toString())
            if (n <= 0 || n > a.currentChapters.length()) { a.toast("超出范围 1-${a.currentChapters.length()}"); return@setOnClickListener }
            a.chapterLv?.setSelection(n)
        }
        chHead.addView(jumpGo, jglp)
        body.addView(chHead)

        // ---- 章节列表（ListView 虚拟化） ----
        val lv = ListView(a)
        lv.setBackgroundColor(Theme.bg)
        lv.setDivider(null)
        lv.addHeaderView(body, null, false)
        lv.adapter = ChapterAdapter(a, chapters)
        a.chapterLv = lv
        page.addView(lv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }
}
