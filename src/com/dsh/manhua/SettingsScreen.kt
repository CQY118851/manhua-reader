package com.dsh.manhua

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 设置页（Kotlin 重构版）
 * 统一分组标题 + 统一卡片行组件（UiKit.listRow），动作与原版完全一致。
 */
object SettingsScreen {

    @JvmStatic
    fun show(a: MainActivity) {
        a.navLevel = 1
        a.pageRerender = null

        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, "设置", Runnable { a.showShelf(null) }))

        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(UiKit.dp(a, 12f), UiKit.dp(a, 4f), UiKit.dp(a, 12f), UiKit.dp(a, 24f))

        fun section(title: String) {
            list.addView(UiKit.sectionTitle(a, title))
        }

        fun row(title: String, value: String? = null, onClick: () -> Unit) {
            val r = UiKit.listRow(a, title, value, null, Runnable { onClick() })
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = UiKit.dp(a, 8f)
            list.addView(r, lp)
        }

        // ---------- 阅读与外观 ----------
        section("阅读与外观")
        val themeLabel = when {
            "light".equals(a.themeMode) -> "白天"
            "dark".equals(a.themeMode) -> "夜间"
            "auto".equals(a.store.conf().optString("theme", "dark")) -> "按时段自动"
            else -> "跟随系统"
        }
        row("外观", themeLabel) { a.pickTheme() }
        row("主题强调色", a.accentName()) {
            AlertDialog.Builder(a)
                .setTitle("主题强调色")
                .setItems(arrayOf("蓝（默认）", "绿", "紫", "橙", "红")) { d, w ->
                    try {
                        val c = a.store.conf()
                        c.put("accent", w)
                        a.store.saveConf(c)
                    } catch (e: Exception) { }
                    a.applyTheme()
                    a.showSettings()
                }.setNegativeButton("取消", null).show()
        }
        row("漫画阅读方向", if (a.comicRtl()) "日漫 右→左" else "左→右") {
            AlertDialog.Builder(a)
                .setTitle("漫画阅读方向")
                .setItems(arrayOf("左→右（普通）", "右→左（日漫）")) { d, w ->
                    try {
                        val c = a.store.conf()
                        c.put("comicRtl", w == 1)
                        a.store.saveConf(c)
                    } catch (e: Exception) { }
                    a.showSettings()
                }.setNegativeButton("取消", null).show()
        }

        // ---------- 来源与导入 ----------
        section("来源与导入")
        row("轻小说文库", if (Novels.wk8Logged()) "已登录" else "未登录（点此登录）") { a.wk8LoginDialog() }
        row("导入小说链接") { a.importNovelByUrl() }
        row("链接导入漫画") { a.importDialog() }
        row("图源管理", "${a.store.sources.list().length() + 1} 个") { a.showSources() }

        // ---------- 离线与存储 ----------
        section("离线与存储")
        val szB = LongArray(2)
        try {
            val nds = a.novelOfflineDir().listFiles()
            if (nds != null) for (d1 in nds) {
                val fs1 = d1.listFiles()
                if (fs1 != null) for (f1 in fs1) szB[0] += f1.length()
            }
        } catch (e: Exception) { }
        try {
            val cds = a.offlineDir().listFiles()
            if (cds != null) for (d1 in cds) {
                val fs1 = d1.listFiles()
                if (fs1 != null) for (f1 in fs1) {
                    if (f1.isFile) szB[1] += f1.length()
                    else {
                        val fs2 = f1.listFiles()
                        if (fs2 != null) for (f2 in fs2) szB[1] += f2.length()
                    }
                }
            }
        } catch (e: Exception) { }
        val cs = a.cacheStat()
        val os = a.offlineStat()
        row("小说离线", "${szB[0] / 1024 / 1024} MB") { a.toast("小说离线正文占用 ${szB[0] / 1024 / 1024} MB") }
        row("漫画离线", "${szB[1] / 1024 / 1024} MB") { a.toast("漫画离线图片占用 ${szB[1] / 1024 / 1024} MB") }
        row("图片缓存", "${cs[0]} 张 / ${cs[1] / 1024 / 1024} MB") { a.clearCacheDialog() }
        row("离线内容", "${os[0]} 章 / ${os[1] / 1024 / 1024} MB") { a.clearOfflineDialog() }
        row("同时下载数", "${a.downloadConcurrency()} 章") { a.pickConcurrency() }
        row(if (a.hasActiveJobs()) "下载管理 · 进行中" else "下载管理") { a.showDownloads() }

        // ---------- 数据与备份 ----------
        section("数据与备份")
        row("导出阅读记录（TXT）") { a.exportReadLog() }
        row("导出书签（TXT）") { a.exportBookmarks() }
        row("备份书架数据") { a.backupData() }
        row("从备份恢复数据") { a.restoreData() }
        row("清理孤立的离线小说") { a.cleanOrphanNovel() }
        row("清除全部更新角标") {
            try {
                val sh = a.store.novelShelf()
                for (i in 0 until sh.length()) {
                    sh.optJSONObject(i)?.remove("unread")
                }
                a.store.saveNovelShelf(sh)
                a.toast("已清除更新角标")
                a.showSettings()
            } catch (e: Exception) { a.toast("操作失败") }
        }
        row("重置所有阅读设置") {
            AlertDialog.Builder(a)
                .setTitle("重置所有阅读设置")
                .setMessage("会重置：主题、字号、行距、边距、背景色、强调色、漫画方向、排序筛选。书架/书签/离线内容不受影响。")
                .setPositiveButton("重置") { d, w ->
                    try {
                        val c = a.store.conf()
                        val keys = arrayOf("novelFont", "novelLine", "novelPadH", "novelPadV", "novelBg",
                            "accent", "shelfSort", "shelfFilter", "comicRtl", "rtlMode", "downloadConc", "bookFonts")
                        for (k in keys) c.remove(k)
                        a.store.saveConf(c)
                        a.themeMode = a.store.conf().optString("theme", "light")
                        a.applyTheme()
                        a.toast("已重置")
                        a.showSettings()
                    } catch (e: Exception) { a.toast("重置失败") }
                }.setNegativeButton("取消", null).show()
        }

        // ---------- 更多与关于 ----------
        section("更多与关于")
        row("本地视觉模型（实验）", if (LocalVision.available(a)) "1B · 已内嵌" else "未找到") { LocalVision.showTestDialog(a) }
        row("本地模型画质增强", when {
            !ImageSr.available(a) -> "Real-ESRGAN 未找到"
            ImageSr.enabled(a) -> "Real-ESRGAN · 开"
            else -> "Real-ESRGAN · 关"
        }) {
            if (ImageSr.available(a)) ImageSr.toggleEnabled(a)
            else a.toast("未找到内嵌的 Real-ESRGAN 模型")
        }
        row("本地模型 CPU 核心数", "${LocalVision.configuredCores(a)} 核") { LocalVision.chooseCores(a) }
        row("每章对齐线程数", "${MultiSourceClean.alignThreadCount(a)} 线程") { MultiSourceClean.chooseAlignThreads(a) }
        row("批量并行章节数", "${MultiSourceClean.batchWorkerCount(a)} 章") { MultiSourceClean.chooseBatchWorkers(a) }
        row("默认启动多源对齐", if (MultiSourceClean.autoAlignEnabled(a)) "开" else "关") { MultiSourceClean.toggleAutoAlign(a) }
        row("书源健康检查") { a.checkSources() }
        row("查看崩溃日志") {
            try {
                var txt = ""
                val f = File(a.filesDir, "manhua-crash.txt")
                if (f.isFile) txt = Store.readAll(f)
                if (txt.isEmpty()) {
                    try {
                        val old = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "manhua-crash.txt"
                        )
                        if (old.isFile) txt = Store.readAll(old)
                    } catch (e: Exception) { }
                }
                if (txt.isEmpty()) { a.toast("没有崩溃记录"); return@row }
                if (txt.length > 4000) txt = txt.substring(txt.length - 4000)
                AlertDialog.Builder(a)
                    .setTitle("最近崩溃日志（尾部）")
                    .setMessage(txt)
                    .setPositiveButton("知道了", null)
                    .show()
            } catch (e: Exception) { a.toast("读取失败") }
        }
        row("使用帮助") { a.showHelp() }
        val rms = a.store.conf().optLong("readMs", 0L)
        row("阅读统计", "${a.store.conf().optInt("readCount", 0)} 章 / ${rms / 60000} 分钟") {
            a.toast("累计阅读 ${a.store.conf().optInt("readCount", 0)} 个章节")
        }
        row("本地书名索引", "${Novels.lnvIndexSize()} 本") {
            a.toast("离线索引 ${Novels.lnvIndexSize()} 本，搜索时免验证码直接命中")
        }
        row("系统应用设置") {
            try {
                val it = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                it.data = Uri.parse("package:${a.packageName}")
                a.startActivity(it)
            } catch (e: Exception) { a.toast("无法打开") }
        }
        row("关于 · 漫画阅读器 ${a.appVersion()}（本地原生）") { a.toast("漫画阅读器 ${a.appVersion()}") }

        val sv = ScrollView(a)
        sv.addView(list)
        page.addView(UiKit.centeredContent(a, sv, 760f), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }
}
