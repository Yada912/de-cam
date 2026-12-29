package io.github.yada912.decam.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import io.github.yada912.decam.EditorModel
import io.github.yada912.decam.core.edit.Crop
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.MaskKind
import io.github.yada912.decam.core.edit.Point
import io.github.yada912.decam.core.edit.Tool
import io.github.yada912.decam.engine.edit.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** Turns places on the screen into places in the picture and back. */
private class Places(val width: Float, val height: Float, val view: View, val geometry: EditGeometry) {
    fun result(p: Offset) = Offset(view.left + p.x / width * view.width, view.top + p.y / height * view.height)
    fun picture(p: Offset): Point = result(p).let { geometry.toPicture(it.x, it.y) }
    fun screen(x: Float, y: Float) = Offset((x - view.left) / view.width * width, (y - view.top) / view.height * height)
    fun screen(p: Point): Offset = geometry.fromPicture(p).let { screen(it.x, it.y) }

    /** The length on screen of [share] of the picture's long side. */
    fun length(share: Float) = share * maxOf(geometry.width, geometry.height) / geometry.outWidth / view.width * width
    fun crop(c: Crop): Rect = Rect(screen(c.left, c.top), screen(c.left + c.width, c.top + c.height))
}

private fun places(model: EditorModel, width: Int, height: Int) = Places(width.toFloat(), height.toFloat(), model.view, model.geometry)

/**
 * One finger does what the open tool is about: it moves a handle, paints, or turns the chosen dial. Two fingers
 * always zoom and move. Holding still shows the original, and a double tap goes to full size and back.
 */
internal suspend fun PointerInputScope.editorGestures(model: EditorModel, turning: (String?) -> Unit) {
    var lastTap = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        val start = down.position
        var move: ((Offset) -> Unit)? = null
        var held = false
        var two = false
        val holdUntil = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
        var now = down.uptimeMillis
        while (true) {
            val event = try {
                if (move == null && !held && !two) withTimeout((holdUntil - now).coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
            } catch (_: PointerEventTimeoutCancellationException) {
                held = true
                model.compare(true)
                continue
            }
            val change = event.changes.first()
            now = change.uptimeMillis
            val fingers = event.changes.count { it.pressed }
            if (fingers == 0) {
                if (move == null && !held && !two) {
                    if (now - lastTap < viewConfiguration.doubleTapTimeoutMillis) {
                        model.toggleZoom(places(model, size.width, size.height).result(start))
                        lastTap = 0
                    } else {
                        lastTap = now
                        tap(model, places(model, size.width, size.height), start, 24.dp.toPx())
                    }
                }
                event.changes.forEach { it.consume() }
                break
            }
            if (fingers >= 2 && move == null && !held) {
                two = true
                val v = model.view
                val at = event.calculateCentroid(useCurrent = false)
                val zoom = event.calculateZoom()
                val pan = event.calculatePan()
                if (at.x.isFinite() && model.tool != Tool.CROP) {
                    // The point between the fingers stays between them.
                    val held0 = Offset(v.left + at.x / size.width * v.width, v.top + at.y / size.height * v.height)
                    val next = (model.zoom * zoom).coerceAtLeast(1f)
                    val k = model.zoom / next
                    val to = at + pan
                    val w = v.width * k
                    val h = v.height * k
                    model.look(next, Offset(held0.x - to.x / size.width * w + w / 2, held0.y - to.y / size.height * h + h / 2))
                }
            } else if (!two && !held) {
                if (move == null && (change.position - start).getDistance() > viewConfiguration.touchSlop) {
                    move = grab(model, places(model, size.width, size.height), start, 28.dp.toPx(), turning)
                }
                move?.invoke(change.position)
            }
            event.changes.forEach { it.consume() }
        }
        if (held) model.compare(false)
        if (move != null) model.endGesture()
        turning(null)
    }
}

private fun tap(model: EditorModel, at: Places, p: Offset, reach: Float) {
    val r = at.result(p)
    val inside = r.x in 0f..1f && r.y in 0f..1f
    when {
        model.tool == Tool.SPOTS && inside -> {
            val hit = model.recipe.spots.indexOfFirst { (at.screen(it.at) - p).getDistance() < maxOf(reach, at.length(it.radius)) }
            if (hit >= 0) model.spot = hit else model.addSpot(at.picture(p))
        }
        model.tool == Tool.MASKS && inside && model.recipe.masks.getOrNull(model.mask)?.kind == MaskKind.BRUSH -> {
            model.paint(at.picture(p), first = true)
            model.endGesture()
        }
    }
}

/** What the finger that went down at [start] takes hold of. The result is called with every new place. */
private fun grab(model: EditorModel, at: Places, start: Offset, reach: Float, turning: (String?) -> Unit): (Offset) -> Unit {
    val picked = at.picture(start)
    when (model.tool) {
        Tool.CROP -> cropGrab(model, at, start, reach)?.let { return it }
        Tool.MASKS -> model.recipe.masks.getOrNull(model.mask)?.let { m ->
            if (m.kind == MaskKind.BRUSH) {
                model.paint(picked, first = true)
                return { model.paint(at.picture(it), first = false) }
            }
            if ((at.screen(m.from) - start).getDistance() < reach) return {
                val p = at.picture(it)
                model.changeMask("from") { now ->
                    // The middle of a circle takes the circle with it.
                    if (now.kind == MaskKind.RADIAL) now.copy(from = p, to = Point(now.to.x + p.x - now.from.x, now.to.y + p.y - now.from.y)) else now.copy(from = p)
                }
            }
            if ((at.screen(m.to) - start).getDistance() < reach) return { model.changeMask("to") { now -> now.copy(to = at.picture(it)) } }
        }
        Tool.SPOTS -> {
            model.recipe.spots.forEachIndexed { i, s ->
                val size = maxOf(reach, at.length(s.radius))
                val moved = when {
                    (at.screen(s.at) - start).getDistance() < size -> true
                    (at.screen(s.from) - start).getDistance() < size -> false
                    else -> return@forEachIndexed
                }
                model.spot = i
                return { p -> at.picture(p).let { to -> model.changeSpot("spot") { if (moved) it.copy(at = to) else it.copy(from = to) } } }
            }
            return {}
        }
        else -> Unit
    }
    val dial = model.dial ?: return {}
    val from = model.value(dial)
    return { p ->
        // The width of the screen is half of the dial, so a finger here is finer than on the slider.
        val v = from + (p.x - start.x) / at.width * (dial.max - dial.min) / 2
        model.turn(dial, (v / dial.step).roundToInt() * dial.step)
        turning("${dial.label}  ${Develop.describe(dial, model.value(dial), model.shot)}")
    }
}

private fun cropGrab(model: EditorModel, at: Places, start: Offset, reach: Float): ((Offset) -> Unit)? {
    val base = model.recipe.crop
    val r = at.crop(base)
    val left = abs(start.x - r.left) < reach
    val right = !left && abs(start.x - r.right) < reach
    val top = abs(start.y - r.top) < reach
    val bottom = !top && abs(start.y - r.bottom) < reach
    val inX = start.x > r.left - reach && start.x < r.right + reach
    val inY = start.y > r.top - reach && start.y < r.bottom + reach
    if (!inX || !inY) return null // Beside the crop, a finger turns the picture.
    val edge = left || right || top || bottom
    // The shape in units of the picture, where width and height are both 1.
    val shape = model.shape?.let { it * at.geometry.outHeight / at.geometry.outWidth }
    return { p ->
        val dx = (p.x - start.x) / at.width * at.view.width
        val dy = (p.y - start.y) / at.height * at.view.height
        val next = if (!edge) base.copy(left = (base.left + dx).coerceIn(0f, 1 - base.width), top = (base.top + dy).coerceIn(0f, 1 - base.height)) else {
            var l = if (left) (base.left + dx).coerceIn(0f, base.left + base.width - 0.05f) else base.left
            var t = if (top) (base.top + dy).coerceIn(0f, base.top + base.height - 0.05f) else base.top
            var w = (if (right) (base.width + dx).coerceIn(0.05f, 1 - base.left) else base.left + base.width - l)
            var h = (if (bottom) (base.height + dy).coerceIn(0.05f, 1 - base.top) else base.top + base.height - t)
            if (shape != null) {
                // The side that is not held follows, within the picture. The opposite corner stays where it is.
                if (left || right) h = w / shape else w = h * shape
                val roomX = if (left) base.left + base.width else 1 - base.left
                val roomY = if (top) base.top + base.height else 1 - base.top
                val k = minOf(1f, roomX / w, roomY / h)
                w *= k
                h *= k
                if (left) l = base.left + base.width - w
                if (top) t = base.top + base.height - h
            }
            base.copy(left = l, top = t, width = w, height = h)
        }
        model.crop(next, "crop")
    }
}

/** The things a finger can take hold of, over the picture. */
internal fun DrawScope.drawHandles(model: EditorModel, hud: Hud) {
    if (model.screen.first == 0) return
    val at = Places(size.width, size.height, model.view, model.geometry)
    val line = hud.line.toPx()
    fun knob(p: Offset, chosen: Boolean = true) {
        drawCircle(hud.background.copy(alpha = 0.5f), 9.dp.toPx(), p)
        drawCircle(if (chosen) hud.accent else hud.text, 9.dp.toPx(), p, style = Stroke(line * 2))
    }
    when (model.tool) {
        Tool.CROP -> {
            val r = at.crop(model.recipe.crop)
            val shade = hud.background.copy(alpha = 0.6f)
            drawRect(shade, Offset.Zero, Size(size.width, r.top.coerceAtLeast(0f)))
            drawRect(shade, Offset(0f, r.bottom), Size(size.width, (size.height - r.bottom).coerceAtLeast(0f)))
            drawRect(shade, Offset(0f, r.top), Size(r.left.coerceAtLeast(0f), r.height))
            drawRect(shade, Offset(r.right, r.top), Size((size.width - r.right).coerceAtLeast(0f), r.height))
            for (i in 1..2) {
                val x = r.left + r.width * i / 3
                val y = r.top + r.height * i / 3
                drawLine(hud.text.copy(alpha = 0.4f), Offset(x, r.top), Offset(x, r.bottom), line)
                drawLine(hud.text.copy(alpha = 0.4f), Offset(r.left, y), Offset(r.right, y), line)
            }
            drawRect(hud.text, r.topLeft, r.size, style = Stroke(line))
            val arm = minOf(22.dp.toPx(), r.width / 3, r.height / 3)
            for ((x, dx) in listOf(r.left to arm, r.right to -arm)) for ((y, dy) in listOf(r.top to arm, r.bottom to -arm)) {
                drawLine(hud.accent, Offset(x, y), Offset(x + dx, y), 3.dp.toPx())
                drawLine(hud.accent, Offset(x, y), Offset(x, y + dy), 3.dp.toPx())
            }
        }
        Tool.MASKS -> model.recipe.masks.getOrNull(model.mask)?.let { m ->
            if (m.kind == MaskKind.BRUSH) return
            val a = at.screen(m.from)
            val b = at.screen(m.to)
            if (m.kind == MaskKind.LINEAR) drawLine(hud.text, a, b, line) else {
                val corner = Point(2 * m.from.x - m.to.x, 2 * m.from.y - m.to.y)
                val c = at.screen(corner)
                drawOval(hud.text, Offset(minOf(b.x, c.x), minOf(b.y, c.y)), Size(abs(b.x - c.x), abs(b.y - c.y)), style = Stroke(line))
            }
            knob(a)
            knob(b, chosen = false)
        }
        Tool.SPOTS -> model.recipe.spots.forEachIndexed { i, s ->
            val chosen = i == model.spot
            val radius = at.length(s.radius).coerceAtLeast(6.dp.toPx())
            val a = at.screen(s.at)
            drawCircle(if (chosen) hud.accent else hud.text, radius, a, style = Stroke(line * 2))
            if (chosen) {
                val b = at.screen(s.from)
                drawCircle(hud.text, radius, b, style = Stroke(line))
                val between = b - a
                val far = between.getDistance()
                if (far > 2 * radius) drawLine(hud.text, a + between * (radius / far), b - between * (radius / far), line)
            }
        }
        else -> Unit
    }
}
