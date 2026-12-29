package com.dsh.manhua

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 多源净版：
 * - 同一章在其他源的页面哈希对齐，按页做多数决，保留/选中更干净的一页；
 * - 低强度在线可用，中/高强度需要本章完全离线缓存；
 * - 计算强度只影响候选源数量和图像特征分辨率，不改变阅读器本身。
 */
object MultiSourceClean {
    private const val TAG = "MS_CLEAN"
    private const val LOW = 0
    private const val MEDIUM = 1
    private const val HIGH = 2
    private const val MAX_ALT_LOW = 2
    private const val MAX_ALT_MEDIUM = 3
    private const val MAX_ALT_HIGH = 4
    private const val FEATURE_LOW = 16
    private const val FEATURE_MEDIUM = 28
    private const val FEATURE_HIGH = 40
    private const val HASH_LOW = 14
    private const val HASH_MEDIUM = 12
    private const val HASH_HIGH = 10
    private const val TITLE_THRESHOLD = 0.70
    private const val CONF_STRENGTH = "msStrength"
    private const val CONF_AUTO_ALIGN = "autoAlign"
    private const val VLM_COMPARE_PROMPT =
        "左边A、右边B是同一页漫画的两个版本。请优先比较哪一张图上的第三方广告、二维码、网站或汉化组水印更少；若广告/水印多少相近，再比较哪一张更清晰、分辨率更高、压缩模糊更少。官方平台标识不算广告。只回答一个字母：A、B 或 SAME。"
    private const val VLM_AD_PROMPT =
        "左边A、右边B是同一页漫画的两个来源版本。请优先比较哪一张图上的第三方广告、二维码、网站或汉化组水印更少；若广告/水印相近，再比较哪一张更清晰、分辨率更高、压缩模糊更少。官方平台标识不算广告。只回答一个字母：A、B 或 SAME。"
    private const val VLM_MAX_TOKENS = 256
    private const val TOC_CACHE_MS = 30 * 60 * 1000L
    private const val CONF_BATCH_WORKERS = "alignBatchWorkers"
    private const val CONF_ALIGN_THREADS = "alignThreads"
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val signatureSemaphore = java.util.concurrent.Semaphore(64, true)
    private class CachedToc(val toc: JSONArray, val ts: Long)
    private val tocCache = java.util.concurrent.ConcurrentHashMap<String, CachedToc>()

    private val TRAD = mapOf(
        '藍' to '蓝', '蓮' to '莲', '當' to '当', '醬' to '酱', '歐' to '欧', '別' to '别',
        '話' to '话', '國' to '国', '動' to '动', '學' to '学', '園' to '园', '團' to '团',
        '愛' to '爱', '戀' to '恋', '風' to '风', '龍' to '龙', '這' to '这', '個' to '个',
        '為' to '为', '會' to '会', '後' to '后', '裡' to '里', '麼' to '么', '嗎' to '吗',
        '兒' to '儿', '頭' to '头', '見' to '见', '開' to '开', '關' to '关', '門' to '门',
        '畫' to '画', '連' to '连', '載' to '载', '終' to '终', '結' to '结', '單' to '单',
        '雙' to '双', '飛' to '飞', '機' to '机', '戰' to '战', '鬥' to '斗', '傳' to '传',
        '說' to '说', '記' to '记', '憶' to '忆', '點' to '点', '擊' to '击', '數' to '数',
        '與' to '与', '體' to '体', '變' to '变', '時' to '时', '間' to '间', '長' to '长',
        '無' to '无', '惡' to '恶', '氣' to '气', '於' to '于', '麼' to '么', '歷' to '历',
        '險' to '险', '剛' to '刚', '強' to '强', '從' to '从', '殺' to '杀', '機' to '机',
        '歸' to '归', '來' to '来', '歲' to '岁', '聖' to '圣', '誕' to '诞', '節' to '节',
        '臉' to '脸', '紅' to '红', '淚' to '泪', '鐘' to '钟', '嗎' to '吗', '裡' to '里'
    )

    private class Part(
        val source: String,
        val ref: String,
        val urls: List<String>,
        val priority: Int,
        val current: Boolean
    ) {
        var quality: Double = 0.0
    }

    private class AltTarget(
        val source: String,
        val chapterUrl: String,
        val priority: Int
    )

    private class BatchItem(
        val prepared: PreparedCached,
        val images: JSONArray
    )

    private class Sig(
        val src: Int,
        val page: Int,
        val url: String,
        val ref: String,
        val hash: Long,
        val gray: IntArray,
        val w: Int,
        val h: Int
    )

    private class CleanResult(
        val changed: Boolean,
        val images: JSONArray,
        val refs: JSONObject,
        val summary: String,
        val review: JSONArray,
        val modelReviewed: Boolean = false,
        val modelSummary: String = ""
    )

    private class PreparedCached(
        val bookUrl: String,
        val chUrl: String,
        val chName: String,
        val key: String
    )

    private class PageChoice(
        val page: Int,
        val ambiguous: Boolean,
        val alt: Sig?,
        val pick: Int,
        val sampleAlt: Sig?
    )

    @JvmStatic
    fun openDialog(a: MainActivity) {
        val book = a.currentBook
        if (book == null) { a.toast("还没有打开书"); return }
        val idx = a.currentChIdx
        val chs = a.currentChapters
        if (idx < 0 || idx >= chs.length()) { a.toast("请先打开一章"); return }
        val ch = chs.optJSONObject(idx) ?: return
        val chUrl = ch.optString("url", "")
        val bookUrl = book.optString("url", "")
        if (chUrl.isEmpty() || bookUrl.isEmpty()) { a.toast("章节地址为空"); return }
        val cached = try { DownloadLogic.isChapterDone(a, bookUrl, chUrl) } catch (e: Exception) { false }
        val labels: Array<CharSequence>
        val levels: IntArray
        if (cached) {
            labels = arrayOf(
                "低强度 · 最多3源",
                "中强度 · 最多4源 · 全页逐页",
                "高强度 · 最多5源 · 全页精细"
            )
            levels = intArrayOf(LOW, MEDIUM, HIGH)
        } else {
            labels = arrayOf("低强度 · 在线（最多3源）")
            levels = intArrayOf(LOW)
        }
        val selected = intArrayOf(0)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 8f), UiKit.dp(a, 20f), 0)
        val hint = if (cached) {
            "本章已缓存：可在你方便时再选强度计算。\n中/高强度会下载备源全页并逐页比对，耗时较长。"
        } else {
            "在线阅读中：先用低强度在线比对。\n先在详情页「离线」缓存本章，之后可选中/高强度，并可自行选择时间再点这里计算。"
        }
        box.addView(UiKit.text(a, hint, 13.5f, Theme.text))
        val rg = RadioGroup(a)
        val ids = IntArray(labels.size) { 1000 + it }
        for (i in labels.indices) {
            val rb = RadioButton(a)
            rb.id = ids[i]
            rb.text = labels[i]
            rb.setTextSize(14.5f)
            rb.setTextColor(Theme.text)
            rb.setPadding(0, UiKit.dp(a, 4f), 0, UiKit.dp(a, 4f))
            rg.addView(rb)
        }
        rg.check(ids[0])
        rg.setOnCheckedChangeListener { _, id ->
            val idx = ids.indexOf(id)
            if (idx >= 0) selected[0] = idx
        }
        box.addView(rg)
        AlertDialog.Builder(a)
            .setTitle("多源净版")
            .setView(box)
            .setPositiveButton("开始计算") { _, _ -> start(a, levels[selected[0]]) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 默认强度；低强度最快，作为默认值 */
    @JvmStatic
    fun defaultLevel(a: MainActivity): Int {
        return try {
            when (a.store.conf().optInt(CONF_STRENGTH, LOW)) {
                MEDIUM -> MEDIUM
                HIGH -> HIGH
                else -> LOW
            }
        } catch (e: Exception) { LOW }
    }

    @JvmStatic
    fun defaultLevelName(a: MainActivity): String {
        return when (defaultLevel(a)) {
            MEDIUM -> "中强度"
            HIGH -> "高强度 · 最细"
            else -> "低强度 · 最快"
        }
    }

    /** 设置页：只改默认强度，不立刻开始当前章节的计算 */
    @JvmStatic
    fun chooseDefault(a: MainActivity) {
        val labels = arrayOf("低强度 · 最快", "中强度 · 更细", "高强度 · 最细")
        val cur = defaultLevel(a)
        val selected = intArrayOf(cur)
        AlertDialog.Builder(a)
            .setTitle("多源净版默认强度（缓存后生效）")
            .setSingleChoiceItems(labels, cur) { _, which -> selected[0] = which }
            .setPositiveButton("保存") { _, _ ->
                try {
                    val c = a.store.conf()
                    c.put(CONF_STRENGTH, selected[0])
                    a.store.saveConf(c)
                    a.toast("已保存默认强度")
                } catch (e: Exception) { a.toast("保存失败") }
                a.showSettings()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @JvmStatic
    fun autoAlignEnabled(a: MainActivity): Boolean {
        return try { a.store.conf().optBoolean(CONF_AUTO_ALIGN, false) } catch (e: Exception) { false }
    }

    @JvmStatic
    fun toggleAutoAlign(a: MainActivity) {
        try {
            val c = a.store.conf()
            val now = !autoAlignEnabled(a)
            c.put(CONF_AUTO_ALIGN, now)
            a.store.saveConf(c)
            a.toast(if (now) "已开启：打开未对齐的缓存章节会自动多源对齐" else "已关闭：打开缓存章节不再自动对齐")
        } catch (e: Exception) { a.toast("保存失败") }
        a.showSettings()
    }

    @JvmStatic
    fun batchWorkerCount(a: MainActivity): Int {
        val max = 16
        val def = 8
        return try { a.store.conf().optInt(CONF_BATCH_WORKERS, def).coerceIn(1, max) } catch (e: Exception) { def }
    }

    @JvmStatic
    fun chooseBatchWorkers(a: MainActivity) {
        val max = 16
        val cur = batchWorkerCount(a)
        val labels = Array(max) { i ->
            val n = i + 1
            "$n 章" + when {
                n == 1 -> "（最省）"
                n == max -> "（最多）"
                else -> ""
            }
        }
        val selected = intArrayOf(cur)
        AlertDialog.Builder(a)
            .setTitle("批量并行章节数")
            .setMessage("同时对齐多少章缓存。每章内部仍按 CPU 核心数多线程；调高更快，但更耗电、发热和内存。")
            .setSingleChoiceItems(labels, cur - 1) { _, which -> selected[0] = which + 1 }
            .setPositiveButton("保存") { _, _ ->
                try {
                    val c = a.store.conf()
                    c.put(CONF_BATCH_WORKERS, selected[0])
                    a.store.saveConf(c)
                    a.toast("已保存：同时 ${selected[0]} 章")
                } catch (e: Exception) { a.toast("保存失败") }
                a.showSettings()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @JvmStatic
    fun alignThreadCount(a: MainActivity): Int {
        return try { a.store.conf().optInt(CONF_ALIGN_THREADS, 16).coerceIn(1, 32) } catch (e: Exception) { 16 }
    }

    @JvmStatic
    fun chooseAlignThreads(a: MainActivity) {
        val max = 32
        val cur = alignThreadCount(a)
        val labels = Array(max) { i ->
            val n = i + 1
            "$n 线程" + when {
                n == 16 -> "（默认）"
                n == max -> "（最多）"
                else -> ""
            }
        }
        val selected = intArrayOf(cur)
        AlertDialog.Builder(a)
            .setTitle("每章对齐线程数")
            .setMessage("每章内部搜源、签名提取、序列对齐和逐页筛选使用的线程数；默认 16。提高会更吃网络、CPU 和内存。")
            .setSingleChoiceItems(labels, cur - 1) { _, which -> selected[0] = which + 1 }
            .setPositiveButton("保存") { _, _ ->
                try {
                    val c = a.store.conf()
                    c.put(CONF_ALIGN_THREADS, selected[0])
                    a.store.saveConf(c)
                    a.toast("已保存：每章 ${selected[0]} 线程")
                } catch (e: Exception) { a.toast("保存失败") }
                a.showSettings()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun cleanKey(url: String): String {
        return if (url.startsWith("offline://")) url.substringAfterLast('/') else Store.bookHash(url)
    }

    private fun showStoredClean(a: MainActivity, title: String, rec: JSONObject): Boolean {
        val imgs = rec.optJSONArray("images") ?: return false
        if (imgs.length() == 0) return false
        a.cleanImageRefs = rec.optJSONObject("refs")
        a.showReader(title, imgs)
        return true
    }

    /** 阅读器一键开始：不弹强度框；固定高强度立即运算，未缓存时由 compute 降为在线低强度。 */
    @JvmStatic
    fun directStart(a: MainActivity) {
        val book = a.currentBook
        if (book == null) { a.toast("还没有打开书"); return }
        val idx = a.currentChIdx
        val chs = a.currentChapters
        if (idx < 0 || idx >= chs.length()) { a.toast("请先打开一章"); return }
        val ch = chs.optJSONObject(idx)
        if (ch == null) return
        val chUrl = ch.optString("url", "")
        val bookUrl = book.optString("url", "")
        if (chUrl.isEmpty() || bookUrl.isEmpty()) { a.toast("章节地址为空"); return }
        val rec = CleanStore.load(a, bookUrl, cleanKey(chUrl))
        if (rec != null && showStoredClean(a, ch.optString("name", "第${idx + 1}话") + "（净版）", rec)) return
        // 阅读器「多源」只做对齐；已缓存章节会保存对齐结果，供模型按钮/自动启动复用。
        val cached = try { DownloadLogic.isChapterDone(a, bookUrl, chUrl) } catch (e: Exception) { false }
        start(a, HIGH, saveRecord = cached, cleanKey = cleanKey(chUrl))
    }

    /** 离线缓存页「多源对齐」：选择已缓存书籍和章节后开始。 */
    @JvmStatic
    fun openCachedPicker(a: MainActivity, allBooks: List<OfflineLibrary.Book>) {
        val books = allBooks.filter { b ->
            b.url.isNotEmpty() && b.name.isNotEmpty() && b.name != "未知书籍" && b.chapters.isNotEmpty()
        }
        if (books.isEmpty()) {
            a.toast("没有可处理的已缓存章节")
            return
        }
        val allPairs = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
        for (b in books) for (ch in b.chapters) allPairs.add(Pair(b, ch))
        val totalUnaligned = allPairs.count { !CleanStore.exists(a, it.first.url, it.second.dir.name) }
        val labels = Array(books.size + 1) { i ->
            if (i == 0) {
                "全选全部（${totalUnaligned} 话未对齐，已对齐跳过）"
            } else {
                val b = books[i - 1]
                val unaligned = b.chapters.count { !CleanStore.exists(a, b.url, it.dir.name) }
                b.name + "（${b.chapters.size} 话，未对齐 $unaligned）"
            }
        }
        AlertDialog.Builder(a)
            .setTitle("多源对齐 · 选择书籍")
            .setItems(labels) { _, which ->
                if (which == 0) startBatch(a, allPairs) else showCachedChapters(a, books[which - 1])
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showCachedChapters(a: MainActivity, book: OfflineLibrary.Book) {
        val chapters = book.chapters
        if (chapters.isEmpty()) {
            a.toast("这本书没有可用的缓存章节")
            return
        }
        val unaligned = chapters.count { !CleanStore.exists(a, book.url, it.dir.name) }
        val labels = Array(chapters.size + 1) { i ->
            if (i == 0) {
                "全选本书（${unaligned} 话未对齐，已对齐跳过）"
            } else {
                val ch = chapters[i - 1]
                ch.name + "（${ch.count} 页）" + if (CleanStore.exists(a, book.url, ch.dir.name)) " · 已对齐" else ""
            }
        }
        AlertDialog.Builder(a)
            .setTitle(book.name + " · 选择缓存章节")
            .setItems(labels) { _, which ->
                if (which == 0) {
                    val pairs = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
                    for (ch in chapters) pairs.add(Pair(book, ch))
                    startBatch(a, pairs)
                } else {
                    startCachedChapter(a, book, chapters[which - 1])
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun prepareCached(a: MainActivity, book: OfflineLibrary.Book, chapter: OfflineLibrary.Chapter): PreparedCached? {
        if (book.url.isEmpty() || book.name.isEmpty() || book.name == "未知书籍") {
            a.ui.post { a.toast("缓存缺少书籍信息，请重新打开这本书后再试") }
            return null
        }
        val images = JSONArray()
        val fs = chapter.dir.listFiles()
        if (fs != null) {
            val pics = fs.filter {
                it.isFile && (it.name.endsWith(".jpg") || it.name.endsWith(".jpeg") ||
                    it.name.endsWith(".png") || it.name.endsWith(".webp"))
            }.sortedWith(Comparator { x, y -> Integer.compare(AppUtils.num(x.name), AppUtils.num(y.name)) })
            for (p in pics) images.put("file://" + p.absolutePath)
        }
        if (images.length() == 0) {
            a.ui.post { a.toast("这一章的离线图片已不存在") }
            return null
        }
        var detail = book.detail
        if (detail.length() == 0) {
            detail = JSONObject()
            try {
                detail.put("url", book.url)
                detail.put("name", book.name)
                detail.put("cover", book.cover)
            } catch (e: Exception) { }
        }
        var toc = book.toc
        var chIdx = chapter.index
        if (chIdx < 0 || chIdx >= toc.length() || chapter.url.isEmpty()) {
            // 老缓存可能没有保存书籍目录；用离线 meta 名称造一个“当前章节”，
            // 多源匹配只依赖书名/章节名，当前页直接用离线图片。
            val synthetic = JSONObject()
            try {
                synthetic.put("url", "offline://" + book.hash + "/" + chapter.dir.name)
                synthetic.put("name", chapter.name)
            } catch (e: Exception) { }
            toc = JSONArray()
            toc.put(synthetic)
            chIdx = 0
        }
        val chUrl = toc.optJSONObject(chIdx)?.optString("url", "") ?: ""
        if (chUrl.isEmpty()) {
            a.ui.post { a.toast("这一章没有可用的章节信息") }
            return null
        }
        a.currentBook = detail
        a.currentChapters = toc
        a.currentBookUrl = book.url
        a.currentSource = book.source.ifEmpty { Bzmanga.SOURCE }
        a.currentChIdx = chIdx
        a.currentImages = images
        a.currentChName = chapter.name
        a.cleanImageRefs = null
        a.readerMode = true
        a.loader.bookKey = book.hash
        return PreparedCached(book.url, chUrl, chapter.name, chapter.dir.name)
    }

    private fun startCachedChapter(a: MainActivity, book: OfflineLibrary.Book, chapter: OfflineLibrary.Chapter) {
        val p = prepareCached(a, book, chapter) ?: return
        val rec = CleanStore.load(a, p.bookUrl, p.key)
        if (rec != null && showStoredClean(a, p.chName + "（净版）", rec)) return
        // 多源对齐按钮：只做对齐并保存结果；本地模型由独立按钮按需运行。
        start(a, HIGH, useModel = false, forceCached = true, cleanKey = p.key, saveRecord = true)
    }

    /** 从打开章节触发：当前上下文已经由 OpenLogic 建好，只补 currentImages。 */
    @JvmStatic
    fun autoStartCached(a: MainActivity, images: JSONArray, cleanKey: String) {
        a.currentImages = images
        a.cleanImageRefs = null
        start(a, HIGH, useModel = false, forceCached = true, cleanKey = cleanKey, saveRecord = true)
    }

    /** 全选：逐个对齐未对齐的缓存章节；已对齐的跳过；每章成功后写入 clean 记录。 */
    @JvmStatic
    fun startBatch(a: MainActivity, pairs: List<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>) {
        val todo = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
        var skipped = 0
        for (p in pairs) {
            if (CleanStore.exists(a, p.first.url, p.second.dir.name)) skipped++ else todo.add(p)
        }
        if (todo.isEmpty()) {
            a.toast("全部都对齐过了，无需再次对齐")
            return
        }
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐，请稍候")
            return
        }
        tocCache.clear()
        val indicator = UiKit.indicator(a, "批量并行对齐：准备中…")
        val label = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        Thread {
            var ok = 0
            var fail = 0
            var doneCount = 0
            val cores = alignThreadCount(a)
            val batchWorkers = batchWorkerCount(a)
            val groups = LinkedHashMap<String, ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>>()
            for (p in todo) {
                val k = p.first.url + "|" + p.first.hash
                groups.getOrPut(k) { ArrayList() }.add(p)
            }
            val pool = Executors.newFixedThreadPool(batchWorkers)
            log(a, "batch start todo=${todo.size} skipped=$skipped workers=$batchWorkers cores=$cores groups=${groups.size}")
            fun show(msg: String) {
                a.ui.post {
                    if (a.stack?.getChildAt(0) === indicator) label?.text = msg
                }
            }
            try {
                for (group in groups.values) {
                    if (!isUiTop(a, indicator)) break
                    log(a, "batch group book=${group.firstOrNull()?.first?.name ?: ""} chapters=${group.size}")
                    val items = ArrayList<BatchItem>()
                    for (pair in group) {
                        if (!isUiTop(a, indicator)) break
                        val book = pair.first
                        val chapter = pair.second
                        show("批量并行对齐：准备 ${doneCount + 1}/${todo.size} 章")
                        val p = prepareCached(a, book, chapter)
                        if (p == null) {
                            fail++
                            doneCount++
                            continue
                        }
                        items.add(BatchItem(p, JSONArray(a.currentImages.toString())))
                    }
                    if (!isUiTop(a, indicator)) break
                    if (items.isEmpty()) continue
                    if (items.size > 1) {
                        show("批量并行对齐：预热目录（${cores} 线程）…")
                        try { prewarmTocs(a) } catch (e: Exception) { Log.w(TAG, "prewarm failed", e) }
                    }
                    show("批量并行对齐：同时 ${minOf(batchWorkers, items.size)} 章 · 每章 $cores 线程 · 已完成 $doneCount/${todo.size}")
                    val futures = ArrayList<java.util.concurrent.Future<Boolean>>()
                    for (item in items) {
                        futures.add(pool.submit(Callable<Boolean> {
                            if (!isUiTop(a, indicator)) return@Callable false
                            try {
                                val r = compute(
                                    a, HIGH, item.prepared.bookUrl, item.prepared.chUrl,
                                    item.prepared.chName, false, null, true, item.images
                                )
                                if (r != null) {
                                    CleanStore.saveAligned(
                                        a, item.prepared.bookUrl, item.prepared.key,
                                        r.images, r.refs, r.summary, r.review
                                    )
                                } else false
                            } catch (e: Exception) {
                                Log.w(TAG, "batch compare failed", e)
                                false
                            }
                        }))
                    }
                    for (f in futures) {
                        val success = try {
                            f.get(15, TimeUnit.MINUTES)
                        } catch (e: Exception) {
                            try { f.cancel(true) } catch (x: Exception) { }
                            false
                        }
                        if (success) ok++ else fail++
                        doneCount++
                        show("批量并行对齐：同时 ${minOf(batchWorkers, items.size)} 章 · 已完成 $doneCount/${todo.size}")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "batch failed", e)
            } finally {
                pool.shutdownNow()
            }
            val message = "批量多源对齐完成：成功 " + ok + " 章，跳过 " + skipped +
                " 章已对齐" + (if (doneCount < todo.size) "（未完成，剩余 ${todo.size - doneCount} 章）" else "") +
                (if (fail > 0) "，失败 $fail 章" else "")
            a.ui.post {
                busy.set(false)
                val active = a.stack?.getChildAt(0) === indicator
                if (active) {
                    AlertDialog.Builder(a)
                        .setTitle("多源对齐")
                        .setMessage(message)
                        .setPositiveButton("返回缓存") { _, _ -> a.showDownloads() }
                        .setCancelable(false)
                        .show()
                } else {
                    a.toast(message)
                }
            }
        }.start()
    }

    private fun isUiTop(a: MainActivity, v: View): Boolean {
        val latch = CountDownLatch(1)
        val out = booleanArrayOf(false)
        a.ui.post {
            out[0] = a.stack?.getChildAt(0) === v
            latch.countDown()
        }
        return try {
            latch.await(2, TimeUnit.SECONDS)
            out[0]
        } catch (e: Exception) { false }
    }

    /** 已对齐结果上的模型复核：使用对齐阶段存下的候选页，不重新查源或对齐。 */
    private fun applyModelToRecord(
        a: MainActivity,
        bookUrl: String,
        key: String,
        rec: JSONObject,
        progress: ((String) -> Unit)?
    ): JSONObject? {
        val images = rec.optJSONArray("images") ?: return null
        val refs = rec.optJSONObject("refs") ?: JSONObject()
        val review = rec.optJSONArray("review") ?: JSONArray()
        if (!LocalVision.available(a)) return null
        if (review.length() == 0) {
            val msg = "模型复核 0 页（无可复核页）"
            if (!CleanStore.saveModelReviewed(
                    a, bookUrl, key, images, refs, rec.optString("summary", ""), review, msg
                )) return null
            rec.put("modelReviewed", true)
            rec.put("modelSummary", msg)
            return rec
        }
        val cores = LocalVision.configuredCores(a)
        val (workers, perThreads) = reviewPlan(cores, review.length())
        log(a, "model-only plan cores=$cores workers=$workers threads=$perThreads pages=${review.length()}")
        val pool = Executors.newFixedThreadPool(workers)
        val futures = ArrayList<java.util.concurrent.Future<Pair<Int, Boolean>>>()
        for (i in 0 until review.length()) {
            val c = review.optJSONObject(i) ?: continue
            val page = c.optInt("page", -1)
            val aUrl = c.optString("aUrl", "")
            val aRef = c.optString("aRef", "")
            val bUrl = c.optString("bUrl", "")
            val bRef = c.optString("bRef", "")
            if (page < 0 || aUrl.isEmpty() || bUrl.isEmpty()) continue
            futures.add(pool.submit(Callable<Pair<Int, Boolean>> {
                Pair(i, reviewCandidateWithModel(a, page, aUrl, aRef, bUrl, bRef, perThreads))
            }))
        }
        var done = 0
        var switched = 0
        for (f in futures) {
            try {
                val r = f.get(20, TimeUnit.MINUTES)
                done++
                if (r.second) {
                    val c = review.optJSONObject(r.first) ?: continue
                    val page = c.optInt("page", -1)
                    val bUrl = c.optString("bUrl", "")
                    val bRef = c.optString("bRef", "")
                    if (page >= 0 && page < images.length() && bUrl.isNotEmpty()) {
                        images.put(page, bUrl)
                        if (bRef.isNotEmpty()) refs.put(bUrl, bRef)
                        switched++
                    }
                }
            } catch (e: Exception) {
                try { f.cancel(true) } catch (x: Exception) { }
            }
            progress?.invoke("本地模型复核 $done/${futures.size} 页…")
        }
        pool.shutdownNow()
        val msg = "模型复核 $done 页/改选 $switched"
        if (!CleanStore.saveModelReviewed(
                a, bookUrl, key, images, refs, rec.optString("summary", ""), review, msg
            )) return null
        rec.put("modelReviewed", true)
        rec.put("modelSummary", msg)
        log(a, "$msg")
        return rec
    }

    /** 缓存页「本地大模型」：选择已对齐但未复核的章节，逐章做模型复核。 */
    @JvmStatic
    fun openModelPicker(a: MainActivity, allBooks: List<OfflineLibrary.Book>) {
        val eligible = ArrayList<Pair<OfflineLibrary.Book, ArrayList<OfflineLibrary.Chapter>>>()
        var total = 0
        for (b in allBooks) {
            val list = ArrayList<OfflineLibrary.Chapter>()
            for (ch in b.chapters) {
                val rec = CleanStore.load(a, b.url, ch.dir.name)
                if (rec != null && !CleanStore.isModelReviewed(rec)) list.add(ch)
            }
            if (list.isNotEmpty()) {
                eligible.add(Pair(b, list))
                total += list.size
            }
        }
        if (eligible.isEmpty()) {
            a.toast("还没有已对齐且未复核的章节，请先点「多源对齐」")
            return
        }
        val labels = Array(eligible.size + 1) { i ->
            if (i == 0) {
                "全选全部（$total 话已对齐未复核）"
            } else {
                val b = eligible[i - 1].first
                b.name + "（${eligible[i - 1].second.size} 话已对齐未复核）"
            }
        }
        AlertDialog.Builder(a)
            .setTitle("本地大模型 · 选择已对齐书籍")
            .setItems(labels) { _, which ->
                if (which == 0) {
                    val pairs = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
                    for ((b, chs) in eligible) for (ch in chs) pairs.add(Pair(b, ch))
                    startModelBatch(a, pairs)
                } else {
                    showModelChapters(a, eligible[which - 1].first, eligible[which - 1].second)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showModelChapters(
        a: MainActivity,
        book: OfflineLibrary.Book,
        chapters: ArrayList<OfflineLibrary.Chapter>
    ) {
        val labels = Array(chapters.size + 1) { i ->
            if (i == 0) {
                "全选本书（${chapters.size} 话已对齐未复核）"
            } else {
                val ch = chapters[i - 1]
                ch.name + "（${ch.count} 页）"
            }
        }
        AlertDialog.Builder(a)
            .setTitle(book.name + " · 本地大模型复核")
            .setItems(labels) { _, which ->
                if (which == 0) {
                    val pairs = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
                    for (ch in chapters) pairs.add(Pair(book, ch))
                    startModelBatch(a, pairs)
                } else {
                    startModelChapter(a, book, chapters[which - 1])
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startModelChapter(a: MainActivity, book: OfflineLibrary.Book, chapter: OfflineLibrary.Chapter) {
        if (CleanStore.migrationInProgress()) {
            a.toast("正在把已有对齐结果写入本地缓存，请稍候")
            return
        }
        val p = prepareCached(a, book, chapter) ?: return
        val rec = CleanStore.load(a, p.bookUrl, p.key)
        if (rec == null) {
            a.toast("这一章还没做多源对齐，请先点「多源对齐」")
            return
        }
        if (CleanStore.isModelReviewed(rec)) {
            showStoredClean(a, p.chName + "（净版）", rec)
            return
        }
        if (!LocalVision.available(a)) {
            a.toast("本地视觉模型不可用")
            return
        }
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐或模型复核，请稍候")
            return
        }
        val indicator = UiKit.indicator(a, "正在做本地大模型复核…")
        val label = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        Thread {
            var out: JSONObject? = null
            var err: Exception? = null
            try {
                val progress: (String) -> Unit = { msg ->
                    a.ui.post {
                        if (a.stack?.getChildAt(0) === indicator) label?.text = msg
                    }
                }
                a.loader.bookKey = book.hash
                out = applyModelToRecord(a, p.bookUrl, p.key, rec, progress)
            } catch (e: Exception) {
                err = e
                Log.w(TAG, "model-only failed", e)
            }
            a.ui.post {
                busy.set(false)
                if (a.stack?.getChildAt(0) !== indicator) return@post
                val finalRec = out ?: rec
                if (showStoredClean(a, p.chName + "（净版）", finalRec)) {
                    a.toast(out?.optString("modelSummary", "") ?: ("本地模型复核失败：" + (err?.message ?: "未知错误")))
                } else {
                    a.toast("结果展示失败")
                }
            }
        }.start()
    }

    @JvmStatic
    fun startModelBatch(a: MainActivity, pairs: List<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>) {
        if (CleanStore.migrationInProgress()) {
            a.toast("正在把已有对齐结果写入本地缓存，请稍候")
            return
        }
        val todo = ArrayList<Pair<OfflineLibrary.Book, OfflineLibrary.Chapter>>()
        var skipped = 0
        for (p in pairs) {
            val rec = CleanStore.load(a, p.first.url, p.second.dir.name)
            if (rec != null && !CleanStore.isModelReviewed(rec)) todo.add(p) else skipped++
        }
        if (todo.isEmpty()) {
            a.toast("这些章节都已经复核过了")
            return
        }
        if (!LocalVision.available(a)) {
            a.toast("本地视觉模型不可用")
            return
        }
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐或模型复核，请稍候")
            return
        }
        val indicator = UiKit.indicator(a, "批量本地模型复核：准备中…")
        val label = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        Thread {
            var ok = 0
            var fail = 0
            var doneCount = 0
            try {
                for ((idx, pair) in todo.withIndex()) {
                    if (!isUiTop(a, indicator)) break
                    val book = pair.first
                    val chapter = pair.second
                    val rec = CleanStore.load(a, book.url, chapter.dir.name)
                    if (rec == null || CleanStore.isModelReviewed(rec)) {
                        skipped++
                        doneCount++
                        continue
                    }
                    a.ui.post {
                        if (a.stack?.getChildAt(0) === indicator) {
                            label?.text = "第 ${idx + 1}/${todo.size} 章 · ${book.name} · ${chapter.name}"
                        }
                    }
                    a.loader.bookKey = book.hash
                    val progress: (String) -> Unit = { msg ->
                        a.ui.post {
                            if (a.stack?.getChildAt(0) === indicator) {
                                label?.text = "第 ${idx + 1}/${todo.size} 章 · $msg"
                            }
                        }
                    }
                    val out = try {
                        applyModelToRecord(a, book.url, chapter.dir.name, rec, progress)
                    } catch (e: Exception) {
                        Log.w(TAG, "model batch failed", e)
                        null
                    }
                    if (out != null) ok++ else fail++
                    doneCount++
                }
            } catch (e: Exception) {
                Log.w(TAG, "model batch loop failed", e)
            }
            val message = "本地模型复核完成：成功 $ok 章，跳过 $skipped 章已复核/未对齐" +
                (if (doneCount < todo.size) "（未完成，剩余 ${todo.size - doneCount} 章）" else "") +
                (if (fail > 0) "，失败 $fail 章" else "")
            a.ui.post {
                busy.set(false)
                val active = a.stack?.getChildAt(0) === indicator
                if (active) {
                    AlertDialog.Builder(a)
                        .setTitle("本地大模型")
                        .setMessage(message)
                        .setPositiveButton("返回缓存") { _, _ -> a.showDownloads() }
                        .setCancelable(false)
                        .show()
                } else {
                    a.toast(message)
                }
            }
        }.start()
    }

    // ======================= 去广告（本地模型跨源） =======================

    private fun adConfirmText(pages: Int, cached: Boolean): String {
        return "先做多源对齐：把当前页与所有可用图源的对应页配对；再交给本地视觉模型逐页比较：\n" +
            "· 优先选广告、二维码、网站/汉化组水印更少，且更清晰的一版\n" +
            "· 选中的干净页会与其它高度相似的干净版本按像素融合，再做锐化\n" +
            "· 最长边不超过 1500 像素的页面还会用 Real-ESRGAN 分块超分（可在设置关闭）\n\n" +
            "本章 $pages 页，本地模型较慢（每页约 1～5 分钟，候选源多时更久），请保持 App 在前台并建议插电。" +
            (if (cached) "\n结果会写回离线缓存。" else "\n本章未离线缓存，结果会保存为净版记录，之后打开本章仍优先使用干净页面。") +
            "\n\n如果所有源都在同一位置盖着同一条广告，被遮住的画面无法只靠这些源恢复。"
    }

    /** 缓存页「去广告」：选择已缓存漫画章节。 */
    @JvmStatic
    fun openAdCleanPicker(a: MainActivity, allBooks: List<OfflineLibrary.Book>) {
        if (!LocalVision.available(a)) {
            a.toast("本地视觉模型不可用")
            return
        }
        val books = allBooks.filter { b ->
            b.url.isNotEmpty() && b.name.isNotEmpty() && b.name != "未知书籍" && b.chapters.isNotEmpty()
        }
        if (books.isEmpty()) {
            a.toast("没有可处理的已缓存漫画")
            return
        }
        val labels = Array(books.size) { i ->
            books[i].name + "（${books[i].chapters.size} 话）"
        }
        AlertDialog.Builder(a)
            .setTitle("去广告 · 选择已缓存漫画")
            .setItems(labels) { _, which -> showAdCleanChapters(a, books[which]) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showAdCleanChapters(a: MainActivity, book: OfflineLibrary.Book) {
        val chapters = book.chapters
        if (chapters.isEmpty()) {
            a.toast("这本书没有可用的缓存章节")
            return
        }
        val labels = Array(chapters.size) { i ->
            val ch = chapters[i]
            ch.name + "（${ch.count} 页）"
        }
        AlertDialog.Builder(a)
            .setTitle(book.name + " · 选择章节（去广告）")
            .setItems(labels) { _, which -> confirmAdCleanChapter(a, book, chapters[which]) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmAdCleanChapter(a: MainActivity, book: OfflineLibrary.Book, chapter: OfflineLibrary.Chapter) {
        AlertDialog.Builder(a)
            .setTitle("去广告 · " + chapter.name)
            .setMessage(adConfirmText(chapter.count, true))
            .setPositiveButton("开始") { _, _ -> startAdCleanChapter(a, book, chapter) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 阅读器当前章节「去广告」确认。 */
    @JvmStatic
    fun confirmAdCleanCurrent(a: MainActivity) {
        if (!LocalVision.available(a)) {
            a.toast("本地视觉模型不可用")
            return
        }
        val book = a.currentBook
        if (book == null) { a.toast("还没有打开书"); return }
        val idx = a.currentChIdx
        val chs = a.currentChapters
        if (idx < 0 || idx >= chs.length()) { a.toast("请先打开一章"); return }
        val ch = chs.optJSONObject(idx) ?: return
        val pages = a.currentImages.length()
        if (pages == 0) { a.toast("本章没有图片"); return }
        val cached = try {
            DownloadLogic.isChapterDone(a, book.optString("url", ""), ch.optString("url", ""))
        } catch (e: Exception) { false }
        AlertDialog.Builder(a)
            .setTitle("去广告 · 本地模型")
            .setMessage(adConfirmText(pages, cached))
            .setPositiveButton("开始") { _, _ -> startAdCleanCurrent(a) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startAdCleanCurrent(a: MainActivity) {
        val book = a.currentBook ?: return
        val idx = a.currentChIdx
        val chs = a.currentChapters
        if (idx < 0 || idx >= chs.length()) return
        val ch = chs.optJSONObject(idx) ?: return
        val bookUrl = book.optString("url", "")
        val chUrl = ch.optString("url", "")
        val chName = ch.optString("name", "第${idx + 1}话")
        val oldName = a.currentChName
        val oldImages = JSONArray(a.currentImages.toString())
        val oldRefs = a.cleanImageRefs?.let { JSONObject(it.toString()) }
        val cached = try { DownloadLogic.isChapterDone(a, bookUrl, chUrl) } catch (e: Exception) { false }
        if (!LocalVision.available(a)) { a.toast("本地视觉模型不可用"); return }
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐或模型复核，请稍候")
            return
        }
        val indicator = UiKit.indicator(a, "去广告：准备中…")
        val label = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        val progress: (String) -> Unit = { msg ->
            a.ui.post { if (a.stack?.getChildAt(0) === indicator) label?.text = msg }
        }
        Thread {
            var r: CleanResult? = null
            var err: Exception? = null
            var saved = false
            try {
                r = compute(
                    a, HIGH, bookUrl, chUrl, chName, true, progress,
                    forceCached = true, curImages = JSONArray(oldImages.toString()), adMode = true
                )
                if (r != null && r.modelReviewed) {
                    saved = CleanStore.saveModelReviewed(
                        a, bookUrl, Store.bookHash(chUrl), r.images, r.refs,
                        r.summary, JSONArray(), r.modelSummary
                    )
                    if (saved && cached) cleanupSynthIfSafe(a, bookUrl, chUrl, r.images)
                }
            } catch (e: Exception) {
                err = e
                Log.w(TAG, "ad clean current failed", e)
            }
            a.ui.post {
                busy.set(false)
                val active = a.stack?.getChildAt(0) === indicator
                if (!active) {
                    if (saved) a.toast("去广告完成：$chName")
                    return@post
                }
                val rr = r
                if (rr != null && saved) {
                    a.cleanImageRefs = rr.refs
                    a.showReader(chName + "（去广告）", rr.images)
                    a.toast(if (rr.modelSummary.isNotEmpty()) rr.modelSummary else rr.summary)
                } else {
                    a.cleanImageRefs = oldRefs
                    a.showReader(oldName, oldImages)
                    val msg = when {
                        err != null -> "去广告失败：" + (err.message ?: "网络错误")
                        rr != null -> rr.summary
                        else -> "没有找到同章其它可用图源"
                    }
                    a.toast(msg)
                }
            }
        }.start()
    }

    private fun startAdCleanChapter(a: MainActivity, book: OfflineLibrary.Book, chapter: OfflineLibrary.Chapter) {
        if (!LocalVision.available(a)) { a.toast("本地视觉模型不可用"); return }
        val p = prepareCached(a, book, chapter) ?: return
        val curImages = JSONArray(a.currentImages.toString())
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐或模型复核，请稍候")
            return
        }
        val indicator = UiKit.indicator(a, "去广告：准备中…")
        val label = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        val progress: (String) -> Unit = { msg ->
            a.ui.post { if (a.stack?.getChildAt(0) === indicator) label?.text = msg }
        }
        Thread {
            var r: CleanResult? = null
            var err: Exception? = null
            var saved = false
            try {
                r = compute(
                    a, HIGH, p.bookUrl, p.chUrl, p.chName, true, progress,
                    forceCached = true, curImages = curImages, adMode = true
                )
                if (r != null && r.modelReviewed) {
                    saved = CleanStore.saveModelReviewed(
                        a, p.bookUrl, p.key, r.images, r.refs,
                        r.summary, JSONArray(), r.modelSummary
                    )
                    if (saved) cleanupSynthIfSafe(a, p.bookUrl, p.chUrl, r.images)
                }
            } catch (e: Exception) {
                err = e
                Log.w(TAG, "ad clean chapter failed", e)
            }
            a.ui.post {
                busy.set(false)
                val active = a.stack?.getChildAt(0) === indicator
                if (!active) {
                    if (saved) a.toast("去广告完成：$chapter.name")
                    return@post
                }
                val rr = r
                if (rr != null && saved) {
                    a.cleanImageRefs = rr.refs
                    a.showReader(p.chName + "（去广告）", rr.images)
                    a.toast(if (rr.modelSummary.isNotEmpty()) rr.modelSummary else rr.summary)
                } else {
                    a.showDownloads()
                    val msg = when {
                        err != null -> "去广告失败：" + (err.message ?: "网络错误")
                        rr != null -> rr.summary
                        else -> "没有找到同章其它可用图源"
                    }
                    a.toast(msg)
                }
            }
        }.start()
    }

    private fun cleanupSynthIfSafe(a: MainActivity, bookUrl: String, chUrl: String, images: JSONArray) {
        for (i in 0 until images.length()) {
            if (images.optString(i, "").contains("/clean-pages/")) return
        }
        PageFusion.deleteSynth(a, Store.bookHash(bookUrl), Store.bookHash(chUrl))
    }

    private fun start(
        a: MainActivity,
        level: Int,
        useModel: Boolean = false,
        forceCached: Boolean = false,
        cleanKey: String? = null,
        saveRecord: Boolean = false
    ) {
        val book = a.currentBook ?: return
        val idx = a.currentChIdx
        val chs = a.currentChapters
        if (idx < 0 || idx >= chs.length()) return
        val ch = chs.optJSONObject(idx) ?: return
        val bookUrl = book.optString("url", "")
        val chUrl = ch.optString("url", "")
        val chName = ch.optString("name", "第${idx + 1}话")
        val oldName = a.currentChName
        val oldImages = JSONArray(a.currentImages.toString())
        val oldRefs = a.cleanImageRefs?.let { JSONObject(it.toString()) }
        if (!busy.compareAndSet(false, true)) {
            a.toast("正在多源对齐，请稍候")
            return
        }
        val indicator = UiKit.indicator(a, "正在多源对齐页面…")
        val indicatorLabel = ((indicator as? LinearLayout)?.getChildAt(1)) as? android.widget.TextView
        a.showPage(indicator)
        val progress: (String) -> Unit = { msg ->
            a.ui.post {
                if (a.stack?.getChildAt(0) === indicator) indicatorLabel?.text = msg
            }
        }
        Thread {
            var result: CleanResult? = null
            var err: Exception? = null
            try {
                val r = compute(a, level, bookUrl, chUrl, chName, useModel, progress, forceCached)
                if (r != null && saveRecord && cleanKey != null) {
                    CleanStore.saveAligned(a, bookUrl, cleanKey, r.images, r.refs, r.summary, r.review)
                }
                result = r
            } catch (e: Exception) {
                err = e
                Log.w(TAG, "compare failed", e)
            }
            a.ui.post {
                busy.set(false)
                val still = a.stack?.getChildAt(0) === indicator &&
                    a.currentBook?.optString("url", "") == bookUrl &&
                    a.currentChIdx == idx &&
                    a.currentChapters.optJSONObject(idx)?.optString("url", "") == chUrl
                if (!still) return@post
                val r = result
                if (r == null) {
                    a.cleanImageRefs = oldRefs
                    a.showReader(oldName, oldImages)
                    val msg = if (err != null) "多源对比失败：" + (err.message ?: "网络错误")
                              else "没有找到同章的其它可用图源"
                    a.toast(msg)
                } else if (!r.changed) {
                    a.cleanImageRefs = oldRefs
                    a.showReader(oldName, oldImages)
                    a.toast(r.summary)
                } else {
                    a.cleanImageRefs = r.refs
                    a.showReader(chName + "（净版）", r.images)
                    a.toast(r.summary)
                }
            }
        }.start()
    }

    private fun compute(
        a: MainActivity,
        level: Int,
        bookUrl: String,
        chUrl: String,
        chName: String,
        useModel: Boolean,
        progress: ((String) -> Unit)?,
        forceCached: Boolean,
        curImages: JSONArray = a.currentImages,
        adMode: Boolean = false
    ): CleanResult? {
        val cached = forceCached || try { DownloadLogic.isChapterDone(a, bookUrl, chUrl) } catch (e: Exception) { false }
        val lv = if (adMode) HIGH else if (cached) level else LOW
        val feature = when (lv) {
            LOW -> FEATURE_LOW
            MEDIUM -> FEATURE_MEDIUM
            else -> FEATURE_HIGH
        }
        val maxAlt = if (adMode) orderedSourceNames(a).size.coerceAtLeast(1) else when (lv) {
            LOW -> MAX_ALT_LOW
            MEDIUM -> MAX_ALT_MEDIUM
            else -> MAX_ALT_HIGH
        }
        val hashTh = when (lv) {
            LOW -> HASH_LOW
            MEDIUM -> HASH_MEDIUM
            else -> HASH_HIGH
        }
        val ordered = orderedSourceNames(a)
        val cur = buildCurrentPart(a, bookUrl, chUrl, ordered, forceCached, curImages) ?: return null
        val names = ordered.filter { it != cur.source }
        if (names.isEmpty()) return null
        val alignCores = alignThreadCount(a)
        val t0 = System.currentTimeMillis()
        progress?.invoke("正在搜索备用源…")
        val found = findAlternates(a, names, chName, ordered, maxAlt)
        val t1 = System.currentTimeMillis()
        val alts = found.take(maxAlt)
        if (alts.isEmpty()) return null
        val parts = ArrayList<Part>()
        parts.add(cur)
        parts.addAll(alts)
        log(a, "level=$lv current=${cur.source} found=" + found.map { it.source + ":" + it.urls.size } +
            " used=" + parts.map { it.source + ":" + it.urls.size })

        progress?.invoke("正在提取页面签名（${alignCores} 线程）…")
        val sigs = loadAllSignatures(a, parts, feature)
        val t2 = System.currentTimeMillis()
        // 来源质量（只在少数平局时作为参考）
        for (pi in parts.indices) {
            var sum = 0.0
            var cnt = 0
            for (s in sigs[pi]) if (s != null) { sum += s.w.toDouble() * s.h.toDouble(); cnt++ }
            parts[pi].quality = if (cnt == 0) 0.0 else sum / cnt
        }
        val curSig = sigs[0]
        progress?.invoke("正在多源序列校准（${alignCores} 线程）…")
        val maps = ArrayList<IntArray>()
        val chosen = IntArray(curSig.size) { 0 }
        var replaced = 0
        val ambiguous = LinkedHashMap<Int, Sig>()
        var samplePage = -1
        var sampleAlt: Sig? = null
        val alignPool = Executors.newFixedThreadPool(alignCores)
        try {
            val mapFutures = ArrayList<java.util.concurrent.Future<IntArray>>()
            for (pi in 1 until parts.size) {
                mapFutures.add(alignPool.submit(Callable<IntArray> {
                    align(curSig, sigs[pi], hashTh)
                }))
            }
            for (f in mapFutures) {
                try {
                    maps.add(f.get(5, TimeUnit.MINUTES))
                } catch (e: Exception) {
                    for (x in mapFutures) try { x.cancel(true) } catch (x2: Exception) { }
                    return null
                }
            }
            if (adMode) {
                // 广告/水印可能让 8x8 签名匹配失败；页数相同且已有匹配大多在对角线上时，
                // 把没匹配上的页按页序配对，交给本地模型逐页判断。
                var fallbackAdded = 0
                for (pi in maps.indices) {
                    val map = maps[pi]
                    val altPart = parts[pi + 1]
                    if (cur.urls.size != altPart.urls.size) continue
                    var matched = 0
                    var diagonal = 0
                    for (i in map.indices) {
                        if (map[i] >= 0) {
                            matched++
                            if (map[i] == i) diagonal++
                        }
                    }
                    if (matched > 0 && diagonal * 2 < matched) continue
                    for (i in map.indices) {
                        if (map[i] >= 0) continue
                        val cs = curSig.getOrNull(i) ?: continue
                        val alts = sigs[pi + 1].getOrNull(i) ?: continue
                        if (aspectOk(cs, alts)) {
                            map[i] = i
                            fallbackAdded++
                        }
                    }
                }
                log(a, "ad fallback page-index matches=$fallbackAdded")
            }
            val t3 = System.currentTimeMillis()
            progress?.invoke("正在逐页筛选（${alignCores} 线程）…")
            val pageIndices = curSig.indices.filter { curSig[it] != null }
            val pageFutures = ArrayList<java.util.concurrent.Future<PageChoice?>>()
            for (i in pageIndices) {
                pageFutures.add(alignPool.submit(Callable<PageChoice?> {
                    val c = curSig[i] ?: return@Callable null
                    val group = ArrayList<Sig>()
                    group.add(c)
                    for (pi in 1 until parts.size) {
                        val m = maps[pi - 1]
                        val j = m.getOrNull(i) ?: -1
                        if (j >= 0) {
                            val s = sigs[pi][j]
                            if (s != null) group.add(s)
                        }
                    }
                    if (group.size < 2) return@Callable null
                    // 两组源时没有多数决依据，留给本地视觉模型复核。
                    if (group.size == 2) {
                        PageChoice(i, true, group[1], 0, null)
                    } else {
                        PageChoice(i, false, null, pickMedoid(group, c), group[1])
                    }
                }))
            }
            for (f in pageFutures) {
                val pc = try {
                    f.get(5, TimeUnit.MINUTES)
                } catch (e: Exception) {
                    for (x in pageFutures) try { x.cancel(true) } catch (x2: Exception) { }
                    return null
                }
                if (pc == null) continue
                if (pc.ambiguous) {
                    val alt = pc.alt ?: continue
                    ambiguous[pc.page] = alt
                } else {
                    if (pc.pick != 0) {
                        chosen[pc.page] = pc.pick
                        replaced++
                    }
                    if (samplePage < 0) {
                        samplePage = pc.page
                        sampleAlt = pc.sampleAlt
                    }
                }
            }
            val t4 = System.currentTimeMillis()
            log(a, "align plan cores=$alignCores sources=${parts.size - 1} pages=${curSig.size} " +
                "ms search=${t1 - t0} sig=${t2 - t1} map=${t3 - t2} page=${t4 - t3}")
        } finally {
            alignPool.shutdownNow()
        }
        if (!adMode && ambiguous.isEmpty() && samplePage >= 0 && sampleAlt != null) {
            // 多源一致性已经足够时，至少抽查一页让本地模型实际参与，而不是只在设置里能测。
            ambiguous[samplePage] = sampleAlt
            log(a, "no ambiguous pages; sample candidate page=$samplePage")
        }
        var modelReviewed = 0
        var modelSwitched = 0
        if (!adMode && useModel && ambiguous.isNotEmpty()) {
            if (!LocalVision.available(a)) {
                log(a, "model unavailable; skip ${ambiguous.size} ambiguous pages")
            } else {
                progress?.invoke("正在本地模型复核 ${ambiguous.size} 页…")
                val cores = LocalVision.configuredCores(a)
                val (workers, perThreads) = reviewPlan(cores, ambiguous.size)
                log(a, "model review plan cores=$cores workers=$workers threads=$perThreads pages=${ambiguous.size}")
                val pool = Executors.newFixedThreadPool(workers)
                val futures = ArrayList<java.util.concurrent.Future<Pair<Int, Boolean>>>()
                for ((page, alt) in ambiguous) {
                    futures.add(pool.submit(Callable<Pair<Int, Boolean>> {
                        val cur = curSig.getOrNull(page)
                        if (cur == null) return@Callable Pair(page, false)
                        Pair(page, reviewCandidateWithModel(a, cur.page, cur.url, cur.ref, alt.url, alt.ref, perThreads))
                    }))
                }
                var done = 0
                for (f in futures) {
                    try {
                        val r = f.get(20, TimeUnit.MINUTES)
                        done++
                        modelReviewed++
                        if (r.second) {
                            val alt = ambiguous[r.first]
                            if (alt != null) {
                                chosen[r.first] = alt.src
                                replaced++
                                modelSwitched++
                            }
                        }
                    } catch (e: Exception) {
                        try { f.cancel(true) } catch (x: Exception) { }
                    }
                    progress?.invoke("本地模型复核 $done/${ambiguous.size} 页…")
                }
                pool.shutdownNow()
                log(a, "model review=$modelReviewed switched=$modelSwitched ambiguous=${ambiguous.size}")
            }
        }
        var adReviewed = 0
        var adSwitched = 0
        var adCandidates = 0
        var adModelDone = false
        var adModelMsg = ""
        val synthOut = HashMap<Int, String>()
        if (adMode) {
            if (!LocalVision.available(a)) {
                log(a, "ad clean: local vision unavailable")
            } else {
                progress?.invoke("正在本地模型逐页去广告…")
                val stat = reviewAdPages(
                    a, progress, curSig, sigs, maps, chosen,
                    Store.bookHash(bookUrl), Store.bookHash(chUrl), synthOut
                )
                adReviewed = stat[0]
                adSwitched = stat[1]
                adCandidates = stat[2]
                adModelDone = stat[2] > 0
                adModelMsg = (if (adReviewed > 0) "去广告：比较 $adReviewed 页/改选 $adSwitched 页" else "去广告：未比较（候选 $adCandidates 页）")
                if (stat.size > 3 && stat[3] > 0) adModelMsg += "；合成 ${stat[3]} 页"
                log(a, "ad clean reviewed=$adReviewed switched=$adSwitched candidates=$adCandidates synth=${if (stat.size > 3) stat[3] else 0}")
            }
            replaced = chosen.count { it != 0 }
            ambiguous.clear()
        }
        val review = JSONArray()
        if (!adMode) {
            for ((page, alt) in ambiguous) {
                val aSig = curSig.getOrNull(page) ?: continue
                if (aSig.url == alt.url) continue
                val o = JSONObject()
                try {
                    o.put("page", page)
                    o.put("aUrl", aSig.url)
                    o.put("aRef", aSig.ref)
                    o.put("bUrl", alt.url)
                    o.put("bRef", alt.ref)
                    review.put(o)
                } catch (e: Exception) { }
            }
        }
        val images = JSONArray()
        val refs = JSONObject()
        val counts = IntArray(parts.size)
        for (i in chosen.indices) {
            val si = chosen[i]
            counts[si]++
            if (si == 0) {
                val u = cur.urls[i]
                images.put(u)
                if (cur.ref.isNotEmpty()) refs.put(u, cur.ref)
            } else {
                val j = maps[si - 1].getOrNull(i) ?: -1
                if (j >= 0 && sigs[si].getOrNull(j) != null) {
                    val s = sigs[si][j]!!
                    images.put(s.url)
                    if (s.ref.isNotEmpty()) refs.put(s.url, s.ref)
                } else {
                    val u = cur.urls[i]
                    images.put(u)
                    if (cur.ref.isNotEmpty()) refs.put(u, cur.ref)
                    counts[si]--
                    counts[0]++
                }
            }
        }
        if (adMode && synthOut.isNotEmpty()) {
            for ((pg, u) in synthOut) {
                if (pg >= 0 && pg < images.length()) images.put(pg, u)
            }
        }
        val sb = StringBuilder()
        sb.append("多源净版：").append(parts.size).append("源，替换 ").append(replaced).append("/").append(chosen.size).append(" 页")
        if (!adMode && useModel && ambiguous.isNotEmpty()) {
            if (modelReviewed > 0) {
                sb.append(" · 模型复核 ").append(modelReviewed).append(" 页/改选 ").append(modelSwitched)
            } else {
                sb.append(" · 本地模型未复核")
            }
        }
        if (adMode) {
            if (adReviewed > 0) {
                sb.append(" · ").append(adModelMsg)
            } else if (adCandidates > 0) {
                sb.append(" · ").append(adModelMsg)
            } else {
                sb.append(" · 没有可对比的备源页面")
            }
        }
        val dist = ArrayList<String>()
        for (pi in parts.indices) if (counts[pi] > 0) dist.add(parts[pi].source + " " + counts[pi])
        if (dist.size <= 3) sb.append(" · ").append(dist.joinToString(" / "))
        log(a, sb.toString())
        return CleanResult(
            replaced > 0, images, refs, sb.toString(), review,
            adModelDone, adModelMsg
        )
    }

    /** 用本地视觉模型比较当前页 A 与备源页 B，返回 true 表示 B 更干净。 */
    private fun reviewPlan(cores: Int, jobs: Int): Pair<Int, Int> {
        val c = cores.coerceAtLeast(1)
        if (jobs <= 1) return Pair(1, c)
        if (c >= 4 && c % 2 == 0) return Pair(2, c / 2)
        return Pair(1, c)
    }

    /** 两张缩略特征是否只差压缩/缩放，可视作同一版本。 */
    private fun sameAdPage(a: Sig, b: Sig): Boolean {
        if (a.url == b.url) return true
        if (!aspectOk(a, b)) return false
        return diff(a, b) < 1.5
    }

    /** 按画面聚类（忽略只差分辨率/压缩的镜像源），每类取分辨率最高的一版。 */
    private fun adCandidateReps(group: List<Sig>): ArrayList<Sig> {
        val clusters = ArrayList<ArrayList<Sig>>()
        for (s in group) {
            var hit: ArrayList<Sig>? = null
            for (c in clusters) {
                if (sameAdPage(c[0], s)) { hit = c; break }
            }
            if (hit != null) hit.add(s) else clusters.add(arrayListOf(s))
        }
        val out = ArrayList<Sig>()
        for (c in clusters) {
            var best = c[0]
            for (s in c) {
                if (s.w.toLong() * s.h > best.w.toLong() * best.h) best = s
            }
            out.add(best)
        }
        return out
    }

    /**
     * 去广告模式：每个有多个来源版本的页都交给本地模型。
     * 模型先判断是否同页，再优先选广告/水印更少、其次更清晰的版本；全部来源参与。
     * 返回 [比较过的页数, 改选页数, 有候选的页数]。
     */
    private fun reviewAdPages(
        a: MainActivity,
        progress: ((String) -> Unit)?,
        curSig: Array<Sig?>,
        sigs: Array<Array<Sig?>>,
        maps: List<IntArray>,
        chosen: IntArray,
        bookHash: String,
        pageKey: String,
        synthOut: MutableMap<Int, String>
    ): IntArray {
        val groups = LinkedHashMap<Int, ArrayList<Sig>>()
        for (i in curSig.indices) {
            val c = curSig[i] ?: continue
            val group = ArrayList<Sig>()
            group.add(c)
            for (pi in 1 until sigs.size) {
                val j = maps[pi - 1].getOrNull(i) ?: -1
                if (j >= 0) {
                    val s = sigs[pi].getOrNull(j)
                    if (s != null) group.add(s)
                }
            }
            if (group.size >= 2) groups[i] = group
        }
        if (groups.isEmpty()) return intArrayOf(0, 0, 0)
        val cores = LocalVision.configuredCores(a)
        val (workers, perThreads) = reviewPlan(cores, groups.size)
        log(a, "ad model plan cores=$cores workers=$workers threads=$perThreads pages=${groups.size}")
        val pool = Executors.newFixedThreadPool(workers)
        val futures = ArrayList<java.util.concurrent.Future<IntArray>>()
        for ((page, group) in groups) {
            futures.add(pool.submit(Callable<IntArray> {
                val reps = adCandidateReps(group)
                val currentSig = group.firstOrNull { it.src == 0 } ?: group[0]
                var best = reps.firstOrNull { sameAdPage(it, currentSig) } ?: reps[0]
                // 对齐/初筛后每页只让本地模型做一次最终选择：
                // 当前版本 vs 分辨率最高的不同版本，避免整章被多次 3 分钟推理拖垮。
                var challenger: Sig? = null
                for (rep in reps) {
                    if (rep === best || sameAdPage(rep, best)) continue
                    val area = rep.w.toLong() * rep.h
                    val curArea = challenger?.let { it.w.toLong() * it.h } ?: -1L
                    if (area > curArea) challenger = rep
                }
                var calls = 0
                val ch = challenger
                if (ch != null) {
                    calls++
                    if (reviewCandidateWithModel(
                            a, page, best.url, best.ref, ch.url, ch.ref, perThreads, VLM_AD_PROMPT
                        )
                    ) {
                        best = ch
                    }
                }
                log(a, "ad page=$page versions=${reps.size} best=${best.src} calls=$calls")
                intArrayOf(page, best.src, calls)
            }))
        }
        var reviewed = 0
        var switched = 0
        var done = 0
        for (f in futures) {
            try {
                val r = f.get(120, TimeUnit.MINUTES)
                val page = r[0]
                val src = r[1]
                val calls = r[2]
                if (calls > 0) reviewed++
                if (chosen[page] != src) {
                    chosen[page] = src
                    if (calls > 0) switched++
                }
            } catch (e: Exception) {
                try { f.cancel(true) } catch (x: Exception) { }
            }
            done++
            progress?.invoke("本地模型去广告 $done/${futures.size} 页…")
        }
        pool.shutdownNow()
        var synthesized = 0
        for ((page, group) in groups) {
            val src = chosen[page]
            val best = group.firstOrNull { it.src == src } ?: continue
            val reps = adCandidateReps(group)
            val others = ArrayList<Pair<String, String>>()
            for (rep in reps) {
                if (rep.src == best.src && rep.url == best.url) continue
                others.add(Pair(rep.url, rep.ref))
            }
            progress?.invoke("正在合成干净页面 ${page + 1}…")
            val out = PageFusion.synthesize(a, bookHash, pageKey, page, best.url, best.ref, others)
            if (out != null) {
                synthOut[page] = out
                synthesized++
            }
        }
        return intArrayOf(reviewed, switched, groups.size, synthesized)
    }

    private fun reviewCandidateWithModel(
        a: MainActivity,
        page: Int,
        aUrl: String,
        aRef: String,
        bUrl: String,
        bRef: String,
        threads: Int,
        prompt: String = VLM_COMPARE_PROMPT
    ): Boolean {
        var scaled1: Bitmap? = null
        var scaled2: Bitmap? = null
        var composed: Bitmap? = null
        var tmp: File? = null
        try {
            val cb = loadBitmap(a, aUrl, aRef) ?: return false
            val ab = loadBitmap(a, bUrl, bRef) ?: return false
            val targetW = 360
            val h1 = (cb.height.toLong() * targetW / Math.max(1, cb.width)).toInt().coerceAtLeast(1)
            val h2 = (ab.height.toLong() * targetW / Math.max(1, ab.width)).toInt().coerceAtLeast(1)
            scaled1 = Bitmap.createScaledBitmap(cb, targetW, h1, true)
            scaled2 = Bitmap.createScaledBitmap(ab, targetW, h2, true)
            val labelH = 32
            val h = Math.max(h1, h2) + labelH
            val canvasBmp = Bitmap.createBitmap(targetW * 2, h, Bitmap.Config.ARGB_8888)
            composed = canvasBmp
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.BLACK
            paint.textSize = 26f
            paint.isFakeBoldText = true
            canvas.drawText("A", 8f, 26f, paint)
            canvas.drawText("B", targetW + 8f, 26f, paint)
            canvas.drawBitmap(scaled1, 0f, labelH.toFloat(), null)
            canvas.drawBitmap(scaled2, targetW.toFloat(), labelH.toFloat(), null)
            val dir = File(a.cacheDir, "ms-vlm").apply { mkdirs() }
            val f = File(dir, "cmp_" + System.currentTimeMillis() + "_" + Thread.currentThread().id + ".jpg")
            tmp = f
            FileOutputStream(f).use { os -> canvasBmp.compress(Bitmap.CompressFormat.JPEG, 88, os) }
            val r = LocalVision.run(a, f, prompt, VLM_MAX_TOKENS, threads)
            log(a, "vlm page=$page ok=${r.ok} sec=${r.seconds} out=" + r.text.replace("\n", " ").take(200))
            if (!r.ok) return false
            return modelPrefersAlt(r.text)
        } catch (e: Exception) {
            Log.w(TAG, "model review failed", e)
            return false
        } finally {
            try { tmp?.delete() } catch (e: Exception) { }
            try { composed?.recycle() } catch (e: Exception) { }
        }
    }

    private fun modelPrefersAlt(text: String): Boolean {
        var t = text
        if (t.contains("</think>")) t = t.substringAfterLast("</think>")
        t = t.replace(Regex("(?is)<think>.*?</think>"), " ")
        t = t.replace(Regex("(?is)<[^>]+>"), " ").trim()
        if (t.isEmpty()) return false
        // 模型常先复述“A/B版本”，最后才给出答案，所以取最后一个明确答案。
        val explicit = Regex("(?i)(?:答案|answer|结果)\\s*(?:是|为|is|:|：)?\\s*(DIFF|SAME|A|B)(?![A-Za-z])")
            .findAll(t).lastOrNull()?.groupValues?.get(1)?.uppercase()
        val answer = explicit ?: Regex("(?i)(?<![A-Za-z])(DIFF|SAME|A|B)(?![A-Za-z])")
            .findAll(t).lastOrNull()?.groupValues?.get(1)?.uppercase()
        if (answer == "DIFF") return false
        if (answer == "B") return true
        if (answer == "A" || answer == "SAME") return false
        return Regex("右(?:边|图)?[^。\\n]{0,10}(?:更干净|更少|更好|优于)").containsMatchIn(t)
    }

    private fun log(a: MainActivity, msg: String) {
        try {
            File(a.filesDir, "multisource.log").appendText((System.currentTimeMillis() / 1000).toString() + " " + msg + "\n")
        } catch (e: Exception) { }
        Log.i(TAG, msg)
    }

    private fun loadAllSignatures(a: MainActivity, parts: List<Part>, feature: Int): Array<Array<Sig?>> {
        val jobs = ArrayList<Triple<Int, Int, String>>()
        for (pi in parts.indices) {
            val u = parts[pi].urls
            for (j in u.indices) jobs.add(Triple(pi, j, u[j]))
        }
        val out = Array(parts.size) { arrayOfNulls<Sig>(parts[it].urls.size) }
        if (jobs.isEmpty()) return out
        val sigCores = alignThreadCount(a)
        val pool = Executors.newFixedThreadPool(Math.min(sigCores, jobs.size))
        val futures = ArrayList<java.util.concurrent.Future<Sig?>>()
        for (job in jobs) {
            val pi = job.first; val page = job.second; val url = job.third
            futures.add(pool.submit(Callable<Sig?> {
                var acquired = false
                try {
                    signatureSemaphore.acquire()
                    acquired = true
                    val bmp = loadBitmap(a, url, parts[pi].ref)
                    if (bmp == null) return@Callable null
                    try {
                        signature(bmp, pi, page, url, parts[pi].ref, feature)
                    } finally {
                        try { bmp.recycle() } catch (e: Exception) { }
                    }
                } catch (e: Exception) {
                    null
                } finally {
                    if (acquired) signatureSemaphore.release()
                }
            }))
        }
        for (k in futures.indices) {
            try {
                val s = futures[k].get(120, TimeUnit.SECONDS)
                if (s != null) out[s.src][s.page] = s
            } catch (e: Exception) {
                try { futures[k].cancel(true) } catch (x: Exception) { }
            }
        }
        pool.shutdownNow()
        return out
    }

    private fun loadBitmap(a: MainActivity, url: String, ref: String): Bitmap? {
        return try {
            if (url.startsWith("file://")) {
                val f = File(url.substring(7))
                if (!f.isFile) return null
                decodeFileSample(f)
            } else {
                a.loader.fetchSync(url, ref)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeFileSample(f: File): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.absolutePath, o)
        var sample = 1
        while (o.outWidth / (sample * 2) > 1200 || o.outHeight / (sample * 2) > 1800) sample *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = sample
        return BitmapFactory.decodeFile(f.absolutePath, o2)
    }

    private fun signature(bmp: Bitmap, src: Int, page: Int, url: String, ref: String, feature: Int): Sig {
        val f = Bitmap.createScaledBitmap(bmp, feature, feature, true)
        val n = feature * feature
        val pix = IntArray(n)
        f.getPixels(pix, 0, feature, 0, 0, feature, feature)
        if (f !== bmp) try { f.recycle() } catch (e: Exception) { }
        val gray = IntArray(n)
        for (i in 0 until n) {
            val c = pix[i]
            gray[i] = (((c shr 16) and 0xff) * 299 + ((c shr 8) and 0xff) * 587 + (c and 0xff) * 114) / 1000
        }
        val h = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        val hp = IntArray(72)
        h.getPixels(hp, 0, 9, 0, 0, 9, 8)
        if (h !== bmp) try { h.recycle() } catch (e: Exception) { }
        val hg = IntArray(72)
        for (i in 0 until 72) {
            val c = hp[i]
            hg[i] = (((c shr 16) and 0xff) * 299 + ((c shr 8) and 0xff) * 587 + (c and 0xff) * 114) / 1000
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (hg[y * 9 + x] > hg[y * 9 + x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return Sig(src, page, url, ref, hash, gray, bmp.width, bmp.height)
    }

    private fun align(cur: Array<Sig?>, alt: Array<Sig?>, th: Int): IntArray {
        val n = cur.size
        val m = alt.size
        val out = IntArray(n) { -1 }
        if (n == 0 || m == 0) return out
        val dp = Array(n + 1) { DoubleArray(m + 1) }
        val how = Array(n + 1) { ByteArray(m + 1) }
        for (i in 1..n) {
            for (j in 1..m) {
                var best = dp[i - 1][j]
                var dir: Byte = 1
                if (dp[i][j - 1] > best + 1e-9) { best = dp[i][j - 1]; dir = 2 }
                val aa = cur[i - 1]
                val bb = alt[j - 1]
                if (aa != null && bb != null) {
                    val d = java.lang.Long.bitCount(aa.hash xor bb.hash)
                    if (d <= th && aspectOk(aa, bb)) {
                        val cand = dp[i - 1][j - 1] + 2.0 + (th - d) / 64.0
                        if (cand > best + 1e-9) { best = cand; dir = 3 }
                    }
                }
                dp[i][j] = best
                how[i][j] = dir
            }
        }
        var i = n
        var j = m
        while (i > 0 && j > 0) {
            when (how[i][j].toInt()) {
                3 -> { out[i - 1] = j - 1; i--; j-- }
                1 -> i--
                2 -> j--
                else -> { i--; j-- }
            }
        }
        return out
    }

    private fun aspectOk(a: Sig, b: Sig): Boolean {
        val ra = a.w.toDouble() / Math.max(1, a.h)
        val rb = b.w.toDouble() / Math.max(1, b.h)
        return Math.abs(ra - rb) <= 0.16 * Math.max(ra, rb)
    }

    private fun pickMedoid(group: List<Sig>, cur: Sig): Int {
        val n = group.size
        val scores = DoubleArray(n)
        for (i in 0 until n) {
            var sum = 0.0
            for (j in 0 until n) if (i != j) sum += diff(group[i], group[j])
            scores[i] = sum / (n - 1)
        }
        var best = 0
        for (i in 1 until n) if (scores[i] < scores[best]) best = i
        // 当前页与最优差异很小时倾向保留当前页，避免正常页面无意义来回切换
        for (i in 0 until n) {
            if (group[i] === cur) {
                if (scores[i] <= scores[best] * 1.05 + 0.15) return 0
            }
        }
        return group[best].src
    }

    private fun diff(a: Sig, b: Sig): Double {
        val n = Math.min(a.gray.size, b.gray.size)
        if (n == 0) return 0.0
        var s = 0.0
        for (i in 0 until n) s += Math.abs(a.gray[i] - b.gray[i])
        return s / n
    }

    private fun buildCurrentPart(
        a: MainActivity,
        bookUrl: String,
        chUrl: String,
        ordered: List<String>,
        forceCached: Boolean,
        curImages: JSONArray
    ): Part? {
        val book = a.currentBook ?: return null
        val currentSource = a.currentSource
        val priority = ordered.indexOf(currentSource).let { if (it < 0) 0 else it }
        var cached = false
        try { cached = DownloadLogic.isChapterDone(a, bookUrl, chUrl) } catch (e: Exception) { }
        if (cached) {
            val dir = AppUtils.offlineChapterDir(a, bookUrl, chUrl)
            val pics = ArrayList<File>()
            val files = dir.listFiles()
            if (files != null) {
                for (f in files) {
                    val n = f.name
                    if (n.endsWith(".jpg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".jpeg")) pics.add(f)
                }
            }
            pics.sortWith(Comparator { x, y -> Integer.compare(AppUtils.num(x.name), AppUtils.num(y.name)) })
            if (pics.isNotEmpty()) {
                val urls = pics.map { "file://" + it.absolutePath }
                return Part(currentSource, "", urls, priority, true)
            }
        }
        if (forceCached) {
            val imgs = JSONArray(curImages.toString())
            if (imgs.length() > 0) {
                val urls = ArrayList<String>()
                for (i in 0 until imgs.length()) urls.add(imgs.optString(i, ""))
                if (urls.none { it.isEmpty() }) return Part(currentSource, "", urls, priority, true)
            }
        }
        var images: JSONArray = JSONArray(curImages.toString())
        var ref = book.optString("ref", "")
        try {
            val r = if (currentSource == Bzmanga.SOURCE) Bzmanga.content(chUrl)
                    else a.store.sources.find(currentSource)?.let { a.store.sources.content(it, chUrl) }
            val arr = r?.optJSONArray("images")
            if (arr != null && arr.length() > 0) {
                images = arr
                val rr = r.optString("ref", "")
                if (rr.isNotEmpty()) ref = rr
            } else images = JSONArray(curImages.toString())
        } catch (e: Exception) {
            images = JSONArray(curImages.toString())
        }
        if (images.length() == 0) return null
        val urls = ArrayList<String>()
        for (i in 0 until images.length()) urls.add(images.optString(i, ""))
        if (urls.any { it.isEmpty() }) return null
        return Part(currentSource, ref, urls, priority, true)
    }

    private fun findAlternates(
        a: MainActivity,
        names: List<String>,
        chName: String,
        ordered: List<String>,
        limit: Int
    ): List<Part> {
        val book = a.currentBook ?: return emptyList()
        val title = book.optString("name", "")
        if (title.isEmpty() || names.isEmpty()) return emptyList()
        val query = simplify(title)
        val bookKey = book.optString("url", "") + "|" + title
        val key = chapterKey(chName)
        val searchCores = alignThreadCount(a)
        val pool = Executors.newFixedThreadPool(Math.min(searchCores, names.size))
        try {
            // 第一阶段只解析章节 URL；同一本书的源搜索/目录会进入 30 分钟内缓存。
            val futures1 = ArrayList<java.util.concurrent.Future<AltTarget?>>()
            for (nm in names) {
                val pri = ordered.indexOf(nm).let { if (it < 0) 999 else it }
                futures1.add(pool.submit(Callable<AltTarget?> {
                    try {
                        val sc = a.store.sources.find(nm) ?: return@Callable null
                        val toc = sourceTocCached(a, sc, nm, title, query, bookKey)
                        for (i in 0 until toc.length()) {
                            val c = toc.optJSONObject(i) ?: continue
                            if (chapterKey(c.optString("name", "")) == key) {
                                val u = c.optString("url", "")
                                if (u.isNotEmpty()) return@Callable AltTarget(nm, u, pri)
                            }
                        }
                        null
                    } catch (e: Exception) {
                        log(a, "alt $nm resolve failed: " + (e.message ?: ""))
                        null
                    }
                }))
            }
            val targets = ArrayList<AltTarget>()
            for (f in futures1) {
                try {
                    val t = f.get(90, TimeUnit.SECONDS)
                    if (t != null) targets.add(t)
                } catch (e: Exception) {
                    try { f.cancel(true) } catch (x: Exception) { }
                }
            }
            targets.sortWith(Comparator { x, y -> Integer.compare(x.priority, y.priority) })
            val takeN = minOf(targets.size, (limit + 2).coerceAtLeast(1))
            val selected = targets.subList(0, takeN)
            // 第二阶段只拉取优先级最高的一批源图片；其余源只解析了目录，避免白下载。
            val futures2 = ArrayList<java.util.concurrent.Future<Part?>>()
            for (t in selected) {
                futures2.add(pool.submit(Callable<Part?> {
                    try {
                        val sc = a.store.sources.find(t.source) ?: return@Callable null
                        val r = a.store.sources.content(sc, t.chapterUrl)
                        val imgs = r.optJSONArray("images") ?: return@Callable null
                        if (imgs.length() == 0) return@Callable null
                        val urls = ArrayList<String>()
                        for (i in 0 until imgs.length()) {
                            val u = imgs.optString(i, "")
                            if (u.isNotEmpty()) urls.add(u)
                        }
                        if (urls.isEmpty()) return@Callable null
                        val ref = r.optString("ref", sc.optString("ref", sc.optString("base", "")))
                        Part(t.source, ref, urls, t.priority, false)
                    } catch (e: Exception) {
                        log(a, "alt ${t.source} content failed: " + (e.message ?: ""))
                        null
                    }
                }))
            }
            val out = ArrayList<Part>()
            for (f in futures2) {
                try {
                    val p = f.get(90, TimeUnit.SECONDS)
                    if (p != null) out.add(p)
                } catch (e: Exception) {
                    try { f.cancel(true) } catch (x: Exception) { }
                }
            }
            out.sortWith(Comparator { x, y -> Integer.compare(x.priority, y.priority) })
            log(a, "search " + names + " -> " + out.map { it.source } +
                " (find ${targets.size}, fetch ${selected.size})")
            return out
        } finally {
            pool.shutdownNow()
        }
    }

    private fun sourceTocCached(
        a: MainActivity,
        sc: JSONObject,
        nm: String,
        title: String,
        query: String,
        bookKey: String
    ): JSONArray {
        val cacheKey = nm + "|" + bookKey
        val now = System.currentTimeMillis()
        val cached = tocCache[cacheKey]
        if (cached != null && now - cached.ts <= TOC_CACHE_MS) return cached.toc
        var hits = try { a.store.sources.search(sc, query) } catch (e: Exception) { JSONArray() }
        if (hits.length() == 0 && query != title) {
            hits = try { a.store.sources.search(sc, title) } catch (e: Exception) { JSONArray() }
        }
        var best: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until hits.length()) {
            val o = hits.optJSONObject(i) ?: continue
            val score = titleScore(title, o.optString("name", ""))
            if (score > bestScore) { bestScore = score; best = o }
        }
        val toc = if (best != null && bestScore >= TITLE_THRESHOLD) {
            AppUtils.sortChapters(a.store.sources.toc(sc, best.optString("url", "")))
        } else {
            JSONArray()
        }
        if (tocCache.size > 160) {
            try { tocCache.entries.removeIf { now - it.value.ts > TOC_CACHE_MS } } catch (e: Exception) { }
        }
        tocCache[cacheKey] = CachedToc(toc, now)
        return toc
    }

    /** 批量对齐前先把当前书的各源目录预热进缓存，避免多个章节线程重复搜同一本书。 */
    private fun prewarmTocs(a: MainActivity) {
        val book = a.currentBook ?: return
        val title = book.optString("name", "")
        if (title.isEmpty()) return
        val query = simplify(title)
        val bookKey = book.optString("url", "") + "|" + title
        val names = orderedSourceNames(a).filter { it != a.currentSource }
        if (names.isEmpty()) return
        val cores = alignThreadCount(a)
        val pool = Executors.newFixedThreadPool(minOf(cores, names.size))
        try {
            val futures = ArrayList<java.util.concurrent.Future<Unit>>()
            for (nm in names) {
                futures.add(pool.submit(Callable<Unit> {
                    try {
                        val sc = a.store.sources.find(nm)
                        if (sc != null) sourceTocCached(a, sc, nm, title, query, bookKey)
                    } catch (e: Exception) { }
                }))
            }
            for (f in futures) {
                try { f.get(90, TimeUnit.SECONDS) } catch (e: Exception) {
                    try { f.cancel(true) } catch (x: Exception) { }
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun simplify(s: String): String {
        return s.map { TRAD[it] ?: it }.joinToString("")
    }

    private fun orderedSourceNames(a: MainActivity): List<String> {
        val arr = a.store.sources.list()
        val raw = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            raw.add(o.optString("name"))
        }
        val out = ArrayList<String>()
        val ord = a.store.sources.order()
        for (i in 0 until ord.length()) {
            val n = ord.optString(i)
            if (raw.contains(n) && !out.contains(n)) out.add(n)
        }
        for (n in raw) if (!out.contains(n)) out.add(n)
        return out
    }

    private fun titleScore(a: String, b: String): Double {
        val x = normTitle(a)
        val y = normTitle(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.contains(y) || y.contains(x)) {
            val l = Math.min(x.length, y.length).toDouble() / Math.max(x.length, y.length)
            return 0.86 + 0.08 * l
        }
        val d = editDistance(x, y)
        return 1.0 - d.toDouble() / Math.max(x.length, y.length)
    }

    private fun editDistance(a: String, b: String): Int {
        val n = a.length
        val m = b.length
        if (n == 0) return m
        if (m == 0) return n
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            val ca = a[i - 1]
            for (j in 1..m) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    private fun normTitle(s: String): String {
        var t = s.trim().lowercase()
        t = t.map { TRAD[it] ?: it }.joinToString("")
        t = t.replace(Regex("[^\\p{L}\\p{N}]"), "")
        t = Regex("\\d+").replace(t) { m -> m.value.trimStart('0').ifEmpty { "0" } }
        return t
    }

    private fun chapterKey(s: String): String {
        var t = s.trim().lowercase()
        t = t.map { TRAD[it] ?: it }.joinToString("")
        t = t.replace("回", "话").replace("話", "话")
        t = t.replace(Regex("[^\\p{L}\\p{N}]"), "")
        t = Regex("\\d+").replace(t) { m -> m.value.trimStart('0').ifEmpty { "0" } }
        return t
    }
}
