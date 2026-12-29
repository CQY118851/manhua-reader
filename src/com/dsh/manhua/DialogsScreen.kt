package com.dsh.manhua

import android.app.AlertDialog
import android.widget.LinearLayout
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 常用弹窗（Kotlin 重构）：外观选择、阅读历史、书签列表。
 */
object DialogsScreen {

    @JvmStatic
    fun pickTheme(a: MainActivity) {
        val names = arrayOf("跟随系统", "白天", "夜间", "按时段自动（20:00–07:00 夜间）")
        val vals = arrayOf("sys", "light", "dark", "auto")
        var raw = "dark"
        try { raw = a.store.conf().optString("theme", "dark") } catch (e: Exception) { }
        val cur = when (raw) {
            "light" -> 1
            "dark" -> 2
            "auto" -> 3
            else -> 0
        }
        AlertDialog.Builder(a)
            .setTitle("外观")
            .setSingleChoiceItems(names, cur) { d, w ->
                val v = vals[w]
                try { val c = a.store.conf(); c.put("theme", v); a.store.saveConf(c) } catch (e: Exception) { }
                if ("auto" == v) {
                    try {
                        val hh = Integer.parseInt(SimpleDateFormat("H", Locale.CHINA).format(Date()))
                        a.themeMode = if (hh >= 20 || hh < 7) "dark" else "light"
                    } catch (e: Exception) { a.themeMode = "dark" }
                } else if ("sys" == v) {
                    a.themeMode = "sys"
                } else {
                    a.themeMode = v
                }
                a.applyTheme()
                d.dismiss()
                a.showShelf(null)
            }.show()
    }

    @JvmStatic
    fun showReadHistory(a: MainActivity) {
        val h = a.store.readHistory()
        if (h.length() == 0) { a.toast("还没有阅读记录"); return }
        val names = Array(h.length()) { i ->
            val o = h.optJSONObject(i)
            if (o == null) "" else {
                val bn = o.optString("bookName", "")
                val cn = o.optString("chapName", "")
                bn + if (cn.isEmpty()) "" else " · $cn"
            }
        }
        AlertDialog.Builder(a)
            .setTitle("最近阅读（${h.length()}）")
            .setItems(names) { _, w ->
                val o = h.optJSONObject(w) ?: return@setItems
                val url = o.optString("book", "")
                if (url.isEmpty()) return@setItems
                val seed = JSONObject()
                try {
                    seed.put("url", url)
                    seed.put("sid", if (url.contains("linovelib")) "lnv" else if (url.contains("wenku8")) "wk8" else "sq")
                    seed.put("name", o.optString("bookName", ""))
                } catch (e: Exception) { }
                a.openNovel(seed)
            }.setNegativeButton("关闭", null).show()
    }

    @JvmStatic
    fun showBookmarks(a: MainActivity) {
        val bm = a.store.bookmarks()
        if (bm.length() == 0) { a.toast("还没有书签"); return }
        val names = Array(bm.length()) { i ->
            val o = bm.optJSONObject(bm.length() - 1 - i)
            if (o == null) "" else {
                val bn = o.optString("bookName", "")
                val cn = o.optString("name", "")
                (if (bn.isEmpty()) "" else "$bn · ") +
                        (if (cn.isEmpty()) "第 ${o.optInt("idx", 0) + 1} 章" else cn)
            }
        }
        AlertDialog.Builder(a)
            .setTitle("全部书签（${bm.length()}）")
            .setItems(names) { _, w ->
                val j = bm.length() - 1 - w
                val o = bm.optJSONObject(j) ?: return@setItems
                val bookUrl = o.optString("book", "")
                val cidx = o.optInt("idx", 0)
                val cname2 = o.optString("name", "")
                val seed = JSONObject()
                try {
                    seed.put("url", bookUrl)
                    seed.put("sid", if (bookUrl.contains("linovelib")) "lnv" else "sq")
                    seed.put("name", o.optString("bookName", ""))
                    seed.put("jump", cidx)
                } catch (e: Exception) { }
                a.openNovelChapterFromBookmark(seed, cidx, cname2)
            }.setNegativeButton("关闭", null).show()
    }
    // ---------------- 小说阅读器「⋯」菜单 ----------------
    @JvmStatic
    fun novelMoreMenu(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        val txt = text ?: ""
        val bookUrl = book.optString("url", "")
        var chapUrl = ""
        try { chapUrl = chapters.getJSONObject(idx).optString("url", "") } catch (e: Exception) { }
        val curl = chapUrl
        val bname = book.optString("name", "")
        val marked = a.store.isBookmarked(bookUrl, curl)
        val items = ArrayList<String>()
        items.add(if (marked) "★ 取消本章书签" else "☆ 加书签（本章）")
        items.add(if (a.ttsAutoNext) "🎧 停止朗读" else "🎧 朗读本章")
        items.add("🔁 连续朗读（自动下一章）" + if (a.ttsAutoNext) " · 开" else " · 关")
        items.add("⏱ 睡眠定时")
        items.add("🔄 检查本书更新")
        items.add("🔗 复制本章链接")
        items.add("📤 分享本章")
        items.add("☀ 亮度调节")
        items.add("🔍 本章搜索")
        items.add("🎨 阅读背景色")
        items.add("⏭ 自动下一章（滚到底部）" + if (a.store.conf().optBoolean("autoNextChapter", false)) " · 开" else " · 关")
        items.add("ℹ 提示：音量键可上下翻章")
        items.add("⭐ 查看全部书签")
        AlertDialog.Builder(a)
            .setTitle(if (cname.isNullOrEmpty()) "第 ${idx + 1} 章" else cname)
            .setItems(items.toTypedArray()) { _, w ->
                when (w) {
                    0 -> {
                        val snip = if (txt.length > 60) txt.substring(0, 60) else txt
                        val added = a.store.toggleBookmark(bookUrl, bname, curl, cname ?: "", idx, snip)
                        a.toast(if (added) "已加书签" else "已取消书签")
                    }
                    1 -> {
                        if (a.tts != null && a.ttsAutoNext) {
                            a.ttsStop()
                            a.toast("已停止朗读")
                        } else {
                            a.ttsBook = book; a.ttsChapters = chapters; a.ttsIdx = idx
                            a.speakChapter(txt)
                        }
                    }
                    2 -> {
                        a.ttsAutoNext = !a.ttsAutoNext
                        a.toast(if (a.ttsAutoNext) "连续朗读：开（一章读完自动下一章）" else "连续朗读：关")
                    }
                    3 -> a.sleepTimerDialog()
                    4 -> a.checkNovelUpdate(book)
                    5 -> {
                        try {
                            val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("url", curl))
                            a.toast("已复制章节链接")
                        } catch (e: Exception) { a.toast("复制失败") }
                    }
                    6 -> {
                        try {
                            val send = Intent(Intent.ACTION_SEND)
                            send.type = "text/plain"
                            send.putExtra(Intent.EXTRA_TEXT, (cname ?: "") + "\n" + curl)
                            a.startActivity(Intent.createChooser(send, "分享本章链接"))
                        } catch (e: Exception) { a.toast("分享失败") }
                    }
                    7 -> a.brightDialog()
                    8 -> a.searchInChapter(txt)
                    9 -> a.pickNovelBg(book, chapters, idx, cname ?: "", txt)
                    10 -> {
                        try {
                            val c = a.store.conf()
                            val on = !c.optBoolean("autoNextChapter", false)
                            c.put("autoNextChapter", on)
                            a.store.saveConf(c)
                            a.toast(if (on) "已开启：读到底部自动下一章" else "已关闭自动下一章")
                        } catch (e: Exception) { }
                    }
                    11 -> a.toast("音量下键 = 下一章，音量上键 = 上一章")
                    else -> a.showBookmarks()
                }
            }.setNegativeButton("取消", null).show()
    }
    // ---------------- 排版面板 ----------------
    @JvmStatic
    fun novelTypography(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 18f), UiKit.dp(a, 10f), UiKit.dp(a, 18f), UiKit.dp(a, 6f))
        box.setBackgroundColor(Theme.bg)

        val fam = a.store.conf().optInt("novelFontFamily", 0)
        val ft = UiKit.text(a, "字体 · " + (if (fam == 1) "衬线" else if (fam == 2) "等宽" else "默认"), 14f, Theme.text2)
        ft.setPadding(0, 0, 0, UiKit.dp(a, 6f))
        box.addView(ft)
        val famRow = UiKit.row(a)
        val famNames = arrayOf("默认", "衬线", "等宽")
        for (fi in famNames.indices) {
            val fidx = fi
            val fb = UiKit.smallButton(a, famNames[fi], fi == fam)
            fb.setOnClickListener {
                try { val c = a.store.conf(); c.put("novelFontFamily", fidx); a.store.saveConf(c) } catch (e: Exception) { }
                a.pageRerender = null
                novelTypography(a, book, chapters, idx, cname, text)
            }
            val flp2 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (fi > 0) flp2.leftMargin = UiKit.dp(a, 6f)
            famRow.addView(fb, flp2)
        }
        box.addView(famRow)

        box.addView(UiKit.text(a, "行距", 14f, Theme.text2))
        val lr = UiKit.row(a)
        val lvals = floatArrayOf(1.2f, 1.6f, 2.0f, 2.4f)
        val lname = arrayOf("紧凑", "标准", "宽松", "很宽")
        for (i in lvals.indices) {
            val v = lvals[i]
            val b = UiKit.smallButton(a, lname[i], Math.abs(a.novelLine - v) < 0.05f)
            b.setOnClickListener {
                a.novelLine = v
                a.saveTypo()
                a.dismissAndRedraw(book, chapters, idx, cname, text)
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.leftMargin = UiKit.dp(a, 4f); lp.rightMargin = UiKit.dp(a, 4f)
            lr.addView(b, lp)
        }
        box.addView(lr)

        val pt = UiKit.text(a, "左右边距", 14f, Theme.text2)
        pt.setPadding(0, UiKit.dp(a, 14f), 0, 0)
        box.addView(pt)
        val pr = UiKit.row(a)
        val pvals = intArrayOf(10, 18, 28, 40)
        val pname = arrayOf("窄", "标准", "宽", "很宽")
        for (i in pvals.indices) {
            val v = pvals[i]
            val b = UiKit.smallButton(a, pname[i], a.novelPadH == v)
            b.setOnClickListener {
                a.novelPadH = v
                a.saveTypo()
                a.dismissAndRedraw(book, chapters, idx, cname, text)
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.leftMargin = UiKit.dp(a, 4f); lp.rightMargin = UiKit.dp(a, 4f)
            pr.addView(b, lp)
        }
        box.addView(pr)

        val vt = UiKit.text(a, "上下边距", 14f, Theme.text2)
        vt.setPadding(0, UiKit.dp(a, 14f), 0, 0)
        box.addView(vt)
        val vr = UiKit.row(a)
        val vvals = intArrayOf(6, 14, 24, 36)
        val vname = arrayOf("窄", "标准", "宽", "很宽")
        for (i in vvals.indices) {
            val v = vvals[i]
            val b = UiKit.smallButton(a, vname[i], a.novelPadV == v)
            b.setOnClickListener {
                a.novelPadV = v
                a.saveTypo()
                a.dismissAndRedraw(book, chapters, idx, cname, text)
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.leftMargin = UiKit.dp(a, 4f); lp.rightMargin = UiKit.dp(a, 4f)
            vr.addView(b, lp)
        }
        box.addView(vr)

        val cur = UiKit.text(a, "当前：字号 ${a.novelFont} · 行距 ${a.novelLine} · 边距 ${a.novelPadH}/${a.novelPadV}", 12f, Theme.dim)
        cur.setPadding(0, UiKit.dp(a, 14f), 0, 0)
        box.addView(cur)

        AlertDialog.Builder(a)
            .setTitle("排版")
            .setView(box)
            .setPositiveButton("完成", null)
            .setNegativeButton("恢复默认") { d, w ->
                a.novelFont = 18; a.novelLine = 1.6f; a.novelPadH = 18; a.novelPadV = 14
                a.saveTypo()
                a.pageRerender = null
                a.showNovelReader(book, chapters, idx, cname, text)
            }
            .show()
    }
}
