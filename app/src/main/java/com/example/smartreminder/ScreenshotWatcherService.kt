package com.example.smartreminder

import android.app.*
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class ScreenshotWatcherService : Service() {

    private lateinit var contentObserver: ContentObserver
    private var lastProcessedId: Long = -1
    private val CHANNEL_WATCHER = "watcher_channel"
    private val CHANNEL_PROMPT = "prompt_channel"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(1, buildForegroundNotification())
        registerScreenshotObserver()
    }

    private fun registerScreenshotObserver() {
        contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                checkLatestScreenshot()
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            contentObserver
        )
    }

    private fun checkLatestScreenshot() {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, null, null, sortOrder
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)) ?: ""
                val path = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)) ?: ""

                if (id != lastProcessedId && (name.contains("Screenshot", true) || path.contains("Screenshots", true))) {
                    lastProcessedId = id
                    val imageUri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                    runOfflineOcr(imageUri)
                }
            }
        }
    }

    private fun runOfflineOcr(imageUri: Uri) {
        try {
            val image = InputImage.fromFilePath(this, imageUri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val rawText = visionText.text.trim()
                    if (rawText.isNotEmpty()) {
                        val parsedTime = extractTimeFromText(rawText)
                        val shortNote = rawText.replace("\n", " ").take(120)
                        showQuickSaveNotification(shortNote, parsedTime)
                    }
                }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun extractTimeFromText(text: String): String {
        val regex = Regex("""\b([01]?\d|2[0-3])[:hH]([0-5]\d)\b""")
        val match = regex.find(text)
        return match?.let {
            val hour = it.groupValues[1].padStart(2, '0')
            val minute = it.groupValues[2]
            "$hour:$minute"
        } ?: "09:00"
    }

    private fun showQuickSaveNotification(content: String, suggestedTime: String) {
        val saveIntent = Intent(this, SaveTaskActionReceiver::class.java).apply {
            putExtra("task_content", content)
            putExtra("task_time", suggestedTime)
        }
        val savePendingIntent = PendingIntent.getBroadcast(
            this, System.currentTimeMillis().toInt(), saveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_PROMPT)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("Phát hiện lịch hẹn ($suggestedTime)")
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_save, "Lưu nhắc lúc $suggestedTime", savePendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(System.currentTimeMillis().toInt(), notification)
    }

    private fun buildForegroundNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_WATCHER)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle("Smart Reminder đang hoạt động")
            .setContentText("Tự động quét ảnh chụp màn hình để tạo nhắc việc")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCHER, "Dịch vụ chạy ngầm", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROMPT, "Gợi ý từ ảnh chụp", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(contentObserver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
