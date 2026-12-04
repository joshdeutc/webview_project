package com.jo.notifsimulator

import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat

enum class NotifPreset(
    val key: String,
    val label: String,
    val channelId: String,
    val defaultId: Int,
    val defaultSender: String,
    val defaultGroupTitle: String,
    val defaultMessage: String,
    val accentColor: Int,
    @DrawableRes val smallIconRes: Int,
    val category: String,
    val supportsReplyByDefault: Boolean = true,
    val usesMessagingStyle: Boolean = true,
    val isGroupConversation: Boolean = false,
    val defaultOngoing: Boolean = false,
    val isPrivateLockscreen: Boolean = false
) {
    WHATSAPP(
        key = "whatsapp",
        label = "WhatsApp",
        channelId = NotificationSimulator.CHANNEL_WHATSAPP,
        defaultId = 2001,
        defaultSender = "Alice",
        defaultGroupTitle = "",
        defaultMessage = "Salut ! Tu fais quoi ce soir ? On se rejoint vers 20h ?",
        accentColor = 0xFF25D366.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE
    ),
    WHATSAPP_GROUP(
        key = "whatsapp_group",
        label = "WA Groupe",
        channelId = NotificationSimulator.CHANNEL_WHATSAPP,
        defaultId = 2002,
        defaultSender = "Lucas",
        defaultGroupTitle = "Projet Info UTC",
        defaultMessage = "J'ai push les derniers tests, tu peux vérifier ?",
        accentColor = 0xFF128C7E.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE,
        isGroupConversation = true
    ),
    SMS(
        key = "sms",
        label = "SMS",
        channelId = NotificationSimulator.CHANNEL_SMS,
        defaultId = 1001,
        defaultSender = "+33 6 12 34 56 78",
        defaultGroupTitle = "",
        defaultMessage = "Coucou, pense à prendre du pain en rentrant stp !",
        accentColor = 0xFF1A73E8.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE
    ),
    SNAPCHAT(
        key = "snapchat",
        label = "Snapchat",
        channelId = NotificationSimulator.CHANNEL_SNAPCHAT,
        defaultId = 3001,
        defaultSender = "Camille",
        defaultGroupTitle = "Snapchat",
        defaultMessage = "Nouveau Snap 🔴 Appuyer pour voir",
        accentColor = 0xFFFACC15.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE,
        isPrivateLockscreen = true
    ),
    INSTAGRAM_DM(
        key = "instagram",
        label = "Instagram",
        channelId = NotificationSimulator.CHANNEL_INSTAGRAM,
        defaultId = 4001,
        defaultSender = "@sarah.dlp",
        defaultGroupTitle = "Direct",
        defaultMessage = "T'as vu le reel que je t'ai envoyé ? 😂",
        accentColor = 0xFFE1306C.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_SOCIAL
    ),
    DISCORD(
        key = "discord",
        label = "Discord",
        channelId = NotificationSimulator.CHANNEL_DISCORD,
        defaultId = 5001,
        defaultSender = "Maxime",
        defaultGroupTitle = "#général • Dev Squad",
        defaultMessage = "@here Qui est dispo pour call ce soir ?",
        accentColor = 0xFF5865F2.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE,
        isGroupConversation = true
    ),
    MESSENGER(
        key = "messenger",
        label = "Messenger",
        channelId = NotificationSimulator.CHANNEL_MESSENGER,
        defaultId = 6001,
        defaultSender = "Thomas Martin",
        defaultGroupTitle = "",
        defaultMessage = "T'es arrivé ? Je suis devant l'entrée",
        accentColor = 0xFF0084FF.toInt(),
        smallIconRes = R.drawable.ic_notif_message,
        category = NotificationCompat.CATEGORY_MESSAGE
    ),
    CALL(
        key = "call",
        label = "Appel entrant",
        channelId = NotificationSimulator.CHANNEL_CALLS,
        defaultId = 7001,
        defaultSender = "Maman",
        defaultGroupTitle = "Appel vocal entrant",
        defaultMessage = "Appel WhatsApp entrant…",
        accentColor = 0xFF10B981.toInt(),
        smallIconRes = R.drawable.ic_notif_call,
        category = NotificationCompat.CATEGORY_CALL,
        supportsReplyByDefault = false,
        usesMessagingStyle = false,
        defaultOngoing = true
    ),
    STACK_GROUP(
        key = "group",
        label = "Pile (x3)",
        channelId = NotificationSimulator.CHANNEL_GENERAL,
        defaultId = 8001,
        defaultSender = "Alertes Groupées",
        defaultGroupTitle = "Conversations groupées",
        defaultMessage = "Nouveau message dans le fil",
        accentColor = 0xFF6366F1.toInt(),
        smallIconRes = R.drawable.ic_notif_bell,
        category = NotificationCompat.CATEGORY_MESSAGE,
        supportsReplyByDefault = true,
        usesMessagingStyle = false
    ),
    BIG_PICTURE(
        key = "bigpicture",
        label = "Photo / Média",
        channelId = NotificationSimulator.CHANNEL_WHATSAPP,
        defaultId = 9001,
        defaultSender = "Julie",
        defaultGroupTitle = "📷 Photo reçue",
        defaultMessage = "Regarde la photo que je viens de prendre !",
        accentColor = 0xFFEC4899.toInt(),
        smallIconRes = R.drawable.ic_notif_photo,
        category = NotificationCompat.CATEGORY_MESSAGE,
        supportsReplyByDefault = true,
        usesMessagingStyle = false
    ),
    PROGRESS(
        key = "progress",
        label = "Progression",
        channelId = NotificationSimulator.CHANNEL_GENERAL,
        defaultId = 9501,
        defaultSender = "Transfert média",
        defaultGroupTitle = "Envoi en cours",
        defaultMessage = "Téléversement de la vidéo…",
        accentColor = 0xFF38BDF8.toInt(),
        smallIconRes = R.drawable.ic_notif_bell,
        category = NotificationCompat.CATEGORY_PROGRESS,
        supportsReplyByDefault = false,
        usesMessagingStyle = false,
        defaultOngoing = true
    ),
    GENERIC(
        key = "generic",
        label = "Texte libre",
        channelId = NotificationSimulator.CHANNEL_GENERAL,
        defaultId = 1101,
        defaultSender = "Notification Test",
        defaultGroupTitle = "",
        defaultMessage = "Message de test personnalisé via UI ou ADB",
        accentColor = 0xFF94A3B8.toInt(),
        smallIconRes = R.drawable.ic_notif_bell,
        category = NotificationCompat.CATEGORY_STATUS,
        supportsReplyByDefault = false,
        usesMessagingStyle = false
    );

    companion object {
        fun fromKey(raw: String?): NotifPreset {
            val clean = raw?.trim()?.lowercase() ?: return WHATSAPP
            return when (clean) {
                "wa", "whatsapp" -> WHATSAPP
                "wa_group", "wagroup", "whatsapp_group", "group_wa" -> WHATSAPP_GROUP
                "sms", "mms", "messages", "text" -> SMS
                "snap", "snapchat" -> SNAPCHAT
                "ig", "insta", "instagram", "instagram_dm" -> INSTAGRAM_DM
                "dc", "discord" -> DISCORD
                "msg", "messenger", "fb" -> MESSENGER
                "call", "appel", "phone" -> CALL
                "stack", "group", "stack_group", "inbox" -> STACK_GROUP
                "photo", "image", "picture", "bigpicture", "big_picture" -> BIG_PICTURE
                "progress", "download", "upload" -> PROGRESS
                "generic", "custom", "libre" -> GENERIC
                else -> entries.firstOrNull { it.key == clean } ?: WHATSAPP
            }
        }
    }
}
