package digital.bahram.ziruli

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class ZiruliFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("ziruli_push", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val isCall = data["kind"] == "call"
        val title = data["title"]?.takeIf { it.isNotBlank() } ?: "زیورالی"
        val body = data["body"]?.takeIf { it.isNotBlank() } ?: "پیام جدید دریافت کردید"
        val conversationId = data["conversation_id"].orEmpty()
        val messageId = data["message_id"].orEmpty()
        val manager = getSystemService(NotificationManager::class.java)
        val showOnLockScreen = data["lock_screen_notifications"] != "false"
        val channelId = if (showOnLockScreen) "ziruli_messages_private" else "ziruli_messages_hidden"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "پیام‌های زیورالی", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "اعلان پیام‌های جدید"
                lockscreenVisibility = if (showOnLockScreen) android.app.Notification.VISIBILITY_PRIVATE else android.app.Notification.VISIBILITY_SECRET
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("ziruli_conversation_id", conversationId)
            putExtra("ziruli_message_id", messageId)
            putExtra("ziruli_call_id", data["call_id"].orEmpty())
            putExtra("ziruli_call_type", data["call_type"].orEmpty())
        }
        val pending = PendingIntent.getActivity(this, (conversationId + messageId).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }
        builder.setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title).setContentText(body).setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(!isCall)
            .setCategory(if (isCall) android.app.Notification.CATEGORY_CALL else android.app.Notification.CATEGORY_MESSAGE)
            .setVisibility(if (showOnLockScreen) android.app.Notification.VISIBILITY_PRIVATE else android.app.Notification.VISIBILITY_SECRET)
            .setDefaults(android.app.Notification.DEFAULT_SOUND or android.app.Notification.DEFAULT_VIBRATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isCall) builder.setTimeoutAfter(55_000L)
        val notification = builder.build()
        manager.notify((conversationId + messageId).hashCode(), notification)
    }
}
