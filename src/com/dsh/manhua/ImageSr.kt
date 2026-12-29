package com.dsh.manhua

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 第二模型：端侧 Real-ESRGAN ×4 超分（LiteRT/TFLite，约 1.3MB）。
 * 只负责“画质增强”计算；广告/水印的真实像素来自多源对比，不由它凭空编造。
 */
object ImageSr {
    private const val TAG = "ImageSr"
    private const val MODEL_ASSET = "realesrgan_x4v3.tflite"
    private const val MAX_SRC_DIM = 1500
    private const val MAX_OUT_DIM = 2200
    @Volatile private var assetsOk: Boolean? = null

    private fun log(a: Context, msg: String) {
        try {
            File(a.filesDir, "sr.log").appendText(
                (System.currentTimeMillis() / 1000).toString() + " " + msg + "\n"
            )
        } catch (e: Exception) { }
        Log.i(TAG, msg)
    }

    private fun ensureModel(a: Context): File? {
        return try {
            val f = File(a.cacheDir, MODEL_ASSET)
            if (!f.isFile || f.length() < 100_000) {
                a.assets.open(MODEL_ASSET).use { ins ->
                    val tmp = File(a.cacheDir, MODEL_ASSET + ".tmp")
                    tmp.outputStream().use { out -> ins.copyTo(out) }
                    if (f.exists()) f.delete()
                    if (!tmp.renameTo(f)) {
                        tmp.copyTo(f, overwrite = true)
                        tmp.delete()
                    }
                }
            }
            if (f.isFile && f.length() > 100_000) f else null
        } catch (e: Exception) { null }
    }

    @JvmStatic
    fun available(a: Context): Boolean {
        return try {
            val cached = assetsOk
            if (cached != null) return cached
            val ok = File(a.applicationInfo.nativeLibraryDir, "libtensorflowlite_jni.so").isFile &&
                ensureModel(a) != null
            assetsOk = ok
            ok
        } catch (e: Exception) { false }
    }

    @JvmStatic
    fun enabled(a: Context): Boolean {
        val act = a as? MainActivity ?: return true
        return try { act.store.conf().optBoolean("srEnhance", true) } catch (e: Exception) { true }
    }

    @JvmStatic
    fun toggleEnabled(a: MainActivity) {
        try {
            val c = a.store.conf()
            val now = !enabled(a)
            c.put("srEnhance", now)
            a.store.saveConf(c)
            a.toast(if (now) "已开启：去广告后用 Real-ESRGAN 提升清晰度（较慢）" else "已关闭：只做多源合成与轻量锐化")
        } catch (e: Exception) { a.toast("保存失败") }
        a.showSettings()
    }

    private fun newInterpreter(a: Context, threads: Int): Interpreter {
        val opts = Interpreter.Options()
        try { opts.setNumThreads(threads.coerceAtLeast(1)) } catch (e: Exception) { }
        val f = ensureModel(a) ?: throw IllegalStateException("缺少超分模型")
        return Interpreter(f, opts)
    }

    /**
     * 对干净的合成页做分块 Real-ESRGAN 超分；只放大到最多 2 倍/最长边 2200，
     * 超过 1500 的源页不再上采样，避免耗时失控。失败返回 null。
     */
    @JvmStatic
    fun enhance(a: MainActivity, src: Bitmap): Bitmap? {
        val w = src.width
        val h = src.height
        val maxDim = maxOf(w, h)
        if (maxDim > MAX_SRC_DIM || maxDim <= 0) return null
        val scale = minOf(2.0, MAX_OUT_DIM.toDouble() / maxDim)
        if (scale <= 1.05) return null
        val outW = Math.max(1, Math.round(w * scale).toInt())
        val outH = Math.max(1, Math.round(h * scale).toInt())
        var it: Interpreter? = null
        var outBmp: Bitmap? = null
        var tileBmp: Bitmap? = null
        try {
            val cores = try {
                Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
            } catch (e: Exception) { 4 }
            it = newInterpreter(a, cores)
            val inShape = it.getInputTensor(0).shape()
            val outShape = it.getOutputTensor(0).shape()
            if (inShape.size != 4 || outShape.size != 4) return null
            val ih = inShape[1]; val iw = inShape[2]; val ic = inShape[3]
            val oh = outShape[1]; val ow = outShape[2]; val oc = outShape[3]
            if (ic != 3 || oc != 3 || iw <= 0 || ih <= 0) return null
            val qp = it.getOutputTensor(0).quantizationParams()
            val scaleQ = qp.scale
            val zp = qp.zeroPoint
            val lut = IntArray(256)
            for (i in 0 until 256) {
                lut[i] = if (scaleQ > 0f) {
                    Math.round((i - zp) * scaleQ * 255.0).toInt().coerceIn(0, 255)
                } else i
            }
            val inN = ih * iw * ic
            val outN = oh * ow * oc
            val inBuf = ByteBuffer.allocateDirect(inN).order(ByteOrder.nativeOrder())
            val outBuf = ByteBuffer.allocateDirect(outN).order(ByteOrder.nativeOrder())
            val outBytes = ByteArray(outN)
            val srcPix = IntArray(w * h)
            src.getPixels(srcPix, 0, w, 0, 0, w, h)
            outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outBmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val tb = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
            tileBmp = tb
            val tilePix = IntArray(ow * oh)
            val t0 = System.currentTimeMillis()
            var tiles = 0
            var ty = 0
            while (ty < h) {
                var tx = 0
                while (tx < w) {
                    inBuf.rewind()
                    for (yy in 0 until ih) {
                        val sy = if (ty + yy < h) ty + yy else h - 1
                        val row = sy * w
                        for (xx in 0 until iw) {
                            val sx = if (tx + xx < w) tx + xx else w - 1
                            val c = srcPix[row + sx]
                            inBuf.put(((c shr 16) and 0xff).toByte())
                            inBuf.put(((c shr 8) and 0xff).toByte())
                            inBuf.put((c and 0xff).toByte())
                        }
                    }
                    inBuf.rewind()
                    outBuf.clear()
                    it.run(inBuf, outBuf)
                    outBuf.rewind()
                    outBuf.get(outBytes)
                    var p = 0
                    for (i in 0 until ow * oh) {
                        val r = lut[outBytes[p].toInt() and 0xff]
                        val g = lut[outBytes[p + 1].toInt() and 0xff]
                        val b = lut[outBytes[p + 2].toInt() and 0xff]
                        tilePix[i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
                        p += 3
                    }
                    tb.setPixels(tilePix, 0, ow, 0, 0, ow, oh)
                    val validW = minOf(iw, w - tx)
                    val validH = minOf(ih, h - ty)
                    val srcR = Math.max(1, (ow.toDouble() * validW / iw).toInt())
                    val srcB = Math.max(1, (oh.toDouble() * validH / ih).toInt())
                    val lx = Math.round(tx.toDouble() * outW / w).toInt()
                    val ly = Math.round(ty.toDouble() * outH / h).toInt()
                    val rx = Math.round((tx + validW).toDouble() * outW / w).toInt()
                    val ry = Math.round((ty + validH).toDouble() * outH / h).toInt()
                    canvas.drawBitmap(
                        tb,
                        Rect(0, 0, srcR, srcB),
                        Rect(lx, ly, rx, ry),
                        paint
                    )
                    tiles++
                    tx += iw
                }
                ty += ih
            }
            log(a, "enhance ${w}x$h -> ${outW}x$outH tiles=$tiles ms=${System.currentTimeMillis() - t0}")
            return outBmp ?: return null
        } catch (e: Throwable) {
            log(a, "enhance failed ${e.message}")
            try { outBmp?.recycle() } catch (x: Exception) { }
            return null
        } finally {
            try { tileBmp?.recycle() } catch (e: Exception) { }
            try { it?.close() } catch (e: Exception) { }
        }
    }

}
