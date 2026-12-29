package com.dsh.manhua

import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 搜索逻辑 + 书架模式切换（Kotlin 重构） */
object SearchLogic {

    @JvmStatic
    fun doSearch(a: MainActivity, key: String) {
        a.showPage(UiKit.indicator(a, "正在搜索「$key」…"))
        val src = a.searchSrc
        a.pool.execute {
            val names = ArrayList<String>()
            if ("all" == src) {
                val raw = ArrayList<String>()
                raw.add(Bzmanga.SOURCE)
                val arr = a.store.sources.list()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i)
                    if (o != null) raw.add(o.optString("name"))
                }
                val ord = a.store.sources.order()
                for (i in 0 until ord.length()) {
                    val n = ord.optString(i)
                    if (raw.contains(n) && !names.contains(n)) names.add(n)
                }
                for (n in raw) if (!names.contains(n)) names.add(n)
            } else names.add(src)

            val threads = Math.min(6, Math.max(1, names.size))
            val sub = Executors.newFixedThreadPool(threads)
            val cs = ExecutorCompletionService<JSONArray>(sub)
            for (nm in names) {
                cs.submit(Callable<JSONArray?> {
                    try {
                        if (Bzmanga.SOURCE == nm) Bzmanga.search(key)
                        else {
                            val sc = a.store.sources.find(nm)
                            if (sc == null) null else a.store.sources.search(sc, key)
                        }
                    } catch (e: Exception) { null }
                })
            }
            val out = JSONArray()
            val shown = booleanArrayOf(false)
            val deadline = System.currentTimeMillis() + 25000L
            var got = 0
            while (got < names.size && System.currentTimeMillis() < deadline) {
                try {
                    val wait = deadline - System.currentTimeMillis()
                    val f = cs.poll(Math.max(1L, Math.min(wait, 400L)), TimeUnit.MILLISECONDS) ?: continue
                    got++
                    val res = f.get()
                    if (res != null) for (j in 0 until res.length()) {
                        val o = res.optJSONObject(j)
                        if (o != null) out.put(o)
                    }
                    if (out.length() > 0) {
                        val snap = JSONArray()
                        for (j in 0 until out.length()) snap.put(out.opt(j))
                        val first = !shown[0]
                        shown[0] = true
                        a.ui.post {
                            if (first) a.showSearchResults(key, snap) else a.updateSearchResults(snap)
                        }
                    }
                } catch (e: Exception) { }
            }
            sub.shutdownNow()
            val fin = sortNovelResults(out, key)
            val first = !shown[0]
            a.ui.post {
                if (first) a.showSearchResults(key, fin) else a.updateSearchResults(fin)
            }
        }
    }

    @JvmStatic
    fun updateSearchResults(a: MainActivity, items: JSONArray) {
        a.searchData = items
        a.searchAdapter?.let {
            it.data = items
            it.notifyDataSetChanged()
        }
    }

    @JvmStatic
    fun doNovelSearch(a: MainActivity, key: String) {
        try { a.store.addSearchHistory(key) } catch (e: Exception) { }
        a.showPage(UiKit.indicator(a, "正在搜索「$key」…"))
        val sid = a.novelSid
        a.pool.execute {
            val ids = ArrayList<String>()
            val localHits = JSONArray()
            // 书架里已有的书优先显示
            try {
                val sh = a.store.novelShelf()
                for (i in 0 until sh.length()) {
                    val o = sh.optJSONObject(i) ?: continue
                    val nm = o.optString("name", "")
                    val au = o.optString("author", "")
                    if (nm.contains(key) || au.contains(key)) localHits.put(o)
                }
            } catch (e: Exception) { }
            if ("all" == sid) {
                // 本地离线索引先跑（瞬间出结果，不等网络源）
                try {
                    val la = Novels.search("lnv", key)
                    if (la != null) for (j in 0 until la.length()) localHits.put(la.opt(j))
                } catch (e: Exception) { }
                for (x in Novels.IDS) if ("lnv" != x) ids.add(x)
            } else ids.add(sid)
            val threads = Math.min(4, Math.max(1, ids.size))
            val sub = Executors.newFixedThreadPool(threads)
            val cs = ExecutorCompletionService<JSONArray>(sub)
            for (id in ids) {
                cs.submit(Callable<JSONArray?> {
                    try { Novels.search(id, key) } catch (e: Exception) { null }
                })
            }
            val out = JSONArray()
            for (j in 0 until localHits.length()) out.put(localHits.opt(j))
            val shown = booleanArrayOf(false)
            val deadline = System.currentTimeMillis() + 22000L
            var got = 0
            while (got < ids.size && System.currentTimeMillis() < deadline) {
                try {
                    val wait = deadline - System.currentTimeMillis()
                    val f = cs.poll(Math.max(1L, Math.min(wait, 400L)), TimeUnit.MILLISECONDS) ?: continue
                    got++
                    val res = f.get()
                    if (res != null) for (j in 0 until res.length()) {
                        val o = res.optJSONObject(j)
                        if (o != null) out.put(o)
                    }
                    if (out.length() > 0) {
                        val snap = JSONArray()
                        for (j in 0 until out.length()) snap.put(out.opt(j))
                        val first = !shown[0]
                        shown[0] = true
                        a.ui.post {
                            if (first) a.showNovelResults(key, snap) else a.updateNovelResults(snap)
                        }
                    }
                } catch (e: Exception) { }
            }
            sub.shutdownNow()
            val fin = JSONArray()
            for (j in 0 until out.length()) fin.put(out.opt(j))
            val first = !shown[0]
            a.ui.post {
                if (first) a.showNovelResults(key, fin) else a.updateNovelResults(fin)
            }
        }
    }

    @JvmStatic
    fun scoreNovel(o: JSONObject, k: String): Int {
        val n = o.optString("name", "")
        val sid = o.optString("sid", "")
        var sc = 0
        // 书架里已有的书（带 ref 与 chapterCount）排最前
        if (o.has("chapterCount") && o.has("sid")) sc -= 60
        if (k.isNotEmpty() && n == k) sc -= 100
        else if (k.isNotEmpty() && n.startsWith(k)) sc -= 60
        else if (k.isNotEmpty() && n.contains(k)) sc -= 30
        if ("lnv" == sid) sc -= 40
        else if ("wk8" == sid) sc -= 25
        sc += Math.min(20, n.length / 4)
        return sc
    }

    @JvmStatic
    fun sortNovelResults(src: JSONArray, key: String?): JSONArray {
        val fin = JSONArray()
        try {
            val list = ArrayList<JSONObject>()
            for (j in 0 until src.length()) {
                val o = src.optJSONObject(j)
                if (o != null) list.add(o)
            }
            val k = key?.trim() ?: ""
            list.sortWith(Comparator { x, y -> scoreNovel(x, k) - scoreNovel(y, k) })
            for (o in list) fin.put(o)
        } catch (e: Exception) {
            for (j in 0 until src.length()) fin.put(src.opt(j))
        }
        return fin
    }

    @JvmStatic
    fun setShelfMode(a: MainActivity, m: String) {
        a.shelfMode = m
        try { val c = a.store.conf(); c.put("shelfMode", m); a.store.saveConf(c) } catch (e: Exception) { }
        a.showShelf(null)
    }

    @JvmStatic
    fun modeSwitch(a: MainActivity): View {
        val box = UiKit.row(a)
        box.setPadding(UiKit.dp(a, 10f), 0, UiKit.dp(a, 10f), UiKit.dp(a, 8f))
        val items = arrayOf(arrayOf("comic", "漫画"), arrayOf("novel", "小说"))
        for (i in items.indices) {
            val key = items[i][0]
            val on = key == a.shelfMode
            val b = Button(a)
            b.text = items[i][1]
            b.setTextSize(13.5f)
            b.setTextColor(if (on) Theme.white else Theme.text2)
            b.isAllCaps = false
            b.background = UiKit.roundBg(a, if (on) Theme.accent else Theme.bg2, 9f)
            b.minHeight = 0
            b.minimumHeight = 0
            b.setPadding(UiKit.dp(a, 4f), UiKit.dp(a, 6f), UiKit.dp(a, 4f), UiKit.dp(a, 6f))
            b.setOnClickListener { setShelfMode(a, key) }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.leftMargin = UiKit.dp(a, 8f)
            box.addView(b, lp)
        }
        return box
    }
}
