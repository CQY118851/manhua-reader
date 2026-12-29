package com.dsh.manhua

import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 书架逻辑（Kotlin 重构）：长按菜单 / 筛选 / 排序 / 小说换源 */
object ShelfLogic {

    @JvmStatic
    fun switchNovelSource(a: MainActivity, cur: JSONObject) {
        val name = cur.optString("name", "")
        if (name.isEmpty()) { a.toast("书名未知"); return }
        val curUrl = cur.optString("url", "")
        a.toast("正在其他源搜索「$name」…")
        a.pool.execute {
            val hits = JSONArray()
            val ex = Executors.newSingleThreadExecutor()
            try {
                for (id in Novels.IDS) {
                    if (curUrl.contains("linovelib") && "lnv" == id) continue
                    if ("wk8" == id && !Novels.wk8Logged()) continue
                    try {
                        val fut = ex.submit(Callable<JSONArray?> {
                            try { Novels.search(id, name) } catch (e: Exception) { null }
                        })
                        var r: JSONArray? = null
                        try { r = fut.get(5, TimeUnit.SECONDS) }
                        catch (te: java.util.concurrent.TimeoutException) { fut.cancel(true); continue }
                        if (r == null) continue
                        for (i in 0 until r.length()) {
                            val o = r.optJSONObject(i) ?: continue
                            if (!o.optString("name", "").contains(name)) continue
                            hits.put(o)
                            if (hits.length() >= 20) break
                        }
                    } catch (e: Exception) { }
                    if (hits.length() >= 20) break
                }
            } finally {
                try { ex.shutdownNow() } catch (e: Exception) { }
            }
            a.ui.post {
                if (hits.length() == 0) { a.toast("其他源没有找到同名书"); return@post }
                val items = Array(hits.length()) { i ->
                    val o = hits.optJSONObject(i)
                    o.optString("name", "") + " · " + Novels.nameOf(o.optString("sid", ""))
                }
                AlertDialog.Builder(a)
                    .setTitle("换源（${hits.length()} 个）")
                    .setItems(items) { _, w ->
                        val o = hits.optJSONObject(w) ?: return@setItems
                        a.openNovel(o)
                    }.setNegativeButton("取消", null).show()
            }
        }
    }

    @JvmStatic
    fun comicShelfItemMenu(a: MainActivity, o: JSONObject) {
        val url = o.optString("url", "")
        val opts = arrayOf("📖 打开", "🗑 移出书架")
        AlertDialog.Builder(a)
            .setTitle(o.optString("name", ""))
            .setItems(opts) { _, w ->
                if (w == 0) {
                    a.openDetail(o)
                } else {
                    try {
                        val cur = a.store.shelf()
                        val out = JSONArray()
                        for (i in 0 until cur.length()) {
                            val x = cur.optJSONObject(i)
                            if (x != null && url == x.optString("url")) continue
                            if (x != null) out.put(x)
                        }
                        a.store.saveShelf(out)
                        a.toast("已移出书架")
                        a.showShelf(null)
                    } catch (e: Exception) { }
                }
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun novelShelfItemMenu(a: MainActivity, o: JSONObject) {
        val url = o.optString("url", "")
        val name = o.optString("name", "")
        val opts = arrayOf("📖 打开", "⬆ 置顶", "🗑 移出书架")
        AlertDialog.Builder(a)
            .setTitle(name)
            .setItems(opts) { _, w ->
                when (w) {
                    0 -> a.openNovel(o)
                    1 -> {
                        val cur = a.store.novelShelf()
                        val out = JSONArray()
                        out.put(o)
                        for (i in 0 until cur.length()) {
                            val x = cur.optJSONObject(i) ?: continue
                            if (url == x.optString("url")) continue
                            out.put(x)
                        }
                        a.store.saveNovelShelf(out)
                        a.toast("已置顶")
                        a.showNovelShelf(null)
                    }
                    else -> {
                        a.store.removeNovelShelf(url)
                        a.toast("已移出书架（离线文件仍在）")
                        a.showNovelShelf(null)
                    }
                }
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun shelfFilterName(a: MainActivity): String {
        var f = 0
        try { f = a.store.conf().optInt("shelfFilter", 0) } catch (e: Exception) { }
        return when (f) {
            1 -> "在读"
            2 -> "未读"
            3 -> "已读完"
            else -> "全部"
        }
    }

    /** 按「在读/未读/已读完」过滤书架 */
    @JvmStatic
    fun filterShelf(a: MainActivity, input: JSONArray): JSONArray {
        var f = 0
        try { f = a.store.conf().optInt("shelfFilter", 0) } catch (e: Exception) { }
        if (f == 0) return input
        try {
            val prog = a.store.novelProgress()
            val out = JSONArray()
            for (i in 0 until input.length()) {
                val o = input.optJSONObject(i) ?: continue
                val p = prog.optJSONObject(o.optString("url", ""))
                val idx = if (p == null) -1 else p.optInt("idx", -1)
                val total = o.optInt("chapterCount", 0)
                val reading = idx >= 0
                val finished = reading && total > 0 && idx + 1 >= total
                if (f == 1 && reading && !finished) out.put(o)
                else if (f == 2 && !reading) out.put(o)
                else if (f == 3 && finished) out.put(o)
            }
            return out
        } catch (e: Exception) { return input }
    }

    @JvmStatic
    fun shelfSortName(a: MainActivity): String {
        var s = 0
        try { s = a.store.conf().optInt("shelfSort", 0) } catch (e: Exception) { }
        return when (s) {
            1 -> "加入时间"
            2 -> "书名"
            3 -> "进度"
            else -> "最近阅读"
        }
    }

    /** 按用户选的规则排序书架 */
    @JvmStatic
    fun sortShelf(a: MainActivity, input: JSONArray): JSONArray {
        var mode = 0
        try { mode = a.store.conf().optInt("shelfSort", 0) } catch (e: Exception) { }
        try {
            val prog = a.store.novelProgress()
            val list = ArrayList<JSONObject>()
            for (i in 0 until input.length()) {
                val o = input.optJSONObject(i)
                if (o != null) list.add(o)
            }
            when (mode) {
                2 -> list.sortWith(Comparator { x, y -> x.optString("name", "").compareTo(y.optString("name", "")) })
                1 -> list.reverse()
                else -> list.sortWith(Comparator { x, y ->
                    val pa = prog.optJSONObject(x.optString("url", ""))
                    val pb = prog.optJSONObject(y.optString("url", ""))
                    val ta = if (pa == null) 0L else pa.optLong("t", 0)
                    val tb = if (pb == null) 0L else pb.optLong("t", 0)
                    if (mode == 3) {
                        val ra = if (pa == null) -1.0 else (pa.optInt("idx", 0) + 1.0) / Math.max(1, x.optInt("chapterCount", 1))
                        val rb = if (pb == null) -1.0 else (pb.optInt("idx", 0) + 1.0) / Math.max(1, y.optInt("chapterCount", 1))
                        java.lang.Double.compare(rb, ra)
                    } else java.lang.Long.compare(tb, ta)
                })
            }
            val out = JSONArray()
            for (o in list) out.put(o)
            return out
        } catch (e: Exception) { return input }
    }
}
