package com.example.wtmpapp.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.wtmpapp.MainActivity
import com.example.wtmpapp.R
import com.example.wtmpapp.admin.WTMPDeviceAdminReceiver
import com.example.wtmpapp.model.IntruderAttempt
import com.example.wtmpapp.util.CameraHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import android.media.MediaScannerConnection

class LockScreenService : Service() {

    private var failedAttempts = 0
    private lateinit var cameraHelper: CameraHelper
    private val handler = Handler(Looper.getMainLooper())
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "wtmp_service_channel"
        private const val TAG = "LockScreenService"
    }

    override fun onCreate() {
        super.onCreate()
        cameraHelper = CameraHelper(applicationContext)
        createNotificationChannel()

        // Make sure we have camera permission before starting as a foreground service with camera type
        if (checkCallingOrSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Cannot start service: Camera permission not granted")
            stopSelf()
            return
        }

        startForeground(NOTIFICATION_ID, createNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.let {
            when (it.action) {
                WTMPDeviceAdminReceiver.ACTION_PASSWORD_FAILED -> {
                    failedAttempts++
                    Log.d(TAG, "Failed unlock attempt #$failedAttempts detected!")

                    // Take a photo after failed password attempt
                    handler.postDelayed({
                        // Show toast on main thread
                        try {
                            Toast.makeText(
                                applicationContext,
                                "Failed unlock attempt detected!",
                                Toast.LENGTH_SHORT
                            ).show()
                        } catch (e: Exception) {
                            Log.e(TAG, "Error showing toast: ${e.message}")
                        }

                        // Capture photo using front camera
                        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            Log.d(TAG, "Capturing photo of intruder...")

                            // Make sure we run this in a separate thread to avoid ANR
                            Thread {
                                takePicture()
                            }.start()
                        } else {
                            Log.e(TAG, "Cannot take photo: Camera permission not granted")
                        }
                    }, 500) // Short delay to allow screen to turn on
                }
            }
        }

        return START_STICKY
    }

    private fun takePicture() {
        try {
            cameraHelper.capturePhoto { photoPath ->
                // Save to database with photo path
                photoPath?.let { path ->
                    Log.d(TAG, "Photo captured successfully at: $path")
                    saveIntruderAttempt(path)

                    // Show success message
                    handler.post {
                        Toast.makeText(
                            applicationContext,
                            "Intruder photo saved!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } ?: Log.e(TAG, "Failed to capture photo")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in takePicture: ${e.message}", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "WTMP Service"
            val descriptionText = "Who Touched My Phone protection service"
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("WTMP Protection Active")
        .setContentText("Monitoring for unauthorized access attempts")
        .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun saveIntruderAttempt(photoPath: String) {
        val attempt = IntruderAttempt(
            photoPath = photoPath,
            failedAttempts = failedAttempts
        )

        serviceScope.launch {
            try {
                // Save to database
                try {
                    // In a real app with full database implementation:
                    // val database = AppDatabase.getDatabase(applicationContext)
                    // database.intruderDao().insert(attempt)

                    Log.d(TAG, "Intruder attempt recorded with photo: $photoPath")

                    // For now, we'll just save the image metadata to make it accessible
                    // Add the image to the media store so it can be found in gallery
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaScannerConnection.scanFile(
                            applicationContext,
                            arrayOf(photoPath),
                            null
                        ) { path, uri ->
                            Log.d(TAG, "Image added to gallery: $uri")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving to database: ${e.message}", e)
                }

                handler.post {
                    Toast.makeText(
                        applicationContext,
                        "Intruder detected and photo saved!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in saveIntruderAttempt: ${e.message}", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceJob.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}