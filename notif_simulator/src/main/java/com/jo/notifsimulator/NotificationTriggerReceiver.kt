package com.jo.notifsimulator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Receiver ADB (autonome, non relié à Custos) pour piloter toutes les simulations depuis adb shell :
 *
 * Exemples :
 *   adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST \
 *       --es preset whatsapp --es sender "Alice" --es text "Salut !" --ei id 2001 --ez reply true
 *
 *   adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.BURST \
 *       --es preset snapchat --ei count 4 --ei interval_ms 800
 *
 *   adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.CLEAR
 */
class NotificationTriggerReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_POST = "com.jo.notifsimulator.POST"
        const val ACTION_BURST = "com.jo.notifsimulator.BURST"
        const val ACTION_CLEAR = "com.jo.notifsimulator.CLEAR"
        const val ACTION_STATUS = "com.jo.notifsimulator.STATUS"
        const val ACTION_PING = "com.jo.notifsimulator.PING"

        const val EXTRA_PRESET = "preset"
        const val EXTRA_SENDER = "sender"
        const val EXTRA_TITLE = "title"
        const val EXTRA_GROUP_TITLE = "group_title"
        const val EXTRA_SUBTITLE = "subtitle"
        const val EXTRA_TEXT = "text"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_BODY = "body"
        const val EXTRA_ID = "id"
        const val EXTRA_NEW_ID = "new_id"
        const val EXTRA_REPLY = "reply"
        const val EXTRA_APPEND = "append"
        const val EXTRA_HIGH_PRIORITY = "high_priority"
        const val EXTRA_SILENT = "silent"
        const val EXTRA_ONGOING = "ongoing"
        const val EXTRA_AUTO_REPLY = "auto_reply"
        const val EXTRA_DELAY_SECONDS = "delay_seconds"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_COUNT = "count"
        const val EXTRA_INTERVAL_MS = "interval_ms"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.i(SimLogStore.TAG, "ADB broadcast received: $action")

        when (action) {
            ACTION_POST -> {
                val req = parseRequest(context, intent)
                NotificationSimulator.post(context, req)
            }

            ACTION_BURST -> {
                val req = parseRequest(context, intent)
                val count = intent.getIntExtra(EXTRA_COUNT, 3)
                val intervalMs = intent.getIntExtra(EXTRA_INTERVAL_MS, 1000).toLong()
                NotificationSimulator.postBurst(context, req, count, intervalMs)
            }

            ACTION_CLEAR -> {
                val id = intent.getIntExtra(EXTRA_ID, -1)
                if (id != -1) {
                    NotificationSimulator.clearNotification(context, id)
                } else {
                    NotificationSimulator.clearAll(context)
                }
            }

            ACTION_STATUS, ACTION_PING -> {
                val snap = SimLogStore.getSnapshot(context)
                Log.i(
                    SimLogStore.TAG,
                    "PONG | permission=${NotificationSimulator.hasPostPermission(context)} | sent=${snap.sentCount} | replies=${snap.replyCount} | actions=${snap.actionCount}"
                )
                snap.logs.take(10).forEach { Log.i(SimLogStore.TAG, "  $it") }
            }
        }
    }

    private fun parseRequest(context: Context, intent: Intent): NotificationSimulator.SimRequest {
        val preset = NotifPreset.fromKey(intent.getStringExtra(EXTRA_PRESET))

        val sender = intent.getStringExtra(EXTRA_SENDER)
            ?: intent.getStringExtra(EXTRA_TITLE)
            ?: preset.defaultSender

        val groupTitle = intent.getStringExtra(EXTRA_GROUP_TITLE)
            ?: intent.getStringExtra(EXTRA_SUBTITLE)
            ?: preset.defaultGroupTitle

        val text = intent.getStringExtra(EXTRA_TEXT)
            ?: intent.getStringExtra(EXTRA_MESSAGE)
            ?: intent.getStringExtra(EXTRA_BODY)
            ?: preset.defaultMessage

        val useNewId = intent.getBooleanExtra(EXTRA_NEW_ID, false)
        val rawId = intent.getIntExtra(EXTRA_ID, -1)
        val id = when {
            useNewId -> SimLogStore.nextAutoId(context)
            rawId > 0 -> rawId
            else -> preset.defaultId
        }

        val silent = intent.getBooleanExtra(EXTRA_SILENT, false)
        val highPriority = if (silent) false else intent.getBooleanExtra(EXTRA_HIGH_PRIORITY, true)

        return NotificationSimulator.SimRequest(
            preset = preset,
            id = id,
            sender = sender,
            groupTitle = groupTitle,
            text = text,
            enableReply = intent.getBooleanExtra(EXTRA_REPLY, preset.supportsReplyByDefault),
            appendToThread = intent.getBooleanExtra(EXTRA_APPEND, true),
            highPriority = highPriority,
            ongoing = intent.getBooleanExtra(EXTRA_ONGOING, preset.defaultOngoing),
            autoReply = intent.getBooleanExtra(EXTRA_AUTO_REPLY, false),
            channelOverride = intent.getStringExtra(EXTRA_CHANNEL),
            delaySeconds = intent.getIntExtra(EXTRA_DELAY_SECONDS, 0)
        )
    }
}
