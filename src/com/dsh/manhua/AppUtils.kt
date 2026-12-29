package com.dsh.manhua

import android.text.format.DateFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

/** 应用级工具方法（Kotlin 重构）：时间/资产/更新频率/章节排序/离线路径/进度/书架判定等 */
object AppUtils {
    private val URL_ORDER_PATTERN = Pattern.compile("[?&](?:chapter_slot|chapterid|chapter_id|id)=(\\d+)")
    private val NAME_NUMBER_PATTERN = Pattern.compile("(\\d+)")
    private val BAOZI_IMAGE_PATTERN = Pattern.compile("^https?://s\\d+\\.(?:bzcdn\\.net|baozicdn\\.com)/scomic/")

    @JvmStatic
    fun ago(ts: Long): String {
        if (ts <= 0) return ""
        val d = System.currentTimeMillis() - ts
        if (d < 60000) return "刚刚"
        if (d < 3600000) return (d / 60000).toString() + "分钟前"
        if (d < 86400000) return (d / 3600000).toString() + "小时前"
        if (d < 86400000L * 30) return (d / 86400000).toString() + "天前"
        return DateFormat.format("yyyy-MM-dd", ts).toString()
    }

    @JvmStatic
    fun readAsset(a: MainActivity, name: String): String? {
        try {
            val ins = a.assets.open(name)
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            return bo.toString("UTF-8")
        } catch (e: Exception) { return null }
    }

    @JvmStatic
    fun estimateFreq(a: MainActivity, bookUrl: String): String {
        try {
            val sh = a.store.shelf()
            for (i in 0 until sh.length()) {
                val o = sh.optJSONObject(i)
                if (o == null || bookUrl != o.optString("url")) continue
                val hist = o.optJSONArray("history")
                if (hist == null || hist.length() < 2) return ""
                val t1 = hist.optJSONObject(0).optLong("ts", 0)
                val c1 = hist.optJSONObject(0).optInt("cnt", 0)
                val last = hist.length() - 1
                val t2 = hist.optJSONObject(last).optLong("ts", 0)
                val c2 = hist.optJSONObject(last).optInt("cnt", 0)
                val dt = t2 - t1
                val dc = c2 - c1
                if (dt <= 0 || dc <= 0) return ""
                val daysPerCh = (dt / 86400000.0) / dc
                if (daysPerCh <= 0.5) return "日更"
                if (daysPerCh <= 1.5) return "约每天1章"
                if (daysPerCh <= 3.5) return "约" + Math.round(daysPerCh) + "天1章"
                if (daysPerCh <= 8) return "周更"
                return "约" + Math.round(daysPerCh / 7) + "周1章"
            }
        } catch (e: Exception) { }
        return ""
    }

    @JvmStatic
    fun num(s: String?): Int {
        if (s == null) return 0
        val sb = StringBuilder()
        for (c in s.toCharArray()) {
            if (Character.isDigit(c)) sb.append(c)
            else if (sb.isNotEmpty()) break
        }
        return try { Integer.parseInt(sb.toString()) } catch (e: Exception) { 0 }
    }

    @JvmStatic
    fun chapterNum(ch: JSONObject): Int {
        val u = ch.optString("url", "")
        var m = URL_ORDER_PATTERN.matcher(u)
        if (m.find()) {
            try { return Integer.parseInt(m.group(1) ?: "") } catch (e: Exception) { }
        }
        m = NAME_NUMBER_PATTERN.matcher(ch.optString("name", ""))
        if (m.find()) {
            try { return Integer.parseInt(m.group(1) ?: "") } catch (e: Exception) { }
        }
        return -1
    }

    /** URL 里的源站章节顺序号（如包子/备用源的 chapter_slot）；没有则返回 -1 */
    @JvmStatic
    fun urlOrder(url: String): Int {
        try {
            val m = URL_ORDER_PATTERN.matcher(url)
            if (m.find()) return Integer.parseInt(m.group(1) ?: "")
        } catch (e: Exception) { }
        return -1
    }

    /**
     * 包子漫画图片线路修复：s1/s2.bzcdn.net 等 /scomic/ 图床在当前网络连接超时，
     * 改走官方备用线路 as.baozimh.com（仍然使用原来的图源路径）。
     */
    @JvmStatic
    fun fixImageUrl(url: String): String {
        return try {
            if (BAOZI_IMAGE_PATTERN.matcher(url).find())
                BAOZI_IMAGE_PATTERN.matcher(url).replaceFirst("https://as.baozimh.com/scomic/")
            else url
        } catch (e: Exception) { url }
    }

    @JvmStatic
    fun sortChapters(arr: JSONArray?): JSONArray {
        if (arr == null) return JSONArray()
        if (arr.length() < 2) return arr
        val n = arr.length()
        // 优先使用源站给出的发布顺序（toc 写入的 ord）：
        // 正常章节和番外都按源站/官方发布顺序排，不再用番外标题里的数字硬排。
        val ords = IntArray(n) { -1 }
        var ordValid = 0
        for (i in 0 until n) {
            val o = arr.optJSONObject(i)
            val v = o?.optInt("ord", -1) ?: -1
            ords[i] = v
            if (v >= 0) ordValid++
        }
        if (ordValid >= n * 0.8) {
            val idx = Array(n) { it }
            idx.sortWith(Comparator { a, b ->
                var x = ords[a]; var y = ords[b]
                if (x < 0) x = Integer.MAX_VALUE
                if (y < 0) y = Integer.MAX_VALUE
                if (x != y) Integer.compare(x, y) else Integer.compare(a, b)
            })
            val out = JSONArray()
            for (i in 0 until n) out.put(arr.opt(idx[i]))
            return out
        }
        // 没有源站顺序号的旧源：沿用最早版本小说目录的「顺序修复」思路——
        // 只修复源目录，不按章号全局重排，避免番外/分部重新编号的章节被数字插错。
        return repairChapterOrder(arr)
    }

    /**
     * 源目录顺序修复（同 Novels.order，早期版本 v3）：
     * 去重 → 保留原顺序；整体倒序则反转；头部「最新 N 章倒序」块移到末尾并反转。
     * 辨认不出足够章号时完全保留源顺序（图源顺序即官方发布顺序）。
     */
    private fun repairChapterOrder(arr: JSONArray): JSONArray {
        val n = arr.length()
        val list = ArrayList<JSONObject>()
        val seen = HashSet<String>()
        for (i in 0 until n) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.optString("url", "")
            if (u.isEmpty() || !seen.add(u)) continue
            list.add(o)
        }
        val m = list.size
        if (m < 2) {
            rebuildChapterOrder(arr, list)
            return arr
        }
        val keys = IntArray(m) { chapterNum(list[it]) }
        var known = 0
        for (x in keys) if (x >= 0) known++
        if (known * 10 < m * 6) {
            rebuildChapterOrder(arr, list)
            return arr
        }
        var inc = 0
        var dec = 0
        for (i in 1 until m) {
            if (keys[i] < 0 || keys[i - 1] < 0) continue
            if (keys[i] > keys[i - 1]) inc++
            else if (keys[i] < keys[i - 1]) dec++
        }
        if (dec > inc * 3 && dec > m / 2) {
            list.reverse()
            rebuildChapterOrder(arr, list)
            return arr
        }
        var k = 0
        while (k + 1 < m && keys[k] >= 0 && keys[k + 1] >= 0 && keys[k + 1] < keys[k]) k++
        if (k >= 2 && k + 1 < m) {
            val head = ArrayList<JSONObject>(list.subList(0, k + 1))
            val rest = ArrayList<JSONObject>(list.subList(k + 1, m))
            head.reverse()
            val hu = HashSet<String>()
            for (x in head) hu.add(x.optString("url", ""))
            val merged = ArrayList<JSONObject>()
            for (x in rest) {
                if (hu.contains(x.optString("url", ""))) continue
                merged.add(x)
            }
            merged.addAll(head)
            rebuildChapterOrder(arr, merged)
            return arr
        }
        rebuildChapterOrder(arr, list)
        return arr
    }

    private fun rebuildChapterOrder(arr: JSONArray, list: ArrayList<JSONObject>) {
        while (arr.length() > 0) arr.remove(arr.length() - 1)
        for (i in list.indices) {
            val o = list[i]
            try { o.put("i", i) } catch (e: Exception) { }
            arr.put(o)
        }
    }

    // ---------- 离线路径 ----------
    @JvmStatic
    fun offlineDir(a: MainActivity): File {
        val f = File(a.store.dataDir, "offline")
        f.mkdirs()
        return f
    }

    @JvmStatic
    fun offlineChapterDir(a: MainActivity, bookUrl: String, chUrl: String): File =
        File(offlineDir(a), Store.bookHash(bookUrl) + "/" + Store.bookHash(chUrl))

    @JvmStatic
    fun novelOfflineDir(a: MainActivity): File {
        val f = File(a.store.dataDir, "offline-novel")
        f.mkdirs()
        return f
    }

    @JvmStatic
    fun novelOfflineFile(a: MainActivity, bookUrl: String, chUrl: String): File =
        File(File(novelOfflineDir(a), Store.bookHash(bookUrl)), Store.bookHash(chUrl) + ".txt")

    @JvmStatic
    fun novelTocFile(a: MainActivity, bookUrl: String): File =
        File(File(novelOfflineDir(a), Store.bookHash(bookUrl)), "_toc.json")

    @JvmStatic
    fun loadNovelToc(a: MainActivity, bookUrl: String): JSONArray? {
        try {
            val f = novelTocFile(a, bookUrl)
            if (!f.isFile || f.length() < 10) return null
            val arr = JSONArray(readFileUtf8(f))
            return if (arr.length() > 0) arr else null
        } catch (e: Exception) { return null }
    }

    @JvmStatic
    fun saveNovelToc(a: MainActivity, bookUrl: String, chapters: JSONArray?) {
        try {
            if (chapters == null || chapters.length() == 0) return
            val f = novelTocFile(a, bookUrl)
            f.parentFile?.mkdirs()
            val fw = FileWriter(f)
            fw.write(chapters.toString())
            fw.close()
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun novelChapterDone(a: MainActivity, bookUrl: String, chUrl: String): Boolean {
        val f = novelOfflineFile(a, bookUrl, chUrl)
        return f.isFile && f.length() > 20
    }

    @JvmStatic
    fun readFileUtf8(f: File): String {
        try {
            val ins = FileInputStream(f)
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            return String(bo.toByteArray(), Charsets.UTF_8)
        } catch (e: Exception) { return "" }
    }

    // ---------- 书架/进度 ----------
    @JvmStatic
    fun inShelf(a: MainActivity, url: String): Boolean {
        val sh = a.store.shelf()
        for (i in 0 until sh.length()) {
            val o = sh.optJSONObject(i)
            if (o != null && url == o.optString("url")) return true
        }
        return false
    }

    @JvmStatic
    fun novelInShelf(a: MainActivity, url: String): Boolean {
        val s = a.store.novelShelf()
        for (i in 0 until s.length()) {
            val o = s.optJSONObject(i)
            if (o != null && url == o.optString("url")) return true
        }
        return false
    }

    @JvmStatic
    fun novelPos(a: MainActivity, url: String): Int {
        val p = a.store.novelProgress()
        val o = p.optJSONObject(url)
        return o?.optInt("idx", 0) ?: 0
    }

    @JvmStatic
    fun novelPosOf(a: MainActivity, book: JSONObject, chapters: JSONArray): Int {
        val idx = novelPos(a, book.optString("url"))
        try {
            val p = a.store.novelProgress()
            val o = p.optJSONObject(book.optString("url")) ?: return 0
            val nm = o.optString("name", "")
            val u = o.optString("curl", "")
            if (u.isNotEmpty()) {
                for (i in 0 until chapters.length()) {
                    if (u == chapters.optJSONObject(i).optString("url", "")) return i
                }
            }
            if (nm.isNotEmpty()) {
                for (i in 0 until chapters.length()) {
                    if (nm == chapters.optJSONObject(i).optString("name", "")) return i
                }
            }
            if (idx >= 0 && idx < chapters.length()) return idx
        } catch (e: Exception) { }
        return 0
    }

    @JvmStatic
    fun saveNovelPos(a: MainActivity, url: String, idx: Int, name: String?) {
        saveNovelPos2(a, url, idx, name, "")
    }

    @JvmStatic
    fun saveNovelPos2(a: MainActivity, url: String, idx: Int, name: String?, curl: String?) {
        try {
            val p = a.store.novelProgress()
            val o = JSONObject()
            o.put("idx", idx)
            o.put("curl", curl ?: "")
            o.put("name", name ?: "")
            o.put("ts", System.currentTimeMillis())
            p.put(url, o)
            a.store.saveNovelProgress(p)
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun addToShelf(a: MainActivity) {
        val cb = a.currentBook ?: return
        val o = JSONObject()
        try {
            val it = cb.keys()
            while (it.hasNext()) { val k = it.next(); o.put(k, cb.get(k)) }
            o.put("source", a.currentSource)
            o.put("chapterCount", if (a.currentChapters == null) 0 else a.currentChapters.length())
        } catch (e: Exception) { }
        a.store.addShelf(o)
    }

    @JvmStatic
    fun normalizeComicUrl(raw: String?): String? {
        if (raw == null) return null
        var s = raw.trim()
        if (s.isEmpty()) return null
        s = s.replace("cn.bzmgcn.com", "cn.bzmanga.com").replace("bzmgcn.com", "bzmanga.com")
        if (s.startsWith("/comic/")) return Bzmanga.BASE + s
        if (s.startsWith("comic/")) return Bzmanga.BASE + "/" + s
        if (s.startsWith("http")) return s
        if (s.indexOf('.') > 0) return "https://$s"
        return Bzmanga.BASE + "/comic/" + s
    }

    @JvmStatic
    fun comicRef(a: MainActivity): String = a.currentBook?.optString("ref", "") ?: ""

    @JvmStatic
    fun comicRtl(a: MainActivity): Boolean {
        try { return a.store.conf().optBoolean("comicRtl", false) } catch (e: Exception) { return false }
    }

    @JvmStatic
    fun saveProgress(a: MainActivity, ch: JSONObject?) {
        val cb = a.currentBook ?: return
        if (ch == null) return
        val url = a.currentBookUrl
        if (url.isEmpty() || !inShelf(a, url)) return
        var idx = -1
        val chu = ch.optString("url")
        val chs = a.currentChapters
        for (i in 0 until chs.length()) {
            val c = chs.optJSONObject(i)
            if (c != null && chu == c.optString("url")) { idx = i; break }
        }
        val o = JSONObject()
        try {
            o.put("url", url)
            o.put("chapterUrl", chu)
            o.put("chapterName", ch.optString("name"))
            o.put("chapterIdx", idx)
            o.put("chapterCount", chs.length())
            o.put("progressTs", System.currentTimeMillis())
        } catch (e: Exception) { }
        a.store.addShelf(o)
    }

    @JvmStatic
    fun resumeIndex(a: MainActivity, url: String): Int {
        val sh = a.store.shelf()
        val chs = a.currentChapters
        for (i in 0 until sh.length()) {
            val x = sh.optJSONObject(i)
            if (x == null || url != x.optString("url")) continue
            val idx = x.optInt("chapterIdx", -1)
            if (idx >= 0 && idx < chs.length()) return idx
            val cu = x.optString("chapterUrl", "")
            if (cu.isNotEmpty()) {
                for (j in 0 until chs.length()) {
                    val c = chs.optJSONObject(j)
                    if (c != null && cu == c.optString("url")) return j
                }
            }
            val cn = x.optString("chapterName", "")
            if (cn.isNotEmpty()) {
                for (j in 0 until chs.length()) {
                    val c = chs.optJSONObject(j)
                    if (c != null && cn == c.optString("name")) return j
                }
            }
            return -1
        }
        return -1
    }

    @JvmStatic
    fun fetchBytes(url: String, ref: String?): ByteArray? = fetchBytes(url, ref, 12000, 25000)

    @JvmStatic
    fun fetchBytes(url: String, ref: String?, connectMs: Int, readMs: Int): ByteArray? {
        var c: HttpURLConnection? = null
        try {
            c = URL(fixImageUrl(url)).openConnection() as HttpURLConnection
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            if (!ref.isNullOrEmpty()) c.setRequestProperty("Referer", ref)
            if (c.responseCode != 200) return null
            val ins = c.inputStream
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            return bo.toByteArray()
        } catch (e: Exception) { return null }
        finally { c?.disconnect() }
    }

    @JvmStatic
    fun deleteTree(f: File?) {
        if (f == null || !f.exists()) return
        if (f.isDirectory) {
            val fs = f.listFiles()
            if (fs != null) for (x in fs) deleteTree(x)
        }
        f.delete()
    }
}
