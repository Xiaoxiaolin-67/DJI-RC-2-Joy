package com.example.djirc2joysender

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * 摇杆 / 波轮 的可视化控件：
 *  - wheel = false：画十字准星 + 小球，小球跟随 X/Y（回中即回到中心）
 *  - wheel = true ：只画一条横向轨道 + 小球，小球跟随 X（回中即回到中间）
 */
class StickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "摇杆"
        set(value) {
            field = value
            invalidate()
        }

    var accent: Int = Color.parseColor("#FF5A5A")
        set(value) {
            field = value
            dotPaint.color = value
            progressPaint.color = value
            invalidate()
        }

    var wheel: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var valueX = 0f
    private var valueY = 0f

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111820") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#22303F")
        strokeWidth = 1.4f * density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#2A3949")
        strokeWidth = 1.2f * density
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#1E2A38")
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#33FFFFFF") }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8B98AB") }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9FB0C6")
        textAlign = Paint.Align.RIGHT
    }

    fun setValues(x: Float, y: Float) {
        valueX = x.coerceIn(-1f, 1f)
        valueY = y.coerceIn(-1f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = 14f * density
        val box = RectF(1.5f * density, 1.5f * density, w - 1.5f * density, h - 1.5f * density)
        canvas.drawRoundRect(box, radius, radius, bgPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)

        titlePaint.textSize = 11f * scaled
        canvas.drawText(title, box.left + 12f * density, box.top + 18f * density, titlePaint)

        val area = RectF(
            box.left + 18f * density,
            box.top + 26f * density,
            box.right - 18f * density,
            box.bottom - 16f * density
        )
        if (area.width() <= 0f || area.height() <= 0f) return

        val cx = area.centerX()
        val cy = area.centerY()
        val radiusX = area.width() / 2f
        val radiusY = area.height() / 2f

        if (wheel) {
            // 横向轨道
            canvas.drawLine(area.left + 6f * density, cy, area.right - 6f * density, cy, trackPaint)
            val bx = cx + valueX * (radiusX - 8f * density)
            canvas.drawLine(cx, cy, bx, cy, progressPaint)
            drawBall(canvas, bx, cy)
        } else {
            // 十字准星 + 外圈
            canvas.drawLine(area.left, cy, area.right, cy, gridPaint)
            canvas.drawLine(cx, area.top, cx, area.bottom, gridPaint)
            val r = min(radiusX, radiusY)
            canvas.drawCircle(cx, cy, r, gridPaint)
            canvas.drawCircle(cx, cy, r * 0.45f, gridPaint)

            val bx = cx + valueX * (radiusX - 10f * density)
            val by = cy + valueY * (radiusY - 10f * density)
            canvas.drawLine(cx, cy, bx, by, gridPaint)
            drawBall(canvas, bx, by)
        }

        // 数值
        valuePaint.textSize = 10f * scaled
        val text = if (wheel) {
            String.format(Locale.US, "%+.2f", valueX)
        } else {
            String.format(Locale.US, "X%+.2f  Y%+.2f", valueX, valueY)
        }
        canvas.drawText(text, box.right - 12f * density, box.bottom - 7f * density, valuePaint)

        // 回中提示
        if (abs(valueX) < 0.02f && (!wheel && abs(valueY) < 0.02f)) {
            valuePaint.color = Color.parseColor("#4E5C6D")
            valuePaint.textAlign = Paint.Align.LEFT
            canvas.drawText("回中", box.left + 12f * density, box.bottom - 7f * density, valuePaint)
            valuePaint.color = Color.parseColor("#9FB0C6")
            valuePaint.textAlign = Paint.Align.RIGHT
        }
    }

    private fun drawBall(canvas: Canvas, x: Float, y: Float) {
        val r = 8.5f * density
        glowPaint.color = (accent and 0x00FFFFFF) or 0x40000000
        canvas.drawCircle(x, y, r * 1.9f, glowPaint)
        canvas.drawCircle(x, y, r, dotPaint)
        glowPaint.color = Color.parseColor("#66FFFFFF")
        canvas.drawCircle(x - r * 0.3f, y - r * 0.3f, r * 0.32f, glowPaint)
    }
}

