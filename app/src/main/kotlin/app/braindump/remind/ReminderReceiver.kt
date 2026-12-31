package app.braindump.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.braindump.BrainDumpApp
import java.time.LocalDateTime

/** Woken by the alarm, by the buttons on a reminder, and by anything that makes Android forget alarms or changes the time. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(Alarms.TAG, "Woken by ${intent.action ?: "the alarm"}")
        // The saved lists must not be opened yet: they would look empty.
        if (WhileLocked.isLocked(context)) return WhileLocked.sync(context, LocalDateTime.now())
        val alarms = (context.applicationContext as BrainDumpApp).services.alarms
        val id = intent.data?.lastPathSegment
        val event = intent.getStringExtra(Alarms.EVENT)?.let(LocalDateTime::parse)
        when {
            id == null || event == null -> alarms.sync()
            intent.action == Alarms.DONE -> alarms.done(id, event)
            intent.action == Alarms.SNOOZE -> alarms.snooze(id, event)
        }
    }
}
