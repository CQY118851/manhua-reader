package com.dsh.manhua

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray

/** 支持双指缩放、拖动、双击放大、左右滑动切图的 ImageView（Kotlin 重构） */
class ZoomImageView(c: Context) : ImageView(c) {
    interface SwipeListener { fun onSwipe(dir: Int) }

    private val mx = Matrix()
    private var baseScale = 1f
    private var curScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val sg: ScaleGestureDetector
    private var listener: SwipeListener? = null

    init {
        scaleType = ScaleType.MATRIX
        sg = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                var f = d.scaleFactor
                curScale *= f
                if (curScale < baseScale * 0.9f) f = 1f
                mx.postScale(f, f, d.focusX, d.focusY)
                imageMatrix = mx
                return true
            }
        })
    }

    fun setOnSwipeListener(l: SwipeListener?) { listener = l }

    fun resetZoom() {
        post { fitCenter() }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fitCenter()
    }

    fun fitCenter() {
        val d = drawable ?: return
        if (width == 0) return
        val iw = d.intrinsicWidth.toFloat()
        val ih = d.intrinsicHeight.toFloat()
        if (iw <= 0 || ih <= 0) return
        scaleTo(iw, ih)
    }

    private fun scaleTo(iw: Float, ih: Float) {
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0 || vh <= 0) return
        baseScale = Math.min(vw / iw, vh / ih)
        curScale = baseScale
        mx.reset()
        mx.postScale(baseScale, baseScale)
        mx.postTranslate((vw - iw * baseScale) / 2f, (vh - ih * baseScale) / 2f)
        imageMatrix = mx
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        sg.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; dragging = false }
            MotionEvent.ACTION_POINTER_DOWN -> { dragging = false }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    if (Math.abs(dx) > 6 || Math.abs(dy) > 6) dragging = true
                    if (curScale > baseScale * 1.02f) {
                        mx.postTranslate(dx, dy)
                        imageMatrix = mx
                    }
                    lastX = e.x; lastY = e.y
                }
            }
            MotionEvent.ACTION_UP -> {
                val totalDx = e.x - lastX
                if (!dragging && curScale <= baseScale * 1.02f && Math.abs(totalDx) > dpStatic(context, 60)) {
                    listener?.onSwipe(if (totalDx < 0) 1 else -1)
                }
            }
        }
        performClick()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        private fun dpStatic(c: Context, v: Int): Int =
            (v * c.resources.displayMetrics.density + 0.5f).toInt()
    }
}

/** 大图查看 + 横屏双页翻页（Kotlin 重构） */
object ComicPagerScreen {

    @JvmStatic
    fun showZoomImage(a: MainActivity, images: JSONArray, start: Int) {
        if (images.length() == 0) return
        val cur = intArrayOf(Math.max(0, Math.min(start, images.length() - 1)))
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(0xFF000000.toInt())

        val bar = UiKit.row(a)
        bar.setBackgroundColor(Theme.readerBarBg)
        bar.setPadding(UiKit.dp(a, 8f), UiKit.dp(a, 8f), UiKit.dp(a, 8f), UiKit.dp(a, 8f))
        val back = UiKit.smallButton(a, "返回", false)
        back.setOnClickListener { a.showReader(a.currentChName, a.currentImages) }
        bar.addView(back)
        val title = UiKit.text(a, "${cur[0] + 1} / ${images.length()}", 14f, Theme.onDark)
        title.gravity = Gravity.CENTER
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val fit = UiKit.smallButton(a, "原始大小", false)
        bar.addView(fit)
        page.addView(bar)

        val ziv = ZoomImageView(a)
        ziv.setBackgroundColor(0xFF000000.toInt())
        page.addView(ziv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val show = Runnable {
            title.text = "${cur[0] + 1} / ${images.length()}"
            val u = images.optString(cur[0], "")
            if (u.startsWith("file://")) {
                try { ziv.setImageBitmap(BitmapFactory.decodeFile(u.substring(7))) } catch (e: Exception) { ziv.setImageDrawable(null) }
            } else {
                ziv.setImageDrawable(null)
                a.loader.load(u, a.imageRef(u), ziv, 0)
            }
            ziv.resetZoom()
        }
        fit.setOnClickListener { ziv.resetZoom() }
        ziv.setOnSwipeListener(object : ZoomImageView.SwipeListener {
            override fun onSwipe(dir: Int) {
                val np = cur[0] + dir
                if (np < 0 || np >= images.length()) return
                cur[0] = np
                show.run()
            }
        })
        show.run()
        a.showPage(page)
    }

    @JvmStatic
    fun loadPageImage(a: MainActivity, iv: ImageView, images: JSONArray, i: Int) {
        if (i < 0 || i >= images.length()) {
            iv.setImageDrawable(null)
            iv.alpha = 0f
            return
        }
        iv.alpha = 1f
        val u = images.optString(i, "")
        if (u.startsWith("file://")) {
            try { iv.setImageBitmap(BitmapFactory.decodeFile(u.substring(7))) } catch (e: Exception) { iv.setImageDrawable(null) }
        } else if (u.isNotEmpty()) {
            iv.setImageDrawable(null)
            a.loader.load(u, a.imageRef(u), iv, 0)
        }
    }

    @JvmStatic
    fun dualPager(a: MainActivity, images: JSONArray, onTap: Runnable?, onLongTap: Runnable?): View {
        val total = (images.length() + 1) / 2
        val cur = intArrayOf(0)
        val holder = FrameLayout(a)
        holder.setBackgroundColor(Color.BLACK)
        val rowv = LinearLayout(a)
        rowv.orientation = LinearLayout.HORIZONTAL
        val ivL = ImageView(a)
        val ivR = ImageView(a)
        for (iv in arrayOf(ivL, ivR)) {
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setBackgroundColor(Color.BLACK)
            rowv.addView(iv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        holder.addView(rowv, FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))

        val tag = UiKit.text(a, "1 / $total", 13f, Theme.onDarkDim)
        tag.setPadding(UiKit.dp(a, 12f), UiKit.dp(a, 4f), UiKit.dp(a, 12f), UiKit.dp(a, 4f))
        tag.setBackgroundColor(Theme.scrim)
        val tlp = FrameLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        tlp.bottomMargin = UiKit.dp(a, 10f)
        holder.addView(tag, tlp)

        val rtl = a.comicRtl()
        val render = Runnable {
            val p = cur[0]
            if (rtl) {
                loadPageImage(a, ivL, images, p * 2 + 1)
                loadPageImage(a, ivR, images, p * 2)
            } else {
                loadPageImage(a, ivL, images, p * 2)
                loadPageImage(a, ivR, images, p * 2 + 1)
            }
            tag.text = "${p + 1} / $total"
            try {
                val np = p + 1
                if (np < total) {
                    val i1 = if (rtl) np * 2 + 1 else np * 2
                    val i2 = if (rtl) np * 2 else np * 2 + 1
                    if (i1 >= 0 && i1 < images.length()) {
                        val u1 = images.optString(i1, "")
                        a.loader.load(u1, a.imageRef(u1), ImageView(a), 0)
                    }
                    if (i2 >= 0 && i2 < images.length()) {
                        val u2 = images.optString(i2, "")
                        a.loader.load(u2, a.imageRef(u2), ImageView(a), 0)
                    }
                }
            } catch (e: Exception) { }
        }
        render.run()

        holder.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f
            var sy = 0f
            var st = 0L
            var lastTap = 0L
            fun flip(d: Int) {
                val np = cur[0] + d
                if (np < 0 || np >= total) return
                cur[0] = np
                render.run()
            }
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                if (e.action == MotionEvent.ACTION_DOWN) {
                    sx = e.x; sy = e.y; st = System.currentTimeMillis()
                    return true
                }
                if (e.action == MotionEvent.ACTION_UP) {
                    val dx = e.x - sx
                    val dy = e.y - sy
                    val dt = System.currentTimeMillis() - st
                    if (Math.abs(dx) > UiKit.dp(a, 45f) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        val dir = if (dx < 0) 1 else -1
                        flip(if (rtl) -dir else dir)
                    } else if (Math.abs(dx) < UiKit.dp(a, 18f) && Math.abs(dy) < UiKit.dp(a, 18f) && dt < 450) {
                        val now = System.currentTimeMillis()
                        if (now - lastTap < 320) {
                            lastTap = 0
                            showZoomImage(a, images, cur[0] * 2)
                            return true
                        }
                        lastTap = now
                        val w = v.width.toFloat()
                        val x = e.x
                        if (x < w * 0.3f) {
                            flip(if (rtl) 1 else -1)
                        } else if (x > w * 0.7f) {
                            flip(if (rtl) -1 else 1)
                        } else if (onTap != null) {
                            onTap.run()
                        }
                    }
                    return true
                }
                return true
            }
        })
        holder.setOnLongClickListener {
            if (onLongTap != null) { onLongTap.run(); return@setOnLongClickListener true }
            a.comicImageMenu(images, cur[0] * 2)
            true
        }
        return holder
    }
}
