package com.dsh.manhua

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Connection
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.net.URI
import java.net.URLEncoder
import java.util.regex.Pattern

/** 小说源解析：书趣阁 / 笔趣阁 / 新笔趣阁 / 轻小说文库 / 哔哩轻小说（Kotlin 重构） */
object Novels {
    const val UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
    private val CHAPTER_CN_PATTERN = Pattern.compile("第\\s*([0-9]+|[零一二三四五六七八九十百千两]+)\\s*[章话回节]")
    private val CHAPTER_NUM_PATTERN = Pattern.compile("(^|\\s)([0-9]{1,5})(\\s|$|\\.|、)")

    @JvmField val IDS = arrayOf("sq", "bqg", "xbqg", "wk8", "lnv")
    @JvmField val NAMES = arrayOf("书趣阁", "笔趣阁", "新笔趣阁", "轻小说文库", "哔哩轻小说")
    @JvmField val BASES = arrayOf(
        "http://www.xshuquge.info",
        "https://www.bqg70.com",
        "https://www.xbiqug.cc",
        "https://www.wenku8.net",
        "https://www.linovelib.com"
    )

    /** 每个源的备用域名：请求失败时依次重试（同库多接口） */
    @JvmField val ALT_BASES = arrayOf(
        arrayOf("http://www.xshuquge.info", "https://www.xbiqug.cc"),
        arrayOf("https://www.bqg70.com", "https://www.xbiqug.cc"),
        arrayOf("https://www.xbiqug.cc", "https://www.bqg70.com"),
        arrayOf("https://www.wenku8.net", "https://www.wenku8.cc"),
        arrayOf("https://www.linovelib.com")
    )

    /** 哔哩轻小说离线索引（id\t书名_作者作品_文库_哔哩轻小说），由界面层从 assets 载入 */
    @JvmField var LNV_INDEX = ""
    var LNV_LINES: Array<String>? = null
    var LNV_LINES_SRC = 0

    /** 轻小说文库登录 Cookie（由界面层 WebView 登录后注入并持久化） */
    @JvmField var WK8_COOKIE = ""

    /** 离线索引里有多少本 */
    @JvmStatic
    fun lnvIndexSize(): Int {
        try {
            val lines = LNV_LINES
            if (lines != null) return lines.size
            val idx = LNV_INDEX
            if (idx.length < 10) return 0
            return idx.split("\n").size
        } catch (e: Exception) { return 0 }
    }

    @JvmStatic
    fun wk8Logged(): Boolean = WK8_COOKIE.length > 20

    @JvmStatic
    fun nameOf(id: String): String {
        for (i in IDS.indices) if (IDS[i] == id) return NAMES[i]
        return NAMES[0]
    }

    @JvmStatic
    fun baseOf(id: String): String {
        for (i in IDS.indices) if (IDS[i] == id) return BASES[i]
        return BASES[0]
    }

    val CK: MutableMap<String, String> = HashMap()
    /** 由界面层（WebView）注入的站点 Cookie，用于通过 Cloudflare 校验 */
    @JvmField var EXTRA_COOKIE = ""

    fun baseConn(url: String, ref: String?): Connection {
        val c = Jsoup.connect(url).userAgent(UA).timeout(15000)
            .referrer(if (ref == null) url else ref)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Sec-Fetch-User", "?1")
            .ignoreHttpErrors(true).ignoreContentType(true).maxBodySize(0)
        if (CK.isNotEmpty()) c.cookies(CK)
        if (url.contains("wenku8")) {
            val ck = if (WK8_COOKIE.isNotEmpty()) WK8_COOKIE else EXTRA_COOKIE
            if (ck.isNotEmpty()) c.header("Cookie", ck)
        }
        return c
    }

    /** 同库多接口：主域名失败或被 Cloudflare/关闭页拦截时，自动切备用域名重试 */
    @Throws(Exception::class)
    fun getR(url: String, ref: String?): Document {
        var d: Document? = null
        var first: Exception? = null
        try { d = get(url, ref) } catch (e1: Exception) { first = e1 }
        if (d != null && !blockedPage(d)) return d
        val alt = altUrl(url)
        if (alt != null && alt != url) {
            try {
                val d2 = get(alt, ref)
                if (d2 != null && !blockedPage(d2)) return d2
                if (d2 != null && d == null) d = d2
            } catch (e2: Exception) { if (first == null) first = e2 }
        }
        if (d != null) return d
        throw first ?: Exception("网络错误")
    }

    /** 判断是不是 Cloudflare 挑战页 / 关站页 / 403 拦截页 */
    fun blockedPage(d: Document?): Boolean {
        if (d == null) return true
        val h: String
        try { h = d.html() } catch (e: Exception) { return true }
        if (h.length < 200) return true
        if (h.contains("Just a moment") || h.contains("cf-browser-verification")
            || h.contains("Access denied") || h.contains("Attention Required")) return true
        if (h.contains("本站正式关闭")) return true
        if (h.contains("请稍候") && h.contains("Cloudflare")) return true
        return false
    }

    /** 把 url 里的域名换成同源的备用域名，没有备用则返回 null */
    fun altUrl(url: String?): String? {
        if (url == null) return null
        for (i in BASES.indices) {
            val alts = ALT_BASES[i]
            if (alts.size < 2) continue
            val host = BASES[i].substring(BASES[i].indexOf("//") + 2)
            if (!url.contains(host)) continue
            for (j in alts.indices) {
                val ah = alts[j].substring(alts[j].indexOf("//") + 2)
                if (ah == host) continue
                return url.replace(host, ah)
            }
        }
        return null
    }

    @Throws(Exception::class)
    fun get(url: String, ref: String?): Document {
        val r = baseConn(url, ref).execute()
        try { CK.putAll(r.cookies()) } catch (e: Exception) { }
        if (url.contains("wenku8")) {
            try { r.charset("GBK") } catch (e: Exception) { }
        }
        return r.parse()
    }

    @Throws(Exception::class)
    fun post(url: String, ref: String?, field: String, value: String): Document {
        val c = baseConn(url, ref)
        c.method(Connection.Method.POST)
        c.data(field, value)
        val r = c.execute()
        try { CK.putAll(r.cookies()) } catch (e: Exception) { }
        return r.parse()
    }

    fun abs(base: String, href: String?): String {
        if (href == null) return ""
        val h = href.trim()
        if (h.isEmpty()) return ""
        if (h.startsWith("http")) return h
        if (h.startsWith("//")) return "https:$h"
        try {
            return URI(base).resolve(h).toString()
        } catch (e: Exception) {
            if (h.startsWith("/") && base.startsWith("http")) {
                val p = base.indexOf('/', 8)
                return if (p > 0) base.substring(0, p) + h else base + h
            }
            return h
        }
    }

    fun meta(d: Document, prop: String): String {
        var e = d.selectFirst("meta[property=$prop]")
        if (e == null) e = d.selectFirst("meta[name=$prop]")
        return e?.attr("content")?.trim() ?: ""
    }

    fun txt(e: Element?): String {
        if (e == null) return ""
        return e.text().replace('\u00a0', ' ').trim()
    }

    fun cut(s0: String?, max: Int): String {
        if (s0 == null) return ""
        val s = s0.trim()
        return if (s.length <= max) s else s.substring(0, max)
    }

    // ---------- 章节序号 ----------
    fun cnDigit(c: Char): Int {
        val d = "零一二三四五六七八九"
        return d.indexOf(c)
    }

    fun cnToInt(s: String?): Int {
        if (s.isNullOrEmpty()) return -1
        if (Regex("[0-9]+").matches(s)) {
            try { return Integer.parseInt(s) } catch (e: Exception) { return -1 }
        }
        val unit = "十百千"
        var total = 0
        var num = 0
        var any = false
        for (ch0 in s) {
            var c = ch0
            if (c.code == 20004) c = 20108.toChar()
            val dv = cnDigit(c)
            if (dv >= 0) { num = dv; any = true; continue }
            val ui = unit.indexOf(c)
            if (ui == 0) { total += (if (num == 0) 1 else num) * 10; num = 0; any = true }
            else if (ui == 1) { total += (if (num == 0) 1 else num) * 100; num = 0; any = true }
            else if (ui == 2) { total += (if (num == 0) 1 else num) * 1000; num = 0; any = true }
        }
        if (!any) return -1
        return total + num
    }

    fun chapterNo(name: String?): Int {
        if (name == null) return -1
        val m = CHAPTER_CN_PATTERN.matcher(name)
        if (m.find()) {
            val v = cnToInt(m.group(1))
            if (v >= 0) return v
        }
        val m2 = CHAPTER_NUM_PATTERN.matcher(name)
        if (m2.find()) {
            try { return Integer.parseInt(m2.group(2)!!) } catch (e: Exception) { }
        }
        if (name.startsWith("楔子") || name.startsWith("序章") || name.startsWith("序")) return 0
        return -1
    }

    /**
     * 目录整理：去重 → 还原原始顺序。
     * 书源目录常见两种形态：
     *   1) 正序全文（大多数源）
     *   2) 「最新 12 章倒序块」+「全文正序」（书趣阁）
     * 还有一种整体倒序（部分站），用占比判断后反转。
     * 注意：像《诡秘之主》这种分部重新编号的书，按章号排序会把每部第 N 章聚在一起，
     * 所以这里不做全局排序，只做「顺序修复」。
     */
    fun order(arr: JSONArray) {
        val n = arr.length()
        if (n < 2) return
        var list = ArrayList<JSONObject>()
        val seen = HashSet<String>()
        for (i in 0 until n) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.optString("url", "")
            if (u.isEmpty() || !seen.add(u)) continue
            list.add(o)
        }
        val m = list.size
        if (m < 2) { rebuild(arr, list); return }
        val ord = IntArray(m)
        var known = 0
        for (i in 0 until m) {
            ord[i] = chapterNo(list[i].optString("name", ""))
            if (ord[i] >= 0) known++
        }
        if (known * 10 < m * 6) { rebuild(arr, list); return }

        var inc = 0
        var dec = 0
        for (i in 1 until m) {
            if (ord[i] < 0 || ord[i - 1] < 0) continue
            if (ord[i] > ord[i - 1]) inc++
            else if (ord[i] < ord[i - 1]) dec++
        }
        // 整体倒序：反转
        if (dec > inc * 3 && dec > m / 2) {
            list.reverse()
            rebuild(arr, list)
            return
        }
        // 头部倒序块（书趣阁）：找到开头连续递减的一段，移到末尾并反转
        var k = 0
        while (k + 1 < m && ord[k] >= 0 && ord[k + 1] >= 0 && ord[k + 1] < ord[k]) k++
        if (k >= 2 && k + 1 < m) {
            val head = ArrayList<JSONObject>(list.subList(0, k + 1))
            val rest = ArrayList<JSONObject>(list.subList(k + 1, m))
            head.reverse()
            // 去掉 rest 里与 head 重复的章节
            val hu = HashSet<String>()
            for (x in head) hu.add(x.optString("url", ""))
            val merged = ArrayList<JSONObject>()
            for (x in rest) {
                if (hu.contains(x.optString("url", ""))) continue
                merged.add(x)
            }
            merged.addAll(head)
            rebuild(arr, merged)
            return
        }
        rebuild(arr, list)
    }

    fun rebuild(arr: JSONArray, list: ArrayList<JSONObject>) {
        while (arr.length() > 0) arr.remove(arr.length() - 1)
        for (i in list.indices) {
            val o = list[i]
            try { o.put("i", i) } catch (e: Exception) { }
            arr.put(o)
        }
    }

    // ================= 搜索 =================
    @JvmStatic
    @Throws(Exception::class)
    fun search(id: String, key: String): JSONArray {
        val arr = JSONArray()
        if ("lnv" == id) { searchLnv(key, arr); return arr }
        if ("wk8" == id) { searchWk8(key, arr); return arr }
        if ("sq" == id) searchSq(key, arr)
        else if ("bqg" == id) searchBqg(key, arr)
        else if ("xbqg" == id) searchXbqg(key, arr)
        return arr
    }

    /** 本地索引搜索：哔哩轻小说全库 6000 本离线书名表，秒出结果，无需过验证码 */
    fun searchLnv(key: String?, arr: JSONArray) {
        val idx = LNV_INDEX
        if (idx.length < 10) return
        val k = (key ?: "").trim().lowercase()
        if (k.isEmpty()) return
        var lines = LNV_LINES
        if (lines == null || LNV_LINES_SRC != idx.hashCode()) {
            lines = idx.split("\n").toTypedArray()
            LNV_LINES = lines
            LNV_LINES_SRC = idx.hashCode()
        }
        for (line in lines) {
            if (line.length < 3) continue
            val t = line.indexOf('\t')
            if (t < 1) continue
            val id = line.substring(0, t).trim()
            val title = line.substring(t + 1).trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val tl = title.lowercase()
            var authorPart = ""
            val ps0 = title.split("_")
            if (ps0.size >= 2) authorPart = ps0[1].replace("作品", "").trim().lowercase()
            if (!tl.contains(k) && !authorPart.contains(k)) continue
            var name = title
            var author = ""
            val parts = title.split("_")
            if (parts.size >= 2) {
                name = parts[0].trim()
                author = parts[1].replace("作品", "").trim()
            }
            try {
                val o = JSONObject()
                o.put("name", name)
                o.put("url", "https://www.linovelib.com/novel/$id.html")
                o.put("author", author)
                o.put("cover", "")
                o.put("sid", "lnv")
                o.put("source", "哔哩轻小说")
                arr.put(o)
            } catch (e: Exception) { }
            if (arr.length() >= 40) return
        }
    }

    @Throws(Exception::class)
    fun searchWk8(key: String, arr: JSONArray) {
        var q: String
        q = try { URLEncoder.encode(key, "GBK") } catch (e: Exception) { URLEncoder.encode(key, "UTF-8") }
        val bases = ALT_BASES[3]
        for (base in bases) {
            var d: Document? = null
            try { d = get("$base/modules/article/search.php?searchkey=$q", "$base/") } catch (e: Exception) { continue }
            if (d == null) continue
            val body = d.html()
            if (body.contains("本站正式关闭")) continue
            val seen = HashSet<String>()
            for (a in d.select("a[href]")) {
                val href = a.attr("href")
                if (!Regex(".*book/\\d+\\.htm$").matches(href)) continue
                val full = abs("$base/", href)
                if (!seen.add(full)) continue
                val name = txt(a).trim()
                if (name.isEmpty() || name.length > 40) continue
                val o = JSONObject()
                o.put("name", name)
                o.put("url", full)
                o.put("author", "")
                o.put("cover", "")
                o.put("sid", "wk8")
                arr.put(o)
            }
            if (arr.length() > 0) return
        }
    }

    @Throws(Exception::class)
    fun searchSq(key: String, arr: JSONArray) {
        val base = BASES[0]
        val d = post("$base/search.php", "$base/", "searchkey", key)
        for (box in d.select(".bookbox")) {
            val a = box.selectFirst(".bookname a") ?: continue
            val href = a.attr("href")
            if (href.isEmpty()) continue
            val o = JSONObject()
            o.put("name", txt(a))
            o.put("url", abs("$base/", href))
            o.put("author", txt(box.selectFirst(".author")).replaceFirst(Regex("^\\s*作者[:：]\\s*"), ""))
            o.put("kind", txt(box.selectFirst(".cat")).replaceFirst(Regex("^\\s*分类[:：]\\s*"), ""))
            o.put("cover", "")
            o.put("intro", "")
            o.put("source", NAMES[0])
            o.put("sid", IDS[0])
            o.put("ref", "$base/")
            arr.put(o)
        }
    }

    @Throws(Exception::class)
    fun searchBqg(key: String, arr: JSONArray) {
        val base = BASES[1]
        val d = post("$base/search.html", "$base/", "s", key)
        val seen = HashSet<String>()
        for (a in d.select("a[href^=/book/]")) {
            val href = a.attr("href")
            if (!Regex("/book/\\d+/?$").matches(href)) continue
            var name = a.attr("title")
            if (name.isEmpty()) name = txt(a)
            if (name.isEmpty()) continue
            val full = abs("$base/", href)
            if (!seen.add(full)) continue
            val o = JSONObject()
            o.put("name", name)
            o.put("url", full)
            o.put("author", "")
            o.put("kind", "")
            val img = a.selectFirst("img")
            o.put("cover", if (img == null) "" else abs("$base/", if (img.attr("data-original").isEmpty()) img.attr("src") else img.attr("data-original")))
            o.put("intro", "")
            o.put("source", NAMES[1])
            o.put("sid", IDS[1])
            o.put("ref", "$base/")
            arr.put(o)
        }
        if (arr.length() == 0) {
            val t = d.title()
            val loc = d.location()
            if (loc != null && loc.contains("/book/") && t.isNotEmpty()) {
                val o = JSONObject()
                o.put("name", t.replaceFirst(Regex("_笔趣阁.*$"), "").trim())
                o.put("url", loc)
                o.put("author", "")
                o.put("kind", "")
                o.put("cover", "")
                o.put("intro", "")
                o.put("source", NAMES[1])
                o.put("sid", IDS[1])
                o.put("ref", "$base/")
                arr.put(o)
            }
        }
    }

    @Throws(Exception::class)
    fun searchXbqg(key: String, arr: JSONArray) {
        val base = BASES[2]
        val d = post("$base/search.html", "$base/", "s", key)
        val seen = HashSet<String>()
        for (a in d.select("a[href^=/book/]")) {
            val href = a.attr("href")
            if (!Regex("/book/\\d+/?$").matches(href)) continue
            var name = a.attr("title")
            if (name.isEmpty()) name = txt(a)
            if (name.isEmpty()) continue
            val full = abs("$base/", href)
            if (!seen.add(full)) continue
            val o = JSONObject()
            o.put("name", name)
            o.put("url", full)
            o.put("author", "")
            o.put("kind", "")
            val img = a.selectFirst("img")
            o.put("cover", if (img == null) "" else abs("$base/", if (img.attr("data-original").isEmpty()) img.attr("src") else img.attr("data-original")))
            o.put("intro", "")
            o.put("source", NAMES[2])
            o.put("sid", IDS[2])
            o.put("ref", "$base/")
            arr.put(o)
        }
    }

    // ================= 详情 =================
    @JvmStatic
    @Throws(Exception::class)
    fun info(sid: String, url: String): JSONObject {
        if ("lnv" == sid) {
            val o = infoLnv(url)
            val chs = tocLnv(sid, url, o.optString("tocUrl", url))
            val out = JSONObject()
            out.put("name", o.optString("name"))
            out.put("author", o.optString("author"))
            out.put("cover", o.optString("cover"))
            out.put("intro", o.optString("intro"))
            out.put("chapters", chs)
            out.put("tocUrl", o.optString("tocUrl", url))
            return out
        }
        val base = baseOf(sid)
        val d = getR(url, "$base/")
        val o = JSONObject()
        var name = ""
        var author = ""
        var intro = ""
        var cover = ""
        if ("sq" == sid) {
            name = meta(d, "og:novel:book_name")
            if (name.isEmpty()) {
                var h = d.selectFirst("h1")
                if (h == null) h = d.selectFirst(".bookinfo h1")
                name = txt(h)
            }
            author = meta(d, "og:novel:author")
            if (author.isEmpty()) author = txt(d.selectFirst(".bookinfo .author"))
            if (author.isEmpty()) {
                for (e in d.select(".bookinfo div, .bookinfo span, .bookinfo p")) {
                    val t = txt(e)
                    if (t.startsWith("作者")) { author = t.replaceFirst(Regex("^\\s*作者[:：]\\s*"), ""); break }
                }
            }
            val itEl = d.selectFirst(".intro, .bookintro, #intro")
            intro = txt(itEl)
            if (intro.isEmpty()) {
                val bi = d.selectFirst(".bookinfo")
                val t = txt(bi)
                val i = t.indexOf("简介")
                if (i >= 0) intro = t.substring(i + 2).replaceFirst(Regex("^[:：]\\s*"), "")
            }
        } else if ("bqg" == sid || "xbqg" == sid) {
            name = meta(d, "og:novel:book_name")
            author = meta(d, "og:novel:author")
            val h = if (name.isEmpty()) d.selectFirst("h1") else null
            if (h != null) name = txt(h)
            if (name.isEmpty()) {
                val t = d.title()
                name = t.replaceFirst(Regex("_(最新章节|笔趣阁|新笔趣阁).*$"), "").trim()
            }
            for (e in d.select("dl, .info, .bookinfo, p, span")) {
                val t = txt(e)
                if (t.startsWith("作者") && author.isEmpty()) author = t.replaceFirst(Regex("^\\s*作者[:：]\\s*"), "").replace(Regex("\\s+.*$"), "")
            }
            val og = meta(d, "og:image")
            if (og.isNotEmpty()) cover = abs("$base/", og)
            else {
                val img = d.selectFirst(".book-img img, img")
                if (img != null) {
                    var src = img.attr("data-original")
                    if (src.isEmpty()) src = img.attr("src")
                    cover = abs("$base/", src)
                }
            }
            intro = meta(d, "og:description")
            if (intro.isEmpty()) {
                val introEl = d.selectFirst(".intro, .description, .book-intro")
                intro = txt(introEl)
            }
        } else {
            // wenku8
            var h = d.selectFirst("#content h1")
            if (h == null) h = d.selectFirst("h1")
            name = txt(h)
            if (name.isEmpty()) {
                val t = d.title()
                name = t.split("-")[0].trim()
            }
            val t = d.title()
            val parts = t.split("-")
            if (parts.size > 2) author = parts[1].trim()
            val img = d.selectFirst("img")
            if (img != null) {
                var src = img.attr("data-original")
                if (src.isEmpty()) src = img.attr("src")
                cover = abs("$base/", src)
            }
            val introEl = d.selectFirst("#content")
            intro = txt(introEl)
        }
        o.put("name", if (name.isEmpty()) "未命名" else name)
        o.put("author", author)
        o.put("intro", cut(intro, 600))
        o.put("cover", cover)
        o.put("url", url)
        o.put("source", nameOf(sid))
        o.put("sid", sid)
        o.put("ref", "$base/")
        return o
    }

    // ================= 目录 =================
    @JvmStatic
    @Throws(Exception::class)
    fun toc(sid: String, url: String): JSONArray {
        if ("lnv" == sid) return tocLnv(sid, url, url)
        val base = baseOf(sid)
        val d = getR(url, "$base/")
        val arr = JSONArray()
        val seen = HashSet<String>()
        if ("sq" == sid) {
            var asEls = d.select(".listmain dl dd a")
            if (asEls.isEmpty()) asEls = d.select(".listmain a, #list a, .chapterlist a")
            val pageBase = url
            for (a in asEls) {
                val href = a.attr("href")
                if (href.isEmpty()) continue
                val full = abs(pageBase, href)
                if (!seen.add(full)) continue
                val o = JSONObject()
                o.put("name", txt(a))
                o.put("url", full)
                o.put("i", arr.length())
                arr.put(o)
            }
        } else if ("bqg" == sid) {
            var bid = ""
            val bm = Pattern.compile("/book/(\\d+)/").matcher(url)
            if (bm.find()) bid = bm.group(1) ?: ""
            if (bid.isEmpty()) {
                order(arr)
                return arr
            }
            for (page0 in 0 until 60) {
                val pu = if (page0 == 0) url else "$base/book/$bid/index_$page0.html"
                var pd: Document? = null
                try { pd = if (page0 == 0) d else getR(pu, url) } catch (e: Exception) { break }
                if (pd == null) break
                val before = arr.length()
                for (a in pd.select("a[href]")) {
                    val href = a.attr("href")
                    if (!Regex("/book/$bid/[0-9]+\\.html").matches(href)) continue
                    val full = abs("$base/book/$bid/", href)
                    if (!seen.add(full)) continue
                    val o = JSONObject()
                    o.put("name", txt(a))
                    o.put("url", full)
                    o.put("i", arr.length())
                    arr.put(o)
                }
                if (page0 > 0 && arr.length() == before) break
            }
        } else if ("xbqg" == sid) {
            val m = url.replace(Regex("/$"), "")
            val p = Pattern.compile("/read/(\\d+)/(\\d+)/\\d+\\.html$")
            val asEls = d.select("a[href]")
            for (a in asEls) {
                val href = a.attr("href")
                val full = abs("$m/", href)
                if (!p.matcher(full).find()) continue
                if (!seen.add(full)) continue
                val o = JSONObject()
                o.put("name", txt(a))
                o.put("url", full)
                o.put("i", arr.length())
                arr.put(o)
            }
        } else {
            // wenku8：详情页里有 /novel/.../index.htm
            var idx = ""
            for (a in d.select("a[href]")) {
                val href = a.attr("href")
                if (Regex(".*/novel/\\d+/\\d+/index\\.htm").matches(href)) { idx = abs(url, href); break }
            }
            if (idx.isNotEmpty()) {
                val t = getR(idx, url)
                for (a in t.select("a[href]")) {
                    val href = a.attr("href").trim()
                    if (!Regex("[0-9]+\\.htm").matches(href)) continue
                    val full = abs(idx, href)
                    if (!seen.add(full)) continue
                    val o = JSONObject()
                    o.put("name", txt(a))
                    o.put("url", full)
                    o.put("i", arr.length())
                    arr.put(o)
                }
            }
        }
        order(arr)
        return arr
    }

    // ================= 正文 =================
    @JvmStatic
    @Throws(Exception::class)
    fun content(sid: String, url: String?): String {
        if (url != null && url.contains("linovelib")) return contentLnv(url)
        if ("xbqg" == sid) return contentXbqg(url!!)
        if ("lnv" == sid) return contentLnv(url!!)
        if ("bqg" == sid) return contentBqg(url!!)
        val base = baseOf(sid)
        val d = getR(url!!, "$base/")
        var body = d.selectFirst("#content")
        if (body == null) body = d.selectFirst(".showtxt, .read-content, #chaptercontent, .content")
        if (body == null) body = d.body()
        return htmlToText(body)
    }

    @Throws(Exception::class)
    fun contentXbqg(url: String): String {
        val m = Pattern.compile("/read/(\\d+)/(\\d+)/(\\d+)\\.html").matcher(url)
        if (!m.find()) throw Exception("章节地址不识别")
        val aid = m.group(2)
        val cid = m.group(3)
        val sb = StringBuilder()
        for (pid in 0 until 40) {
            val api = BASES[2] + "/qs_chapter_content.php?aid=" + aid + "&cid=" + cid + "&pid=" + pid
            val d = getR(api, url)
            var raw = d.body()?.text() ?: ""
            if (raw.isEmpty()) raw = d.text()
            val j: JSONObject
            try {
                val st = raw.indexOf('{')
                val en = raw.lastIndexOf('}')
                if (st < 0 || en <= st) break
                j = JSONObject(raw.substring(st, en + 1))
            } catch (e: Exception) { break }
            if (j.optInt("code", 0) != 1) break
            val html: String
            try {
                val dec = Base64.decode(j.optString("html", ""), Base64.DEFAULT)
                html = String(dec, Charsets.UTF_8)
            } catch (e: Exception) { break }
            val part = htmlToText(Jsoup.parse(html).body())
            if (part.length < 60) break
            sb.append(part).append("\n")
        }
        return sb.toString().trim()
    }

    @Throws(Exception::class)
    fun contentBqg(url: String): String {
        val raw = StringBuilder()
        var cur = url
        val base = BASES[1]
        for (i in 0 until 30) {
            val d = getR(cur, "$base/")
            val html = d.html()
            val m = Pattern.compile("dck\\.ckm\\(\\'([A-Za-z0-9+/=]+)\\'\\)").matcher(html)
            var cnt = 0
            while (m.find()) {
                try {
                    val dec = Base64.decode(m.group(1)!!, Base64.DEFAULT)
                    raw.append(String(dec, Charsets.UTF_8))
                    cnt++
                } catch (e: Exception) { }
            }
            if (cnt == 0) break
            var next: String? = null
            for (a in d.select("a[href]")) {
                if (!a.text().contains("下一页")) continue
                val h = a.attr("href")
                if (h.isEmpty()) continue
                val full = abs(cur, h)
                if (!Regex(".*_[0-9]+\\.html$").matches(full)) continue
                if (full != cur) next = full
                break
            }
            if (next == null) break
            cur = next
        }
        return htmlToText(Jsoup.parse(raw.toString()).body())
    }

    fun htmlToText(e: Element?): String {
        if (e == null) return ""
        var html = e.html()
        html = html.replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
        html = html.replace(Regex("(?is)<style[^>]*>.*?</style>"), "")
        html = html.replace(Regex("(?is)<ins[^>]*>.*?</ins>"), "")
        html = html.replace(Regex("(?i)<br\\s*/?>"), "\n")
        html = html.replace(Regex("(?i)</p>"), "\n")
        html = html.replace(Regex("(?i)<[^>]+>"), "")
        html = html.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        val sb = StringBuilder()
        val lines = html.split("\n")
        for (ln in lines) {
            var s = ln.replace('\u00a0', ' ').trim()
            if (s.isEmpty()) continue
            if (s.startsWith("最新网址") || s.contains("请记住本书首发域名") || s.contains("正在手打中")) {
                s = s.replace(Regex("最新网址[^\u4e00-\u9fa5]*"), "")
                if (s.trim().isEmpty()) continue
            }
            sb.append(s).append("\n")
        }
        return sb.toString().trim()
    }

    // ================= 哔哩轻小说 linovelib.com =================
    fun fixLnv(u: String): String {
        if (u.startsWith("//")) return "https:$u"
        if (u.startsWith("/")) return "https://www.linovelib.com$u"
        return u
    }

    @Throws(Exception::class)
    fun infoLnv(url: String): JSONObject {
        val d = getR(url, "https://www.linovelib.com/")
        val o = JSONObject()
        o.put("name", meta(d, "og:novel:book_name"))
        o.put("author", meta(d, "og:novel:author"))
        o.put("cover", fixLnv(meta(d, "og:image")))
        var desc = meta(d, "og:description")
        if (desc.isEmpty()) desc = txt(d.selectFirst(".book-dec, #book-dec, .book-summary"))
        o.put("intro", desc)
        var readUrl = meta(d, "og:novel:read_url")
        if (readUrl.isEmpty()) readUrl = url
        o.put("tocUrl", readUrl)
        val m = Pattern.compile("/novel/(\\d+)").matcher(url)
        o.put("bid", if (m.find()) m.group(1) else "")
        return o
    }

    @Throws(Exception::class)
    fun parseLnvToc(page: String?, bid: String, arr: JSONArray, seen: MutableSet<String>): Int {
        if (page.isNullOrEmpty()) return 0
        val d = getR(page, "https://www.linovelib.com/")
        val prefix = "/novel/$bid/"
        var added = 0
        for (a in d.select("a[href]")) {
            val href = a.attr("href")
            if (href.isEmpty()) continue
            val full = fixLnv(href)
            val pi = full.indexOf("linovelib.com")
            if (pi < 0) continue
            val path = full.substring(pi + "linovelib.com".length)
            if (!path.startsWith(prefix)) continue
            val tail = path.substring(prefix.length)
            if (tail.isEmpty() || !Regex("\\d+\\.html").matches(tail)) continue
            if (!seen.add(full)) continue
            val name = txt(a).replace('\u00a0', ' ').trim()
            if (name.isEmpty()) continue
            val o = JSONObject()
            o.put("name", name)
            o.put("url", full)
            arr.put(o)
            added++
        }
        return added
    }

    @Throws(Exception::class)
    fun tocLnv(sid: String, url: String, tocUrl: String): JSONArray {
        val arr = JSONArray()
        val seen = HashSet<String>()
        val bm = Pattern.compile("/novel/(\\d+)").matcher(url)
        val bid = if (bm.find()) bm.group(1) ?: "" else ""
        if (bid.isEmpty()) return arr
        val catUrl = "https://www.linovelib.com/novel/$bid/catalog"
        val tries = arrayOf(catUrl, tocUrl)
        for (p in tries) {
            if (p.isEmpty()) continue
            try { if (parseLnvToc(p, bid, arr, seen) > 0) break } catch (e: Exception) { }
            try { Thread.sleep(350) } catch (e: Exception) { }
        }
        return arr
    }

    @Throws(Exception::class)
    fun contentLnv(url: String): String {
        val d = getR(url, "https://www.linovelib.com/novel/")
        var body = d.selectFirst("#TextContent")
        if (body == null) body = d.selectFirst(".TextContent")
        if (body == null) body = d.selectFirst("#mlfy_main_text")
        if (body == null) body = d.selectFirst("#acontent, .chapter-content, #booktxt")
        if (body == null) return ""
        val ps = body.select("p")
        val sb = StringBuilder()
        if (ps.size >= 2) {
            for (p in ps) {
                p.select("script, style, ins, iframe").remove()
                val t = txt(p)
                if (t.isEmpty()) {
                    for (im in p.select("img")) {
                        var isrc = im.attr("data-src")
                        if (isrc.isEmpty()) isrc = im.attr("src")
                        if (isrc.isEmpty()) continue
                        if (isrc.contains("sloading") || isrc.endsWith(".svg")) continue
                        if (isrc.startsWith("//")) isrc = "https:$isrc"
                        else if (isrc.startsWith("/")) isrc = "https://www.linovelib.com$isrc"
                        sb.append("［插图］").append(isrc).append("\n")
                    }
                    continue
                }
                if (t.startsWith("当前位置") || t.startsWith("位置：") || t.startsWith("位置:")) continue
                if (Regex("^\\d+$").matches(t)) continue
                sb.append(t).append("\n")
            }
            val out = sb.toString().trim()
            if (out.contains("沒有可閱讀的章節") || out.contains("没有可阅读的章节")
                || out.contains("审核未通过") || out.contains("需要足夠的權限") || out.contains("需要足够的权限")) {
                return ""
            }
            if (out.length > 30) {
                val pimgs = body.select("img")
                if (pimgs.size > 0) {
                    val imgs2 = StringBuilder()
                    var added = 0
                    for (img in pimgs) {
                        var src = img.attr("data-src")
                        if (src.isEmpty()) src = img.attr("src")
                        if (src.contains("sloading") || src.endsWith(".svg")) src = ""
                        if (src.isEmpty()) continue
                        if (src.startsWith("//")) src = "https:$src"
                        else if (src.startsWith("/")) src = "https://www.linovelib.com$src"
                        imgs2.append("［插图］").append(src).append("\n")
                        if (++added >= 40) break
                    }
                    if (imgs2.length > 10) return imgs2.toString() + "\n" + out
                }
                return out
            }
        }
        val imgs = body.select("img")
        if (imgs.size > 0) {
            val ib = StringBuilder()
            for (img in imgs) {
                var src = img.attr("data-src")
                if (src.isEmpty()) src = img.attr("src")
                if (src.contains("sloading") || src.endsWith(".svg")) src = ""
                if (src.isEmpty()) continue
                if (src.startsWith("//")) src = "https:$src"
                else if (src.startsWith("/")) src = "https://www.linovelib.com$src"
                ib.append("［插图］").append(src).append("\n")
            }
            val itStr = ib.toString().trim()
            if (itStr.length > 10) return itStr
        }
        body.select("script, style, ins, iframe, .dag").remove()
        return htmlToText(body)
    }
}
