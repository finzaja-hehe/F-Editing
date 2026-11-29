@file:OptIn(UnstableApi::class, ExperimentalMaterial3Api::class)

package com.example.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@Composable
fun App() {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf("Foto", "Video").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        if (tab == 0) PhotoEditor() else VideoEditor()
    }
}

@Composable
fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

// ---------------- FOTO ----------------

fun buildMatrix(b: Float, c: Float, s: Float, preset: Int): FloatArray {
    val m = android.graphics.ColorMatrix()
    m.setSaturation(s)
    val t = (1f - c) * 128f + b * 255f
    m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, t,
        0f, c, 0f, 0f, t,
        0f, 0f, c, 0f, t,
        0f, 0f, 0f, 1f, 0f)))
    when (preset) {
        1 -> m.postConcat(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        2 -> m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
        3 -> m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f)))
    }
    return m.array
}

fun loadBitmap(ctx: Context, uri: Uri): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    var s = 1
    while (maxOf(o.outWidth, o.outHeight) / s > 2048) s *= 2
    val o2 = BitmapFactory.Options().apply { inSampleSize = s }
    return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
}

fun renderBitmap(src: Bitmap, m: FloatArray, rot: Int): Bitmap {
    val mx = Matrix().apply { postRotate(rot.toFloat()) }
    val r = Bitmap.createBitmap(src, 0, 0, src.width, src.height, mx, true)
    val out = Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(r, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
    return out
}

fun saveBitmap(ctx: Context, b: Bitmap): Boolean = try {
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "EDIT_${System.currentTimeMillis()}.jpg")
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Editor")
    }
    val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
    ctx.contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    true
} catch (e: Exception) { false }

@Composable
fun PhotoEditor() {
    val ctx = LocalContext.current
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var bright by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var sat by remember { mutableFloatStateOf(1f) }
    var rot by remember { mutableIntStateOf(0) }
    var preset by remember { mutableIntStateOf(0) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { u ->
        if (u != null) {
            bmp = loadBitmap(ctx, u)
            bright = 0f; contrast = 1f; sat = 1f; rot = 0; preset = 0
        }
    }
    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
        Button(onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text("Pilih Foto") }
        bmp?.let { b ->
            val m = buildMatrix(bright, contrast, sat, preset)
            Spacer(Modifier.height(8.dp))
            Image(
                bitmap = b.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxWidth().height(320.dp).rotate(rot.toFloat()),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.colorMatrix(ColorMatrix(m))
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Asli", "Hitam Putih", "Sepia", "Negatif").forEachIndexed { i, t ->
                    FilterChip(selected = preset == i, onClick = { preset = i }, label = { Text(t) })
                }
            }
            Adjust("Kecerahan", bright, -0.5f..0.5f) { bright = it }
            Adjust("Kontras", contrast, 0.5f..1.5f) { contrast = it }
            Adjust("Saturasi", sat, 0f..2f) { sat = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { rot = (rot + 90) % 360 }) { Text("Putar 90°") }
                Button(onClick = {
                    val ok = saveBitmap(ctx, renderBitmap(b, m, rot))
                    Toast.makeText(ctx, if (ok) "Tersimpan di Pictures/Editor" else "Gagal menyimpan", Toast.LENGTH_SHORT).show()
                }) { Text("Simpan") }
            }
        }
    }
}

// ---------------- VIDEO ----------------

fun videoDuration(ctx: Context, uri: Uri): Long {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
    } catch (e: Exception) { 0L } finally { r.release() }
}

fun fmt(ms: Float): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

fun saveVideo(ctx: Context, f: File): Boolean = try {
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "EDIT_${System.currentTimeMillis()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Editor")
    }
    val u = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
    ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
    f.delete()
    true
} catch (e: Exception) { false }

fun exportVideo(
    ctx: Context, uri: Uri, startMs: Long, endMs: Long,
    bright: Float, contrast: Float, gray: Boolean, mute: Boolean, rot: Int,
    done: (Boolean) -> Unit
) {
    val main = Handler(Looper.getMainLooper())
    val effects = mutableListOf<Effect>()
    if (rot != 0) effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(rot.toFloat()).build()
    if (bright != 0f) effects += Brightness(bright)
    if (contrast != 0f) effects += Contrast(contrast)
    if (gray) effects += RgbFilter.createGrayscaleFilter()
    val clip = MediaItem.ClippingConfiguration.Builder()
        .setStartPositionMs(startMs).setEndPositionMs(endMs).build()
    val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
    val edited = EditedMediaItem.Builder(item)
        .setRemoveAudio(mute)
        .setEffects(Effects(emptyList(), effects))
        .build()
    val out = File(ctx.cacheDir, "out_${System.currentTimeMillis()}.mp4")
    val t = Transformer.Builder(ctx)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                Thread { val ok = saveVideo(ctx, out); main.post { done(ok) } }.start()
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                main.post { done(false) }
            }
        }).build()
    t.start(edited, out.absolutePath)
}

@Composable
fun VideoEditor() {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var dur by remember { mutableLongStateOf(0L) }
    var range by remember { mutableStateOf(0f..1f) }
    var bright by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(0f) }
    var gray by remember { mutableStateOf(false) }
    var mute by remember { mutableStateOf(false) }
    var rot by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val exo = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) { onDispose { exo.release() } }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { u ->
        if (u != null) {
            uri = u
            dur = videoDuration(ctx, u)
            range = 0f..1f
            bright = 0f; contrast = 0f; gray = false; mute = false; rot = 0
            exo.setMediaItem(MediaItem.fromUri(u))
            exo.prepare()
        }
    }
    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
        Button(onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }) { Text("Pilih Video") }
        if (uri != null) {
            Spacer(Modifier.height(8.dp))
            AndroidView(
                factory = { PlayerView(it).apply { player = exo } },
                modifier = Modifier.fillMaxWidth().height(240.dp)
            )
            Text(
                "Potong: ${fmt(range.start * dur)} – ${fmt(range.endInclusive * dur)}",
                style = MaterialTheme.typography.labelLarge
            )
            RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..1f)
            Adjust("Kecerahan", bright, -0.5f..0.5f) { bright = it }
            Adjust("Kontras", contrast, -0.5f..0.5f) { contrast = it }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = gray, onClick = { gray = !gray }, label = { Text("Hitam Putih") })
                FilterChip(selected = mute, onClick = { mute = !mute }, label = { Text("Bisukan") })
                OutlinedButton(onClick = { rot = (rot + 90) % 360 }) { Text("Putar ${rot}°") }
            }
            Spacer(Modifier.height(8.dp))
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Memproses video…")
            } else {
                Button(
                    enabled = range.endInclusive - range.start > 0.01f,
                    onClick = {
                        busy = true
                        exportVideo(
                            ctx, uri!!, (range.start * dur).toLong(), (range.endInclusive * dur).toLong(),
                            bright, contrast, gray, mute, rot
                        ) { ok ->
                            busy = false
                            Toast.makeText(ctx, if (ok) "Tersimpan di Movies/Editor" else "Gagal mengekspor", Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text("Ekspor Video") }
            }
        }
    }
}
