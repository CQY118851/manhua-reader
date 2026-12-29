package com.dsh.manhua

import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 检查更新（漫画书架 / 单本小说）（Kotlin 重构） */
object UpdateScreens {

    @JvmStatic
    fun checkUpdates(a: MainActivity, manual: Boolean) {
        val sh = a.store.shelf()
        if (sh.length() == 0) {
            if (manual) a.toast("书架是空的，先加几本")
            return
        }
        if (a.checking) {
            if (manual) a.toast("正在检查中…")
            return
        }
        a.checking = true
        if (manual) a.toast("正在检查更新…")
        a.pool.execute {
            val upd = intArrayOf(0)
            for (i in 0 until sh.length()) {
                val x = sh.optJSONObject(i) ?: continue
                try {
                    val url = x.optString("url")
                    val src = x.optString("source", Bzmanga.SOURCE)
                    var toc: JSONArray? = null
                    if (Bzmanga.SOURCE == src) {
                        toc = Bzmanga.toc(url)
                    } else {
                        val sc = a.store.sources.find(src)
                        if (sc != null) toc = a.store.sources.toc(sc, url)
                    }
                    if (toc == null || toc.length() == 0) continue
                    val oldCnt = x.optInt("chapterCount", 0)
                    val newCnt = toc.length()
                    if (oldCnt > 0 && newCnt > oldCnt) {
                        upd[0]++
                        x.put("unread", newCnt - oldCnt)
                    } else if (oldCnt > 0) {
                        x.put("unread", 0)
                    }
                    x.put("chapterCount", newCnt)
                    x.put("checkedTs", System.currentTimeMillis())
                    // 历史：ts + count，保留最近 12 条，用于估算更新频率
                    try {
                        var hist = x.optJSONArray("history")
                        if (hist == null) hist = JSONArray()
                        val h = JSONObject()
                        h.put("ts", System.currentTimeMillis())
                        h.put("cnt", newCnt)
                        hist.put(h)
                        while (hist.length() > 12) hist.remove(0)
                        x.put("history", hist)
                    } catch (e: Exception) { }
                } catch (e: Exception) { }
            }
            a.store.saveShelf(sh)
            a.checking = false
            a.ui.post {
                if (manual) a.toast(if (upd[0] > 0) "检查完成：${upd[0]} 本有新章节" else "检查完成，没有新章节")
                a.showShelf(null)
            }
        }
    }

    @JvmStatic
    fun checkNovelUpdate(a: MainActivity, book: JSONObject) {
        val sid = book.optString("sid", "lnv")
        val url = book.optString("url", "")
        a.toast("正在检查更新…")
        a.pool.execute {
            try {
                val ch = Novels.toc(sid, url)
                val now = ch.length()
                val old = book.optInt("chapterCount", 0)
                val bookUrl = book.optString("url", "")
                var have = 0
                for (i in 0 until now) {
                    val c = ch.optJSONObject(i) ?: continue
                    val f = a.novelOfflineFile(bookUrl, c.optString("url", ""))
                    if (f.isFile && f.length() > 20) have++
                }
                val fhave = have
                a.ui.post {
                    val msg: String = if (old > 0 && now > old)
                        "有新章节：$old → $now（多 ${now - old} 章）"
                    else "目录共 $now 章（本地已存 $fhave 章）"
                    AlertDialog.Builder(a)
                        .setTitle("更新检查")
                        .setMessage("$msg\n\n要现在补下未下载的章节吗？")
                        .setPositiveButton("补下") { _, _ ->
                            try { book.put("chapterCount", now) } catch (e: Exception) { }
                            a.startNovelDownload(book, ch, 0, now - 1, false)
                        }
                        .setNegativeButton("取消", null).show()
                }
            } catch (e: Exception) {
                a.ui.post { a.toast("检查失败：" + (e.message ?: "网络错误")) }
            }
        }
    }
}
