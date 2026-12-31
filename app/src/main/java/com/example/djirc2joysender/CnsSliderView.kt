package com.example.djirc2joysender

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CNS 档位滑条（C — N — S 三档，带自动吸附）
 *
 *  - 栏上标出 C（左）、N（中）、S（右）三个档位
 *  - 手指左右拖，滑块跟着走：向右 = 往 S 档，向左 = 往 C 档
 *  - 吸附：拖动时滑块离某一档 <= SNAP_ZONE 就直接吸到该档并输出该档；
 *          松手时不管在哪，也会自动吸到最近的一档（没滑到 S 但接近 S → 自动调到 S 档，输出 S）
 *  - 档位变化时回调 onChange(0=C, 1=N, 2=S)
 */
class CnsSliderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onChange: ((Int) -> Unit)? = null

    /** 当前档位：0=C 1=N 2=S */
    var gear: Int = CnsConfig.GEAR_N
        private set

    /** 滑块位置：0=C 1=N 2=S（拖动过程中是连续的） */
    private var pos: Float = 1f

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity

    private val gearColors = intArrayOf(
        Color.parseColor("#4DA3FF"),   // C
        Color.parseColor("#57D9A3"),   // N
        Color.parseColor("#FFC24D")    // S
    )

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
    private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B3B4D") }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFFFF") }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8B98AB") }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun setGear(value: Int, notify: Boolean = false) {
        val g = value.coerceIn(0, 2)
        val changed = g != gear
        gear = g
        pos = g.toFloat()
        invalidate()
        if (notify && changed) onChange?.invoke(gear)
    }

    private fun trackLeft() = 30f * density
    private fun trackRight() = width - 30f * density
    private fun gearX(g: Int) = trackLeft() + (trackRight() - trackLeft()) * g / 2f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val box = RectF(1.5f * density, 1.5f * density, w - 1.5f * density, h - 1.5f * density)
        val corner = 14f * density
        canvas.drawRoundRect(box, corner, corner, bgPaint)
        canvas.drawRoundRect(box, corner, corner, borderPaint)

        titlePaint.textSize = 11f * scaled
        canvas.drawText("CNS 档位", box.left + 12f * density, box.top + 17f * density, titlePaint)

        val active = gearColors[gear]
        valuePaint.textSize = 11f * scaled
        valuePaint.color = active
        canvas.drawText(
            "当前 " + CnsConfig.GEAR_NAMES[gear],
            box.right - 12f * density, box.top + 17f * density, valuePaint
        )

        val cy = box.top + box.height() * 0.64f
        val left = trackLeft()
        val right = trackRight()
        if (right <= left) return

        canvas.drawLine(left, cy, right, cy, trackPaint)

        val bx = left + (right - left) * (pos / 2f)
        fillPaint.color = active
        canvas.drawLine(left, cy, bx, cy, fillPaint)

        // 三个档位标尺 + 字母（C / N / S 都标明，当前档位高亮放大）
        for (g in 0..2) {
            val gx = gearX(g)
            val on = g == gear
            stopPaint.color = if (on) gearColors[g] else Color.parseColor("#2B3B4D")
            canvas.drawCircle(gx, cy, (if (on) 4f else 3f) * density, stopPaint)

            gearPaint.textSize = (if (on) 15f else 11f) * scaled
            gearPaint.color = if (on) gearColors[g] else Color.parseColor("#6E7B8C")
            gearPaint.isFakeBoldText = on
            canvas.drawText(CnsConfig.GEAR_NAMES[g], gx, cy - 16f * density, gearPaint)
        }

        // 滑块
        knobPaint.color = active
        canvas.drawCircle(bx, cy, 12f * density, knobPaint)
        canvas.drawCircle(bx - 3f * density, cy - 3f * density, 3.5f * density, knobInner)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0) return false
        val left = trackLeft()
        val right = trackRight()
        if (right <= left) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val raw = ((event.x - left) / ((right - left) / 2f)).coerceIn(0f, 2f)
                val nearest = raw.roundToInt().coerceIn(0, 2)
                val snapped = abs(raw - nearest) <= SNAP_ZONE
                pos = if (snapped) nearest.toFloat() else raw
                val g = bandOf(pos)
                if (g != gear) {
                    gear = g
                    onChange?.invoke(g)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // 松手：自动吸到最近的一档
                val g = pos.roundToInt().coerceIn(0, 2)
                pos = g.toFloat()
                if (g != gear) {
                    gear = g
                    onChange?.invoke(g)
                }
                invalidate()
                return true
            }
        }
        return true
    }

    private fun bandOf(v: Float): Int = when {
        v < 0.5f -> 0
        v < 1.5f -> 1
        else -> 2
    }

    companion object {
        /** 离某个档位多近就直接吸附（单位：档位间距；0.30 = 离 S 还差 30% 以内就吸到 S） */
        private const val SNAP_ZONE = 0.30f
    }
}