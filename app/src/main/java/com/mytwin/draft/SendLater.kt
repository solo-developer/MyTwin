package com.mytwin.draft

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mytwin.MyTwinApp
import com.mytwin.ui.MainActivity
import kotlinx.coroutines.launch

/** Wakes the app when an approved reply is due. The database, not the alarm, says what is scheduled. */
class SendLater(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun set(draftId: Long, at: Long) {
        // Only Android 12 users can take exact alarms away. The reply then goes out a little late.
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(draftId))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(draftId))
    }

    fun cancel(draftId: Long) = alarms.cancel(intent(draftId))

    private fun intent(draftId: Long) = PendingIntent.getBroadcast(
        context, draftId.toInt(),
        Intent(context, SendLaterReceiver::class.java).setAction(DUE).putExtra(MainActivity.EXTRA_DRAFT, draftId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object { const val DUE = "com.mytwin.SEND_DUE" }
}

/** Runs when a reply is due, and after a restart or update, when Android has forgotten the alarms. */
class SendLaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pipeline = (context.applicationContext as MyTwinApp).graph.pipeline
        val scope = (context.applicationContext as MyTwinApp).graph.scope
        val done = goAsync()
        scope.launch {
            try {
                if (intent.action == SendLater.DUE) pipeline.sendDue(intent.getLongExtra(MainActivity.EXTRA_DRAFT, -1))
                else pipeline.setAlarmsAgain()
            } finally {
                done.finish()
            }
        }
    }
}
