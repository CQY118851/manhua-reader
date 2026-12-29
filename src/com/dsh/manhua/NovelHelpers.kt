package com.dsh.manhua

import android.graphics.Typeface
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** 小说阅读器辅助（Kotlin 重构）：插图预取/图文分块/字体/分页容量/背景色/排版保存 */
object NovelHelpers {

    @JvmStatic
    fun prefetchNovelImages(a: MainActivity, text: String?) {
        if (text == null || !text.contains("［插图］")) return
        try {
            a.imgPool.execute { prefetchImagesNow(a, text) }
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun prefetchImagesNow(a: MainActivity, text: String) {
        try {
            val lines = text.split("\n")
            var n = 0
            var i = 0
            while (i < lines.size && n < 40) {
                val ln = lines[i]
                i++
                if (!ln.startsWith("［插图］")) continue
                var url = ln.substring(4).trim()
                if (url.isEmpty()) continue
                if (url.startsWith("//")) url = "https:$url"
                if (!url.startsWith("http")) continue
                n++
                try { a.loader.fetchSyncIn("novel_img", url, "https://www.linovelib.com/") } catch (e: Exception) { }
            }
        } catch (e: Exception) { }
    }

    /** 把章节文本按「［插图］URL」拆成 文字块 + 图片块，顺序加入容器 */
    @JvmStatic
    fun addNovelBlocks(a: MainActivity, col: LinearLayout, text: String?, secondCol: Boolean) {
        if (text == null) return
        val lines = text.split("\n")
        val buf = StringBuilder()
        for (ln in lines) {
            if (ln.startsWith("［插图］")) {
                var url = ln.substring(4).trim()
                if (buf.isNotEmpty()) {
                    col.addView(makeNovelText(a, buf.toString()), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                    buf.setLength(0)
                }
                if (url.length > 8 && (url.startsWith("http") || url.startsWith("//"))) {
                    if (url.startsWith("//")) url = "https:$url"
                    val iv = ImageView(a)
                    iv.adjustViewBounds = true
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    iv.setPadding(UiKit.dp(a, 2f), UiKit.dp(a, 10f), UiKit.dp(a, 2f), UiKit.dp(a, 10f))
                    iv.minimumHeight = UiKit.dp(a, 180f)
                    col.addView(iv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                    a.loader.loadIn("novel_img", url, "https://www.linovelib.com/", iv, 0)
                }
            } else {
                buf.append(ln).append("\n")
            }
        }
        if (buf.isNotEmpty()) {
            col.addView(makeNovelText(a, buf.toString()), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    @JvmStatic
    fun novelTypeface(a: MainActivity): Typeface {
        var f = 0
        try { f = a.store.conf().optInt("novelFontFamily", 0) } catch (e: Exception) { }
        if (f == 1) return Typeface.SERIF
        if (f == 2) return Typeface.MONOSPACE
        return Typeface.DEFAULT
    }

    @JvmStatic
    fun makeNovelText(a: MainActivity, t: String): TextView {
        val v = TextView(a)
        v.typeface = novelTypeface(a)
        v.text = t.trim()
        v.setTextSize(a.novelFont.toFloat())
        v.setTextColor(a.novelFgColor())
        v.setLineSpacing(UiKit.dp(a, (a.novelLine - 1f) * a.novelFont).toFloat(), 1f)
        v.setPadding(novelInnerPadH(a), UiKit.dp(a, Math.max(2, a.novelPadV / 2).toFloat()),
            novelInnerPadH(a), UiKit.dp(a, Math.max(2, a.novelPadV / 2).toFloat()))
        return v
    }

    @JvmStatic
    fun novelInnerPadH(a: MainActivity): Int = if (isDualPage(a)) 0 else UiKit.dp(a, a.novelPadH.toFloat())

    @JvmStatic
    fun novelFontFor(a: MainActivity, book: JSONObject): Int {
        try {
            val per = a.store.conf().optJSONObject("bookFonts")
            if (per != null) {
                val v = per.optInt(Store.bookHash(book.optString("url", "")), 0)
                if (v in 13..26) return v
            }
        } catch (e: Exception) { }
        return a.novelFont
    }

    @JvmStatic
    fun setNovelFontFor(a: MainActivity, book: JSONObject, v: Int) {
        try {
            val c = a.store.conf()
            var per = c.optJSONObject("bookFonts")
            if (per == null) per = JSONObject()
            per.put(Store.bookHash(book.optString("url", "")), v)
            c.put("bookFonts", per)
            a.store.saveConf(c)
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun novelPageCapacity(a: MainActivity): Int {
        try {
            val dm = a.resources.displayMetrics
            val colW = dm.widthPixels - UiKit.dp(a, a.novelPadH.toFloat()) * 2
            val colH = Math.max(300, dm.heightPixels - UiKit.dp(a, 150f))
            val density = if (dm.density <= 0) 3f else dm.density
            val fontPx = Math.max(1, (a.novelFont * density).toInt())
            val perLine = Math.max(6, colW / fontPx)
            val lineH = Math.max(1, (fontPx * Math.max(1f, a.novelLine)).toInt() + UiKit.dp(a, (a.novelLine - 1f) * a.novelFont).toInt())
            val lines = Math.max(8, colH / lineH)
            return Math.max(200, perLine * lines)
        } catch (e: Exception) { return 600 }
    }

    /** 取第 page 页文本（尽量在换行处断开） */
    @JvmStatic
    fun novelPageText(text: String?, page: Int, per: Int): String {
        if (text == null) return ""
        val start = page * per
        if (start >= text.length) return ""
        var end = Math.min(text.length, start + per)
        if (end < text.length) {
            val nl = text.lastIndexOf('\n', end)
            if (nl > start + per / 3) end = nl
        }
        return text.substring(start, end)
    }

    /** 小说阅读背景：0=跟随主题 1=护眼米黄 2=纯黑 3=纸白 */
    @JvmStatic
    fun novelBgMode(a: MainActivity): Int {
        try { return a.store.conf().optInt("novelBg", 0) } catch (e: Exception) { return 0 }
    }

    @JvmStatic
    fun novelBgColor(a: MainActivity): Int {
        return when (novelBgMode(a)) {
            1 -> 0xFFF3E9D2.toInt()
            2 -> 0xFF000000.toInt()
            3 -> 0xFFF7F7F4.toInt()
            else -> Theme.bg
        }
    }

    @JvmStatic
    fun novelFgColor(a: MainActivity): Int {
        return when (novelBgMode(a)) {
            1 -> 0xFF2B2416.toInt()
            2 -> 0xFFB8B8B8.toInt()
            3 -> 0xFF1A1A1A.toInt()
            else -> Theme.text
        }
    }

    @JvmStatic
    fun isDualPage(a: MainActivity): Boolean {
        val c = a.resources.configuration
        return c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && c.screenWidthDp >= 600
    }

    @JvmStatic
    fun saveTypo(a: MainActivity) {
        try {
            val c = a.store.conf()
            c.put("novelFont", a.novelFont)
            c.put("novelLine", a.novelLine.toDouble())
            c.put("novelPadH", a.novelPadH)
            c.put("novelPadV", a.novelPadV)
            a.store.saveConf(c)
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun dismissAndRedraw(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        a.pageRerender = null
        a.showNovelReader(book, chapters, idx, cname, text)
    }
}
