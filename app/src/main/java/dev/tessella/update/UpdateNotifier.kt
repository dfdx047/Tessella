// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dev.tessella.runtime.MainActivity
import dev.tessella.runtime.R
import dev.tessella.runtime.Updates
import java.util.Locale

/** Notificação "nova versão disponível", aberta direto no cartão de atualização. */
object UpdateNotifier {
    private const val CHANNEL = "tessella_updates"
    private const val ID = 4701
    const val EXTRA_SHOW_UPDATE = "tessella.show_update"

    fun notify(context: Context, update: Updates.Update) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.update_channel_name), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_SHOW_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val summary = Changelog.blocks(Changelog.forLocale(update.notes, Locale.getDefault().toLanguageTag()))
            .firstOrNull { it is Changelog.Block.Bullet || it is Changelog.Block.Paragraph }
            ?.let { (it as? Changelog.Block.Bullet)?.text ?: (it as Changelog.Block.Paragraph).text }
            .orEmpty()
        val notification = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tessella_monochrome)
            .setContentTitle(context.getString(R.string.update_notification_title, update.version))
            .setContentText(summary.ifEmpty { context.getString(R.string.update_notification_text) })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(ID, notification) }
    }
}
