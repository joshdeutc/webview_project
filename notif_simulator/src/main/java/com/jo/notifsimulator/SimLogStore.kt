package com.jo.notifsimulator

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Journal local léger pour tracer les notifications envoyées et les interactions
 * (réponses directes RemoteInput, marquages comme lu, j'aime, appels) côté UI et logcat.
 */
object SimLogStore {
    const val TAG = "NotifSim"
    private const val PREFS_NAME = "notif_sim_store"
    private const val KEY_SENT = "sent_count"
    private const val KEY_REPLIES = "reply_count"
    private const val KEY_ACTIONS = "action_count"
    private const val KEY_LOGS = "event_logs"
    private const val KEY_NEXT_ID = "next_auto_id"
    private const val MAX_LOGS = 40
    private const val SEP = "\u001E"

    interface Listener {
        fun onStoreUpdated()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val lock = Any()

    data class Snapshot(
        val sentCount: Int,
        val replyCount: Int,
        val actionCount: Int,
        val logs: List<String>
    )

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun nextAutoId(context: Context): Int {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = prefs.getInt(KEY_NEXT_ID, 10_000)
            prefs.edit().putInt(KEY_NEXT_ID, current + 1).apply()
            return current
        }
    }

    fun recordSent(context: Context, summary: String) {
        appendEvent(context, summary, incSent = true)
    }

    fun recordReply(context: Context, summary: String) {
        appendEvent(context, summary, incReply = true)
    }

    fun recordAction(context: Context, summary: String) {
        appendEvent(context, summary, incAction = true)
    }

    fun logInfo(context: Context, summary: String) {
        appendEvent(context, summary)
    }

    fun getSnapshot(context: Context): Snapshot {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawLogs = prefs.getString(KEY_LOGS, "") ?: ""
            val list = if (rawLogs.isEmpty()) emptyList() else rawLogs.split(SEP)
            return Snapshot(
                sentCount = prefs.getInt(KEY_SENT, 0),
                replyCount = prefs.getInt(KEY_REPLIES, 0),
                actionCount = prefs.getInt(KEY_ACTIONS, 0),
                logs = list
            )
        }
    }

    fun clearLogs(context: Context) {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().remove(KEY_LOGS).apply()
        }
        notifyListeners()
    }

    fun resetAll(context: Context) {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putInt(KEY_SENT, 0)
                .putInt(KEY_REPLIES, 0)
                .putInt(KEY_ACTIONS, 0)
                .remove(KEY_LOGS)
                .apply()
        }
        notifyListeners()
    }

    private fun appendEvent(
        context: Context,
        message: String,
        incSent: Boolean = false,
        incReply: Boolean = false,
        incAction: Boolean = false
    ) {
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "[$timeStr] $message"
        Log.i(TAG, line)
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_LOGS, "") ?: ""
            val items = if (raw.isEmpty()) mutableListOf() else raw.split(SEP).toMutableList()
            items.add(0, line)
            while (items.size > MAX_LOGS) {
                items.removeAt(items.lastIndex)
            }
            val ed = prefs.edit().putString(KEY_LOGS, items.joinToString(SEP))
            if (incSent) ed.putInt(KEY_SENT, prefs.getInt(KEY_SENT, 0) + 1)
            if (incReply) ed.putInt(KEY_REPLIES, prefs.getInt(KEY_REPLIES, 0) + 1)
            if (incAction) ed.putInt(KEY_ACTIONS, prefs.getInt(KEY_ACTIONS, 0) + 1)
            ed.apply()
        }
        notifyListeners()
    }

    private fun notifyListeners() {
        mainHandler.post {
            for (l in listeners) {
                l.onStoreUpdated()
            }
        }
    }
}
