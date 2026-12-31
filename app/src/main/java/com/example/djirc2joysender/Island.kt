package com.example.djirc2joysender

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 灵动岛（仿苹果灵动岛）—— v0.1.2 更新：设置里可选「简洁 / 详细」两种模式
 *
 * 状态小点（三种状态各用一个颜色的小点，亮 = 开启 / 灰 = 关闭）：
 *   🟢 监听       绿 #22C55E
 *   🔵 开始发送   蓝 #3B82F6
 *   🟠 测试发送   橙 #F59E0B
 *   关闭 = 深灰 #475569
 *
 * 简洁模式（默认）：
 *   - 和原来一样：开启 / 关闭监听、开始 / 停止发送时展开显示文字提示，约 2.4 秒后收起；
 *   - 展开时同时显示上面的彩色小点，一眼看出哪个开着；
 *   - 收起时：有服务开着就显示对应颜色的小点，全部关闭（软件里没启动任何服务）就只是一条纯黑胶囊，不显示点。
 *
 * 详细模式：
 *   - 收起时同样显示彩色小点（全部关闭时是纯黑胶囊）；
 *   - 点一下灵动岛会展开：显示三个小点 + 「监听 / 发送 / 测试」三个按钮；
 *   - 直接点灵动岛上的按钮就能 开启 / 关闭 监听、开始 / 停止发送、测试发送（再点灵动岛或再点一下可收起）；
 *   - 按钮颜色代表开/关：亮色 = 开着，灰色 = 关着。
 */
object Island {

    const val STYLE_SOLID = "solid"   // 纯色黑色
    const val STYLE_GLASS = "glass"   // 玻璃

    const val MODE_SIMPLE = "simple"  // 简洁
    const val MODE_DETAIL = "detail"  // 详细

    private const val PREFS = "rc2_prefs"
    private const val KEY_ENABLED = "island_enabled"
    private const val KEY_STYLE = "island_style"
    private const val KEY_MODE = "island_mode"
    private const val KEY_UNLOCKED_UNTIL = "island_unlocked_until"
    private const val KEY_UNLOCK_TYPE = "island_unlock_type"

    // 状态点 / 按钮颜色
    private val COLOR_ON_LISTEN = 0xFF22C55E.toInt() // 绿：监听
    private val COLOR_ON_SEND = 0xFF3B82F6.toInt()   // 蓝：开始发送
    private val COLOR_ON_TEST = 0xFFF59E0B.toInt()   // 橙：测试发送
    private val COLOR_OFF = 0xFF475569.toInt()       // 灰：关闭

    private val main = Handler(Looper.getMainLooper())

    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var lp: WindowManager.LayoutParams? = null
    private var attached = false
    private var collapseTask: Runnable? = null

    // 灵动岛上的控件
    private var dotRow: LinearLayout? = null
    private var dotListen: View? = null
    private var dotSend: View? = null
    private var dotTest: View? = null
    private var label: TextView? = null
    private var btnRow: LinearLayout? = null
    private var btnListen: TextView? = null
    private var btnSend: TextView? = null
    private var btnTest: TextView? = null

    // 当前三个服务的状态（默认全部关闭；App 进程重启后自动回到 false）
    @Volatile private var stListen = false
    @Volatile private var stSend = false
    @Volatile private var stTest = false

    private var detailExpanded = false
    private var message = ""
    private var messageShowing = false

    // 详细模式下点灵动岛上的按钮 → 由 MainActivity / TestCommActivity 真正去执行
    var onToggleListen: (() -> Unit)? = null
    var onToggleSend: (() -> Unit)? = null
    var onToggleTest: (() -> Unit)? = null

    // ---------------- 状态存取 ----------------

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 激活到期时间戳（毫秒）：Long.MAX_VALUE = 永久 */
    fun unlockedUntil(c: Context): Long = sp(c).getLong(KEY_UNLOCKED_UNTIL, 0L)

    /** 激活类型名字：永久 / 一年 / 一个月 / 一周 / 一天 */
    fun unlockType(c: Context): String = sp(c).getString(KEY_UNLOCK_TYPE, "") ?: ""

    /** 是否已激活且没过期 */
    fun isUnlocked(c: Context): Boolean {
        val until = unlockedUntil(c)
        if (until == Long.MAX_VALUE) return true
        return until > System.currentTimeMillis()
    }

    /**
     * 用兑换码解锁：按码对应的有效期从当前时间重新算到期时间。
     * 兑换码永久有效、可以重复使用（不消耗），每次输入都按这个码的有效期重新计时。
     */
    fun unlock(c: Context, rc: Codes.RedeemCode): String {
        val now = System.currentTimeMillis()
        val newUntil = if (rc.durationMs >= Long.MAX_VALUE / 2) Long.MAX_VALUE else now + rc.durationMs
        sp(c).edit().putLong(KEY_UNLOCKED_UNTIL, newUntil).putString(KEY_UNLOCK_TYPE, rc.label).apply()
        return describe(rc.label, newUntil)
    }

    /** 「一年（有效期至 2027-12-19 20:30）」这种描述文字 */
    fun describe(type: String, until: Long): String {
        val name = type.ifEmpty { "已激活" }
        if (until == Long.MAX_VALUE) return "$name（永久有效）"
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return "$name（有效期至 ${f.format(Date(until))}）"
    }

    /** 设置页「状态：…」那一行用的文字：未激活 / 已过期 / 已激活 · 有效期描述 */
    fun stateText(c: Context): String {
        val until = unlockedUntil(c)
        if (until > 0L && isUnlocked(c)) return "已激活 · " + describe(unlockType(c), until)
        if (until > 0L && until != Long.MAX_VALUE) return "已过期（请重新输入兑换码）"
        return "未激活（请先输入兑换码）"
    }

    fun isEnabled(c: Context): Boolean = sp(c).getBoolean(KEY_ENABLED, false)

    fun setEnabled(c: Context, on: Boolean) {
        sp(c).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    fun style(c: Context): String = sp(c).getString(KEY_STYLE, STYLE_SOLID) ?: STYLE_SOLID

    fun setStyle(c: Context, s: String) {
        sp(c).edit().putString(KEY_STYLE, s).apply()
        if (attached) applyStyle(c.applicationContext)
    }

    /** 显示模式：简洁 / 详细 */
    fun mode(c: Context): String = sp(c).getString(KEY_MODE, MODE_SIMPLE) ?: MODE_SIMPLE

    fun setMode(c: Context, m: String) {
        sp(c).edit().putString(KEY_MODE, m).apply()
        if (m != MODE_DETAIL) detailExpanded = false
        if (attached) main.post { applyUi(c.applicationContext) }
    }

    // ---------------- 三个服务的状态（亮小点用） ----------------

    /** 更新状态并刷新灵动岛；传 null 表示这一项不变 */
    fun updateStates(c: Context, listening: Boolean? = null, sending: Boolean? = null, testing: Boolean? = null) {
        if (listening != null) stListen = listening
        if (sending != null) stSend = sending
        if (testing != null) stTest = testing
        if (attached) main.post { applyUi(c.applicationContext) }
    }

    private fun dp(c: Context, v: Int): Int =
        (v * c.resources.displayMetrics.density + 0.5f).toInt()

    // ---------------- 显示 / 隐藏 ----------------

    /** 已开启 + 已激活（未过期） + 有悬浮窗权限 → 显示；过期了顺便把开关关掉、浮窗收掉 */
    fun ensureStarted(c: Context) {
        if (!isUnlocked(c)) {
            if (isEnabled(c)) {
                setEnabled(c, false)
                stop(c)
            }
            return
        }
        if (!isEnabled(c)) return
        if (!Settings.canDrawOverlays(c)) return
        if (!attached) start(c)
    }

    /** 添加最上方的灵动岛浮层（收起状态） */
    fun start(c: Context) {
        if (attached) return
        val ctx = c.applicationContext
        if (!Settings.canDrawOverlays(ctx)) return
        try {
            val w = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val box = FrameLayout(ctx)

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }

            // 三个状态小点
            val dRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val dotSize = dp(ctx, 8)
            fun addDot(): View {
                val d = View(ctx)
                d.background = circleDrawable(COLOR_OFF)
                val lpDot = LinearLayout.LayoutParams(dotSize, dotSize)
                lpDot.setMargins(dp(ctx, 3), 0, dp(ctx, 3), 0)
                dRow.addView(d, lpDot)
                return d
            }
            val dL = addDot()
            val dS = addDot()
            val dT = addDot()
            col.addView(dRow)

            // 提示文字（简洁模式展开显示；详细模式短暂提示）
            val tv = TextView(ctx).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 13f
                maxLines = 1
                includeFontPadding = false
                text = ""
                visibility = View.GONE
            }
            col.addView(tv)

            // 详细模式展开后的三个按钮：监听 / 发送 / 测试
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            fun addBtn(text: String): TextView {
                val b = TextView(ctx)
                b.text = text
                b.textSize = 11f
                b.gravity = Gravity.CENTER
                b.setTextColor(Color.WHITE)
                b.setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
                b.background = pillDrawable(COLOR_OFF)
                val lpBtn = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lpBtn.setMargins(dp(ctx, 4), 0, dp(ctx, 4), 0)
                row.addView(b, lpBtn)
                return b
            }
            val bL = addBtn("监听")
            val bS = addBtn("发送")
            val bT = addBtn("测试")
            val rowLp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            rowLp.topMargin = dp(ctx, 4)
            col.addView(row, rowLp)

            box.addView(
                col,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )

            val p = WindowManager.LayoutParams(
                dp(ctx, 96), dp(ctx, 28),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.y = statusBarHeight(ctx) + dp(ctx, 6)

            w.addView(box, p)
            wm = w
            root = box
            lp = p
            dotRow = dRow
            dotListen = dL
            dotSend = dS
            dotTest = dT
            label = tv
            btnRow = row
            btnListen = bL
            btnSend = bS
            btnTest = bT
            attached = true

            // 详细模式：点灵动岛展开 / 收起
            box.setOnClickListener {
                if (mode(ctx) == MODE_DETAIL) {
                    detailExpanded = !detailExpanded
                    applyUi(ctx)
                }
            }
            // 展开后的三个按钮：直接开关对应服务
            bL.setOnClickListener { onToggleListen?.invoke() }
            bS.setOnClickListener { onToggleSend?.invoke() }
            bT.setOnClickListener { onToggleTest?.invoke() }

            applyStyle(ctx)
            applyUi(ctx)
        } catch (_: Throwable) {
            attached = false
        }
    }

    /** 移除灵动岛浮层 */
    fun stop(c: Context) {
        collapseTask?.let { main.removeCallbacks(it) }
        collapseTask = null
        val w = wm
        val v = root
        if (attached && w != null && v != null) {
            try {
                w.removeView(v)
            } catch (_: Throwable) {
            }
        }
        attached = false
        root = null
        lp = null
        wm = null
        dotRow = null
        dotListen = null
        dotSend = null
        dotTest = null
        label = null
        btnRow = null
        btnListen = null
        btnSend = null
        btnTest = null
        detailExpanded = false
        messageShowing = false
        message = ""
    }

    // ---------------- 样式与界面刷新 ----------------

    private fun makeBg(c: Context): GradientDrawable {
        val d = c.resources.displayMetrics.density
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.orientation = GradientDrawable.Orientation.TOP_BOTTOM
        if (style(c) == STYLE_GLASS) {
            // 玻璃：半透明烟灰渐变 + 亮边（Android 12+ 再叠一层背景模糊）
            g.colors = intArrayOf(Color.parseColor("#B83A4A5E"), Color.parseColor("#991A222E"))
            g.setStroke((1.2f * d).toInt().coerceAtLeast(1), Color.parseColor("#80FFFFFF"))
        } else {
            // 纯色黑色
            g.colors = intArrayOf(Color.parseColor("#FF0B0B0C"), Color.parseColor("#FF000000"))
            g.setStroke((1f * d).toInt().coerceAtLeast(1), Color.parseColor("#1FFFFFFF"))
        }
        g.cornerRadius = 999f * d
        return g
    }

    private fun circleDrawable(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun pillDrawable(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.cornerRadius = 999f
        g.setColor(color)
        return g
    }

    private fun applyStyle(c: Context) {
        val w = wm ?: return
        val box = root ?: return
        val p = lp ?: return
        box.background = makeBg(c)
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                if (style(c) == STYLE_GLASS) p.setBlurBehindRadius(dp(c, 24))
                else p.setBlurBehindRadius(0)
            } catch (_: Throwable) {
            }
        }
        try {
            w.updateViewLayout(box, p)
        } catch (_: Throwable) {
        }
    }

    /** 按「模式 + 三个状态 + 是否展开 + 是否有提示文字」重排灵动岛窗口大小和内容 */
    private fun applyUi(c: Context) {
        if (!attached) return
        val w = wm ?: return
        val box = root ?: return
        val p = lp ?: return
        val detail = mode(c) == MODE_DETAIL
        val anyOn = stListen || stSend || stTest
        val expanded = detail && detailExpanded
        val showingMsg = messageShowing && message.isNotEmpty()

        // 三个小点颜色：亮 = 对应服务开着，灰 = 关着
        dotListen?.background = circleDrawable(if (stListen) COLOR_ON_LISTEN else COLOR_OFF)
        dotSend?.background = circleDrawable(if (stSend) COLOR_ON_SEND else COLOR_OFF)
        dotTest?.background = circleDrawable(if (stTest) COLOR_ON_TEST else COLOR_OFF)

        // 小点：全部关闭且没展开 / 没提示时隐藏 —— 只显示一条纯黑胶囊
        dotRow?.visibility = if (anyOn || expanded || showingMsg) View.VISIBLE else View.GONE

        if (expanded) {
            // 详细模式展开：小点 + 三个可直接开关的按钮
            label?.visibility = View.GONE
            btnRow?.visibility = View.VISIBLE
            btnListen?.background = pillDrawable(if (stListen) COLOR_ON_LISTEN else COLOR_OFF)
            btnSend?.background = pillDrawable(if (stSend) COLOR_ON_SEND else COLOR_OFF)
            btnTest?.background = pillDrawable(if (stTest) COLOR_ON_TEST else COLOR_OFF)
            btnListen?.text = if (stListen) "监听 开" else "监听 关"
            btnSend?.text = if (stSend) "发送 开" else "发送 关"
            btnTest?.text = if (stTest) "测试 开" else "测试 关"
            p.width = dp(c, 232)
            p.height = WindowManager.LayoutParams.WRAP_CONTENT
        } else if (showingMsg) {
            // 简洁模式 / 详细模式短暂提示：小点 + 文字
            label?.text = message
            label?.visibility = View.VISIBLE
            btnRow?.visibility = View.GONE
            p.width = dp(c, 264)
            p.height = dp(c, 42)
        } else {
            // 收起：黑色胶囊（有服务开着时带彩色小点；全都关着时只是纯黑，不显示点）
            label?.visibility = View.GONE
            btnRow?.visibility = View.GONE
            p.width = dp(c, 96)
            p.height = dp(c, 28)
        }

        // 只有详细模式才让灵动岛可点击（简洁模式不挡下面应用的操作）
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!detail) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        p.flags = flags

        try {
            w.updateViewLayout(box, p)
        } catch (_: Throwable) {
        }
    }

    // ---------------- 展开提示 ----------------

    /**
     * 展开显示一句提示，约 2.4 秒后自动收回。
     * 未开启 / 未激活 / 没有悬浮窗权限时静默忽略（不影响原来的操作）。
     */
    fun notifyState(c: Context, msg: String) {
        if (!isEnabled(c) || !isUnlocked(c)) return
        if (!Settings.canDrawOverlays(c)) return
        if (!attached) start(c)
        val ctx = c.applicationContext
        main.post {
            if (!attached) return@post
            try {
                message = msg
                messageShowing = true
                applyUi(ctx)
                collapseTask?.let { main.removeCallbacks(it) }
                val task = Runnable {
                    if (!attached) return@Runnable
                    messageShowing = false
                    message = ""
                    applyUi(ctx)
                }
                collapseTask = task
                main.postDelayed(task, 2400L)
            } catch (_: Throwable) {
            }
        }
    }

    private fun statusBarHeight(c: Context): Int {
        val id = c.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) c.resources.getDimensionPixelSize(id) else dp(c, 24)
    }
}