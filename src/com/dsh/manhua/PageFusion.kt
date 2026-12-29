package com.dsh.manhua

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * 二次净版后的多源画质合成：
 * - 只把与 AI 选中的基准页高度相似的来源当作同一份干净画面，避免把广告版本混进来；
 * - 相近画面按像素加权融合（降低压缩噪声），再做轻量 USM 锐化；
 * - 如果所有源都只有同一份广告，融合不会凭空恢复被遮挡的线条。
 */
object PageFusion {
    private const val MAX_DIM = 2600
    private const val BLOCK = 16
    private const val SIMILAR_MEAN = 5.0
    private const val SIMILAR_BLOCK = 18.0
    private const val MAX_EXTRA = 3
    private const val SHARPEN = 0.35

    @JvmStatic
    fun outDir(a: MainActivity, bookHash: String, pageKey: String): File {
        val d = File(File(File(a.store.dataDir, "clean-pages"), bookHash), pageKey)
        d.mkdirs()
        return d
    }

    @JvmStatic
    fun deleteSynth(a: MainActivity, bookHash: String, pageKey: String) {
        try {
            AppUtils.deleteTree(File(File(File(a.store.dataDir, "clean-pages"), bookHash), pageKey))
        } catch (e: Exception) { }
    }

    private fun log(a: MainActivity, msg: String) {
        try {
            File(a.filesDir, "fusion.log").appendText(
                (System.currentTimeMillis() / 1000).toString() + " " + msg + "\n"
            )
        } catch (e: Exception) { }
    }

    private fun load(a: MainActivity, url: String, ref: String): Bitmap? {
        return try {
            if (url.startsWith("file://")) {
                val f = File(url.substring(7))
                if (!f.isFile) return null
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.absolutePath, o)
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / (sample * 2) > MAX_DIM) sample *= 2
                val o2 = BitmapFactory.Options()
                o2.inSampleSize = sample
                BitmapFactory.decodeFile(f.absolutePath, o2)
            } else {
                a.loader.fetchSync(url, ref)
            }
        } catch (e: Exception) { null }
    }

    private fun cap(bmp: Bitmap): Bitmap {
        val max = maxOf(bmp.width, bmp.height)
        if (max <= MAX_DIM) return bmp
        val s = MAX_DIM.toDouble() / max
        val w = Math.max(1, Math.round(bmp.width * s).toInt())
        val h = Math.max(1, Math.round(bmp.height * s).toInt())
        val out = Bitmap.createScaledBitmap(bmp, w, h, true)
        try { bmp.recycle() } catch (e: Exception) { }
        return out
    }

    private fun luma(c: Int): Int {
        return (((c shr 16) and 0xff) * 299 + ((c shr 8) and 0xff) * 587 + (c and 0xff) * 114) / 1000
    }

    private fun similar(a: IntArray, b: IntArray, w: Int, h: Int): Boolean {
        val bw = (w + BLOCK - 1) / BLOCK
        val bh = (h + BLOCK - 1) / BLOCK
        val sums = LongArray(bw * bh)
        val cnt = IntArray(bw * bh)
        var sum = 0L
        var count = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val i = y * w + x
                val d = abs(luma(a[i]) - luma(b[i]))
                sum += d
                count++
                val bi = (y / BLOCK) * bw + (x / BLOCK)
                sums[bi] += d
                cnt[bi]++
                x += 2
            }
            y += 2
        }
        if (count == 0) return false
        val mean = sum.toDouble() / count
        var maxBlock = 0.0
        for (i in sums.indices) {
            if (cnt[i] > 0) {
                val m = sums[i].toDouble() / cnt[i]
                if (m > maxBlock) maxBlock = m
            }
        }
        return mean <= SIMILAR_MEAN && maxBlock <= SIMILAR_BLOCK
    }

    private fun clamp(v: Int): Int = if (v < 0) 0 else if (v > 255) 255 else v

    private fun unsharp(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until h) {
            val ym = if (y > 0) y - 1 else 0
            val yp = if (y < h - 1) y + 1 else h - 1
            for (x in 0 until w) {
                val xm = if (x > 0) x - 1 else 0
                val xp = if (x < w - 1) x + 1 else w - 1
                val c = src[y * w + x]
                val n = src[ym * w + x]
                val s = src[yp * w + x]
                val l = src[y * w + xm]
                val r = src[y * w + xp]
                val nw = src[ym * w + xm]
                val ne = src[ym * w + xp]
                val sw = src[yp * w + xm]
                val se = src[yp * w + xp]
                val cr = (c shr 16) and 0xff
                val cg = (c shr 8) and 0xff
                val cb = c and 0xff
                val br = (cr * 4 + (((n shr 16) and 0xff) + ((s shr 16) and 0xff) +
                    ((l shr 16) and 0xff) + ((r shr 16) and 0xff)) * 2 +
                    ((nw shr 16) and 0xff) + ((ne shr 16) and 0xff) +
                    ((sw shr 16) and 0xff) + ((se shr 16) and 0xff)) / 16
                val bg = (cg * 4 + (((n shr 8) and 0xff) + ((s shr 8) and 0xff) +
                    ((l shr 8) and 0xff) + ((r shr 8) and 0xff)) * 2 +
                    ((nw shr 8) and 0xff) + ((ne shr 8) and 0xff) +
                    ((sw shr 8) and 0xff) + ((se shr 8) and 0xff)) / 16
                val bb = (cb * 4 + ((n and 0xff) + (s and 0xff) +
                    (l and 0xff) + (r and 0xff)) * 2 +
                    (nw and 0xff) + (ne and 0xff) + (sw and 0xff) + (se and 0xff)) / 16
                val nr = clamp(Math.round(cr + SHARPEN * (cr - br)).toInt())
                val ng = clamp(Math.round(cg + SHARPEN * (cg - bg)).toInt())
                val nb = clamp(Math.round(cb + SHARPEN * (cb - bb)).toInt())
                out[y * w + x] = (c and 0xff000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return out
    }

    /**
     * 以 AI 选出的干净页为基准，只融合与它高度相似的其它源版本，再锐化。
     * 返回合成文件的 file:// 路径；失败返回 null（调用方回退到选中源 URL）。
     */
    @JvmStatic
    fun synthesize(
        a: MainActivity,
        bookHash: String,
        pageKey: String,
        page: Int,
        baseUrl: String,
        baseRef: String,
        others: List<Pair<String, String>>
    ): String? {
        var base: Bitmap? = null
        var outBmp: Bitmap? = null
        try {
            val b0 = load(a, baseUrl, baseRef) ?: return null
            base = cap(b0)
            val w = base.width
            val h = base.height
            val basePix = IntArray(w * h)
            base.getPixels(basePix, 0, w, 0, 0, w, h)
            val extras = ArrayList<IntArray>()
            var extraN = 0
            for ((u, ref) in others) {
                if (extraN >= MAX_EXTRA) break
                var bmp: Bitmap? = null
                try {
                    bmp = load(a, u, ref) ?: continue
                    val arB = bmp.width.toDouble() / Math.max(1, bmp.height)
                    val arBase = w.toDouble() / Math.max(1, h)
                    if (abs(arB - arBase) > 0.015) {
                        log(a, "page=$page skip aspect $arB vs $arBase")
                        continue
                    }
                    val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                    val pix = IntArray(w * h)
                    scaled.getPixels(pix, 0, w, 0, 0, w, h)
                    if (scaled !== bmp) try { scaled.recycle() } catch (e: Exception) { }
                    val same = similar(basePix, pix, w, h)
                    if (same) {
                        extras.add(pix)
                        extraN++
                    }
                    log(a, "page=$page candidate same=$same extra=$extraN")
                } catch (e: Exception) {
                    log(a, "page=$page candidate error ${e.message}")
                } finally {
                    try { bmp?.recycle() } catch (e: Exception) { }
                }
            }
            val fused = if (extras.isEmpty()) basePix else {
                val out = IntArray(w * h)
                val extraWeight = 400 / extras.size
                for (i in out.indices) {
                    val c = basePix[i]
                    var rr = ((c shr 16) and 0xff) * 600
                    var gg = ((c shr 8) and 0xff) * 600
                    var bb = (c and 0xff) * 600
                    for (e in extras) {
                        val ec = e[i]
                        rr += ((ec shr 16) and 0xff) * extraWeight
                        gg += ((ec shr 8) and 0xff) * extraWeight
                        bb += (ec and 0xff) * extraWeight
                    }
                    out[i] = (c and 0xff000000.toInt()) or
                        (clamp(rr / 1000) shl 16) or (clamp(gg / 1000) shl 8) or clamp(bb / 1000)
                }
                out
            }
            val sharpened = unsharp(fused, w, h)
            outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            outBmp.setPixels(sharpened, 0, w, 0, 0, w, h)
            if (ImageSr.available(a) && ImageSr.enabled(a)) {
                val sr = try { ImageSr.enhance(a, outBmp) } catch (e: Exception) { null }
                if (sr != null) {
                    try { outBmp.recycle() } catch (e: Exception) { }
                    outBmp = sr
                }
            }
            val dir = outDir(a, bookHash, pageKey)
            val f = File(dir, (page + 1).toString() + ".jpg")
            val ok = try {
                FileOutputStream(f).use { os -> outBmp.compress(Bitmap.CompressFormat.JPEG, 94, os) }
            } catch (e: Exception) { false }
            if (!ok) return null
            log(a, "page=$page fused=${extras.size + 1} size=${w}x$h out=" + f.length())
            return "file://" + f.absolutePath
        } catch (e: Exception) {
            log(a, "page=$page synth failed ${e.message}")
            return null
        } finally {
            try { base?.recycle() } catch (e: Exception) { }
            try { outBmp?.recycle() } catch (e: Exception) { }
        }
    }
}
