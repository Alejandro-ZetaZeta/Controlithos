package com.controlithos.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject

object AlertNotifier {
    const val ALERT_CHANNEL = "controlithos_alertas"
    const val SERVICE_CHANNEL = "controlithos_servicio"
    const val SERVICE_NOTIF_ID = 9001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val alerts = NotificationChannel(
            ALERT_CHANNEL,
            "Alertas de servidores",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Temperatura, CPU, memoria, disco, API y resumen del pico de las 03:00"
            enableVibration(true)
        }
        val service = NotificationChannel(
            SERVICE_CHANNEL,
            "Vigilancia en segundo plano",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Conexión permanente para recibir alertas de tus servidores"
            setShowBadge(false)
        }
        nm.createNotificationChannel(alerts)
        nm.createNotificationChannel(service)
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildServiceNotification(context: Context, text: String): Notification {
        ensureChannels(context)
        return Notification.Builder(context, SERVICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_controlithos)
            .setContentTitle("Controlithos")
            .setContentText(text)
            .setContentIntent(openAppIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    fun showFromEvent(context: Context, obj: JSONObject, serverName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannels(context)
        val titleBase = obj.optString("title").takeIf { it.isNotBlank() } ?: "Alerta de servidor"
        val title = "$titleBase · $serverName"
        val message = obj.optString("message").takeIf { it.isNotBlank() } ?: "Evento recibido"
        val severity = obj.optString("severity", "info")
        val color = when (severity) {
            "critical" -> android.graphics.Color.parseColor("#F27D72")
            "warning" -> android.graphics.Color.parseColor("#F4B860")
            else -> android.graphics.Color.parseColor("#58D6C9")
        }
        val builder = Notification.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_controlithos)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .setColor(color)
        val id = obj.optString("id").takeIf { it.isNotBlank() }?.hashCode()
            ?: (System.currentTimeMillis() and 0x7fffffff).toInt()
        context.getSystemService(NotificationManager::class.java).notify(id, builder.build())
    }
}
