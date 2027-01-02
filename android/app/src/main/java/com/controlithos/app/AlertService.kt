package com.controlithos.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

class AlertService : Service() {
    companion object {
        private const val TAG = "ControlithosAlerts"
        private const val ACTION_RELOAD = "com.controlithos.app.ACTION_RELOAD"
        private const val OFFLINE_NOTIFY_MS = 120_000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, AlertService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo iniciar el servicio: ${e.message}")
            }
        }

        fun reload(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, AlertService::class.java).setAction(ACTION_RELOAD),
                )
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo recargar el servicio: ${e.message}")
            }
        }
    }

    private val generation = AtomicInteger(0)

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initial = AlertNotifier.buildServiceNotification(this, "Iniciando vigilancia…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                AlertNotifier.SERVICE_NOTIF_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(AlertNotifier.SERVICE_NOTIF_ID, initial)
        }
        if (intent?.action == ACTION_RELOAD || generation.get() == 0) {
            startWorkers()
        }
        return START_STICKY
    }

    private fun updateServiceNotification() {
        val count = ProfileStore(applicationContext).loadAll()
            .count { it.baseUrl.isNotBlank() && it.token.isNotBlank() }
        val text = if (count > 0) "Vigilando $count servidor(es)" else "Sin servidores configurados"
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(
            AlertNotifier.SERVICE_NOTIF_ID,
            AlertNotifier.buildServiceNotification(this, text),
        )
    }

    private fun startWorkers() {
        val gen = generation.incrementAndGet()
        val profiles = ProfileStore(applicationContext).loadAll()
            .filter { it.baseUrl.isNotBlank() && it.token.isNotBlank() }
        updateServiceNotification()
        Thread {
            while (generation.get() == gen && !Thread.currentThread().isInterrupted) {
                try {
                    WidgetUpdater.refreshAllBlocking(applicationContext, forceFull = false)
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudieron actualizar los widgets: ${e.message}")
                }
                try {
                    Thread.sleep(60_000)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply {
            isDaemon = true
            name = "controlithos-widgets"
            start()
        }
        for (p in profiles) {
            Thread {
                val client = ApiClient(p.baseUrl, p.token)
                var downSince = 0L
                var offlineNotified = false
                while (generation.get() == gen && !Thread.currentThread().isInterrupted) {
                    client.streamAlerts(
                        isActive = { generation.get() == gen && !Thread.currentThread().isInterrupted },
                        onEvent = { obj ->
                            try {
                                AlertNotifier.showFromEvent(applicationContext, obj, p.name)
                            } catch (e: Exception) {
                                Log.w(TAG, "No se pudo mostrar alerta: ${e.message}")
                            }
                        },
                        onConnected = {
                            downSince = 0L
                            offlineNotified = false
                            AlertNotifier.clearServerOffline(applicationContext, p.id)
                        },
                        onError = { msg ->
                            Log.d(TAG, "Stream ${p.name}: $msg")
                            val now = System.currentTimeMillis()
                            if (downSince == 0L) downSince = now
                            if (!offlineNotified && now - downSince >= OFFLINE_NOTIFY_MS) {
                                offlineNotified = true
                                AlertNotifier.showServerOffline(applicationContext, p.name, p.id)
                            }
                        },
                    )
                    if (generation.get() != gen) break
                    try {
                        Thread.sleep(5000)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }.apply {
                isDaemon = true
                name = "controlithos-alerts-${p.id.take(6)}"
                start()
            }
        }
    }

    override fun onDestroy() {
        generation.incrementAndGet()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
