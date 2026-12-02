package com.hamada.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** الكرة المضيئة اللي بتتحرك مع صوتك (زي سيري). */
class OrbView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state = State.IDLE
    var level = 0f

    private var shown = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val startNs = System.nanoTime()
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val colors = intArrayOf(
        0xFF7B5CFF.toInt(), 0xFF22D3EE.toInt(), 0xFFFF4FA3.toInt(), 0xFF4F7BFF.toInt()
    )

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (width == 0 || height == 0) return
        val t = (System.nanoTime() - startNs) / 1e9f
        val cx = width / 2f
        val cy = height / 2f
        val base = min(width, height) * 0.30f

        val target = when (state) {
            State.LISTENING -> 0.08f + level * 0.9f
            State.SPEAKING -> 0.3f + 0.35f * abs(sin(t * 7f)) * abs(sin(t * 3.3f))
            State.THINKING -> 0.22f + 0.12f * sin(t * 4f)
            State.IDLE -> 0.05f + 0.03f * sin(t * 1.5f)
        }
        shown += (target - shown) * 0.18f
        val speed = when (state) {
            State.THINKING -> 2.8f
            State.LISTENING -> 1.4f
            State.SPEAKING -> 1.7f
            State.IDLE -> 0.5f
        }

        // هالة خارجية
        paint.xfermode = null
        val haloR = base * 1.9f * (1f + shown * 0.35f)
        paint.shader = RadialGradient(
            cx, cy, haloR, intArrayOf(0x447B5CFF, 0x00000000), null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, haloR, paint)

        // الكور الملونة
        val layer = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        paint.xfermode = screen
        for (i in colors.indices) {
            val ang = t * speed * (0.7f + 0.25f * i) + i * 1.57f
            val off = base * (0.14f + 0.24f * shown)
            val x = cx + cos(ang) * off
            val y = cy + sin(ang * 1.3f) * off
            val r = base * (0.92f + 0.07f * sin(t * 2.2f + i) + 0.38f * shown)
            val col = colors[i]
            paint.shader = RadialGradient(
                x, y, r,
                intArrayOf(col, (col and 0x00FFFFFF) or 0x66000000, col and 0x00FFFFFF),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.drawCircle(x, y, r, paint)
        }
        c.restoreToCount(layer)

        // القلب الأبيض
        paint.xfermode = null
        val coreR = base * (0.45f + 0.15f * shown)
        paint.shader = RadialGradient(
            cx, cy, coreR,
            intArrayOf(0xEEFFFFFF.toInt(), 0x33FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, coreR, paint)

        postInvalidateOnAnimation()
    }
}
