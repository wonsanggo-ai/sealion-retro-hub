package com.sealion.retrohub

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SealionRetroHubTheme
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zero-GMS, zero-extra-dependency QR Code Scanner powered by Android Camera2 + ZXing Core.
 * Scans BYD Sealion 7's pairing QR code (sealionhub://pair?... or http://ip:port) and
 * returns EXTRA_QR_CONTENT to PhoneControllerActivity.
 */
class QrScannerActivity : ComponentActivity() {

    private var hasCameraPermission by mutableStateOf(false)
    private var statusMessage by mutableStateOf("씨라이언 7 화면의 QR 코드를 사각형 안에 비춰주세요")

    private var textureView: TextureView? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private val hasScanned = AtomicBoolean(false)
    private var lastDecodeTimeMs = 0L

    private val qrReader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            )
        )
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            tryOpenCameraIfReady()
        } else {
            statusMessage = "카메라 권한이 거부되었습니다. 설정에서 카메라 권한을 허용해 주세요."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            SealionRetroHubTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                ) {
                    if (hasCameraPermission) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    textureView = this
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(
                                            surface: SurfaceTexture,
                                            width: Int,
                                            height: Int,
                                        ) {
                                            tryOpenCameraIfReady()
                                        }

                                        override fun onSurfaceTextureSizeChanged(
                                            surface: SurfaceTexture,
                                            width: Int,
                                            height: Int,
                                        ) = Unit

                                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                            closeCamera()
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Overlay UI
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Top bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .background(BackgroundDark.copy(alpha = 0.78f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = "씨라이언 7 QR 스캔 연결",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            Surface(
                                color = SurfaceElevated.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SurfaceBorder),
                                modifier = Modifier.clickable { finish() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "닫기",
                                        tint = ErrorCoral,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "닫기",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }

                        // Center reticle
                        Box(
                            modifier = Modifier
                                .size(250.dp)
                                .border(3.dp, FocusCyan, RoundedCornerShape(22.dp)),
                        )

                        // Bottom instructions / permission retry
                        Surface(
                            color = BackgroundDark.copy(alpha = 0.84f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = statusMessage,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                )
                                if (!hasCameraPermission) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Surface(
                                        color = PrimaryCyan,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.clickable {
                                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                    ) {
                                        Text(
                                            text = "카메라 권한 허용하기",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = BackgroundDark,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "씨라이언 7의 [무선 패드 → 수신 모드] 화면에 표시된 QR 코드를 비추면 즉시 연결됩니다.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (hasCameraPermission) {
            tryOpenCameraIfReady()
        }
    }

    override fun onPause() {
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    private fun startBackgroundThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("QrScannerCameraThread").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        runCatching { backgroundThread?.join(500) }
        backgroundThread = null
        backgroundHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun tryOpenCameraIfReady() {
        if (!hasCameraPermission || cameraDevice != null) return
        val tv = textureView ?: return
        if (!tv.isAvailable) return

        val cameraManager = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val cameraId = pickRearCameraId(cameraManager)
        if (cameraId == null) {
            statusMessage = "이 기기에서 사용 가능한 카메라를 찾을 수 없습니다."
            return
        }

        runCatching {
            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        startPreviewAndAnalysis(camera)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (cameraDevice == camera) cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (cameraDevice == camera) cameraDevice = null
                        runOnUiThread {
                            statusMessage = "카메라를 열 수 없습니다 (오류 코드 $error)."
                        }
                    }
                },
                backgroundHandler,
            )
        }.onFailure {
            statusMessage = "카메라 초기화 실패: ${it.localizedMessage}"
        }
    }

    private fun pickRearCameraId(manager: CameraManager): String? {
        val ids = runCatching { manager.cameraIdList }.getOrNull().orEmpty()
        for (id in ids) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id
            }
        }
        return ids.firstOrNull()
    }

    private fun startPreviewAndAnalysis(camera: CameraDevice) {
        val tv = textureView ?: return
        val surfaceTexture = tv.surfaceTexture ?: return
        surfaceTexture.setDefaultBufferSize(1280, 720)
        val previewSurface = Surface(surfaceTexture)

        val reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    processCameraImage(image)
                } finally {
                    image.close()
                }
            }, backgroundHandler)
        }
        imageReader = reader

        val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(previewSurface)
            addTarget(reader.surface)
            set(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            )
        }

        @Suppress("DEPRECATION")
        camera.createCaptureSession(
            listOf(previewSurface, reader.surface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null) return
                    captureSession = session
                    runCatching {
                        session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    runOnUiThread {
                        statusMessage = "카메라 프리뷰 구성에 실패했습니다."
                    }
                }
            },
            backgroundHandler,
        )
    }

    private fun processCameraImage(image: Image) {
        if (hasScanned.get()) return
        val now = System.currentTimeMillis()
        if (now - lastDecodeTimeMs < 140L) return
        lastDecodeTimeMs = now

        val yPlane = image.planes[0]
        val yBuffer = yPlane.buffer
        val width = image.width
        val height = image.height
        val rowStride = yPlane.rowStride

        val yBytes = ByteArray(width * height)
        if (rowStride == width) {
            yBuffer.get(yBytes, 0, yBytes.size)
        } else {
            val rowBuf = ByteArray(rowStride)
            for (row in 0 until height) {
                val remaining = yBuffer.remaining()
                val toRead = minOf(rowStride, remaining)
                yBuffer.get(rowBuf, 0, toRead)
                System.arraycopy(rowBuf, 0, yBytes, row * width, minOf(width, toRead))
            }
        }

        val source = PlanarYUVLuminanceSource(
            yBytes,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val decoded = runCatching { qrReader.decodeWithState(bitmap) }
            .also { qrReader.reset() }
            .getOrNull()
            ?.text
            ?.trim()

        if (!decoded.isNullOrBlank() && hasScanned.compareAndSet(false, true)) {
            runOnUiThread {
                setResult(
                    Activity.RESULT_OK,
                    Intent().putExtra(EXTRA_QR_CONTENT, decoded),
                )
                finish()
            }
        }
    }

    private fun closeCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
    }

    companion object {
        const val EXTRA_QR_CONTENT = "extra_qr_content"

        fun createIntent(context: Context): Intent =
            Intent(context, QrScannerActivity::class.java)
    }
}
