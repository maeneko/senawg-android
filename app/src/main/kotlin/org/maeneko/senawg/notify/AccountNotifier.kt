package org.maeneko.senawg.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.R
import org.maeneko.senawg.core.notify.NotifyItem

/** Kept apart from the VPN's channel: a blocked key is worth a sound, a tunnel's state is not. */
const val CHANNEL_ACCOUNT = "account"

/** Once at startup: the channel outlives the process, and a notice sent to a missing channel is dropped. */
fun ensureAccountChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL_ACCOUNT, context.getString(R.string.channel_account), NotificationManager.IMPORTANCE_DEFAULT),
    )
}

/** True while the system lets the app post notices at all: the switch asked for them, and the permission says whether they arrive. */
fun canNotify(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

/**
 * One item in the tray, opening «Профиль». The id goes to the system as its number: the same news never stacks twice,
 * and [org.maeneko.senawg.core.notify.trimmedShown] keeps the app from posting one again after a restart.
 */
@SuppressLint("MissingPermission") // [canNotify] is asked before every call; a permission taken back meanwhile just drops the notice
fun show(context: Context, item: NotifyItem) {
    if (!canNotify(context)) return
    val open = Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_PROFILE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val content = PendingIntent.getActivity(
        context, item.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val notification = NotificationCompat.Builder(context, CHANNEL_ACCOUNT)
        .setSmallIcon(R.drawable.ic_stat_vpn)
        .setContentTitle(item.title)
        .setContentText(item.text)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(content)
        .build()
    NotificationManagerCompat.from(context).notify(item.id.hashCode(), notification)
}
