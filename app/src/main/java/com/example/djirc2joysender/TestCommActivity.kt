package com.example.djirc2joysender

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
 * 测试通信页：横屏 + 虚拟摇杆 + 虚拟波轮 + 功能按键 + 启动开关
 *
 * 只发虚拟数据，不读实体遥控器；协议与 pc/rc2_receiver_v22.py 一致：
 *   摇杆包  lx,ly,rx,ry
 *   波轮包  W,wl,wr
 *   按键包  B,mask   1=C1 2=C2 4=半按拍照 8=全按拍照 16=录像 32=返航 64=CNS
 */
class TestCommActivity : AppCompatActivity() {

    // ---------- 视图 ----------
    private lateinit var tvValues: TextView
    private lateinit var tvWheelValues: TextView
    private lateinit var tvSendState: TextView
    private lateinit var tvTarget: TextView
    private lateinit var lampSend: View
    private lateinit var swSend: SwitchCompat
    private lateinit var stickLeft: MapStickView
    private lateinit var stickRight: MapStickView
    private lateinit var wheelLeft: MapWheelView
    private lateinit var wheelRight: MapWheelView

    // CNS 三种形态（由「设置」决定显示哪一个）
    private lateinit var btnCns: Button
    private lateinit var cnsSplitRow: View
    private lateinit var btnCnsC: Button
    private lateinit var btnCnsN: Button
    private lateinit var btnCnsS: Button
    private lateinit var cnsSlider: CnsSliderView

    // ---------- 当前虚拟值（发送线程读取）----------
    @Volatile private var lx = 0f
    @Volatile private var ly = 0f
    @Volatile private var rx = 0f
    @Volatile private var ry = 0f
    @Volatile private var wl = 0f
    @Volatile private var wr = 0f
    @Volatile private var buttonMask = 0

    /** Y 轴反向（和「设置」页 / 主界面那个勾选共用同一个开关） */
    @Volatile private var invertY = false

    /** 一键内八：System.currentTimeMillis() 小于这个值期间发送内八固定值；过了自动松手 */
    @Volatile private var cscUntilMs = 0L

    // CNS 键形态与当前档位（0=C 1=N 2=S）
    @Volatile private var cnsMode = CnsConfig.MODE_SINGLE
    @Volatile private var cnsGear = CnsConfig.GEAR_N
    private var lastCnsGear = -1

    // ---------- 发送 ----------
    @Volatile private var sending = false
    private var socket: DatagramSocket? = null
    private var sender: Thread? = null
    private var targetAddr: InetAddress? = null
    private var targetPort = 8080

    // WiFi 输出（TCP）：长连接 + 断线自动重连
    @Volatile private var tcpSocket: Socket? = null
    @Volatile private var tcpOut: OutputStream? = null

    // ---------- 输出信号（UDP / 手柄输出=蓝牙 HID）----------
    @Volatile private var outputMode = OutputConfig.MODE_UDP
    private var hid: BtHidGamepad? = null
    @Volatile private var hidState = "未启动"
    private var savedIp = ""
    private var savedPort = DEFAULT_PORT

    private var lastMask = -1
    private var lastWl = -2f
    private var lastWr = -2f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 进入自动横屏
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContentView(R.layout.activity_test_comm)

        tvValues = findViewById(R.id.tvValues)
        tvWheelValues = findViewById(R.id.tvWheelValues)
        tvSendState = findViewById(R.id.tvSendState)
        tvTarget = findViewById(R.id.tvTarget)
        lampSend = findViewById(R.id.lampSend)
        swSend = findViewById(R.id.swSend)
        stickLeft = findViewById(R.id.stickLeft)
        stickRight = findViewById(R.id.stickRight)
        wheelLeft = findViewById(R.id.wheelLeft)
        wheelRight = findViewById(R.id.wheelRight)

        btnCns = findViewById(R.id.btnCns)
        cnsSplitRow = findViewById(R.id.cnsSplitRow)
        btnCnsC = findViewById(R.id.btnCnsC)
        btnCnsN = findViewById(R.id.btnCnsN)
        btnCnsS = findViewById(R.id.btnCnsS)
        cnsSlider = findViewById(R.id.cnsSlider)

        findViewById<TextView>(R.id.tvVersion).text = AppChangelog.VERSION
        findViewById<Button>(R.id.btnChangelog).setOnClickListener { AppChangelog.show(this) }
        // 测试页自己的设置：穿越机模式 + CNS 键设置
        findViewById<Button>(R.id.btnSettings).setOnClickListener { showTestSettings() }
        findViewById<Button>(R.id.btnExit).setOnClickListener { finish() }

        stickLeft.label = "左摇杆"
        stickLeft.accent = Color.parseColor("#4DA3FF")
        stickRight.label = "右摇杆"
        stickRight.accent = Color.parseColor("#57D9A3")
        wheelLeft.label = "左波轮"
        wheelLeft.accent = Color.parseColor("#FFC24D")
        wheelRight.label = "右波轮"
        wheelRight.accent = Color.parseColor("#FF7A7A")

        stickLeft.onChange = { x, y ->
            lx = x
            ly = y
            renderValues()
        }
        stickRight.onChange = { x, y ->
            rx = x
            ry = y
            renderValues()
        }
        wheelLeft.onChange = { v ->
            wl = v
            renderValues()
        }
        wheelRight.onChange = { v ->
            wr = v
            renderValues()
        }

        // 穿越机模式来自「设置」（不在本页主界面上了）
        stickLeft.lockY = CnsConfig.isAcro(this)
        // Y 轴反向：和「设置」页 / 主界面共用同一个开关
        invertY = PadConfig.isInvertY(this)
        // 更真实的物理 RC2 摇杆：松手后弹簧回弹回中（在测试页设置里开关）
        stickLeft.springBack = PadConfig.isPhysicsStick(this)
        stickRight.springBack = PadConfig.isPhysicsStick(this)

        // 一键内八：仅 DJI FPV 虚拟飞行用（打内八 → 保持约 1.2 秒 → 自动松手）
        findViewById<Button>(R.id.btnCsc).setOnClickListener { triggerCsc() }

        swSend.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (!startSending()) {
                    swSend.isChecked = false
                } else {
                    Island.updateStates(this, testing = true)
                    Island.notifyState(this, "测试发送已开启")
                }
            } else {
                val wasSending = sending
                stopSending()
                Island.updateStates(this, testing = false)
                if (wasSending) Island.notifyState(this, "测试发送已关闭")
            }
            renderSendUi()
        }

        // 详细模式的灵动岛：在岛上点「测试」按钮 = 切换本页的测试发送开关
        Island.onToggleTest = {
            swSend.isChecked = !swSend.isChecked
        }
        Island.updateStates(this, testing = sending)

        bindMaskButton(findViewById(R.id.btnC1), 1 shl 0)
        bindMaskButton(findViewById(R.id.btnC2), 1 shl 1)
        // 拍照：半按 + 全按一起发
        bindMaskButton(findViewById(R.id.btnPhoto), (1 shl 2) or (1 shl 3))
        bindMaskButton(findViewById(R.id.btnRecord), 1 shl 4)
        // 合并单键形态：CNS 键 = 掩码 bit6
        bindMaskButton(btnCns, 1 shl 6)

        // CNS 分开三键 / 滑条
        btnCnsC.setOnClickListener { selectGear(CnsConfig.GEAR_C) }
        btnCnsN.setOnClickListener { selectGear(CnsConfig.GEAR_N) }
        btnCnsS.setOnClickListener { selectGear(CnsConfig.GEAR_S) }
        cnsSlider.onChange = { g -> selectGear(g) }
        applyCnsMode()

        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        savedIp = sp.getString(KEY_IP, "")?.trim().orEmpty()
        savedPort = sp.getInt(KEY_PORT, DEFAULT_PORT)
        targetPort = savedPort
        outputMode = OutputConfig.get(this)
        renderTarget()

        renderSendUi()
        renderValues()
    }

    // ================= CNS 键（合并单键 / 分开三键 / 滑条） =================

    /** 按当前设置只显示 CNS 的一种形态 */
    private fun applyCnsMode() {
        cnsMode = CnsConfig.getMode(this)
        btnCns.visibility = if (cnsMode == CnsConfig.MODE_SINGLE) View.VISIBLE else View.GONE
        cnsSplitRow.visibility = if (cnsMode == CnsConfig.MODE_SPLIT) View.VISIBLE else View.GONE
        cnsSlider.visibility = if (cnsMode == CnsConfig.MODE_SLIDER) View.VISIBLE else View.GONE
        if (cnsMode == CnsConfig.MODE_SINGLE) {
            btnCns.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2B3947"))
        }
        cnsGear = CnsConfig.getGear(this)
        cnsSlider.setGear(cnsGear, notify = false)
        renderCnsGear()
        lastCnsGear = -1   // 让发送线程下一拍立刻补发一包 CNS,<gear>
        sendCnsNow()
        renderValues()
    }

    /** 分开三键 / 滑条 切档：记住档位并立即发 CNS,<gear> */
    private fun selectGear(g: Int) {
        val ng = g.coerceIn(CnsConfig.GEAR_C, CnsConfig.GEAR_S)
        if (ng == cnsGear) {
            renderCnsGear()
            return
        }
        cnsGear = ng
        CnsConfig.setGear(this, ng)
        cnsSlider.setGear(ng, notify = false)
        renderCnsGear()
        renderValues()
        sendCnsNow()
    }

    /** 分开三键里高亮当前档位 */
    private fun renderCnsGear() {
        val onTint = ColorStateList.valueOf(Color.parseColor("#22C55E"))
        val offTint = ColorStateList.valueOf(Color.parseColor("#2B3947"))
        val btns = arrayOf(btnCnsC, btnCnsN, btnCnsS)
        for (i in btns.indices) {
            val on = i == cnsGear
            btns[i].backgroundTintList = if (on) onTint else offTint
            btns[i].setTextColor(
                if (on) Color.parseColor("#04210F") else Color.parseColor("#FFFFFF")
            )
        }
        cnsSlider.setGear(cnsGear, notify = false)
    }

    private fun sendCnsNow() {
        if (cnsMode == CnsConfig.MODE_SINGLE) return
        if (!sending) return
        if (outputMode == OutputConfig.MODE_HID) {
            pushHidNow()
            return
        }
        val sock = socket ?: return
        val addr = targetAddr ?: return
        val data = "CNS,$cnsGear".toByteArray()
        try {
            sock.send(DatagramPacket(data, data.size, addr, targetPort))
        } catch (_: Exception) {
        }
    }

    // ================= 输出信号（UDP / 手柄输出） =================

    private fun hasBtPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    /** 顶栏显示当前输出方式 / 目标 */
    private fun renderTarget() {
        when (outputMode) {
            OutputConfig.MODE_HID ->
                tvTarget.text = "输出：手柄输出（蓝牙 HID）· $hidState"
            OutputConfig.MODE_WIFI ->
                tvTarget.text = if (savedIp.isEmpty()) "输出：WiFi（TCP）· 目标 —（回主界面先填 IP）"
                else "输出：WiFi（TCP）· 目标 $savedIp:$savedPort"
            else ->
                tvTarget.text =
                    if (savedIp.isEmpty()) "目标 —（回主界面先填 IP）" else "目标 $savedIp:$savedPort"
        }
    }

    /** 设置里改了「输出信号」：发送中切换就先停掉当前输出，提示重新启动 */
    private fun applyOutputMode() {
        val newMode = OutputConfig.get(this)
        if (newMode != outputMode) {
            if (sending) {
                swSend.isChecked = false
                stopSending()
                toast("输出信号已切换为 ${OutputConfig.label(newMode)}，已停止，请重新点启动")
            }
            outputMode = newMode
        }
        renderTarget()
        renderSendUi()
    }

    /** 手柄输出模式：立刻推一帧当前状态（按键 / 切档时调用） */
    private fun pushHidNow() {
        if (outputMode != OutputConfig.MODE_HID || !sending) return
        val g = hid ?: return
        if (!g.connected) return
        val csc = System.currentTimeMillis() < cscUntilMs
        val lxOut = if (csc) PadConfig.CSC_LX else lx
        val rxOut = if (csc) PadConfig.CSC_RX else rx
        val lyBase = if (csc) PadConfig.CSC_LY else ly
        val ryBase = if (csc) PadConfig.CSC_RY else ry
        val lyOut = if (invertY) -lyBase else lyBase
        val ryOut = if (invertY) -ryBase else ryBase
        g.send(lxOut, lyOut, rxOut, ryOut, wl, wr, HidMap.buttons(buttonMask, cnsMode, cnsGear))
    }

    /** 一键内八：点一下自动打内八，保持约 1.2 秒后自动松手（仅 DJI FPV 虚拟飞行用） */
    private fun triggerCsc() {
        if (!sending) {
            toast("请先打开启动开关，再点一键内八")
            return
        }
        cscUntilMs = System.currentTimeMillis() + PadConfig.CSC_HOLD_MS
        toast("一键内八：约 1.2 秒后自动松手")
    }

    /** 测试页自己的设置弹窗：穿越机模式 + CNS 键设置 + 输出信号（和主界面设置共用同一份配置） */
    private fun showTestSettings() {
        val view = layoutInflater.inflate(R.layout.dialog_test_settings, null)
        val swInvertY = view.findViewById<SwitchCompat>(R.id.swTestInvertY)
        val swAcro = view.findViewById<SwitchCompat>(R.id.swAcro)
        val swPhysics = view.findViewById<SwitchCompat>(R.id.swPhysicsStick)
        val rg = view.findViewById<RadioGroup>(R.id.rgTestCnsMode)
        val rbSingle = view.findViewById<RadioButton>(R.id.rbTestCnsSingle)
        val rbSplit = view.findViewById<RadioButton>(R.id.rbTestCnsSplit)
        val rbSlider = view.findViewById<RadioButton>(R.id.rbTestCnsSlider)
        val tvHint = view.findViewById<TextView>(R.id.tvTestCnsHint)
        // 输出信号：UDP / 手柄输出 / WiFi（占位）
        val rgOut = view.findViewById<RadioGroup>(R.id.rgTestOutputMode)
        val rbOutUdp = view.findViewById<RadioButton>(R.id.rbTestOutUdp)
        val rbOutHid = view.findViewById<RadioButton>(R.id.rbTestOutHid)
        val rbOutWifi = view.findViewById<RadioButton>(R.id.rbTestOutWifi)
        val tvOutHint = view.findViewById<TextView>(R.id.tvTestOutHint)

        // Y 轴反向（和「设置」页 / 主界面共用同一个开关）
        swInvertY.isChecked = invertY
        swInvertY.setOnCheckedChangeListener { _, checked ->
            invertY = checked
            PadConfig.setInvertY(this, checked)
        }

        // 穿越机模式
        swAcro.isChecked = CnsConfig.isAcro(this)
        swAcro.setOnCheckedChangeListener { _, checked ->
            CnsConfig.setAcro(this, checked)
            stickLeft.lockY = checked
            if (!checked) ly = 0f
            renderValues()
        }

        // 更真实的物理 RC2 摇杆：松手后弹簧回弹回中
        swPhysics.isChecked = PadConfig.isPhysicsStick(this)
        swPhysics.setOnCheckedChangeListener { _, checked ->
            PadConfig.setPhysicsStick(this, checked)
            stickLeft.springBack = checked
            stickRight.springBack = checked
            toast(if (checked) "已开启：更真实的物理 RC2 摇杆（松手回弹）" else "已关闭：物理回弹")
        }

        // CNS 键形态
        when (CnsConfig.getMode(this)) {
            CnsConfig.MODE_SPLIT -> rbSplit.isChecked = true
            CnsConfig.MODE_SLIDER -> rbSlider.isChecked = true
            else -> rbSingle.isChecked = true
        }
        tvHint.text = CnsConfig.hint(CnsConfig.getMode(this))
        rg.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbTestCnsSplit -> CnsConfig.MODE_SPLIT
                R.id.rbTestCnsSlider -> CnsConfig.MODE_SLIDER
                else -> CnsConfig.MODE_SINGLE
            }
            CnsConfig.setMode(this, mode)
            tvHint.text = CnsConfig.hint(mode)
            applyCnsMode()
        }

        // 输出信号
        when (OutputConfig.get(this)) {
            OutputConfig.MODE_HID -> rbOutHid.isChecked = true
            OutputConfig.MODE_WIFI -> rbOutWifi.isChecked = true
            else -> rbOutUdp.isChecked = true
        }
        tvOutHint.text = OutputConfig.hint(OutputConfig.get(this))
        rgOut.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbTestOutHid -> OutputConfig.MODE_HID
                R.id.rbTestOutWifi -> OutputConfig.MODE_WIFI
                else -> OutputConfig.MODE_UDP
            }
            OutputConfig.set(this, mode)
            tvOutHint.text = OutputConfig.hint(mode)
            applyOutputMode()
        }

        AlertDialog.Builder(this, R.style.DarkDialog)
            .setTitle("测试页设置")
            .setView(view)
            .setPositiveButton("完成", null)
            .show()
    }

    // ================= 按键 =================

    private fun bindMaskButton(btn: Button, bits: Int) {
        // 不要用 btn.backgroundTintList 取原色：某些主题下读到的是 null，
        // 恢复时会把底色还原成主题紫，按下松开后按钮就一直是紫的。
        val normal = ColorStateList.valueOf(Color.parseColor("#2B3947"))
        btn.stateListAnimator = null
        btn.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    buttonMask = buttonMask or bits
                    btn.backgroundTintList =
                        ColorStateList.valueOf(Color.parseColor("#22C55E"))
                    sendButtonNow()
                    renderValues()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    buttonMask = buttonMask and bits.inv()
                    btn.backgroundTintList = normal
                    sendButtonNow()
                    renderValues()
                    true
                }
                else -> false
            }
        }
        btn.setOnClickListener { /* 触摸已处理，避免无障碍提示 */ }
    }

    // ================= 发送 =================

    private fun startSending(): Boolean {
        if (sending) return true
        outputMode = OutputConfig.get(this)
        if (outputMode == OutputConfig.MODE_WIFI) return startWifiSending()
        if (outputMode == OutputConfig.MODE_HID) return startHidSending()
        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ip = sp.getString(KEY_IP, "")?.trim()?.replace(" ", "").orEmpty()
        if (ip.isEmpty()) {
            toast("请先回主界面填电脑 IP")
            return false
        }
        val port = sp.getInt(KEY_PORT, DEFAULT_PORT)
        val addr = try {
            InetAddress.getByName(ip)
        } catch (e: Exception) {
            toast("IP 解析失败：$ip")
            return false
        }
        val sock = try {
            DatagramSocket()
        } catch (e: Exception) {
            toast("创建 UDP 失败：${e.message}")
            return false
        }

        targetAddr = addr
        targetPort = port
        socket = sock
        sending = true
        lastMask = -1
        lastWl = -2f
        lastWr = -2f
        lastCnsGear = -1
        buttonMask = 0

        sender = thread(name = "test-comm-out") {
            val interval = 20_000_000L
            var next = System.nanoTime()
            while (sending) {
                if (outputMode == OutputConfig.MODE_HID) {
                    pushHidNow()
                } else {
                    sendAxis(sock, addr, port)
                    val mask = buttonMask
                    if (mask != lastMask) {
                        lastMask = mask
                        sendPacket(sock, addr, port, "B,$mask", true)
                    }
                    if (abs(wl - lastWl) > 0.004f || abs(wr - lastWr) > 0.004f) {
                        lastWl = wl
                        lastWr = wr
                        sendPacket(
                            sock, addr, port,
                            String.format(Locale.US, "W,%.3f,%.3f", wl, wr), false
                        )
                    }
                    // 分开三键 / 滑条 模式：档位变了就发 CNS,<gear>
                    if (cnsMode != CnsConfig.MODE_SINGLE) {
                        val g = cnsGear
                        if (g != lastCnsGear) {
                            lastCnsGear = g
                            sendPacket(sock, addr, port, "CNS,$g", false)
                        }
                    }
                }
                next += interval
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
        return true
    }

    /** WiFi 输出（TCP）：同一 WiFi 下用 TCP 长连接发同样的文本包（每行一条 \n 结尾），断线自动重连 */
    private fun startWifiSending(): Boolean {
        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ip = sp.getString(KEY_IP, "")?.trim()?.replace(" ", "").orEmpty()
        if (ip.isEmpty()) {
            toast("请先回主界面填电脑 IP")
            return false
        }
        val port = sp.getInt(KEY_PORT, DEFAULT_PORT)
        val addr = try {
            InetAddress.getByName(ip)
        } catch (e: Exception) {
            toast("IP 解析失败：$ip")
            return false
        }
        targetAddr = addr
        targetPort = port
        savedIp = ip
        savedPort = port
        sending = true
        lastMask = -1
        lastWl = -2f
        lastWr = -2f
        lastCnsGear = -1
        buttonMask = 0

        sender = thread(name = "test-comm-wifi") {
            val intervalNs = 20_000_000L
            var next = System.nanoTime()
            var lastNote = ""
            while (sending) {
                var out = tcpOut
                if (out == null) {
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
                                if (sending) tvTarget.text = "输出：WiFi（TCP）· 已连接 $ip:$port"
                            }
                        }
                    } catch (_: Exception) {
                        try { tcpSocket?.close() } catch (_: Exception) {}
                        tcpSocket = null
                        tcpOut = null
                        if (lastNote != "retry") {
                            lastNote = "retry"
                            runOnUiThread {
                                if (sending) tvTarget.text = "输出：WiFi（TCP）· 连接 $ip:$port 失败，重试中…"
                            }
                        }
                        var waited = 0
                        while (sending && waited < 1500) {
                            try { Thread.sleep(100) } catch (_: InterruptedException) {}
                            waited += 100
                        }
                        next = System.nanoTime()
                        continue
                    }
                }

                val os = out ?: continue

                // 一键内八：保持时间内改发内八固定值，到时自动松手
                val csc = System.currentTimeMillis() < cscUntilMs
                val lxOut = if (csc) PadConfig.CSC_LX else lx
                val rxOut = if (csc) PadConfig.CSC_RX else rx
                val lyBase = if (csc) PadConfig.CSC_LY else ly
                val ryBase = if (csc) PadConfig.CSC_RY else ry
                // Y 轴反向：只取反 Y，X 不变
                val lyOut = if (invertY) -lyBase else lyBase
                val ryOut = if (invertY) -ryBase else ryBase
                var ok = true
                try {
                    os.write(
                        String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f\n", lxOut, lyOut, rxOut, ryOut).toByteArray()
                    )
                    val mask = buttonMask
                    if (mask != lastMask) {
                        lastMask = mask
                        os.write("B,$mask\n".toByteArray())
                    }
                    if (abs(wl - lastWl) > 0.004f || abs(wr - lastWr) > 0.004f) {
                        lastWl = wl
                        lastWr = wr
                        os.write(String.format(Locale.US, "W,%.3f,%.3f\n", wl, wr).toByteArray())
                    }
                    // 分开三键 / 滑条 模式：档位变了就发 CNS,<gear>
                    if (cnsMode != CnsConfig.MODE_SINGLE) {
                        val g = cnsGear
                        if (g != lastCnsGear) {
                            lastCnsGear = g
                            os.write("CNS,$g\n".toByteArray())
                        }
                    }
                    os.flush()
                } catch (_: Exception) {
                    ok = false
                }
                if (!ok) {
                    try { tcpSocket?.close() } catch (_: Exception) {}
                    tcpSocket = null
                    tcpOut = null
                    lastNote = "retry"
                    lastMask = -1
                    lastWl = -2f
                    lastWr = -2f
                    lastCnsGear = -1
                    runOnUiThread {
                        if (sending) tvTarget.text = "输出：WiFi（TCP）· 连接断开，重连中…"
                    }
                    var waited = 0
                    while (sending && waited < 800) {
                        try { Thread.sleep(100) } catch (_: InterruptedException) {}
                        waited += 100
                    }
                    next = System.nanoTime()
                    continue
                }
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
            runOnUiThread { if (!isFinishing) renderTarget() }
        }
        renderTarget()
        return true
    }

    /** 手柄输出（蓝牙 HID）启动：不需要电脑 IP，直接把手机当蓝牙手柄 */
    private fun startHidSending(): Boolean {
        if (!hasBtPermission()) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT
            )
            toast("需要蓝牙权限才能用手柄输出，请先点允许")
            return false
        }
        hidState = "正在启动…"
        var lastPosted = ""
        val g = BtHidGamepad(this)
        g.onState = { text ->
            hidState = text
            if (text != lastPosted) {
                lastPosted = text
                runOnUiThread { renderTarget() }
            }
        }
        hid = g
        if (!g.start()) {
            hid = null
            renderTarget()
            return false
        }
        sending = true
        buttonMask = 0
        lastMask = -1
        lastWl = -2f
        lastWr = -2f
        lastCnsGear = -1
        sender = thread(name = "test-comm-hid") {
            val interval = 20_000_000L
            var next = System.nanoTime()
            while (sending) {
                pushHidNow()
                next += interval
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
        renderTarget()
        return true
    }

    private fun stopSending() {
        if (!sending) return
        sending = false
        try {
            tcpSocket?.close()
        } catch (_: Exception) {
        }
        tcpSocket = null
        tcpOut = null
        try {
            sender?.join(400)
        } catch (_: Exception) {
        }
        sender = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        // 手柄输出：注销蓝牙 HID
        try {
            hid?.stop()
        } catch (_: Exception) {
        }
        hid = null
        if (outputMode == OutputConfig.MODE_HID) {
            hidState = "未启动"
            renderTarget()
        }
        buttonMask = 0
        lastMask = -1
        if (!isFinishing) renderSendUi()
    }

    private fun sendAxis(sock: DatagramSocket, addr: InetAddress, port: Int) {
        // 一键内八：保持时间内改发内八固定值（左摇杆右下 + 右摇杆左下），到时自动松手
        val csc = System.currentTimeMillis() < cscUntilMs
        val lxOut = if (csc) PadConfig.CSC_LX else lx
        val rxOut = if (csc) PadConfig.CSC_RX else rx
        val lyBase = if (csc) PadConfig.CSC_LY else ly
        val ryBase = if (csc) PadConfig.CSC_RY else ry
        // Y 轴反向：只取反 Y，X 不变
        val lyOut = if (invertY) -lyBase else lyBase
        val ryOut = if (invertY) -ryBase else ryBase
        val payload = String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", lxOut, lyOut, rxOut, ryOut)
        sendPacket(sock, addr, port, payload, false)
    }

    private fun sendPacket(
        sock: DatagramSocket,
        addr: InetAddress,
        port: Int,
        payload: String,
        repeatThree: Boolean
    ) {
        val data = payload.toByteArray()
        val times = if (repeatThree) 3 else 1
        repeat(times) {
            try {
                sock.send(DatagramPacket(data, data.size, addr, port))
                if (repeatThree) Thread.sleep(6)
            } catch (_: Exception) {
            }
        }
    }

    /** 按下 / 松开按键时立刻补发一包，避免等 50Hz 间隔 */
    private fun sendButtonNow() {
        if (!sending) return
        if (outputMode == OutputConfig.MODE_HID) {
            pushHidNow()
            return
        }
        val sock = socket ?: return
        val addr = targetAddr ?: return
        val data = "B,$buttonMask".toByteArray()
        try {
            sock.send(DatagramPacket(data, data.size, addr, targetPort))
        } catch (_: Exception) {
        }
    }

    // ================= UI =================

    private fun renderValues() {
        tvValues.text = String.format(
            Locale.US,
            "X %+.2f  Y %+.2f  RX %+.2f  RY %+.2f",
            lx, ly, rx, ry
        )
        val cnsText = if (cnsMode == CnsConfig.MODE_SINGLE) {
            if (buttonMask and (1 shl 6) != 0) "CNS 单键 按下" else "CNS 单键"
        } else {
            "CNS " + CnsConfig.GEAR_NAMES[cnsGear.coerceIn(0, 2)]
        }
        tvWheelValues.text = String.format(
            Locale.US,
            "WL %+.2f  WR %+.2f  B %d  %s",
            wl, wr, buttonMask, cnsText
        )
    }

    private fun renderSendUi() {
        val on = sending
        tvSendState.text = when {
            on && outputMode == OutputConfig.MODE_HID -> "手柄输出中（蓝牙 HID）"
            on && outputMode == OutputConfig.MODE_WIFI -> "WiFi（TCP）输出中"
            on -> "启动测试中"
            else -> "已关闭"
        }
        tvSendState.setTextColor(
            if (on) Color.parseColor("#22C55E") else Color.parseColor("#FFFFFF")
        )
        if (swSend.isChecked != on) swSend.isChecked = on

        // 关闭：白色；启动：绿色
        swSend.thumbTintList = ColorStateList.valueOf(
            if (on) Color.parseColor("#FFFFFF") else Color.parseColor("#E9EFF7")
        )
        swSend.trackTintList = ColorStateList.valueOf(
            if (on) Color.parseColor("#22C55E") else Color.parseColor("#55637A")
        )

        val d = resources.displayMetrics.density
        val lamp = GradientDrawable()
        lamp.shape = GradientDrawable.OVAL
        lamp.setColor(if (on) Color.parseColor("#22C55E") else Color.parseColor("#E9EFF7"))
        if (on) lamp.setStroke((1 * d).toInt(), Color.parseColor("#8FF0B4"))
        lampSend.background = lamp
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    // ================= 生命周期 =================

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            toast(if (ok) "已获得蓝牙权限，请再点一次启动开关" else "没有蓝牙权限，无法用手柄输出")
        }
    }

    override fun onResume() {
        super.onResume()
        // 回到本页时重新读一下 Y 轴反向（别的页面可能改过）
        invertY = PadConfig.isInvertY(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        sending = false
        Island.updateStates(this, testing = false)
        try {
            tcpSocket?.close()
        } catch (_: Exception) {
        }
        tcpSocket = null
        tcpOut = null
        try {
            sender?.join(300)
        } catch (_: Exception) {
        }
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
        // 退出测试页：恢复系统默认方向（主界面已锁竖屏，会自动转回去）
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    companion object {
        private const val PREFS = "rc2_prefs"
        private const val KEY_IP = "target_ip"
        private const val KEY_PORT = "target_port"
        private const val DEFAULT_PORT = 8080
        private const val REQ_BT = 8801
    }
}