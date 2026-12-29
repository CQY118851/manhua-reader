package com.dsh.manhua

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 统一控件工厂：全 App 的按钮 / 顶栏 / 卡片 / 输入框 / 提示等都由这里创建，
 * 保证圆角、字号、内外边距、配色一致。
 */
object UiKit {

    // ---------- 单位 ----------
    @JvmStatic
    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    // ---------- 基础容器 ----------
    @JvmStatic
    fun row(ctx: Context): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.HORIZONTAL
        l.gravity = Gravity.CENTER_VERTICAL
        return l
    }

    @JvmStatic
    fun column(ctx: Context): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        return l
    }

    // ---------- 文本 ----------
    @JvmStatic
    fun text(ctx: Context, text: String, sizeSp: Float, color: Int): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextSize(sizeSp)
        t.setTextColor(color)
        return t
    }

    /** 分段标题（设置分组、列表小标题统一用这个） */
    @JvmStatic
    fun sectionTitle(ctx: Context, text: String): TextView {
        val t = text(ctx, text, 12f, Theme.dim)
        t.setPadding(dp(ctx, Theme.PAD_H), dp(ctx, 10f), dp(ctx, Theme.PAD_H), dp(ctx, 4f))
        return t
    }

    // ---------- 背景 ----------
    @JvmStatic
    fun roundBg(ctx: Context, color: Int, radiusDp: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(ctx, radiusDp).toFloat()
        return g
    }

    @JvmStatic
    fun outlineBg(ctx: Context, fill: Int, radiusDp: Float, strokeColor: Int, strokeDp: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = dp(ctx, radiusDp).toFloat()
        g.setStroke(dp(ctx, strokeDp), strokeColor)
        return g
    }

    // ---------- 按钮 ----------
    @JvmStatic
    fun button(ctx: Context, text: String, primary: Boolean): Button {
        val b = Button(ctx)
        b.text = text
        b.isAllCaps = false
        b.setTextSize(14.5f)
        b.setTextColor(if (primary) Theme.white else Theme.text)
        b.background = if (primary) roundBg(ctx, Theme.accent, Theme.R_BTN)
                       else outlineBg(ctx, Theme.bg2, Theme.R_BTN, Theme.line, 1f)
        val ph = dp(ctx, 12f); val pv = dp(ctx, 8f)
        b.setPadding(ph, pv, ph, pv)
        b.minHeight = 0
        b.minimumHeight = 0
        b.minWidth = 0
        b.minimumWidth = 0
        return b
    }

    @JvmStatic
    fun smallButton(ctx: Context, text: String, primary: Boolean): Button {
        val b = button(ctx, text, primary)
        b.setTextSize(12.5f)
        val ph = dp(ctx, 9f); val pv = dp(ctx, 5f)
        b.setPadding(ph, pv, ph, pv)
        return b
    }

    /** 纯文字按钮（弱操作，如取消/清除/已读） */
    @JvmStatic
    fun textButton(ctx: Context, text: String, color: Int): TextView {
        val t = text(ctx, text, 13f, color)
        val ph = dp(ctx, 8f); val pv = dp(ctx, 6f)
        t.setPadding(ph, pv, ph, pv)
        return t
    }

    // ---------- 输入框 ----------
    @JvmStatic
    fun inputStyle(ctx: Context, e: android.widget.EditText) {
        e.setTextColor(Theme.text)
        e.setHintTextColor(Theme.dim)
        e.setTextSize(13f)
        e.setSingleLine(true)
        e.background = outlineBg(ctx, Theme.bg2, Theme.R_INPUT, Theme.line, 1f)
        val ph = dp(ctx, 10f); val pv = dp(ctx, 7f)
        e.setPadding(ph, pv, ph, pv)
    }

    // ---------- 顶栏 ----------
    /**
     * 统一顶栏：左「‹」返回 + 标题（17sp），可附右侧控件。
     * @param onBack 为 null 时不显示返回箭头
     */
    @JvmStatic
    fun topBar(ctx: Context, title: String, onBack: Runnable?): LinearLayout {
        val bar = row(ctx)
        bar.setBackgroundColor(Theme.bg)
        bar.setPadding(dp(ctx, 6f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
        if (onBack != null) {
            val b = text(ctx, "‹", 30f, Theme.text)
            b.gravity = Gravity.CENTER
            b.width = dp(ctx, 38f)
            b.height = dp(ctx, 38f)
            b.setOnClickListener { onBack.run() }
            bar.addView(b)
        }
        val t = text(ctx, title, 17f, Theme.text)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.setPadding(dp(ctx, if (onBack != null) 2f else 10f), 0, 0, 0)
        bar.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    // ---------- 加载指示 ----------
    @JvmStatic
    fun indicator(ctx: Context, msg: String): View {
        val l = column(ctx)
        l.gravity = Gravity.CENTER
        l.setBackgroundColor(Theme.bg)
        l.addView(ProgressBar(ctx))
        val t = text(ctx, msg, 14f, Theme.dim)
        t.setPadding(0, dp(ctx, 12f), 0, 0)
        l.addView(t)
        return l
    }

    // ---------- 分隔线 ----------
    @JvmStatic
    fun divider(ctx: Context): View {
        val v = View(ctx)
        v.setBackgroundColor(Theme.line)
        return v
    }

    // ---------- 列表行（设置页/列表统一） ----------
    @JvmStatic
    fun listRow(ctx: Context, title: String, value: String?, subtitle: String?, onClick: Runnable?): LinearLayout {
        val it = row(ctx)
        it.background = roundBg(ctx, Theme.card, Theme.R_CARD)
        it.setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f))
        if (subtitle.isNullOrEmpty()) {
            val t = text(ctx, title, 15f, Theme.text)
            t.maxLines = 2
            it.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            val col = column(ctx)
            val t = text(ctx, title, 15f, Theme.text)
            t.maxLines = 2
            col.addView(t)
            val st = text(ctx, subtitle, 12f, Theme.dim)
            st.setPadding(0, dp(ctx, 3f), 0, 0)
            col.addView(st)
            it.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (!value.isNullOrEmpty()) {
            val v = text(ctx, value, 12.5f, Theme.dim)
            v.setPadding(0, 0, dp(ctx, 6f), 0)
            it.addView(v)
        }
        it.addView(text(ctx, "›", 18f, Theme.dim))
        if (onClick != null) it.setOnClickListener { onClick.run() }
        return it
    }

    // ---------- 阅读器深色外壳（小说/漫画统一） ----------
    @JvmStatic
    fun readerBar(ctx: Context): LinearLayout {
        val bar = row(ctx)
        bar.setBackgroundColor(Theme.readerBarBg)
        bar.setPadding(dp(ctx, 8f), dp(ctx, 8f), dp(ctx, 8f), dp(ctx, 8f))
        return bar
    }

    /** 阅读器工具栏里的按钮（深色底）：主按钮=强调色，次按钮=深灰面板 */
    @JvmStatic
    fun readerButton(ctx: Context, text: String, primary: Boolean): Button {
        val b = Button(ctx)
        b.text = text
        b.isAllCaps = false
        b.setTextSize(13f)
        b.setTextColor(if (primary) Theme.white else Theme.onDark)
        b.background = if (primary) roundBg(ctx, Theme.accent, Theme.R_CHIP)
                       else roundBg(ctx, Theme.readerPanel2, Theme.R_CHIP)
        val ph = dp(ctx, 10f); val pv = dp(ctx, 6f)
        b.setPadding(ph, pv, ph, pv)
        b.minHeight = 0
        b.minimumHeight = 0
        b.minWidth = 0
        b.minimumWidth = 0
        return b
    }

    /** 阅读器工具栏里的纯文字按钮（上一章/下一章/目录…） */
    @JvmStatic
    fun readerTextButton(ctx: Context, text: String, sizeSp: Float, color: Int): TextView {
        val t = text(ctx, text, sizeSp, color)
        t.setPadding(dp(ctx, 10f), dp(ctx, 8f), dp(ctx, 10f), dp(ctx, 8f))
        t.isClickable = true
        return t
    }

    /** 平板/横屏下把内容限制在 maxDp 宽并水平居中，避免列表被拉得过宽 */
    @JvmStatic
    fun centeredContent(ctx: Context, child: View, maxDp: Float): FrameLayout {
        val maxPx = dp(ctx, maxDp)
        val w = if (ctx.resources.displayMetrics.widthPixels > maxPx) maxPx
                else FrameLayout.LayoutParams.MATCH_PARENT
        val fl = FrameLayout(ctx)
        fl.addView(child, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        return fl
    }

    // ---------- 空状态 ----------
    @JvmStatic
    fun emptyState(ctx: Context, text: String): View {
        val l = column(ctx)
        l.gravity = Gravity.CENTER
        l.setBackgroundColor(Theme.bg)
        val t = text(ctx, text, 14f, Theme.dim)
        l.addView(t)
        return l
    }
}
