package app.kyktv.player

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

internal const val BOOT_NOTIFICATION_CHANNEL = "boot"

internal fun bootDiagnostics(context: Context) =
    context.getSharedPreferences("boot_diagnostics", Context.MODE_PRIVATE)

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED ||
            !context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("launch_on_boot", false)) return
        val diagnostic = bootDiagnostics(context)
        diagnostic.edit().putLong("received_at", System.currentTimeMillis())
            .putBoolean("notification_requested", false).apply()
        val launch = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { context.startActivity(launch) }
        if (Build.VERSION.SDK_INT < 29) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notifications = context.getSystemService(NotificationManager::class.java)
        val channel = BOOT_NOTIFICATION_CHANNEL
        notifications.createNotificationChannel(NotificationChannel(channel, "KYK TV", NotificationManager.IMPORTANCE_DEFAULT))
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val action = PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(1, Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("KYK TV")
            .setContentText("Tocca per aprire KYK TV").setContentIntent(action).setAutoCancel(true).build())
        diagnostic.edit().putBoolean("notification_requested", true).apply()
    }
}
