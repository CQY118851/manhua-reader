package com.dsh.manhua

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 打开书籍与章节（Kotlin 重构）：漫画详情 / 小说详情 / 漫画章节 / 小说章节 */
object OpenLogic {

    @JvmStatic
    fun openDetail(a: MainActivity, item: JSONObject) {
        val src = item.optString("source", Bzmanga.SOURCE)
        val url = item.optString("url")
        a.showPage(UiKit.indicator(a, "打开中…"))
        a.pool.execute {
            var d: JSONObject? = null
            var chapters: JSONArray? = null
            val cached = a.store.loadBook(url)
            val hasCache = cached.optJSONObject("detail") != null
            if (hasCache) {
                d = cached.optJSONObject("detail")
                chapters = AppUtils.sortChapters(cached.optJSONArray("chapters"))
                val cd = d!!
                val cc = chapters
                val hurl = url
                // 有本地缓存：立刻展示，不用等网络
                a.ui.post {
                    a.loader.bookKey = Store.bookHash(hurl)
                    a.showDetail(cd, cc ?: JSONArray(), src, hurl)
                }
            }
            try {
                var nd: JSONObject? = null
                var nch: JSONArray? = null
                if (Bzmanga.SOURCE == src) {
                    nd = Bzmanga.detail(url)
                    if (nd != null) nch = Bzmanga.toc(url)
                } else {
                    val sc = a.store.sources.find(src)
                    nd = if (sc == null) null else a.store.sources.detail(sc, url)
                    if (nd != null && sc != null) nch = a.store.sources.toc(sc, url)
                }
                if (nd != null) {
                    d = nd
                    if (nch != null) chapters = AppUtils.sortChapters(nch)
                    a.store.saveBook(url, src, d, chapters)
                }
            } catch (e: Exception) { }
            if (hasCache) return@execute // 已经渲染缓存，网络结果只用于更新本地数据
            val fd = d
            val fc = chapters
            val hurl = url
            a.ui.post {
                if (fd == null) { a.toast("打不开这本书"); a.showShelf(null); return@post }
                a.loader.bookKey = Store.bookHash(hurl)
                a.showDetail(fd, fc ?: JSONArray(), src, hurl)
            }
        }
    }

    @JvmStatic
    fun openNovel(a: MainActivity, item: JSONObject) {
        val sid = item.optString("sid", "sq")
        val url = item.optString("url", "")
        val seed = item
        a.showPage(UiKit.indicator(a, "打开中…"))
        a.pool.execute {
            // 先看本地目录缓存：下载过的书离线也能打开
            val cachedToc = AppUtils.loadNovelToc(a, url)
            if (cachedToc != null && cachedToc.length() > 0) {
                try {
                    val info2 = JSONObject(seed.toString())
                    info2.put("url", url)
                    info2.put("sid", sid)
                    info2.put("chapterCount", cachedToc.length())
                    val fi0 = info2
                    val fc0 = cachedToc
                    a.ui.post { a.showNovelDetail(fi0, fc0) }
                    // 后台再尝试刷新目录（有网时更新）
                    try {
                        val fresh = Novels.toc(sid, url)
                        if (fresh != null && fresh.length() > 0) {
                            AppUtils.saveNovelToc(a, url, fresh)
                            if (fresh.length() != cachedToc.length()) {
                                val ffr = fresh
                                a.ui.post {
                                    if (a.curNovelBook != null && url == a.curNovelBook!!.optString("url", "")) {
                                        a.showNovelDetail(seed, ffr)
                                    }
                                }
                            }
                        }
                    } catch (ex: Exception) { }
                    return@execute
                } catch (ex2: Exception) { }
            }
            try {
                val info = Novels.info(sid, url)
                val ch = Novels.toc(sid, url)
                if (info.optString("cover", "").isEmpty()) info.put("cover", seed.optString("cover", ""))
                if (info.optString("author", "").isEmpty()) info.put("author", seed.optString("author", ""))
                info.put("url", url)
                info.put("sid", sid)
                info.put("chapterCount", ch.length())
                AppUtils.saveNovelToc(a, url, ch)
                val fi = info
                val fc = ch
                a.ui.post { a.showNovelDetail(fi, fc) }
            } catch (e: Exception) {
                a.ui.post {
                    a.toast("打开失败：" + (e.message ?: "网络错误"))
                    a.showNovelShelf(null)
                }
            }
        }
    }

    @JvmStatic
    fun openChapter(a: MainActivity, idx: Int) {
        val chs = a.currentChapters
        if (chs == null || idx < 0 || idx >= chs.length()) return
        val c = chs.optJSONObject(idx) ?: return
        val chUrl = c.optString("url", "")
        val name = c.optString("name", "第${idx + 1}话")
        a.currentChIdx = idx
        a.cleanImageRefs = null
        a.readerMode = true
        a.saveProgress(c)
        try {
            val rc = a.store.conf()
            val cb0 = a.currentBook
            val rk = "comicRead_" + Store.bookHash(cb0?.optString("url", "") ?: "")
            val rv = rc.optString(rk, "")
            val id = idx.toString()
            if (!("," + rv + ",").contains(",$id,")) {
                rc.put(rk, if (rv.isEmpty()) id else "$rv,$id")
                a.store.saveConf(rc)
            }
        } catch (e: Exception) { }
        a.showPage(UiKit.indicator(a, "加载 $name…"))
        val cb1 = a.currentBook
        val bookUrl = cb1?.optString("url") ?: ""
        a.pool.execute {
            val local = JSONArray()
            val dir = AppUtils.offlineChapterDir(a, bookUrl, chUrl)
            val files = dir.listFiles()
            if (files != null && files.size > 0) {
                val pics = ArrayList<File>()
                for (f in files) {
                    val n = f.name
                    if (n.endsWith(".jpg") || n.endsWith(".png") || n.endsWith(".webp")) pics.add(f)
                }
                pics.sortWith(Comparator { x, y -> Integer.compare(AppUtils.num(x.name), AppUtils.num(y.name)) })
                for (f in pics) local.put("file://" + f.absolutePath)
            }
            if (local.length() > 0) {
                val fl = local
                val auto = MultiSourceClean.autoAlignEnabled(a)
                val cleanKey = Store.bookHash(chUrl)
                val record = CleanStore.load(a, bookUrl, cleanKey)
                if (record != null) {
                    val cleanImages = record.optJSONArray("images")
                    if (cleanImages != null && cleanImages.length() > 0) {
                        val refs = record.optJSONObject("refs")
                        a.ui.post {
                            a.cleanImageRefs = refs
                            a.showReader(name + "（净版）", cleanImages)
                        }
                        return@execute
                    }
                }
                if (auto) {
                    a.ui.post { MultiSourceClean.autoStartCached(a, fl, cleanKey) }
                    return@execute
                }
                a.ui.post { a.showReader(name + "（离线）", fl) }
                return@execute
            }
            // 在线章节如果之前做过「去广告/模型净版」，优先显示保存的净版页面。
            val cleanRecOnline = CleanStore.load(a, bookUrl, Store.bookHash(chUrl))
            if (cleanRecOnline != null) {
                val cleanImages = cleanRecOnline.optJSONArray("images")
                if (cleanImages != null && cleanImages.length() > 0) {
                    val refs = cleanRecOnline.optJSONObject("refs")
                    a.ui.post {
                        a.cleanImageRefs = refs
                        a.showReader(name + "（净版）", cleanImages)
                    }
                    return@execute
                }
            }
            var images: JSONArray? = JSONArray()
            try {
                if (Bzmanga.SOURCE == a.currentSource) {
                    val r = Bzmanga.content(chUrl)
                    images = r.optJSONArray("images")
                } else {
                    val sc = a.store.sources.find(a.currentSource)
                    if (sc != null) {
                        val r = a.store.sources.content(sc, chUrl)
                        images = r.optJSONArray("images")
                    }
                }
            } catch (e: Exception) { }
            val fi = images ?: JSONArray()
            a.ui.post { a.showReader(name, fi) }
        }
    }

    @JvmStatic
    fun openNovelChapter(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int) {
        if (idx < 0 || idx >= chapters.length()) { a.toast("没有更多章节了"); return }
        val c = chapters.optJSONObject(idx) ?: return
        val curl = c.optString("url", "")
        val cname = c.optString("name", "")
        val sid = book.optString("sid", "sq")
        a.showPage(UiKit.indicator(a, "加载正文…"))
        a.pool.execute {
            try {
                var text: String? = null
                val off = AppUtils.novelOfflineFile(a, book.optString("url", ""), curl)
                if (off.isFile && off.length() > 20) {
                    text = AppUtils.readFileUtf8(off)
                    val nl = text.indexOf('\n')
                    if (nl > 0) text = text.substring(nl + 1).trim()
                }
                if (text == null || text.trim().isEmpty()) text = Novels.content(sid, curl)
                if (text == null || text.trim().isEmpty()) throw Exception("正文是空的")
                val ftext = text
                a.ui.post { a.showNovelReader(book, chapters, idx, cname, ftext) }
            } catch (e: Exception) {
                a.ui.post {
                    a.toast("加载失败：" + (e.message ?: "网络错误"))
                    a.showNovelDetail(book, chapters)
                }
            }
        }
    }
}
