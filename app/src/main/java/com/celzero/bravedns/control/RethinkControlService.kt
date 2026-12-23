/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.celzero.bravedns.R
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Keeps the local Termux control endpoint responsive while Android backgrounds Rethink. */
class RethinkControlService : Service(), KoinComponent {
    private val controlManager by inject<RethinkControlManager>()
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        try {
            if (!startForegroundService()) {
                controlManager.reportStartError("Android refused to keep Rethink CLI control running in the background")
                stopSelf()
                return
            }
            foregroundStarted = true
            if (!controlManager.start()) {
                stopForeground(true)
                stopSelf()
            }
        } catch (exception: Exception) {
            controlManager.reportStartError(exception.message ?: "Unable to start the Rethink control service")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val stateUpdated = when (intent?.action) {
            ACTION_VPN_RUNNING -> setForegroundState(false)
            ACTION_VPN_STOPPED -> setForegroundState(true)
            else -> true
        }
        if (!stateUpdated) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        controlManager.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_icon)
        .setContentTitle(getString(R.string.rethink_control_notification_title))
        .setContentText(getString(R.string.rethink_control_notification_text))
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .build()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.rethink_control_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.rethink_control_notification_text)
                setShowBadge(false)
            }
        )
    }

    private fun startForegroundService(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return try {
                startForeground(NOTIFICATION_ID, notification())
                true
            } catch (_: Exception) {
                false
            }
        }
        return startForegroundWithType(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) ||
            startForegroundWithType(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun setForegroundState(shouldBeForeground: Boolean): Boolean {
        if (foregroundStarted == shouldBeForeground) return true

        if (shouldBeForeground) {
            if (startForegroundService()) {
                foregroundStarted = true
            } else {
                controlManager.reportStartError(
                    "Android refused to keep Rethink CLI control running while the VPN is stopped"
                )
                return false
            }
        } else {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        return true
    }

    private fun startForegroundWithType(type: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val CHANNEL_ID = "rethink_control"
        private const val NOTIFICATION_ID = 19
        private const val ACTION_VPN_RUNNING = "com.celzero.bravedns.control.VPN_RUNNING"
        private const val ACTION_VPN_STOPPED = "com.celzero.bravedns.control.VPN_STOPPED"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RethinkControlService::class.java)
            )
        }

        fun onVpnStateChanged(context: Context, vpnRunning: Boolean) {
            val action = if (vpnRunning) ACTION_VPN_RUNNING else ACTION_VPN_STOPPED
            ContextCompat.startForegroundService(
                context,
                Intent(context, RethinkControlService::class.java).setAction(action)
            )
        }
    }
}
