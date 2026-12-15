package com.heyiq.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.heyiq.HeyIqApp
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.DarkCard
import com.heyiq.ui.theme.HeyIqTheme
import com.heyiq.ui.theme.IqooYellow
import kotlinx.coroutines.launch

/**
 * Minimal CameraX capture screen for scanning receipts, notes, or schedules
 * and sending extracted text into the Hey iQ AgentOrchestrator.
 */
class CameraIntelligenceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as HeyIqApp).container

        setContent {
            HeyIqTheme {
                CameraIntelligenceScreen(
                    extractor = container.visionTextExtractor,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
private fun CameraIntelligenceScreen(
    extractor: VisionTextExtractor,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val hasCameraPermission = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    var statusText by remember { mutableStateOf("Point at a bill, handwritten note, or schedule.") }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonBlack)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Hey iQ Vision Scan",
                style = MaterialTheme.typography.titleLarge,
                color = IqooYellow
            )
            OutlinedButton(onClick = onClose) {
                Text("Close", color = Color.White)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(DarkCard),
            contentAlignment = Alignment.Center
        ) {
            if (hasCameraPermission) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            val provider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = ImageCapture.Builder().build()
                            imageCapture = capture
                            runCatching {
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    capture
                                )
                            }.onFailure { err ->
                                statusText = "Camera bind error: ${err.localizedMessage}"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )
            } else {
                Text(
                    text = "Grant Camera permission on the Dashboard to enable live scanning.",
                    color = Color.White,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.padding(14.dp)
            )
        }

        Button(
            onClick = {
                val capture = imageCapture
                if (capture == null) {
                    statusText = "Camera preview is still initializing."
                    return@Button
                }
                statusText = "Capturing frame and running ML Kit text recognition..."
                capture.takePicture(
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val bitmap = image.toBitmap()
                            image.close()
                            scope.launch {
                                val result = extractor.extractAndRoute(bitmap)
                                statusText = if (result.extractedText.isNotBlank()) {
                                    "Extracted: ${result.extractedText.take(140)}"
                                } else {
                                    "No text found in frame. Try steadier lighting."
                                }
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            statusText = "Capture failed: ${exception.localizedMessage}"
                        }
                    }
                )
            },
            enabled = hasCameraPermission,
            colors = ButtonDefaults.buttonColors(
                containerColor = IqooYellow,
                contentColor = CarbonBlack
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Scan & Route to Hey iQ")
        }
    }
}
