package com.example.wtmpapp.admin

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.example.wtmpapp.service.LockScreenService
import com.example.wtmpapp.util.CameraHelper
import com.example.wtmpapp.util.LockScreenCameraActivity

class WTMPDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        const val ACTION_PASSWORD_FAILED = "com.example.wtmpapp.PASSWORD_FAILED"
        private const val TAG = "WTMPDeviceAdmin"
        private var failCount = 0
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "Device Admin Enabled", Toast.LENGTH_SHORT).show()
        Log.d(TAG, "Device admin enabled")

        // Verify that admin is actually active
        val devicePolicyManager =
            context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val componentName = ComponentName(context, WTMPDeviceAdminReceiver::class.java)

        if (devicePolicyManager.isAdminActive(componentName)) {
            Log.d(TAG, "Confirmed that device admin is active")
        } else {
            Log.e(TAG, "Device admin receiver onEnabled called but isAdminActive() returns false!")
        }

        // Start lock screen monitoring service
        val serviceIntent = Intent(context, LockScreenService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
            Log.d(TAG, "Lock screen monitoring service started from admin receiver")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start service from admin receiver: ${e.message}", e)
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "Device Admin Disabled", Toast.LENGTH_SHORT).show()
        Log.d(TAG, "Device admin disabled")
        // Stop lock screen monitoring service
        val serviceIntent = Intent(context, LockScreenService::class.java)
        context.stopService(serviceIntent)
    }

    override fun onPasswordFailed(context: Context, intent: Intent) {
        super.onPasswordFailed(context, intent)

        // Track failed attempts
        failCount++
        Log.d(TAG, "Password failed attempt #$failCount detected")

        // Save timestamp to shared preferences for debugging
        try {
            val prefs = context.getSharedPreferences("wtmp_debug", Context.MODE_PRIVATE)
            prefs.edit().apply {
                putLong("last_failed_attempt", System.currentTimeMillis())
                putInt("fail_count", failCount)
                apply()
            }
            Log.d(TAG, "Saved failure info to preferences")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving to preferences: ${e.message}")
        }

        // Launch the camera activity directly - this is the most reliable approach
        try {
            val cameraIntent = Intent(context, LockScreenCameraActivity::class.java)
            cameraIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            cameraIntent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            cameraIntent.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
            cameraIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            cameraIntent.putExtra(LockScreenCameraActivity.EXTRA_CONTINUE_SERVICE, true)
            Log.d(TAG, "Starting LockScreenCameraActivity")
            context.startActivity(cameraIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting camera activity: ${e.message}")

            // Fall back to service approach if activity fails
            startLockScreenService(context)
        }
    }

    private fun startLockScreenService(context: Context) {
        // Notify the service of failed password attempt
        val serviceIntent = Intent(context, LockScreenService::class.java)
        serviceIntent.action = ACTION_PASSWORD_FAILED
        serviceIntent.putExtra("failCount", failCount)

        // Add specific flags to ensure delivery
        serviceIntent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)

        try {
            // Use startForegroundService for Android O and above
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Log.d(TAG, "Starting foreground service after password failed")
                context.startForegroundService(serviceIntent)
            } else {
                Log.d(TAG, "Starting regular service after password failed")
                context.startService(serviceIntent)
            }
            Log.d(TAG, "Notified service about failed password attempt")

            // Show a toast for testing/debugging
            try {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "Wrong password detected!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error showing toast: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error starting service: ${e.message}")

            // Try a direct approach as a fallback
            try {
                val cameraHelper = CameraHelper(context)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "Using direct capture approach", Toast.LENGTH_SHORT)
                        .show()
                }
                Thread {
                    cameraHelper.capturePhoto { path ->
                        Log.d(TAG, "Direct photo capture result: $path")
                        // No need to do anything with the path here
                        // The photo will be visible in the gallery
                    }
                }.start()
            } catch (e2: Exception) {
                Log.e(TAG, "Direct capture also failed: ${e2.message}")
            }
        }
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent) {
        super.onPasswordSucceeded(context, intent)
        // Reset counter when password succeeds
        Log.d(TAG, "Password succeeded, resetting fail counter")
        failCount = 0
    }
}