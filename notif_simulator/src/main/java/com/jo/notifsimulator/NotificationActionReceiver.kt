package com.jo.notifsimulator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput

/**
 * Reçoit les actions déclenchées par l'utilisateur depuis le volet de notifications :
 * - Réponse directe (RemoteInput)
 * - Marquer comme lu
 * - J'aime / 👍
 * - Décrocher / Refuser un appel simulé
 */
class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_REPLY = "com.jo.notifsimulator.ACTION_REPLY"
        const val ACTION_MARK_READ = "com.jo.notifsimulator.ACTION_MARK_READ"
        const val ACTION_LIKE = "com.jo.notifsimulator.ACTION_LIKE"
        const val ACTION_THUMBS_UP = "com.jo.notifsimulator.ACTION_THUMBS_UP"
        const val ACTION_ANSWER_CALL = "com.jo.notifsimulator.ACTION_ANSWER_CALL"
        const val ACTION_DECLINE_CALL = "com.jo.notifsimulator.ACTION_DECLINE_CALL"

        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_PRESET = "preset"
        const val EXTRA_SENDER = "sender"
        const val EXTRA_GROUP_TITLE = "group_title"
        const val EXTRA_AUTO_REPLY = "auto_reply"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val id = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        if (id == -1) return

        val presetKey = intent.getStringExtra(EXTRA_PRESET)
        val sender = intent.getStringExtra(EXTRA_SENDER) ?: "Contact"

        when (action) {
            ACTION_REPLY -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val replyText = results?.getCharSequence(NotificationSimulator.KEY_TEXT_REPLY)
                    ?.toString()
                    ?.trim()
                if (!replyText.isNullOrEmpty()) {
                    NotificationSimulator.handleUserReply(
                        context = context,
                        id = id,
                        replyText = replyText,
                        fallbackPresetKey = presetKey,
                        fallbackSender = sender,
                        fallbackGroupTitle = intent.getStringExtra(EXTRA_GROUP_TITLE),
                        fallbackAutoReply = intent.getBooleanExtra(EXTRA_AUTO_REPLY, false)
                    )
                }
            }

            ACTION_MARK_READ -> {
                NotificationSimulator.clearNotification(
                    context = context,
                    id = id,
                    logMessage = "✓ Marqué comme lu (#$id — $sender)"
                )
            }

            ACTION_LIKE -> {
                NotificationSimulator.clearNotification(
                    context = context,
                    id = id,
                    logMessage = "❤️ J'aime envoyé sur Instagram (#$id — $sender)"
                )
            }

            ACTION_THUMBS_UP -> {
                NotificationSimulator.handleUserReply(
                    context = context,
                    id = id,
                    replyText = "👍",
                    fallbackPresetKey = presetKey,
                    fallbackSender = sender,
                    fallbackGroupTitle = intent.getStringExtra(EXTRA_GROUP_TITLE),
                    fallbackAutoReply = intent.getBooleanExtra(EXTRA_AUTO_REPLY, false)
                )
            }

            ACTION_ANSWER_CALL -> {
                NotificationSimulator.handleAnswerCall(context, id, sender)
            }

            ACTION_DECLINE_CALL -> {
                NotificationSimulator.clearNotification(
                    context = context,
                    id = id,
                    logMessage = "📵 Appel refusé / raccroché (#$id — $sender)"
                )
            }
        }
    }
}
