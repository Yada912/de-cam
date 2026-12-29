package io.github.yada912.decam.ui

import android.content.Intent
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.EditorModel
import io.github.yada912.decam.core.edit.Tool
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.sqrt

/** One page for photos and videos: the picture, the tool that is open, and the tools below it. */
@Composable
fun EditorScreen(model: EditorModel, leave: () -> Unit) {
    val hud = LocalHud.current
    var more by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null) {
            model.close()
            model.open(picked)
        }
    }
    BackHandler { if (more) more = false else if (model.progress == null) leave() }
    Column(Modifier.fillMaxSize().background(hud.background).safeDrawingPadding().imePadding().padding(8.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Pill(null, leave, icon = "close", description = "Close the editor", available = model.progress == null)
            Spacer(Modifier.weight(1f))
            Pill(null, model::undo, icon = "undo", description = "Undo", available = model.canUndo)
            Pill(null, model::redo, icon = "redo", description = "Redo", available = model.canRedo)
            Pill(null, { model.compare(!model.comparing) }, icon = "compare", description = "Show the original", active = model.comparing, available = model.changed)
            Pill(null, { more = !more }, icon = "more", description = "More", active = more)
            Pill("Save", { model.save(hud.config.capture.jpegQuality) }, active = model.changed, available = model.changed && model.progress == null)
        }
        if (more) More(model) { open.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Picture(model)
            if (model.tool != Tool.CROP) HistogramView(model, Modifier.align(Alignment.TopStart))
            Notice(model)
        }
        if (model.ready) {
            if (model.isVideo) Timeline(model)
            ToolPanel(model)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.tools) { t ->
                Pill(if (model.ready && model.recipe.touches(t)) "${t.label} •" else t.label, { model.choose(t) }, active = model.tool == t, description = t.label)
            }
        }
    }
}

@Composable
private fun More(model: EditorModel, openAnother: () -> Unit) {
    val context = LocalContext.current
    fun send(action: String, uri: Uri?) {
        if (uri == null) return
        val type = if (model.isVideo) "video/*" else "image/*"
        val intent = if (action == Intent.ACTION_SEND) Intent(action).setType(type).putExtra(Intent.EXTRA_STREAM, uri) else Intent(action).setDataAndType(uri, type)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(if (action == Intent.ACTION_SEND) Intent.createChooser(intent, null) else intent) }
            .onFailure { model.message = "No app on this phone can open it" }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Pill("Copy look", model::copyLook, available = model.ready)
        if (model.copied != null) Pill("Paste look", { model.pasteLook() })
        Pill("Reset ${model.tool.label.lowercase()}", { model.reset(model.tool) }, available = model.ready && model.recipe.touches(model.tool))
        Pill("Reset all", model::resetAll, available = model.changed)
        // After saving these mean the copy. Before that there is only the original.
        Pill("Share", { send(Intent.ACTION_SEND, model.result ?: model.uri) })
        Pill("In gallery", { send(Intent.ACTION_VIEW, model.result ?: model.uri) })
        Pill("Open another", openAnother, available = model.progress == null)
    }
}

@Composable
private fun Picture(model: EditorModel) {
    val hud = LocalHud.current
    val editor = model.photo ?: model.film ?: return
    LaunchedEffect(editor, hud.background) {
        val (r, g, b) = hud.background
        model.photo?.setBackground(r, g, b)
        model.film?.setBackground(r, g, b)
    }
    key(editor) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) = Unit
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, height: Int) = model.setScreen(h.surface, w, height)
                        // Returns only when the GPU has let go of the surface, as Android requires.
                        override fun surfaceDestroyed(h: SurfaceHolder) = model.setScreen(null)
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    if (!model.ready) return
    var turning by remember { mutableStateOf<String?>(null) }
    val name = if (model.isVideo) "The video" else "The photo"
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "$name. Drag sideways to change the chosen dial, pinch to zoom, hold to see the original." }
            .pointerInput(editor) { editorGestures(model) { turning = it } },
    ) { if (!model.comparing) drawHandles(model, hud) }
    turning?.let {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.TopCenter) {
            Text(it, Modifier.panel(hud.background.copy(alpha = 0.75f)).padding(horizontal = 12.dp, vertical = 6.dp), style = hud.title)
        }
    }
}

@Composable
private fun BoxScope.Notice(model: EditorModel) {
    val hud = LocalHud.current
    val photoError = model.photo?.error?.collectAsStateWithLifecycle()?.value
    val filmError = model.film?.error?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(model.message) {
        if (model.message != null && model.ready) {
            delay(4_000)
            model.message = null
        }
    }
    Column(Modifier.align(Alignment.BottomCenter).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val text = model.message ?: photoError ?: filmError ?: if (!model.ready) "Opening" else null
        if (text != null) Text(text, Modifier.panel(hud.background.copy(alpha = 0.8f)).padding(horizontal = 12.dp, vertical = 8.dp), style = hud.body)
        model.progress?.let { Pill("Saving ${(it * 100).toInt()}%. Tap to stop", model::stopSaving, active = true) }
    }
}

/** How many pixels have each brightness, and how much is lost at either end. */
@Composable
private fun HistogramView(model: EditorModel, modifier: Modifier) {
    val hud = LocalHud.current
    val h by model.histogram.collectAsStateWithLifecycle()
    val now = h ?: return
    val (black, white) = now.lost
    fun share(v: Float) = String.format(Locale.US, "%.1f%%", v * 100)
    Column(modifier.padding(6.dp).panel(hud.background.copy(alpha = 0.6f)).padding(6.dp).semantics { contentDescription = "Histogram. ${share(black)} is pure black, ${share(white)} is pure white." }) {
        Canvas(Modifier.size(104.dp, 44.dp)) {
            // The square root keeps small amounts visible beside one large area.
            val most = (0 until 256 * 3).maxOf { if (it % 256 in 1..254) now.counts[it] else 0 }.coerceAtLeast(1).toFloat()
            hud.channels.forEachIndexed { c, color ->
                val path = Path().apply {
                    moveTo(0f, size.height)
                    for (i in 0..255) lineTo(size.width * i / 255, size.height * (1 - sqrt((now.counts[c * 256 + i] / most).coerceAtMost(1f))))
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, color.copy(alpha = 0.75f), blendMode = BlendMode.Plus)
            }
        }
        if (black > 0.001f || white > 0.001f) Row(Modifier.size(104.dp, 14.dp), Arrangement.SpaceBetween) {
            Text(if (black > 0.001f) share(black) else "", style = hud.caption, color = if (black > 0.02f) hud.warning else hud.dim)
            Text(if (white > 0.001f) share(white) else "", style = hud.caption, color = if (white > 0.02f) hud.warning else hud.dim)
        }
    }
}

private operator fun Color.component1() = red
private operator fun Color.component2() = green
private operator fun Color.component3() = blue
