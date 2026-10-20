package org.maeneko.senawg.vpn

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.maeneko.senawg.SenawgApp
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.update.InstallCancelled

/** The answer of the system's installer, from [InstallReceiver] to the install that is waiting for it. */
internal object InstallResults {
    @Volatile var pending: CompletableDeferred<Unit>? = null
}

/**
 * Puts a verified APK over the installed app with the system's PackageInstaller, once the person said so in SenAWG. Android asks again
 * («Обновить?») only before 12: from then on an app updating itself goes in without it. Android itself checks that the new file is
 * signed with the same key as this one — a file that is ours by our update key but not by the app's signing key is refused there, not here.
 */
class ApkInstaller(private val context: Context) {
    suspend fun install(file: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            // «Установка неизвестных приложений» for SenAWG itself: one switch, asked for once.
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            throw InstallCancelled("Разрешите SenAWG устанавливать обновления в открывшемся окне и нажмите кнопку ещё раз")
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        val result = CompletableDeferred<Unit>()
        InstallResults.pending = result
        try {
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
                // The system adds the status to this intent: it has to be mutable.
                val sender = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
                session.commit(sender)
            }
            result.await()
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        } finally {
            if (InstallResults.pending === result) InstallResults.pending = null
        }
    }
}

/** The installer's status: asks the person (the system's own window), or ends the wait with how it went. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val pending = InstallResults.pending
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> pending?.complete(Unit)
            PackageInstaller.STATUS_FAILURE_ABORTED -> pending?.completeExceptionally(InstallCancelled("Установка отменена"))
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                pending?.completeExceptionally(IllegalStateException("Android не принял файл: он подписан другим ключом или не подходит этому телефону${message.suffix()}"))
            else -> pending?.completeExceptionally(IllegalStateException("Не удалось установить обновление${message.suffix()}"))
        }
    }

    private fun String.suffix() = if (isEmpty()) "" else " ($this)"
}

/** The updated app starts again by itself and brings the VPN back if it was up: the system took the old process away with the old file. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val graph = (context.applicationContext as SenawgApp).graph
        val pending = goAsync()
        graph.scope.launch {
            try {
                val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                graph.log.info("Приложение обновлено${version?.let { " до версии $it" }.orEmpty()}")
                if (graph.settings.current().wantedUp) graph.connectLast()
            } finally {
                pending.finish()
            }
        }
    }
}
