package com.example.smartreminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var etNote: EditText
    private lateinit var etTime: EditText
    private lateinit var tvStatus: TextView

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        startWatcherService()
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val current = etNote.text.toString()
                etNote.setText(if (current.isBlank()) spoken else "$current $spoken")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        tvStatus = TextView(this).apply {
            text = "Đang chờ cấp quyền chạy ngầm..."
            textSize = 15f
        }
        etNote = EditText(this).apply {
            hint = "Nội dung nhắc việc (hoặc bấm Ghi âm)"
            minLines = 3
        }
        etTime = EditText(this).apply {
            hint = "Giờ nhắc HH:MM (vd: 15:30)"
            setText("09:00")
        }
        val btnVoice = Button(this).apply {
            text = "Ghi âm tiếng Việt (vi-VN)"
            setOnClickListener { startVoiceInput() }
        }
        val btnSave = Button(this).apply {
            text = "Lưu & Đặt chuông"
            setOnClickListener { scheduleReminder() }
        }

        root.addView(tvStatus)
        root.addView(etNote)
        root.addView(etTime)
        root.addView(btnVoice)
        root.addView(btnSave)
        setContentView(root)

        requestRequiredPermissions()
    }

    private fun requestRequiredPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.READ_MEDIA_IMAGES
            perms += Manifest.permission.POST_NOTIFICATIONS
        } else {
            perms += Manifest.permission.READ_EXTERNAL_STORAGE
        }

        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startWatcherService()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startWatcherService() {
        val intent = Intent(this, ScreenshotWatcherService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        tvStatus.text = "Zero-Click đang bật: Chụp màn hình để tự quét OCR."
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói nội dung nhắc việc...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, Locale.getDefault().displayName + ": Thiết bị chưa hỗ trợ nhận diện giọng nói", Toast.LENGTH_SHORT).show()
        }
    }

    private fun scheduleReminder() {
        val content = etNote.text.toString().trim()
        if (content.isEmpty()) {
            Toast.makeText(this, "Nhập hoặc ghi âm nội dung trước", Toast.LENGTH_SHORT).show()
            return
        }
        val parts = etTime.text.toString().trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 9
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }

        val alarmIntent = Intent(this, ReminderReceiver::class.java).apply {
            putExtra("task_content", content)
        }
        val pi = PendingIntent.getBroadcast(
            this, System.currentTimeMillis().toInt(), alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        Toast.makeText(this, "Đã đặt chuông lúc ${etTime.text}", Toast.LENGTH_SHORT).show()
    }
}
