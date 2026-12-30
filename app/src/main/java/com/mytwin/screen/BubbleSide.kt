package com.mytwin.screen

import kotlin.math.abs

/** Works out who wrote a message from where its bubble sits: ours hug the right edge. */
object BubbleSide {
    /** Null when the bubble is centred, or too wide to tell. */
    fun isFromMe(bubble: ScreenNode, screen: ScreenNode): Boolean? {
        if (screen.width <= 0) return null
        val leftGap = bubble.left - screen.left
        val rightGap = screen.right - bubble.right
        if (abs(leftGap - rightGap) < screen.width * 0.06) return null
        return rightGap < leftGap
    }
}
