package com.dsh.manhua

import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 缓存/离线统计与清理、书源健康检查、备份恢复、导出（Kotlin 重构） */
object StorageScreens {

    @JvmStatic
    fun cacheStat(a: MainActivity): LongArray {
        var n = 0L
        var b = 0L
        val dirs = a.store.imgDir.listFiles()
        if (dirs != null) for (dir in dirs) {
            if (dir.isDirectory) {
                val fs = dir.listFiles()
                if (fs != null) for (f in fs) if (f.isFile) { n++; b += f.length() }
            } else if (dir.isFile && dir.name.endsWith(".bin")) { n++; b += dir.length() }
        }
        return longArrayOf(n, b)
    }

    @JvmStatic
    fun clearCacheDialog(a: MainActivity) {
        val sh = a.store.shelf()
        val names = ArrayList<String>()
        val urls = ArrayList<String>()
        names.add("全部图片缓存")
        urls.add("")
        for (i in 0 until sh.length()) {
            val o = sh.optJSONObject(i) ?: continue
            val u = o.optString("url")
            val fs = File(a.store.imgDir, Store.bookHash(u)).listFiles()
            if (fs == null || fs.isEmpty()) continue
            var b = 0L
            for (f in fs) b += f.length()
            names.add(o.optString("name") + " · " + fs.size + " 张 / " + (b / 1024 / 1024) + " MB")
            urls.add(u)
        }
        AlertDialog.Builder(a)
            .setTitle("清除图片缓存")
            .setItems(names.toTypedArray()) { _, w ->
                val u = urls[w]
                if (u.isEmpty()) {
                    val fs = a.store.imgDir.listFiles()
                    // 小说插图属于离线内容，清缓存时保留
                    if (fs != null) for (f in fs) {
                        if (f.isDirectory && "novel_img" == f.name) continue
                        AppUtils.deleteTree(f)
                    }
                    a.store.imgDir.mkdirs()
                } else AppUtils.deleteTree(File(a.store.imgDir, Store.bookHash(u)))
                a.loader.clear()
                a.toast("已清除")
                a.showSettings()
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun offlineStat(a: MainActivity): LongArray {
        val nv = DownloadLogic.novelOfflineStat(a)
        var n = nv[0]
        var b = nv[1]
        val books = AppUtils.offlineDir(a).listFiles()
        if (books != null) for (bd in books) {
            if (!bd.isDirectory) continue
            val chs = bd.listFiles() ?: continue
            for (cd in chs) {
                if (!cd.isDirectory) continue
                n++
                val fs = cd.listFiles()
                if (fs != null) for (f in fs) b += f.length()
            }
        }
        return longArrayOf(n, b)
    }

    @JvmStatic
    fun bookNameByHash(a: MainActivity, h: String): String? {
        val sh = a.store.shelf()
        for (i in 0 until sh.length()) {
            val o = sh.optJSONObject(i) ?: continue
            if (Store.bookHash(o.optString("url")) == h) {
                val n = o.optString("name")
                if (n.isNotEmpty()) return n
            }
        }
        try {
            val b = a.store.loadBookByHash(h)
            val d = b.optJSONObject("detail")
            if (d != null) return d.optString("name")
        } catch (e: Exception) { }
        return null
    }

    @JvmStatic
    fun novelNameByHash(a: MainActivity, h: String): String? {
        val sh = a.store.novelShelf()
        for (i in 0 until sh.length()) {
            val o = sh.optJSONObject(i) ?: continue
            if (Store.bookHash(o.optString("url")) == h) return o.optString("name")
        }
        return null
    }

    @JvmStatic
    fun clearOfflineDialog(a: MainActivity) {
        val root = AppUtils.offlineDir(a)
        val books = root.listFiles()
        val names = ArrayList<String>()
        val targets = ArrayList<File>()
        names.add("全部离线内容（漫画 + 小说）")
        targets.add(root)
        val nroot = AppUtils.novelOfflineDir(a)
        val nbooks = nroot.listFiles()
        if (nbooks != null) for (bd in nbooks) {
            if (!bd.isDirectory) continue
            var sz2 = 0L
            var cn2 = 0
            val fs2 = bd.listFiles()
            if (fs2 != null) for (f2 in fs2) if (f2.isFile) { cn2++; sz2 += f2.length() }
            val nm2 = novelNameByHash(a, bd.name)
            names.add("小说《" + (nm2 ?: "未收藏") + "》 · " + cn2 + " 章 / " + (sz2 / 1024) + " KB")
            targets.add(bd)
        }
        if (books != null) for (bd in books) {
            if (!bd.isDirectory) continue
            var sz = 0L
            var cn = 0
            val chs = bd.listFiles()
            if (chs != null) for (cd in chs) {
                if (!cd.isDirectory) continue
                cn++
                val fs = cd.listFiles()
                if (fs != null) for (f in fs) sz += f.length()
            }
            val nm = bookNameByHash(a, bd.name)
            val label = nm ?: "未收藏的书"
            names.add(label + " · " + cn + " 章 / " + (sz / 1024 / 1024) + " MB")
            targets.add(bd)
        }
        AlertDialog.Builder(a)
            .setTitle("清除离线内容")
            .setItems(names.toTypedArray()) { _, w ->
                val t = targets[w]
                if (t.absolutePath == root.absolutePath) {
                    CleanStore.deleteAll(a)
                    AppUtils.deleteTree(t)
                    AppUtils.deleteTree(nroot)
                    nroot.mkdirs()
                } else {
                    AppUtils.deleteTree(t)
                    if (t.parentFile?.absolutePath == root.absolutePath) {
                        CleanStore.deleteBook(a, t.name)
                    }
                }
                a.toast("已删除")
                if ("novel" == a.shelfMode) a.showNovelShelf(null) else a.showShelf(null)
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun cleanOrphanNovel(a: MainActivity) {
        try {
            val keep = HashSet<String>()
            val sh = a.store.novelShelf()
            for (i in 0 until sh.length()) {
                val o = sh.optJSONObject(i)
                if (o != null) keep.add(Store.bookHash(o.optString("url", "")))
            }
            val root = AppUtils.novelOfflineDir(a)
            val dirs = root.listFiles()
            var del = 0L
            var freed = 0L
            if (dirs != null) for (d in dirs) {
                if (!d.isDirectory || keep.contains(d.name)) continue
                val fs = d.listFiles()
                if (fs != null) for (f in fs) { freed += f.length(); del++ }
                AppUtils.deleteTree(d)
            }
            a.toast("已清理 $del 个文件，释放 ${freed / 1024 / 1024} MB")
            a.showSettings()
        } catch (e: Exception) { a.toast("清理失败：" + e.message) }
    }

    @JvmStatic
    fun checkSources(a: MainActivity) {
        val rep = StringBuilder()
        rep.append("正在检查 ").append(Novels.IDS.size).append(" 个书源…\n\n")
        val dlg = AlertDialog.Builder(a)
            .setTitle("书源健康检查")
            .setMessage(rep.toString())
            .setPositiveButton("关闭", null)
            .create()
        dlg.show()
        a.pool.execute {
            val sb = StringBuilder()
            for (i in Novels.IDS.indices) {
                val id = Novels.IDS[i]
                val name = Novels.NAMES[i]
                var st = ""
                try {
                    val t0 = System.currentTimeMillis()
                    val r: JSONArray? = when (id) {
                        "lnv" -> Novels.search(id, "的")
                        "wk8" -> Novels.search(id, "魔法")
                        else -> Novels.search(id, "剑")
                    }
                    val ms = System.currentTimeMillis() - t0
                    val n = r?.length() ?: 0
                    st = if (n > 0) "✓ 可用（搜到 $n 本，${ms}ms）" else "△ 无结果（${ms}ms）"
                } catch (e: Exception) {
                    st = "✗ 失败：" + (e.message ?: "网络错误")
                }
                sb.append(name).append("：").append(st).append("\n\n")
                val cur = sb.toString()
                a.ui.post { try { dlg.setMessage(cur) } catch (e: Exception) { } }
            }
            a.ui.post { try { dlg.setMessage(sb.toString()) } catch (e: Exception) { } }
        }
    }

    @JvmStatic
    fun exportReadLog(a: MainActivity) {
        try {
            val sh = a.store.novelShelf()
            val prog = a.store.novelProgress()
            val sb = StringBuilder()
            sb.append("小说阅读记录\n导出时间：")
                .append(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date()))
                .append("\n\n")
            for (i in 0 until sh.length()) {
                val o = sh.optJSONObject(i) ?: continue
                val url = o.optString("url", "")
                val pr = prog.optJSONObject(url)
                var line = o.optString("name", "?") + " | " + Novels.nameOf(o.optString("sid", "sq"))
                if (pr != null) {
                    line += " | 读到第 " + (pr.optInt("idx", 0) + 1) + " 章 " + pr.optString("name", "")
                    val ts = pr.optLong("ts", 0)
                    if (ts > 0) line += " | " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))
                } else line += " | 未开始"
                sb.append(line).append("\n")
            }
            val actual = DownloadStore.writeBytes(
                a, "manhua-read-log.txt", DownloadStore.MIME_TXT,
                sb.toString().toByteArray(Charsets.UTF_8)
            )
            a.toast("已导出到 Download/$actual")
        } catch (e: Exception) { a.toast("导出失败：" + e.message) }
    }

    @JvmStatic
    fun exportBookmarks(a: MainActivity) {
        try {
            val bm = a.store.bookmarks()
            if (bm.length() == 0) { a.toast("还没有书签"); return }
            val sb = StringBuilder()
            sb.append("《漫画阅读器》书签导出 ").append(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())).append("\n\n")
            for (i in bm.length() - 1 downTo 0) {
                val o = bm.optJSONObject(i) ?: continue
                sb.append("- ").append(o.optString("bookName", "")).append(" · ")
                    .append(o.optString("name", "")).append("\n  ")
                    .append(o.optString("curl", "")).append("\n")
            }
            val name = "manhua-bookmarks-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".txt"
            val actual = DownloadStore.writeBytes(
                a, name, DownloadStore.MIME_TXT, sb.toString().toByteArray(Charsets.UTF_8)
            )
            a.toast("已导出 ${bm.length()} 条到 Download/$actual")
        } catch (e: Exception) { a.toast("导出失败：" + e.message) }
    }

    @JvmStatic
    fun backupData(a: MainActivity) {
        try {
            val dir = a.store.dataDir
            val name = "manhua-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".zip"
            val keep = arrayOf("novels.json", "novel-progress.json", "bookmarks.json", "conf.json", "search-history.json", "sources.json", "shelf.json")
            val buf = ByteArray(65536)
            var n = 0
            val actual = DownloadStore.writeStream(a, name, DownloadStore.MIME_ZIP) { out ->
                ZipOutputStream(out).use { zo ->
                    for (k in keep) {
                        val f = File(dir, k)
                        if (!f.isFile) continue
                        zo.putNextEntry(ZipEntry(k))
                        FileInputStream(f).use { ins ->
                            var r: Int
                            while (ins.read(buf).also { r = it } > 0) zo.write(buf, 0, r)
                        }
                        zo.closeEntry()
                        n++
                    }
                }
            }
            a.toast("已备份 $n 个文件到 Download/$actual")
        } catch (e: Exception) {
            a.toast("备份失败：" + e.message)
        }
    }

    @JvmStatic
    fun restoreData(a: MainActivity) {
        try {
            val zips = DownloadStore.listBackups(a)
            if (zips.isEmpty()) {
                a.toast("Download 里没有找到 manhua-backup-*.zip")
                return
            }
            val names = Array(zips.size) { zips[it].name }
            AlertDialog.Builder(a)
                .setTitle("选择要恢复的备份（会覆盖当前书架/进度/书签）")
                .setItems(names) { _, w ->
                    try {
                        val ins = DownloadStore.open(a, zips[w])
                        if (ins == null) { a.toast("无法读取这个备份文件"); return@setItems }
                        val buf = ByteArray(65536)
                        var n = 0
                        ZipInputStream(ins).use { zi ->
                            while (true) {
                                val e = zi.nextEntry ?: break
                                val nm = e.name
                                if (nm.contains("/") || nm.contains("..")) { zi.closeEntry(); continue }
                                val out = File(a.store.dataDir, nm)
                                FileOutputStream(out).use { fo ->
                                    var r: Int
                                    while (zi.read(buf).also { r = it } > 0) fo.write(buf, 0, r)
                                }
                                n++
                                zi.closeEntry()
                            }
                        }
                        a.toast("已恢复 $n 个文件，返回书架生效")
                        a.showNovelShelf(null)
                    } catch (ex: Exception) { a.toast("恢复失败：" + ex.message) }
                }.setNegativeButton("取消", null).show()
        } catch (e: Exception) { a.toast("恢复失败：" + e.message) }
    }
}
