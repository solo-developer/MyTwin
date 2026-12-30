package com.mytwin.draft

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mytwin.MyTwinApp
import kotlinx.coroutines.launch

/** Alarms for telling the user something. Some minutes late is fine, so they need no permission, unlike [SendLater]. */
class QuietAlarms(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Replaces the alarm for [action]. Null only removes it. */
    fun set(action: String, at: Long?) {
        val due = PendingIntent.getBroadcast(
            context, 0, Intent(context, QuietAlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (at == null) alarms.cancel(due) else alarms.setWindow(AlarmManager.RTC_WAKEUP, at, SendLater.WINDOW_MS, due)
    }

    companion object {
        const val AWAY_OVER = "com.mytwin.AWAY_OVER"
        const val REMIND = "com.mytwin.REMIND"
    }
}

class QuietAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as MyTwinApp).graph
        val done = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    QuietAlarms.AWAY_OVER -> graph.endAwayIfOver()
                    QuietAlarms.REMIND -> graph.pipeline.remindDue()
                }
            } finally {
                done.finish()
            }
        }
    }
}
