package com.eyecontrol

import android.app.Activity
import android.os.Bundle
import android.view.MotionEvent
import android.widget.TextView
import kotlin.math.abs

/** Runs in the test APK's own window. Its label records a touch delivered by Android. */
class SwipeReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var startX = 0f
        var startY = 0f
        val label = TextView(this).apply { text = "Waiting for touch" }
        label.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = event.x; startY = event.y }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - startX
                    val dy = event.y - startY
                    label.text = when {
                        abs(dx) > label.width * .3f -> if (dx > 0) "Swipe right" else "Swipe left"
                        abs(dy) > label.height * .3f -> if (dy < 0) "Swipe up" else "Swipe down"
                        else -> "Tap"
                    }
                    label.performClick()
                }
            }
            true
        }
        setContentView(label)
    }
}
