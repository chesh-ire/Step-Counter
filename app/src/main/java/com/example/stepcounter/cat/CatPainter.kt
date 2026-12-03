package com.example.stepcounter.cat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Placeholder cat artwork, drawn with plain [android.graphics.Canvas] so the exact same
 * drawing is used in Compose (via nativeCanvas) and in the home-screen widget (as a Bitmap).
 *
 * Everything is laid out in a 100×100 unit box and scaled to the requested size.
 * Swap this out for real artwork later — callers only depend on [draw] and [renderBitmap].
 */
object CatPainter {

    private const val PUPIL = 0xFF1B1B1B.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val NOSE = 0xFFE58A9A.toInt()
    private const val MOUTH = 0xFFB8455A.toInt()
    private const val BLUSH = 0x66FF7A90

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun renderBitmap(breed: CatBreed, mood: CatMood, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), sizePx.toFloat(), breed, mood)
        return bitmap
    }

    /**
     * @param purring draws the cat with blissful closed eyes and blush (tap reaction).
     * @param earTwitch degrees to flick the right ear (sleeping-tap reaction).
     * @param tailWag degrees to swing the tail around its base.
     */
    @Synchronized
    fun draw(
        canvas: Canvas,
        size: Float,
        breed: CatBreed,
        mood: CatMood,
        purring: Boolean = false,
        earTwitch: Float = 0f,
        tailWag: Float = 0f
    ) {
        val asleep = mood == CatMood.ASLEEP
        canvas.save()
        canvas.scale(size / 100f, size / 100f)

        val cx = if (asleep) 48f else 50f
        val cy = if (asleep) 64f else 44f
        val r = if (asleep) 23f else 25f
        val body = if (asleep) RectF(12f, 66f, 88f, 96f) else RectF(25f, 56f, 75f, 96f)

        if (!asleep) drawTail(canvas, breed, mood, tailWag)
        drawBody(canvas, breed, body)
        if (asleep) drawTail(canvas, breed, mood, tailWag) else drawPaws(canvas, breed)

        drawEar(canvas, breed, mood, cx, cy, r, left = true, twitch = 0f)
        drawEar(canvas, breed, mood, cx, cy, r, left = false, twitch = earTwitch)
        drawHead(canvas, breed, cx, cy, r)
        drawFace(canvas, breed, mood, purring, cx, cy, r)

        canvas.restore()
    }

    /** Just the cat's head (ears + face), filling a [size]×[size] box. Used as the gauge tip. */
    @Synchronized
    fun drawHead(canvas: Canvas, size: Float, breed: CatBreed, mood: CatMood) {
        // The full-body head sits at (50,44) r=25, ear tips reach y≈13 — frame that 60×60 region.
        val cx = 50f; val cy = 44f; val r = 25f
        canvas.save()
        canvas.scale(size / 60f, size / 60f)
        canvas.translate(-20f, -11f)
        drawEar(canvas, breed, mood, cx, cy, r, left = true, twitch = 0f)
        drawEar(canvas, breed, mood, cx, cy, r, left = false, twitch = 0f)
        drawHead(canvas, breed, cx, cy, r)
        drawFace(canvas, breed, mood, purring = false, cx, cy, r)
        canvas.restore()
    }

    private fun outline(breed: CatBreed, width: Float) = stroke.apply {
        color = breed.outline
        strokeWidth = width
        alpha = 255
    }

    private fun fillWith(color: Int) = fill.apply { this.color = color }

    // ---------------- Body parts ----------------

    private fun drawTail(canvas: Canvas, breed: CatBreed, mood: CatMood, wag: Float) {
        val path = Path()
        val (baseX, baseY) = when (mood) {
            CatMood.ASLEEP -> {
                path.moveTo(80f, 86f); path.quadTo(70f, 100f, 40f, 95f); path.quadTo(26f, 93f, 24f, 86f)
                80f to 86f
            }
            CatMood.BORED -> {
                path.moveTo(70f, 88f); path.quadTo(90f, 92f, 96f, 82f)
                70f to 88f
            }
            CatMood.CONTENT -> {
                path.moveTo(70f, 84f); path.cubicTo(92f, 82f, 94f, 66f, 88f, 56f)
                70f to 84f
            }
            CatMood.HAPPY, CatMood.ECSTATIC -> {
                path.moveTo(70f, 82f); path.cubicTo(96f, 76f, 96f, 46f, 86f, 38f)
                path.quadTo(80f, 34f, 82f, 42f)
                70f to 82f
            }
        }
        canvas.save()
        canvas.rotate(wag, baseX, baseY)
        canvas.drawPath(path, outline(breed, 11f))
        val tailColor = if (breed.pattern == CatBreed.Pattern.POINTS) breed.accent
        else if (breed.pattern == CatBreed.Pattern.PATCHES) breed.accent2
        else breed.fur
        stroke.color = tailColor
        stroke.strokeWidth = 8f
        canvas.drawPath(path, stroke)
        canvas.restore()
    }

    private fun drawBody(canvas: Canvas, breed: CatBreed, body: RectF) {
        canvas.drawOval(body, fillWith(breed.fur))
        canvas.save()
        canvas.clipPath(Path().apply { addOval(body, Path.Direction.CW) })
        when (breed.pattern) {
            CatBreed.Pattern.STRIPES -> {
                stroke.color = breed.accent
                stroke.strokeWidth = 4f
                for (dx in floatArrayOf(-12f, 0f, 12f)) {
                    val x = body.centerX() + dx
                    canvas.drawLine(x - 4f, body.top + 1f, x, body.top + 12f, stroke)
                }
            }
            CatBreed.Pattern.PATCHES -> {
                canvas.drawCircle(body.left + 12f, body.top + 10f, 12f, fillWith(breed.accent))
                canvas.drawCircle(body.right - 10f, body.bottom - 12f, 10f, fillWith(breed.accent2))
            }
            else -> Unit
        }
        canvas.restore()
        canvas.drawOval(body, outline(breed, 1.8f))
    }

    private fun drawPaws(canvas: Canvas, breed: CatBreed) {
        val pawColor = if (breed.pattern == CatBreed.Pattern.POINTS) breed.accent else breed.fur
        for (x in floatArrayOf(40f, 60f)) {
            val paw = RectF(x - 7f, 89.5f, x + 7f, 98.5f)
            canvas.drawOval(paw, fillWith(pawColor))
            canvas.drawOval(paw, outline(breed, 1.5f))
        }
    }

    private fun drawEar(
        canvas: Canvas, breed: CatBreed, mood: CatMood,
        cx: Float, cy: Float, r: Float, left: Boolean, twitch: Float
    ) {
        val s = if (left) -1f else 1f
        val tipX: Float
        val tipY: Float
        when (mood) {
            CatMood.BORED -> { tipX = cx + s * r * 1.0f; tipY = cy - r * 1.05f } // droopy, flattened
            CatMood.ASLEEP -> { tipX = cx + s * r * 0.85f; tipY = cy - r * 1.1f }
            else -> { tipX = cx + s * r * 0.75f; tipY = cy - r * 1.25f }
        }
        val ax = cx + s * r * 0.92f; val ay = cy - r * 0.25f
        val bx = cx + s * r * 0.15f; val by = cy - r * 0.85f

        canvas.save()
        canvas.rotate(twitch * s, (ax + bx) / 2f, (ay + by) / 2f)

        val outer = Path().apply { moveTo(ax, ay); lineTo(tipX, tipY); lineTo(bx, by); close() }
        val earColor = when (breed.pattern) {
            CatBreed.Pattern.POINTS -> breed.accent
            CatBreed.Pattern.PATCHES -> if (left) breed.accent else breed.accent2
            else -> breed.fur
        }
        canvas.drawPath(outer, fillWith(earColor))
        canvas.drawPath(outer, outline(breed, 1.8f))

        // Inner ear: same triangle shrunk towards its centroid.
        val gx = (ax + tipX + bx) / 3f; val gy = (ay + tipY + by) / 3f
        val k = 0.55f
        val inner = Path().apply {
            moveTo(gx + (ax - gx) * k, gy + (ay - gy) * k)
            lineTo(gx + (tipX - gx) * k, gy + (tipY - gy) * k)
            lineTo(gx + (bx - gx) * k, gy + (by - gy) * k)
            close()
        }
        canvas.drawPath(inner, fillWith(breed.innerEar))
        canvas.restore()
    }

    private fun drawHead(canvas: Canvas, breed: CatBreed, cx: Float, cy: Float, r: Float) {
        val head = RectF(cx - r * 1.08f, cy - r, cx + r * 1.08f, cy + r * 0.92f)
        canvas.drawOval(head, fillWith(breed.fur))
        canvas.save()
        canvas.clipPath(Path().apply { addOval(head, Path.Direction.CW) })
        when (breed.pattern) {
            CatBreed.Pattern.STRIPES -> {
                stroke.color = breed.accent
                stroke.strokeWidth = 3f
                canvas.drawLine(cx - 6f, cy - r + 1f, cx - 5f, cy - r + 8f, stroke)
                canvas.drawLine(cx, cy - r + 1f, cx, cy - r + 10f, stroke)
                canvas.drawLine(cx + 6f, cy - r + 1f, cx + 5f, cy - r + 8f, stroke)
            }
            CatBreed.Pattern.PATCHES -> {
                canvas.drawCircle(cx - r * 0.8f, cy - r * 0.7f, r * 0.6f, fillWith(breed.accent))
                canvas.drawCircle(cx + r * 0.85f, cy - r * 0.55f, r * 0.45f, fillWith(breed.accent2))
            }
            CatBreed.Pattern.POINTS -> {
                fill.color = breed.accent
                fill.alpha = 210
                canvas.drawOval(RectF(cx - r * 0.55f, cy + r * 0.05f, cx + r * 0.55f, cy + r * 0.85f), fill)
                fill.alpha = 255
            }
            CatBreed.Pattern.NONE -> Unit
        }
        canvas.restore()
        canvas.drawOval(head, outline(breed, 1.8f))
    }

    private fun drawFace(
        canvas: Canvas, breed: CatBreed, mood: CatMood, purring: Boolean,
        cx: Float, cy: Float, r: Float
    ) {
        val asleep = mood == CatMood.ASLEEP
        val ey = cy + if (asleep) r * 0.1f else r * 0.02f
        val ny = cy + r * 0.32f

        // Blush
        if (purring || mood == CatMood.HAPPY || mood == CatMood.ECSTATIC) {
            for (s in floatArrayOf(-1f, 1f)) {
                val bx = cx + s * r * 0.62f; val by = cy + r * 0.35f
                canvas.drawOval(RectF(bx - 3.5f, by - 2f, bx + 3.5f, by + 2f), fillWith(BLUSH))
            }
        }

        // Eyes
        for (s in floatArrayOf(-1f, 1f)) {
            val ex = cx + s * r * 0.4f
            when {
                asleep -> canvas.drawArc(RectF(ex - 4.5f, ey - 3f, ex + 4.5f, ey + 3f), 0f, 180f, false, outline(breed, 1.8f))
                purring || mood == CatMood.HAPPY ->
                    canvas.drawArc(RectF(ex - 4.5f, ey - 2f, ex + 4.5f, ey + 5f), 180f, 180f, false, outline(breed, 1.8f))
                mood == CatMood.BORED -> {
                    canvas.drawCircle(ex, ey, 3.8f, fillWith(breed.eye))
                    canvas.drawOval(RectF(ex - 1.2f, ey - 3f, ex + 1.2f, ey + 3f), fillWith(PUPIL))
                    canvas.drawRect(ex - 4.4f, ey - 4.4f, ex + 4.4f, ey, fillWith(breed.fur))
                    canvas.drawLine(ex - 4.4f, ey, ex + 4.4f, ey, outline(breed, 1.6f))
                }
                mood == CatMood.ECSTATIC -> {
                    canvas.drawCircle(ex, ey, 5f, fillWith(breed.eye))
                    canvas.drawCircle(ex, ey, 3.2f, fillWith(PUPIL))
                    canvas.drawCircle(ex + 1.5f, ey - 1.8f, 1.5f, fillWith(WHITE))
                    canvas.drawCircle(ex - 1.4f, ey + 1.4f, 0.8f, fillWith(WHITE))
                    canvas.drawCircle(ex, ey, 5f, outline(breed, 1.2f))
                }
                else -> { // CONTENT
                    canvas.drawCircle(ex, ey, 4f, fillWith(breed.eye))
                    canvas.drawOval(RectF(ex - 1.3f, ey - 3.2f, ex + 1.3f, ey + 3.2f), fillWith(PUPIL))
                    canvas.drawCircle(ex + 1.3f, ey - 1.6f, 1f, fillWith(WHITE))
                    canvas.drawCircle(ex, ey, 4f, outline(breed, 1.2f))
                }
            }
        }

        // Nose
        val nose = Path().apply {
            moveTo(cx - 2.2f, ny - 1.2f); lineTo(cx + 2.2f, ny - 1.2f); lineTo(cx, ny + 1.4f); close()
        }
        canvas.drawPath(nose, fillWith(NOSE))

        // Mouth
        when {
            mood == CatMood.BORED && !purring ->
                canvas.drawLine(cx - 2.5f, ny + 4f, cx + 2.5f, ny + 4f, outline(breed, 1.3f))
            mood == CatMood.ECSTATIC && !purring -> {
                val mouth = Path().apply {
                    moveTo(cx - 4f, ny + 2.5f); quadTo(cx, ny + 10f, cx + 4f, ny + 2.5f); close()
                }
                canvas.drawPath(mouth, fillWith(MOUTH))
                canvas.drawPath(mouth, outline(breed, 1.3f))
            }
            else -> {
                val o = outline(breed, 1.3f)
                canvas.drawArc(RectF(cx - 4f, ny + 0.5f, cx, ny + 4.5f), 0f, 180f, false, o)
                canvas.drawArc(RectF(cx, ny + 0.5f, cx + 4f, ny + 4.5f), 0f, 180f, false, o)
            }
        }

        // Whiskers
        val w = outline(breed, 0.9f).apply { alpha = 170 }
        for (s in floatArrayOf(-1f, 1f)) {
            canvas.drawLine(cx + s * r * 0.45f, ny + 1f, cx + s * r * 1.15f, ny - 2f, w)
            canvas.drawLine(cx + s * r * 0.45f, ny + 3f, cx + s * r * 1.2f, ny + 3.5f, w)
        }
        stroke.alpha = 255
    }
}
