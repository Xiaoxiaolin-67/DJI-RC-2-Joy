package com.example.djirc2joysender

import android.content.Context

/**
 * 「输出信号」设置：UDP 数据包 / 手柄输出（蓝牙 HID 虚拟手柄）/ WiFi 输出（TCP）。
 * 主界面「设置」页 和 测试通信页「设置」弹窗 共用同一份配置（rc2_prefs）。
 */
object OutputConfig {

    const val PREFS = "rc2_prefs"
    const val KEY_OUTPUT = "output_mode"

    /** UDP：发文本数据包到电脑，由 pc 脚本转成虚拟 Xbox 360 手柄 */
    const val MODE_UDP = "udp"

    /** 手柄输出：手机通过蓝牙 HID 直接当一个标准蓝牙手柄 */
    const val MODE_HID = "hid"

    /** WiFi 输出（TCP）：同一 WiFi 下用 TCP 长连接把同一套文本数据包发给电脑，断线自动重连 */
    const val MODE_WIFI = "wifi"

    fun get(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_OUTPUT, MODE_UDP) ?: MODE_UDP

    fun set(ctx: Context, mode: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_OUTPUT, mode).apply()
    }

    fun label(mode: String): String = when (mode) {
        MODE_HID -> "手柄输出"
        MODE_WIFI -> "WiFi（TCP）"
        else -> "UDP"
    }

    fun hint(mode: String): String = when (mode) {
        MODE_HID ->
            "手柄输出：手机通过蓝牙 HID 直接当成一个标准蓝牙手柄（12 个按键 + 6 根轴）输出，" +
                "电脑 / 模拟器用蓝牙配对后可直接识别，不经过 UDP 和电脑脚本。需要本机蓝牙支持 HID Device。"
        MODE_WIFI ->
            "WiFi 输出（TCP）：和 UDP 用同一个电脑 IP:端口，但改用 TCP 长连接发送同样的文本数据包" +
                "（每行一条，\\n 结尾：lx,ly,rx,ry / W,wl,wr / B,mask / CNS,n），断线会自动重连；" +
                "电脑端运行 pc/rc2_receiver_tcp.py 接收（加 --dump 可只打印不写 vJoy）。"
        else ->
            "UDP：把摇杆 / 波轮 / 按键打成文本数据包发给电脑（默认 192.168.1.151:8080），" +
                "由电脑端脚本（rc2_xbox360_vigem.py）转成虚拟 Xbox 360 手柄。"
    }
}