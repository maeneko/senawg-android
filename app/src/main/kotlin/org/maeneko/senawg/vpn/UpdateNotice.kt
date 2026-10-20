package org.maeneko.senawg.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.R

/** «Готово обновление»: a version downloaded while SenAWG was closed; a tap opens SenAWG, which asks whether to install it. */
object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val ID = 2

    fun show(context: Context, version: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentTitle(context.getString(R.string.notif_update_title, version))
            .setContentText(context.getString(R.string.notif_update_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            nm.notify(ID, notice)
        } catch (_: SecurityException) {
            // the permission was taken back meanwhile: the card in «Настройки» still has the update
        }
    }

    fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
