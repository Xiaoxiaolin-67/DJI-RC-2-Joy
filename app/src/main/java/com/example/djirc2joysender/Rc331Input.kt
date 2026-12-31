package com.example.djirc2joysender

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * RC2 本机 127.0.0.1:40007 摇杆 / 按键 / 波轮输入（和「悟3模拟器 v1.1 RC2 版」同一条通道）。
 *
 * v0.1.4 补丁修复版（版本号仍是 v0.1.4）：
 *   恢复 v0.1.3 能用的读取方式 —— 连上后 0.5 秒发第一帧轮询，之后每 1 秒发一帧 13 号轮询
 *   （buildPollFrame(13, 0, seq)，b[4]=2、b[5]=13），不做 hello / ack 会话握手。
 *   v0.1.4 之前加的握手判定一直等不到预期回包，导致只发 hello、不发 13 号轮询，
 *   服务不推送摇杆数据 → 一直「已连接又断开（无响应）、PUSH 0 帧 / OSD 0 帧」。
 *
 * 在旧版读取方式基础上保留本版新增：
 *   - 摇杆解析：OSD 38 字节（b[10]=1）/ PUSH 30 字节（b[10]=0xAE），和旧版完全一样
 *   - 按键（PUSH 帧）：录像 b[12] bit0；拍照全按 b[11] bit6；半按拍照 b[11] bit7；返航 b[13] bit2
 *   - 波轮（PUSH 帧）：b[24..25] / b[26..27] 小端 u16，按 (raw - 1024) / 660 换算到 -1..1
 *   - 检测计数：PUSH 帧数 / OSD 帧数 / 最近一帧时间
 *   - 连接线程用「代号 generation」隔离，避免快速开关监听时新旧线程同时抢 40007 端口
 */
class Rc331Input {

    /** 摇杆回调（在读取线程）：4 个 float，顺序 [左X, 左Y, 右X, 右Y]，范围 -1..1 */
    var onSticks: ((FloatArray) -> Unit)? = null

    /** 按键 + 波轮回调（在读取线程）：keys 见 KEY_* 常量，wheel1/2 为 -1..1 */
    var onControls: ((Int, Float, Float) -> Unit)? = null

    /** 状态回调（已切到主线程） */
    var onState: ((String) -> Unit)? = null

    @Volatile var statusText: String = "RC331：未启动"
        private set

    // ---- 检测计数（界面「检测」区显示用）----
    @Volatile var online: Boolean = false
        private set
    @Volatile var handshakeStage: Int = 0   // 兼容字段：0 未连接 / 1 重连中 / 3 已连接
        private set
    @Volatile var sessionId: Int = -1       // 补丁版不做会话握手，固定 -1
        private set
    @Volatile var pushFrames: Long = 0
        private set
    @Volatile var osdFrames: Long = 0
        private set
    @Volatile var lastFrameMs: Long = 0
        private set

    private val gen = AtomicInteger(0)
    @Volatile private var socket: Socket? = null
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        val g = gen.incrementAndGet()
        online = false
        handshakeStage = 1
        sessionId = -1
        pushFrames = 0
        osdFrames = 0
        lastFrameMs = 0
        val t = Thread({ runLoop(g) }, "FlightRC331-read-$g")
        t.isDaemon = true
        t.start()
    }

    fun stop() {
        gen.incrementAndGet()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        online = false
        handshakeStage = 0
        report("RC331：已停止")
    }

    /** 给「检测」区用的一行详细状态 */
    fun detectionText(c: Context): String {
        val ago = if (lastFrameMs <= 0L) {
            AppLang.t(c, "无", "none")
        } else {
            String.format(Locale.US, "%d ms %s", System.currentTimeMillis() - lastFrameMs, AppLang.t(c, "前", "ago"))
        }
        val stage = when {
            online && (pushFrames + osdFrames) > 0L -> AppLang.t(c, "接收中（已收到摇杆帧）", "receiving stick frames")
            online -> AppLang.t(c, "已连接，等待摇杆帧", "connected, waiting for stick frames")
            else -> AppLang.t(c, "未连接", "disconnected")
        }
        return AppLang.t(
            c,
            "RC331 检测：$stage · PUSH 帧 $pushFrames / OSD 帧 $osdFrames · 最近一帧：$ago",
            "RC331 detect: $stage · PUSH frames $pushFrames / OSD frames $osdFrames · last frame: $ago"
        )
    }

    private fun runLoop(myGen: Int) {
        var lastReport = ""
        fun note(text: String) {
            if (text == lastReport) return
            lastReport = text
            report(text)
        }

        var waitMs = 300L
        while (gen.get() == myGen) {
            var s: Socket? = null
            var connected = false
            try {
                note("RC331：正在连接 127.0.0.1:40007 …")
                s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress("127.0.0.1", PORT), 700)
                s.soTimeout = 200
                socket = s
                connected = true
                online = true
                handshakeStage = 3
                note("RC331：已连接 127.0.0.1:40007，等待摇杆帧…")
                waitMs = 300L

                readSession(s, myGen, ::note)

                if (gen.get() != myGen) break
                note("RC331：连接断开，正在重连…")
            } catch (e: Exception) {
                if (gen.get() != myGen) break
                val msg = "RC331：连接 40007 失败（${e.javaClass.simpleName}: ${e.message ?: "无详细信息"}），正在重试…"
                note(msg)
                Log.w(TAG, msg)
            } finally {
                try {
                    s?.close()
                } catch (_: Exception) {
                }
                if (socket === s) socket = null
                online = false
                if (gen.get() == myGen) handshakeStage = 1
            }
            if (connected) waitMs = 300L else waitMs = (waitMs + 250L).coerceAtMost(1500L)

            // 等一会儿再重连（可被 stop() / 新 start() 打断）
            var waited = 0L
            while (gen.get() == myGen && waited < waitMs) {
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    break
                }
                waited += 50
            }
        }
    }

    /** 一次连接里的读取循环（旧版同款）：处理粘包/半包，同时每 1 秒发一帧 13 号轮询 */
    private fun readSession(s: Socket, myGen: Int, note: (String) -> Unit) {
        val input: InputStream = s.getInputStream()
        val output = s.getOutputStream()
        val acc = ByteArray(8192)
        var accLen = 0
        val tmp = ByteArray(2048)

        var seq = 0
        var nextPoll = System.nanoTime() + 500_000_000L   // 连上后 0.5 秒发第一帧轮询
        var firstFrame = true
        var lastFrameNs = 0L
        var silentReported = false
        var lastFrameKind = ""
        val connectedNs = System.nanoTime()

        while (gen.get() == myGen) {
            val now = System.nanoTime()
            if (now >= nextPoll) {
                // 和 v0.1.3 完全相同的轮询帧：13 字节，b[4]=2，b[5]=13，b[10]=0
                val frame = buildPollFrame(13, 0, seq and 0xFFFF)
                seq++
                output.write(frame)
                output.flush()
                nextPoll = now + 1_000_000_000L
            }

            val r = try {
                input.read(tmp)
            } catch (_: SocketTimeoutException) {
                // 读取超时：只提示，不断开（旧版同款）
                val t = System.nanoTime()
                if (!firstFrame && !silentReported && t - lastFrameNs > 1_500_000_000L) {
                    silentReported = true
                    note("RC331：已连接，但 1.5 秒没有收到摇杆帧（服务未推送？）")
                } else if (firstFrame && !silentReported && t - connectedNs > 2_000_000_000L) {
                    silentReported = true
                    note("RC331：已连接 127.0.0.1:40007，但 2 秒内没有收到摇杆帧（服务没推送）")
                }
                continue
            }
            if (r < 0) throw IOException("对端关闭连接")
            if (r == 0) continue

            if (accLen + r > acc.size) {
                val keep = accLen / 2
                System.arraycopy(acc, keep, acc, 0, accLen - keep)
                accLen -= keep
            }
            System.arraycopy(tmp, 0, acc, accLen, r)
            accLen += r

            var off = 0
            while (true) {
                // 找帧头 0x55
                while (off < accLen && (acc[off].toInt() and 0xFF) != 0x55) off++
                if (accLen - off < 4) break

                val b2 = acc[off + 2].toInt() and 0xFF
                val len = (acc[off + 1].toInt() and 0xFF) or ((b2 and 0x03) shl 8)
                val ver = b2 ushr 2
                if (ver != 1 || len < 13 || len > 2048) {
                    off++
                    continue
                }
                if (accLen - off < len) break   // 还没收全，等下一次 read

                if ((crc(acc, off, 3, 0x77, 0x8C) and 0xFF) != (acc[off + 3].toInt() and 0xFF)) {
                    off++
                    continue
                }
                if (crc(acc, off, len, 0x3692, 0x8408) != 0) {
                    off++
                    continue
                }

                lastFrameNs = System.nanoTime()
                lastFrameMs = System.currentTimeMillis()

                // ---- 摇杆 / 按键 / 波轮帧（b[9] == 6）：OSD 38 字节 / PUSH 30 字节 ----
                if (u8(acc, off + 9) == 6) {
                    val out = FloatArray(4)
                    val kind = parseStickFrame(acc, off, len, out)
                    if (kind != null) {
                        if (kind == "OSD") {
                            osdFrames++
                        } else {
                            // PUSH 帧：除了摇杆，还带按键和左右波轮
                            pushFrames++
                            val keys = parseKeys(acc, off)
                            val w1 = u16le(acc, off + 24)
                            val w2 = u16le(acc, off + 26)
                            try {
                                onControls?.invoke(keys, scale(w1), scale(w2))
                            } catch (t: Throwable) {
                                Log.w(TAG, "onControls 回调异常：${t.message}")
                            }
                        }
                        if (firstFrame || kind != lastFrameKind) {
                            firstFrame = false
                            lastFrameKind = kind
                            note("RC331：已收到摇杆帧（$kind）")
                        }
                        try {
                            onSticks?.invoke(out)
                        } catch (t: Throwable) {
                            Log.w(TAG, "onSticks 回调异常：${t.message}")
                        }
                    }
                }
                off += len
            }

            if (off > 0) {
                System.arraycopy(acc, off, acc, 0, accLen - off)
                accLen -= off
            }
        }
    }

    /**
     * 解析一帧摇杆数据（和 v0.1.3 能用的版本一字不差）。
     * 成功返回帧类型字符串（"OSD" / "PUSH"）并填 out；不是摇杆帧返回 null。
     */
    private fun parseStickFrame(b: ByteArray, off: Int, len: Int, out: FloatArray): String? {
        if (len < 13 || u8(b, off + 9) != 6) return null
        val cmd = u8(b, off + 10)
        if (cmd == 1) {
            // OSD 38 字节：b[8] & 0x8F == 0x80，b[11] == 0
            if (len == 38 && (u8(b, off + 8) and 0x8F) == 0x80 && u8(b, off + 11) == 0) {
                val raw = IntArray(4)
                var mask = 0
                var i = 12
                while (i < 36) {
                    val id = u8(b, off + i) and 0x7F
                    val v = u16le(b, off + i + 1)
                    if (id in 1..4 && v in 300..1750) {
                        raw[id - 1] = v
                        mask = mask or (1 shl (id - 1))
                    }
                    i += 3
                }
                if (mask == 0x0F) {
                    fillAxes(out, raw[0], raw[1], raw[2], raw[3])
                    return "OSD"
                }
            }
            return null
        }
        if (cmd == 0xAE) {
            // PUSH 30 字节：b[8] & 0x8F == 0，偏移 16/18/20/22 四个 u16（<=2047）
            if (len == 30 && (u8(b, off + 8) and 0x8F) == 0) {
                val p1 = u16le(b, off + 16)
                val p2 = u16le(b, off + 18)
                val p3 = u16le(b, off + 20)
                val p4 = u16le(b, off + 22)
                if ((p1 or p2 or p3 or p4) <= 0x7FF) {
                    fillAxes(out, p1, p2, p3, p4)
                    return "PUSH"
                }
            }
            return null
        }
        return null
    }

    /** PUSH 帧里的按键位（Rc331Input.KEY_*） */
    private fun parseKeys(b: ByteArray, off: Int): Int {
        var keys = 0
        if ((u8(b, off + 12) and 1) != 0) keys = keys or KEY_RECORD
        if ((u8(b, off + 11) and 0x40) != 0) keys = keys or KEY_SHOT
        if ((u8(b, off + 11) and 0x80) != 0) keys = keys or KEY_HALF
        if ((u8(b, off + 13) and 4) != 0) keys = keys or KEY_RTH
        return keys
    }

    /** 和模拟器 a$b(IIII) 的打包顺序一致：out = [p4, p3, p1, p2] */
    private fun fillAxes(out: FloatArray, p1: Int, p2: Int, p3: Int, p4: Int) {
        out[0] = scale(p4)
        out[1] = scale(p3)
        out[2] = scale(p1)
        out[3] = scale(p2)
    }

    private fun scale(raw: Int): Float = ((raw - 1024) / 660f).coerceIn(-1f, 1f)

    /**
     * 旧版同款轮询帧（13 字节）：
     * b[0]=0x55, b[1]=13, b[2]=4, b[3]=crc8, b[4]=0x02, b[5]=type, b[6..7]=seq,
     * b[8]=0x40, b[9]=0, b[10]=p1, b[11]=0, b[12]=0, 末尾 2 字节 crc16。
     */
    private fun buildPollFrame(type: Int, p1: Int, seq: Int): ByteArray {
        val total = 13
        val b = ByteArray(total)
        b[0] = 0x55
        b[1] = total.toByte()
        b[2] = 0x04
        b[3] = crc(b, 0, 3, 0x77, 0x8C).toByte()
        b[4] = 0x02
        b[5] = type.toByte()
        b[6] = (seq and 0xFF).toByte()
        b[7] = ((seq ushr 8) and 0xFF).toByte()
        b[8] = 0x40
        b[10] = p1.toByte()
        val c = crc(b, 0, total - 2, 0x3692, 0x8408)
        b[total - 2] = (c and 0xFF).toByte()
        b[total - 1] = ((c ushr 8) and 0xFF).toByte()
        return b
    }

    /** 与模拟器 a.c(buf, count, init, poly) 完全相同的逐位 CRC（LSB 优先右移） */
    private fun crc(buf: ByteArray, off: Int, count: Int, init: Int, poly: Int): Int {
        var c = init
        var i = 0
        while (i < count) {
            c = c xor (buf[off + i].toInt() and 0xFF)
            var bit = 0
            while (bit < 8) {
                val lsb = c and 1
                c = c ushr 1
                if (lsb != 0) c = c xor poly
                bit++
            }
            i++
        }
        return c
    }

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    private fun u16le(b: ByteArray, i: Int): Int = u8(b, i) or (u8(b, i + 1) shl 8)

    private fun report(text: String) {
        statusText = text
        Log.i(TAG, text)
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) onState?.invoke(text)
            else main.post { onState?.invoke(text) }
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "Rc331Input"
        const val PORT = 40007

        // onControls 的按键位（与悟3模拟器 readCameraControls() 的位对应关系兼容）
        const val KEY_RECORD = 1     // 录像   b[12] bit0
        const val KEY_SHOT = 2       // 拍照全按 b[11] bit6
        const val KEY_HALF = 4       // 半按拍照 b[11] bit7
        const val KEY_RTH = 8        // 返航   b[13] bit2
    }
}
