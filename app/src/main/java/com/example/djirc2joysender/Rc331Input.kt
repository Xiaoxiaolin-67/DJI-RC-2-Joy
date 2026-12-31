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
 * 本版（v0.1.4）按悟3模拟器的反汇编结果把协议补完整：
 *
 * 1) 会话握手（之前「一会连上、一会掉」的主因：只发 13 号轮询，没有做握手）：
 *    - 先发 14 字节 hello：b[5]=0, b[10]=12, 多带 1 字节（b[13]=0）；
 *    - 服务回包 b[5]==2、b[10]==12 且序号对得上 → 记下 session = b[4]；
 *    - 发 13 字节 ack：b[5]=session, b[10]=255；
 *    - 回包 b[5]==2、b[10]==255 且 b[4]==session → 会话在线（模拟器里的 j=true）；
 *    - 在线后每 1 秒发一帧 13 号轮询：b[5]=13, b[10]=0。
 *    握手 6 秒没完成，或在线后 3 秒没收到任何帧 → 主动断开重连。
 *
 * 2) 按键（PUSH 30 字节帧）：
 *    - 录像   ：b[12] bit0
 *    - 拍照全按：b[11] bit6
 *    - 半按拍照：b[11] bit7
 *    - 返航   ：b[13] bit2（模拟器里对应 0x04000000 那一位，暂按返航处理）
 *
 * 3) 波轮（PUSH 30 字节帧）：
 *    - 波轮 1：b[24..25] 小端 u16（≤2047）
 *    - 波轮 2：b[26..27] 小端 u16（≤2047）
 *    和摇杆同样按 (raw - 1024) / 660 换算到 -1..1。
 *
 * 4) 连接线程用「代号 generation」隔离：start() 会换新代号，旧线程自行退出，
 *    避免快速开关监听时新旧线程同时抢 40007 端口导致不断掉线。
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
    @Volatile var handshakeStage: Int = 0   // 0 未连接 / 1 握手中 / 2 会话确认中 / 3 在线
        private set
    @Volatile var sessionId: Int = -1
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
            online -> AppLang.t(c, "会话在线", "session online")
            handshakeStage == 2 -> AppLang.t(c, "会话确认中", "confirming session")
            handshakeStage == 1 -> AppLang.t(c, "握手中", "handshaking")
            else -> AppLang.t(c, "未连接", "disconnected")
        }
        return AppLang.t(
            c,
            "RC331 检测：$stage · session=$sessionId · PUSH 帧 $pushFrames / OSD 帧 $osdFrames · 最近一帧：$ago",
            "RC331 detect: $stage · session=$sessionId · PUSH frames $pushFrames / OSD frames $osdFrames · last frame: $ago"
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
                s.soTimeout = 120
                socket = s
                connected = true
                note("RC331：已连接 127.0.0.1:40007，开始握手…")

                val why = readSession(s, myGen, ::note)
                if (gen.get() != myGen) break
                note("RC331：连接断开（$why），正在重连…")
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
            if (connected) waitMs = 250L else waitMs = (waitMs + 250L).coerceAtMost(1500L)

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

    /** 一次连接里的读取循环：解析粘包/半包，并按协议发握手帧 / ack / 1 秒轮询。返回断开原因 */
    private fun readSession(s: Socket, myGen: Int, note: (String) -> Unit): String {
        val input: InputStream = s.getInputStream()
        val output = s.getOutputStream()
        val acc = ByteArray(8192)
        var accLen = 0
        val tmp = ByteArray(2048)

        var seq = 0
        var lastSeq = -1
        var lastType = -1
        var session = -1
        var stage = 0          // 0=hello 1=等 session ack 2=在线
        val startedNs = System.nanoTime()
        var dueNs = startedNs + 80_000_000L
        var retryLeft = 0
        var lastFrameNs = startedNs

        fun send(b5: Int, b10: Int, extra: Boolean) {
            val f = buildFrame(b5, b10, seq and 0xFFFF, extra)
            seq++
            lastSeq = (seq - 1) and 0xFFFF
            lastType = b10
            output.write(f)
            output.flush()
        }

        while (gen.get() == myGen) {
            val now = System.nanoTime()
            if (now >= dueNs) {
                when (stage) {
                    0 -> {
                        send(0, 12, true)
                        retryLeft++
                        if (retryLeft > 4) return "握手无响应"
                        dueNs = now + 500_000_000L
                    }
                    1 -> {
                        send(session, 255, false)
                        retryLeft++
                        if (retryLeft > 4) return "会话确认无响应"
                        dueNs = now + 500_000_000L
                    }
                    else -> {
                        send(13, 0, false)
                        dueNs = now + 1_000_000_000L
                    }
                }
            }

            // 看门狗
            if (stage == 2 && now - lastFrameNs > 3_000_000_000L) return "3 秒未收到推送"
            if (stage < 2 && now - startedNs > 6_000_000_000L) return "握手超时"

            val r = try {
                input.read(tmp)
            } catch (_: SocketTimeoutException) {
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
                while (off < accLen && (acc[off].toInt() and 0xFF) != 0x55) off++
                if (accLen - off < 4) break

                val b2 = acc[off + 2].toInt() and 0xFF
                val len = (acc[off + 1].toInt() and 0xFF) or ((b2 and 0x03) shl 8)
                val ver = b2 ushr 2
                if (ver != 1 || len < 13 || len > 2048) {
                    off++
                    continue
                }
                if (accLen - off < len) break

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

                // ---- 会话控制帧（b[5] == 2）：握手 / 会话确认 ----
                if (u8(acc, off + 5) == 2) {
                    val rxSeq = u8(acc, off + 6) or (u8(acc, off + 7) shl 8)
                    val rxType = u8(acc, off + 10)
                    val rxSess = u8(acc, off + 4)
                    if (rxSeq == lastSeq) {
                        if (stage == 0 && rxType == 12 && lastType == 12 &&
                            (len == 13 || u8(acc, off + 11) != 0)
                        ) {
                            session = rxSess
                            sessionId = session
                            handshakeStage = 2
                            stage = 1
                            retryLeft = 0
                            dueNs = System.nanoTime()
                            note("RC331：握手成功（session=$session），发送会话确认…")
                        } else if (stage == 1 && rxType == 255 && lastType == 255 && rxSess == session) {
                            stage = 2
                            online = true
                            handshakeStage = 3
                            retryLeft = 0
                            dueNs = System.nanoTime() + 1_000_000_000L
                            note("RC331：会话在线，开始接收摇杆 / 按键 / 波轮")
                        }
                    }
                    off += len
                    continue
                }

                // ---- 摇杆帧（b[9] == 6）：OSD 38 字节 / PUSH 30 字节 ----
                if (u8(acc, off + 9) == 6) {
                    val cmd = u8(acc, off + 10)
                    if (cmd == 1 && len == 38 && (u8(acc, off + 8) and 0x8F) == 0x80 && u8(acc, off + 11) == 0) {
                        val raw = IntArray(4)
                        var mask = 0
                        var i = 12
                        while (i < 36) {
                            val id = u8(acc, off + i) and 0x7F
                            val v = u16le(acc, off + i + 1)
                            if (id in 1..4 && v in 300..1750) {
                                raw[id - 1] = v
                                mask = mask or (1 shl (id - 1))
                            }
                            i += 3
                        }
                        if (mask == 0x0F) {
                            osdFrames++
                            val out = FloatArray(4)
                            fillAxes(out, raw[0], raw[1], raw[2], raw[3])
                            try {
                                onSticks?.invoke(out)
                            } catch (t: Throwable) {
                                Log.w(TAG, "onSticks 回调异常：${t.message}")
                            }
                        }
                    } else if (cmd == 0xAE && len == 30 && (u8(acc, off + 8) and 0x8F) == 0) {
                        val p1 = u16le(acc, off + 16)
                        val p2 = u16le(acc, off + 18)
                        val p3 = u16le(acc, off + 20)
                        val p4 = u16le(acc, off + 22)
                        val w1 = u16le(acc, off + 24)
                        val w2 = u16le(acc, off + 26)
                        if ((p1 or p2 or p3 or p4 or w1 or w2) <= 0x7FF) {
                            pushFrames++
                            val out = FloatArray(4)
                            fillAxes(out, p1, p2, p3, p4)

                            var keys = 0
                            if ((u8(acc, off + 12) and 1) != 0) keys = keys or KEY_RECORD
                            if ((u8(acc, off + 11) and 0x40) != 0) keys = keys or KEY_SHOT
                            if ((u8(acc, off + 11) and 0x80) != 0) keys = keys or KEY_HALF
                            if ((u8(acc, off + 13) and 4) != 0) keys = keys or KEY_RTH

                            try {
                                onSticks?.invoke(out)
                            } catch (t: Throwable) {
                                Log.w(TAG, "onSticks 回调异常：${t.message}")
                            }
                            try {
                                onControls?.invoke(keys, scale(w1), scale(w2))
                            } catch (t: Throwable) {
                                Log.w(TAG, "onControls 回调异常：${t.message}")
                            }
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
        return "stopped"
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
     * 模拟器 a.b(IIIZ)[B 的等效实现：
     * b[0]=0x55, b[1]=len, b[2]=4, b[3]=crc8, b[4]=0, b[5]=b5, b[6..7]=seq,
     * b[8]=0x40, b[10]=b10, 末尾 2 字节 crc16；extra=true 时总长 14（b[13]=0），否则 13。
     */
    private fun buildFrame(b5: Int, b10: Int, seq: Int, extra: Boolean): ByteArray {
        val total = if (extra) 14 else 13
        val b = ByteArray(total)
        b[0] = 0x55
        b[1] = total.toByte()
        b[2] = 0x04
        b[3] = crc(b, 0, 3, 0x77, 0x8C).toByte()
        b[5] = b5.toByte()
        b[6] = (seq and 0xFF).toByte()
        b[7] = ((seq ushr 8) and 0xFF).toByte()
        b[8] = 0x40
        b[10] = b10.toByte()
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
