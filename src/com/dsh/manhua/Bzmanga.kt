package com.dsh.manhua

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.util.regex.Pattern

/** 包子漫画解析（cn.bzmanga.com）（Kotlin 重构） */
object Bzmanga {
    const val BASE = "https://cn.bzmanga.com"
    const val UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
    const val SOURCE = "◯ 包子漫画"
    const val REF = "https://cn.bzmanga.com/"

    @JvmStatic
    @Throws(Exception::class)
    fun get(url: String): Document =
        Jsoup.connect(url).userAgent(UA).timeout(8000)
            .referrer(REF).ignoreHttpErrors(true).ignoreContentType(true)
            .maxBodySize(0).get()

    @JvmStatic
    fun text(e: Element?): String = e?.text()?.trim() ?: ""

    @JvmStatic
    fun abs(u0: String?): String {
        var u = u0?.trim() ?: return ""
        if (u.isEmpty()) return ""
        if (u.startsWith("//")) return "https:$u"
        if (u.startsWith("http")) return u
        if (u.startsWith("/")) return BASE + u
        return "$BASE/$u"
    }

    @JvmStatic
    fun imgSrc(img: Element?): String {
        if (img == null) return ""
        var s = img.attr("src")
        if (s.isEmpty()) s = img.attr("data-src")
        return abs(s)
    }

    @JvmStatic
    @Throws(Exception::class)
    fun search(key: String?): JSONArray {
        val url = BASE + "/search?q=" + URLEncoder.encode(key ?: "", "UTF-8")
        val d = get(url)
        val arr = JSONArray()
        for (e in d.select(".comics-card")) {
            val a = e.selectFirst("a") ?: continue
            val href = abs(a.attr("href"))
            if (href.isEmpty() || href == BASE || href == "$BASE/") continue
            var name = text(e.selectFirst("h3"))
            if (name.isEmpty()) name = text(e.selectFirst("h2"))
            if (name.isEmpty()) continue
            val o = JSONObject()
            o.put("name", name)
            o.put("author", text(e.selectFirst("small")))
            o.put("kind", text(e.selectFirst("span")))
            o.put("cover", imgSrc(e.selectFirst("amp-img, img")))
            o.put("url", href)
            o.put("source", SOURCE)
            o.put("ref", REF)
            arr.put(o)
        }
        return arr
    }

    @JvmStatic
    @Throws(Exception::class)
    fun detail(url: String): JSONObject {
        val d = get(url)
        val o = JSONObject()
        var name = text(d.selectFirst("h1"))
        if (name.isEmpty()) {
            val t = d.title()
            var i = t.indexOf('-')
            if (i < 0) i = t.indexOf('|')
            if (i < 0) i = t.indexOf('_')
            name = (if (i > 0) t.substring(0, i) else t).trim()
        }
        val kind = StringBuilder()
        for (s in d.select(".tag-list span")) {
            val k = s.text().trim()
            if (k.isEmpty()) continue
            if (kind.isNotEmpty()) kind.append(" / ")
            kind.append(k)
        }
        var cover = ""
        var img = d.selectFirst(".comics-detail amp-img, .comics-detail img")
        if (img == null) img = d.selectFirst("amp-img, img")
        if (img != null) cover = imgSrc(img)
        o.put("name", name)
        o.put("author", text(d.selectFirst(".comics-detail__author")))
        o.put("kind", kind.toString())
        o.put("cover", cover)
        o.put("url", url)
        o.put("source", SOURCE)
        o.put("ref", REF)
        // 最近更新时间：(2026年11月30日 更新)
        var ud = ""
        val body = d.body()?.html() ?: ""
        val mu = Pattern.compile("\\((\\d{4})年(\\d{1,2})月(\\d{1,2})日\\s*更新\\)").matcher(body)
        if (mu.find()) {
            val mm = Integer.parseInt(mu.group(2))
            val dd = Integer.parseInt(mu.group(3))
            ud = mu.group(1) + "-" + (if (mm < 10) "0$mm" else "" + mm) + "-" + (if (dd < 10) "0$dd" else "" + dd)
        }
        o.put("updateDate", ud)
        o.put("intro", "")
        return o
    }

    @JvmStatic
    @Throws(Exception::class)
    fun toc(url: String): JSONArray {
        val d = get(url)
        val arr = JSONArray()
        val seen = HashSet<String>()
        var asEls = d.select(".l-box .comics-chapters a")
        if (asEls.isEmpty()) asEls = d.select(".comics-chapters a")
        for (a in asEls) {
            val href = abs(a.attr("href"))
            if (href.isEmpty() || !seen.add(href)) continue
            var name = a.text().trim()
            if (name.isEmpty()) name = "第${arr.length() + 1}话"
            val o = JSONObject()
            o.put("name", name)
            o.put("url", href)
            o.put("i", arr.length())
            val ord = AppUtils.urlOrder(href)
            if (ord >= 0) o.put("ord", ord)
            arr.put(o)
        }
        return arr
    }

    @JvmStatic
    @Throws(Exception::class)
    fun content(chapterUrl: String): JSONObject {
        val d = get(chapterUrl)
        val imgs = ArrayList<String>()
        val scope = d.select(".comic-contain amp-img, .comic-contain img, #chapter-content amp-img, #chapter-content img")
        if (scope.size >= 3) {
            for (e in scope) {
                val s = imgSrc(e)
                if (s.isNotEmpty()) imgs.add(s)
            }
        } else {
            for (e in d.select("amp-img")) {
                var s = e.attr("data-src")
                if (s.isEmpty()) s = e.attr("src")
                if (s.isNotEmpty()) imgs.add(abs(s))
            }
        }
        val arr = JSONArray()
        val dedup = Pattern.compile("^(https?://[^/]+)(https?://.+)$")
        val seen = HashSet<String>()
        for (u in imgs) {
            var s = AppUtils.fixImageUrl(u.trim())
            if (s.isEmpty()) continue
            val m = dedup.matcher(s)
            if (m.matches()) s = m.group(2)!!
            if (!seen.add(s)) continue
            arr.put(s)
        }
        val o = JSONObject()
        o.put("images", arr)
        o.put("ref", REF)
        return o
    }
}
