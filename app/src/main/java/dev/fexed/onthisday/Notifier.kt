package dev.fexed.onthisday

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal fun notificationImage(item: HistoryItem, bitmapAvailable: Boolean): EventImage? =
    item.image?.takeIf { bitmapAvailable && ImageMetadata.valid(it) }

object Notifier {
    internal const val CHANNEL_ID = "on_this_day"

    fun send(context: Context, item: HistoryItem, bitmap: Bitmap? = null) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )

        val id = (item.sentAt % Int.MAX_VALUE).toInt()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(item.url))
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val image = notificationImage(item, bitmap != null)
        val credit = image?.let {
            context.getString(R.string.image_credit, ImageMetadata.title(it), it.creator, it.license) +
                " (${it.licenseUrl})"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Today in ${item.year}")
            .setContentText(item.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                if (credit == null) item.text else "${item.text}\n\n$credit"
            ))
            .setContentIntent(pending)
            .setAutoCancel(true)
        if (image != null && bitmap != null) {
            val creditsIntent = Intent(Intent.ACTION_VIEW, Uri.parse(image.fileUrl))
            val creditsPending = PendingIntent.getActivity(
                context, id, creditsIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.setLargeIcon(bitmap)
                .setSubText(credit)
                .addAction(0, context.getString(R.string.image_credits), creditsPending)
        }
        manager.notify(id, builder.build())
    }
}
