package com.arrifat.call

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var lensFacing = CameraSelector.LENS_FACING_FRONT
    private var lastSentAt = 0L

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) setCamera(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF4AA8E0))) {
                CallScreen(
                    onCameraToggle = { setCamera(it) },
                    onSwitchCamera = { switchCamera() },
                    onEndCall = { setCamera(false); CallClient.endCall() }
                )
            }
        }
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    // Camera is only on while the user turns it on. It stops when the app goes to the background.
    private fun setCamera(on: Boolean) {
        if (on) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                cameraPermission.launch(Manifest.permission.CAMERA)
                return
            }
            startCamera()
        } else {
            cameraProvider?.unbindAll()
            CallClient.localFrame.value = null
        }
        CallClient.setCamera(on)
    }

    private fun switchCamera() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        if (CallClient.localCamera.value) bindCamera()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            cameraProvider = future.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        provider.unbindAll()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(analysisExecutor) { image ->
            try {
                onFrame(image)
            } finally {
                image.close()
            }
        }
        try {
            provider.bindToLifecycle(this, CameraSelector.Builder().requireLensFacing(lensFacing).build(), analysis)
        } catch (e: IllegalArgumentException) {
            // This phone does not have the requested camera. Use the other one.
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                CameraSelector.LENS_FACING_BACK
            } else {
                CameraSelector.LENS_FACING_FRONT
            }
            provider.bindToLifecycle(this, CameraSelector.Builder().requireLensFacing(lensFacing).build(), analysis)
        }
    }

    private fun onFrame(image: ImageProxy) {
        val plane = image.planes[0]
        val raw = rgbaToBitmap(plane.buffer, plane.rowStride, plane.pixelStride, image.width, image.height)
        val frame = prepare(raw, image.imageInfo.rotationDegrees)
        CallClient.localFrame.value = frame.asImageBitmap()

        val now = SystemClock.elapsedRealtime()
        if (CallClient.inCall.value && now - lastSentAt >= 200) {
            lastSentAt = now
            val out = ByteArrayOutputStream()
            frame.compress(Bitmap.CompressFormat.JPEG, 60, out)
            CallClient.sendFrame(out.toByteArray())
        }
    }

    private fun rgbaToBitmap(buffer: ByteBuffer, rowStride: Int, pixelStride: Int, width: Int, height: Int): Bitmap {
        val padded = Bitmap.createBitmap(
            width + (rowStride - pixelStride * width) / pixelStride, height, Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(buffer)
        return if (padded.width == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
    }

    private fun prepare(bitmap: Bitmap, rotation: Int): Bitmap {
        val scale = minOf(1f, 480f / maxOf(bitmap.width, bitmap.height))
        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
            postScale(scale, scale)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}

@Composable
fun CallScreen(
    onCameraToggle: (Boolean) -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit
) {
    val connected by CallClient.connected.collectAsState()
    val status by CallClient.status.collectAsState()
    val peerHere by CallClient.peerHere.collectAsState()
    val incoming by CallClient.incomingCall.collectAsState()
    val outgoing by CallClient.outgoingCall.collectAsState()
    val inCall by CallClient.inCall.collectAsState()
    val peerCamera by CallClient.peerCamera.collectAsState()
    val localCamera by CallClient.localCamera.collectAsState()
    val localFrame by CallClient.localFrame.collectAsState()
    val remoteFrame by CallClient.remoteFrame.collectAsState()
    var room by rememberSaveable { mutableStateOf("") }

    // If the call ends for any reason, turn the camera off.
    LaunchedEffect(inCall) {
        if (!inCall && localCamera) onCameraToggle(false)
    }

    if (incoming) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Incoming call") },
            text = { Text("The other person wants to start a video call with you.") },
            confirmButton = { Button(onClick = { CallClient.acceptCall() }) { Text("Accept") } },
            dismissButton = { OutlinedButton(onClick = { CallClient.declineCall() }) { Text("Decline") } }
        )
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Call", style = MaterialTheme.typography.headlineMedium)
        Text(status)

        if (!connected) {
            OutlinedTextField(
                value = room,
                onValueChange = { room = it.trim() },
                label = { Text("Room code (at least 8 characters)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { CallClient.connect(room) },
                enabled = room.length >= 8,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Connect") }
        } else if (!inCall) {
            Button(
                onClick = { CallClient.requestCall() },
                enabled = peerHere && !outgoing,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (outgoing) "Calling…" else "Call") }
            TextButton(onClick = { onCameraToggle(false); CallClient.disconnect() }) {
                Text("Leave room")
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(
                    label = "Other person",
                    frame = remoteFrame,
                    badge = if (peerCamera) "Camera on" else "Camera off",
                    modifier = Modifier.weight(1f)
                )
                Panel(
                    label = "You",
                    frame = localFrame,
                    badge = if (localCamera) "Camera on" else "Camera off",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onCameraToggle(!localCamera) }) {
                    Text(if (localCamera) "Camera off" else "Camera on")
                }
                OutlinedButton(onClick = onSwitchCamera, enabled = localCamera) {
                    Text("Front / back")
                }
                OutlinedButton(onClick = onEndCall) { Text("End call") }
            }
        }
    }
}

@Composable
private fun Panel(label: String, frame: ImageBitmap?, badge: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(220.dp).background(Color(0xFFE8F6FD)),
            contentAlignment = Alignment.Center
        ) {
            if (frame != null) {
                Image(
                    bitmap = frame,
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(badge, color = Color(0xFF1F3A52))
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
