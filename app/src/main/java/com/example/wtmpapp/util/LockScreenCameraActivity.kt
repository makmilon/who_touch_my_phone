package com.example.wtmpapp.util

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.ActivityCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import android.media.ImageReader
import android.media.MediaScannerConnection
import android.os.Environment
import android.view.WindowManager.LayoutParams
import android.graphics.ImageFormat
import android.hardware.camera2.TotalCaptureResult
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import com.example.wtmpapp.service.LockScreenService

class LockScreenCameraActivity : Activity() {

    private val TAG = "LockScreenCameraActivity"
    private lateinit var cameraManager: CameraManager
    private var cameraDevice: CameraDevice? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val cameraOpenCloseLock = Semaphore(1)
    private var frontCameraId: String? = null
    private lateinit var imageReader: ImageReader
    private var wakeLock: PowerManager.WakeLock? = null
    private var captureComplete = false
    private var photoFile: File? = null

    companion object {
        const val EXTRA_CONTINUE_SERVICE = "continue_service"
        const val PHOTO_FILENAME_PREFIX = "WTMP_"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setupWindowFlags()

        // Get camera service
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager

        // Create a file to save the photo
        photoFile = createImageFile()

        // Find front camera
        findFrontCamera()

        // Acquire wake lock to ensure device stays awake long enough to take picture
        acquireWakeLock()

        // Initialize imageReader for capturing photos
        setupImageReader()

        // Request camera permissions if needed, otherwise open camera
        if (checkCameraPermission()) {
            openCamera()
        } else {
            Log.e(TAG, "No camera permission")
            finish()
        }
    }

    private fun setupWindowFlags() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            } else {
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                            WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON or
                            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            }

            // Ensure we appear over lockscreen
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

            // Make activity mostly transparent
            window.setDimAmount(0f)

            // Dismiss keyguard if possible
            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                keyguardManager.requestDismissKeyguard(this, null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up window flags: ${e.message}")
        }
    }

    private fun findFrontCamera() {
        try {
            for (cameraId in cameraManager.cameraIdList) {
                val characteristics = cameraManager.getCameraCharacteristics(cameraId)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontCameraId = cameraId
                    Log.d(TAG, "Found front camera: $cameraId")
                    break
                }
            }

            if (frontCameraId == null) {
                Log.e(TAG, "No front camera found")
                Toast.makeText(this, "No front camera found", Toast.LENGTH_SHORT).show()
                finish()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error finding front camera: ${e.message}")
            finish()
        }
    }

    private fun acquireWakeLock() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                "WTMP:LockScreenCameraWakeLock"
            )
            wakeLock?.acquire(10000) // 10 seconds max
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring wake lock: ${e.message}")
        }
    }

    private fun setupImageReader() {
        try {
            imageReader = ImageReader.newInstance(1920, 1080, ImageFormat.JPEG, 2)
            imageReader.setOnImageAvailableListener({ reader ->
                try {
                    val image = reader.acquireLatestImage()
                    if (image != null) {
                        executor.execute {
                            try {
                                val buffer = image.planes[0].buffer
                                val bytes = ByteArray(buffer.remaining())
                                buffer.get(bytes)

                                photoFile?.let { file ->
                                    try {
                                        FileOutputStream(file).use { output ->
                                            output.write(bytes)
                                            Log.d(TAG, "Photo saved to ${file.absolutePath}")

                                            // Add to gallery
                                            MediaScannerConnection.scanFile(
                                                applicationContext,
                                                arrayOf(file.absolutePath),
                                                null
                                            ) { path, uri ->
                                                Log.d(TAG, "Image added to gallery: $uri")
                                            }

                                            // Save to shared preferences for tracking
                                            savePhotoInfo(file.absolutePath)

                                            runOnUiThread {
                                                Toast.makeText(
                                                    applicationContext,
                                                    "Intruder photo captured!",
                                                    Toast.LENGTH_SHORT
                                                ).show()

                                                // Only finish if we got the image
                                                captureComplete = true
                                                finishWithDelay()
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Error saving image: ${e.message}")
                                        finishWithDelay()
                                    }
                                }

                                image.close()
                            } catch (e: Exception) {
                                Log.e(TAG, "Error processing image: ${e.message}")
                                finishWithDelay()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error acquiring image: ${e.message}")
                    finishWithDelay()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up image reader: ${e.message}")
            finish()
        }
    }

    private fun savePhotoInfo(photoPath: String) {
        try {
            val prefs = applicationContext.getSharedPreferences("wtmp_photos", Context.MODE_PRIVATE)
            val timestamp = System.currentTimeMillis()
            val editor = prefs.edit()
            editor.putString("last_photo_path", photoPath)
            editor.putLong("last_photo_time", timestamp)
            editor.apply()

            // Also save in debug prefs
            val debugPrefs =
                applicationContext.getSharedPreferences("wtmp_debug", Context.MODE_PRIVATE)
            debugPrefs.edit().apply {
                putString("last_captured_path", photoPath)
                putLong("last_captured_time", timestamp)
                apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving photo info: ${e.message}")
        }
    }

    private fun openCamera() {
        try {
            if (frontCameraId == null) {
                Log.e(TAG, "No front camera ID available")
                finish()
                return
            }

            if (!cameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                throw RuntimeException("Time out waiting to lock camera opening.")
            }

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED
            ) {
                cameraOpenCloseLock.release()
                Log.e(TAG, "No camera permission")
                finish()
                return
            }

            cameraManager.openCamera(frontCameraId!!, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraOpenCloseLock.release()
                    cameraDevice = camera
                    createCaptureSession()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cameraOpenCloseLock.release()
                    camera.close()
                    cameraDevice = null
                    finish()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    cameraOpenCloseLock.release()
                    camera.close()
                    cameraDevice = null
                    Log.e(TAG, "Camera device error: $error")
                    finish()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.e(TAG, "Error opening camera: ${e.message}")
            cameraOpenCloseLock.release()
            finish()
        }
    }

    private fun createCaptureSession() {
        try {
            if (cameraDevice == null || imageReader == null) {
                Log.e(TAG, "Camera or imageReader is null")
                finish()
                return
            }

            val surface = imageReader.surface
            val captureRequestBuilder =
                cameraDevice!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            captureRequestBuilder.addTarget(surface)

            // Auto focus
            captureRequestBuilder.set(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )

            // Auto exposure
            captureRequestBuilder.set(
                CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_ON
            )

            // Auto white balance
            captureRequestBuilder.set(
                CaptureRequest.CONTROL_AWB_MODE,
                CaptureRequest.CONTROL_AWB_MODE_AUTO
            )

            cameraDevice!!.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) {
                            return
                        }

                        try {
                            // Take picture
                            session.capture(
                                captureRequestBuilder.build(),
                                object : CameraCaptureSession.CaptureCallback() {
                                    override fun onCaptureCompleted(
                                        session: CameraCaptureSession,
                                        request: CaptureRequest,
                                        result: TotalCaptureResult
                                    ) {
                                        super.onCaptureCompleted(session, request, result)
                                        Log.d(TAG, "Capture completed")

                                        // If somehow we didn't get the image after 2 seconds, finish anyway
                                        Handler(Looper.getMainLooper()).postDelayed({
                                            if (!captureComplete) {
                                                Log.d(TAG, "Capture timeout - finishing activity")
                                                finish()
                                            }
                                        }, 2000)
                                    }
                                },
                                Handler(Looper.getMainLooper())
                            )
                        } catch (e: Exception) {
                            Log.e(TAG, "Error capturing photo: ${e.message}")
                            finish()
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.e(TAG, "Failed to configure camera session")
                        finish()
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error creating capture session: ${e.message}")
            finish()
        }
    }

    private fun finishWithDelay() {
        Handler(Looper.getMainLooper()).postDelayed({
            finish()
        }, 500) // Short delay to allow Toast to show
    }

    private fun createImageFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val storageDir = applicationContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        return File.createTempFile("$PHOTO_FILENAME_PREFIX${timeStamp}_", ".jpg", storageDir)
    }

    private fun checkCameraPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            cameraDevice?.close()
            wakeLock?.release()

            val continueService = intent.getBooleanExtra(EXTRA_CONTINUE_SERVICE, false)
            if (continueService) {
                // Start or continue the monitoring service
                val serviceIntent = Intent(this, LockScreenService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in onDestroy: ${e.message}")
        }
    }
}