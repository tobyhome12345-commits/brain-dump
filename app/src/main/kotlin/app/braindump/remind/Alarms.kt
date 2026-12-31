package app.braindump.remind

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import android.util.Log
import app.braindump.MainActivity
import app.braindump.R
import app.braindump.core.Item
import app.braindump.core.Reminder
import app.braindump.core.Reminders
import app.braindump.core.ticked
import app.braindump.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Sends the reminders. [Reminders] decides which and when; this talks to Android.
 *
 * There is only ever one alarm: for the soonest reminder. When it goes off, everything due is sent and the next one is set.
 */
class Alarms(private val context: Context, private val store: Store, private val clock: () -> LocalDateTime) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** Keeps the reminders right whenever something saved changes, however it was changed. */
    fun start(scope: CoroutineScope) {
        makeChannel(context)
        scope.launch { store.data.map { it.saved to it.reminderSettings }.distinctUntilChanged().collect { sync() } }
    }

    /** Sends whatever is due and sets the next alarm. Safe to call at any time, as often as you like. */
    @Synchronized
    fun sync() {
        val now = clock()
        var send = emptyList<Reminder>()
        store.update { old ->
            val plan = Reminders.plan(old.saved, old.reminderSettings, old.reminders, now)
            send = plan.send
            old.copy(reminders = plan.state)
        }
        // Written down before sending, so a crash right now can't send the same one again.
        if (send.isNotEmpty()) store.writeNow()
        val items = store.data.value.saved.associateBy { it.id }
        clearOld(items)
        for (reminder in send) {
            if (reminder.item == Reminders.TEST) showTest() else items[reminder.item]?.let { show(it, reminder, now) }
            Log.i(TAG, "Sent a reminder that was due at ${reminder.at}, at $now")
        }
        val waiting = store.data.value.reminders.waiting.map { it.at }
        setAlarm(context, waiting.firstOrNull())
        WhileLocked.remember(context, waiting)
    }

    fun done(id: String, event: LocalDateTime) = ifStillTrue(id, event) {
        // Ticks the time the reminder was about, even if "Done" is tapped a day late.
        store.update { old -> old.copy(saved = old.saved.map { if (it.id == id) it.ticked(event.toLocalDate()) else it }) }
    }

    fun snooze(id: String, event: LocalDateTime) = ifStillTrue(id, event) {
        store.update { it.copy(reminders = Reminders.snooze(it.reminders, id, event, clock())) }
        notifications.cancel(id, REMINDER)
    }

    fun sendTest() {
        store.update { it.copy(reminders = Reminders.test(it.reminders, clock())) }
        sync()
        store.writeNow()
    }

    private fun ifStillTrue(id: String, event: LocalDateTime, change: () -> Unit) {
        if (store.data.value.saved.any { it.id == id && Reminders.isAbout(it, event) }) change()
        sync()
        store.writeNow()
    }

    private fun show(item: Item, reminder: Reminder, now: LocalDateTime) {
        fun button(action: String) = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(action).setData(link(item.id)).putExtra(EVENT, reminder.event.toString()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val message = Reminders.message(item, reminder.event, now)
        val notification = basic(context, item.text, message, openItem(context, item.id))
            .setSubText(item.list)
            .setWhen(System.currentTimeMillis())
            .addAction(Notification.Action.Builder(null, "Done", button(DONE)).build())
            .addAction(Notification.Action.Builder(null, "Snooze 10 minutes", button(SNOOZE)).build())
        notification.extras.putString(EVENT, reminder.event.toString())
        notifications.notify(item.id, REMINDER, notification.build())
    }

    private fun showTest() = notifications.notify(
        Reminders.TEST, REMINDER,
        basic(context, "Test reminder", "It works! This is how your reminders will look and sound.", openItem(context, Reminders.TEST)).build(),
    )

    /** Takes away notifications about things that have since been done, moved or deleted. */
    private fun clearOld(items: Map<String, Item>) {
        for (shown in notifications.activeNotifications) {
            val event = shown.notification.extras.getString(EVENT)?.let(LocalDateTime::parse)
            val old = event != null && items[shown.tag]?.let { Reminders.isAbout(it, event) } != true
            if (old || shown.id == WhileLocked.STAND_IN) notifications.cancel(shown.tag, shown.id)
        }
    }

    companion object {
        const val TAG = "Reminders"
        const val CHANNEL = "reminders"
        const val DONE = "app.braindump.DONE"
        const val SNOOZE = "app.braindump.SNOOZE"
        const val EVENT = "event"
        private const val REMINDER = 1

        fun link(id: String): Uri = Uri.Builder().scheme("braindump").authority("item").appendPath(id).build()

        fun openItem(context: Context, id: String): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setData(link(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        fun makeChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH)
            channel.description = "When something you saved is coming up"
            channel.enableVibration(true)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun basic(context: Context, title: String, text: String, open: PendingIntent): Notification.Builder =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_reminder)
                .setColor(context.getColor(R.color.accent))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)

        /**
         * setAlarmClock is the only kind of alarm Android never delays: it wakes the phone fully, even after hours unused.
         * The price is a small alarm icon in the status bar while a reminder is waiting.
         */
        fun setAlarm(context: Context, at: LocalDateTime?) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val wake = PendingIntent.getBroadcast(
                context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (at == null) return alarms.cancel(wake)
            val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (alarms.canScheduleExactAlarms()) {
                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(millis, open), wake)
            } else {
                // Late is better than never. The Reminders check screen says so.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, wake)
            }
        }
    }
}

/**
 * After a restart, nothing saved can be read until the phone is unlocked once. Only the times of the next reminders are kept
 * where they can be read before that, never the words. If one is due, a stand-in says to unlock the phone.
 */
object WhileLocked {
    const val STAND_IN = 2

    fun isLocked(context: Context) = !context.getSystemService(UserManager::class.java).isUserUnlocked

    private fun times(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences("reminder-times", Context.MODE_PRIVATE)

    fun remember(context: Context, waiting: List<LocalDateTime>) =
        times(context).edit().putString("waiting", waiting.distinct().joinToString(" ")).apply()

    fun sync(context: Context, now: LocalDateTime) {
        val (due, later) = times(context).getString("waiting", "").orEmpty().split(" ").filter { it.isNotEmpty() }
            .map(LocalDateTime::parse).partition { it <= now }
        if (due.isNotEmpty()) {
            Alarms.makeChannel(context)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            context.getSystemService(NotificationManager::class.java).notify(
                STAND_IN, Alarms.basic(context, "You have a reminder", "Unlock your phone to see it.", open).build(),
            )
            Log.i(Alarms.TAG, "Sent a stand-in for one that was due at ${due.last()}, at $now")
            remember(context, later)
        }
        Alarms.setAlarm(context, later.firstOrNull())
    }
}
