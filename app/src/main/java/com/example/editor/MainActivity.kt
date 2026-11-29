@file:OptIn(UnstableApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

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
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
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
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.common.collect.ImmutableList
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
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
            listOf("Foto", "Video", "Gabung").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> PhotoEditor()
            1 -> VideoEditor()
            else -> MergeEditor()
        }
    }
}

@Composable
fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

@Composable
fun Section(title: String) {
    Spacer(Modifier.height(10.dp))
    Text(title, style = MaterialTheme.typography.titleSmall)
}

@Composable
fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, t ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = { Text(t) })
        }
    }
}

val bgNames = listOf("Transparan", "Putih", "Hitam", "Hijau", "Biru")
val bgColors = intArrayOf(0, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF00B140.toInt(), 0xFF1E88E5.toInt())
val textNames = listOf("Putih", "Kuning", "Merah")
val textColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFEB3B.toInt(), 0xFFF44336.toInt())
val posNames = listOf("Atas", "Tengah", "Bawah")

// ---------------- FOTO ----------------

val presetNames = listOf("Asli", "Hitam Putih", "Sepia", "Negatif", "Hangat", "Dingin", "Vintage", "Dramatis", "Pudar")
val emojis = listOf("😀", "😍", "😎", "🔥", "⭐", "❤️", "👍", "🎉")

fun presetMatrix(i: Int): FloatArray? = when (i) {
    1 -> android.graphics.ColorMatrix().apply { setSaturation(0f) }.array
    2 -> floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    3 -> floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)
    4 -> floatArrayOf(1.1f, 0f, 0f, 0f, 8f, 0f, 1f, 0f, 0f, 0f,
        0f, 0f, 0.88f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    5 -> floatArrayOf(0.9f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1.12f, 0f, 8f, 0f, 0f, 0f, 1f, 0f)
    6 -> floatArrayOf(0.9f, 0.15f, 0.05f, 0f, 15f, 0.1f, 0.8f, 0.1f, 0f, 10f,
        0.05f, 0.1f, 0.65f, 0f, 10f, 0f, 0f, 0f, 1f, 0f)
    7 -> floatArrayOf(1.4f, 0f, 0f, 0f, -51f, 0f, 1.4f, 0f, 0f, -51f,
        0f, 0f, 1.4f, 0f, -51f, 0f, 0f, 0f, 1f, 0f)
    8 -> floatArrayOf(0.8f, 0f, 0f, 0f, 40f, 0f, 0.8f, 0f, 0f, 40f,
        0f, 0f, 0.8f, 0f, 40f, 0f, 0f, 0f, 1f, 0f)
    else -> null
}

fun buildMatrix(b: Float, c: Float, s: Float, preset: Int): FloatArray {
    val m = android.graphics.ColorMatrix()
    m.setSaturation(s)
    val t = (1f - c) * 128f + b * 255f
    m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, t,
        0f, c, 0f, 0f, t,
        0f, 0f, c, 0f, t,
        0f, 0f, 0f, 1f, 0f)))
    presetMatrix(preset)?.let { m.postConcat(android.graphics.ColorMatrix(it)) }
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

fun renderBitmap(src: Bitmap, m: FloatArray, rot: Int, bgColor: Int): Bitmap {
    val mx = Matrix().apply { postRotate(rot.toFloat()) }
    val r = Bitmap.createBitmap(src, 0, 0, src.width, src.height, mx, true)
    val out = Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888)
    val cv = Canvas(out)
    if (bgColor != 0) cv.drawColor(bgColor)
    cv.drawBitmap(r, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
    return out
}

fun cropRatio(b: Bitmap, rw: Int, rh: Int): Bitmap {
    val target = rw.toFloat() / rh
    val cur = b.width.toFloat() / b.height
    val nw: Int
    val nh: Int
    if (cur > target) { nh = b.height; nw = (nh * target).toInt() }
    else { nw = b.width; nh = (nw / target).toInt() }
    return Bitmap.createBitmap(b, (b.width - nw) / 2, (b.height - nh) / 2, nw, nh)
}

fun flipH(b: Bitmap): Bitmap =
    Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { preScale(-1f, 1f) }, true)

fun drawText(b: Bitmap, text: String, pos: Int, color: Int, pct: Float): Bitmap {
    val out = b.copy(Bitmap.Config.ARGB_8888, true)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = out.width * pct / 100f
        this.color = color
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt())
    }
    val y = when (pos) {
        0 -> p.textSize * 1.3f
        1 -> out.height / 2f + p.textSize / 3f
        else -> out.height - p.textSize * 0.7f
    }
    Canvas(out).drawText(text, out.width / 2f, y, p)
    return out
}

fun removeBg(src: Bitmap, onDone: (Bitmap?) -> Unit) {
    val seg = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
    )
    seg.process(InputImage.fromBitmap(src, 0))
        .addOnSuccessListener { mask ->
            try {
                val w = src.width
                val h = src.height
                val buf = mask.buffer
                buf.rewind()
                val px = IntArray(w * h)
                src.getPixels(px, 0, w, 0, 0, w, h)
                for (i in px.indices) {
                    val conf = buf.float
                    val a = (((conf - 0.3f) / 0.4f).coerceIn(0f, 1f) * 255).toInt()
                    px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
                }
                onDone(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888))
            } catch (e: Exception) { onDone(null) }
            seg.close()
        }
        .addOnFailureListener { onDone(null); seg.close() }
}

fun saveBitmap(ctx: Context, b: Bitmap, png: Boolean): Boolean = try {
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "EDIT_${System.currentTimeMillis()}." + if (png) "png" else "jpg")
        put(MediaStore.MediaColumns.MIME_TYPE, if (png) "image/png" else "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Editor")
    }
    val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
    val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
    ctx.contentResolver.openOutputStream(u)!!.use { b.compress(fmt, 95, it) }
    true
} catch (e: Exception) { false }

@Composable
fun PhotoEditor() {
    val ctx = LocalContext.current
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var bright by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var sat by remember { mutableFloatStateOf(1f) }
    var rot by remember { mutableIntStateOf(0) }
    var preset by remember { mutableIntStateOf(0) }
    var bg by remember { mutableIntStateOf(0) }
    var hasAlpha by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var textPos by remember { mutableIntStateOf(2) }
    var textColor by remember { mutableIntStateOf(0) }
    var textSize by remember { mutableFloatStateOf(10f) }

    fun reset() {
        bmp = original
        bright = 0f; contrast = 1f; sat = 1f; rot = 0; preset = 0
        bg = 0; hasAlpha = false
    }

    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { u ->
        if (u != null) { original = loadBitmap(ctx, u); reset() }
    }

    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
        Button(onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text("Pilih Foto") }
        bmp?.let { b ->
            val m = buildMatrix(bright, contrast, sat, preset)
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().height(320.dp)
                    .background(if (bg != 0) Color(bgColors[bg]) else Color.LightGray)
            ) {
                Image(
                    bitmap = b.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize().rotate(rot.toFloat()),
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.colorMatrix(ColorMatrix(m))
                )
            }

            Section("Filter")
            Chips(presetNames, preset) { preset = it }
            Adjust("Kecerahan", bright, -0.5f..0.5f) { bright = it }
            Adjust("Kontras", contrast, 0.5f..1.5f) { contrast = it }
            Adjust("Saturasi", sat, 0f..2f) { sat = it }

            Section("Latar belakang")
            Button(enabled = !working, onClick = {
                working = true
                removeBg(b) { r ->
                    working = false
                    if (r != null) { bmp = r; hasAlpha = true }
                    else Toast.makeText(ctx, "Gagal menghapus latar", Toast.LENGTH_SHORT).show()
                }
            }) { Text(if (working) "Memproses…" else "Hapus Latar") }
            if (hasAlpha) Chips(bgNames, bg) { bg = it }

            Section("Crop & balik")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("1:1" to (1 to 1), "4:3" to (4 to 3), "3:4" to (3 to 4),
                    "16:9" to (16 to 9), "9:16" to (9 to 16)).forEach { (name, r) ->
                    AssistChip(onClick = { bmp = cropRatio(b, r.first, r.second) }, label = { Text(name) })
                }
                AssistChip(onClick = { bmp = flipH(b) }, label = { Text("Balik") })
            }

            Section("Stiker")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                emojis.forEach { e ->
                    AssistChip(onClick = { bmp = drawText(b, e, 1, 0xFFFFFFFF.toInt(), 30f) }, label = { Text(e) })
                }
            }

            Section("Teks")
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                label = { Text("Tulis teks") }, modifier = Modifier.fillMaxWidth()
            )
            Chips(posNames, textPos) { textPos = it }
            Chips(textNames, textColor) { textColor = it }
            Adjust("Ukuran teks", textSize, 4f..25f) { textSize = it }
            Button(enabled = text.isNotBlank(), onClick = {
                bmp = drawText(b, text, textPos, textColors[textColor], textSize)
                text = ""
            }) { Text("Terapkan Teks") }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { rot = (rot + 90) % 360 }) { Text("Putar 90°") }
                OutlinedButton(onClick = { reset() }) { Text("Reset") }
                Button(onClick = {
                    val png = hasAlpha && bg == 0
                    val ok = saveBitmap(ctx, renderBitmap(b, m, rot, bgColors[bg]), png)
                    Toast.makeText(ctx, if (ok) "Tersimpan di Pictures/Editor" else "Gagal menyimpan", Toast.LENGTH_SHORT).show()
                }) { Text("Simpan") }
            }
        }
    }
}

// ---------------- VIDEO ----------------

val speedNames = listOf("0.5x", "1x", "1.5x", "2x")
val speeds = floatArrayOf(0.5f, 1f, 1.5f, 2f)
val ratioNames = listOf("Asli", "9:16", "1:1", "16:9", "4:3")
val ratios = floatArrayOf(0f, 9f / 16f, 1f, 16f / 9f, 4f / 3f)
val vFilterNames = listOf("Asli", "Hitam Putih", "Hangat", "Dingin")

data class VOpts(
    val startMs: Long, val endMs: Long, val speed: Float, val ratio: Float, val filter: Int,
    val bright: Float, val contrast: Float, val sat: Float,
    val rot: Int, val flip: Boolean, val mute: Boolean,
    val text: String, val textPos: Int, val textColor: Int, val textSize: Int,
    val music: Uri?
)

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

fun runExport(ctx: Context, seqs: List<EditedMediaItemSequence>, done: (Boolean) -> Unit) {
    val main = Handler(Looper.getMainLooper())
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
    t.start(Composition.Builder(seqs).build(), out.absolutePath)
}

fun textEffect(o: VOpts): Effect {
    val sp = SpannableString(o.text)
    sp.setSpan(ForegroundColorSpan(o.textColor), 0, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    sp.setSpan(AbsoluteSizeSpan(o.textSize), 0, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    sp.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    val y = when (o.textPos) { 0 -> 0.8f; 1 -> 0f; else -> -0.8f }
    val settings = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, y).build()
    return OverlayEffect(ImmutableList.of<TextureOverlay>(TextOverlay.createStaticTextOverlay(sp, settings)))
}

fun exportVideo(ctx: Context, uri: Uri, o: VOpts, done: (Boolean) -> Unit) {
    val audio = mutableListOf<AudioProcessor>()
    val fx = mutableListOf<Effect>()
    if (o.speed != 1f) {
        audio += SonicAudioProcessor().apply { setSpeed(o.speed) }
        fx += SpeedChangeEffect(o.speed)
    }
    if (o.rot != 0 || o.flip) fx += ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(o.rot.toFloat())
        .setScale(if (o.flip) -1f else 1f, 1f)
        .build()
    if (o.ratio > 0f) fx += Presentation.createForAspectRatio(o.ratio, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
    when (o.filter) {
        1 -> fx += RgbFilter.createGrayscaleFilter()
        2 -> fx += RgbAdjustment.Builder().setRedScale(1.1f).setBlueScale(0.9f).build()
        3 -> fx += RgbAdjustment.Builder().setRedScale(0.9f).setBlueScale(1.1f).build()
    }
    if (o.bright != 0f) fx += Brightness(o.bright)
    if (o.contrast != 0f) fx += Contrast(o.contrast)
    if (o.sat != 0f) fx += HslAdjustment.Builder().adjustSaturation(o.sat).build()
    if (o.text.isNotBlank()) fx += textEffect(o)

    val clip = MediaItem.ClippingConfiguration.Builder()
        .setStartPositionMs(o.startMs).setEndPositionMs(o.endMs).build()
    val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
    val edited = EditedMediaItem.Builder(item)
        .setRemoveAudio(o.mute)
        .setEffects(Effects(audio, fx))
        .build()
    val seqs = mutableListOf(EditedMediaItemSequence(listOf(edited)))
    o.music?.let { m ->
        val outMs = ((o.endMs - o.startMs) / o.speed).toLong()
        val mClip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(0).setEndPositionMs(outMs).build()
        val mItem = MediaItem.Builder().setUri(m).setClippingConfiguration(mClip).build()
        seqs += EditedMediaItemSequence(listOf(EditedMediaItem.Builder(mItem).setRemoveVideo(true).build()))
    }
    runExport(ctx, seqs, done)
}

fun exportMerge(ctx: Context, uris: List<Uri>, portrait: Boolean, mute: Boolean, done: (Boolean) -> Unit) {
    val w = if (portrait) 720 else 1280
    val h = if (portrait) 1280 else 720
    val items = uris.map { u ->
        EditedMediaItem.Builder(MediaItem.fromUri(u))
            .setRemoveAudio(mute)
            .setEffects(Effects(emptyList(), listOf<Effect>(
                Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT))))
            .build()
    }
    runExport(ctx, listOf(EditedMediaItemSequence(items)), done)
}

@Composable
fun VideoEditor() {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var dur by remember { mutableLongStateOf(0L) }
    var range by remember { mutableStateOf(0f..1f) }
    var speedI by remember { mutableIntStateOf(1) }
    var ratioI by remember { mutableIntStateOf(0) }
    var filter by remember { mutableIntStateOf(0) }
    var bright by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(0f) }
    var sat by remember { mutableFloatStateOf(0f) }
    var mute by remember { mutableStateOf(false) }
    var flip by remember { mutableStateOf(false) }
    var rot by remember { mutableIntStateOf(0) }
    var vText by remember { mutableStateOf("") }
    var vPos by remember { mutableIntStateOf(2) }
    var vColor by remember { mutableIntStateOf(0) }
    var vSize by remember { mutableFloatStateOf(80f) }
    var music by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val exo = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) { onDispose { exo.release() } }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { u ->
        if (u != null) {
            uri = u
            dur = videoDuration(ctx, u)
            range = 0f..1f
            speedI = 1; ratioI = 0; filter = 0
            bright = 0f; contrast = 0f; sat = 0f
            mute = false; flip = false; rot = 0
            vText = ""; music = null
            exo.setMediaItem(MediaItem.fromUri(u))
            exo.prepare()
        }
    }
    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) music = u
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

            Section("Kecepatan")
            Chips(speedNames, speedI) { speedI = it }
            Section("Rasio layar")
            Chips(ratioNames, ratioI) { ratioI = it }
            Section("Filter")
            Chips(vFilterNames, filter) { filter = it }
            Adjust("Kecerahan", bright, -0.5f..0.5f) { bright = it }
            Adjust("Kontras", contrast, -0.5f..0.5f) { contrast = it }
            Adjust("Saturasi", sat, -100f..100f) { sat = it }

            Section("Transformasi")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = flip, onClick = { flip = !flip }, label = { Text("Balik") })
                FilterChip(selected = mute, onClick = { mute = !mute }, label = { Text("Bisukan") })
                OutlinedButton(onClick = { rot = (rot + 90) % 360 }) { Text("Putar ${rot}°") }
            }

            Section("Teks di video")
            OutlinedTextField(
                value = vText, onValueChange = { vText = it },
                label = { Text("Tulis teks") }, modifier = Modifier.fillMaxWidth()
            )
            Chips(posNames, vPos) { vPos = it }
            Chips(textNames, vColor) { vColor = it }
            Adjust("Ukuran teks", vSize, 40f..200f) { vSize = it }

            Section("Musik")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickMusic.launch("audio/*") }) {
                    Text(if (music == null) "Pilih Musik" else "Ganti Musik")
                }
                if (music != null) OutlinedButton(onClick = { music = null }) { Text("Hapus Musik") }
            }

            Spacer(Modifier.height(12.dp))
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Memproses video…")
            } else {
                Button(
                    enabled = range.endInclusive - range.start > 0.01f,
                    onClick = {
                        busy = true
                        val o = VOpts(
                            startMs = (range.start * dur).toLong(), endMs = (range.endInclusive * dur).toLong(),
                            speed = speeds[speedI], ratio = ratios[ratioI], filter = filter,
                            bright = bright, contrast = contrast, sat = sat,
                            rot = rot, flip = flip, mute = mute,
                            text = vText, textPos = vPos, textColor = textColors[vColor], textSize = vSize.toInt(),
                            music = music
                        )
                        exportVideo(ctx, uri!!, o) { ok ->
                            busy = false
                            Toast.makeText(ctx, if (ok) "Tersimpan di Movies/Editor" else "Gagal mengekspor", Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text("Ekspor Video") }
            }
        }
    }
}

// ---------------- GABUNG VIDEO ----------------

@Composable
fun MergeEditor() {
    val ctx = LocalContext.current
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var orient by remember { mutableIntStateOf(0) }
    var mute by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { l ->
        if (l.isNotEmpty()) uris = uris + l
    }
    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
        Text("Gabungkan beberapa video menjadi satu, urutannya sesuai urutan pilih.")
        Spacer(Modifier.height(8.dp))
        Button(onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }) { Text("Tambah Video") }
        Text("${uris.size} video dipilih", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = uris.isNotEmpty(), onClick = { uris = uris.dropLast(1) }) { Text("Hapus Terakhir") }
            OutlinedButton(enabled = uris.isNotEmpty(), onClick = { uris = emptyList() }) { Text("Hapus Semua") }
        }
        Section("Ukuran hasil")
        Chips(listOf("Potret 720×1280", "Lanskap 1280×720"), orient) { orient = it }
        FilterChip(selected = mute, onClick = { mute = !mute }, label = { Text("Bisukan") })
        Spacer(Modifier.height(12.dp))
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Memproses video…")
        } else {
            Button(enabled = uris.size >= 2, onClick = {
                busy = true
                exportMerge(ctx, uris, orient == 0, mute) { ok ->
                    busy = false
                    Toast.makeText(ctx, if (ok) "Tersimpan di Movies/Editor" else "Gagal mengekspor", Toast.LENGTH_LONG).show()
                }
            }) { Text("Gabung & Ekspor") }
        }
    }
}
