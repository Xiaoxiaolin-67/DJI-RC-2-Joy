package com.example.djirc2joysender

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.util.Locale

/**
 * 测试页用的虚拟波轮：
 *  - 长方形轨道 + 一个球
 *  - 手指左右拖，球跟着走，向右为正、向左为负
 *  - 松手回到中间（0）
 */
class MapWheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var label: String = "左波轮"
        set(value) {
            field = value
            invalidate()
        }

    var accent: Int = Color.parseColor("#FFC24D")
        set(value) {
            field = value
            ballPaint.color = value
            fillPaint.color = value
            invalidate()
        }

    var onChange: ((Float) -> Unit)? = null

    var value: Float = 0f
        private set

    private var dragging = false

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#101822") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#253444")
        strokeWidth = 1.4f * density
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#1E2A38")
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val ballInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFF6E5") }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8B98AB") }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9FB0C6")
        textAlign = Paint.Align.RIGHT
    }

    fun reset() {
        value = 0f
        dragging = false
        onChange?.invoke(value)
        invalidate()
    }

    private fun trackGeom(): FloatArray {
        val box = RectF(
            1.5f * density, 1.5f * density,
            width - 1.5f * density, height - 1.5f * density
        )
        val left = box.left + 16f * density
        val right = box.right - 16f * density
        val cy = box.top + box.height() * 0.66f
        return floatArrayOf(left, right, cy)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val box = RectF(1.5f * density, 1.5f * density, w - 1.5f * density, h - 1.5f * density)
        val corner = 14f * density
        canvas.drawRoundRect(box, corner, corner, bgPaint)
        canvas.drawRoundRect(box, corner, corner, borderPaint)

        labelPaint.textSize = 11f * scaled
        canvas.drawText(label, box.left + 12f * density, box.top + 17f * density, labelPaint)

        valuePaint.textSize = 10f * scaled
        canvas.drawText(
            String.format(Locale.US, "%+.2f", value),
            box.right - 12f * density, box.top + 17f * density, valuePaint
        )

        val g = trackGeom()
        val left = g[0]
        val right = g[1]
        val cy = g[2]
        val cx = (left + right) / 2f

        canvas.drawLine(left, cy, right, cy, trackPaint)
        val bx = cx + value * ((right - left) / 2f)
        canvas.drawLine(cx, cy, bx, cy, fillPaint)

        canvas.drawCircle(bx, cy, 9f * density, ballPaint)
        canvas.drawCircle(bx - 2f * density, cy - 2f * density, 3f * density, ballInner)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0) return false
        val g = trackGeom()
        val left = g[0]
        val right = g[1]
        val cx = (left + right) / 2f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                dragging = true
                val v = ((event.x - cx) / ((right - left) / 2f)).coerceIn(-1f, 1f)
                value = v
                onChange?.invoke(value)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                value = 0f
                onChange?.invoke(value)
                invalidate()
                return true
            }
        }
        return true
    }
}