package com.dsh.manhua

import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** 导入链接 / 粘贴小说链接 / 同时下载数 弹窗（Kotlin 重构） */
object ImportScreens {

    @JvmStatic
    fun importOneNovelUrl(a: MainActivity, u0: String) {
        var u = u0
        var sid = "sq"
        if (Regex("\\d{1,7}").matches(u)) u = "lnv:$u"
        if (Regex("(lnv|wk8):\\d{1,7}").matches(u)) {
            val sp = u.split(":")
            u = if ("lnv" == sp[0]) "https://www.linovelib.com/novel/${sp[1]}.html"
                else "https://www.wenku8.net/book/${sp[1]}.htm"
        }
        if (u.contains("wenku8")) sid = "wk8"
        else if (u.contains("linovelib")) sid = "lnv"
        else if (u.contains("bqg70")) sid = "bqg"
        else if (u.contains("xbiqug")) sid = "xbqg"
        if (!u.startsWith("http")) u = "https://$u"
        val fsid = sid
        val furl = u
        a.pool.execute {
            try {
                val ch = Novels.toc(fsid, furl)
                val seed = JSONObject()
                seed.put("url", furl)
                seed.put("sid", fsid)
                seed.put("name", "链接添加")
                seed.put("chapterCount", ch.length())
                try {
                    val info = Novels.info(fsid, furl)
                    seed.put("name", info.optString("name", "链接添加"))
                    seed.put("author", info.optString("author", ""))
                    seed.put("cover", info.optString("cover", ""))
                } catch (e: Exception) { }
                a.store.addNovelShelf(seed)
                a.ui.post { a.toast("已加入书架：" + seed.optString("name")) }
            } catch (e: Exception) { }
        }
    }

    @JvmStatic
    fun importNovelByUrl(a: MainActivity) {
        val et = EditText(a)
        et.hint = "https://www.linovelib.com/novel/2939.html\n（可粘贴多行，每行一个）"
        et.minLines = 2
        et.maxLines = 6
        et.gravity = Gravity.TOP or Gravity.START
        et.setTextColor(Theme.text)
        et.setHintTextColor(Theme.dim)
        et.setTextSize(14f)
        et.isSingleLine = true
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 12f), UiKit.dp(a, 20f), 0)
        box.addView(et)
        box.addView(UiKit.text(a, "支持书籍页链接；也可直接填 id（如 2939 或 lnv:2939 + 轻小说文库 wk8:1234）", 12f, Theme.dim))
        AlertDialog.Builder(a)
            .setTitle("粘贴小说链接")
            .setView(box)
            .setPositiveButton("添加") { _, _ ->
                val u = et.text.toString().trim()
                if (u.isEmpty()) { a.toast("先粘贴链接"); return@setPositiveButton }
                // 多行：逐行导入
                if (u.contains("\n")) {
                    val lines = u.split("\n")
                    var cnt = 0
                    for (ln2 in lines) {
                        val one = ln2.trim()
                        if (one.isEmpty()) continue
                        importOneNovelUrl(a, one)
                        cnt++
                        try { Thread.sleep(200) } catch (e: Exception) { }
                    }
                    a.toast("已提交 $cnt 个链接")
                    return@setPositiveButton
                }
                var uu = u
                var sid = "sq"
                // 纯数字：按当前选的源补成全链接（哔哩轻小说 / 轻小说文库都支持 id）
                if (Regex("\\d{1,7}").matches(uu)) {
                    uu = if ("wk8" == a.novelSid) "wenku8:$uu" else "lnv:$uu"
                }
                // 简写 lnv:2939 / wk8:1234
                if (Regex("(lnv|wk8|sq|bqg|xbqg):\\d{1,7}").matches(uu)) {
                    val sp = uu.split(":")
                    val pref = sp[0]
                    val idv = sp[1]
                    uu = when (pref) {
                        "lnv" -> "https://www.linovelib.com/novel/$idv.html"
                        "wk8" -> "https://www.wenku8.net/book/$idv.htm"
                        "sq" -> Novels.BASES[0] + "/" + idv + "/"
                        "bqg" -> Novels.BASES[1] + "/book/" + idv + "/"
                        else -> Novels.BASES[2] + "/book/" + idv + "/"
                    }
                }
                if (uu.contains("wenku8")) sid = "wk8"
                else if (uu.contains("linovelib")) sid = "lnv"
                else if (uu.contains("bqg70")) sid = "bqg"
                else if (uu.contains("xbiqug")) sid = "xbqg"
                if (!uu.startsWith("http")) uu = "https://$uu"
                val seed = JSONObject()
                try { seed.put("url", uu); seed.put("sid", sid); seed.put("name", "链接添加") } catch (e: Exception) { }
                a.openNovel(seed)
            }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun importDialog(a: MainActivity) {
        val et = EditText(a)
        et.hint = "tw.kukuc.co/comic/xxx 或 www.manhuaku.com.cn/comic/862.html"
        UiKit.inputStyle(a, et)
        et.setTextSize(14f)
        et.isSingleLine = true
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 12f), UiKit.dp(a, 20f), 0)
        box.addView(et)
        box.addView(UiKit.text(a, "包子漫画可只填 /comic/ 后面的部分；备用源和漫画库请粘贴完整详情页链接", 12f, Theme.dim))
        AlertDialog.Builder(a)
            .setTitle("链接导入漫画")
            .setView(box)
            .setPositiveButton("导入") { _, _ -> importUrl(a, et.text.toString()) }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun importUrl(a: MainActivity, raw: String?) {
        val txt = raw?.trim() ?: ""
        // 完整 URL 命中某个自定义源时，用该源解析并加入书架
        if (txt.startsWith("http")) {
            var hit: JSONObject? = null
            try {
                val arr = a.store.sources.list()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val base = o.optString("base", "").trimEnd('/')
                    if (base.isNotEmpty() && (txt == base || txt.startsWith("$base/"))) { hit = o; break }
                }
            } catch (e: Exception) { }
            val src = hit
            if (src != null) {
                val u = txt
                val srcName = src.optString("name")
                a.showPage(UiKit.indicator(a, "正在打开链接…"))
                a.pool.execute {
                    try {
                        val d = a.store.sources.detail(src, u)
                        val ch = AppUtils.sortChapters(a.store.sources.toc(src, u))
                        if (d.optString("name", "").isEmpty() || ch.length() == 0) {
                            throw Exception("没解析到漫画，检查链接是否是详情页")
                        }
                        a.store.saveBook(u, srcName, d, ch)
                        a.ui.post {
                            a.currentBook = d
                            a.currentChapters = ch
                            a.currentSource = srcName
                            a.currentBookUrl = u
                            a.addToShelf()
                            a.toast("已加入书架：" + d.optString("name", "") + "（${ch.length()} 章）")
                            a.showDetail(d, ch, srcName, u)
                        }
                    } catch (e: Exception) {
                        a.ui.post {
                            a.toast("导入失败：" + (e.message ?: "网络错误"))
                            a.showShelf(null)
                        }
                    }
                }
                return
            }
        }
        val url = AppUtils.normalizeComicUrl(raw) ?: run { a.toast("请先粘贴链接"); return }
        a.showPage(UiKit.indicator(a, "正在打开链接…"))
        a.pool.execute {
            try {
                val d = Bzmanga.detail(url)
                val ch = AppUtils.sortChapters(Bzmanga.toc(url))
                if (d == null || d.optString("name", "").isEmpty() || ch.length() == 0) {
                    throw Exception("没解析到漫画，检查链接是否是这个站点的详情页")
                }
                a.store.saveBook(url, Bzmanga.SOURCE, d, ch)
                a.ui.post {
                    a.currentBook = d
                    a.currentChapters = ch
                    a.currentSource = Bzmanga.SOURCE
                    a.currentBookUrl = url
                    a.addToShelf()
                    a.toast("已加入书架：" + d.optString("name", "") + "（${ch.length()} 章）")
                    a.showDetail(d, ch, Bzmanga.SOURCE, url)
                }
            } catch (e: Exception) {
                a.ui.post {
                    a.toast("导入失败：" + (e.message ?: "网络错误"))
                    a.showShelf(null)
                }
            }
        }
    }

    @JvmStatic
    fun pickConcurrency(a: MainActivity) {
        val et = EditText(a)
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.setText(a.downloadConcurrency().toString())
        et.setSelection(et.text.length)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 12f), UiKit.dp(a, 20f), 0)
        box.addView(et)
        box.addView(UiKit.text(a, "1-32，数字越大越快也越耗流量", 12f, Theme.dim))
        AlertDialog.Builder(a)
            .setTitle("同时下载章节数")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                var n = AppUtils.num(et.text.toString())
                if (n < 1) n = 1
                if (n > 32) n = 32
                val c = a.store.conf()
                try { c.put("downloadConcurrency", n) } catch (e: Exception) { }
                a.store.saveConf(c)
                a.ensureDownPool()
                a.toast("同时下载数已设为 $n")
                a.showDownloads()
            }
            .setNegativeButton("取消", null).show()
    }
}
