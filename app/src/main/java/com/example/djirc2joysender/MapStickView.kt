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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * 测试页用的虚拟摇杆：
 *  - 正方形外框（画在控件中央的正方形区域内）
 *  - 里面一个圆环 + 一个小方块作为“摇杆头”
 *  - 手指拖到哪，方块就到哪，超出圆环会被夹在边缘
 *  - 松手回中；lockY = true（穿越机模式）时 Y 轴锁在原地不回中，只回 X 轴
 */
class MapStickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var label: String = "左摇杆"
        set(value) {
            field = value
            invalidate()
        }

    var accent: Int = Color.parseColor("#4DA3FF")
        set(value) {
            field = value
            thumbPaint.color = value
            travelPaint.color = value
            invalidate()
        }

    /** 穿越机模式：松手后 Y 轴保持不动，只有 X 轴回中 */
    var lockY: Boolean = false
        set(value) {
            val turnedOff = field && !value
            field = value
            if (turnedOff) {
                x = 0f
                y = 0f
                notifyChange()
            }
            invalidate()
        }

    /**
     * 更真实的物理 RC2 摇杆（测试页设置里开关）：
     * 开启后松手不是瞬间回中，而是像真实 RC2 的弹簧摇杆一样「弹回去」——
     * 回中时会有一点过冲再稳定在中心。
     */
    var springBack: Boolean = false
        set(value) {
            field = value
            if (!value) stopSpring()
        }

    var onChange: ((Float, Float) -> Unit)? = null

    private var x = 0f
    private var y = 0f
    private var dragging = false

    // ---- 弹簧回弹动画（欠阻尼：松手 → 回中 → 反向过冲一点 → 稳定在中心）----
    private var springing = false
    private var velX = 0f
    private var velY = 0f
    private var lastStepNs = 0L
    private val springStep = object : Runnable {
        override fun run() {
            if (!springing) return
            val now = System.nanoTime()
            if (lastStepNs == 0L) lastStepNs = now
            var dt = (now - lastStepNs) / 1_000_000_000f
            lastStepNs = now
            if (dt > 0.05f) dt = 0.05f
            if (dt <= 0f) dt = 0.008f

            // 质量=1 的弹簧：a = -k*x - c*v；k=420、c=14 → 约 3.3Hz、欠阻尼（能看到回弹 + 过冲）
            val k = 420f
            val c = 14f
            var acc = -k * x - c * velX
            velX += acc * dt
            x += velX * dt
            if (x > 1f) { x = 1f; velX = 0f }
            if (x < -1f) { x = -1f; velX = 0f }

            if (!lockY) {
                acc = -k * y - c * velY
                velY += acc * dt
                y += velY * dt
                if (y > 1f) { y = 1f; velY = 0f }
                if (y < -1f) { y = -1f; velY = 0f }
            } else {
                // 穿越机模式：Y 轴锁定，只回弹 X 轴
                velY = 0f
            }

            val settledX = abs(x) < 0.004f && abs(velX) < 0.03f
            val settledY = lockY || (abs(y) < 0.004f && abs(velY) < 0.03f)
            if (settledX) { x = 0f; velX = 0f }
            if (settledY && !lockY) { y = 0f; velY = 0f }
            notifyChange()
            invalidate()
            if (settledX && settledY) {
                springing = false
                return
            }
            postOnAnimation(this)
        }
    }

    private fun stopSpring() {
        springing = false
        removeCallbacks(springStep)
    }

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#101822") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#253444")
        strokeWidth = 1.4f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#2C3C4E")
        strokeWidth = 1.4f * density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#1F2C3A")
        strokeWidth = 1f * density
    }
    private val travelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val thumbInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EAF2FF") }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8B98AB") }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9FB0C6")
        textAlign = Paint.Align.RIGHT
    }
    private val lockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFC24D")
        textAlign = Paint.Align.LEFT
    }

    fun reset() {
        stopSpring()
        x = 0f
        y = 0f
        dragging = false
        notifyChange()
        invalidate()
    }

    private fun notifyChange() {
        onChange?.invoke(x, y)
    }

    private fun square(w: Float, h: Float): RectF {
        val size = min(w, h) - 3f * density
        val cx = w / 2f
        val cy = h / 2f
        return RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
    }

    private fun ringRadius(box: RectF): Float =
        min(box.width(), box.height()) / 2f - 24f * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val box = square(w, h)
        val corner = 16f * density
        canvas.drawRoundRect(box, corner, corner, bgPaint)
        canvas.drawRoundRect(box, corner, corner, borderPaint)

        labelPaint.textSize = 11f * scaled
        canvas.drawText(label, box.left + 12f * density, box.top + 18f * density, labelPaint)

        val cx = box.centerX()
        val cy = box.centerY() + 4f * density
        val r = ringRadius(box)
        if (r <= 0f) return

        canvas.drawCircle(cx, cy, r, ringPaint)
        canvas.drawLine(cx - r, cy, cx + r, cy, crossPaint)
        canvas.drawLine(cx, cy - r, cx, cy + r, crossPaint)
        canvas.drawCircle(cx, cy, r * 0.5f, crossPaint)

        val tx = cx + x * r
        val ty = cy + y * r
        if (dragging || x != 0f || y != 0f) {
            canvas.drawLine(cx, cy, tx, ty, travelPaint)
        }

        val half = 13f * density
        val thumb = RectF(tx - half, ty - half, tx + half, ty + half)
        canvas.drawRoundRect(thumb, 6f * density, 6f * density, thumbPaint)
        val inner = 6f * density
        canvas.drawRoundRect(
            RectF(tx - inner, ty - inner, tx + inner, ty + inner),
            3f * density, 3f * density, thumbInner
        )

        valuePaint.textSize = 10f * scaled
        canvas.drawText(
            String.format(Locale.US, "X%+.2f  Y%+.2f", x, y),
            box.right - 12f * density, box.bottom - 8f * density, valuePaint
        )

        if (lockY) {
            lockPaint.textSize = 10f * scaled
            canvas.drawText(
                "Y 锁定",
                box.left + 76f * density, box.top + 18f * density, lockPaint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val box = square(w, h)
        val cx = box.centerX()
        val cy = box.centerY() + 4f * density
        val r = ringRadius(box)
        if (r <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) stopSpring()
                dragging = true
                var dx = event.x - cx
                var dy = event.y - cy
                val distance = hypot(dx, dy)
                if (distance > r && distance > 0f) {
                    dx = dx / distance * r
                    dy = dy / distance * r
                }
                x = (dx / r).coerceIn(-1f, 1f)
                y = (dy / r).coerceIn(-1f, 1f)
                notifyChange()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (springBack && (x != 0f || y != 0f || lockY)) {
                    // 更真实的物理 RC2 摇杆：松手后弹簧回弹（不是瞬间回中）
                    velX = 0f
                    velY = 0f
                    lastStepNs = 0L
                    springing = true
                    removeCallbacks(springStep)
                    postOnAnimation(springStep)
                } else {
                    stopSpring()
                    x = 0f
                    if (!lockY) y = 0f
                    notifyChange()
                    invalidate()
                }
                return true
            }
        }
        return true
    }
}