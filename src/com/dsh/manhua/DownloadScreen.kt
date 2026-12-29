package com.dsh.manhua

import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * 离线缓存页：
 * - 顶部是“有 N 个任务正在进行”的可展开区域，展开后显示进度、取消；
 * - 下面是“已缓存”书籍列表；
 * - 页面中部有三个按钮：多源对齐、本地大模型（去广告/清晰增强）、同时下载数量。
 */
object DownloadScreen {
    private data class CachedNovel(
        val hash: String,
        val name: String,
        val count: Int,
        val bytes: Long,
        val ts: Long,
        val item: org.json.JSONObject?
    )

    private var activeExpanded = false
    private var activeBox: LinearLayout? = null
    private var cachedBox: LinearLayout? = null
    private var concurrencyBtn: Button? = null
    private var cachedBooks: List<OfflineLibrary.Book> = emptyList()
    private var cachedNovels: List<CachedNovel> = emptyList()
    private var currentPage: View? = null
    private var cachedLoaded = false
    private var scanGeneration = 0
    private var runningLast = -1

    @JvmStatic
    fun showDownloads(a: MainActivity) {
        a.navLevel = 1
        activeExpanded = false
        runningLast = -1
        cachedBooks = emptyList()
        cachedNovels = emptyList()
        cachedLoaded = false
        scanGeneration++

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)

        val bar = UiKit.row(a)
        bar.setBackgroundColor(Theme.bg)
        bar.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 8f), UiKit.dp(a, 10f), UiKit.dp(a, 6f))
        val back = UiKit.text(a, "‹", 24f, Theme.text)
        back.setPadding(UiKit.dp(a, 4f), 0, UiKit.dp(a, 10f), 0)
        back.setOnClickListener { a.showShelf(null) }
        bar.addView(back)
        bar.addView(
            UiKit.text(a, "离线缓存", 18f, Theme.text),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        page.addView(bar)

        val sv = ScrollView(a)
        val content = LinearLayout(a)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(UiKit.dp(a, 12f), 0, UiKit.dp(a, 12f), UiKit.dp(a, 20f))
        sv.addView(content)
        page.addView(
            sv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        )

        activeBox = LinearLayout(a)
        activeBox!!.orientation = LinearLayout.VERTICAL
        content.addView(activeBox)

        val actions = UiKit.row(a)
        val actionsLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        actionsLp.topMargin = UiKit.dp(a, 10f)
        actionsLp.bottomMargin = UiKit.dp(a, 4f)
        content.addView(actions, actionsLp)

        val vlm = UiKit.smallButton(a, "多源对齐", true)
        vlm.isSingleLine = true
        val vlmLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        vlmLp.marginEnd = UiKit.dp(a, 4f)
        vlm.setOnClickListener {
            val books = if (cachedBooks.isNotEmpty()) cachedBooks else try {
                OfflineLibrary.scan(a)
            } catch (e: Exception) { emptyList() }
            MultiSourceClean.openCachedPicker(a, books)
        }
        actions.addView(vlm, vlmLp)

        val modelBtn = UiKit.smallButton(a, "本地大模型", true)
        modelBtn.isSingleLine = true
        val modelLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        modelLp.marginStart = UiKit.dp(a, 4f)
        modelLp.marginEnd = UiKit.dp(a, 4f)
        modelBtn.setOnClickListener {
            val books = if (cachedBooks.isNotEmpty()) cachedBooks else try {
                OfflineLibrary.scan(a)
            } catch (e: Exception) { emptyList() }
            MultiSourceClean.openAdCleanPicker(a, books)
        }
        actions.addView(modelBtn, modelLp)

        val conc = UiKit.smallButton(a, "同时下载 ${a.downloadConcurrency()}", false)
        conc.isSingleLine = true
        val concLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        concLp.marginStart = UiKit.dp(a, 4f)
        conc.setOnClickListener { a.pickConcurrency() }
        actions.addView(conc, concLp)
        concurrencyBtn = conc

        val adHint = UiKit.text(a, "本地大模型：跨源去广告/二维码，优先选更清晰版本并做画质增强", 11.5f, Theme.dim)
        val adHintLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        adHintLp.topMargin = UiKit.dp(a, 2f)
        adHintLp.bottomMargin = UiKit.dp(a, 2f)
        content.addView(adHint, adHintLp)

        content.addView(UiKit.sectionTitle(a, "已缓存"))
        cachedBox = LinearLayout(a)
        cachedBox!!.orientation = LinearLayout.VERTICAL
        content.addView(cachedBox)

        a.showPage(page)
        currentPage = page
        refreshActive(a)

        cachedBox!!.addView(
            UiKit.text(a, "正在读取已缓存内容…", 13.5f, Theme.dim).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(a, 30f), 0, 0)
            }
        )
        loadCached(a, page)

        val tick = arrayOfNulls<Runnable>(1)
        tick[0] = Runnable {
            val top = a.stack?.getChildAt(0)
            if (top !== page) return@Runnable
            refreshActive(a)
            val nowRunning = countRunning(a)
            if (runningLast != -1 && nowRunning != runningLast) {
                loadCached(a, page)
            }
            runningLast = nowRunning
            concurrencyBtn?.text = "同时下载 ${a.downloadConcurrency()}"
            a.ui.postDelayed(tick[0]!!, 700)
        }
        runningLast = countRunning(a)
        a.ui.postDelayed(tick[0]!!, 700)
    }

    private fun loadCached(a: MainActivity, page: View) {
        val gen = ++scanGeneration
        if (cachedLoaded) {
            // 保留旧列表，后台刷新后再替换，避免闪空。
        } else {
            cachedBox?.removeAllViews()
            cachedBox?.addView(
                UiKit.text(a, "正在读取已缓存内容…", 13.5f, Theme.dim).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, UiKit.dp(a, 30f), 0, 0)
                }
            )
        }
        Thread {
            val books = try { OfflineLibrary.scan(a) } catch (e: Exception) { emptyList() }
            val novels = try { scanNovels(a) } catch (e: Exception) { emptyList() }
            a.ui.post {
                if (gen != scanGeneration) return@post
                if (a.stack?.getChildAt(0) !== page) return@post
                cachedBooks = books
                cachedNovels = novels
                cachedLoaded = true
                fillCached(a, page)
            }
        }.start()
    }

    /** 扫描小说离线目录：每本书一个 hash 目录，统计已缓存的正文 txt。 */
    private fun scanNovels(a: MainActivity): List<CachedNovel> {
        val root = AppUtils.novelOfflineDir(a)
        val dirs = root.listFiles() ?: return emptyList()
        val shelfByHash = HashMap<String, org.json.JSONObject>()
        try {
            val sh = a.store.novelShelf()
            for (i in 0 until sh.length()) {
                val o = sh.optJSONObject(i) ?: continue
                shelfByHash[Store.bookHash(o.optString("url", ""))] = o
            }
        } catch (e: Exception) { }
        val out = ArrayList<CachedNovel>()
        for (bd in dirs) {
            if (!bd.isDirectory) continue
            var count = 0
            var bytes = 0L
            var ts = 0L
            val fs = bd.listFiles() ?: continue
            for (f in fs) {
                if (!f.isFile) continue
                val chapterTxt = f.name.endsWith(".txt") && f.name != "failed.txt"
                if (chapterTxt && f.length() > 20) count++
                if (f.name != "failed.txt") bytes += f.length()
                if (chapterTxt && f.lastModified() > ts) ts = f.lastModified()
            }
            if (count == 0) continue
            val sh = shelfByHash[bd.name]
            val nm = sh?.optString("name", "")?.ifEmpty { null } ?: "未收藏的小说"
            out.add(CachedNovel(bd.name, nm, count, bytes, ts, sh))
        }
        out.sortWith(Comparator { x, y -> java.lang.Long.compare(y.ts, x.ts) })
        return out
    }

    private fun refreshActive(a: MainActivity) {
        val box = activeBox ?: return
        box.removeAllViews()
        val snapshot: List<MainActivity.DownJob>
        synchronized(a.downJobs) { snapshot = ArrayList(a.downJobs) }
        val running = snapshot.filter { it.running }
        val failed = snapshot.filter { !it.running && it.failed > 0 }
        val novelRunning = a.novelDlRunning
        val shown = ArrayList<MainActivity.DownJob>()
        shown.addAll(running)
        shown.addAll(failed)
        if (shown.isEmpty() && !novelRunning) return

        val header = LinearLayout(a)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
        header.setPadding(UiKit.dp(a, 16f), UiKit.dp(a, 14f), UiKit.dp(a, 14f), UiKit.dp(a, 14f))
        header.isClickable = true
        val runningCount = running.size + if (novelRunning) 1 else 0
        val title = if (runningCount > 0) {
            "有${runningCount}个任务正在进行" + if (failed.isNotEmpty()) " · ${failed.size}个失败" else ""
        } else {
            "有${failed.size}个下载任务未完成"
        }
        header.addView(
            UiKit.text(a, title, 15f, Theme.text),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(UiKit.text(a, if (activeExpanded) "▾" else "▸", 16f, Theme.dim))
        header.setOnClickListener {
            activeExpanded = !activeExpanded
            refreshActive(a)
        }
        val hlp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        hlp.bottomMargin = UiKit.dp(a, 8f)
        box.addView(header, hlp)

        if (!activeExpanded) return
        if (novelRunning) {
            val card = LinearLayout(a)
            card.orientation = LinearLayout.VERTICAL
            card.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
            card.setPadding(UiKit.dp(a, 14f), UiKit.dp(a, 12f), UiKit.dp(a, 14f), UiKit.dp(a, 12f))

            val h = UiKit.row(a)
            h.addView(
                UiKit.text(a, "《${a.novelDlName}》 · 小说", 14.5f, Theme.text),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            h.addView(UiKit.text(a, "下载中", 12f, Theme.accent))
            card.addView(h)

            val total = Math.max(1, a.novelDlTotal)
            val pb = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
            pb.max = total
            pb.progress = a.novelDlDone.coerceIn(0, total)
            pb.setPadding(0, UiKit.dp(a, 10f), 0, 0)
            card.addView(
                pb,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(a, 8f))
            )

            val f = UiKit.row(a)
            f.setPadding(0, UiKit.dp(a, 8f), 0, 0)
            f.addView(
                UiKit.text(
                    a,
                    "${a.novelDlDone} / ${a.novelDlTotal} 章" + (if (a.novelDlFailed > 0) " · 失败 ${a.novelDlFailed}" else ""),
                    12f, Theme.dim
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            val stop = UiKit.text(a, "停止", 12f, Theme.danger)
            stop.setPadding(UiKit.dp(a, 10f), 0, 0, 0)
            stop.setOnClickListener {
                a.novelDlRunning = false
                a.toast("已停止小说下载（已下的章节保留）")
                refreshActive(a)
            }
            f.addView(stop)
            card.addView(f)

            val clp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            clp.bottomMargin = UiKit.dp(a, 10f)
            box.addView(card, clp)
        }
        for (j in shown) {
            val card = LinearLayout(a)
            card.orientation = LinearLayout.VERTICAL
            card.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
            card.setPadding(UiKit.dp(a, 14f), UiKit.dp(a, 12f), UiKit.dp(a, 14f), UiKit.dp(a, 12f))

            val h = UiKit.row(a)
            h.addView(
                UiKit.text(a, j.name ?: "", 14.5f, Theme.text),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            val stTxt = if (j.running) "下载中" else if (j.failed > 0) "失败 ${j.failed}" else "已完成"
            h.addView(
                UiKit.text(
                    a, stTxt, 12f,
                    if (j.running) Theme.accent else if (j.failed > 0) Theme.danger else Theme.ok
                )
            )
            card.addView(h)

            val pb = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
            pb.max = j.total
            pb.progress = j.done
            pb.setPadding(0, UiKit.dp(a, 10f), 0, 0)
            card.addView(
                pb,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(a, 8f))
            )

            val f = UiKit.row(a)
            f.setPadding(0, UiKit.dp(a, 8f), 0, 0)
            f.addView(
                UiKit.text(a, "${j.done} / ${j.total} 章", 12f, Theme.dim),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            if (j.running) {
                val cx = UiKit.text(a, "取消", 12f, Theme.danger)
                cx.setPadding(UiKit.dp(a, 10f), 0, 0, 0)
                cx.setOnClickListener { cancelJob(a, j) }
                f.addView(cx)
            } else {
                val rm = UiKit.text(a, "清除记录", 12f, Theme.accent)
                rm.setPadding(UiKit.dp(a, 10f), 0, 0, 0)
                rm.setOnClickListener {
                    synchronized(a.downJobs) { a.downJobs.remove(j) }
                    a.persistJobs()
                    showDownloads(a)
                }
                f.addView(rm)
            }
            card.addView(f)

            val clp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            clp.bottomMargin = UiKit.dp(a, 10f)
            box.addView(card, clp)
        }
    }

    private fun countRunning(a: MainActivity): Int {
        var n = if (a.novelDlRunning) 1 else 0
        synchronized(a.downJobs) {
            for (j in a.downJobs) if (j.running) n++
        }
        return n
    }

    private fun fillCached(a: MainActivity, page: View) {
        val box = cachedBox ?: return
        box.removeAllViews()
        if (cachedBooks.isEmpty() && cachedNovels.isEmpty()) {
            val empty = UiKit.text(
                a,
                "还没有已缓存的章节\n在漫画或小说详情页点「离线」下载后会显示在这里\n左滑卡片可删除单本离线缓存",
                13.5f, Theme.dim
            )
            empty.gravity = Gravity.CENTER
            empty.setPadding(0, UiKit.dp(a, 30f), 0, 0)
            box.addView(empty)
            return
        }
        var comicChapters = 0
        for (b in cachedBooks) comicChapters += b.chapters.size
        var novelChapters = 0
        for (n in cachedNovels) novelChapters += n.count
        val parts = ArrayList<String>()
        if (cachedBooks.isNotEmpty()) parts.add("漫画 ${cachedBooks.size} 本 · $comicChapters 话")
        if (cachedNovels.isNotEmpty()) parts.add("小说 ${cachedNovels.size} 本 · $novelChapters 章")
        val summary = UiKit.text(a, parts.joinToString(" / ") + "\n左滑卡片可删除单本离线缓存", 12f, Theme.dim)
        summary.setPadding(0, UiKit.dp(a, 4f), 0, UiKit.dp(a, 8f))
        box.addView(summary)

        if (cachedBooks.isNotEmpty()) {
            val sh = UiKit.text(a, "漫画 · ${cachedBooks.size} 本", 12f, Theme.accent)
            sh.setPadding(0, UiKit.dp(a, 2f), 0, UiKit.dp(a, 6f))
            box.addView(sh)
            for (book in cachedBooks) {
                val card = LinearLayout(a)
                card.orientation = LinearLayout.HORIZONTAL
                card.gravity = Gravity.CENTER_VERTICAL
                card.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
                card.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 10f), UiKit.dp(a, 12f), UiKit.dp(a, 10f))

                val iv = ImageView(a)
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.background = UiKit.roundBg(a, Theme.bg2, UiKit.dp(a, 6f).toFloat())
                val ivLp = LinearLayout.LayoutParams(UiKit.dp(a, 82f), UiKit.dp(a, 108f))
                card.addView(iv, ivLp)
                setLocalCover(a, iv, book)

                val col = LinearLayout(a)
                col.orientation = LinearLayout.VERTICAL
                col.setPadding(UiKit.dp(a, 12f), 0, 0, 0)
                val title = UiKit.text(a, book.name, 15.5f, Theme.text)
                title.maxLines = 1
                title.ellipsize = android.text.TextUtils.TruncateAt.END
                col.addView(title)

                val status = UiKit.text(a, "已缓存${book.chapters.size}话", 13f, Theme.dim)
                status.setPadding(0, UiKit.dp(a, 7f), 0, 0)
                col.addView(status)

                val size = UiKit.text(a, OfflineLibrary.sizeText(book.bytes), 12f, Theme.dim)
                size.setPadding(0, UiKit.dp(a, 6f), 0, 0)
                col.addView(size)

                card.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(UiKit.text(a, "›", 20f, Theme.dim))

                card.isClickable = true
                card.setOnClickListener {
                    if (book.url.isEmpty()) {
                        a.toast("这本书缺少链接，暂时只能查看缓存")
                        return@setOnClickListener
                    }
                    val item = org.json.JSONObject()
                    try {
                        item.put("url", book.url)
                        item.put("source", book.source)
                        item.put("name", book.name)
                        item.put("cover", book.cover)
                        item.put("ref", book.ref)
                    } catch (e: Exception) { }
                    OpenLogic.openDetail(a, item)
                }

                val wrap = SwipeDeleteRow(a, card) { deleteComic(a, book, page) }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.bottomMargin = UiKit.dp(a, 10f)
                box.addView(wrap, lp)
            }
        }

        if (cachedNovels.isNotEmpty()) {
            val sh = UiKit.text(a, "小说 · ${cachedNovels.size} 本", 12f, Theme.accent)
            sh.setPadding(0, UiKit.dp(a, 6f), 0, UiKit.dp(a, 6f))
            box.addView(sh)
            for (novel in cachedNovels) {
                val card = LinearLayout(a)
                card.orientation = LinearLayout.HORIZONTAL
                card.gravity = Gravity.CENTER_VERTICAL
                card.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
                card.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 10f), UiKit.dp(a, 12f), UiKit.dp(a, 10f))

                val cover = novel.item?.optString("cover", "") ?: ""
                val ref = novel.item?.optString("ref", "") ?: ""
                val thumb = LinearLayout(a)
                thumb.orientation = LinearLayout.VERTICAL
                thumb.gravity = Gravity.CENTER
                thumb.background = UiKit.roundBg(a, Theme.bg2, UiKit.dp(a, 6f).toFloat())
                thumb.clipToOutline = true
                if (cover.isNotEmpty()) {
                    val iv = ImageView(a)
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    thumb.addView(
                        iv,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                    a.loader.load(cover, ref, iv, 0)
                } else {
                    thumb.addView(UiKit.text(a, "小说", 15f, Theme.dim))
                }
                card.addView(thumb, LinearLayout.LayoutParams(UiKit.dp(a, 82f), UiKit.dp(a, 108f)))

                val col = LinearLayout(a)
                col.orientation = LinearLayout.VERTICAL
                col.setPadding(UiKit.dp(a, 12f), 0, 0, 0)
                val title = UiKit.text(a, novel.name, 15.5f, Theme.text)
                title.maxLines = 1
                title.ellipsize = android.text.TextUtils.TruncateAt.END
                col.addView(title)

                val statusText = "已缓存${novel.count}章" + if (novel.item == null) " · 未收藏" else ""
                val status = UiKit.text(a, statusText, 13f, Theme.dim)
                status.setPadding(0, UiKit.dp(a, 7f), 0, 0)
                col.addView(status)

                val size = UiKit.text(a, OfflineLibrary.sizeText(novel.bytes), 12f, Theme.dim)
                size.setPadding(0, UiKit.dp(a, 6f), 0, 0)
                col.addView(size)

                card.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(UiKit.text(a, "›", 20f, Theme.dim))

                card.isClickable = true
                card.setOnClickListener {
                    val item = novel.item
                    if (item == null || item.optString("url", "").isEmpty()) {
                        a.toast("这本书不在小说书架，只能左滑删除离线内容")
                    } else {
                        OpenLogic.openNovel(a, item)
                    }
                }

                val wrap = SwipeDeleteRow(a, card) { deleteNovel(a, novel, page) }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.bottomMargin = UiKit.dp(a, 10f)
                box.addView(wrap, lp)
            }
        }
    }

    private fun deleteComic(a: MainActivity, book: OfflineLibrary.Book, page: View) {
        cachedBooks = cachedBooks.filter { it.hash != book.hash }
        fillCached(a, page)
        val name = book.name
        val hash = book.hash
        val urlHash = if (book.url.isEmpty()) hash else Store.bookHash(book.url)
        Thread {
            var ok = true
            try {
                AppUtils.deleteTree(File(AppUtils.offlineDir(a), hash))
                CleanStore.deleteBook(a, hash)
                if (urlHash != hash) CleanStore.deleteBook(a, urlHash)
                AppUtils.deleteTree(File(a.store.imgDir, hash))
                if (urlHash != hash) AppUtils.deleteTree(File(a.store.imgDir, urlHash))
                a.loader.clear()
            } catch (e: Exception) { ok = false }
            a.ui.post {
                a.toast(if (ok) "已删除《$name》的离线内容" else "删除《$name》失败")
                if (currentPage === page) loadCached(a, page)
            }
        }.start()
    }

    private fun deleteNovel(a: MainActivity, novel: CachedNovel, page: View) {
        cachedNovels = cachedNovels.filter { it.hash != novel.hash }
        fillCached(a, page)
        val name = novel.name
        val hash = novel.hash
        Thread {
            var ok = true
            try {
                AppUtils.deleteTree(File(AppUtils.novelOfflineDir(a), hash))
            } catch (e: Exception) { ok = false }
            a.ui.post {
                a.toast(if (ok) "已删除小说《$name》的离线内容" else "删除小说《$name》失败")
                if (currentPage === page) loadCached(a, page)
            }
        }.start()
    }

    private fun setLocalCover(a: MainActivity, iv: ImageView, book: OfflineLibrary.Book) {
        var first: File? = null
        val ch = book.chapters.firstOrNull()
        if (ch != null) {
            val fs = ch.dir.listFiles()
            if (fs != null) {
                val pics = fs.filter {
                    it.isFile && (it.name.endsWith(".jpg") || it.name.endsWith(".jpeg") ||
                        it.name.endsWith(".png") || it.name.endsWith(".webp"))
                }
                if (pics.isNotEmpty()) first = pics.minWithOrNull(Comparator { x, y -> Integer.compare(AppUtils.num(x.name), AppUtils.num(y.name)) })
            }
        }
        if (first == null && book.cover.isNotEmpty()) {
            a.loader.load(book.cover, book.ref, iv, 0)
            return
        }
        if (first == null) return
        val file = first
        val tag = "offline-cover:" + file.absolutePath
        iv.tag = tag
        Thread {
            val o = BitmapFactory.Options()
            o.inSampleSize = 4
            val bmp = try { BitmapFactory.decodeFile(file.absolutePath, o) } catch (e: Exception) { null }
            if (bmp != null) {
                a.ui.post {
                    if (iv.tag == tag) iv.setImageBitmap(bmp)
                }
            }
        }.start()
    }

    @JvmStatic
    fun cancelJob(a: MainActivity, j: MainActivity.DownJob) {
        j.cancelled = true
        for (f in j.futures) {
            try { f.cancel(true) } catch (e: Exception) { }
        }
        j.running = false
        a.persistJobs()
        a.toast("已取消：${j.name}（已下的保留）")
        showDownloads(a)
    }
}
