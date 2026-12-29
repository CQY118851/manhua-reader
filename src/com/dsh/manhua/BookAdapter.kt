package com.dsh.manhua

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** 书架/搜索结果的网格卡片适配器（Kotlin 重构）：封面 + 标签 + 进度/来源/作者 */
class BookAdapter @JvmOverloads constructor(
    private val a: MainActivity,
    var data: JSONArray,
    private val shelfMode: Boolean,
    private val novelMode: Boolean = false
) : BaseAdapter() {

    private val itemW: Int
    private val coverH: Int

    init {
        val sw = a.resources.displayMetrics.widthPixels
        itemW = (sw - UiKit.dp(a, 20f) - UiKit.dp(a, 10f) * (a.cols - 1)) / a.cols
        coverH = itemW * 4 / 3
    }

    override fun getCount(): Int = data.length()
    override fun getItem(p: Int): Any? = data.optJSONObject(p)
    override fun getItemId(p: Int): Long = p.toLong()

    override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
        val o = data.optJSONObject(p)
        val card = LinearLayout(a)
        card.orientation = LinearLayout.VERTICAL
        card.background = UiKit.roundBg(a, Theme.card, 14f)

        val coverBox = FrameLayout(a)
        val iv = ImageView(a)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundColor(Theme.bg2)
        iv.clipToOutline = true
        val cover = o?.optString("cover", "") ?: ""
        if (cover.isNotEmpty()) a.loader.load(cover, o?.optString("ref", "") ?: "", iv, 0)
        coverBox.addView(iv, FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, coverH))

        val unreadN = o?.optInt("unread", 0) ?: 0
        if (unreadN > 0) {
            val badge = TextView(a)
            badge.text = "更新 $unreadN"
            badge.setTextSize(10f)
            badge.setTextColor(Theme.white)
            badge.background = UiKit.roundBg(a, Theme.dangerBg, 8f)
            badge.setPadding(UiKit.dp(a, 6f), UiKit.dp(a, 2f), UiKit.dp(a, 6f), UiKit.dp(a, 2f))
            val blp = FrameLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            blp.gravity = Gravity.TOP or Gravity.END
            blp.topMargin = UiKit.dp(a, 6f)
            blp.rightMargin = UiKit.dp(a, 6f)
            coverBox.addView(badge, blp)
        }
        card.addView(coverBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, coverH))

        if (o != null) {
            card.setOnLongClickListener {
                if (novelMode) a.novelShelfItemMenu(o) else a.comicShelfItemMenu(o)
                true
            }
        }

        val bodyV = LinearLayout(a)
        bodyV.orientation = LinearLayout.VERTICAL
        bodyV.setPadding(UiKit.dp(a, 9f), UiKit.dp(a, 7f), UiKit.dp(a, 9f), UiKit.dp(a, 10f))
        val nm = o?.optString("name", "未知") ?: "未知"
        val name = UiKit.text(a, nm, 13.5f, Theme.text)
        name.maxLines = 2
        name.ellipsize = TextUtils.TruncateAt.END
        bodyV.addView(name)

        if (!novelMode && o != null &&
            (o.optInt("lastIdx", -1) >= 0 || o.optString("progressChapter", "").isNotEmpty())) {
            val prog = TextView(a)
            val last = o.optString("progressChapter", "")
            prog.text = if (last.isEmpty()) "读到第 ${o.optInt("lastIdx", 0) + 1} 话" else "读到 $last"
            prog.setTextSize(10f)
            prog.setTextColor(Theme.onDarkDim)
            prog.setPadding(UiKit.dp(a, 2f), UiKit.dp(a, 2f), UiKit.dp(a, 2f), 0)
            bodyV.addView(prog)
        }

        var sub = ""
        if (shelfMode && o != null) {
            val ch = o.optString("chapterName", "")
            val srcTag = if (novelMode) " · " + Novels.nameOf(o.optString("sid", "sq")) else ""
            val totalCh = o.optInt("chapterCount", 0)
            var curCh = -1
            try {
                val pr0 = a.store.novelProgress().optJSONObject(o.optString("url", ""))
                if (pr0 != null) curCh = pr0.optInt("idx", -1)
            } catch (e: Exception) { }
            var progTag = ""
            if (novelMode && totalCh > 0 && curCh >= 0) {
                progTag = " · " + (curCh + 1) + "/" + totalCh + "（" + Math.round((curCh + 1) * 100.0 / totalCh) + "%）"
            }
            sub = when {
                ch.isNotEmpty() -> "读到 " + ch + progTag + srcTag
                novelMode && progTag.isNotEmpty() -> progTag.substring(3) + srcTag
                o.optString("author", "").isNotEmpty() -> o.optString("author")
                else -> ""
            }
        } else if (o != null) {
            sub = o.optString("author", "")
            if (sub.isEmpty() || "null" == sub) sub = o.optString("source", "")
        }

        val newCh = if (shelfMode && o != null) o.optInt("unread", 0) else 0
        if (newCh > 0) {
            val nb = UiKit.text(a, "+$newCh 新章", 11.5f, Theme.danger)
            nb.isSingleLine = true
            nb.setPadding(0, UiKit.dp(a, 3f), 0, 0)
            bodyV.addView(nb)
        }
        if (sub.isNotEmpty()) {
            val st = UiKit.text(a, sub, 11.5f, Theme.dim)
            st.isSingleLine = true
            st.ellipsize = TextUtils.TruncateAt.END
            st.setPadding(0, UiKit.dp(a, 3f), 0, 0)
            bodyV.addView(st)
        }
        card.addView(bodyV)

        card.setOnClickListener {
            if (o == null) return@setOnClickListener
            if (novelMode || "novel" == a.shelfMode) a.openNovel(o) else a.openDetail(o)
        }
        return card
    }
}
