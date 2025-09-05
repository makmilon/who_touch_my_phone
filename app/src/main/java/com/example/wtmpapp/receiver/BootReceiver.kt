package com.example.wtmpapp.receiver

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.wtmpapp.admin.WTMPDeviceAdminReceiver
import com.example.wtmpapp.service.LockScreenService

class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {

            Log.d(TAG, "Boot completed, checking admin status before starting service")

            // Check if device admin is active before starting the service
            val devicePolicyManager =
                context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val componentName = ComponentName(context, WTMPDeviceAdminReceiver::class.java)

            if (devicePolicyManager.isAdminActive(componentName)) {
                Log.d(TAG, "Device admin is active, starting WTMP service")

                val serviceIntent = Intent(context, LockScreenService::class.java)
                serviceIntent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)

                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        Log.d(TAG, "Starting foreground service on Android O+")
                        context.startForegroundService(serviceIntent)
                    } else {
                        Log.d(TAG, "Starting regular service on pre-O Android")
                        context.startService(serviceIntent)
                    }

                    // Save status to shared preferences for debugging
                    try {
                        val prefs = context.getSharedPreferences("wtmp_debug", Context.MODE_PRIVATE)
                        prefs.edit().putLong("service_start_boot", System.currentTimeMillis())
                            .apply()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error saving boot info to prefs: ${e.message}")
                    }

                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start service: ${e.message}", e)
                }
            } else {
                Log.d(TAG, "Device admin not active, not starting service")
            }
        }
    }
}