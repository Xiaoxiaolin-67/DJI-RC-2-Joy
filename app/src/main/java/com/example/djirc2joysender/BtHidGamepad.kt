package com.example.djirc2joysender

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * 「手柄输出」：把手机通过蓝牙注册成一个标准蓝牙 HID 游戏手柄（12 个按键 + 6 根轴）。
 *
 * 用法：
 *   1. 先在系统蓝牙里把手机和主机（电脑）配对；
 *   2. 调用 start() → 注册 HID 应用 → 自动连接第一个已配对的经典蓝牙设备；
 *   3. 连接成功后每 20ms 调一次 send(...) 发一帧手柄报告；
 *   4. stop() 注销。
 *
 * 报告格式（Report ID = 1，共 8 字节）：
 *   [0] X  [1] Y  [2] Z  [3] Rz  [4] Rx  [5] Ry    （0..255，居中 128）
 *   [6] 按键 bit0..7   [7] 按键 bit8..11（低 4 位）
 */
class BtHidGamepad(private val context: Context) {

    /** 状态文字回调（可能在主线程或蓝牙回调线程触发，调用方自己切主线程） */
    var onState: ((String) -> Unit)? = null

    @Volatile var connected = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private var adapter: BluetoothAdapter? = null
    private var hid: BluetoothHidDevice? = null
    private var device: BluetoothDevice? = null
    @Volatile private var registered = false
    private var started = false
    private var proxyRequested = false

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            if (!started) return
            hid = proxy as BluetoothHidDevice
            registerApp()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hid = null
            registered = false
            connected = false
            postState("蓝牙 HID 服务断开")
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            if (!isRegistered) {
                postState("蓝牙 HID 注册失败（可能本机不支持 HID Device）")
                return
            }
            postState("蓝牙 HID 已注册，正在连接已配对主机…")
            connectBonded()
        }

        override fun onConnectionStateChanged(dev: BluetoothDevice?, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    device = dev
                    connected = true
                    postState("已连接：${safeName(dev)}")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connected = false
                    if (started) postState("连接已断开（关闭再启动可重连）")
                }
            }
        }
    }

    /**
     * 启动 HID 手柄输出。返回 false 表示本机蓝牙不可用 / 未开蓝牙 / 不支持 HID Device，
     * 具体原因会通过 onState 回调给出。
     */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (started) return true
        connected = false
        registered = false
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val a = bm?.adapter
        adapter = a
        if (a == null) {
            postState("蓝牙不可用：本机没有蓝牙适配器")
            return false
        }
        val enabled = try {
            a.isEnabled
        } catch (e: SecurityException) {
            postState("缺少蓝牙权限")
            return false
        }
        if (!enabled) {
            postState("蓝牙未开启，请先打开系统蓝牙")
            return false
        }
        started = true
        val ok = try {
            a.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
        } catch (e: SecurityException) {
            postState("缺少蓝牙权限")
            false
        } catch (e: Exception) {
            postState("蓝牙 HID 初始化失败：${e.message}")
            false
        }
        if (!ok) {
            started = false
            postState("本机不支持蓝牙 HID 手柄输出")
            return false
        }
        proxyRequested = true
        postState("正在注册蓝牙 HID 手柄…")

        // 4 秒还没注册成功：多半是本机没有 HID Device 服务
        main.postDelayed({
            if (started && !registered) {
                postState("蓝牙 HID 无响应：本机可能不支持 HID Device")
            }
        }, 4000)
        return true
    }

    fun stop() {
        started = false
        connected = false
        val h = hid
        if (h != null && registered) {
            try {
                h.unregisterApp()
            } catch (_: Exception) {
            }
        }
        registered = false
        if (proxyRequested) {
            try {
                adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, h)
            } catch (_: Exception) {
            }
        }
        proxyRequested = false
        hid = null
        device = null
    }

    /**
     * 发一帧手柄报告（各轴 -1..1，buttons 为 12 位按键掩码）。
     * 未连接时直接忽略。
     */
    fun send(
        lx: Float, ly: Float,
        rx: Float, ry: Float,
        wl: Float, wr: Float,
        buttons: Int
    ) {
        if (!connected) return
        val h = hid ?: return
        val dev = device ?: return
        val r = ByteArray(8)
        r[0] = axisByte(lx)
        r[1] = axisByte(ly)
        r[2] = axisByte(rx)
        r[3] = axisByte(ry)
        r[4] = axisByte(wl)
        r[5] = axisByte(wr)
        r[6] = (buttons and 0xFF).toByte()
        r[7] = ((buttons shr 8) and 0x0F).toByte()
        try {
            h.sendReport(dev, REPORT_ID, r)
        } catch (_: Exception) {
        }
    }

    private fun registerApp() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "RC2 Virtual Gamepad",
            "DJI RC2 Virtual Joystick Sender",
            "DJIRC2",
            BluetoothHidDevice.SUBCLASS2_GAMEPAD,
            REPORT_DESC
        )
        try {
            val ok = if (Build.VERSION.SDK_INT >= 33) {
                h.registerApp(sdp, null, null, context.mainExecutor, callback)
            } else {
                registerLegacy(h, sdp)
            }
            if (!ok) postState("蓝牙 HID 注册请求被拒绝")
        } catch (e: SecurityException) {
            postState("缺少蓝牙权限：${e.message}")
        } catch (e: Exception) {
            postState("蓝牙 HID 注册异常：${e.message}")
        }
    }

    /**
     * Android 12 / 12L（API 30-32）只有 4 参数的 registerApp，
     * compileSdk 36 的 android.jar 里已经把它删了，只能用反射调用。
     */
    private fun registerLegacy(h: BluetoothHidDevice, sdp: BluetoothHidDeviceAppSdpSettings): Boolean {
        return try {
            val m = BluetoothHidDevice::class.java.getMethod(
                "registerApp",
                BluetoothHidDeviceAppSdpSettings::class.java,
                BluetoothHidDeviceAppQosSettings::class.java,
                BluetoothHidDeviceAppQosSettings::class.java,
                BluetoothHidDevice.Callback::class.java
            )
            (m.invoke(h, sdp, null, null, callback) as? Boolean) ?: false
        } catch (e: Exception) {
            postState("蓝牙 HID 注册异常：${e.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectBonded() {
        val a = adapter ?: return
        val h = hid ?: return
        val bonded = try {
            a.bondedDevices?.filter {
                it.type == BluetoothDevice.DEVICE_TYPE_CLASSIC ||
                    it.type == BluetoothDevice.DEVICE_TYPE_DUAL
            } ?: emptyList()
        } catch (e: SecurityException) {
            postState("缺少蓝牙权限，读不到已配对设备")
            return
        }
        if (bonded.isEmpty()) {
            postState("没有已配对的蓝牙设备：请先在系统蓝牙里和电脑配对，再关闭→启动")
            return
        }
        val target = bonded.first()
        device = target
        try {
            val ok = h.connect(target)
            postState(
                if (ok) "正在连接 ${safeName(target)}…"
                else "连接 ${safeName(target)} 失败"
            )
        } catch (e: SecurityException) {
            postState("缺少蓝牙权限")
        } catch (e: Exception) {
            postState("连接失败：${e.message}")
        }
    }

    private fun safeName(d: BluetoothDevice?): String =
        try {
            d?.name ?: d?.address ?: "主机"
        } catch (_: Exception) {
            "主机"
        }

    private fun postState(text: String) {
        main.post { onState?.invoke(text) }
    }

    private fun axisByte(v: Float): Byte =
        (((v.coerceIn(-1f, 1f) + 1f) * 127.5f).roundToInt() and 0xFF).toByte()

    companion object {
        const val REPORT_ID = 1

        /** 标准游戏手柄 HID 报告描述符：6 轴（8 位，0..255）+ 12 按键 */
        private val REPORT_DESC: ByteArray = byteArrayOf(
            0x05, 0x01,                    // Usage Page (Generic Desktop)
            0x09, 0x05,                    // Usage (Game Pad)
            0xA1.toByte(), 0x01,           // Collection (Application)
            0x85.toByte(), 0x01,           //   Report ID (1)
            0x09, 0x30,                    //   Usage (X)
            0x09, 0x31,                    //   Usage (Y)
            0x09, 0x32,                    //   Usage (Z)
            0x09, 0x35,                    //   Usage (Rz)
            0x09, 0x33,                    //   Usage (Rx)
            0x09, 0x34,                    //   Usage (Ry)
            0x15, 0x00,                    //   Logical Minimum (0)
            0x26, 0xFF.toByte(), 0x00,     //   Logical Maximum (255)
            0x75, 0x08,                    //   Report Size (8)
            0x95.toByte(), 0x06,           //   Report Count (6)
            0x81.toByte(), 0x02,           //   Input (Data,Var,Abs)
            0x05, 0x09,                    //   Usage Page (Button)
            0x19, 0x01,                    //   Usage Minimum (Button 1)
            0x29, 0x0C,                    //   Usage Maximum (Button 12)
            0x15, 0x00,                    //   Logical Minimum (0)
            0x25, 0x01,                    //   Logical Maximum (1)
            0x75, 0x01,                    //   Report Size (1)
            0x95.toByte(), 0x0C,           //   Report Count (12)
            0x81.toByte(), 0x02,           //   Input (Data,Var,Abs)
            0x75, 0x04,                    //   Report Size (4)
            0x95.toByte(), 0x01,           //   Report Count (1)
            0x81.toByte(), 0x03,           //   Input (Const,Var,Abs) 补齐 2 字节
            0xC0.toByte()                  // End Collection
        )
    }
}

/**
 * 把 App 内部的按键掩码 / CNS 档位 映射成蓝牙 HID 手柄的 12 个按键位：
 *   HID 按键 1..6 = C1 / C2 / 拍照(半+全) / 录像 / 返航
 *   HID 按键 7    = CNS 单键（合并单键模式，掩码 bit6）
 *   HID 按键 8/9/10 = CNS 档位 C / N / S（分开三键 / 滑条模式）
 */
object HidMap {
    fun buttons(mask: Int, cnsMode: String, cnsGear: Int): Int {
        var b = mask and 0x3F
        if (cnsMode == CnsConfig.MODE_SINGLE) {
            if (mask and (1 shl 6) != 0) b = b or (1 shl 6)
        } else {
            b = b or (1 shl (7 + cnsGear.coerceIn(CnsConfig.GEAR_C, CnsConfig.GEAR_S)))
        }
        return b
    }
}