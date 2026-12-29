package com.dsh.manhua

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** 原生漫画阅读器（Kotlin 重构：界面/逻辑全部在 Kotlin，本类只保留状态与入口转发） */
class MainActivity : Activity() {

    /* ---- 配色（随主题刷新） ---- */
    @JvmField var BG: Int = 0xFF0F1115.toInt()
    @JvmField var BG2: Int = 0xFF171A21.toInt()
    @JvmField var CARD: Int = 0xFF1C2029.toInt()
    @JvmField var LINE: Int = 0xFF2A2F3A.toInt()
    @JvmField var TEXT: Int = 0xFFE8EAF0.toInt()
    @JvmField var TEXT2: Int = 0xFFC3C9D8.toInt()
    @JvmField var DIM: Int = 0xFF98A0B3.toInt()
    @JvmField var ACCENT: Int = 0xFF4F8CFF.toInt()

    lateinit var store: Store
    lateinit var loader: ImageLoader
    @JvmField var root: FrameLayout? = null
    @JvmField var stack: LinearLayout? = null
    @JvmField var pool: ExecutorService = Executors.newFixedThreadPool(3)
    @JvmField var downPool: ExecutorService? = null
    @JvmField var downPoolSize: Int = 0
    @JvmField val downJobs: MutableList<DownJob> = ArrayList()

    inner class DownJob {
        @JvmField var name: String = ""
        @JvmField var url: String = ""
        @JvmField var source: String = ""
        @JvmField var ref: String = ""
        @JvmField var chapters: JSONArray = JSONArray()
        @JvmField var total: Int = 0
        @JvmField var done: Int = 0
        @JvmField var failed: Int = 0
        @JvmField var running: Boolean = false
        @Volatile @JvmField var cancelled: Boolean = false
        @JvmField val futures: MutableList<Future<*>> = ArrayList()
    }

    @JvmField var ui: Handler = Handler(Looper.getMainLooper())

    @JvmField var searchSrc: String = "all"
    @JvmField var chapterLv: ListView? = null
    @JvmField var currentChIdx: Int = -1
    @JvmField var readerMode: Boolean = false
    @JvmField var currentChapters: JSONArray = JSONArray()
    @JvmField var currentBook: JSONObject? = null
    @JvmField var currentSource: String = ""
    @JvmField var currentBookUrl: String = ""
    @JvmField var themeMode: String = "dark"
    @JvmField var shelfMode: String = "comic"
    @JvmField var pageRerender: Runnable? = null
    @JvmField var warmStarted: Boolean = false
    @JvmField var readStartTs: Long = 0
    @JvmField var curNovelIdx: Int = 0
    @JvmField var curScrollSv: ScrollView? = null
    @JvmField var curComicLv: ListView? = null
    @JvmField var curChromeToggle: Runnable? = null

    @JvmField var imgPool: ExecutorService = Executors.newFixedThreadPool(2)
    @JvmField var prefetchPool: ExecutorService? = null

    @JvmField var searchAdapter: BookAdapter? = null
    @JvmField var searchData: JSONArray = JSONArray()

    @JvmField var novelSid: String = "all"
    @JvmField var novelFont: Int = 18
    @JvmField var novelLine: Float = 1.6f
    @JvmField var novelPadH: Int = 18
    @JvmField var novelPadV: Int = 14

    @JvmField var novelGrid: GridView? = null
    @JvmField var novelData: JSONArray? = null

    @JvmField var cols: Int = 2

    @JvmField var scrollSaveTask: Runnable? = null
    @JvmField var scrollSaveY: Int = 0
    @JvmField var sleepRunnable: Runnable? = null

    @JvmField var tts: TextToSpeech? = null
    @JvmField var ttsAutoNext: Boolean = false
    @JvmField var ttsBook: JSONObject? = null
    @JvmField var ttsChapters: JSONArray? = null
    @JvmField var ttsIdx: Int = 0

    @JvmField var navLevel: Int = 0
    @JvmField var navMode: String = "comic"
    @JvmField var curNovelBook: JSONObject? = null
    @JvmField var curNovelChapters: JSONArray? = null
    @JvmField var currentChName: String? = ""
    @JvmField var currentImages: JSONArray = JSONArray()
    /** 多源净版：个别页面来自不同图源时，按图片 URL 指定各自的 Referer */
    @JvmField var cleanImageRefs: JSONObject? = null
    @Volatile @JvmField var novelDlRunning: Boolean = false
    @Volatile @JvmField var novelDlDone: Int = 0
    @Volatile @JvmField var novelDlTotal: Int = 0
    @Volatile @JvmField var novelDlFailed: Int = 0
    @Volatile @JvmField var novelDlName: String = ""

    @Volatile @JvmField var downloading: Boolean = false
    @Volatile @JvmField var checking: Boolean = false

    // ---------------- 生命周期 ----------------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppShell.onCreate(this, savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        AppShell.onResume(this)
    }

    override fun onPause() {
        super.onPause()
        AppShell.onPause(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        AppShell.onDestroy(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (AppShell.onKeyDown(this, keyCode, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onBackPressed() {
        if (AppShell.onBackPressed(this)) return
        super.onBackPressed()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppShell.onConfigurationChanged(this, newConfig.screenWidthDp)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        AppShell.onActivityResult(this, requestCode, resultCode, data)
    }

    // ---------------- 系统 / 启动 ----------------
    fun warmWenku8() { AppShell.warmWenku8(this) }
    fun installCrashHandler() { AppShell.installCrashHandler(this) }
    fun checkUpdatesInBackground() { AppShell.checkUpdatesInBackground(this) }
    fun loadLnvIndex() { AppShell.loadLnvIndex(this) }
    fun loadWk8Cookie() { AppShell.loadWk8Cookie(this) }
    fun wk8LoginDialog() { AppShell.wk8LoginDialog(this) }
    fun trimCache() { AppShell.trimCache(this) }
    fun applyTheme() { AppShell.applyTheme(this) }
    fun appVersion(): String = AppShell.appVersion(this)
    fun accentName(): String = AppShell.accentName(this)
    fun importBuiltinSources() { AppShell.importBuiltinSources(this) }
    fun applyImmersive(on: Boolean) { AppShell.applyImmersive(this, on) }
    fun showPage(v: View) { AppShell.showPage(this, v) }
    fun scrollByPage(sv: View, down: Boolean) { AppShell.scrollByPage(this, sv, down) }
    fun scrollPageList(lv: ListView, down: Boolean) { AppShell.scrollPageList(lv, down) }
    fun moveSource(from: Int, to: Int) { AppShell.moveSource(this, from, to) }
    fun addSourceDialog() { AppShell.addSourceDialog(this) }
    fun autoSource(name: String, base: String): JSONObject = AppShell.autoSource(name, base)
    fun importSourceFile() { AppShell.importSourceFile(this) }

    // ---------------- 基础控件 ----------------
    fun dp(v: Float): Int = UiKit.dp(this, v)
    fun tv(text: String, size: Float, color: Int): TextView = UiKit.text(this, text, size, color)
    fun row(): LinearLayout = UiKit.row(this)
    fun bg(color: Int, radius: Float): GradientDrawable = UiKit.roundBg(this, color, radius)
    fun strokeBg(fill: Int, radius: Float, strokeColor: Int, strokeW: Float): GradientDrawable =
        UiKit.outlineBg(this, fill, radius, strokeColor, strokeW)
    fun btn(text: String, primary: Boolean): Button = UiKit.button(this, text, primary)
    fun smallBtn(text: String, primary: Boolean): Button = UiKit.smallButton(this, text, primary)
    fun topBar(title: String, back: Boolean): LinearLayout =
        UiKit.topBar(this, title, if (back) Runnable { showShelf(null) } else null)
    fun indicator(msg: String): View = UiKit.indicator(this, msg)
    fun toast(m: String?) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show() }
    fun ago(ts: Long): String = AppUtils.ago(ts)

    // ---------------- 书架 ----------------
    fun showShelf(msg: String?) { ShelfScreen.showComic(this, msg) }
    fun showNovelShelf(msg: String?) { ShelfScreen.showNovel(this, msg) }
    fun setShelfMode(m: String) { SearchLogic.setShelfMode(this, m) }
    fun modeSwitch(): View = SearchLogic.modeSwitch(this)
    fun comicShelfItemMenu(o: JSONObject) { ShelfLogic.comicShelfItemMenu(this, o) }
    fun novelShelfItemMenu(o: JSONObject) { ShelfLogic.novelShelfItemMenu(this, o) }
    fun shelfFilterName(): String = ShelfLogic.shelfFilterName(this)
    fun filterShelf(input: JSONArray): JSONArray = ShelfLogic.filterShelf(this, input)
    fun shelfSortName(): String = ShelfLogic.shelfSortName(this)
    fun sortShelf(input: JSONArray): JSONArray = ShelfLogic.sortShelf(this, input)
    fun switchNovelSource(cur: JSONObject) { ShelfLogic.switchNovelSource(this, cur) }
    fun inShelf(url: String): Boolean = AppUtils.inShelf(this, url)

    // ---------------- 搜索 ----------------
    fun doSearch(key: String) { SearchLogic.doSearch(this, key) }
    fun updateSearchResults(items: JSONArray) { SearchLogic.updateSearchResults(this, items) }
    fun showSearchResults(key: String, items: JSONArray) { SearchScreen.showSearchResults(this, key, items) }
    fun pickSearchSource() { SearchScreen.pickSearchSource(this) }
    fun doNovelSearch(key: String) { SearchLogic.doNovelSearch(this, key) }
    fun sortNovelResults(src: JSONArray, key: String?): JSONArray = SearchLogic.sortNovelResults(src, key)
    fun scoreNovel(o: JSONObject, k: String): Int = SearchLogic.scoreNovel(o, k)
    fun showNovelResults(key: String, data: JSONArray) { SearchScreen.showNovelResults(this, key, data) }
    fun updateNovelResults(data: JSONArray) { SearchScreen.updateNovelResults(this, data) }
    fun pickNovelSource() { SearchScreen.pickNovelSource(this) }

    // ---------------- 详情 / 阅读 ----------------
    fun openDetail(item: JSONObject) { OpenLogic.openDetail(this, item) }
    fun showDetail(d: JSONObject, chapters: JSONArray, src: String, url: String) {
        ComicDetailScreen.show(this, d, chapters, src, url)
    }
    fun openNovel(item: JSONObject) { OpenLogic.openNovel(this, item) }
    fun showNovelDetail(d: JSONObject, chapters: JSONArray) { NovelDetailScreen.show(this, d, chapters) }
    fun showNovelToc(d: JSONObject, chapters: JSONArray) { NovelTocScreen.show(this, d, chapters) }
    fun openChapter(idx: Int) { OpenLogic.openChapter(this, idx) }
    fun openNovelChapter(book: JSONObject, chapters: JSONArray, idx: Int) {
        OpenLogic.openNovelChapter(this, book, chapters, idx)
    }
    fun showReader(name: String?, images: JSONArray) { ComicReaderScreen.show(this, name, images) }
    fun imageRef(u: String): String {
        val m = cleanImageRefs
        if (m != null) {
            val r = m.optString(u, "")
            if (r.isNotEmpty()) return r
        }
        return currentBook?.optString("ref", "") ?: ""
    }
    fun showNovelReader(book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        NovelReaderScreen.show(this, book, chapters, idx, cname, text)
    }
    fun saveScrollDelayed(key: String, y: Int) { AppShell.saveScrollDelayed(this, key, y) }
    fun openNovelChapterFromBookmark(seed: JSONObject, cidx: Int, cname2: String) {
        TtsSaveLogic.openNovelChapterFromBookmark(this, seed, cidx, cname2)
    }
    fun comicImageMenu(images: JSONArray, idx: Int) { TtsSaveLogic.comicImageMenu(this, images, idx) }
    fun showZoomImage(images: JSONArray, start: Int) { ComicPagerScreen.showZoomImage(this, images, start) }
    fun loadPageImage(iv: ImageView, images: JSONArray, i: Int) { ComicPagerScreen.loadPageImage(this, iv, images, i) }
    fun buildDualPager(images: JSONArray): View = dualPager(images, null, null)
    fun dualPager(images: JSONArray, onTap: Runnable?, onLongTap: Runnable?): View =
        ComicPagerScreen.dualPager(this, images, onTap, onLongTap)
    fun comicRtl(): Boolean = AppUtils.comicRtl(this)
    fun comicRef(): String = AppUtils.comicRef(this)
    fun saveComicImage(images: JSONArray, idx: Int) { TtsSaveLogic.saveComicImage(this, images, idx) }
    fun saveComicChapter(images: JSONArray) { TtsSaveLogic.saveComicChapter(this, images) }
    fun saveOneComicImage(url: String, ref: String): Boolean = TtsSaveLogic.saveOneComicImage(this, url, ref)

    // ---------------- 小说辅助 ----------------
    fun novelInShelf(url: String): Boolean = AppUtils.novelInShelf(this, url)
    fun novelPos(url: String): Int = AppUtils.novelPos(this, url)
    fun novelPosOf(book: JSONObject, chapters: JSONArray): Int = AppUtils.novelPosOf(this, book, chapters)
    fun saveNovelPos(url: String, idx: Int, name: String?) { AppUtils.saveNovelPos(this, url, idx, name) }
    fun saveNovelPos2(url: String, idx: Int, name: String?, curl: String?) {
        AppUtils.saveNovelPos2(this, url, idx, name, curl)
    }
    fun prefetchNovelImages(text: String?) { NovelHelpers.prefetchNovelImages(this, text) }
    fun prefetchImagesNow(text: String) { NovelHelpers.prefetchImagesNow(this, text) }
    fun addNovelBlocks(col: LinearLayout, text: String?, secondCol: Boolean) {
        NovelHelpers.addNovelBlocks(this, col, text, secondCol)
    }
    fun novelTypeface(): Typeface = NovelHelpers.novelTypeface(this)
    fun makeNovelText(t: String): TextView = NovelHelpers.makeNovelText(this, t)
    fun novelInnerPadH(): Int = NovelHelpers.novelInnerPadH(this)
    fun novelFontFor(book: JSONObject): Int = NovelHelpers.novelFontFor(this, book)
    fun setNovelFontFor(book: JSONObject, v: Int) { NovelHelpers.setNovelFontFor(this, book, v) }
    fun novelPageCapacity(): Int = NovelHelpers.novelPageCapacity(this)
    fun novelPageText(text: String?, page: Int, per: Int): String = NovelHelpers.novelPageText(text, page, per)
    fun novelBgMode(): Int = NovelHelpers.novelBgMode(this)
    fun novelBgColor(): Int = NovelHelpers.novelBgColor(this)
    fun novelFgColor(): Int = NovelHelpers.novelFgColor(this)
    fun isDualPage(): Boolean = NovelHelpers.isDualPage(this)
    fun saveTypo() { NovelHelpers.saveTypo(this) }
    fun dismissAndRedraw(book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        NovelHelpers.dismissAndRedraw(this, book, chapters, idx, cname, text)
    }
    fun estimateFreq(bookUrl: String): String = AppUtils.estimateFreq(this, bookUrl)

    // ---------------- 弹窗 / 菜单 ----------------
    fun showSettings() { SettingsScreen.show(this) }
    fun pickTheme() { DialogsScreen.pickTheme(this) }
    fun showHelp() { PageScreens.showHelp(this) }
    fun showSources() { PageScreens.showSources(this) }
    fun showReadHistory() { DialogsScreen.showReadHistory(this) }
    fun showBookmarks() { DialogsScreen.showBookmarks(this) }
    fun novelMoreMenu(book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        DialogsScreen.novelMoreMenu(this, book, chapters, idx, cname, text)
    }
    fun novelTypography(book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        DialogsScreen.novelTypography(this, book, chapters, idx, cname, text)
    }
    fun brightDialog() { ReaderDialogsScreen.brightDialog(this) }
    fun searchInChapter(text: String?) { ReaderDialogsScreen.searchInChapter(this, text) }
    fun pickNovelBg(book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        ReaderDialogsScreen.pickNovelBg(this, book, chapters, idx, cname, text)
    }
    fun sleepTimerDialog() { ReaderDialogsScreen.sleepTimerDialog(this) }
    fun ttsStop() { TtsSaveLogic.ttsStop(this) }
    fun ttsAutoNextChapter() { TtsSaveLogic.ttsAutoNextChapter(this) }
    fun speakChapter(text: String?) { TtsSaveLogic.speakChapter(this, text) }
    fun checkNovelUpdate(book: JSONObject) { UpdateScreens.checkNovelUpdate(this, book) }
    fun checkUpdates(manual: Boolean) { UpdateScreens.checkUpdates(this, manual) }

    // ---------------- 存储 / 备份 ----------------
    fun cacheStat(): LongArray = StorageScreens.cacheStat(this)
    fun clearCacheDialog() { StorageScreens.clearCacheDialog(this) }
    fun offlineStat(): LongArray = StorageScreens.offlineStat(this)
    fun bookNameByHash(h: String): String? = StorageScreens.bookNameByHash(this, h)
    fun novelNameByHash(h: String): String? = StorageScreens.novelNameByHash(this, h)
    fun clearOfflineDialog() { StorageScreens.clearOfflineDialog(this) }
    fun cleanOrphanNovel() { StorageScreens.cleanOrphanNovel(this) }
    fun checkSources() { StorageScreens.checkSources(this) }
    fun exportReadLog() { StorageScreens.exportReadLog(this) }
    fun exportBookmarks() { StorageScreens.exportBookmarks(this) }
    fun backupData() { StorageScreens.backupData(this) }
    fun restoreData() { StorageScreens.restoreData(this) }
    fun readAsset(name: String): String? = AppUtils.readAsset(this, name)

    // ---------------- 导入 ----------------
    fun importDialog() { ImportScreens.importDialog(this) }
    fun importUrl(raw: String?) { ImportScreens.importUrl(this, raw) }
    fun importNovelByUrl() { ImportScreens.importNovelByUrl(this) }
    fun importOneNovelUrl(u: String) { ImportScreens.importOneNovelUrl(this, u) }
    fun addToShelf() { AppUtils.addToShelf(this) }
    fun normalizeComicUrl(raw: String?): String? = AppUtils.normalizeComicUrl(raw)
    fun pickConcurrency() { ImportScreens.pickConcurrency(this) }

    // ---------------- 下载 ----------------
    fun downloadDialog() { DownloadLogic.downloadDialog(this) }
    fun downloadNovelDialog(book: JSONObject, chapters: JSONArray?) { DownloadLogic.downloadNovelDialog(this, book, chapters) }
    fun startNovelDownload(book: JSONObject, chapters: JSONArray, from: Int, to: Int, overwrite: Boolean) {
        DownloadLogic.startNovelDownload(this, book, chapters, from, to, overwrite)
    }
    fun novelOfflineStat(): LongArray = DownloadLogic.novelOfflineStat(this)
    fun persistJobs() { DownloadLogic.persistJobs(this) }
    fun resumeJob(j: DownJob) { DownloadLogic.resumeJob(this, j) }
    fun restoreJobs() { DownloadLogic.restoreJobs(this) }
    fun downloadConcurrency(): Int = DownloadLogic.downloadConcurrency(this)
    fun ensureDownPool() { DownloadLogic.ensureDownPool(this) }
    fun hasActiveJobs(): Boolean = DownloadLogic.hasActiveJobs(this)
    fun startDownload(sel: BooleanArray) { DownloadLogic.startDownload(this, sel) }
    fun isChapterDone(bookUrl: String, chUrl: String): Boolean = DownloadLogic.isChapterDone(this, bookUrl, chUrl)
    fun downloadOne(book: JSONObject, src: String, ch: JSONObject): Boolean = DownloadLogic.downloadOne(this, book, src, ch)
    fun cancelJob(j: DownJob) { DownloadScreen.cancelJob(this, j) }
    fun showDownloads() { DownloadScreen.showDownloads(this) }

    // ---------------- 路径 / 读写工具 ----------------
    fun offlineDir(): File = AppUtils.offlineDir(this)
    fun offlineChapterDir(bookUrl: String, chUrl: String): File = AppUtils.offlineChapterDir(this, bookUrl, chUrl)
    fun novelOfflineDir(): File = AppUtils.novelOfflineDir(this)
    fun novelOfflineFile(bookUrl: String, chUrl: String): File = AppUtils.novelOfflineFile(this, bookUrl, chUrl)
    fun novelTocFile(bookUrl: String): File = AppUtils.novelTocFile(this, bookUrl)
    fun loadNovelToc(bookUrl: String): JSONArray? = AppUtils.loadNovelToc(this, bookUrl)
    fun saveNovelToc(bookUrl: String, chapters: JSONArray?) { AppUtils.saveNovelToc(this, bookUrl, chapters) }
    fun novelChapterDone(bookUrl: String, chUrl: String): Boolean = AppUtils.novelChapterDone(this, bookUrl, chUrl)
    fun readFileUtf8(f: File): String = AppUtils.readFileUtf8(f)
    fun fetchBytes(url: String, ref: String?): ByteArray? = AppUtils.fetchBytes(url, ref)
    fun deleteTree(f: File?) { AppUtils.deleteTree(f) }
    fun saveProgress(ch: JSONObject?) { AppUtils.saveProgress(this, ch) }
    fun resumeIndex(url: String): Int = AppUtils.resumeIndex(this, url)

    companion object {
        @JvmStatic fun num(s: String?): Int = AppUtils.num(s)
        @JvmStatic fun sortChapters(arr: JSONArray?): JSONArray = AppUtils.sortChapters(arr)
        @JvmStatic fun chapterNum(ch: JSONObject): Int = AppUtils.chapterNum(ch)
    }
}
