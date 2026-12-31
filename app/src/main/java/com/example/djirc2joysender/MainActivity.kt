package com.example.djirc2joysender

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * 大疆 RC2 摇杆 -> 电脑虚拟手柄
 *
 * 本版（0.1.3）改动：
 *   1. 去掉大疆 MSDK（不再打包 DJI SDK / 不再使用 AppKey），安装包大幅减小；
 *   2. 改用 RC2 本机 127.0.0.1:40007 摇杆通道（和悟3模拟器 RC2 版同一条通道，走 Rc331Input）；
 *   3. 原有 UDP / WiFi / 蓝牙手柄输出、映射、灵动岛等功能不变。
 */
class MainActivity : AppCompatActivity() {

    // ---------------- 视图 ----------------
    private lateinit var etIp: EditText
    private lateinit var etPort: EditText
    private lateinit var btnToggle: Button
    private lateinit var btnTest: Button
    private lateinit var btnListen: Button
    private lateinit var btnMapping: Button
    private lateinit var cbMouse: CheckBox
    private lateinit var cbInvertY: CheckBox
    private lateinit var tvStatus: TextView
    private lateinit var tvDevice: TextView
    private lateinit var tvValues: TextView
    private lateinit var tvLog: TextView
    private lateinit var tvPrompt: TextView

    // ---------------- 可视化 ----------------
    private lateinit var stickLeft: StickView
    private lateinit var stickRight: StickView
    private lateinit var wheelLeft: StickView
    private lateinit var wheelRight: StickView

    @Volatile private var wheelL = 0f
    @Volatile private var wheelR = 0f
    @Volatile private var lastWheelL = -2f
    @Volatile private var lastWheelR = -2f

    // ---------------- 映射状态 ----------------
    private val axisSlots = arrayOf("lx", "ly", "rx", "ry", "wl", "wr")

    private var axisLx = MotionEvent.AXIS_X
    private var axisLy = MotionEvent.AXIS_Y
    private var axisRx = MotionEvent.AXIS_Z
    private var axisRy = MotionEvent.AXIS_RZ
    private var axisWl = -1
    private var axisWr = -1

    private var learnAxisKey: String? = null
    private val lastAxes = FloatArray(64)
    private var lastAutoBindMs = 0L

    // 按键：C1 / C2 / 半按拍照 / 全按拍照 / 录像 / 返航 / CNS
    private val keyLabels = arrayOf("C1", "C2", "半按拍照", "全按拍照", "录像", "返航", "CNS")
    private val keyDefaults = intArrayOf(
        -1, -1,
        KeyEvent.KEYCODE_FOCUS,
        KeyEvent.KEYCODE_CAMERA,
        -1, -1, -1
    )
    private val keyCodes = IntArray(7) { keyDefaults[it] }
    private val keyPressed = BooleanArray(7)
    private val keyChips = arrayOfNulls<TextView>(7)
    private var learnKeyIndex = -1

    @Volatile private var lastButtonMask = -1

    // ---------------- 轴值 ----------------
    @Volatile private var axisLX = 0f
    @Volatile private var axisLY = 0f
    @Volatile private var axisRX = 0f
    @Volatile private var axisRY = 0f

    @Volatile private var mouseMode = false
    @Volatile private var invertY = false

    /** 一键内八：System.currentTimeMillis() 小于这个值期间，发送线程改发内八固定值；过了自动松手 */
    @Volatile private var cscUntilMs = 0L
    private val uiHandler = Handler(Looper.getMainLooper())

    // ---------------- 监听开关 ----------------
    @Volatile private var listening = false

    /** 切后台前是开着的 → 回前台自动恢复；冷启动永远是关闭 */
    private var autoResume = false

    // ---------------- 发送 ----------------
    @Volatile private var running = false
    private var socket: DatagramSocket? = null
    private var sender: Thread? = null
    private var targetAddr: InetAddress? = null
    private var targetPort = 8080

    // WiFi 输出（TCP）：长连接 + 断线自动重连
    @Volatile private var tcpSocket: Socket? = null
    @Volatile private var tcpOut: OutputStream? = null

    // ---------------- 输出信号（UDP / 手柄输出=蓝牙 HID）----------------
    @Volatile private var outputMode = OutputConfig.MODE_UDP
    private var hid: BtHidGamepad? = null

    private val logs = ArrayList<String>()
    @Volatile private var sentCount = 0
    @Volatile private var lastError = ""
    @Volatile private var joyEventSeen = false

    private val rc331 = Rc331Input()

    /** 记录进入页面时的语言 / 主题；从设置页回来看见变了就 recreate 让整页文字 / 颜色生效 */
    private var appliedLang = ""
    private var appliedTheme = ""

    /** RC331 摇杆数据节流刷新界面用 */
    @Volatile private var lastRc331UiMs = 0L

    // ---------------- 高级功能（VIP）缓存：onCreate / onResume 里刷新 ----------------
    @Volatile private var proDead = 0.06f
    @Volatile private var proSens = 1f
    @Volatile private var proCurve = 0
    @Volatile private var proInvX = false
    @Volatile private var proWSens = 1f
    @Volatile private var proWInv = false
    @Volatile private var proHz = 50
    @Volatile private var proVib = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        // 主题（v0.1.4）：按当前主题重绘整页颜色
        AppTheme.apply(this)
        appliedLang = AppLang.get(this)
        appliedTheme = AppTheme.get(this).id

        etIp = findViewById(R.id.etIp)
        etPort = findViewById(R.id.etPort)
        btnToggle = findViewById(R.id.btnToggle)
        btnTest = findViewById(R.id.btnTest)
        btnListen = findViewById(R.id.btnListen)
        btnMapping = findViewById(R.id.btnMapping)
        cbMouse = findViewById(R.id.cbMouse)
        cbInvertY = findViewById(R.id.cbInvertY)
        tvStatus = findViewById(R.id.tvStatus)
        tvDevice = findViewById(R.id.tvDevice)
        tvValues = findViewById(R.id.tvValues)
        tvLog = findViewById(R.id.tvLog)
        tvPrompt = findViewById(R.id.tvPrompt)

        stickLeft = findViewById(R.id.stickLeft)
        stickRight = findViewById(R.id.stickRight)
        wheelLeft = findViewById(R.id.wheelLeft)
        wheelRight = findViewById(R.id.wheelRight)

        stickLeft.title = AppLang.tr(this, "左摇杆")
        stickLeft.accent = Color.parseColor("#FF5A5A")
        stickRight.title = AppLang.tr(this, "右摇杆")
        stickRight.accent = Color.parseColor("#4DA3FF")
        wheelLeft.title = AppLang.tr(this, "左波轮")
        wheelLeft.accent = Color.parseColor("#FFC24D")
        wheelLeft.wheel = true
        wheelRight.title = AppLang.tr(this, "右波轮")
        wheelRight.accent = Color.parseColor("#57D9A3")
        wheelRight.wheel = true

        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        etIp.setText(sp.getString(KEY_IP, DEFAULT_IP))
        etPort.setText(sp.getInt(KEY_PORT, DEFAULT_PORT).toString())
        // 首次启动把默认 IP 落盘，测试通信页直接可读
        if (!sp.contains(KEY_IP)) {
            sp.edit()
                .putString(KEY_IP, DEFAULT_IP)
                .putInt(KEY_PORT, DEFAULT_PORT)
                .apply()
        }
        cbMouse.isChecked = sp.getBoolean(KEY_MOUSE, false)
        mouseMode = cbMouse.isChecked
        invertY = PadConfig.isInvertY(this)
        cbInvertY.isChecked = invertY
        loadAxes(sp)
        loadKeyCodes()
        bindKeyChips()

        cbMouse.setOnCheckedChangeListener { _, v -> mouseMode = v }
        cbInvertY.setOnCheckedChangeListener { _, v ->
            invertY = v
            PadConfig.setInvertY(this, v)
        }

        // 高级功能（VIP）参数：死区 / 灵敏度 / 曲线 / X 轴反向 / 波轮 / 发送频率 / 震动 + 摇杆大小透明度
        loadPro()
        applyStickLook()

        btnToggle.setOnClickListener { if (!running) startSend() else stopSend() }
        btnTest.setOnClickListener { sendTestPacket() }
        btnListen.setOnClickListener { if (listening) stopListening(true) else startListening(true) }
        btnMapping.setOnClickListener { showMappingDialog() }
        findViewById<Button>(R.id.btnTestComm).setOnClickListener {
            startActivity(Intent(this, TestCommActivity::class.java))
        }
        findViewById<Button>(R.id.btnChangelog).setOnClickListener {
            AppChangelog.show(this)
        }
        // 主页最下面的「设置」：新开一个独立设置页（输出信号 + CNS 键设置），退出即回首页
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        // 主页「下载最新版」：原生弹窗「选择下载源」→ 123 云盘
        findViewById<Button>(R.id.btnDownload).setOnClickListener {
            showDownloadDialog()
        }
        // 主页「一键内八」：仅 DJI FPV 虚拟飞行用（打内八 → 保持约 1.2 秒 → 自动松手）
        findViewById<Button>(R.id.btnCsc).setOnClickListener {
            triggerCsc()
        }
        // 主页底部「输入兑换码 / 激活码」：输入灵动岛兑换码
        findViewById<Button>(R.id.btnRedeem).setOnClickListener {
            showRedeemDialog()
        }

        bindRc331()
        refreshDevices()
        renderKeyChips()
        renderValues()
        updateListenUi()
        tvStatus.text = "未开始发送"
        addLog("就绪：先填电脑 IP 和端口，再点“启用监听”，最后点“开始发送到电脑”")
        addLog("映射：点「映射设置」→ 选一项 → 按提示动一下遥控器")
        addLog("虚拟测试：点「通信测试 / 手动测试 / 手柄测试」，横屏拖摇杆即发虚拟数据")
        addLog("输出信号：主界面最下面「设置」里可选 UDP / 手柄输出（蓝牙 HID）/ WiFi（TCP）")

        // 英语模式：把整页静态中文按字典替换成英文（XML 原文不用改）
        AppLang.applyTree(window.decorView)

        // 首次启动 / 每次更新后的首次启动（v0.1.4 新流程）：
        // 语言选择（中英同显）→ 激活码验证 → 主题选择（黑白系列）→ 备注弹窗 → 更新日志
        Onboarding.run(this)
    }

    /** 首页「输入兑换码 / 激活码」按钮：先选是灵动岛兑换码，还是高级功能 VIP 激活码（两套码不通用） */
    private fun showRedeemDialog() {
        val items = arrayOf(
            AppLang.t(this, "灵动岛兑换码（解锁灵动岛）", "Dynamic Island redeem code (unlock the island)"),
            AppLang.t(this, "高级功能 VIP 激活码（解锁高级功能）", "VIP activation code (unlock advanced features)")
        )
        AlertDialog.Builder(this, R.style.DarkDialog)
            .setTitle(AppLang.t(this, "选择要输入的码", "Choose code type"))
            .setItems(items) { _, which ->
                if (which == 0) {
                    CodeDialogs.showRedeem(this) { desc ->
                        toast("兑换成功：灵动岛已解锁 · $desc")
                        addLog("兑换成功：灵动岛已解锁 · $desc（到「设置」里打开灵动岛开关）")
                    }
                } else {
                    CodeDialogs.showVip(this) { desc ->
                        toast("高级功能已激活 · $desc")
                        addLog("高级功能已激活 · $desc（到「设置 → 高级功能」里使用）")
                    }
                }
            }
            .setNegativeButton(AppLang.t(this, "取消", "Cancel"), null)
            .show()
    }

    // ================= 高级功能（VIP） =================

    /** 从 rc2_prefs 缓存一份高级参数到字段里（读取线程直接用字段，不再每帧读 SharedPreferences） */
    private fun loadPro() {
        proDead = ProConfig.deadZone(this)
        proSens = ProConfig.sensitivity(this)
        proCurve = ProConfig.curve(this)
        proInvX = ProConfig.invertX(this)
        proWSens = ProConfig.wheelSens(this)
        proWInv = ProConfig.wheelInvert(this)
        proHz = ProConfig.sendHz(this)
        proVib = ProConfig.vibrate(this)
    }

    /** 摇杆和按键布局（VIP）：摇杆 / 波轮视图的大小 + 透明度 */
    private fun applyStickLook() {
        val sc = ProConfig.stickSize(this) / 100f
        val al = ProConfig.stickAlpha(this) / 100f
        for (v in arrayOf(stickLeft, stickRight, wheelLeft, wheelRight)) {
            v.scaleX = sc
            v.scaleY = sc
            v.alpha = al
        }
    }

    /** 声音和震动反馈（VIP）：按键按下时短震一下 */
    private fun buzz() {
        if (!Vip.isPro(this) || !proVib) return
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator ?: return
            vib.vibrate(android.os.VibrationEffect.createOneShot(18L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) {
        }
    }

    // ================= 监听开关 =================

    private fun startListening(fromUser: Boolean) {
        if (listening) return
        listening = true
        if (fromUser) autoResume = true
        // 本版：不再用大疆 MSDK，改为连接 RC2 本机 127.0.0.1:40007（和悟3模拟器同一条通道）
        rc331.start()
        updateListenUi()
        tvStatus.text = AppLang.t(this, "监听已开启", "Listening")
        addLog("监听开启：读取 RC2 本机 40007 摇杆通道")
        Island.updateStates(this, listening = true)
        if (fromUser) Island.notifyState(this, "监听已开启")
    }

    private fun stopListening(fromUser: Boolean) {
        if (!listening) {
            updateListenUi()
            return
        }
        listening = false
        rc331.stop()
        cancelLearn()
        axisLX = 0f; axisLY = 0f; axisRX = 0f; axisRY = 0f
        wheelL = 0f; wheelR = 0f
        keyPressed.fill(false)
        lastButtonMask = -1
        lastWheelL = -2f
        lastWheelR = -2f
        renderValues()
        renderKeyChips()
        if (fromUser) autoResume = false
        updateListenUi()
        tvStatus.text = AppLang.t(this, "监听已关闭（点“启用监听”才开始读取）", "Listening stopped (tap Enable Listening to read)")
        addLog("监听已关闭，停止读取遥控器")
        Island.updateStates(this, listening = false)
        if (fromUser) Island.notifyState(this, "监听已关闭")
    }

    private fun updateListenUi() {
        btnListen.text = if (listening) AppLang.t(this, "关闭监听", "Stop Listening")
        else AppLang.t(this, "启用监听", "Enable Listening")
        btnListen.backgroundTintList = ColorStateList.valueOf(
            if (listening) Color.parseColor("#22C55E") else AppTheme.get(this).accent
        )
        if (!listening) hidePrompt()
    }

    private fun bindRc331() {
        rc331.onSticks = { s ->
            if (listening) {
                applyRc331Sticks(s)
            }
        }
        // v0.1.4：PUSH 帧里的按键（录像 / 拍照全按 / 半按 / 返航）+ 两个波轮
        rc331.onControls = { keys, wl, wr ->
            if (listening) {
                applyRc331Controls(keys, wl, wr)
            }
        }
        rc331.onState = { text ->
            runOnUiThread {
                addLog(text)
                // 只更新底部设备状态里的最后一行，不覆盖「检测到 N 个输入设备」那段
                refreshDevices()
            }
        }
    }

    /**
     * RC331 摇杆帧（已在 Rc331Input 里换算成 -1..1，顺序 [左X, 左Y, 右X, 右Y]）。
     * 与 HID 通道共用同一组 axisLX/LY/RX/RY，发送线程照常 50 次/秒发给电脑。
     */
    private fun applyRc331Sticks(s: FloatArray) {
        // 高级摇杆参数（VIP）：死区 / 曲线 / 灵敏度 / X 轴反向；没激活时就是默认值（死区 0.06、线性、灵敏度 1）
        val invX = if (proInvX) -1f else 1f
        val vx = ProConfig.shape(s[0], proDead, proCurve, proSens) * invX
        val vy = ProConfig.shape(s[1], proDead, proCurve, proSens)
        val vrx = ProConfig.shape(s[2], proDead, proCurve, proSens) * invX
        val vry = ProConfig.shape(s[3], proDead, proCurve, proSens)
        axisLX = smooth(axisLX, vx)
        axisLY = smooth(axisLY, vy)
        axisRX = smooth(axisRX, vrx)
        axisRY = smooth(axisRY, vry)
        if (!joyEventSeen) {
            joyEventSeen = true
            runOnUiThread {
                addLog("已收到 RC2 本机摇杆数据（127.0.0.1:40007）")
                tvDevice.text = "RC2 摇杆通道：已收到数据"
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastRc331UiMs >= 50) {
            lastRc331UiMs = now
            runOnUiThread { if (listening) renderValues() }
        }
    }

    /**
     * RC331 PUSH 帧里的按键 + 波轮（v0.1.4 新增，读取线程回调）。
     *  - keys 掩码（Rc331Input.KEY_*）→ 对应主界面 7 个按键格里的 半按拍照(2) / 全按拍照(3) / 录像(4) / 返航(5)；
     *    C1 / C2 / CNS 三个格子留给实体按键映射（40007 协议里没有这几个键）。
     *  - wl / wr 是左 / 右波轮（-1..1，中心 0），和摇杆一样做死区 + 平滑后写进 wheelL / wheelR，
     *    发送线程（UDP / WiFi / 蓝牙 HID）会自动带上。
     */
    private fun applyRc331Controls(keys: Int, wl: Float, wr: Float) {
        var changed = false
        fun setKey(index: Int, pressed: Boolean) {
            if (keyPressed[index] != pressed) {
                keyPressed[index] = pressed
                changed = true
                if (pressed) buzz()
            }
        }
        setKey(2, (keys and Rc331Input.KEY_HALF) != 0)
        setKey(3, (keys and Rc331Input.KEY_SHOT) != 0)
        setKey(4, (keys and Rc331Input.KEY_RECORD) != 0)
        setKey(5, (keys and Rc331Input.KEY_RTH) != 0)

        // 高级波轮映射（VIP）：灵敏度 + 反向
        val wDir = if (proWInv) -1f else 1f
        wheelL = smooth(wheelL, (dead(wl, 0.05f) * proWSens * wDir).coerceIn(-1f, 1f))
        wheelR = smooth(wheelR, (dead(wr, 0.05f) * proWSens * wDir).coerceIn(-1f, 1f))

        if (changed) {
            runOnUiThread { renderKeyChips() }
        }
    }

    // ================= 映射设置弹窗 =================

    private fun axisNameOf(key: String) = when (key) {
        "lx" -> "左摇杆 X"
        "ly" -> "左摇杆 Y"
        "rx" -> "右摇杆 X"
        "ry" -> "右摇杆 Y"
        "wl" -> "左波轮"
        else -> "右波轮"
    }

    private fun axisOf(key: String) = when (key) {
        "lx" -> axisLx
        "ly" -> axisLy
        "rx" -> axisRx
        "ry" -> axisRy
        "wl" -> axisWl
        else -> axisWr
    }

    private fun setAxisOf(key: String, axis: Int) {
        when (key) {
            "lx" -> axisLx = axis
            "ly" -> axisLy = axis
            "rx" -> axisRx = axis
            "ry" -> axisRy = axis
            "wl" -> axisWl = axis
            "wr" -> axisWr = axis
        }
    }

    private fun axisLabel(axis: Int) = if (axis < 0) "未绑定" else "轴 $axis"
    private fun keyLabel(code: Int) =
        if (code < 0) "未绑定" else KeyEvent.keyCodeToString(code).replace("KEYCODE_", "")

    private fun showMappingDialog() {
        val items = ArrayList<String>()
        axisSlots.forEach { items.add("摇杆 / 波轮　${axisNameOf(it)}　（当前 ${axisLabel(axisOf(it))}）") }
        keyLabels.forEachIndexed { i, name ->
            items.add("按 键　$name　（当前 ${keyLabel(keyCodes[i])}）")
        }

        AlertDialog.Builder(this, R.style.DarkDialog)
            .setTitle("映射设置｜选一项开始识别")
            .setItems(items.toTypedArray()) { _, which ->
                if (which < axisSlots.size) {
                    startLearnAxis(axisSlots[which])
                } else {
                    startLearnKey(which - axisSlots.size)
                }
            }
            .setNeutralButton("取消学习") { _, _ -> cancelLearn() }
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun startLearnAxis(key: String) {
        if (!listening) {
            toast("先点“启用监听”，再选映射")
            return
        }
        learnKeyIndex = -1
        learnAxisKey = key
        showPrompt("请拨动 ${axisNameOf(key)}")
        tvStatus.text = "学习中：请拨动 ${axisNameOf(key)}（推到底）"
        addLog("学习中：请拨动 ${axisNameOf(key)}")
        renderKeyChips()
    }

    private fun startLearnKey(index: Int) {
        if (!listening) {
            toast("先点“启用监听”，再选映射")
            return
        }
        learnAxisKey = null
        learnKeyIndex = index
        showPrompt("请按 ${keyLabels[index]}")
        tvStatus.text = "学习中：请按实体「${keyLabels[index]}」"
        addLog("学习中：请按实体「${keyLabels[index]}」键")
        renderKeyChips()
    }

    private fun cancelLearn() {
        learnAxisKey = null
        learnKeyIndex = -1
        hidePrompt()
        renderKeyChips()
    }

    private fun showPrompt(text: String) {
        tvPrompt.text = text
        tvPrompt.visibility = View.VISIBLE
    }

    private fun hidePrompt() {
        tvPrompt.visibility = View.GONE
    }

    // ================= 轴映射 =================

    private fun loadAxes(sp: android.content.SharedPreferences) {
        axisLx = sp.getInt("ax_lx", MotionEvent.AXIS_X)
        axisLy = sp.getInt("ax_ly", MotionEvent.AXIS_Y)
        axisRx = sp.getInt("ax_rx", MotionEvent.AXIS_Z)
        axisRy = sp.getInt("ax_ry", MotionEvent.AXIS_RZ)
        axisWl = sp.getInt("ax_wl", -1)
        axisWr = sp.getInt("ax_wr", -1)
    }

    private fun saveAxes() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("ax_lx", axisLx)
            .putInt("ax_ly", axisLy)
            .putInt("ax_rx", axisRx)
            .putInt("ax_ry", axisRy)
            .putInt("ax_wl", axisWl)
            .putInt("ax_wr", axisWr)
            .apply()
    }

    private fun bindAxis(key: String, axis: Int) {
        setAxisOf(key, axis)
        learnAxisKey = null
        hidePrompt()
        saveAxes()
        tvStatus.text = "已绑定 ${axisNameOf(key)} → 轴 $axis"
        addLog("已绑定 ${axisNameOf(key)} → 轴 $axis")
    }

    private fun snapshotAxes(ev: MotionEvent) {
        for (i in 0 until 64) {
            lastAxes[i] = ev.getAxisValue(i)
        }
    }

    private fun pickChangedAxis(ev: MotionEvent): Int {
        var best = -1
        var bestDelta = 0f
        for (i in 0 until 64) {
            val d = abs(ev.getAxisValue(i) - lastAxes[i])
            if (d > bestDelta) {
                bestDelta = d
                best = i
            }
        }
        return if (bestDelta >= 0.3f) best else -1
    }

    /** 第一次拨波轮时自动认轴 */
    private fun autoBindWheel(ev: MotionEvent) {
        if (axisWl >= 0 && axisWr >= 0) return
        val now = System.currentTimeMillis()
        if (now - lastAutoBindMs < 800) return

        var best = -1
        var bestDelta = 0f
        for (i in 0 until 64) {
            if (i == axisLx || i == axisLy || i == axisRx || i == axisRy) continue
            if (i == MotionEvent.AXIS_HAT_X || i == MotionEvent.AXIS_HAT_Y) continue
            val d = abs(ev.getAxisValue(i) - lastAxes[i])
            if (d > bestDelta) {
                bestDelta = d
                best = i
            }
        }
        if (best < 0 || bestDelta < 0.35f) return

        if (axisWl < 0) {
            axisWl = best
            addLog("自动绑定 左波轮 → 轴 $best")
        } else if (axisWr < 0 && best != axisWl) {
            axisWr = best
            addLog("自动绑定 右波轮 → 轴 $best")
        }
        lastAutoBindMs = now
        saveAxes()
    }

    private fun dead(v: Float, zone: Float): Float =
        if (abs(v) < zone) 0f else v.coerceIn(-1f, 1f)

    private fun smooth(prev: Float, target: Float): Float {
        var out = prev + (target - prev) * 0.5f
        if (abs(out) < 0.012f) out = 0f
        return out
    }

    // ================= 按键 =================

    private fun bindKeyChips() {
        keyChips[0] = findViewById(R.id.btnKeyC1)
        keyChips[1] = findViewById(R.id.btnKeyC2)
        keyChips[2] = findViewById(R.id.btnKeyShotHalf)
        keyChips[3] = findViewById(R.id.btnKeyShotFull)
        keyChips[4] = findViewById(R.id.btnKeyRecord)
        keyChips[5] = findViewById(R.id.btnKeyRth)
        keyChips[6] = findViewById(R.id.btnKeyCns)
    }

    private fun loadKeyCodes() {
        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for (i in keyCodes.indices) {
            keyCodes[i] = sp.getInt("key_$i", keyDefaults[i])
        }
    }

    private fun saveKeyCodes() {
        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (i in keyCodes.indices) {
            sp.putInt("key_$i", keyCodes[i])
        }
        sp.apply()
    }

    private fun renderKeyChips() {
        val d = resources.displayMetrics.density
        for (i in keyChips.indices) {
            val chip = keyChips[i] ?: continue
            val bound = keyCodes[i] >= 0
            val pressed = keyPressed[i]
            val learning = learnKeyIndex == i
            val bg = GradientDrawable()
            bg.cornerRadius = 10f * d
            when {
                pressed -> bg.setColor(Color.parseColor("#22C55E"))
                learning -> {
                    bg.setColor(Color.parseColor("#2E2408"))
                    bg.setStroke((2 * d).toInt(), Color.parseColor("#FFC24D"))
                }
                bound -> bg.setColor(Color.parseColor("#E9EFF7"))
                else -> {
                    bg.setColor(Color.parseColor("#171F2B"))
                    bg.setStroke((1 * d).toInt(), Color.parseColor("#33414F"))
                }
            }
            chip.background = bg
            chip.setTextColor(
                when {
                    pressed -> Color.parseColor("#04210F")
                    learning -> Color.parseColor("#FFC24D")
                    bound -> Color.parseColor("#101A24")
                    else -> Color.parseColor("#6E7B8C")
                }
            )
            chip.text = AppLang.tr(this, keyLabels[i])
        }
    }

    private fun currentButtonMask(): Int {
        var mask = 0
        for (i in keyPressed.indices) {
            if (keyPressed[i]) mask = mask or (1 shl i)
        }
        return mask
    }

    private fun handlePadKey(event: KeyEvent): Boolean {
        val kc = event.keyCode
        if (kc == KeyEvent.KEYCODE_BACK || kc == KeyEvent.KEYCODE_HOME ||
            kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN
        ) return false
        if (!listening) return false

        val dev = event.device ?: return false
        val src = dev.sources
        val fromPad = (src and InputDevice.SOURCE_GAMEPAD) != 0 ||
                (src and InputDevice.SOURCE_JOYSTICK) != 0 ||
                !dev.isVirtual
        if (!fromPad) return false

        if (learnKeyIndex >= 0 && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val name = keyLabels[learnKeyIndex]
            keyCodes[learnKeyIndex] = kc
            learnKeyIndex = -1
            hidePrompt()
            saveKeyCodes()
            renderKeyChips()
            tvStatus.text = "已绑定 $name（keyCode $kc）"
            addLog("已绑定 $name → keyCode $kc")
            return true
        }

        val idx = keyCodes.indexOf(kc)
        if (idx >= 0) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) {
                    keyPressed[idx] = true
                    buzz()
                    renderKeyChips()
                    addLog("按下 ${keyLabels[idx]}（keyCode $kc）")
                }
            } else if (event.action == KeyEvent.ACTION_UP) {
                keyPressed[idx] = false
                renderKeyChips()
                addLog("松开 ${keyLabels[idx]}")
            }
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            addLog("未绑定按键 keyCode=$kc（到“映射设置”里绑定）")
        }
        return false
    }

    // ================= 发送 =================

    private fun startSend() {
        outputMode = OutputConfig.get(this)
        if (outputMode == OutputConfig.MODE_WIFI) {
            // WiFi 输出（TCP）：同一 WiFi 下用 TCP 长连接把同一套文本数据包发给电脑
            startWifiSend()
            return
        }
        if (outputMode == OutputConfig.MODE_HID) {
            startHidSend()
            return
        }
        val ipText = etIp.text.toString().trim().replace(" ", "")
        if (ipText.isEmpty()) {
            addLog("请先填电脑的局域网 IP，例如 192.168.1.151")
            tvStatus.text = "缺少目标 IP"
            return
        }
        val port = etPort.text.toString().trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            addLog("端口不合法，应为 1-65535")
            tvStatus.text = "端口不合法"
            return
        }
        val addr = try {
            InetAddress.getByName(ipText)
        } catch (e: Exception) {
            addLog("IP 解析失败：$ipText")
            tvStatus.text = "IP 解析失败"
            return
        }
        val sock = try {
            DatagramSocket()
        } catch (e: Exception) {
            addLog("创建 UDP 失败：${e.message}")
            tvStatus.text = "创建 UDP 失败"
            return
        }

        targetAddr = addr
        targetPort = port
        socket = sock
        sentCount = 0
        lastError = ""
        lastButtonMask = -1
        lastWheelL = -2f
        lastWheelR = -2f

        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_IP, ipText)
            .putInt(KEY_PORT, port)
            .putBoolean(KEY_MOUSE, cbMouse.isChecked)
            .putBoolean(KEY_INVERT_Y, cbInvertY.isChecked)
            .apply()

        running = true
        btnToggle.text = AppLang.t(this, "停止发送", "Stop Sending")
        etIp.isEnabled = false
        etPort.isEnabled = false
        // 连接和网络优化（VIP）：UDP 发送频率 20 / 50 / 100 次/秒，没激活就是 50 次/秒
        val sendHz = if (Vip.isPro(this)) proHz else 50
        tvStatus.text = "发送中 → $ipText:$port"
        addLog("开始发送到 $ipText:$port（$sendHz 次/秒）")
        Island.updateStates(this, sending = true)
        Island.notifyState(this, "开始发送到电脑")

        sender = thread(name = "rc2-udp-sender") {
            val intervalNs = 1_000_000_000L / sendHz.toLong()
            var next = System.nanoTime()
            var tick = 0
            while (running) {
                if (mouseMode) {
                    axisLX *= 0.85f
                    axisLY *= 0.85f
                    axisRX *= 0.85f
                    axisRY *= 0.85f
                }
                // 一键内八：保持时间内改发内八固定值（左摇杆右下 + 右摇杆左下），到时自动松手
                val csc = System.currentTimeMillis() < cscUntilMs
                val lxSend = if (csc) PadConfig.CSC_LX else axisLX
                val rxSend = if (csc) PadConfig.CSC_RX else axisRX
                val lyBase = if (csc) PadConfig.CSC_LY else axisLY
                val ryBase = if (csc) PadConfig.CSC_RY else axisRY
                val ly = if (invertY) -lyBase else lyBase
                val ry = if (invertY) -ryBase else ryBase
                val ok = sendPacket(lxSend, ly, rxSend, ry)
                if (!ok) {
                    running = false
                    break
                }
                val mask = currentButtonMask()
                if (mask != lastButtonMask) {
                    lastButtonMask = mask
                    sendButtonPacket(mask)
                }
                if (abs(wheelL - lastWheelL) > 0.004f || abs(wheelR - lastWheelR) > 0.004f) {
                    lastWheelL = wheelL
                    lastWheelR = wheelR
                    sendAuxPacket(String.format(Locale.US, "W,%.3f,%.3f", wheelL, wheelR))
                }
                sentCount++
                tick++
                if (tick % 5 == 0) runOnUiThread { renderValues() }
                next += intervalNs
                val sleep = next - System.nanoTime()
                if (sleep > 0) {
                    try {
                        Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt())
                    } catch (_: InterruptedException) {
                    }
                } else {
                    next = System.nanoTime()
                }
            }
        }
    }

    /** WiFi 输出（TCP）：和 UDP 相同的目标地址 / 文本协议，但走 TCP 长连接，断线每 1.5 秒自动重连 */
    private fun startWifiSend() {
        val ipText = etIp.text.toString().trim().replace(" ", "")
        if (ipText.isEmpty()) {
            addLog("请先填电脑的局域网 IP，例如 192.168.1.151")
            tvStatus.text = "缺少目标 IP"
            return
        }
        val port = etPort.text.toString().trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            addLog("端口不合法，应为 1-65535")
            tvStatus.text = "端口不合法"
            return
        }
        val addr = try {
            InetAddress.getByName(ipText)
        } catch (e: Exception) {
            addLog("IP 解析失败：$ipText")
            tvStatus.text = "IP 解析失败"
            return
        }

        targetAddr = addr
        targetPort = port
        sentCount = 0
        lastError = ""
        lastButtonMask = -1
        lastWheelL = -2f
        lastWheelR = -2f

        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_IP, ipText)
            .putInt(KEY_PORT, port)
            .putBoolean(KEY_MOUSE, cbMouse.isChecked)
            .putBoolean(KEY_INVERT_Y, cbInvertY.isChecked)
            .apply()

        running = true
        btnToggle.text = AppLang.t(this, "停止发送", "Stop Sending")
        etIp.isEnabled = false
        etPort.isEnabled = false
        // 连接和网络优化（VIP）：WiFi（TCP）同样可调发送频率
        val sendHz = if (Vip.isPro(this)) proHz else 50
        tvStatus.text = "WiFi（TCP）连接中 → $ipText:$port"
        addLog("WiFi 输出：正在连接 $ipText:$port（TCP，$sendHz 次/秒，断线自动重连）")
        Island.updateStates(this, sending = true)
        Island.notifyState(this, "开始发送到电脑（WiFi）")

        sender = thread(name = "rc2-wifi-sender") {
            val intervalNs = 1_000_000_000L / sendHz.toLong()
            var next = System.nanoTime()
            var tick = 0
            var lastNote = ""
            while (running) {
                var out = tcpOut
                if (out == null) {
                    // 还没连上：尝试连接（超时 2 秒），失败就等 1.5 秒再试
                    try {
                        val s = Socket()
                        s.tcpNoDelay = true
                        s.connect(InetSocketAddress(addr, port), 2000)
                        tcpSocket = s
                        tcpOut = s.getOutputStream()
                        out = tcpOut
                        if (lastNote != "connected") {
                            lastNote = "connected"
                            runOnUiThread {
                                if (running) tvStatus.text = "WiFi 输出中 → $ipText:$port（TCP 已连接）"
                                addLog("WiFi（TCP）已连接 $ipText:$port")
                            }
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "连接失败"
                        try { tcpSocket?.close() } catch (_: Exception) {}
                        tcpSocket = null
                        tcpOut = null
                        if (lastNote != "retry") {
                            lastNote = "retry"
                            runOnUiThread {
                                if (running) tvStatus.text = "WiFi（TCP）连不上 $ipText:$port，正在重试…"
                            }
                        }
                        var waited = 0
                        while (running && waited < 1500) {
                            try { Thread.sleep(100) } catch (_: InterruptedException) {}
                            waited += 100
                        }
                        next = System.nanoTime()
                        continue
                    }
                }

                val os = out ?: continue

                if (mouseMode) {
                    axisLX *= 0.85f
                    axisLY *= 0.85f
                    axisRX *= 0.85f
                    axisRY *= 0.85f
                }
                // 一键内八：保持时间内改发内八固定值，到时自动松手
                val csc = System.currentTimeMillis() < cscUntilMs
                val lxSend = if (csc) PadConfig.CSC_LX else axisLX
                val rxSend = if (csc) PadConfig.CSC_RX else axisRX
                val lyBase = if (csc) PadConfig.CSC_LY else axisLY
                val ryBase = if (csc) PadConfig.CSC_RY else axisRY
                val ly = if (invertY) -lyBase else lyBase
                val ry = if (invertY) -ryBase else ryBase
                var ok = true
                try {
                    os.write(
                        String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f\n", lxSend, ly, rxSend, ry).toByteArray()
                    )
                    os.flush()
                } catch (e: Exception) {
                    ok = false
                    lastError = e.message ?: "发送失败"
                }
                if (!ok) {
                    // 连接断了：关掉，等一会儿重连
                    try { tcpSocket?.close() } catch (_: Exception) {}
                    tcpSocket = null
                    tcpOut = null
                    lastNote = "retry"
                    lastButtonMask = -1
                    lastWheelL = -2f
                    lastWheelR = -2f
                    runOnUiThread { if (running) tvStatus.text = "WiFi（TCP）连接断开，重连中…" }
                    var waited = 0
                    while (running && waited < 800) {
                        try { Thread.sleep(100) } catch (_: InterruptedException) {}
                        waited += 100
                    }
                    next = System.nanoTime()
                    continue
                }

                val mask = currentButtonMask()
                if (mask != lastButtonMask) {
                    lastButtonMask = mask
                    try {
                        os.write("B,$mask\n".toByteArray())
                        os.flush()
                    } catch (_: Exception) {
                    }
                }
                if (abs(wheelL - lastWheelL) > 0.004f || abs(wheelR - lastWheelR) > 0.004f) {
                    lastWheelL = wheelL
                    lastWheelR = wheelR
                    try {
                        os.write(String.format(Locale.US, "W,%.3f,%.3f\n", wheelL, wheelR).toByteArray())
                        os.flush()
                    } catch (_: Exception) {
                    }
                }
                sentCount++
                tick++
                if (tick % 5 == 0) runOnUiThread { renderValues() }
                next += intervalNs
                val sleep = next - System.nanoTime()
                if (sleep > 0) {
                    try {
                        Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt())
                    } catch (_: InterruptedException) {
                    }
                } else {
                    next = System.nanoTime()
                }
            }
            try { tcpSocket?.close() } catch (_: Exception) {}
            tcpSocket = null
            tcpOut = null
        }
    }

    private fun stopSend() {
        running = false
        lastButtonMask = -1
        try { tcpSocket?.close() } catch (_: Exception) {}
        tcpSocket = null
        tcpOut = null
        try {
            sender?.join(500)
        } catch (_: Exception) {
        }
        sender = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        try {
            hid?.stop()
        } catch (_: Exception) {
        }
        hid = null
        btnToggle.text = AppLang.t(this, "开始发送到电脑", "Start Sending to PC")
        etIp.isEnabled = true
        etPort.isEnabled = true
        tvStatus.text = "已停止（共发送 $sentCount 包）"
        addLog("已停止发送，共 $sentCount 包")
        Island.updateStates(this, sending = false)
        Island.notifyState(this, "已停止发送")
    }

    // ================= 一键内八（仅 DJI FPV 虚拟飞行用） =================

    /** 点一下：发送线程在 CSC_HOLD_MS 内改发内八固定值（左摇杆右下 + 右摇杆左下），到时自动松手 */
    private fun triggerCsc() {
        if (!running) {
            addLog("请先点「开始发送到电脑」，再点一键内八")
            toast("请先开始发送，再点一键内八")
            return
        }
        cscUntilMs = System.currentTimeMillis() + PadConfig.CSC_HOLD_MS
        val prevStatus = tvStatus.text.toString()
        tvStatus.text = "一键内八执行中（约 1.2 秒后自动松手）…"
        addLog("一键内八：左摇杆右下 + 右摇杆左下（DJI FPV 虚拟飞行用）")
        uiHandler.postDelayed({
            if (running) tvStatus.text = prevStatus
        }, PadConfig.CSC_HOLD_MS + 60L)
    }

    // ================= 下载最新版（选择下载源） =================

    /**
     * 下载源：GitHub Releases（v0.1.4 新增，最左侧第一个） + 官网 + 123 云盘（提取码 DJIj）
     */
    private fun showDownloadDialog() {
        val d = resources.displayMetrics.density

        // 原生弹窗样式：标题「选择下载源」+ 底下灰色小提示（当前版本 + 版本制作日期）
        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt(), (4 * d).toInt())
            addView(TextView(this@MainActivity).apply {
                text = AppLang.t(this@MainActivity, "选择下载源", "Choose a Download Source")
                textSize = 20f
                setTextColor(Color.parseColor("#E8EDF5"))
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = AppLang.t(
                    this@MainActivity,
                    "当前版本为 ${AppChangelog.VERSION}　·　版本制作日期：${AppChangelog.UPDATE_TIME}",
                    "Current version ${AppChangelog.VERSION}  ·  Build date: ${AppChangelog.UPDATE_TIME}"
                )
                textSize = 13f
                setTextColor(Color.parseColor("#8FA0B8"))
                setPadding(0, (4 * d).toInt(), 0, 0)
            })
        }
        val sources = arrayOf(
            AppLang.t(this, "开源项目　（开源项目下载）", "Open-source Project　(open-source download)"),
            AppLang.t(this, "官网下载　（官网帮我下载）", "Official site　(open in browser)"),
            AppLang.t(this, "123 云盘　（直达下载页）", "123 Pan　(download page)")
        )
        AlertDialog.Builder(this, R.style.DarkDialog)
            .setCustomTitle(titleBox)
            .setItems(sources) { _, which ->
                when (which) {
                    0 -> {
                        if (AppLinks.isPlaceholder()) {
                            toast(
                                AppLang.t(
                                    this,
                                    "GitHub 开源地址还没填：把 AppLinks.GITHUB_USER 改成你的 GitHub 用户名后重新编译",
                                    "GitHub URL not set yet: change AppLinks.GITHUB_USER to your GitHub username and rebuild"
                                )
                            )
                        } else {
                            openDownloadUrl(AppLinks.GITHUB_DOWNLOAD)
                        }
                    }
                    1 -> openDownloadUrl(OFFICIAL_URL)
                    else -> openDownloadUrl(DOWNLOAD_URL)
                }
            }
            .setPositiveButton(AppLang.t(this, "关闭", "Close"), null)
            .show()
    }

    private fun openDownloadUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            addLog("没有可用浏览器，请手动打开：$url")
            toast("没有可用浏览器，链接已写到日志里")
        }
    }

    // ================= 手柄输出（蓝牙 HID） =================

    private fun hasBtPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    private fun startHidSend() {
        if (running) return
        if (!hasBtPermission()) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT
            )
            addLog("需要蓝牙权限才能用手柄输出，请在弹窗里点允许")
            tvStatus.text = "等待蓝牙权限"
            return
        }
        var lastPosted = ""
        val g = BtHidGamepad(this)
        g.onState = { text ->
            if (text != lastPosted) {
                lastPosted = text
                runOnUiThread {
                    addLog(text)
                    tvStatus.text = "手柄输出：$text"
                }
            }
        }
        hid = g
        if (!g.start()) {
            hid = null
            return
        }
        running = true
        sentCount = 0
        btnToggle.text = AppLang.t(this, "停止发送", "Stop Sending")
        etIp.isEnabled = false
        etPort.isEnabled = false
        tvStatus.text = "手柄输出（蓝牙 HID）启动中…"
        addLog("开始手柄输出：手机通过蓝牙 HID 直接当标准手柄")
        Island.updateStates(this, sending = true)
        Island.notifyState(this, "开始手柄输出（HID）")
        val cnsModeNow = CnsConfig.getMode(this)
        val cnsGearNow = CnsConfig.getGear(this)
        sender = thread(name = "rc2-hid-sender") {
            val intervalNs = 20_000_000L
            var next = System.nanoTime()
            var tick = 0
            while (running) {
                // 一键内八：保持时间内改发内八固定值
                val csc = System.currentTimeMillis() < cscUntilMs
                val lxSend = if (csc) PadConfig.CSC_LX else axisLX
                val rxSend = if (csc) PadConfig.CSC_RX else axisRX
                val lyBase = if (csc) PadConfig.CSC_LY else axisLY
                val ryBase = if (csc) PadConfig.CSC_RY else axisRY
                val lyNow = if (invertY) -lyBase else lyBase
                val ryNow = if (invertY) -ryBase else ryBase
                hid?.send(
                    lxSend, lyNow, rxSend, ryNow, wheelL, wheelR,
                    HidMap.buttons(currentButtonMask(), cnsModeNow, cnsGearNow)
                )
                if (mouseMode) {
                    axisLX *= 0.85f
                    axisLY *= 0.85f
                    axisRX *= 0.85f
                    axisRY *= 0.85f
                }
                sentCount++
                tick++
                if (tick % 5 == 0) runOnUiThread { renderValues() }
                next += intervalNs
                val sleep = next - System.nanoTime()
                if (sleep > 0) {
                    try {
                        Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt())
                    } catch (_: InterruptedException) {
                    }
                } else {
                    next = System.nanoTime()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (ok) {
                addLog("已获得蓝牙权限，请再点一次开始发送")
                tvStatus.text = "已获得蓝牙权限，请再点一次开始发送"
            } else {
                addLog("没有蓝牙权限，无法用手柄输出")
            }
        }
    }

    private fun sendPacket(x: Float, y: Float, rx: Float, ry: Float): Boolean {
        val sock = socket ?: return false
        val addr = targetAddr ?: return false
        val payload = String.format(
            Locale.US, "%.3f,%.3f,%.3f,%.3f", x, y, rx, ry
        ).toByteArray()
        return try {
            sock.send(DatagramPacket(payload, payload.size, addr, targetPort))
            true
        } catch (e: Exception) {
            lastError = e.message ?: "发送失败"
            runOnUiThread {
                tvStatus.text = "发送失败：$lastError"
                addLog("发送失败：$lastError")
            }
            false
        }
    }

    private fun sendButtonPacket(mask: Int) {
        val sock = socket ?: return
        val addr = targetAddr ?: return
        val payload = "B,$mask".toByteArray()
        repeat(3) {
            try {
                sock.send(DatagramPacket(payload, payload.size, addr, targetPort))
                Thread.sleep(6)
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
            }
        }
    }

    private fun sendAuxPacket(payload: String) {
        val sock = socket ?: return
        val addr = targetAddr ?: return
        try {
            val data = payload.toByteArray()
            sock.send(DatagramPacket(data, data.size, addr, targetPort))
        } catch (_: Exception) {
        }
    }

    private fun sendTestPacket() {
        val ipText = etIp.text.toString().trim().replace(" ", "")
        val port = etPort.text.toString().trim().toIntOrNull() ?: DEFAULT_PORT
        if (ipText.isEmpty()) {
            addLog("先填电脑 IP 再测试")
            return
        }
        thread {
            var s: DatagramSocket? = null
            try {
                val addr = InetAddress.getByName(ipText)
                s = DatagramSocket()
                val payload = "0.000,0.000,0.000,0.000".toByteArray()
                s.send(DatagramPacket(payload, payload.size, addr, port))
                runOnUiThread {
                    addLog("测试包已发出 → $ipText:$port，去电脑看脚本有没有打印")
                    tvStatus.text = "测试包已发出 → $ipText:$port"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addLog("测试包发送失败：${e.message}")
                    tvStatus.text = "测试包发送失败"
                }
            } finally {
                try {
                    s?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    // ================= 输入读取 =================

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (handleMotion(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (handleMotion(event)) return true
        return super.onGenericMotionEvent(event)
    }

    private fun handleMotion(ev: MotionEvent): Boolean {
        if (!listening) return false
        val dev = ev.device ?: return false
        val sources = dev.sources

        val isJoy = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
                (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD

        if (isJoy && ev.actionMasked == MotionEvent.ACTION_MOVE) {
            // 学习模式：取变化最大的那根轴
            if (learnAxisKey != null) {
                val picked = pickChangedAxis(ev)
                if (picked >= 0) bindAxis(learnAxisKey!!, picked)
                snapshotAxes(ev)
                return true
            }

            autoBindWheel(ev)

            val hatX = ev.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
            var rawLx = ev.getAxisValue(axisLx)
            var rawLy = ev.getAxisValue(axisLy)
            if (abs(hatX) > 0.01f && abs(rawLx) < 0.01f) rawLx = hatX
            if (abs(hatY) > 0.01f && abs(rawLy) < 0.01f) rawLy = hatY

            var rawRx = ev.getAxisValue(axisRx)
            var rawRy = ev.getAxisValue(axisRy)
            if (axisWl < 0 && axisWr < 0) {
                val rxRaw = ev.getAxisValue(MotionEvent.AXIS_RX)
                val ryRaw = ev.getAxisValue(MotionEvent.AXIS_RY)
                if (abs(rxRaw) > abs(rawRx)) rawRx = rxRaw
                if (abs(ryRaw) > abs(rawRy)) rawRy = ryRaw
            }

            axisLX = smooth(axisLX, dead(rawLx, 0.06f))
            axisLY = smooth(axisLY, dead(rawLy, 0.06f))
            axisRX = smooth(axisRX, dead(rawRx, 0.06f))
            axisRY = smooth(axisRY, dead(rawRy, 0.06f))

            wheelL = if (axisWl >= 0) smooth(wheelL, dead(ev.getAxisValue(axisWl), 0.03f)) else 0f
            wheelR = if (axisWr >= 0) smooth(wheelR, dead(ev.getAxisValue(axisWr), 0.03f)) else 0f

            if (!joyEventSeen) {
                joyEventSeen = true
                val name = dev.name ?: "未知"
                addLog("已捕获摇杆输入：$name")
                tvDevice.text = "摇杆设备：$name（已收到数据）"
            }
            snapshotAxes(ev)
            renderValues()
            return true
        }

        if (mouseMode && (sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE &&
            ev.actionMasked == MotionEvent.ACTION_MOVE
        ) {
            val dx = ev.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
            val dy = ev.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
            axisLX = (axisLX + dx * 0.12f).coerceIn(-1f, 1f)
            axisLY = (axisLY - dy * 0.12f).coerceIn(-1f, 1f)
            renderValues()
            return true
        }

        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) {
            if (handlePadKey(event)) return true
        }
        if (!listening) return super.dispatchKeyEvent(event)

        if (event.repeatCount > 3 && event.action == KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event)
        }
        val v = if (event.action == KeyEvent.ACTION_DOWN) 1f else 0f
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> axisLX = -v
            KeyEvent.KEYCODE_DPAD_RIGHT -> axisLX = v
            KeyEvent.KEYCODE_DPAD_UP -> axisLY = -v
            KeyEvent.KEYCODE_DPAD_DOWN -> axisLY = v
            else -> return super.dispatchKeyEvent(event)
        }
        renderValues()
        return true
    }

    // ================= UI =================

    private fun renderValues() {
        tvValues.text = String.format(
            Locale.US,
            "X %+.2f   Y %+.2f   RX %+.2f   RY %+.2f",
            axisLX, axisLY, axisRX, axisRY
        )

        stickLeft.setValues(axisLX, axisLY)
        stickRight.setValues(axisRX, axisRY)
        wheelLeft.setValues(wheelL, 0f)
        wheelRight.setValues(wheelR, 0f)
    }

    private fun refreshDevices() {
        val en = AppLang.isEn(this)
        val sb = StringBuilder()
        var count = 0
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            val s = d.sources
            val isJoy = (s and InputDevice.SOURCE_JOYSTICK) != 0 ||
                    (s and InputDevice.SOURCE_GAMEPAD) != 0
            val isMouse = (s and InputDevice.SOURCE_MOUSE) != 0
            if (isJoy || isMouse) {
                count++
                sb.append("· ").append(d.name)
                    .append(if (en) (if (isJoy) " (gamepad/stick)" else " (mouse)") else (if (isJoy) "（手柄/摇杆）" else "（鼠标）"))
                    .append("\n")
            }
        }
        val head = if (count == 0) {
            AppLang.t(
                this,
                "未检测到标准手柄设备（RC2 请用「启用监听」走本机 40007 摇杆通道）",
                "No standard gamepad found (for RC2 use Enable Listening to read local port 40007)"
            )
        } else {
            AppLang.t(this, "检测到 $count 个输入设备：", "Detected $count input devices:") + "\n$sb"
        }
        // v0.1.4：补全后的「检测」区 = 输入设备列表 + RC331 连接状态 + 握手/帧计数/最近一帧详细状态
        tvDevice.text = head + "\n" + rc331.statusText + "\n" + rc331.detectionText(this)
    }

    private fun addLog(line: String) {
        logs.add(line)
        while (logs.size > 12) logs.removeAt(0)
        tvLog.text = logs.joinToString("\n")
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    // ================= 生命周期 =================

    override fun onStart() {
        super.onStart()
        if (autoResume && !listening) {
            startListening(false)
            addLog("回到前台，自动恢复监听")
        } else {
            updateListenUi()
        }
    }

    override fun onStop() {
        super.onStop()
        if (listening) {
            autoResume = true
            stopListening(false)
            addLog("切到后台，已自动关闭监听")
        }
    }

    override fun onResume() {
        super.onResume()
        // 设置页里切了语言 / 主题：整页 recreate 让文字和配色都按新的来
        if (AppLang.get(this) != appliedLang || AppTheme.get(this).id != appliedTheme) {
            recreate()
            return
        }
        refreshDevices()
        // 从设置页回来：刷新输出信号（UDP / 手柄输出）和 Y 轴反向（设置页里也能改）
        outputMode = OutputConfig.get(this)
        val inv = PadConfig.isInvertY(this)
        if (cbInvertY.isChecked != inv) cbInvertY.isChecked = inv
        invertY = inv
        // 高级功能（VIP）参数 / 摇杆大小透明度：从设置页改完回来立即生效
        loadPro()
        applyStickLook()
        // 多方案 / 模拟器预设里可能改了 IP、端口、鼠标模式：没在发送时重新读一遍
        if (!running) {
            val mainSp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ipSaved = mainSp.getString(KEY_IP, DEFAULT_IP) ?: DEFAULT_IP
            val portSaved = mainSp.getInt(KEY_PORT, DEFAULT_PORT)
            if (etIp.text.toString() != ipSaved) etIp.setText(ipSaved)
            if (etPort.text.toString() != portSaved.toString()) etPort.setText(portSaved.toString())
            val mm = mainSp.getBoolean(KEY_MOUSE, false)
            if (cbMouse.isChecked != mm) cbMouse.isChecked = mm
            mouseMode = cbMouse.isChecked
        }
        // 灵动岛：已开启的话每次回到首页保证浮窗还在（切后台也在）
        Island.ensureStarted(this)
        // 详细模式下灵动岛上的按钮回调：点一下直接在岛上开关对应服务
        Island.onToggleListen = {
            if (listening) stopListening(true) else startListening(true)
        }
        Island.onToggleSend = {
            if (running) stopSend() else startSend()
        }
        Island.onToggleTest = {
            // 首页没有测试发送：打开「通信测试」页，由那边的开关控制（进去后回调会被测试页接管）
            try {
                startActivity(Intent(this, TestCommActivity::class.java))
            } catch (_: Exception) {
            }
        }
        // 同步当前状态到灵动岛的小点
        Island.updateStates(this, listening = listening, sending = running)
    }

    override fun onDestroy() {
        super.onDestroy()
        // 页面销毁时清掉指向本页的灵动岛按钮回调，避免点到已销毁的页面
        Island.onToggleListen = null
        Island.onToggleSend = null
        Island.onToggleTest = null
        rc331.stop()
        running = false
        try {
            tcpSocket?.close()
        } catch (_: Exception) {
        }
        tcpSocket = null
        tcpOut = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        try {
            hid?.stop()
        } catch (_: Exception) {
        }
        hid = null
    }

    companion object {
        private const val PREFS = "rc2_prefs"
        private const val KEY_IP = "target_ip"
        private const val KEY_PORT = "target_port"
        private const val KEY_MOUSE = "mouse_mode"
        private const val KEY_INVERT_Y = "invert_y"
        private const val DEFAULT_IP = "192.168.1.151"
        private const val DEFAULT_PORT = 8080
        private const val REQ_BT = 8800

        // 123 云盘分享：DJIRC2JoySender
        private const val DOWNLOAD_CODE = "DJIj"
        private const val DOWNLOAD_URL =
            "https://1837732861.share.123pan.cn/123pan/Rp6MTd-W7dUv?pwd=DJIj#"
        // 官网下载地址（v0.1.2 新增，点「官网下载」用浏览器打开）
        private const val OFFICIAL_URL = "https://garnet-falcon-1x9l79.mysxl.cn"
    }
}
