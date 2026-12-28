package dev.bandnav.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.bandnav.core.Invites
import kotlinx.coroutines.CancellationException
import java.util.concurrent.Executors

/** Reads an invitation from the screen of a friend. It needs no internet, and no picture is kept. */
@Composable
fun ScanScreen(close: () -> Unit, found: (String) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun may() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(if (may()) true else null) }
    LifecycleResumeEffect(Unit) { if (may()) allowed = true; onPauseOrDispose {} }
    var wrong by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (allowed == null) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().background(hues.ground), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("Join a hike") { SoftIcon(Icons.close, "Close", action = close) }
        Column(Modifier.weight(1f).padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            if (allowed == true && !broken) {
                Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Color.Black)) {
                    CameraView({ broken = true }) { text -> if (Invites.read(text) != null) found(text) else wrong = true }
                    Box(Modifier.fillMaxSize().padding(36.dp).border(3.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(20.dp)))
                }
                Text("Scan the code on your friend's phone", style = Type.strong, textAlign = TextAlign.Center)
                if (wrong) Note(Icons.warning, "This is not an invitation of BandNav", hues.alert, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (allowed == false) {
                Note(Icons.warning, "BandNav may not use the camera", hues.alert)
                QuietButton("Allow", Icons.scan, Modifier.fillMaxWidth()) {
                    // After the second refusal Android does not ask any more.
                    if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) != false) ask.launch(Manifest.permission.CAMERA)
                    else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }
            }
            if (broken) Note(Icons.warning, "The camera does not open", hues.alert)
            if (allowed == false || broken) Text("Your friend can send the invitation as a link instead.", color = hues.muted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CameraView(failed: () -> Unit, read: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val told by rememberUpdatedState(read)
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val worker = remember { Executors.newSingleThreadExecutor() }
    var used by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { used?.unbindAll(); worker.shutdown() } }
    LaunchedEffect(owner) {
        try {
            val cameras = ProcessCameraProvider.awaitInstance(context)
            val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
            // A code with the whole route has many small dots.
            val sharp = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            val look = ImageAnalysis.Builder().setResolutionSelector(sharp).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            look.setAnalyzer(worker) { picture -> picture.use { p -> code(p)?.let { text -> view.post { told(text) } } } }
            cameras.unbindAll()
            cameras.bindToLifecycle(owner, if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA, preview, look)
            used = cameras
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // each maker has other ones
            Log.w("BandNav", "camera: ${e.javaClass.simpleName}")
            failed()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

private fun code(p: ImageProxy): String? {
    val light = p.planes[0]
    val bytes = ByteArray(light.buffer.remaining()).also { light.buffer.get(it) }
    return readCode(bytes, light.rowStride, p.width, p.height)
}

/** The text of a code in a picture, given as the light of each dot. row: bytes from one line to the next. The last line can be shorter. */
internal fun readCode(light: ByteArray, row: Int, w: Int, h: Int): String? = try {
    val whole = if (light.size >= row * h) light else light.copyOf(row * h)
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(whole, row, h, 0, 0, w, h, false))), mapOf(DecodeHintType.TRY_HARDER to true)).text
} catch (e: ReaderException) {
    null
}
