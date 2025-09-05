package com.example.wtmpapp

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.graphics.BitmapFactory
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.wtmpapp.admin.WTMPDeviceAdminReceiver
import com.example.wtmpapp.service.LockScreenService
import com.example.wtmpapp.ui.theme.WTMPAPPTheme
import android.Manifest
import androidx.core.content.ContextCompat
import android.os.Build
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var componentName: ComponentName
    private val TAG = "MainActivity"

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startMonitoringService()
        } else {
            Toast.makeText(
                this,
                "Camera permission is required to detect intruders",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize device admin components
        devicePolicyManager = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        componentName = ComponentName(this, WTMPDeviceAdminReceiver::class.java)

        enableEdgeToEdge()
        setContent {
            WTMPAPPTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WTMPApp(
                        modifier = Modifier.padding(innerPadding),
                        isAdminActive = devicePolicyManager.isAdminActive(componentName),
                        onActivateAdmin = { activateDeviceAdmin() },
                        onStartService = { startLockScreenService() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh UI to reflect current admin status
        val isAdminActive = devicePolicyManager.isAdminActive(componentName)
        setContent {
            WTMPAPPTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WTMPApp(
                        modifier = Modifier.padding(innerPadding),
                        isAdminActive = isAdminActive,
                        onActivateAdmin = { activateDeviceAdmin() },
                        onStartService = { startLockScreenService() }
                    )
                }
            }
        }

        // Check if there were any failed attempts while the app was closed
        checkDebugInfo()

        // Check if we need to start the service automatically
        if (isAdminActive) {
            // Optional: Auto-start service when admin is enabled
            // startLockScreenService()
        }
    }

    private fun activateDeviceAdmin() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName)
        intent.putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "Enable to monitor unauthorized unlock attempts"
        )
        Log.d(TAG, "Requesting device admin activation")
        startActivity(intent)
    }

    private fun startLockScreenService() {
        if (devicePolicyManager.isAdminActive(componentName)) {
            Log.d(TAG, "Device admin is active, proceeding with service start")
            // Check for camera permission before starting service
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                startMonitoringService()
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        } else {
            Log.e(TAG, "Device admin is NOT active, cannot start service")
            Toast.makeText(this, "Please enable device admin first", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startMonitoringService() {
        try {
            val serviceIntent = Intent(this, LockScreenService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            Toast.makeText(this, "Monitoring service started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to start service: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkDebugInfo() {
        try {
            val prefs = getSharedPreferences("wtmp_debug", Context.MODE_PRIVATE)
            val lastFailedAttempt = prefs.getLong("last_failed_attempt", 0)
            val failCount = prefs.getInt("fail_count", 0)

            if (lastFailedAttempt > 0) {
                val date = Date(lastFailedAttempt)
                val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                val dateStr = dateFormat.format(date)

                Log.d(TAG, "Last failed attempt: $dateStr, count: $failCount")

                // Show toast if recent (within last 60 seconds)
                if (System.currentTimeMillis() - lastFailedAttempt < 60000) {
                    Toast.makeText(
                        this,
                        "Recent intrusion detected at $dateStr!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking debug info: ${e.message}")
        }
    }

    internal fun getIntruderPhotos(): List<File> {
        val storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        val files = mutableListOf<File>()

        // Get any photos from the storage directory
        storageDir?.listFiles { file ->
            file.name.startsWith("WTMP_")
        }?.let { foundFiles ->
            files.addAll(foundFiles)
        }

        // Check for recently captured photos in shared preferences
        val prefs = getSharedPreferences("wtmp_photos", Context.MODE_PRIVATE)
        val lastPhotoPath = prefs.getString("last_photo_path", null)
        if (lastPhotoPath != null) {
            val lastPhotoFile = File(lastPhotoPath)
            if (lastPhotoFile.exists() && !files.contains(lastPhotoFile)) {
                files.add(lastPhotoFile)
            }
        }

        // Also check debug prefs for any additional photo paths
        val debugPrefs = getSharedPreferences("wtmp_debug", Context.MODE_PRIVATE)
        val debugPhotoPath = debugPrefs.getString("last_captured_path", null)
        if (debugPhotoPath != null && debugPhotoPath != lastPhotoPath) {
            val debugPhotoFile = File(debugPhotoPath)
            if (debugPhotoFile.exists() && !files.contains(debugPhotoFile)) {
                files.add(debugPhotoFile)
            }
        }

        // Sort by most recent first
        return files.sortedByDescending { it.lastModified() }
    }

}

@Composable
fun WTMPApp(
    modifier: Modifier = Modifier,
    isAdminActive: Boolean = false,
    onActivateAdmin: () -> Unit = {},
    onStartService: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedTabIndex by remember { mutableStateOf(0) }
    val tabTitles = listOf("Protection", "Intruders")

    // Get list of captured photos from external storage directory
    val activity = context as? MainActivity
    val capturedPhotos = remember { mutableStateOf(listOf<File>()) }

    // Refresh photo list when tab changes
    LaunchedEffect(selectedTabIndex) {
        if (selectedTabIndex == 1 && activity != null) {
            capturedPhotos.value = activity.getIntruderPhotos()
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = selectedTabIndex) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(text = title) }
                    )
                }
            }

            when (selectedTabIndex) {
                0 -> ProtectionTab(
                    isAdminActive = isAdminActive,
                    onActivateAdmin = onActivateAdmin,
                    onStartService = onStartService
                )

                1 -> IntrudersTab(photos = capturedPhotos.value)
            }
        }
    }
}

@Composable
fun ProtectionTab(
    isAdminActive: Boolean,
    onActivateAdmin: () -> Unit,
    onStartService: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Who Touched My Phone",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(16.dp)
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Catch intruders who try to access your phone",
            style = MaterialTheme.typography.bodyLarge
        )

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = {
                if (!isAdminActive) {
                    onActivateAdmin()
                } else {
                    onStartService()
                }
            },
            modifier = Modifier.fillMaxWidth(0.8f)
        ) {
            Text(
                text = if (!isAdminActive) "Enable Device Admin" else "Start Protection"
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = if (isAdminActive) "Protection Status: Ready" else "Protection Status: Not Activated",
            color = if (isAdminActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
    }
}

@Composable
fun IntrudersTab(photos: List<File>) {
    val context = LocalContext.current
    val activity = context as? MainActivity
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableStateOf(0) }

    // Update photos list when refreshTrigger changes
    val currentPhotos = remember(refreshTrigger) {
        activity?.getIntruderPhotos() ?: photos
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (currentPhotos.isEmpty()) {
                Spacer(modifier = Modifier.height(32.dp))
                Text(
                    text = "No intruders detected yet",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                Text(
                    text = "${currentPhotos.size} Intrusion Attempts Detected",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp)
                )

                LazyColumn {
                    items(currentPhotos) { photoFile ->
                        IntruderPhotoCard(
                            photoFile = photoFile,
                            onDelete = {
                                deletePhoto(photoFile)
                                refreshTrigger++
                            }
                        )
                    }
                }
            }
        }

        // Delete All FAB
        if (currentPhotos.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showDeleteAllDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete All Photos"
                )
            }
        }
    }

    // Delete All Confirmation Dialog
    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("Delete All Photos") },
            text = { Text("Are you sure you want to delete all ${currentPhotos.size} intruder photos? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteAllPhotos(currentPhotos)
                        showDeleteAllDialog = false
                        refreshTrigger++
                    }
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun IntruderPhotoCard(
    photoFile: File,
    onDelete: () -> Unit = {}
) {
    val bitmap = remember {
        try {
            BitmapFactory.decodeFile(photoFile.absolutePath)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

    var showZoomedImage by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    // Parse timestamp from filename or use file last modified time
    val timestampText = remember(photoFile) {
        try {
            // Try to extract timestamp from filename first (format: WTMP_yyyyMMdd_HHmmss)
            val fileNamePart = photoFile.nameWithoutExtension.substringAfter("WTMP_")
            if (fileNamePart.length >= 15) { // yyyyMMdd_HHmmss format
                val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                val date = dateFormat.parse(fileNamePart)
                val displayFormat =
                    SimpleDateFormat("MMM dd, yyyy 'at' hh:mm:ss a", Locale.getDefault())
                date?.let { displayFormat.format(it) }
            } else {
                // Fallback to file modified time
                val displayFormat =
                    SimpleDateFormat("MMM dd, yyyy 'at' hh:mm:ss a", Locale.getDefault())
                displayFormat.format(Date(photoFile.lastModified()))
            }
        } catch (e: Exception) {
            // Final fallback
            val displayFormat =
                SimpleDateFormat("MMM dd, yyyy 'at' hh:mm:ss a", Locale.getDefault())
            displayFormat.format(Date(photoFile.lastModified()))
        }
    }

    // Main card container
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        // Header section - separate from image
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Intrusion Detected",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = timestampText ?: "Unknown time",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                IconButton(onClick = { showDeleteDialog = true }) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete Photo",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Image section
        bitmap?.let {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
            ) {
                    Image(
                    bitmap = it,
                    contentDescription = "Intruder photo",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .graphicsLayer {
                            rotationZ = -90f
                        }
                        .clickable {
                            showZoomedImage = true
                        },
                    contentScale = ContentScale.Crop
                )
            }

            // Text below the image card
            Text(
                text = "Tap image to see in Large",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                textAlign = TextAlign.Center
            )
        } ?: Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Image not available",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Show zoomable image dialog
    if (showZoomedImage && bitmap != null) {
        ZoomableImageDialog(
            bitmap = bitmap,
            onDismiss = { showZoomedImage = false }
        )
    }

    // Delete confirmation dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Photo") },
            text = { Text("Are you sure you want to delete this intruder photo? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun ZoomableImageDialog(
    bitmap: androidx.compose.ui.graphics.ImageBitmap,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
        scale = (scale * zoomChange).coerceIn(0.5f, 5f)
        offset = offset + offsetChange
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
        ) {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                // Close button
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                // Zoomable image
                Image(
                    bitmap = bitmap,
                    contentDescription = "Zoomable intruder photo",
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                            rotationZ = -90f
                        )
                        .transformable(state = state)
                        .clickable {
                            // Reset zoom on double tap
                            if (scale > 1.1f) {
                                scale = 1f
                                offset = Offset.Zero
                            }
                        },
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

// Helper functions for deleting photos
private fun deletePhoto(photoFile: File): Boolean {
    return try {
        if (photoFile.exists()) {
            photoFile.delete()
        } else {
            false
        }
    } catch (e: Exception) {
        Log.e("PhotoDelete", "Error deleting photo: ${e.message}")
        false
    }
}

private fun deleteAllPhotos(photos: List<File>): Int {
    var deletedCount = 0
    photos.forEach { photo ->
        if (deletePhoto(photo)) {
            deletedCount++
        }
    }
    Log.d("PhotoDelete", "Deleted $deletedCount out of ${photos.size} photos")
    return deletedCount
}

@Preview(showBackground = true)
@Composable
fun WTMPAppPreview() {
    WTMPAPPTheme {
        WTMPApp()
    }
}