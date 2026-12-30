package com.mytwin.screen

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.mytwin.MyTwinApp
import com.mytwin.capture.Channel
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Reads the chat on screen in WhatsApp, Messenger and Instagram. Read-only by design: this class
 * must never call performAction or dispatchGesture. Never logs message text.
 */
class ChatScreenService : AccessibilityService() {

    override fun onServiceConnected() = ScreenStore.setConnected(true)

    override fun onDestroy() {
        ScreenStore.setConnected(false)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val eventPackage = event.packageName?.toString() ?: return
        val channel = Channel.forPackage(eventPackage, defaultSmsPackage = null) ?: return
        val graph = (application as MyTwinApp).graph
        if (!graph.prefs.screenReading.value || channel !in graph.prefs.channels.value) return
        val rootInfo = rootInActiveWindow ?: return
        // The active window can already belong to another app when the event arrives.
        if (rootInfo.packageName?.toString() != eventPackage) return

        val budget = intArrayOf(MAX_NODES)
        val root = rootInfo.toScreenNode(0, budget)
        val result = readerFor(channel).read(root)
        ScreenStore.put(channel, result)
        if (result is ReadResult.Chat) graph.pipeline.onScreen(result.chat)
        if (ScreenStore.saveLayouts.value) saveMasked(channel, root)
    }

    private fun readerFor(channel: Channel): ChatScreenReader = when (channel) {
        Channel.WHATSAPP -> WhatsAppScreenReader
        else -> PendingScreenReader
    }

    private fun saveMasked(channel: Channel, root: ScreenNode) {
        // Only screens with a text box: chats, not feeds or lists.
        if (root.walk().none { it.className.endsWith("EditText") }) return
        val dir = File(filesDir, "layouts").apply { mkdirs() }
        File(dir, "${channel.name.lowercase()}.json")
            .writeText(json.encodeToString(ScreenNode.serializer(), LayoutMask.mask(root)))
        ScreenStore.markSaved(channel)
    }

    private fun AccessibilityNodeInfo.toScreenNode(depth: Int, budget: IntArray): ScreenNode {
        budget[0]--
        val bounds = Rect().also(::getBoundsInScreen)
        val kids = if (depth >= MAX_DEPTH) emptyList() else (0 until childCount).mapNotNull { i ->
            if (budget[0] <= 0) null
            else getChild(i)?.takeIf { it.isVisibleToUser }?.toScreenNode(depth + 1, budget)
        }
        return ScreenNode(
            className = className?.toString().orEmpty(),
            viewId = viewIdResourceName,
            // Never read passwords, or a half-typed message in the text box.
            text = if (isPassword || isEditable) null else text?.toString(),
            description = contentDescription?.toString(),
            left = bounds.left, top = bounds.top, right = bounds.right, bottom = bounds.bottom,
            children = kids,
        )
    }

    private companion object {
        const val MAX_NODES = 3000
        const val MAX_DEPTH = 60
        val json = Json { prettyPrint = true }
    }
}
