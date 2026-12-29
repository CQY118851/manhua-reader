package com.dsh.manhua

import android.app.Activity
import android.content.res.Configuration
import android.view.View

/**
 * 全局设计系统（单一来源）：主题色板、固定色、圆角/间距常量。
 * 界面代码一律从这里取值，避免到处硬编码颜色导致风格不一致。
 */
object Theme {
    // ---- 当前主题（随 设置→外观 / 强调色 变化） ----
    @JvmField var dark = true
    @JvmField var bg = 0xFF0F1115.toInt()
    @JvmField var bg2 = 0xFF171A21.toInt()
    @JvmField var card = 0xFF1C2029.toInt()
    @JvmField var line = 0xFF2A2F3A.toInt()
    @JvmField var text = 0xFFE8EAF0.toInt()
    @JvmField var text2 = 0xFFC3C9D8.toInt()
    @JvmField var dim = 0xFF98A0B3.toInt()
    @JvmField var accent = 0xFF4F8CFF.toInt()

    // ---- 固定色（与主题无关的场景，例如阅读器/漫画的纯黑背景） ----
    @JvmField val black = 0xFF000000.toInt()
    @JvmField val white = 0xFFFFFFFF.toInt()
    @JvmField val onDark = 0xFFE8EAF0.toInt()
    @JvmField val onDarkDim = 0xFF9AA3B8.toInt()
    @JvmField val danger = 0xFFFF6B6B.toInt()
    @JvmField val dangerBg = 0xFFFF4D4F.toInt()
    @JvmField val ok = 0xFF57D38B.toInt()
    @JvmField val info = 0xFF7DD3FC.toInt()
    @JvmField val scrim = 0x88000000.toInt()

    // ---- 阅读器（小说/漫画）统一的深色外壳 ----
    @JvmField val readerBarBg = 0xFF0A0A0F.toInt()
    @JvmField val readerBarAlt = 0xFF14141C.toInt()
    @JvmField val readerPanel = 0xFF1A1A24.toInt()
    @JvmField val readerPanel2 = 0xFF23233A.toInt()
    @JvmField val onDarkDisabled = 0xFF555566.toInt()
    @JvmField val onDarkMuted = 0xFF8890A6.toInt()

    // ---- 统一圆角 / 间距（dp） ----
    const val R_CARD = 12f
    const val R_BTN = 11f
    const val R_INPUT = 10f
    const val R_CHIP = 9f
    const val GAP = 8f
    const val PAD_H = 14f

    /**
     * 按主题模式（light / dark / sys / 其它）与强调色索引应用调色板，并同步系统栏。
     */
    @JvmStatic
    fun applyTo(activity: Activity, themeMode: String, accentIndex: Int) {
        dark = when (themeMode) {
            "light" -> false
            "dark" -> true
            else -> (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }
        if (dark) {
            bg = 0xFF0F1115.toInt(); bg2 = 0xFF171A21.toInt(); card = 0xFF1C2029.toInt(); line = 0xFF2A2F3A.toInt()
            text = 0xFFE8EAF0.toInt(); text2 = 0xFFC3C9D8.toInt(); dim = 0xFF98A0B3.toInt(); accent = 0xFF4F8CFF.toInt()
        } else {
            bg = 0xFFF4F5F8.toInt(); bg2 = 0xFFEAEEF5.toInt(); card = 0xFFFFFFFF.toInt(); line = 0xFFDBE0EA.toInt()
            text = 0xFF191D25.toInt(); text2 = 0xFF3A4352.toInt(); dim = 0xFF616A7B.toInt(); accent = 0xFF2563EB.toInt()
        }
        when (accentIndex) {
            1 -> accent = if (dark) 0xFF22C55E.toInt() else 0xFF16A34A.toInt()
            2 -> accent = if (dark) 0xFFA855F7.toInt() else 0xFF7C3AED.toInt()
            3 -> accent = if (dark) 0xFFF97316.toInt() else 0xFFEA580C.toInt()
            4 -> accent = if (dark) 0xFFEF4444.toInt() else 0xFFDC2626.toInt()
        }
        try {
            val win = activity.window
            win.decorView.setBackgroundColor(bg)
            win.statusBarColor = bg
            win.navigationBarColor = bg
            val flags = win.decorView.systemUiVisibility
            val newFlags = if (dark)
                flags and (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()
            else
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            win.decorView.systemUiVisibility = newFlags
        } catch (_: Throwable) { }
    }

    /** 从 Store 配置读取主题模式与强调色并应用 */
    @JvmStatic
    fun apply(activity: Activity, store: Store, effectiveMode: String) {
        val ac = try { store.conf().optInt("accent", 0) } catch (_: Exception) { 0 }
        applyTo(activity, effectiveMode, ac)
    }
}
