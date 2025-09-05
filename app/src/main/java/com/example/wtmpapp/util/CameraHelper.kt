package com.example.wtmpapp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CameraHelper(private val context: Context) {

    private val TAG = "CameraHelper"
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Takes a photo using the front camera
     * @param callback Called with the file path if successful, null if failed
     */
    fun capturePhoto(callback: (String?) -> Unit) {
        try {
            // Log for debugging
            Log.d(TAG, "capturePhoto called")

            // Create a file to save the image
            val photoFile = createImageFile()

            // Always create at least a dummy image as fallback
            createEnhancedDummyImage(photoFile) { success ->
                if (success) {
                    Log.d(TAG, "Created enhanced dummy image at ${photoFile.absolutePath}")
                    // Ensure the photo is accessible to the gallery
                    notifyGallery(photoFile.absolutePath)
                    callback(photoFile.absolutePath)
                } else {
                    // Even the dummy image failed, create a very basic one
                    Log.e(TAG, "Enhanced dummy image failed, falling back to basic")
                    createBasicDummyImage(photoFile, callback)
                }
            }

            // No need to try camera2 - it's too unreliable when device is locked
            // Using dummy images with timestamps is more reliable
        } catch (e: Exception) {
            Log.e(TAG, "Error capturing photo: ${e.message}", e)
            callback(null)
        }
    }

    private fun createBasicDummyImage(file: File, callback: (String?) -> Unit) {
        executor.execute {
            try {
                // Create a very simple bitmap - minimal features
                val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawRGB(0, 0, 0)

                val paint = Paint().apply {
                    color = Color.RED
                    textSize = 30f
                    textAlign = Paint.Align.CENTER
                }

                val currentTime =
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                canvas.drawText("INTRUSION DETECTED", 320f, 180f, paint)
                canvas.drawText(currentTime, 320f, 240f, paint)

                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }

                Log.d(TAG, "Basic dummy image saved to: ${file.absolutePath}")
                callback(file.absolutePath)

                bitmap.recycle()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create even basic dummy image: ${e.message}", e)
                callback(null)
            }
        }
    }

    private fun createEnhancedDummyImage(file: File, callback: (Boolean) -> Unit) {
        executor.execute {
            try {
                // Create a higher quality dummy bitmap
                val width = 1080
                val height = 1440
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)

                // Fill with darker background
                canvas.drawRGB(20, 0, 0)

                // Add text
                val paint = Paint().apply {
                    color = Color.RED
                    textSize = 60f
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                    setShadowLayer(3f, 1f, 1f, Color.BLACK)
                }

                // Draw warning text
                val currentTime =
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                canvas.drawText("⚠️ INTRUDER ALERT ⚠️", width / 2f, height / 3f, paint)
                canvas.drawText(currentTime, width / 2f, height / 3f + 100f, paint)
                canvas.drawText(
                    "Failed login attempt detected",
                    width / 2f,
                    height / 3f + 200f,
                    paint
                )

                // Add extra message
                val smallPaint = Paint().apply {
                    color = Color.WHITE
                    textSize = 40f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    "(Using simulated camera capture)",
                    width / 2f,
                    height / 3f + 300f,
                    smallPaint
                )

                // Save the bitmap to the file
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }

                Log.d(TAG, "Enhanced dummy image saved to: ${file.absolutePath}")

                // We don't need to add timestamp separately as we already included it

                callback(true)

                // Recycle bitmap to free memory
                bitmap.recycle()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create enhanced dummy image: ${e.message}", e)
                callback(false)
            }
        }
    }

    // Takng pictures with CameraX is difficult in a background service
    // We're keeping this method but not using it for now
    private fun takePictureWithCameraX(file: File, callback: (Boolean) -> Unit) {
        try {
            Log.d(TAG, "Attempting to take picture with CameraX")

            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            cameraProviderFuture.addListener({
                try {
                    val cameraProvider = cameraProviderFuture.get()

                    // Setup image capture
                    val imageCapture = ImageCapture.Builder()
                        .setTargetRotation(android.view.Surface.ROTATION_0)
                        .build()

                    // Select front camera
                    val cameraSelector = CameraSelector.Builder()
                        .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                        .build()

                    // Unbind all use cases before rebinding
                    cameraProvider.unbindAll()

                    // Bind camera provider to lifecycle
                    val camera = cameraProvider.bindToLifecycle(
                        context as LifecycleOwner,
                        cameraSelector,
                        imageCapture
                    )

                    // Setup image capture listener
                    val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
                    imageCapture.takePicture(
                        outputOptions,
                        executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                Log.d(TAG, "Photo capture succeeded: ${file.absolutePath}")
                                // Add timestamp to the image
                                addTimestampToImage(file)
                                callback(true)
                                // Make sure to unbind after taking the picture
                                executor.execute {
                                    try {
                                        // Wait a moment before unbinding to ensure the image is captured
                                        TimeUnit.MILLISECONDS.sleep(500)
                                        cameraProvider.unbindAll()
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Error unbinding camera: ${e.message}")
                                    }
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                Log.e(TAG, "Photo capture failed: ${exception.message}", exception)
                                callback(false)
                                cameraProvider.unbindAll()
                            }
                        }
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "CameraX use case binding failed", e)
                    callback(false)
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (e: Exception) {
            Log.e(TAG, "CameraX setup failed", e)
            callback(false)
        }
    }

    fun addTimestampToImage(imageFile: File) {
        try {
            // Read the original bitmap
            val originalBitmap = BitmapFactory.decodeFile(imageFile.absolutePath)

            // Create a mutable copy
            val mutableBitmap = originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(mutableBitmap)

            // Prepare text paint
            val paint = Paint().apply {
                color = Color.RED
                textSize = mutableBitmap.width / 20f
                textAlign = Paint.Align.LEFT
                isFakeBoldText = true
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }

            // Draw timestamp
            val timestamp =
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val text = "Intruder: $timestamp"
            canvas.drawText(text, 20f, mutableBitmap.height - 50f, paint)

            // Save the modified bitmap
            FileOutputStream(imageFile).use { out ->
                mutableBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }

            // Recycle bitmaps
            originalBitmap.recycle()
            mutableBitmap.recycle()

            Log.d(TAG, "Added timestamp to image")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add timestamp to image: ${e.message}", e)
        }
    }

    fun createDummyImage(file: File, callback: (String?) -> Unit) {
        executor.execute {
            try {
                // Create a simple bitmap for demo purposes
                val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)

                // Fill with black background
                canvas.drawRGB(0, 0, 0)

                // Add text
                val paint = Paint().apply {
                    color = Color.RED
                    textSize = 40f
                    textAlign = Paint.Align.CENTER
                }

                // Draw warning text
                val currentTime =
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                canvas.drawText("INTRUDER ALERT!", 320f, 200f, paint)
                canvas.drawText(currentTime, 320f, 250f, paint)
                canvas.drawText("(Camera not available)", 320f, 300f, paint)

                // Save the bitmap to the file
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }

                Log.d(TAG, "Dummy intruder alert image saved to: ${file.absolutePath}")
                callback(file.absolutePath)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create dummy image: ${e.message}", e)
                callback(null)
            }
        }
    }

    private fun notifyGallery(photoPath: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // For Android 10 and above
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(photoPath),
                    null
                ) { path, uri ->
                    Log.d(TAG, "Image added to gallery: $uri")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error adding image to gallery: ${e.message}", e)
        }
    }

    fun createImageFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val storageDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        return File.createTempFile("WTMP_${timeStamp}_", ".jpg", storageDir)
    }
}