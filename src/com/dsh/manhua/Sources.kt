package com.dsh.manhua

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.HashSet

private const val HANABI_BASE = "https://web.hanabimanga.com"
private const val HANABI_SB = "https://uhkvqrxmcapgtpspglrp.moedot.net"
private const val HANABI_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InVoa3ZxcnhtY2FwZ3Rwc3BnbHJwIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NjM5NjgzMjksImV4cCI6MjA3OTU0NDMyOX0.uuHr888lp14ObW5eWowJrHPJGgQf3sF2l7NPmFN84g4"

private fun trimRule(r0: String?): String {
    if (r0 == null) return ""
    var s = r0.trim()
    var cut = s.length
    val marks = arrayOf("@js:", "<js>", "@Header:", "@headers:", "@js")
    for (m in marks) {
        val i = s.indexOf(m)
        if (i >= 0 && i < cut) cut = i
    }
    s = s.substring(0, cut).trim()
    val nl = s.indexOf('\n')
    if (nl >= 0) s = s.substring(0, nl).trim()
    return s
}

private fun isAttr(s: String?): Boolean {
    if (s == null) return false
    val t = s.trim().lowercase()
    return t == "text" || t == "html" || t == "href" || t == "src" || t == "data-src" || t == "content" ||
        t == "alt" || t == "title" || t == "data-original" || t == "value" || t == "bgurl" || t == "data-echo"
}

private fun cleanCss(p0: String?): String {
    if (p0 == null) return ""
    var s = p0.trim()
    if (s.startsWith("-")) s = s.substring(1)
    s = s.replace(Regex("!\\d+"), "")
    if (s.startsWith("tag.")) s = s.substring(4)
    if (s.startsWith("@")) s = s.substring(1)
    return s.trim()
}

private fun cssOnly(rule: String?): String {
    val r = trimRule(rule)
    if (r.isEmpty()) return ""
    val alts = r.split("||")
    val out = StringBuilder()
    for (alt in alts) {
        val parts = alt.split("@")
        val css = StringBuilder()
        var end = parts.size
        if (end > 1 && isAttr(parts[end - 1])) end--
        for (i in 0 until end) {
            val p = cleanCss(parts[i])
            if (p.isNotEmpty()) { if (css.isNotEmpty()) css.append(' '); css.append(p) }
        }
        if (css.isNotEmpty()) { if (out.isNotEmpty()) out.append(", "); out.append(css) }
    }
    return out.toString()
}

/** "amp-img@data-src" → ["amp-img","data-src"] */
private fun splitContent(rule: String): Array<String> {
    val r = trimRule(rule)
    if (r.isEmpty()) return arrayOf("img", "src")
    val parts = r.split("@")
    if (parts.size >= 2 && isAttr(parts[parts.size - 1])) {
        val css = StringBuilder()
        for (i in 0 until parts.size - 1) {
            val p = cleanCss(parts[i])
            if (p.isNotEmpty()) { if (css.isNotEmpty()) css.append(' '); css.append(p) }
        }
        return arrayOf(css.toString(), parts[parts.size - 1])
    }
    return arrayOf(cssOnly(r), "src")
}

private fun fetch(url: String, ua: String?, ref: String?): Document {
    val c = Jsoup.connect(url)
        .userAgent(if (ua.isNullOrEmpty()) Bzmanga.UA else ua)
        .timeout(8000)
        .ignoreHttpErrors(true)
        .ignoreContentType(true)
        .maxBodySize(0)
    if (!ref.isNullOrEmpty()) c.referrer(ref)
    return c.get()
}

/** 按点路径取 JSON 字段，例如 data.chapters */
private fun optJsonPath(root: JSONObject, path: String): Any? {
    var cur: Any? = root
    for (p in path.split(".")) {
        val obj = cur as? JSONObject ?: return null
        cur = obj.opt(p)
    }
    return cur
}

/** 空 POST 取 JSON（部分站点的完整目录只通过 POST 返回） */
@Throws(Exception::class)
private fun postJson(url: String, ua: String?, ref: String?): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.requestMethod = "POST"
    conn.connectTimeout = 10000
    conn.readTimeout = 15000
    conn.doOutput = true
    conn.useCaches = false
    conn.setRequestProperty("User-Agent", if (ua.isNullOrEmpty()) Bzmanga.UA else ua)
    if (!ref.isNullOrEmpty()) conn.setRequestProperty("Referer", ref)
    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
    conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
    conn.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
    conn.outputStream.use { it.write(ByteArray(0)) }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) throw IOException("HTTP $code")
    return text
}

private fun httpText(
    url: String,
    method: String,
    body: String?,
    ua: String?,
    ref: String?,
    headers: Map<String, String> = emptyMap()
): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.requestMethod = method
    conn.connectTimeout = 10000
    conn.readTimeout = 20000
    conn.useCaches = false
    conn.setRequestProperty("User-Agent", if (ua.isNullOrEmpty()) Bzmanga.UA else ua)
    if (!ref.isNullOrEmpty()) conn.setRequestProperty("Referer", ref)
    conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
    for ((k, v) in headers) conn.setRequestProperty(k, v)
    if (body != null) {
        conn.doOutput = true
        conn.requestMethod = method
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) throw IOException("HTTP $code")
    return text
}

private fun unescapeJsonText(s0: String): String {
    var s = s0
    try {
        s = Regex("\\\\u([0-9a-fA-F]{4})").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
    } catch (e: Exception) { }
    return s.replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\")
}

private fun hanabiSearch(src: JSONObject, key: String): JSONArray {
    val sb = src.optString("sbUrl", HANABI_SB)
    val token = src.optString("sbKey", HANABI_KEY)
    val body = JSONObject()
        .put("search_term", key)
        .put("page_number", 1)
        .put("items_per_page", 24)
        .toString()
    val text = httpText(
        "$sb/rest/v1/rpc/search_comics_pgroonga",
        "POST",
        body,
        src.optString("ua", ""),
        src.optString("ref", "$HANABI_BASE/"),
        mapOf(
            "apikey" to token,
            "Authorization" to "Bearer $token",
            "Content-Type" to "application/json",
            "Accept" to "application/json"
        )
    )
    val raw = JSONArray(text)
    val out = JSONArray()
    val name = src.optString("name")
    val ref = src.optString("ref", "$HANABI_BASE/")
    val seen = HashSet<String>()
    for (i in 0 until raw.length()) {
        val o = raw.optJSONObject(i) ?: continue
        val id = o.optString("id", "")
        val title = o.optString("title", "")
        if (id.isEmpty() || title.isEmpty()) continue
        val href = "$HANABI_BASE/zh-CN/comic/$id"
        if (!seen.add(href)) continue
        var cover = o.optString("cover_url", "")
        if (cover.isEmpty()) cover = o.optString("poster_url", "")
        out.put(JSONObject()
            .put("name", title)
            .put("author", o.optString("authors", "") ?: "")
            .put("kind", "")
            .put("cover", cover)
            .put("url", href)
            .put("source", name)
            .put("ref", ref))
    }
    return out
}

private fun hanabiDetail(src: JSONObject, url: String): JSONObject {
    val d = fetch(url, src.optString("ua", ""), src.optString("ref", "$HANABI_BASE/"))
    var name = pick(d, "h1")
    var author = ""
    val title = d.title()
    val mt = Regex("^(.+?) - (.+?) - 免费在线阅读 - 花火漫画$").find(title)
    if (mt != null) {
        if (name.isEmpty()) name = mt.groupValues[1].trim()
        author = mt.groupValues[2].trim()
    }
    if (name.isEmpty()) name = title
    var cover = pick(d, "meta[property='og:image']@content")
    if (cover.isEmpty()) cover = firstImg(d.selectFirst("img"))
    val intro = pick(d, "meta[property='og:description']@content")
    return JSONObject()
        .put("name", name)
        .put("author", author)
        .put("kind", "")
        .put("cover", absUrl(url, cover))
        .put("intro", intro)
        .put("url", url)
        .put("source", src.optString("name"))
        .put("ref", src.optString("ref", "$HANABI_BASE/"))
}

private fun hanabiToc(src: JSONObject, url: String): JSONArray {
    val html0 = httpText(
        url,
        "GET",
        null,
        src.optString("ua", ""),
        src.optString("ref", "$HANABI_BASE/"),
        emptyMap()
    )
    val html = html0.replace("\\\"", "\"")
    val cid = Regex("/comic/(\\d+)").find(url)?.groupValues?.getOrNull(1) ?: ""
    if (cid.isEmpty()) throw IOException("BAD_URL")
    val lm = Regex("^(https?://[^/]+/(?:zh-CN|zh-TW))/comic/").find(url)
    val base = lm?.groupValues?.getOrNull(1) ?: "$HANABI_BASE/zh-CN"
    val rows = HashMap<Int, String>()
    val re = Regex("\"id\":(\\d+),\"title\":\"([^\"]*)\",\"idx\":(\\d+),\"category\":\"([a-z]+)\"")
    for (m in re.findAll(html)) {
        val cat = m.groupValues[4]
        if (cat != "normal") continue
        val idx = m.groupValues[3].toIntOrNull() ?: continue
        val title = unescapeJsonText(m.groupValues[2]).trim()
        rows[idx] = title
    }
    val out = JSONArray()
    for (idx in rows.keys.sorted()) {
        val nm = rows[idx]?.takeIf { it.isNotEmpty() } ?: "第${idx}话"
        out.put(JSONObject()
            .put("name", nm)
            .put("url", "$base/comic/$cid/chapter-$idx")
            .put("i", out.length())
            .put("ord", idx))
    }
    return out
}

private fun hanabiContent(src: JSONObject, url: String): JSONObject {
    val m = Regex("/comic/(\\d+)/chapter-(\\d+)").find(url)
        ?: throw IOException("BAD_URL")
    val cid = m.groupValues[1]
    val idx = m.groupValues[2]
    val api = "$HANABI_BASE/api/reader/comic/$cid/chapter-$idx"
    val ua = src.optString("ua", "")
    val ref = src.optString("ref", "$HANABI_BASE/")
    val images = JSONArray()
    val seen = HashSet<String>()
    var offset = 0
    var total = 0
    for (round in 0 until 20) {
        val txt = httpText(
            "$api?from=$offset&limit=15",
            "GET",
            null,
            ua,
            ref,
            mapOf("Accept" to "application/json")
        )
        val j = JSONObject(txt)
        val chapter = j.optJSONObject("chapter")
        if (chapter != null) total = chapter.optInt("totalPages", total)
        val pages = j.optJSONArray("pages") ?: break
        if (pages.length() == 0) break
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            val u = p.optString("url", "")
            if (u.isNotEmpty() && seen.add(u)) images.put(u)
        }
        if (total > 0 && images.length() >= total) break
        offset = images.length()
    }
    return JSONObject()
        .put("images", images)
        .put("ref", ref)
}

// ---------- 漫画 API 源（G社 / 包子新域名共用）的接口与章节密文解码 ----------
private fun gmhRef(src: JSONObject): String {
    var r = src.optString("ref", "")
    if (r.isEmpty()) r = src.optString("base", "")
    return r
}

private fun gmhApiBase(src: JSONObject): String {
    return src.optString("apiBase", "https://v2.apikk.top").trimEnd('/')
}

private fun gmhMid(src: JSONObject, pageUrl: String): String {
    val d = fetch(pageUrl, src.optString("ua", ""), gmhRef(src))
    var mid = d.selectFirst("[data-mid]")?.attr("data-mid")?.trim() ?: ""
    if (mid.isEmpty()) {
        val m = Regex("data-mid=[\"'](\\d+)[\"']").find(d.html())
        if (m != null) mid = m.groupValues[1]
    }
    return mid
}

private fun gmhApi(src: JSONObject, path: String): JSONObject? {
    return try {
        val text = httpText(
            gmhApiBase(src) + path,
            "GET",
            null,
            src.optString("ua", ""),
            gmhRef(src),
            mapOf("Accept" to "application/json, text/plain, */*")
        )
        val j = JSONObject(text)
        if (j.has("code") && j.optInt("code", 0) != 200) return null
        if (j.has("status") && !j.optBoolean("status", false)) return null
        j
    } catch (e: Exception) { null }
}

private fun gmhSearch(src: JSONObject, key: String): JSONArray {
    val base = src.optString("base", "https://m.g-mh.org").trimEnd('/')
    var u = src.optString("searchUrl", "$base/s/{key}")
    u = u.replace("{key}", URLEncoder.encode(key, "UTF-8"))
    val d = fetch(u, src.optString("ua", ""), gmhRef(src))
    val arr = JSONArray()
    val seen = HashSet<String>()
    for (el in d.select(".cardlist a[href^='/manga/']")) {
        val href = el.attr("href").substringBefore("?").trimEnd('/')
        if (!href.startsWith("/manga/") || href.length <= 7) continue
        val id = href.removePrefix("/manga/")
        if (id.isEmpty() || id.contains('/') || !seen.add(href)) continue
        var name = pick(el, "h3.cardtitle")
        if (name.isEmpty()) name = el.selectFirst("img")?.attr("alt")?.trim() ?: ""
        if (name.isEmpty()) continue
        val cover = firstImg(el.selectFirst("img"))
        arr.put(JSONObject()
            .put("name", name)
            .put("author", "")
            .put("kind", "")
            .put("cover", absUrl(base + "/", cover))
            .put("url", absUrl(base + "/", href))
            .put("source", src.optString("name"))
            .put("ref", gmhRef(src)))
    }
    return arr
}

private fun gmhDetail(src: JSONObject, url: String): JSONObject {
    val base = src.optString("base", "https://m.g-mh.org").trimEnd('/')
    val ref = gmhRef(src)
    val mid = gmhMid(src, url)
    val mangaApi = src.optString("mangaApi", "/api/v2/manga/get")
    val api = if (mid.isNotEmpty()) gmhApi(src, "$mangaApi?mid=$mid") else null
    val data = api?.optJSONObject("data")
    var name = data?.optString("title", "") ?: ""
    var cover = data?.optString("cover", "") ?: ""
    var intro = data?.optString("desc", "") ?: ""
    if (name.isEmpty() || cover.isEmpty()) {
        try {
            val d = fetch(url, src.optString("ua", ""), ref)
            if (name.isEmpty()) {
                name = pick(d, "h1")
                if (name.isEmpty()) name = d.title()
            }
            if (cover.isEmpty()) {
                cover = pick(d, "meta[property='og:image']@content")
                if (cover.isEmpty()) cover = firstImg(d.selectFirst(".mangacover img, .comic-cover img, img"))
            }
            if (intro.isEmpty()) intro = pick(d, "meta[name='description']@content")
        } catch (e: Exception) { }
    }
    return JSONObject()
        .put("name", name)
        .put("author", "")
        .put("kind", "")
        .put("cover", absUrl(base + "/", cover))
        .put("intro", intro)
        .put("url", url)
        .put("source", src.optString("name"))
        .put("ref", ref)
}

private fun gmhToc(src: JSONObject, url: String): JSONArray {
    val base = src.optString("base", "https://m.g-mh.org").trimEnd('/')
    val mid = gmhMid(src, url)
    if (mid.isEmpty()) return JSONArray()
    val mangaApi = src.optString("mangaApi", "/api/v2/manga/get")
    val api = gmhApi(src, "$mangaApi?mid=$mid&mode=all") ?: return JSONArray()
    val data = api.optJSONObject("data") ?: return JSONArray()
    var comicId = Regex("/manga/([^/?#]+)").find(url)?.groupValues?.get(1) ?: ""
    if (comicId.isEmpty()) comicId = data.optString("slug", "")
    if (comicId.isEmpty()) return JSONArray()
    val list = data.optJSONArray("chapters") ?: JSONArray()
    val rows = ArrayList<JSONObject>()
    val seen = HashSet<String>()
    for (i in 0 until list.length()) {
        val item = list.optJSONObject(i) ?: continue
        val attrs = item.optJSONObject("attributes") ?: continue
        val id = item.optString("id", "")
        val slug = attrs.optString("slug", "")
        if (id.isEmpty() || slug.isEmpty()) continue
        val chUrl = "$base/manga/$comicId/$slug?m=$mid&c=$id"
        if (!seen.add(chUrl)) continue
        var title = attrs.optString("title", "").trim()
        if (title.isEmpty()) title = "第${rows.size + 1}话"
        val o = JSONObject()
        o.put("name", title)
        o.put("url", chUrl)
        o.put("ord", attrs.optInt("order", i))
        rows.add(o)
    }
    rows.sortWith(Comparator { x, y -> Integer.compare(x.optInt("ord"), y.optInt("ord")) })
    val arr = JSONArray()
    for (o in rows) {
        o.put("i", arr.length())
        arr.put(o)
    }
    return arr
}

private fun gmhContent(src: JSONObject, url: String): JSONObject {
    val mm = Regex("[?&]m=([^&#]+)").find(url)
    val cc = Regex("[?&]c=([^&#]+)").find(url)
    val mid = mm?.groupValues?.get(1) ?: ""
    val cid = cc?.groupValues?.get(1) ?: ""
    if (mid.isEmpty() || cid.isEmpty()) throw IOException("BAD_URL")
    val chapterApi = src.optString("chapterApi", "/api/v2/chapter/getinfo")
    val api = gmhApi(src, "$chapterApi?m=$mid&c=$cid") ?: throw IOException("chapter api")
    val info = api.optJSONObject("data")?.optJSONObject("info") ?: throw IOException("no chapter")
    var line = info.optInt("line", 1)
    val imagesField = info.opt("images")
    var decoded: JSONArray? = null
    if (imagesField is JSONArray) {
        decoded = imagesField
    } else if (imagesField is JSONObject) {
        line = imagesField.optInt("line", line)
        val inside = imagesField.opt("images")
        if (inside is String) decoded = decodeGmhImages(inside)
        else if (inside is JSONArray) decoded = inside
    } else if (imagesField is String) {
        decoded = decodeGmhImages(imagesField)
    }
    val raw = decoded ?: throw IOException("empty images")
    val items = ArrayList<Pair<Int, String>>()
    if (raw.length() > 0) {
        for (i in 0 until raw.length()) {
            val o = raw.optJSONObject(i)
            if (o != null) {
                val p = o.optString("url", "").ifEmpty { o.optString("path", "") }
                if (p.isNotEmpty()) items.add(Pair(o.optInt("order", i), p))
            } else {
                val s = raw.optString(i, "")
                if (s.isNotEmpty()) items.add(Pair(i, s))
            }
        }
    }
    items.sortWith(Comparator { x, y -> Integer.compare(x.first, y.first) })
    val host = if (line == 2) {
        src.optString("imageHost2", "https://c-nd2-1.6wm.top").trimEnd('/')
    } else {
        src.optString("imageHost", "https://c-nd3-1.6wm.top").trimEnd('/')
    }
    val arr = JSONArray()
    val seen = HashSet<String>()
    for (it in items) {
        var p = it.second
        if (!p.startsWith("http")) p = host + (if (p.startsWith("/")) p else "/$p")
        if (seen.add(p)) arr.put(p)
    }
    if (arr.length() == 0) throw IOException("no images")
    return JSONObject()
        .put("images", arr)
        .put("ref", gmhRef(src))
}

private fun decodeGmhImages(value: String): JSONArray? {
    try {
        val srcAlphabet = "_-9876543210abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val dstAlphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        if (!value.startsWith("J7r") || !value.endsWith("nQ")) return null
        val body = value.substring(3, value.length - 2)
        val total = body.length - "kD".length - "W4s".length
        if (total <= 0) return null
        val thirdLen = total / 3
        val firstLen = (total - thirdLen) / 2
        val secondLen = total - thirdLen - firstLen
        var pos = 0
        val first = body.substring(pos, pos + firstLen); pos += firstLen
        val marker = body.substring(pos, pos + 2); pos += 2
        val second = body.substring(pos, pos + secondLen); pos += secondLen
        val sentinel = body.substring(pos, pos + 3); pos += 3
        val third = body.substring(pos)
        if (marker != "kD" || sentinel != "W4s" || third.length != thirdLen) return null
        val mixed = third + first + second
        val restored = StringBuilder()
        var i = 0
        while (i < mixed.length) {
            var chunk = mixed.substring(i, minOf(i + 7, mixed.length))
            if ((i / 7) % 2 == 1) chunk = chunk.reversed()
            restored.append(chunk)
            i += 7
        }
        val translated = StringBuilder()
        for (ch in restored) {
            val idx = srcAlphabet.indexOf(ch)
            if (idx < 0) return null
            translated.append(dstAlphabet[idx])
        }
        val s = translated.toString()
        val padded = s + "=".repeat((4 - s.length % 4) % 4)
        val bytes = Base64.decode(padded, Base64.URL_SAFE)
        return JSONArray(String(bytes, Charsets.UTF_8))
    } catch (e: Exception) { return null }
}

private fun absUrl(base: String, u0: String?): String {
    var u = u0?.trim() ?: return ""
    if (u.isEmpty()) return ""
    if (u.startsWith("//")) return "https:$u"
    if (u.startsWith("http")) return u
    try {
        if (u.startsWith("/")) {
            val b = java.net.URL(base)
            return b.protocol + "://" + b.host + u
        }
        return java.net.URL(java.net.URL(base), u).toString()
    } catch (e: Exception) { return u }
}

/** 按 "css@attr" 从元素中取值 */
private fun pick(scope: Element?, rule: String?): String {
    if (scope == null || rule == null) return ""
    val r = trimRule(rule)
    if (r.isEmpty()) return ""
    for (alt in r.split("||")) {
        val a = alt.trim()
        if (a.isEmpty()) continue
        val parts = a.split("@")
        var attr = "text"
        var end = parts.size
        if (end > 1 && isAttr(parts[end - 1])) { attr = parts[end - 1].trim().lowercase(); end-- }
        val css = StringBuilder()
        for (i in 0 until end) {
            val p = cleanCss(parts[i])
            if (p.isNotEmpty()) { if (css.isNotEmpty()) css.append(' '); css.append(p) }
        }
        if (css.isEmpty()) continue
        val els: Elements
        try { els = scope.select(css.toString()) } catch (e: Exception) { continue }
        if (els.isEmpty()) continue
        val el = els.first() ?: continue
        val v: String = if (attr == "text") el.text().trim()
            else if (attr == "html") el.html().trim()
            else if (attr == "bgurl") {
                val m = Regex("url\\(['\"]?([^'\")]+)['\"]?\\)").find(el.attr("style"))
                m?.groupValues?.getOrNull(1)?.trim() ?: ""
            }
            else el.attr(attr).trim()
        if (v.isNotEmpty()) return v
    }
    return ""
}

private fun firstImg(el: Element?): String {
    if (el == null) return ""
    for (a in arrayOf("src", "data-src", "data-original", "data-echo")) {
        val v = el.attr(a)
        if (v.isNotEmpty()) return v.trim()
    }
    return ""
}

private fun readAllBytes(f: File): ByteArray {
    val ins = FileInputStream(f)
    val bo = ByteArrayOutputStream()
    val buf = ByteArray(16384)
    var n: Int
    while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
    ins.close()
    return bo.toByteArray()
}

/** 自定义图源：规则解析 + legado 书源导入（Kotlin 重构） */
class Sources(dataDir: File) {
    private val file = File(dataDir, "sources.json")
    private val orderFile = File(dataDir, "source-order.json")

    /** 用户设定的源顺序（可包含内置源名） */
    fun order(): JSONArray {
        try {
            if (!orderFile.exists()) return JSONArray()
            val t = String(readAllBytes(orderFile), Charsets.UTF_8).trim()
            if (t.isEmpty()) return JSONArray()
            return JSONArray(t)
        } catch (e: Exception) { return JSONArray() }
    }

    fun setOrder(names: JSONArray) {
        try {
            val fo = FileOutputStream(orderFile)
            fo.write(names.toString().toByteArray(Charsets.UTF_8))
            fo.close()
        } catch (e: Exception) { }
    }

    fun list(): JSONArray {
        try {
            if (!file.exists()) return JSONArray()
            val s = String(readAllBytes(file), Charsets.UTF_8)
            if (s.trim().isEmpty()) return JSONArray()
            return JSONArray(s)
        } catch (e: Exception) { return JSONArray() }
    }

    private fun save(arr: JSONArray) {
        try {
            val fo = FileOutputStream(file)
            fo.write(arr.toString(2).toByteArray(Charsets.UTF_8))
            fo.close()
        } catch (e: Exception) { }
    }

    fun find(name: String): JSONObject? {
        val arr = list()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null && name == o.optString("name")) return o
        }
        return null
    }

    fun upsert(src: JSONObject) {
        val arr = list()
        val out = JSONArray()
        var found = false
        val name = src.optString("name")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null && name == o.optString("name")) { out.put(src); found = true }
            else out.put(o)
        }
        if (!found) out.put(src)
        save(out)
    }

    fun remove(name: String): Boolean {
        val arr = list()
        val out = JSONArray()
        var found = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null && name == o.optString("name")) { found = true; continue }
            out.put(o)
        }
        save(out)
        return found
    }

    fun importText(text: String): JSONArray {
        val result = JSONArray()
        try {
            val t = text.trim()
            val arr = if (t.startsWith("[")) JSONArray(t) else JSONArray("[$t]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val conv = convert(o) ?: continue
                // 与内置源同名的跳过，避免列表里出现两条一样的
                if (Bzmanga.SOURCE == conv.optString("name")) continue
                upsert(conv)
                result.put(conv.optString("name"))
            }
        } catch (e: Exception) { }
        return result
    }

    /** 把 legado 书源或简化格式转成内部格式 */
    fun convert(o: JSONObject): JSONObject? {
        try {
            if (o.has("searchUrl") || o.has("searchKey")) return o
            val name = o.optString("bookSourceName", "")
            val base = o.optString("bookSourceUrl", "")
            if (name.isEmpty() || base.isEmpty()) return null
            val c = JSONObject()
            c.put("name", name)
            c.put("base", base)
            c.put("ua", o.optString("httpUserAgent", ""))
            var sUrl = o.optString("ruleSearchUrl", "")
            if (sUrl.contains("searchKey")) sUrl = sUrl.replace("searchKey", "{key}")
            else if (sUrl.isEmpty()) sUrl = "$base/search?q={key}"
            c.put("searchUrl", sUrl)
            c.put("list", cssOnly(o.optString("ruleSearchList", "")))
            c.put("nameSel", trimRule(o.optString("ruleSearchName", "")))
            c.put("authorSel", trimRule(o.optString("ruleSearchAuthor", "")))
            c.put("kindSel", trimRule(o.optString("ruleSearchKind", "")))
            c.put("coverSel", trimRule(o.optString("ruleSearchCoverUrl", "")))
            c.put("linkSel", trimRule(o.optString("ruleSearchNoteUrl", "")))
            c.put("bookName", trimRule(o.optString("ruleBookName", "")))
            c.put("detailAuthor", trimRule(o.optString("ruleBookAuthor", "")))
            c.put("detailKind", trimRule(o.optString("ruleBookKind", "")))
            c.put("detailCover", trimRule(o.optString("ruleCoverUrl", "")))
            c.put("intro", trimRule(o.optString("ruleIntroduce", "")))
            c.put("tocList", cssOnly(o.optString("ruleChapterList", "")))
            c.put("tocName", trimRule(o.optString("ruleChapterName", "")))
            c.put("tocUrl", trimRule(o.optString("ruleContentUrl", "")))
            val ci = splitContent(o.optString("ruleBookContent", ""))
            c.put("contentList", ci[0])
            c.put("contentImg", ci[1])
            c.put("ref", if (base.endsWith("/")) base else "$base/")
            c.put("builtin", false)
            return c
        } catch (e: Exception) { return null }
    }

    // ---------- 通用源操作 ----------
    @Throws(Exception::class)
    fun search(src: JSONObject, key: String): JSONArray {
        if (src.optString("mode") == "hanabi") return hanabiSearch(src, key)
        if (src.optString("mode") == "gmh") return gmhSearch(src, key)
        var sUrl = src.optString("searchUrl", "")
        if (sUrl.isEmpty()) sUrl = src.optString("base", "") + "/search?q={key}"
        val url = sUrl.replace("{key}", URLEncoder.encode(key, "UTF-8"))
        val d = fetch(url, src.optString("ua", ""), src.optString("ref", ""))
        val arr = JSONArray()
        val listCss = src.optString("list", "")
        if (listCss.isEmpty()) return arr
        val items: Elements
        try { items = d.select(listCss) } catch (e: Exception) { return arr }
        val base = url
        val seen = HashSet<String>()
        for (el in items) {
            val nm = pick(el, src.optString("nameSel", ""))
            var href = pick(el, src.optString("linkSel", "a@href"))
            if (href.isEmpty()) {
                if (el.tagName().equals("a", true) && el.hasAttr("href")) {
                    href = el.attr("href")
                } else {
                    val a = el.selectFirst("a[href]")
                    if (a != null) href = a.attr("href")
                }
            }
            href = absUrl(base, href)
            if (nm.isEmpty() || href.isEmpty() || !seen.add(href)) continue
            var cover = pick(el, src.optString("coverSel", ""))
            if (cover.isEmpty()) cover = firstImg(el.selectFirst("amp-img, img"))
            val o = JSONObject()
            o.put("name", nm)
            o.put("author", pick(el, src.optString("authorSel", "")))
            o.put("kind", pick(el, src.optString("kindSel", "")))
            o.put("cover", absUrl(base, cover))
            o.put("url", href)
            o.put("source", src.optString("name"))
            o.put("ref", src.optString("ref", src.optString("base", "")))
            arr.put(o)
        }
        return arr
    }

    @Throws(Exception::class)
    fun detail(src: JSONObject, url: String): JSONObject {
        if (src.optString("mode") == "hanabi") return hanabiDetail(src, url)
        if (src.optString("mode") == "gmh") return gmhDetail(src, url)
        val d = fetch(url, src.optString("ua", ""), src.optString("ref", ""))
        val o = JSONObject()
        var name = pick(d, src.optString("bookName", "h1@text"))
        if (name.isEmpty()) name = pick(d, "h1@text")
        if (name.isEmpty()) name = d.title()
        var cover = pick(d, src.optString("detailCover", ""))
        if (cover.isEmpty()) cover = firstImg(d.selectFirst(".comics-detail amp-img, .comics-detail img, .cover amp-img, .cover img, amp-img, img"))
        o.put("name", name)
        o.put("author", pick(d, src.optString("detailAuthor", "")))
        o.put("kind", pick(d, src.optString("detailKind", "")))
        o.put("cover", absUrl(url, cover))
        o.put("intro", pick(d, src.optString("intro", "")))
        o.put("url", url)
        o.put("source", src.optString("name"))
        o.put("ref", src.optString("ref", src.optString("base", "")))
        return o
    }

    @Throws(Exception::class)
    fun toc(src: JSONObject, url: String): JSONArray {
        if (src.optString("mode") == "hanabi") return hanabiToc(src, url)
        if (src.optString("mode") == "gmh") return gmhToc(src, url)
        val postTpl = src.optString("tocPost", "")
        if (postTpl.isNotEmpty()) {
            try {
                val rid = Regex(src.optString("tocIdRegex", "")).find(url)?.groupValues?.getOrNull(1) ?: ""
                if (rid.isNotEmpty()) {
                    val body = postJson(
                        postTpl.replace("{id}", rid),
                        src.optString("ua", ""),
                        src.optString("ref", src.optString("base", ""))
                    )
                    val list = optJsonPath(JSONObject(body), src.optString("tocJsonPath", "data.chapters")) as? JSONArray
                    if (list != null) {
                        val arr = JSONArray()
                        val seen = HashSet<String>()
                        val idField = src.optString("tocJsonId", "id")
                        val nameField = src.optString("tocJsonName", "chapterName")
                        val urlTpl = src.optString("tocJsonUrl", "")
                        for (i in 0 until list.length()) {
                            val o = list.optJSONObject(i) ?: continue
                            val idv = o.optString(idField, "")
                            var nm = o.optString(nameField, "").trim()
                            var href = urlTpl.replace("{cid}", rid).replace("{id}", idv)
                            href = absUrl(url, href)
                            if (href.isEmpty() || !seen.add(href)) continue
                            if (nm.isEmpty()) nm = "第${arr.length() + 1}话"
                            val c = JSONObject()
                            c.put("name", nm)
                            c.put("url", href)
                            c.put("i", arr.length())
                            c.put("ord", i)  // 源站 API 原始顺序即发布顺序
                            arr.put(c)
                        }
                        if (arr.length() > 0) return arr
                    }
                }
            } catch (e: Exception) { }
        }
        val d = fetch(url, src.optString("ua", ""), src.optString("ref", ""))
        val arr = JSONArray()
        var listCss = src.optString("tocList", "")
        if (listCss.isEmpty()) listCss = "a[href]"
        val asEls: Elements
        try { asEls = d.select(listCss) } catch (e: Exception) { return arr }
        val seen = HashSet<String>()
        val from = src.optString("tocUrlFrom", "")
        val fromRe = if (from.isNotEmpty()) {
            try { Regex(from) } catch (e: Exception) { null }
        } else null
        val to = src.optString("tocUrlTo", "")
        for (a in asEls) {
            var href = pick(a, src.optString("tocUrl", "a@href"))
            if (href.isEmpty()) href = a.attr("href")
            // 先保存源站章节顺序号（chapter_slot 等），再做 URL 改写
            val ord = AppUtils.urlOrder(href)
            if (fromRe != null) {
                try { href = fromRe.replace(href, to) } catch (e: Exception) { }
            }
            href = absUrl(url, href)
            if (href.isEmpty() || !seen.add(href)) continue
            var nm = pick(a, src.optString("tocName", ""))
            if (nm.isEmpty()) nm = a.text().trim()
            if (nm.isEmpty()) nm = "第${arr.length() + 1}话"
            val o = JSONObject()
            o.put("name", nm)
            o.put("url", href)
            o.put("i", arr.length())
            if (ord >= 0) o.put("ord", ord)
            arr.put(o)
        }
        return arr
    }

    @Throws(Exception::class)
    fun content(src: JSONObject, url: String): JSONObject {
        if (src.optString("mode") == "hanabi") return hanabiContent(src, url)
        if (src.optString("mode") == "gmh") return gmhContent(src, url)
        val d = fetch(url, src.optString("ua", ""), src.optString("ref", ""))
        val listCss = src.optString("contentList", "img")
        val attr = src.optString("contentImg", "src")
        val arr = JSONArray()
        val seen = HashSet<String>()
        val els: Elements = try { d.select(listCss) } catch (e: Exception) { d.select("img") }
        for (e in els) {
            var v = e.attr(attr)
            if (v.trim().isEmpty()) v = firstImg(e)
            if (v.trim().isEmpty()) continue
            val u = AppUtils.fixImageUrl(absUrl(url, v.trim()))
            if (!seen.add(u)) continue
            arr.put(u)
        }
        if (arr.length() == 0) {
            for (e in d.select("img")) {
                val v = firstImg(e)
                if (v.isEmpty()) continue
                val u = AppUtils.fixImageUrl(absUrl(url, v))
                if (seen.add(u)) arr.put(u)
            }
        }
        val o = JSONObject()
        o.put("images", arr)
        o.put("ref", src.optString("ref", src.optString("base", "")))
        return o
    }
}
