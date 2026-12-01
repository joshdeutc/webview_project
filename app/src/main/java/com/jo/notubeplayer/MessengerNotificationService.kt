package com.jo.notubeplayer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat

class MessengerNotificationService : Service() {

    companion object {
        private const val TAG = "NTP_SVC"
        // Heartbeat toutes les 60 s : maintient le scan DOM & vérifie la connexion en arrière-plan
        private const val HEARTBEAT_INTERVAL_MS = 60 * 1000L

        fun start(context: Context) {
            try {
                val intent = Intent(context.applicationContext, MessengerNotificationService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } catch (e: Exception) {
                android.util.Log.w(TAG, "Unable to start MessengerNotificationService: ${e.message}")
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var offscreenHost: OffscreenWebViewHost? = null
    private var networkCallbackRegistered = false

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            ensureOffscreenHostRunning()
            MessengerEngine.pokeBackgroundHeartbeat(applicationContext, forceReloadIfError = true)
            handler.postDelayed(this, HEARTBEAT_INTERVAL_MS)
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            super.onAvailable(network)
            handler.postDelayed({
                ensureOffscreenHostRunning()
                MessengerEngine.pokeBackgroundHeartbeat(applicationContext, forceReloadIfError = true)
            }, 1_500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()
        ensureOffscreenHostRunning()
        MessengerEngine.ensureInitialized(applicationContext)
        registerNetworkWatcher()
        handler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()
        ensureOffscreenHostRunning()

        when (intent?.action) {
            MessengerNotificationHelper.ACTION_DISMISS_SENDER -> {
                val senderKey = intent.getStringExtra(MessengerNotificationHelper.EXTRA_SENDER_KEY)
                MessengerNotificationHelper.clearSenderHistory(senderKey)
            }
            MessengerNotificationHelper.ACTION_REFRESH_MESSENGER -> {
                handler.post { MessengerEngine.reload() }
            }
            else -> {
                MessengerEngine.ensureInitialized(applicationContext)
            }
        }

        return START_STICKY
    }

    private fun ensureOffscreenHostRunning() {
        if (offscreenHost?.container != null) return
        val host = offscreenHost ?: OffscreenWebViewHost(this).also { offscreenHost = it }
        if (host.start()) {
            MessengerEngine.setOffscreenHost(host.container, host.hostContext)
        }
    }

    private fun promoteToForeground() {
        try {
            val notif = MessengerNotificationHelper.buildServiceNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    MessengerNotificationHelper.SERVICE_NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(MessengerNotificationHelper.SERVICE_NOTIFICATION_ID, notif)
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Failed startForeground", e)
        }
    }

    private fun registerNetworkWatcher() {
        if (networkCallbackRegistered) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
            networkCallbackRegistered = true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Failed to register NetworkCallback", e)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        android.util.Log.w(TAG, "Service onTimeout called for fgsType=$fgsType")
        stopSelf(startId)
    }

    override fun onDestroy() {
        handler.removeCallbacks(heartbeatRunnable)
        if (networkCallbackRegistered) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {}
            networkCallbackRegistered = false
        }
        MessengerEngine.setOffscreenHost(null, null)
        offscreenHost?.stop()
        offscreenHost = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
