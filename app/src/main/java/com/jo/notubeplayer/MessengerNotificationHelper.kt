package com.jo.notubeplayer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object MessengerNotificationHelper {

    const val CHANNEL_SERVICE_ID = "messenger_service_channel"
    const val CHANNEL_MESSAGES_ID = "messenger_messages_channel"
    const val SERVICE_NOTIFICATION_ID = 4100

    const val EXTRA_OPEN_MESSENGER = "com.jo.notubeplayer.EXTRA_OPEN_MESSENGER"
    const val ACTION_DISMISS_SENDER = "com.jo.notubeplayer.ACTION_DISMISS_SENDER"
    const val ACTION_REFRESH_MESSENGER = "com.jo.notubeplayer.ACTION_REFRESH_MESSENGER"
    const val EXTRA_SENDER_KEY = "sender_key"

    private const val DEDUP_WINDOW_MS = 10_000L
    private const val MAX_LINES_PER_SENDER = 6

    private val lock = Any()
    private val unreadBySender = LinkedHashMap<String, MutableList<String>>()
    private val recentSignatures = LinkedHashMap<String, Long>()
    private val activeNotifIds = HashSet<Int>()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE_ID,
            context.getString(R.string.messenger_service_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = context.getString(R.string.messenger_service_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

        val messagesChannel = NotificationChannel(
            CHANNEL_MESSAGES_ID,
            context.getString(R.string.messenger_messages_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.messenger_messages_channel_desc)
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        nm.createNotificationChannel(serviceChannel)
        nm.createNotificationChannel(messagesChannel)
    }

    fun buildServiceNotification(context: Context): Notification {
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_MESSENGER, true)
        }
        val openPending = PendingIntent.getActivity(
            context,
            4101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(context, MessengerNotificationService::class.java).apply {
            action = ACTION_REFRESH_MESSENGER
        }
        val refreshPending = PendingIntent.getService(
            context,
            4102,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_SERVICE_ID)
            .setSmallIcon(R.drawable.ic_notif_messenger)
            .setContentTitle(context.getString(R.string.messenger_service_notif_title))
            .setContentText(context.getString(R.string.messenger_service_notif_text))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(openPending)
            .addAction(0, context.getString(R.string.messenger_service_action_sync), refreshPending)
            .build()
    }

    fun notifyIncomingMessage(
        context: Context,
        rawTitle: String,
        rawBody: String,
        rawTag: String = ""
    ) {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
        }

        val cleanTitle = rawTitle.trim().ifEmpty { "Messenger" }
        val cleanBody = rawBody.trim().ifEmpty {
            appCtx.getString(R.string.messenger_default_message_body)
        }

        val senderKey = (if (rawTag.isNotBlank()) rawTag.trim() else cleanTitle).lowercase()
        val normTitle = cleanTitle.lowercase()
        val normBody = cleanBody.lowercase()
        val contentSig = "$normTitle|$normBody"
        val bodySig = "body|$normBody"
        val now = SystemClock.elapsedRealtime()

        val linesSnapshot: List<String>
        val notifId: Int
        synchronized(lock) {
            val iter = recentSignatures.entries.iterator()
            while (iter.hasNext()) {
                if (now - iter.next().value >= DEDUP_WINDOW_MS) {
                    iter.remove()
                }
            }
            if (recentSignatures.containsKey(contentSig) ||
                (normBody.length >= 4 && recentSignatures.containsKey(bodySig))
            ) {
                return
            }
            recentSignatures[contentSig] = now
            if (normBody.length >= 4) {
                recentSignatures[bodySig] = now
            }

            val list = unreadBySender.getOrPut(senderKey) { mutableListOf() }
            if (list.lastOrNull() != cleanBody) {
                list.add(cleanBody)
                while (list.size > MAX_LINES_PER_SENDER) {
                    list.removeAt(0)
                }
            }
            linesSnapshot = list.toList()
            notifId = (senderKey.hashCode() and 0x7FFFFFFF).let { id ->
                if (id == SERVICE_NOTIFICATION_ID || id == 0) 4200 else id
            }
            activeNotifIds.add(notifId)
        }

        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NoTubePlayer:MessengerNotif")
        try {
            wakeLock?.acquire(4_000L)
            ensureChannels(appCtx)

            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_MESSENGER, true)
            }
            val openPending = PendingIntent.getActivity(
                appCtx,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val dismissIntent = Intent(appCtx, MessengerNotificationService::class.java).apply {
                action = ACTION_DISMISS_SENDER
                putExtra(EXTRA_SENDER_KEY, senderKey)
            }
            val dismissPending = PendingIntent.getService(
                appCtx,
                notifId xor 0x13579,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val bigText = linesSnapshot.joinToString("\n")
            val notification = NotificationCompat.Builder(appCtx, CHANNEL_MESSAGES_ID)
                .setSmallIcon(R.drawable.ic_notif_messenger)
                .setContentTitle(cleanTitle)
                .setContentText(cleanBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentIntent(openPending)
                .setDeleteIntent(dismissPending)
                .build()

            NotificationManagerCompat.from(appCtx).notify(notifId, notification)
        } catch (e: Exception) {
            android.util.Log.e("NTP_NOTIF", "Failed to post Messenger notification", e)
        } finally {
            try {
                if (wakeLock?.isHeld == true) wakeLock.release()
            } catch (_: Exception) {}
        }
    }

    fun clearSenderHistory(senderKey: String?) {
        if (senderKey.isNullOrBlank()) return
        synchronized(lock) {
            unreadBySender.remove(senderKey)
        }
    }

    fun clearMessageNotifications(context: Context) {
        val idsToCancel: List<Int>
        synchronized(lock) {
            unreadBySender.clear()
            idsToCancel = activeNotifIds.toList()
            activeNotifIds.clear()
        }
        val nm = NotificationManagerCompat.from(context.applicationContext)
        for (id in idsToCancel) {
            nm.cancel(id)
        }
    }
}
