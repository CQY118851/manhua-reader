package com.dsh.manhua

import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray

/**
 * 其余小页面（Kotlin 重构）：帮助页、图源管理页。
 */
object PageScreens {

    // ---------------- 使用帮助 ----------------
    @JvmStatic
    fun showHelp(a: MainActivity) {
        val txt = a.readAsset("help.md") ?: "帮助文件缺失"
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, "帮助", Runnable { a.showShelf(null) }))

        val sv = ScrollView(a)
        val t = UiKit.text(a, txt, 12.5f, Theme.dim)
        t.setPadding(UiKit.dp(a, 14f), UiKit.dp(a, 12f), UiKit.dp(a, 14f), UiKit.dp(a, 30f))
        t.setTextIsSelectable(true)
        sv.addView(t)
        page.addView(UiKit.centeredContent(a, sv, 760f), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }

    // ---------------- 图源管理 ----------------
    @JvmStatic
    fun showSources(a: MainActivity) {
        val arr: JSONArray = a.store.sources.list()
        val page = LinearLayout(a)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.bg)
        page.addView(UiKit.topBar(a, "图源管理", Runnable { a.showShelf(null) }))

        val acts = UiKit.row(a)
        acts.setPadding(UiKit.dp(a, 12f), UiKit.dp(a, 4f), UiKit.dp(a, 12f), UiKit.dp(a, 8f))
        val addBtn = UiKit.button(a, "+ 添加图源", true)
        addBtn.setOnClickListener { a.addSourceDialog() }
        acts.addView(addBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val impBtn = UiKit.button(a, "导入 JSON", false)
        val ilp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        ilp.leftMargin = UiKit.dp(a, 8f)
        impBtn.setOnClickListener { a.importSourceFile() }
        acts.addView(impBtn, ilp)
        page.addView(acts)

        val sv = ScrollView(a)
        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(UiKit.dp(a, 12f), 0, UiKit.dp(a, 12f), UiKit.dp(a, 20f))
        val n = arr.length() + 1
        for (i in 0 until n) {
            val builtin = i == 0
            val o = if (builtin) null else arr.optJSONObject(i - 1)
            val nm = if (builtin) "◯ 包子漫画" else (o?.optString("name") ?: "")
            val rowv = UiKit.row(a)
            rowv.background = UiKit.roundBg(a, Theme.card, Theme.R_CARD)
            rowv.setPadding(UiKit.dp(a, 14f), UiKit.dp(a, 12f), UiKit.dp(a, 8f), UiKit.dp(a, 12f))
            val tt = LinearLayout(a)
            tt.orientation = LinearLayout.VERTICAL
            tt.addView(UiKit.text(a, nm, 14.5f, Theme.text))
            tt.addView(UiKit.text(a, if (builtin) "内置" else "自定义 · ${o?.optString("base") ?: ""}", 11f, Theme.dim))
            rowv.addView(tt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val up = UiKit.smallButton(a, "↑", false)
            up.setOnClickListener { a.moveSource(i, i - 1) }
            if (i == 0) up.isEnabled = false
            rowv.addView(up)
            val down = UiKit.smallButton(a, "↓", false)
            down.setOnClickListener { a.moveSource(i, i + 1) }
            if (i == n - 1) down.isEnabled = false
            rowv.addView(down)
            if (!builtin) {
                val del = UiKit.smallButton(a, "删", false)
                del.setTextColor(Theme.danger)
                del.setOnClickListener {
                    AlertDialog.Builder(a)
                        .setTitle("删除图源").setMessage("删除「$nm」？")
                        .setPositiveButton("删除") { d, w ->
                            a.store.sources.remove(nm)
                            a.showSources()
                        }.setNegativeButton("取消", null).show()
                }
                rowv.addView(del)
            }
            val llp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            llp.bottomMargin = UiKit.dp(a, 8f)
            body.addView(rowv, llp)
        }
        sv.addView(body)
        page.addView(UiKit.centeredContent(a, sv, 760f), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        a.showPage(page)
    }
}
