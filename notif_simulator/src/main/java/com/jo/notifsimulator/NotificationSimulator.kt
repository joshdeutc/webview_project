package com.jo.notifsimulator

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat

/**
 * Moteur autonome de simulation de notifications Android (aucune dépendance vers Custos).
 * Supporte MessagingStyle, RemoteInput (réponse directe), groupes/piles, appels, images et progression.
 */
object NotificationSimulator {

    const val CHANNEL_WHATSAPP = "sim_whatsapp"
    const val CHANNEL_SMS = "sim_sms"
    const val CHANNEL_SNAPCHAT = "sim_snapchat"
    const val CHANNEL_INSTAGRAM = "sim_instagram"
    const val CHANNEL_DISCORD = "sim_discord"
    const val CHANNEL_MESSENGER = "sim_messenger"
    const val CHANNEL_CALLS = "sim_calls"
    const val CHANNEL_GENERAL = "sim_general"
    const val CHANNEL_SILENT = "sim_silent"

    const val KEY_TEXT_REPLY = "key_text_reply"
    private const val GROUP_KEY_STACK = "com.jo.notifsimulator.STACK_GROUP"
    private const val MAX_THREAD_MESSAGES = 20

    data class SimRequest(
        val preset: NotifPreset = NotifPreset.WHATSAPP,
        val id: Int = preset.defaultId,
        val sender: String = preset.defaultSender,
        val groupTitle: String = preset.defaultGroupTitle,
        val text: String = preset.defaultMessage,
        val enableReply: Boolean = preset.supportsReplyByDefault,
        val appendToThread: Boolean = true,
        val highPriority: Boolean = true,
        val ongoing: Boolean = preset.defaultOngoing,
        val autoReply: Boolean = false,
        val channelOverride: String? = null,
        val delaySeconds: Int = 0
    )

    data class ThreadMessage(
        val sender: String,
        val text: String,
        val timestampMs: Long,
        val isSelf: Boolean
    )

    private data class ThreadState(
        var preset: NotifPreset,
        var channelId: String,
        var sender: String,
        var groupTitle: String,
        var enableReply: Boolean,
        var highPriority: Boolean,
        var ongoing: Boolean,
        var autoReply: Boolean,
        val messages: MutableList<ThreadMessage> = mutableListOf()
    )

    private val threadLock = Any()
    private val threads = LinkedHashMap<Int, ThreadState>()
    private val activeNotifIds = LinkedHashSet<Int>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val specs = listOf(
            Triple(CHANNEL_WHATSAPP, "WhatsApp (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_SMS, "SMS / Messages (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_SNAPCHAT, "Snapchat (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_INSTAGRAM, "Instagram (Simulé)", NotificationManager.IMPORTANCE_DEFAULT),
            Triple(CHANNEL_DISCORD, "Discord (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_MESSENGER, "Messenger (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_CALLS, "Appels entrants (Simulé)", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_GENERAL, "Alertes & Tests (Simulé)", NotificationManager.IMPORTANCE_DEFAULT),
            Triple(CHANNEL_SILENT, "Silencieux / Discret (Simulé)", NotificationManager.IMPORTANCE_LOW)
        )

        for ((id, name, importance) in specs) {
            if (nm.getNotificationChannel(id) == null) {
                val ch = NotificationChannel(id, name, importance).apply {
                    description = "Canal de simulation autonome ($name)"
                    if (importance >= NotificationManager.IMPORTANCE_DEFAULT) {
                        enableVibration(true)
                        setShowBadge(true)
                    } else {
                        enableVibration(false)
                        setSound(null, null)
                        setShowBadge(false)
                    }
                    if (id == CHANNEL_SNAPCHAT) {
                        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    }
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun hasPostPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun post(context: Context, request: SimRequest): Boolean {
        val appCtx = context.applicationContext
        if (request.delaySeconds > 0) {
            SimLogStore.logInfo(
                appCtx,
                "⏳ Planifié dans ${request.delaySeconds}s : ${request.preset.label} (#${request.id}) — ${request.sender}"
            )
            mainHandler.postDelayed({
                postImmediate(appCtx, request.copy(delaySeconds = 0))
            }, request.delaySeconds * 1000L)
            return true
        }
        return postImmediate(appCtx, request)
    }

    fun postBurst(
        context: Context,
        request: SimRequest,
        count: Int,
        intervalMs: Long
    ) {
        val appCtx = context.applicationContext
        val safeCount = count.coerceIn(1, 15)
        val safeInterval = intervalMs.coerceIn(200L, 15_000L)
        val startOffsetMs = request.delaySeconds.coerceAtLeast(0) * 1000L

        SimLogStore.logInfo(
            appCtx,
            "🔥 Rafale x$safeCount (${request.preset.label}) toutes les ${safeInterval}ms"
        )

        for (i in 0 until safeCount) {
            val stepDelay = startOffsetMs + i * safeInterval
            val suffix = if (safeCount > 1) " (${i + 1}/$safeCount)" else ""
            val stepReq = request.copy(
                id = request.id + i,
                text = request.text + suffix,
                delaySeconds = 0,
                appendToThread = false
            )
            if (stepDelay == 0L) {
                postImmediate(appCtx, stepReq)
            } else {
                mainHandler.postDelayed({ postImmediate(appCtx, stepReq) }, stepDelay)
            }
        }
    }

    fun postImmediate(context: Context, request: SimRequest): Boolean {
        val appCtx = context.applicationContext
        if (!hasPostPermission(appCtx)) {
            SimLogStore.logInfo(appCtx, "❌ Permission POST_NOTIFICATIONS manquante")
            return false
        }
        ensureChannels(appCtx)

        return when (request.preset) {
            NotifPreset.STACK_GROUP -> postStackedGroup(appCtx, request)
            NotifPreset.PROGRESS -> postProgressSequence(appCtx, request)
            NotifPreset.CALL -> postCallNotification(appCtx, request)
            NotifPreset.BIG_PICTURE -> postBigPictureNotification(appCtx, request)
            else -> if (request.preset.usesMessagingStyle) {
                postMessagingNotification(appCtx, request, onlyAlertOnce = false)
            } else {
                postGenericBigTextNotification(appCtx, request)
            }
        }
    }

    private fun resolveChannel(request: SimRequest): String {
        if (!request.channelOverride.isNullOrBlank()) return request.channelOverride
        return if (!request.highPriority) CHANNEL_SILENT else request.preset.channelId
    }

    private fun postMessagingNotification(
        context: Context,
        request: SimRequest,
        onlyAlertOnce: Boolean,
        asUserReply: Boolean = false
    ): Boolean {
        val channelId = resolveChannel(request)
        val state = synchronized(threadLock) {
            val existing = threads[request.id]
            val target = if (existing != null && request.appendToThread && !asUserReply) {
                existing.apply {
                    preset = request.preset
                    this.channelId = channelId
                    sender = request.sender
                    if (request.groupTitle.isNotBlank()) groupTitle = request.groupTitle
                    enableReply = request.enableReply
                    highPriority = request.highPriority
                    ongoing = request.ongoing
                    autoReply = request.autoReply
                }
            } else if (existing != null && asUserReply) {
                existing
            } else {
                ThreadState(
                    preset = request.preset,
                    channelId = channelId,
                    sender = request.sender,
                    groupTitle = request.groupTitle,
                    enableReply = request.enableReply,
                    highPriority = request.highPriority,
                    ongoing = request.ongoing,
                    autoReply = request.autoReply
                ).also { threads[request.id] = it }
            }

            target.messages.add(
                ThreadMessage(
                    sender = if (asUserReply) "Moi" else request.sender,
                    text = request.text,
                    timestampMs = System.currentTimeMillis(),
                    isSelf = asUserReply
                )
            )
            while (target.messages.size > MAX_THREAD_MESSAGES) {
                target.messages.removeAt(0)
            }
            target.copy(messages = target.messages.toMutableList())
        }

        val notification = buildMessagingNotification(context, request.id, state, onlyAlertOnce)
        return dispatchNotify(
            context = context,
            id = request.id,
            notification = notification,
            logLine = if (asUserReply) null else "📩 ${request.preset.label} (#${request.id}) ${request.sender}: \"${request.text}\""
        )
    }

    private fun buildMessagingNotification(
        context: Context,
        id: Int,
        state: ThreadState,
        onlyAlertOnce: Boolean
    ): Notification {
        val selfPerson = Person.Builder()
            .setName("Moi")
            .setKey("sim_self")
            .build()

        val style = NotificationCompat.MessagingStyle(selfPerson)
        val effectiveGroupTitle = state.groupTitle.ifBlank {
            if (state.preset.isGroupConversation) state.preset.defaultGroupTitle else ""
        }
        if (state.preset.isGroupConversation || effectiveGroupTitle.isNotBlank()) {
            style.isGroupConversation = state.preset.isGroupConversation
            if (effectiveGroupTitle.isNotBlank()) {
                style.conversationTitle = effectiveGroupTitle
            }
        }

        for (msg in state.messages) {
            val author = if (msg.isSelf) {
                selfPerson
            } else {
                Person.Builder()
                    .setName(msg.sender)
                    .setKey("contact_${msg.sender}")
                    .setIcon(IconCompat.createWithBitmap(createAvatarBitmap(msg.sender, state.preset.accentColor)))
                    .build()
            }
            style.addMessage(msg.text, msg.timestampMs, author)
        }

        val builder = baseBuilder(context, state.channelId, id, state.preset, state.highPriority)
            .setStyle(style)
            .setColor(state.preset.accentColor)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setOngoing(state.ongoing)
            .setAutoCancel(!state.ongoing)
            .setLargeIcon(createAvatarBitmap(state.sender, state.preset.accentColor))

        if (state.preset.isPrivateLockscreen) {
            val publicVersion = baseBuilder(context, state.channelId, id, state.preset, state.highPriority)
                .setContentTitle(state.preset.label)
                .setContentText("Nouveau message (contenu masqué)")
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        }

        if (state.enableReply) {
            builder.addAction(createReplyAction(context, id, state))
        }
        builder.addAction(createSimpleAction(context, id, NotificationActionReceiver.ACTION_MARK_READ, context.getString(R.string.mark_read), state, semantic = NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ))
        if (state.preset == NotifPreset.INSTAGRAM_DM) {
            builder.addAction(createSimpleAction(context, id, NotificationActionReceiver.ACTION_LIKE, context.getString(R.string.like_label), state))
        } else if (state.preset == NotifPreset.MESSENGER) {
            builder.addAction(createSimpleAction(context, id, NotificationActionReceiver.ACTION_THUMBS_UP, context.getString(R.string.thumbs_up_label), state))
        }

        return builder.build()
    }

    private fun postCallNotification(context: Context, request: SimRequest): Boolean {
        val channelId = if (!request.channelOverride.isNullOrBlank()) request.channelOverride else CHANNEL_CALLS
        val state = ThreadState(
            preset = NotifPreset.CALL,
            channelId = channelId,
            sender = request.sender,
            groupTitle = request.groupTitle.ifBlank { "Appel entrant" },
            enableReply = false,
            highPriority = true,
            ongoing = request.ongoing,
            autoReply = false
        )
        synchronized(threadLock) {
            threads[request.id] = state
        }

        val notification = baseBuilder(context, channelId, request.id, NotifPreset.CALL, highPriority = true)
            .setContentTitle(request.sender)
            .setContentText(request.text)
            .setSubText(state.groupTitle)
            .setLargeIcon(createAvatarBitmap(request.sender, NotifPreset.CALL.accentColor))
            .setOngoing(request.ongoing)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .addAction(createSimpleAction(context, request.id, NotificationActionReceiver.ACTION_ANSWER_CALL, context.getString(R.string.answer_call), state))
            .addAction(createSimpleAction(context, request.id, NotificationActionReceiver.ACTION_DECLINE_CALL, context.getString(R.string.decline_call), state))
            .build()

        return dispatchNotify(
            context,
            request.id,
            notification,
            "📞 Appel simulé (#${request.id}) de ${request.sender}"
        )
    }

    private fun postBigPictureNotification(context: Context, request: SimRequest): Boolean {
        val channelId = resolveChannel(request)
        val state = ThreadState(
            preset = NotifPreset.BIG_PICTURE,
            channelId = channelId,
            sender = request.sender,
            groupTitle = request.groupTitle,
            enableReply = request.enableReply,
            highPriority = request.highPriority,
            ongoing = request.ongoing,
            autoReply = request.autoReply
        )
        synchronized(threadLock) {
            threads[request.id] = state
        }

        val photo = createSimulatedPhotoBitmap(request.sender, request.text)
        val builder = baseBuilder(context, channelId, request.id, NotifPreset.BIG_PICTURE, request.highPriority)
            .setContentTitle(request.sender)
            .setContentText(request.text)
            .setSubText(request.groupTitle.ifBlank { null })
            .setLargeIcon(createAvatarBitmap(request.sender, NotifPreset.BIG_PICTURE.accentColor))
            .setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(photo)
                    .setBigContentTitle(request.sender)
                    .setSummaryText(request.text)
            )
            .setOngoing(request.ongoing)

        if (request.enableReply) {
            builder.addAction(createReplyAction(context, request.id, state))
        }
        builder.addAction(createSimpleAction(context, request.id, NotificationActionReceiver.ACTION_MARK_READ, context.getString(R.string.mark_read), state))

        return dispatchNotify(
            context,
            request.id,
            builder.build(),
            "🖼️ Photo (#${request.id}) ${request.sender}: \"${request.text}\""
        )
    }

    private fun postStackedGroup(context: Context, request: SimRequest): Boolean {
        val channelId = resolveChannel(request)
        val items = listOf(
            "${request.sender} #1" to "${request.text} (1/3)",
            "${request.sender} #2" to "Deuxième message dans la pile (2/3)",
            "${request.sender} #3" to "Troisième alerte groupée (3/3)"
        )

        var ok = true
        items.forEachIndexed { idx, (title, body) ->
            val childId = request.id + idx
            val childState = ThreadState(
                preset = NotifPreset.STACK_GROUP,
                channelId = channelId,
                sender = title,
                groupTitle = request.groupTitle,
                enableReply = request.enableReply,
                highPriority = request.highPriority,
                ongoing = false,
                autoReply = request.autoReply
            )
            synchronized(threadLock) { threads[childId] = childState }

            val childBuilder = baseBuilder(context, channelId, childId, NotifPreset.STACK_GROUP, request.highPriority)
                .setContentTitle(title)
                .setContentText(body)
                .setGroup(GROUP_KEY_STACK)
                .setLargeIcon(createAvatarBitmap(title, NotifPreset.STACK_GROUP.accentColor))
            if (request.enableReply) {
                childBuilder.addAction(createReplyAction(context, childId, childState))
            }
            if (!dispatchNotify(context, childId, childBuilder.build(), logLine = null)) {
                ok = false
            }
        }

        val summaryId = request.id + 99
        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle(request.groupTitle.ifBlank { "3 alertes groupées" })
            .setSummaryText("Pile simulée")
        items.forEach { (title, body) -> inbox.addLine("$title : $body") }

        val summaryNotif = baseBuilder(context, channelId, summaryId, NotifPreset.STACK_GROUP, request.highPriority)
            .setContentTitle(request.groupTitle.ifBlank { "Pile simulée" })
            .setContentText("3 nouvelles notifications")
            .setStyle(inbox)
            .setGroup(GROUP_KEY_STACK)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .build()

        if (!dispatchNotify(context, summaryId, summaryNotif, "📚 Pile groupée (#${request.id}..#${request.id + 2} + résumé #$summaryId)")) {
            ok = false
        }
        return ok
    }

    private fun postProgressSequence(context: Context, request: SimRequest): Boolean {
        val channelId = resolveChannel(request)
        val id = request.id
        SimLogStore.recordSent(context, "📊 Progression démarrée (#$id) : ${request.sender}")

        val steps = listOf(0, 25, 50, 75, 100)
        steps.forEachIndexed { index, progress ->
            mainHandler.postDelayed({
                if (!hasPostPermission(context)) return@postDelayed
                val done = progress >= 100
                val builder = baseBuilder(context, channelId, id, NotifPreset.PROGRESS, highPriority = request.highPriority && done)
                    .setContentTitle(request.sender)
                    .setContentText(if (done) "Transfert terminé ✅" else "${request.text} ($progress%)")
                    .setOnlyAlertOnce(!done)
                    .setOngoing(!done)
                    .setAutoCancel(done)
                    .setProgress(100, if (done) 0 else progress, false)

                if (done) {
                    builder.setProgress(0, 0, false)
                    SimLogStore.logInfo(context, "✅ Progression terminée (#$id)")
                }
                try {
                    NotificationManagerCompat.from(context).notify(id, builder.build())
                    synchronized(threadLock) { activeNotifIds.add(id) }
                } catch (e: SecurityException) {
                    Log.e(SimLogStore.TAG, "Progress notify failed: ${e.message}")
                }
            }, index * 700L)
        }
        return true
    }

    private fun postGenericBigTextNotification(context: Context, request: SimRequest): Boolean {
        val channelId = resolveChannel(request)
        val state = ThreadState(
            preset = request.preset,
            channelId = channelId,
            sender = request.sender,
            groupTitle = request.groupTitle,
            enableReply = request.enableReply,
            highPriority = request.highPriority,
            ongoing = request.ongoing,
            autoReply = request.autoReply
        )
        synchronized(threadLock) {
            threads[request.id] = state
        }

        val builder = baseBuilder(context, channelId, request.id, request.preset, request.highPriority)
            .setContentTitle(request.sender)
            .setContentText(request.text)
            .setSubText(request.groupTitle.ifBlank { null })
            .setStyle(NotificationCompat.BigTextStyle().bigText(request.text))
            .setOngoing(request.ongoing)
            .setAutoCancel(!request.ongoing)

        if (request.enableReply) {
            builder.addAction(createReplyAction(context, request.id, state))
        }

        return dispatchNotify(
            context,
            request.id,
            builder.build(),
            "🔔 ${request.preset.label} (#${request.id}) ${request.sender}: \"${request.text}\""
        )
    }

    fun handleUserReply(
        context: Context,
        id: Int,
        replyText: String,
        fallbackPresetKey: String?,
        fallbackSender: String?,
        fallbackGroupTitle: String?,
        fallbackAutoReply: Boolean
    ) {
        val appCtx = context.applicationContext
        val preset = NotifPreset.fromKey(fallbackPresetKey)

        val state = synchronized(threadLock) {
            val current = threads[id] ?: ThreadState(
                preset = preset,
                channelId = preset.channelId,
                sender = fallbackSender?.ifBlank { preset.defaultSender } ?: preset.defaultSender,
                groupTitle = fallbackGroupTitle ?: preset.defaultGroupTitle,
                enableReply = true,
                highPriority = true,
                ongoing = false,
                autoReply = fallbackAutoReply
            ).also {
                it.messages.add(
                    ThreadMessage(
                        sender = it.sender,
                        text = it.preset.defaultMessage,
                        timestampMs = System.currentTimeMillis() - 1000L,
                        isSelf = false
                    )
                )
                threads[id] = it
            }

            current.messages.add(
                ThreadMessage(
                    sender = "Moi",
                    text = replyText,
                    timestampMs = System.currentTimeMillis(),
                    isSelf = true
                )
            )
            while (current.messages.size > MAX_THREAD_MESSAGES) {
                current.messages.removeAt(0)
            }
            current.copy(messages = current.messages.toMutableList())
        }

        SimLogStore.recordReply(
            appCtx,
            "💬 Réponse (${state.preset.label} #$id → ${state.sender}) : \"$replyText\""
        )

        if (hasPostPermission(appCtx)) {
            val updated = buildMessagingNotification(appCtx, id, state, onlyAlertOnce = true)
            try {
                NotificationManagerCompat.from(appCtx).notify(id, updated)
                synchronized(threadLock) { activeNotifIds.add(id) }
            } catch (e: SecurityException) {
                Log.e(SimLogStore.TAG, "Reply update failed: ${e.message}")
            }
        }

        if (state.autoReply) {
            mainHandler.postDelayed({
                postImmediate(
                    appCtx,
                    SimRequest(
                        preset = state.preset,
                        id = id,
                        sender = state.sender,
                        groupTitle = state.groupTitle,
                        text = "Reçu : \"$replyText\" 👍",
                        enableReply = state.enableReply,
                        appendToThread = true,
                        highPriority = state.highPriority,
                        ongoing = state.ongoing,
                        autoReply = false
                    )
                )
            }, 2_000L)
        }
    }

    fun handleAnswerCall(context: Context, id: Int, fallbackSender: String?) {
        val appCtx = context.applicationContext
        val state = synchronized(threadLock) { threads[id]?.copy() }
        val sender = state?.sender ?: fallbackSender ?: "Contact"

        SimLogStore.recordAction(appCtx, "📞 Appel décroché (#$id) avec $sender")

        if (!hasPostPermission(appCtx)) return
        val ongoingState = (state ?: ThreadState(
            preset = NotifPreset.CALL,
            channelId = CHANNEL_CALLS,
            sender = sender,
            groupTitle = "Appel en cours",
            enableReply = false,
            highPriority = true,
            ongoing = true,
            autoReply = false
        ))

        val notification = baseBuilder(appCtx, CHANNEL_CALLS, id, NotifPreset.CALL, highPriority = false)
            .setContentTitle(sender)
            .setContentText("Appel en cours (00:01)…")
            .setUsesChronometer(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setLargeIcon(createAvatarBitmap(sender, NotifPreset.CALL.accentColor))
            .addAction(createSimpleAction(appCtx, id, NotificationActionReceiver.ACTION_DECLINE_CALL, "Raccrocher", ongoingState))
            .build()

        try {
            NotificationManagerCompat.from(appCtx).notify(id, notification)
        } catch (e: SecurityException) {
            Log.e(SimLogStore.TAG, "Answer call update failed: ${e.message}")
        }
    }

    fun clearNotification(context: Context, id: Int, logMessage: String? = null) {
        val appCtx = context.applicationContext
        NotificationManagerCompat.from(appCtx).cancel(id)
        synchronized(threadLock) {
            activeNotifIds.remove(id)
            threads.remove(id)
        }
        if (logMessage != null) {
            SimLogStore.recordAction(appCtx, logMessage)
        } else {
            SimLogStore.logInfo(appCtx, "🧹 Notification #$id supprimée")
        }
    }

    fun clearAll(context: Context) {
        val appCtx = context.applicationContext
        NotificationManagerCompat.from(appCtx).cancelAll()
        synchronized(threadLock) {
            activeNotifIds.clear()
            threads.clear()
        }
        SimLogStore.logInfo(appCtx, "🧹 Toutes les notifications effacées")
    }

    private fun dispatchNotify(
        context: Context,
        id: Int,
        notification: Notification,
        logLine: String?
    ): Boolean {
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            synchronized(threadLock) { activeNotifIds.add(id) }
            if (logLine != null) {
                SimLogStore.recordSent(context, logLine)
            }
            true
        } catch (e: SecurityException) {
            SimLogStore.logInfo(context, "❌ Erreur permission notif #$id : ${e.message}")
            false
        } catch (e: Exception) {
            SimLogStore.logInfo(context, "❌ Erreur notif #$id : ${e.message}")
            false
        }
    }

    private fun baseBuilder(
        context: Context,
        channelId: String,
        id: Int,
        preset: NotifPreset,
        highPriority: Boolean
    ): NotificationCompat.Builder {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notif_id", id)
        }
        val openPending = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(preset.smallIconRes)
            .setColor(preset.accentColor)
            .setCategory(preset.category)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)

        if (highPriority) {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
        } else {
            builder.setSilent(true)
        }
        return builder
    }

    private fun createReplyAction(
        context: Context,
        id: Int,
        state: ThreadState
    ): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel(context.getString(R.string.reply_hint))
            .build()

        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_REPLY
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, id)
            putExtra(NotificationActionReceiver.EXTRA_PRESET, state.preset.key)
            putExtra(NotificationActionReceiver.EXTRA_SENDER, state.sender)
            putExtra(NotificationActionReceiver.EXTRA_GROUP_TITLE, state.groupTitle)
            putExtra(NotificationActionReceiver.EXTRA_AUTO_REPLY, state.autoReply)
        }

        // FLAG_MUTABLE obligatoire avec Intent explicite pour RemoteInput sur Android 12–15
        val replyPending = PendingIntent.getBroadcast(
            context,
            id * 10 + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        return NotificationCompat.Action.Builder(
            R.drawable.ic_reply,
            context.getString(R.string.reply_label),
            replyPending
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    private fun createSimpleAction(
        context: Context,
        id: Int,
        actionName: String,
        label: String,
        state: ThreadState,
        semantic: Int = NotificationCompat.Action.SEMANTIC_ACTION_NONE
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = actionName
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, id)
            putExtra(NotificationActionReceiver.EXTRA_PRESET, state.preset.key)
            putExtra(NotificationActionReceiver.EXTRA_SENDER, state.sender)
        }
        val requestCode = (id * 31) xor actionName.hashCode()
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(0, label, pending)
            .setSemanticAction(semantic)
            .setShowsUserInterface(false)
            .build()
    }

    private fun createAvatarBitmap(name: String, bgColor: Int): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, circlePaint)

        val initials = name.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "N" }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (bgColor == 0xFFFACC15.toInt()) 0xFF111827.toInt() else 0xFFFFFFFF.toInt()
            textSize = if (initials.length == 1) 56f else 44f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val baseline = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, size / 2f, baseline, textPaint)
        return bmp
    }

    private fun createSimulatedPhotoBitmap(sender: String, caption: String): Bitmap {
        val w = 720
        val h = 360
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF1E1B4B.toInt(), 0xFF4F46E5.toInt(), 0xFFEC4899.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33000000
        }
        canvas.drawRoundRect(RectF(28f, 28f, w - 28f, h - 28f), 24f, 24f, cardPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE2E8F0.toInt()
            textSize = 24f
        }
        canvas.drawText("📷 Photo simulée — $sender", 56f, 150f, titlePaint)
        canvas.drawText(caption.take(44), 56f, 210f, subPaint)
        return bmp
    }
}
