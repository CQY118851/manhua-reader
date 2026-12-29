package com.dsh.manhua

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * 左滑露出单个“删除”按钮的行容器。
 * 平时内容卡片盖住红色按钮；左滑超过一半时吸附到打开状态，
 * 再点露出的“删除”按钮直接触发 onDelete（不弹确认框）。
 */
class SwipeDeleteRow(context: Context, content: View, private val onDelete: () -> Unit) : FrameLayout(context) {
    private val deleteWidth = UiKit.dp(context, 78f).toFloat()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val deleteView: TextView
    private val contentView: View = content
    private var downX = 0f
    private var downY = 0f
    private var startTx = 0f
    private var dragging = false
    private var opened = false
    private var tapOnDelete = false

    init {
        background = UiKit.roundBg(context, Theme.card, Theme.R_CARD)
        clipToOutline = true

        val btn = TextView(context)
        btn.text = "删除"
        btn.setTextSize(14f)
        btn.setTextColor(Theme.white)
        btn.gravity = Gravity.CENTER
        btn.setBackgroundColor(Theme.danger)
        btn.isClickable = true
        btn.visibility = View.INVISIBLE
        btn.setOnClickListener {
            close()
            onDelete()
        }
        deleteView = btn
        addView(btn, LayoutParams(UiKit.dp(context, 78f), LayoutParams.MATCH_PARENT, Gravity.END))
        addView(contentView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapOnDelete = opened && ev.x >= width - deleteWidth
                downX = ev.x
                downY = ev.y
                startTx = contentView.translationX
                dragging = false
                // 已经打开时，点内容区（非删除按钮）交给本容器处理：点击关闭，拖动继续。
                return opened && !tapOnDelete
            }
            MotionEvent.ACTION_MOVE -> {
                if (tapOnDelete) return false
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    dragging = true
                    closeOther()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                startTx = contentView.translationX
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx0 = ev.x - downX
                    if (Math.abs(dx0) <= touchSlop) return true
                    dragging = true
                }
                val tx = (startTx + (ev.x - downX)).coerceIn(-deleteWidth, 0f)
                contentView.translationX = tx
                deleteView.visibility = if (tx < -0.5f) View.VISIBLE else View.INVISIBLE
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    openOrClose(contentView.translationX <= -deleteWidth / 2f)
                } else if (opened) {
                    close()
                }
                dragging = false
                return true
            }
        }
        return true
    }

    private fun openOrClose(open: Boolean) {
        opened = open
        if (open) {
            deleteView.visibility = View.VISIBLE
            openedRow = WeakReference(this)
        }
        contentView.animate().cancel()
        contentView.animate()
            .translationX(if (open) -deleteWidth else 0f)
            .setDuration(140)
            .withEndAction {
                if (!opened) {
                    deleteView.visibility = View.INVISIBLE
                    if (openedRow?.get() === this) openedRow = null
                }
            }
            .start()
    }

    private fun close() {
        if (opened || contentView.translationX != 0f) openOrClose(false)
    }

    private fun closeOther() {
        val old = openedRow?.get()
        if (old != null && old !== this) old.close()
    }

    companion object {
        private var openedRow: WeakReference<SwipeDeleteRow>? = null
    }
}
