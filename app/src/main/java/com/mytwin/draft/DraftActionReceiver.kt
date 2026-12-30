package com.mytwin.draft

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mytwin.MyTwinApp
import com.mytwin.ui.MainActivity
import kotlinx.coroutines.launch

/** Handles the buttons on a draft notification. */
class DraftActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(MainActivity.EXTRA_DRAFT, -1).takeIf { it >= 0 } ?: return
        val graph = (context.applicationContext as MyTwinApp).graph
        val done = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    SEND -> graph.pipeline.sendFromNotification(id)
                    DISMISS -> graph.pipeline.dismiss(id)
                }
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        const val SEND = "com.mytwin.SEND_DRAFT"
        const val DISMISS = "com.mytwin.DISMISS_DRAFT"
    }
}
