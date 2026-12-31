package com.king.win11

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import kotlin.math.abs

object InputBridge {

    const val ACTION_MOVE = 0
    const val ACTION_LEFT_DOWN = 1
    const val ACTION_LEFT_UP = 2
    const val ACTION_RIGHT_CLICK = 3
    const val ACTION_SCROLL = 4

    external fun nativeSendMouseEvent(action: Int, x: Float, y: Float, scrollDelta: Float)
    external fun nativeSendKeyEvent(keyCode: Int, isDown: Boolean)

    /**
     * Touch View ko Windows Mouse ki tarah chalata hai:
     * - Tap = Left Click
     * - Drag = Mouse Move / Click-Drag
     * - Long Press = Right Click
     * - 2-Finger Drag = Scroll
     */
    fun attachTouchToMouse(view: View, onLog: ((String) -> Unit)? = null) {
        val handler = Handler(Looper.getMainLooper())
        var downX = 0f
        var downY = 0f
        var lastTwoFingerY = 0f
        var isLongPressed = false

        val longPressRunnable = Runnable {
            isLongPressed = true
            nativeSendMouseEvent(ACTION_RIGHT_CLICK, downX, downY, 0f)
            onLog?.invoke("Right Click at (${downX.toInt()}, ${downY.toInt()})")
        }

        view.setOnTouchListener { _, event ->
            if (event.pointerCount == 2) {
                handler.removeCallbacks(longPressRunnable)
                when (event.actionMasked) {
                    MotionEvent.ACTION_POINTER_DOWN -> lastTwoFingerY = event.getY(0)
                    MotionEvent.ACTION_MOVE -> {
                        val deltaY = event.getY(0) - lastTwoFingerY
                        if (abs(deltaY) > 4f) {
                            nativeSendMouseEvent(ACTION_SCROLL, event.x, event.y, deltaY)
                            lastTwoFingerY = event.getY(0)
                        }
                    }
                }
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    isLongPressed = false
                    handler.postDelayed(longPressRunnable, 500L)
                    nativeSendMouseEvent(ACTION_MOVE, event.x, event.y, 0f)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dist = abs(event.x - downX) + abs(event.y - downY)
                    if (dist > 15f) {
                        handler.removeCallbacks(longPressRunnable)
                        nativeSendMouseEvent(ACTION_LEFT_DOWN, event.x, event.y, 0f)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (!isLongPressed) {
                        nativeSendMouseEvent(ACTION_LEFT_DOWN, event.x, event.y, 0f)
                        nativeSendMouseEvent(ACTION_LEFT_UP, event.x, event.y, 0f)
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                }
            }
            true
        }
    }

    /**
     * Jahan text input ki zaroorat ho wahan Android keyboard automatically kholne/band karne ke liye
     */
    fun setSoftKeyboardVisible(context: Context, targetView: View, show: Boolean) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) {
            targetView.requestFocus()
            imm.showSoftInput(targetView, InputMethodManager.SHOW_IMPLICIT)
        } else {
            imm.hideSoftInputFromWindow(targetView.windowToken, 0)
        }
    }
}
