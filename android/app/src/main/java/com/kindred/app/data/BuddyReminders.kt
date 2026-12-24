package com.kindred.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kindred.app.MainActivity
import com.kindred.app.R
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Friendly, optional reminders. They are off until the player turns them on, they come from this phone
 * (nothing is pushed), and they never nag: one when the egg is ready, and at most [MAX_HELLOS] hellos
 * after a visit, each further apart, always in the early evening. Opening the app starts the count again.
 */
@Singleton
class BuddyReminders @Inject constructor(@ApplicationContext private val context: Context, private val store: BuddyStore) {
    private val alarms get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun allowed(): Boolean = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The player is here now: forget old reminders and plan the next one, if wanted. */
    suspend fun plan(buddy: Buddy?) {
        store.setRemindersSent(0)
        schedule(buddy, sent = 0)
    }

    suspend fun schedule(buddy: Buddy?, sent: Int) {
        cancel()
        if (buddy == null || !store.reminders.first()) return
        nextReminder(buddy, sent, System.currentTimeMillis())?.let { alarms.set(AlarmManager.RTC, it, intent()) }
    }

    fun cancel() = alarms.cancel(intent())

    private fun intent() = PendingIntent.getBroadcast(context, 1, Intent(context, BuddyReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    @SuppressLint("MissingPermission") // checked by allowed()
    fun show(buddy: Buddy) {
        val text = (if (buddy.hatched) buddy.reminders.hello.randomOrNull() else buddy.reminders.eggReady)?.takeIf { it.isNotBlank() } ?: return
        if (!allowed()) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Your buddy", NotificationManager.IMPORTANCE_LOW).apply { description = "A hello from your buddy now and then" })
        val open = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java).putExtra(OPEN_BUDDY, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        NotificationManagerCompat.from(context).notify(
            7,
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(if (buddy.hatched) buddy.name else buddy.egg.name)
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_LOW).build(),
        )
    }

    companion object {
        const val OPEN_BUDDY = "open_buddy"
        const val MAX_HELLOS = 3
        private const val CHANNEL = "buddy"
        private const val HELLO_HOUR = 18
        private val DAYS_APART = intArrayOf(1, 3, 7)

        /** When to say something next, or null for never. [sent] is how many went unanswered already. */
        fun nextReminder(buddy: Buddy, sent: Int, now: Long): Long? {
            if (!buddy.hatched) {
                if (sent > 0) return null
                val at = isoMillis(buddy.warmth?.readyAt) ?: return null
                return quiet(maxOf(at, now + 60_000))
            }
            val days = DAYS_APART.getOrNull(sent) ?: return null
            return Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, days)
                set(Calendar.HOUR_OF_DAY, HELLO_HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        /** Never between ten at night and nine in the morning. */
        private fun quiet(at: Long): Long = Calendar.getInstance().apply {
            timeInMillis = at
            val hour = get(Calendar.HOUR_OF_DAY)
            if (hour >= 22) add(Calendar.DAY_OF_YEAR, 1)
            if (hour >= 22 || hour < 9) { set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0) }
        }.timeInMillis
    }
}

@AndroidEntryPoint
class BuddyReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: BuddyReminders
    @Inject lateinit var store: BuddyStore

    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val buddy = store.copy() ?: return@launch
                if (!store.reminders.first()) return@launch
                val sent = store.remindersSent()
                reminders.show(buddy)
                store.setRemindersSent(sent + 1)
                reminders.schedule(buddy, sent + 1)
            } finally { done.finish() }
        }
    }
}
