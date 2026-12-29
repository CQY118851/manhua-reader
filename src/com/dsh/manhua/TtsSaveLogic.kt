package com.dsh.manhua

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/** 听书（TTS）+ 保存图片到相册 + 书签跳转 + 图片长按菜单（Kotlin 重构） */
object TtsSaveLogic {

    @JvmStatic
    fun ttsStop(a: MainActivity) {
        try { a.tts?.stop() } catch (e: Exception) { }
        a.ttsAutoNext = false
    }

    /** 朗读完一章后自动加载并朗读下一章 */
    @JvmStatic
    fun ttsAutoNextChapter(a: MainActivity) {
        if (!a.ttsAutoNext || a.ttsBook == null || a.ttsChapters == null) return
        val ni = a.ttsIdx + 1
        val chs = a.ttsChapters!!
        if (ni >= chs.length()) { a.ttsAutoNext = false; a.toast("全书朗读完毕"); return }
        a.ttsIdx = ni
        val ch = chs.optJSONObject(ni) ?: return
        val sid = a.ttsBook!!.optString("sid", "lnv")
        val curl = ch.optString("url", "")
        val cname2 = ch.optString("name", "")
        a.pool.execute {
            try {
                var t: String? = null
                val off = AppUtils.novelOfflineFile(a, a.ttsBook!!.optString("url", ""), curl)
                if (off.isFile && off.length() > 20) {
                    t = AppUtils.readFileUtf8(off)
                    val nl = t.indexOf('\n')
                    if (nl > 0) t = t.substring(nl + 1).trim()
                }
                if (t == null || t.trim().isEmpty()) t = Novels.content(sid, curl)
                val ft = t
                if (ft != null && ft.trim().length > 10) {
                    a.ui.post {
                        a.toast("朗读：$cname2")
                        speakChapter(a, ft)
                    }
                }
            } catch (e: Exception) { }
        }
    }

    @JvmStatic
    fun speakChapter(a: MainActivity, text: String?) {
        try {
            val plain = (text ?: "").replace("［插图］", "")
            if (a.tts == null) {
                a.tts = TextToSpeech(a) { _ ->
                    try {
                        a.tts!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) { }
                            override fun onDone(id: String?) {
                                a.ui.post { ttsAutoNextChapter(a) }
                            }
                            override fun onError(id: String?) { }
                        })
                    } catch (e: Exception) { }
                }
            }
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    val tts = a.tts ?: return@postDelayed
                    tts.setLanguage(Locale.CHINA)
                    val parts = Regex("(?<=[。！？\n])").split(plain)
                    val buf = StringBuilder()
                    for (p in parts) {
                        if (buf.length + p.length > 3500) break
                        buf.append(p)
                    }
                    val chunk = if (buf.isEmpty()) plain.substring(0, Math.min(2000, plain.length)) else buf.toString()
                    tts.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, "novel")
                    a.toast("开始朗读，再点一次菜单可停止")
                } catch (e: Exception) { a.toast("朗读失败：" + e.message) }
            }, 900)
        } catch (e: Exception) { a.toast("朗读不可用") }
    }

    @JvmStatic
    fun openNovelChapterFromBookmark(a: MainActivity, seed: JSONObject, cidx: Int, cname2: String) {
        val sid = seed.optString("sid", "lnv")
        val url = seed.optString("url", "")
        a.showPage(UiKit.indicator(a, "打开中…"))
        a.pool.execute {
            try {
                val ch = Novels.toc(sid, url)
                if (ch.length() == 0) throw Exception("目录为空")
                var idx = Math.min(Math.max(0, cidx), ch.length() - 1)
                val nm = cname2
                for (i in 0 until ch.length()) {
                    val c = ch.optJSONObject(i)
                    if (c != null && nm == c.optString("name", "")) { idx = i; break }
                }
                val fch = ch
                val fidx = idx
                a.ui.post { a.openNovelChapter(seed, fch, fidx) }
            } catch (e: Exception) {
                a.ui.post { a.toast("打开失败：" + (e.message ?: "网络错误")) }
            }
        }
    }

    @JvmStatic
    fun comicImageMenu(a: MainActivity, images: JSONArray, idx: Int) {
        val opts = arrayOf("🔍 看大图", "💾 保存这张图到相册", "💾 保存本话全部图片", "🔗 复制图片链接")
        AlertDialog.Builder(a)
            .setItems(opts) { _, w ->
                when (w) {
                    0 -> a.showZoomImage(images, idx)
                    1 -> saveComicImage(a, images, idx)
                    3 -> {
                        try {
                            val u = if (idx >= 0 && idx < images.length()) images.optString(idx, "") else ""
                            if (u.isEmpty()) { a.toast("没有链接"); return@setItems }
                            val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("url", u))
                            a.toast("已复制图片链接")
                        } catch (e: Exception) { a.toast("复制失败") }
                    }
                    else -> saveComicChapter(a, images)
                }
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun saveComicImage(a: MainActivity, images: JSONArray, idx: Int) {
        val u = if (idx >= 0 && idx < images.length()) images.optString(idx, "") else ""
        if (u.isEmpty()) { a.toast("没有图片"); return }
        a.toast("正在保存…")
        Thread {
            val ok = saveOneComicImage(a, u, a.comicRef())
            a.ui.post { a.toast(if (ok) "已保存到相册（Pictures/漫画阅读器）" else "保存失败") }
        }.start()
    }

    @JvmStatic
    fun saveComicChapter(a: MainActivity, images: JSONArray) {
        a.toast("正在保存本话 ${images.length()} 张…")
        Thread {
            var ok = 0
            for (i in 0 until images.length()) {
                if (saveOneComicImage(a, images.optString(i, ""), a.comicRef())) ok++
            }
            val fok = ok
            a.ui.post { a.toast("已保存 $fok 张到相册") }
        }.start()
    }

    @JvmStatic
    fun saveOneComicImage(a: MainActivity, url: String, ref: String): Boolean {
        try {
            var bmp: Bitmap? = null
            if (url.startsWith("file://")) {
                bmp = BitmapFactory.decodeFile(url.substring(7))
            } else {
                bmp = a.loader.fetchSync(url, ref)
            }
            if (bmp == null) return false
            val name = "manhua_" + System.currentTimeMillis() + "_" + Math.abs(url.hashCode()) + ".jpg"
            val cv = ContentValues()
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name)
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/漫画阅读器")
            } else {
                val dirPic = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "漫画阅读器")
                dirPic.mkdirs()
                val outF = File(dirPic, name)
                val fo = FileOutputStream(outF)
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, fo)
                fo.close()
                return true
            }
            val uri: Uri = a.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
            val os = a.contentResolver.openOutputStream(uri) ?: return false
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, os)
            os.close()
            return true
        } catch (e: Exception) { return false }
    }
}
