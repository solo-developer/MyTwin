package com.mytwin.draft

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.mytwin.MyTwinApp
import com.mytwin.ui.MainActivity
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Wakes the app when an approved reply is due. The database, not the alarm, says what is scheduled. */
class SendLater(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val timers = ConcurrentHashMap<Long, Runnable>()

    fun set(draftId: Long, at: Long) {
        stopTimer(draftId)
        val due = intent(draftId)
        if (isExact) return alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, due)
        // Not setAndAllowWhileIdle: that can be late by most of the wait.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, due)
        // On time while the phone is awake. Whichever comes second finds the reply already sent.
        val timer = Runnable { timers.remove(draftId); due.send() }
        timers[draftId] = timer
        handler.postDelayed(timer, (at - System.currentTimeMillis()).coerceAtLeast(0))
    }

    /** Whether replies always go out on time. Otherwise they can be up to [WINDOW_MS] late, or more while the phone sleeps. */
    val isExact: Boolean get() = alarms.canScheduleExactAlarms()

    fun cancel(draftId: Long) {
        stopTimer(draftId)
        alarms.cancel(intent(draftId))
    }

    private fun stopTimer(draftId: Long) { timers.remove(draftId)?.let(handler::removeCallbacks) }

    private fun intent(draftId: Long) = PendingIntent.getBroadcast(
        context, draftId.toInt(),
        Intent(context, SendLaterReceiver::class.java).setAction(DUE).putExtra(MainActivity.EXTRA_DRAFT, draftId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val DUE = "com.mytwin.SEND_DUE"
        /** The shortest window Android accepts. */
        const val WINDOW_MS = 10 * 60 * 1000L
    }
}

/** Runs when a reply is due, after a restart or update, when Android has forgotten the alarms, and when exact alarms get allowed. */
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
