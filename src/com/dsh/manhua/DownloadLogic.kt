package com.dsh.manhua

import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** 离线下载逻辑（Kotlin 重构）：漫画多选下载 / 小说离线 / 队列持久化与恢复 */
object DownloadLogic {

    /** 每次小说下载启动/替换时递增，避免停止后马上重下时旧线程改乱新任务进度。 */
    private val novelDlGeneration = AtomicLong(0)

    @JvmStatic
    fun downloadDialog(a: MainActivity) {
        val chs = a.currentChapters
        if (a.currentBook == null || chs == null || chs.length() == 0) { a.toast("还没有章节"); return }
        val n = chs.length()
        val names = arrayOfNulls<CharSequence>(n)
        val sel = BooleanArray(n)
        for (i in 0 until n) {
            val c = chs.optJSONObject(i)
            names[i] = if (c == null) "第${i + 1}话" else c.optString("name")
        }
        AlertDialog.Builder(a)
            .setTitle("选择要离线保存的章节")
            .setMultiChoiceItems(names, sel) { _, w, checked -> sel[w] = checked }
            .setPositiveButton("下载所选") { _, _ -> startDownload(a, sel) }
            .setNeutralButton("全选下载") { d, _ ->
                d?.dismiss()
                val all = BooleanArray(n) { true }
                AlertDialog.Builder(a)
                    .setTitle("下载全部章节？")
                    .setMessage("共 $n 章，已下载的会自动跳过。\n章节多时流量和时间都不少，确认继续？")
                    .setPositiveButton("全部下载") { _, _ -> startDownload(a, all) }
                    .setNegativeButton("取消", null).show()
            }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun downloadNovelDialog(a: MainActivity, book: JSONObject, chapters: JSONArray?) {
        if (chapters == null || chapters.length() == 0) { a.toast("还没有章节"); return }
        if (a.novelDlRunning) { a.toast("小说正在下载： ${a.novelDlDone}/${a.novelDlTotal}"); return }
        val n = chapters.length()
        var done = 0
        for (i in 0 until n) {
            val c = chapters.optJSONObject(i)
            if (c != null && AppUtils.novelChapterDone(a, book.optString("url"), c.optString("url"))) done++
        }
        val items = arrayOf("下载全部（$n 章）", "只下载未下载的（${n - done} 章）", "下载最近 100 章")
        AlertDialog.Builder(a)
            .setTitle("离线保存小说")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> startNovelDownload(a, book, chapters, 0, n - 1, true)
                    1 -> startNovelDownload(a, book, chapters, 0, n - 1, false)
                    else -> startNovelDownload(a, book, chapters, Math.max(0, n - 100), n - 1, false)
                }
            }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun startNovelDownload(a: MainActivity, book: JSONObject, chapters: JSONArray, from: Int, to: Int, overwrite: Boolean) {
        if (a.novelDlRunning) {
            a.toast("小说正在下载： ${a.novelDlDone}/${a.novelDlTotal}")
            return
        }
        val bookUrl = book.optString("url", "")
        val sid = book.optString("sid", "sq")
        val bname = book.optString("name", "")
        val threadCount = downloadConcurrency(a).coerceIn(1, 32)
        val gen = novelDlGeneration.incrementAndGet()
        a.novelDlRunning = true
        a.novelDlDone = 0
        a.novelDlFailed = 0
        a.novelDlTotal = Math.max(1, to - from + 1)
        a.novelDlName = bname
        a.toast("开始离线下载《$bname》共 ${a.novelDlTotal} 章（$threadCount 线程）")
        Thread {
            val active = { novelDlGeneration.get() == gen && a.novelDlRunning }
            val doneCnt = AtomicInteger(0)
            val failCnt = AtomicInteger(0)
            fun publish() {
                if (novelDlGeneration.get() == gen) {
                    a.novelDlDone = doneCnt.get()
                    a.novelDlFailed = failCnt.get()
                }
            }
            val next = AtomicInteger(from)
            val failed = ConcurrentLinkedQueue<Int>()
            val TH = threadCount
            val ws = arrayOfNulls<Thread>(TH)
            for (t in 0 until TH) {
                ws[t] = Thread {
                    while (active()) {
                        val i = next.getAndIncrement()
                        if (i > to) break
                        val ch = chapters.optJSONObject(i)
                        if (ch == null) { failCnt.incrementAndGet(); publish(); continue }
                        val cu = ch.optString("url", "")
                        val cn = ch.optString("name", "")
                        val f = AppUtils.novelOfflineFile(a, bookUrl, cu)
                        if (!overwrite && f.isFile && f.length() > 20) { doneCnt.incrementAndGet(); publish(); continue }
                        var ok = false
                        var attempt = 0
                        while (attempt < 2 && !ok && active()) {
                            try {
                                val text = Novels.content(sid, cu)
                                if (text != null && text.trim().length > 20) {
                                    f.parentFile?.mkdirs()
                                    val fo = FileOutputStream(f)
                                    fo.write((cn + "\n\n" + text).toByteArray(Charsets.UTF_8))
                                    fo.close()
                                    ok = true
                                    NovelHelpers.prefetchNovelImages(a, text)
                                }
                            } catch (e: Exception) { }
                            if (!ok) { try { Thread.sleep(700L * (attempt + 1)) } catch (e: Exception) { } }
                            attempt++
                        }
                        if (ok) { doneCnt.incrementAndGet() }
                        else { failCnt.incrementAndGet(); failed.add(i) }
                        publish()
                        try { Thread.sleep(120) } catch (e: Exception) { }
                        val d = doneCnt.get()
                        val t2 = a.novelDlTotal
                        val fl = failCnt.get()
                        if (d > 0 && (d % 20 == 0 || d + fl >= t2)) {
                            a.ui.post { a.toast("离线下载 $d/$t2" + (if (fl > 0) "，失败 $fl" else "")) }
                        }
                    }
                }
                ws[t]!!.start()
            }
            for (t in 0 until TH) { try { ws[t]?.join() } catch (e: Exception) { } }
            if (active() && failed.isNotEmpty()) {
                val rn = failed.size
                try {
                    val sb = StringBuilder()
                    for (fi in failed) {
                        val fc = chapters.optJSONObject(fi)
                        if (fc != null) sb.append(fc.optString("name", "")).append("\t").append(fc.optString("url", "")).append("\n")
                    }
                    val ff = File(File(AppUtils.novelOfflineDir(a), Store.bookHash(bookUrl)), "failed.txt")
                    ff.parentFile?.mkdirs()
                    val fo2 = FileOutputStream(ff)
                    fo2.write(sb.toString().toByteArray(Charsets.UTF_8))
                    fo2.close()
                } catch (e: Exception) { }
                a.ui.post { a.toast("补下 $rn 章…") }
                while (failed.isNotEmpty() && active()) {
                    val i = failed.poll() ?: break
                    val ch = chapters.optJSONObject(i) ?: continue
                    val cu = ch.optString("url", "")
                    val cn = ch.optString("name", "")
                    val f = AppUtils.novelOfflineFile(a, bookUrl, cu)
                    if (f.isFile && f.length() > 20) {
                        doneCnt.incrementAndGet(); failCnt.decrementAndGet(); publish(); continue
                    }
                    try {
                        val text = Novels.content(sid, cu)
                        if (text != null && text.trim().length > 20) {
                            f.parentFile?.mkdirs()
                            val fo = FileOutputStream(f)
                            fo.write((cn + "\n\n" + text).toByteArray(Charsets.UTF_8))
                            fo.close()
                            doneCnt.incrementAndGet(); failCnt.decrementAndGet(); publish()
                        }
                    } catch (e: Exception) { }
                    try { Thread.sleep(450) } catch (e: Exception) { }
                }
            }
            if (novelDlGeneration.get() == gen) {
                val stopped = !a.novelDlRunning
                a.novelDlRunning = false
                a.novelDlDone = doneCnt.get()
                a.novelDlFailed = failCnt.get()
                val done = a.novelDlDone
                val fail = a.novelDlFailed
                a.ui.post {
                    a.toast(
                        if (stopped) "《$bname》已停止：已下 $done 章" + (if (fail > 0) "，失败 $fail" else "")
                        else "《$bname》离线完成：$done 章" + (if (fail > 0) "，失败 $fail" else "")
                    )
                }
            }
        }.start()
    }

    @JvmStatic
    fun novelOfflineStat(a: MainActivity): LongArray {
        var n = 0L
        var b = 0L
        val books = AppUtils.novelOfflineDir(a).listFiles()
        if (books != null) for (bd in books) {
            if (!bd.isDirectory) continue
            val fs = bd.listFiles() ?: continue
            for (f in fs) if (f.isFile) { n++; b += f.length() }
        }
        return longArrayOf(n, b)
    }

    @JvmStatic
    fun persistJobs(a: MainActivity) {
        val out = JSONArray()
        synchronized(a.downJobs) {
            for (j in a.downJobs) {
                val o = JSONObject()
                try {
                    o.put("name", j.name)
                    o.put("url", j.url)
                    o.put("source", j.source)
                    o.put("ref", j.ref)
                    o.put("chapters", j.chapters)
                    o.put("done", j.done)
                    o.put("total", j.total)
                    o.put("failed", j.failed)
                    o.put("finished", !j.running)
                    out.put(o)
                } catch (e: Exception) { }
            }
        }
        a.store.saveDownloads(out)
    }

    @JvmStatic
    fun resumeJob(a: MainActivity, j: MainActivity.DownJob) {
        ensureDownPool(a)
        val book = JSONObject()
        try {
            book.put("url", j.url)
            book.put("ref", j.ref)
            book.put("name", j.name)
        } catch (e: Exception) { }
        val src = j.source
        for (i in 0 until j.chapters.length()) {
            val ch = j.chapters.optJSONObject(i) ?: continue
            if (isChapterDone(a, j.url, ch.optString("url"))) {
                synchronized(j) { j.done++ }
                continue
            }
            j.futures.add(a.downPool!!.submit {
                if (j.cancelled) return@submit
                var ok = false
                var attempt = 0
                while (attempt < 3 && !ok) {
                    if (j.cancelled || Thread.currentThread().isInterrupted) return@submit
                    try { ok = downloadOne(a, book, src, ch) } catch (e: Exception) { ok = false }
                    if (!ok && attempt < 2) {
                        try { Thread.sleep(1200L * (attempt + 1)) } catch (e: Exception) { }
                    }
                    attempt++
                }
                synchronized(j) {
                    if (ok) j.done++ else j.failed++
                    if (j.done + j.failed >= j.total) j.running = false
                }
                a.ui.post { persistJobs(a) }
            })
        }
        synchronized(j) { if (j.done + j.failed >= j.total) j.running = false }
    }

    /** 启动时恢复未完成的下载 */
    @JvmStatic
    fun restoreJobs(a: MainActivity) {
        val arr = a.store.loadDownloads()
        var any = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("finished", false)) continue
            val chs = o.optJSONArray("chapters") ?: continue
            if (chs.length() == 0) continue
            val j = a.DownJob()
            j.name = o.optString("name", "")
            j.url = o.optString("url", "")
            j.source = o.optString("source", Bzmanga.SOURCE)
            j.ref = o.optString("ref", "")
            j.chapters = chs
            j.total = chs.length()
            j.running = true
            synchronized(a.downJobs) { a.downJobs.add(0, j) }
            resumeJob(a, j)
            any = true
        }
        if (any) a.toast("继续上次未完成的下载")
    }

    @JvmStatic
    fun downloadConcurrency(a: MainActivity): Int {
        var n = a.store.conf().optInt("downloadConcurrency", 2)
        if (n < 1) n = 1
        if (n > 32) n = 32
        return n
    }

    @JvmStatic
    fun ensureDownPool(a: MainActivity) {
        val n = downloadConcurrency(a)
        if (a.downPool == null || a.downPoolSize != n) {
            a.downPool?.shutdown()
            a.downPool = Executors.newFixedThreadPool(n)
            a.downPoolSize = n
        }
    }

    /** 队列里还有活任务 */
    @JvmStatic
    fun hasActiveJobs(a: MainActivity): Boolean {
        for (j in a.downJobs) if (j.running) return true
        return false
    }

    @JvmStatic
    fun startDownload(a: MainActivity, sel: BooleanArray) {
        val cb = a.currentBook ?: return
        if (a.currentBookUrl.isEmpty()) return
        val todo = JSONArray()
        var skipped = 0
        val chs = a.currentChapters
        for (i in 0 until chs.length()) {
            if (!sel[i]) continue
            val ch = chs.optJSONObject(i) ?: continue
            if (isChapterDone(a, a.currentBookUrl, ch.optString("url"))) { skipped++; continue }
            todo.put(ch)
        }
        if (todo.length() == 0) {
            a.toast(if (skipped > 0) "选中的 $skipped 章已下载过" else "没选章节")
            return
        }
        val job = a.DownJob()
        job.name = cb.optString("name", "")
        job.url = a.currentBookUrl
        job.source = a.currentSource
        job.ref = cb.optString("ref", "")
        job.chapters = todo
        job.total = todo.length()
        job.running = true
        a.downJobs.add(0, job)
        persistJobs(a)

        ensureDownPool(a)
        val conc = downloadConcurrency(a)
        a.toast("已加入下载队列：${job.total} 章（同时 $conc 章）" + (if (skipped > 0) "，跳过已下 $skipped 章" else ""))

        val book = cb
        val src = a.currentSource
        for (i in 0 until todo.length()) {
            val ch = todo.optJSONObject(i) ?: continue
            job.futures.add(a.downPool!!.submit {
                if (job.cancelled) return@submit
                var ok = false
                var attempt = 0
                while (attempt < 3 && !ok) {
                    if (job.cancelled || Thread.currentThread().isInterrupted) return@submit
                    try { ok = downloadOne(a, book, src, ch) } catch (e: Exception) { ok = false }
                    if (!ok && attempt < 2) {
                        try { Thread.sleep(1200L * (attempt + 1)) } catch (e: Exception) { }
                    }
                    attempt++
                }
                synchronized(job) {
                    if (ok) job.done++ else job.failed++
                    if (job.done + job.failed >= job.total) job.running = false
                }
                a.ui.post { persistJobs(a) }
            })
        }
    }

    /** 某章是否已完整下载（有 meta.json 且图片数够） */
    @JvmStatic
    fun isChapterDone(a: MainActivity, bookUrl: String, chUrl: String): Boolean {
        try {
            val dir = AppUtils.offlineChapterDir(a, bookUrl, chUrl)
            val meta = File(dir, "meta.json")
            if (!meta.exists()) return false
            val m = JSONObject(Store.readAll(meta))
            val cnt = m.optInt("count", 0)
            if (cnt <= 0) return false
            var have = 0
            val fs = dir.listFiles()
            if (fs != null) for (f in fs) {
                val n = f.name
                if ((n.endsWith(".jpg") || n.endsWith(".png") || n.endsWith(".webp")) && f.length() > 512) have++
            }
            return have >= cnt
        } catch (e: Exception) { return false }
    }

    @JvmStatic
    fun downloadOne(a: MainActivity, book: JSONObject, src: String, ch: JSONObject): Boolean {
        try {
            val chUrl = ch.optString("url")
            if (isChapterDone(a, book.optString("url"), chUrl)) return true
            var imgs: JSONArray? = null
            if (Bzmanga.SOURCE == src) {
                imgs = Bzmanga.content(chUrl).optJSONArray("images")
            } else {
                val sc = a.store.sources.find(src)
                if (sc != null) imgs = a.store.sources.content(sc, chUrl).optJSONArray("images")
            }
            if (imgs == null || imgs.length() == 0) return false
            val dir = AppUtils.offlineChapterDir(a, book.optString("url"), chUrl)
            dir.mkdirs()
            val ref = book.optString("ref", "")
            for (i in 0 until imgs.length()) {
                if (Thread.currentThread().isInterrupted) return false
                val dst = File(dir, "${i + 1}.jpg")
                if (dst.exists() && dst.length() > 512) continue // 已下载的图不重复拉
                val data = AppUtils.fetchBytes(imgs.optString(i), ref)
                if (data != null && data.size > 512) Store.writeBytes(dst, data)
            }
            val meta = JSONObject()
            meta.put("name", ch.optString("name"))
            meta.put("count", imgs.length())
            meta.put("ts", System.currentTimeMillis())
            Store.write(File(dir, "meta.json"), meta.toString())
            return true
        } catch (e: Exception) { return false }
    }
}
