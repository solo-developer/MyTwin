package com.mytwin.draft

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mytwin.MyTwinApp
import com.mytwin.ui.MainActivity
import kotlinx.coroutines.launch

/** Handles the buttons on MyTwin's notifications. */
class DraftActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as MyTwinApp).graph
        if (intent.action == AWAY_OFF) return graph.prefs.turnOffAway()
        val extra = if (intent.action == PROMISE_DONE || intent.action == PROMISE_TOMORROW) EXTRA_REMINDER else MainActivity.EXTRA_DRAFT
        val id = intent.getLongExtra(extra, -1).takeIf { it >= 0 } ?: return
        val done = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    SEND -> graph.pipeline.sendFromNotification(id)
                    SCHEDULE -> graph.pipeline.scheduleFromNotification(id, intent.getLongExtra(EXTRA_WAIT, 0))
                    UNSCHEDULE -> graph.pipeline.unschedule(id)
                    DISMISS -> graph.pipeline.dismiss(id)
                    PROMISE_DONE -> graph.reminders.done(id)
                    PROMISE_TOMORROW -> graph.reminders.tomorrow(id)
                }
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        const val SEND = "com.mytwin.SEND_DRAFT"
        const val SCHEDULE = "com.mytwin.SCHEDULE_DRAFT"
        const val UNSCHEDULE = "com.mytwin.UNSCHEDULE_DRAFT"
        /** Counted from the tap, so the button does what its label says. */
        const val EXTRA_WAIT = "wait"
        const val PROMISE_DONE = "com.mytwin.PROMISE_DONE"
        const val PROMISE_TOMORROW = "com.mytwin.PROMISE_TOMORROW"
        const val EXTRA_REMINDER = "reminder"
        const val AWAY_OFF = "com.mytwin.AWAY_OFF"
        const val DISMISS = "com.mytwin.DISMISS_DRAFT"
    }
}
