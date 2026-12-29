package com.dsh.manhua

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileWriter
import java.io.InputStream
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream

/** MainActivity 生命周期、主题、系统栏、源管理、按键与启动流程（Kotlin 重构） */
object AppShell {

    /** 1.0 版内置的 18 个 legado 漫画源：规则已加密且多数站点失效，升级时清理 */
    private val LEGACY_BUILTIN_SOURCES = arrayOf(
        "土豪漫画", "147漫画网-M", "来漫画", "动漫之家v1-A", "知音漫客-M", "x漫画¹-M", "x漫画",
        "Mangabz", "漫画看-M", "热血漫画", "爱米推漫画", "168漫画-M", "118漫画¹-M", "大古漫画-M",
        "依依漫画-M", "百漫谷", "欢乐漫画网📱", "快看漫画"
    )

    // ---------------- 启动 ----------------
    @JvmStatic
    fun onCreate(a: MainActivity, savedInstanceState: Bundle?) {
        a.installCrashHandler()
        a.store = Store(a)
        resetChapterOrderCache(a)
        loadLnvIndex(a)
        checkUpdatesInBackground(a)
        loadWk8Cookie(a)
        warmWenku8(a)
        a.themeMode = a.store.conf().optString("theme", "dark")
        if ("auto" == a.themeMode) {
            try {
                val hh = Integer.parseInt(SimpleDateFormat("H", Locale.CHINA).format(Date()))
                a.themeMode = if (hh >= 20 || hh < 7) "dark" else "light"
            } catch (e: Exception) { }
        }
        a.shelfMode = a.store.conf().optString("shelfMode", "comic")
        a.novelFont = a.store.conf().optInt("novelFont", 18)
        a.novelLine = a.store.conf().optDouble("novelLine", 1.6).toFloat()
        a.novelPadH = a.store.conf().optInt("novelPadH", 18)
        a.novelPadV = a.store.conf().optInt("novelPadV", 14)
        a.applyTheme()
        importBuiltinSources(a)
        a.loader = ImageLoader.get(a.store.imgDir, "Mozilla/5.0 (Linux; Android 14)")

        val wdp = a.resources.configuration.screenWidthDp
        a.cols = if (wdp >= 720) 5 else if (wdp >= 600) 4 else 2

        a.root = FrameLayout(a)
        a.root!!.setBackgroundColor(Theme.bg)
        a.stack = LinearLayout(a)
        a.stack!!.orientation = LinearLayout.VERTICAL
        a.root!!.addView(a.stack, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        a.setContentView(a.root)
        a.pool.execute { trimCache(a) }
        a.pool.execute { UpdateScreens.checkUpdates(a, false) }
        a.ui.post { DownloadLogic.restoreJobs(a) }
        try {
            val c0 = a.store.conf()
            if (!c0.optBoolean("whatsNewShown", false)) {
                c0.put("whatsNewShown", true)
                a.store.saveConf(c0)
                Handler(Looper.getMainLooper()).postDelayed({
                    AlertDialog.Builder(a)
                        .setTitle("本次更新（36 项）")
                        .setMessage("小说：\n· 横屏真翻页（点左右半屏翻）\n· 背景色 / 亮度 / 本章搜索 / 睡眠定时\n· 听书连播、竖屏滑动翻章、双指缩放调字号\n· 滚动位置记忆、底部进度条\n\n漫画：\n· 点侧边翻页、日漫右→左模式\n· 双击看大图、长按保存到相册、自动翻页\n\n书架：\n· 排序 / 筛选 / 历史 / 书签 / 长按置顶\n· 详情页完整目录（可搜索）+ 换源\n\n更多见「设置 → 使用帮助」")
                        .setPositiveButton("知道了", null)
                        .show()
                }, 1200)
            }
        } catch (e: Exception) { }
        if (Build.VERSION.SDK_INT < 29) {
            try {
                if (a.checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") != PackageManager.PERMISSION_GRANTED) {
                    a.requestPermissions(arrayOf("android.permission.WRITE_EXTERNAL_STORAGE"), 1001)
                }
            } catch (e: Exception) { }
        }
        a.showShelf(null)
        CleanStore.migrateExistingCachesAsync(a)
    }

    @JvmStatic
    fun onDestroy(a: MainActivity) {
        try { a.pool.shutdownNow() } catch (e: Exception) { }
    }

    @JvmStatic
    fun onResume(a: MainActivity) {
        a.readStartTs = System.currentTimeMillis()
    }

    @JvmStatic
    fun onPause(a: MainActivity) {
        try {
            if (a.readStartTs > 0 && "novel" == a.navMode && a.navLevel >= 2) {
                val d = System.currentTimeMillis() - a.readStartTs
                if (d > 5000 && d < 6L * 3600L * 1000L) {
                    val c = a.store.conf()
                    c.put("readMs", c.optLong("readMs", 0) + d)
                    a.store.saveConf(c)
                }
            }
        } catch (e: Exception) { }
        a.readStartTs = 0
    }

    // ---------------- 崩溃处理 / 后台更新检查 ----------------
    @JvmStatic
    fun installCrashHandler(a: MainActivity) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val f = File(a.filesDir, "manhua-crash.txt")
                val pw = PrintWriter(FileWriter(f, true))
                pw.println("=== " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()) + " ===")
                e.printStackTrace(pw)
                pw.println()
                pw.close()
            } catch (ex: Exception) { }
            if (prev != null) { prev.uncaughtException(t, e); return@setDefaultUncaughtExceptionHandler }
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    @JvmStatic
    fun checkUpdatesInBackground(a: MainActivity) {
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val c = a.store.conf()
                val last = c.optLong("lastUpdateCheck", 0)
                if (System.currentTimeMillis() - last < 6L * 3600L * 1000L) return@postDelayed
                c.put("lastUpdateCheck", System.currentTimeMillis())
                a.store.saveConf(c)
                val sh = a.store.novelShelf()
                if (sh.length() == 0) return@postDelayed
                a.pool.execute {
                    var changed = 0
                    for (i in 0 until sh.length()) {
                        val o = sh.optJSONObject(i) ?: continue
                        val sid = o.optString("sid", "lnv")
                        val url = o.optString("url", "")
                        val old = o.optInt("chapterCount", 0)
                        if (url.isEmpty() || old <= 0) continue
                        try {
                            val ch = Novels.toc(sid, url)
                            val now = ch.length()
                            if (now > old) {
                                changed++
                                o.put("unread", now - old)
                                o.put("chapterCount", now)
                            }
                        } catch (e: Exception) { }
                        try { Thread.sleep(600) } catch (e: Exception) { }
                    }
                    if (changed > 0) {
                        a.store.saveNovelShelf(sh)
                        val fc = changed
                        a.ui.post { a.toast("$fc 本书有新章节，书架上有「更新」角标") }
                    }
                }
            } catch (e: Exception) { }
        }, 8000)
    }

    // ---------------- 轻小说索引 / 文库 Cookie ----------------
    @JvmStatic
    fun loadLnvIndex(a: MainActivity) {
        try {
            val raw: InputStream = a.assets.open("lnv-index.tsv.gz")
            val ins = GZIPInputStream(raw)
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(65536)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            Novels.LNV_INDEX = bo.toString("UTF-8")
        } catch (e: Exception) {
            try {
                val ins2 = a.assets.open("lnv-index.tsv")
                val bo2 = ByteArrayOutputStream()
                val buf2 = ByteArray(65536)
                var n2: Int
                while (ins2.read(buf2).also { n2 = it } > 0) bo2.write(buf2, 0, n2)
                ins2.close()
                Novels.LNV_INDEX = bo2.toString("UTF-8")
            } catch (e2: Exception) { }
        }
    }

    @JvmStatic
    fun loadWk8Cookie(a: MainActivity) {
        try {
            val ck = a.store.conf().optString("wk8Cookie", "")
            if (ck.isNotEmpty()) Novels.WK8_COOKIE = ck
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun warmWenku8(a: MainActivity) {
        if (a.warmStarted) return
        a.warmStarted = true
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({
            try {
                val wv = WebView(a)
                val ws = wv.settings
                ws.javaScriptEnabled = true
                ws.domStorageEnabled = true
                ws.userAgentString = Novels.UA
                wv.webViewClient = WebViewClient()
                wv.loadUrl("http://www.wenku8.net/")
                val grab = Runnable {
                    try {
                        val ck = CookieManager.getInstance().getCookie("http://www.wenku8.net/")
                        if (ck != null && ck.isNotEmpty()) Novels.EXTRA_COOKIE = ck
                    } catch (e: Exception) { }
                }
                h.postDelayed(grab, 2500)
                h.postDelayed(grab, 5000)
                h.postDelayed(grab, 8000)
                h.postDelayed({ try { wv.destroy() } catch (e: Exception) { } }, 11000)
            } catch (e: Exception) { }
        }, 1500)
    }

    @JvmStatic
    fun wk8LoginDialog(a: MainActivity) {
        // 用整页 WebView（不是 AlertDialog 内嵌），否则软键盘弹不出来
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(a.topBar("轻小说文库登录", true))

        val tip = UiKit.text(a, "登录后点右上「保存」，成功后会自动记住 Cookie", 12f, Theme.dim)
        tip.setPadding(UiKit.dp(a, 14f), UiKit.dp(a, 4f), UiKit.dp(a, 14f), UiKit.dp(a, 6f))
        page.addView(tip)

        val wv = WebView(a)
        val ws = wv.settings
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.javaScriptCanOpenWindowsAutomatically = true
        ws.useWideViewPort = true
        ws.loadWithOverviewMode = true
        ws.setSupportZoom(true)
        ws.builtInZoomControls = true
        ws.displayZoomControls = false
        ws.userAgentString = Novels.UA
        wv.isFocusable = true
        wv.requestFocus(View.FOCUS_DOWN)
        wv.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                try {
                    if (request != null && request.isForMainFrame && request.url.toString().contains("m.wenku8.net")) {
                        view?.loadUrl("https://www.wenku8.net/login.php")
                    }
                } catch (e: Exception) { }
            }
            override fun onPageFinished(v: WebView?, u: String?) {
                try {
                    var ck = CookieManager.getInstance().getCookie("https://www.wenku8.net/")
                    if (ck == null || ck.length < 20) ck = CookieManager.getInstance().getCookie("http://www.wenku8.net/")
                    if (ck == null || ck.length < 20) return
                    if (!ck.contains("jieqiUserInfo") && !ck.contains("jieqiUserName")) return
                    Novels.WK8_COOKIE = ck
                    val c = a.store.conf()
                    c.put("wk8Cookie", ck)
                    a.store.saveConf(c)
                } catch (e: Exception) { }
            }
        }
        page.addView(wv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = UiKit.row(a)
        bar.setBackgroundColor(Theme.bg2)
        bar.setPadding(UiKit.dp(a, 10f), UiKit.dp(a, 8f), UiKit.dp(a, 10f), UiKit.dp(a, 14f))
        val save = UiKit.button(a, "已登录 · 保存", true)
        save.setOnClickListener {
            try {
                var ck = CookieManager.getInstance().getCookie("https://www.wenku8.net/")
                if (ck == null || ck.length < 20) ck = CookieManager.getInstance().getCookie("http://www.wenku8.net/")
                if (ck != null && ck.length > 20) {
                    Novels.WK8_COOKIE = ck
                    val c = a.store.conf()
                    c.put("wk8Cookie", ck)
                    a.store.saveConf(c)
                    a.toast(if (Novels.wk8Logged()) "已保存登录态" else "已保存 Cookie（未检测到登录标记）")
                } else {
                    a.toast("没有拿到 Cookie，请先完成登录")
                }
            } catch (e: Exception) { a.toast("保存失败") }
            a.showSettings()
        }
        bar.addView(save, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val back2 = UiKit.button(a, "返回", false)
        val blp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        blp.leftMargin = UiKit.dp(a, 8f)
        back2.setOnClickListener { a.showSettings() }
        bar.addView(back2, blp)
        page.addView(bar)

        a.showPage(page)
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({
            try {
                wv.loadUrl("https://www.wenku8.net/login.php")
            } catch (e: Exception) {
                try { wv.loadUrl("http://www.wenku8.net/login.php") } catch (e2: Exception) { }
            }
        }, 300)
    }

    // ---------------- 主题 / 版本 ----------------
    @JvmStatic
    fun appVersion(a: MainActivity): String {
        try {
            val pi = a.packageManager.getPackageInfo(a.packageName, 0)
            return pi.versionName ?: "1.0"
        } catch (e: Exception) { return "1.0" }
    }

    @JvmStatic
    fun accentName(a: MainActivity): String {
        var ac = 0
        try { ac = a.store.conf().optInt("accent", 0) } catch (e: Exception) { }
        return when (ac) {
            1 -> "绿"
            2 -> "紫"
            3 -> "橙"
            4 -> "红"
            else -> "蓝"
        }
    }

    @JvmStatic
    fun applyTheme(a: MainActivity) {
        Theme.apply(a, a.store, a.themeMode)
        a.BG = Theme.bg; a.BG2 = Theme.bg2; a.CARD = Theme.card; a.LINE = Theme.line
        a.TEXT = Theme.text; a.TEXT2 = Theme.text2; a.DIM = Theme.dim; a.ACCENT = Theme.accent
        if (a.root != null) a.root!!.setBackgroundColor(a.BG)
    }

    /** v1.4：只清缺少章节顺序号（ord）的旧详情缓存，保留已经带顺序号的缓存 */
    private fun resetChapterOrderCache(a: MainActivity) {
        try {
            val mark = File(a.store.dataDir, ".chapter-order-2")
            if (mark.exists()) return
            try {
                a.store.booksDir.listFiles()?.forEach { f ->
                    if (f == null || !f.isFile || !f.name.endsWith(".json")) return@forEach
                    var keep = false
                    try {
                        val ch = JSONObject(Store.readAll(f)).optJSONArray("chapters")
                        if (ch != null && ch.length() > 0) {
                            var ordN = 0
                            for (i in 0 until ch.length()) {
                                val c = ch.optJSONObject(i)
                                if (c != null && c.optInt("ord", -1) >= 0) ordN++
                            }
                            keep = ordN >= ch.length() * 0.8
                        }
                    } catch (e: Exception) { keep = false }
                    if (!keep) { try { f.delete() } catch (e: Exception) { } }
                }
            } catch (e: Exception) { }
            try { Store.write(mark, "1") } catch (e: Exception) { }
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun importBuiltinSources(a: MainActivity) {
        try {
            val mark = File(a.store.dataDir, ".builtin-sources-5")
            if (mark.exists()) return
            for (n in LEGACY_BUILTIN_SOURCES) {
                try { a.store.sources.remove(n) } catch (e: Exception) { }
            }
            try {
                val ins = a.assets.open("builtin-sources.json")
                val bo = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var n: Int
                while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
                ins.close()
                val t = bo.toString("UTF-8").trim()
                if (t.isNotEmpty() && t != "[]") a.store.sources.importText(t)
            } catch (e: Exception) { }
            Store.write(mark, "1")
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun trimCache(a: MainActivity) {
        try {
            val dirs = a.store.imgDir.listFiles() ?: return
            var total = 0L
            val files = ArrayList<File>()
            for (d in dirs) {
                if (d.isDirectory) {
                    val fs = d.listFiles()
                    if (fs != null) for (f in fs) if (f.isFile) { total += f.length(); files.add(f) }
                } else if (d.isFile) { total += d.length(); files.add(d) }
            }
            val LIMIT = 200L * 1024 * 1024
            if (total <= LIMIT) return
            files.sortWith(Comparator { x, y -> java.lang.Long.compare(x.lastModified(), y.lastModified()) })
            var need = total - (150L * 1024 * 1024)
            for (f in files) {
                if (need <= 0) break
                val len = f.length()
                if (f.delete()) need -= len
            }
        } catch (e: Exception) { }
    }

    // ---------------- 系统栏 ----------------
    @JvmStatic
    fun applyImmersive(a: MainActivity, on: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val wic = a.window.insetsController
                if (wic != null) {
                    if (on) {
                        val wlp = a.window.attributes
                        wlp.flags = wlp.flags or WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        a.window.attributes = wlp
                        a.window.setDecorFitsSystemWindows(false)
                        a.window.statusBarColor = 0xFF000000.toInt()
                        a.window.navigationBarColor = 0xFF000000.toInt()
                        try {
                            val lp = a.window.attributes
                            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                            a.window.attributes = lp
                        } catch (t: Throwable) { }
                        wic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                        wic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    } else {
                        val wlp2 = a.window.attributes
                        wlp2.flags = wlp2.flags and (WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS).inv()
                        a.window.attributes = wlp2
                        a.window.setDecorFitsSystemWindows(true)
                        wic.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    }
                    return
                }
            }
        } catch (t: Throwable) { }
        val decor = a.window.decorView
        if (on) {
            decor.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            decor.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    @JvmStatic
    fun showPage(a: MainActivity, v: View) {
        applyImmersive(a, false)
        a.stack!!.removeAllViews()
        a.stack!!.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
    }

    // ---------------- 按键 ----------------
    @JvmStatic
    fun onKeyDown(a: MainActivity, keyCode: Int, event: KeyEvent?): Boolean {
        try {
            if ("novel" == a.navMode && a.navLevel >= 2 && a.curNovelBook != null && a.curNovelChapters != null
                && a.curNovelChapters!!.length() > 0) {
                val chs = a.curNovelChapters!!
                if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    if (a.curNovelIdx + 1 < chs.length()) a.openNovelChapter(a.curNovelBook!!, chs, a.curNovelIdx + 1)
                    else a.toast("已经是最后一章")
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    if (a.curNovelIdx > 0) a.openNovelChapter(a.curNovelBook!!, chs, a.curNovelIdx - 1)
                    else a.toast("已经是第一章")
                    return true
                }
            }
            // 键盘方向键：小说阅读器
            if ("novel" == a.navMode && a.navLevel >= 2 && a.curScrollSv != null) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (a.curNovelBook != null && a.curNovelChapters != null && a.curNovelIdx + 1 < a.curNovelChapters!!.length())
                        a.openNovelChapter(a.curNovelBook!!, a.curNovelChapters!!, a.curNovelIdx + 1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (a.curNovelBook != null && a.curNovelChapters != null && a.curNovelIdx > 0)
                        a.openNovelChapter(a.curNovelBook!!, a.curNovelChapters!!, a.curNovelIdx - 1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { scrollByPage(a, a.curScrollSv as View, true); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { scrollByPage(a, a.curScrollSv as View, false); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    a.curChromeToggle?.run()
                    return true
                }
            }
            // 键盘方向键：漫画阅读器
            if (a.readerMode && a.curComicLv != null) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { scrollPageList(a.curComicLv!!, true); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { scrollPageList(a.curComicLv!!, false); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { scrollByPage(a, a.curComicLv as View, true); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { scrollByPage(a, a.curComicLv as View, false); return true }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    a.curChromeToggle?.run()
                    return true
                }
            }
        } catch (e: Exception) { }
        return false
    }

    @JvmStatic
    fun scrollByPage(a: MainActivity, sv: View, down: Boolean) {
        try {
            var h = sv.height
            if (h <= 0) h = a.resources.displayMetrics.heightPixels / 2
            sv.scrollBy(0, if (down) h else -h)
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun scrollPageList(lv: ListView, down: Boolean) {
        try {
            val first = lv.firstVisiblePosition
            val last = lv.lastVisiblePosition
            val n = Math.max(1, last - first)
            lv.setSelection(if (down) Math.min(lv.count - 1, first + n) else Math.max(0, first - n))
        } catch (e: Exception) { }
    }

    @JvmStatic
    fun onBackPressed(a: MainActivity): Boolean {
        if (a.navLevel >= 2) {
            a.navLevel = 1
            a.readerMode = false
            if ("novel" == a.navMode && a.curNovelBook != null && a.curNovelChapters != null) {
                a.showNovelDetail(a.curNovelBook!!, a.curNovelChapters!!)
            } else if (a.currentBook != null && a.currentChapters.length() > 0) {
                a.showDetail(a.currentBook!!, a.currentChapters, a.currentSource, a.currentBook!!.optString("url"))
            } else if ("novel" == a.navMode) {
                a.showNovelShelf(null)
            } else {
                a.showShelf(null)
            }
            return true
        }
        if (a.navLevel == 1) {
            a.navLevel = 0
            if ("novel" == a.navMode) a.showNovelShelf(null) else a.showShelf(null)
            return true
        }
        return false
    }

    @JvmStatic
    fun onConfigurationChanged(a: MainActivity, wdp: Int) {
        // 横竖屏/平板：重算书架列数，并按新方向重排当前页面
        a.cols = if (wdp >= 720) 5 else if (wdp >= 600) 4 else 2
        val r = a.pageRerender
        if (r != null) {
            a.pageRerender = null
            r.run()
            return
        }
        val autoTheme = "auto" == a.themeMode
        if (autoTheme) a.applyTheme()
        if (a.navLevel == 0) {
            if ("novel" == a.shelfMode) a.showNovelShelf(null) else a.showShelf(null)
            return
        }
        if (a.navLevel == 1) {
            if ("novel" == a.navMode && a.curNovelBook != null && a.curNovelChapters != null) {
                a.showNovelDetail(a.curNovelBook!!, a.curNovelChapters!!)
                return
            }
            if (a.currentBook != null && a.currentChapters.length() > 0) {
                a.showDetail(a.currentBook!!, a.currentChapters, a.currentSource, a.currentBook!!.optString("url"))
                return
            }
            if (autoTheme) {
                if ("novel" == a.shelfMode) a.showNovelShelf(null) else a.showShelf(null)
            }
        }
    }

    // ---------------- 滚动位置保存延时 ----------------
    @JvmStatic
    fun saveScrollDelayed(a: MainActivity, key: String, y: Int) {
        a.scrollSaveY = y
        val prev = a.scrollSaveTask
        if (prev != null) { try { a.ui.removeCallbacks(prev) } catch (e: Exception) { } }
        val r = Runnable {
            try { val c = a.store.conf(); c.put(key, a.scrollSaveY); a.store.saveConf(c) } catch (e: Exception) { }
        }
        a.scrollSaveTask = r
        a.ui.postDelayed(r, 900)
    }

    // ---------------- 图源管理 ----------------
    @JvmStatic
    fun moveSource(a: MainActivity, from: Int, to: Int) {
        val names = ArrayList<String>()
        names.add("◯ 包子漫画")
        val arr = a.store.sources.list()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null) names.add(o.optString("name"))
        }
        if (to < 0 || to >= names.size || from < 0 || from >= names.size) return
        val m = names.removeAt(from)
        names.add(to, m)
        val ord = JSONArray()
        for (x in names) ord.put(x)
        a.store.sources.setOrder(ord)
        a.showSources()
    }

    @JvmStatic
    fun addSourceDialog(a: MainActivity) {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 12f), UiKit.dp(a, 20f), UiKit.dp(a, 12f))
        val nm = EditText(a)
        nm.hint = "图源名称"
        box.addView(nm)
        val u = EditText(a)
        u.hint = "站点网址，如 https://example.com"
        u.inputType = InputType.TYPE_TEXT_VARIATION_URI
        box.addView(u)
        AlertDialog.Builder(a)
            .setTitle("添加图源")
            .setView(box)
            .setPositiveButton("添加") { _, _ ->
                var name = nm.text.toString().trim()
                var url = u.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) { a.toast("两项都要填"); return@setPositiveButton }
                if (!url.startsWith("http")) url = "https://$url"
                try {
                    a.store.sources.upsert(autoSource(name, url))
                    a.toast("已添加，记得搜索验证")
                    a.showSources()
                } catch (e: Exception) { a.toast("添加失败") }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @JvmStatic
    fun autoSource(name: String, base: String): JSONObject {
        val o = JSONObject()
        o.put("name", name)
        o.put("base", base)
        o.put("searchUrl", "$base/search?q={key}")
        o.put("list", ".comic-item, .comics-card, .item, li")
        o.put("nameSel", "h3, .title, a")
        o.put("coverSel", "img")
        o.put("linkSel", "a@href")
        o.put("bookName", "h1")
        o.put("detailCover", "img")
        o.put("tocList", ".comics-chapters a, .chapter-list a, a[href*=chapter]")
        o.put("contentList", "img")
        o.put("contentImg", "src")
        return o
    }

    @JvmStatic
    fun importSourceFile(a: MainActivity) {
        val inn = Intent(Intent.ACTION_OPEN_DOCUMENT)
        inn.addCategory(Intent.CATEGORY_OPENABLE)
        inn.type = "*/*"
        try { a.startActivityForResult(inn, 2001) } catch (e: Exception) { a.toast("没有文件选择器") }
    }

    @JvmStatic
    fun onActivityResult(a: MainActivity, req: Int, res: Int, data: Intent?) {
        if (req == 2001 && res == Activity.RESULT_OK && data != null && data.data != null) {
            try {
                val ins = a.contentResolver.openInputStream(data.data!!) ?: return
                val bo = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var n: Int
                while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
                ins.close()
                val added = a.store.sources.importText(bo.toString("UTF-8"))
                a.toast("导入了 ${added.length()} 个图源")
                a.showSources()
            } catch (e: Exception) { a.toast("导入失败") }
        }
    }
}
