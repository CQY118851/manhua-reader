package com.dsh.manhua

import android.app.AlertDialog
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import org.json.JSONArray
import org.json.JSONObject

/** 阅读器相关的小弹窗（Kotlin 重构）：亮度 / 本章搜索 / 背景色 / 睡眠定时 */
object ReaderDialogsScreen {

    @JvmStatic
    fun brightDialog(a: MainActivity) {
        val lp = a.window.attributes
        val curF = lp.screenBrightness
        val cur = if (curF < 0) 50 else (curF * 100).toInt()
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 10f), UiKit.dp(a, 20f), 0)
        val value = UiKit.text(a, "当前窗口亮度 $cur%（0=跟随系统）", 13f, Theme.dim)
        box.addView(value)
        val sb = SeekBar(a)
        sb.max = 100
        sb.progress = cur
        box.addView(sb)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                value.text = "当前窗口亮度 $p%" + if (p == 0) "（跟随系统）" else ""
            }
            override fun onStartTrackingTouch(s: SeekBar?) { }
            override fun onStopTrackingTouch(s: SeekBar?) { }
        })
        AlertDialog.Builder(a)
            .setTitle("亮度调节")
            .setView(box)
            .setPositiveButton("应用") { _, _ ->
                val p = sb.progress
                val a2 = a.window.attributes
                a2.screenBrightness = if (p <= 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                      else Math.max(0.01f, p / 100f)
                a.window.attributes = a2
            }
            .setNeutralButton("恢复跟随系统") { _, _ ->
                val a2 = a.window.attributes
                a2.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                a.window.attributes = a2
            }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun searchInChapter(a: MainActivity, text: String?) {
        val et = EditText(a)
        et.hint = "输入关键词"
        UiKit.inputStyle(a, et)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiKit.dp(a, 20f), UiKit.dp(a, 10f), UiKit.dp(a, 20f), 0)
        box.addView(et)
        AlertDialog.Builder(a)
            .setTitle("本章搜索")
            .setView(box)
            .setPositiveButton("搜索") { _, _ ->
                val k = et.text.toString().trim()
                if (k.isEmpty()) return@setPositiveButton
                val src = (text ?: "").replace("［插图］", "")
                val hits = ArrayList<Int>()
                var from = 0
                while (hits.size < 50) {
                    val p = src.indexOf(k, from)
                    if (p < 0) break
                    hits.add(p)
                    from = p + k.length
                }
                if (hits.isEmpty()) { a.toast("本章没有找到「$k」"); return@setPositiveButton }
                val lines = Array(hits.size) { i ->
                    val p = hits[i]
                    val s2 = Math.max(0, p - 18)
                    val e2 = Math.min(src.length, p + k.length + 18)
                    "…" + src.substring(s2, e2).replace('\n', ' ') + "…"
                }
                AlertDialog.Builder(a)
                    .setTitle("「$k」命中 ${hits.size} 处")
                    .setItems(lines) { _, w2 ->
                        a.toast("第 ${hits[w2] + 1} 个字符处（可向上滚动定位）")
                    }.setNegativeButton("关闭", null).show()
            }
            .setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun pickNovelBg(a: MainActivity, book: JSONObject, chapters: JSONArray, idx: Int, cname: String?, text: String?) {
        val opts = arrayOf("跟随主题", "护眼米黄", "纯黑（夜间）", "纸白")
        val cur = a.novelBgMode()
        AlertDialog.Builder(a)
            .setTitle("阅读背景色" + (if (cur in opts.indices) "（当前：${opts[cur]}）" else ""))
            .setItems(opts) { _, w ->
                try { val c = a.store.conf(); c.put("novelBg", w); a.store.saveConf(c) } catch (e: Exception) { }
                a.pageRerender = null
                a.showNovelReader(book, chapters, idx, cname, text)
            }.setNegativeButton("取消", null).show()
    }

    @JvmStatic
    fun sleepTimerDialog(a: MainActivity) {
        val opts = arrayOf("10 分钟", "20 分钟", "30 分钟", "60 分钟", "关闭定时")
        AlertDialog.Builder(a)
            .setTitle("睡眠定时（到点自动关屏）")
            .setItems(opts) { _, w ->
                val prev = a.sleepRunnable
                if (prev != null) {
                    try { a.ui.removeCallbacks(prev) } catch (e: Exception) { }
                    a.sleepRunnable = null
                }
                if (w == 4) { a.toast("已关闭睡眠定时"); return@setItems }
                val mins = intArrayOf(10, 20, 30, 60)[w]
                val r = Runnable {
                    try { a.toast("睡眠定时到，已暂停阅读") } catch (e: Exception) { }
                    try { a.moveTaskToBack(true) } catch (e: Exception) { }
                }
                a.sleepRunnable = r
                a.ui.postDelayed(r, mins * 60L * 1000L)
                a.toast("已设定 $mins 分钟后停止")
            }.setNegativeButton("取消", null).show()
    }
}
