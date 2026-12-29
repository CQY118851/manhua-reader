package com.dsh.manhua

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray

/** 漫画阅读图片适配器（Kotlin 重构）：单页 / 双页（横屏双拼）+ 缩放 */
class ImageAdapter(private val a: MainActivity, private val images: JSONArray, private val twin: Boolean = false) : BaseAdapter() {
    var onTap: Runnable? = null
    var onLongTap: Runnable? = null
    var listRef: AbsListView? = null
    var lastDownX = -1f
    var zoom = 1f

    override fun getCount(): Int = if (twin) (images.length() + 1) / 2 else images.length()

    override fun getItem(p: Int): Any? = images.optString(if (twin) p * 2 else p, "")

    override fun getItemId(p: Int): Long = p.toLong()

    fun pageImage(i: Int, padL: Int, padR: Int): View {
        val iv = ImageView(a)
        iv.adjustViewBounds = true
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.setBackgroundColor(Color.BLACK)
        iv.setPadding(padL, 0, padR, 0)
        val z = if (zoom > 1.01f) zoom else 1f
        iv.scaleX = z
        iv.scaleY = z
        val u = if (i >= 0 && i < images.length()) images.optString(i, "") else ""
        if (u.startsWith("file://")) {
            try { iv.setImageBitmap(BitmapFactory.decodeFile(u.substring(7))) } catch (e: Exception) { iv.setImageDrawable(null) }
        } else if (u.isNotEmpty()) {
            iv.setImageDrawable(null)
            a.loader.load(u, a.imageRef(u), iv, 0)
        }
        return iv
    }

    fun dualView(p: Int): View {
        val h = LinearLayout(a)
        h.orientation = LinearLayout.HORIZONTAL
        h.setBackgroundColor(Color.BLACK)
        h.layoutParams = AbsListView.LayoutParams(-1, -2)
        h.addView(pageImage(p * 2, 0, UiKit.dp(a, 2f)), LinearLayout.LayoutParams(0, -2, 1f))
        h.addView(pageImage(p * 2 + 1, UiKit.dp(a, 2f), 0), LinearLayout.LayoutParams(0, -2, 1f))
        return h
    }

    override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
        if (twin) return dualView(p)
        val iv: ImageView = if (convertView is ImageView) convertView else {
            val n = ImageView(a)
            n.adjustViewBounds = true
            n.scaleType = ImageView.ScaleType.FIT_CENTER
            n.setBackgroundColor(Color.BLACK)
            n.layoutParams = AbsListView.LayoutParams(-1, -2)
            n
        }
        val u = images.optString(p, "")
        iv.tag = u
        if (onTap != null) iv.setOnClickListener { onTap!!.run() }
        if (u.startsWith("file://")) {
            try { iv.setImageBitmap(BitmapFactory.decodeFile(u.substring(7))) } catch (e: Exception) { iv.setImageDrawable(null) }
        } else {
            iv.setImageDrawable(null)
            a.loader.load(u, a.imageRef(u), iv, 0)
        }
        return iv
    }
}
