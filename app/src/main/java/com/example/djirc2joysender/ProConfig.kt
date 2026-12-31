package com.example.djirc2joysender

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * 高级功能（VIP）参数与配置方案（v0.1.4 新增）
 *
 * 全部存在 rc2_prefs 里，只有 Vip.isPro(ctx) == true（输入高级激活码后）才在界面上可改。
 *   · 高级摇杆参数：死区、灵敏度、曲线（线性 / 指数 / S 曲线）、X 轴反向
 *   · 摇杆和按键布局：摇杆 / 波轮视图的大小、透明度
 *   · 按键和波轮高级映射：波轮灵敏度、波轮反向
 *   · 声音和震动反馈：按键震动反馈
 *   · 连接和网络优化：UDP / WiFi 发送频率（20 / 50 / 100 次/秒）
 *   · 多方案管理：3 个配置方案槽位（保存 / 读取 / 删除）
 *   · 模拟器专属配置：悟3模拟器 / DJI FPV / 穿越机 / 恢复默认
 *   · 主题：3 套基础主题免费，其余 9 套 VIP 专属
 */
object ProConfig {

    private const val PREFS = "rc2_prefs"

    const val CURVE_LINEAR = 0
    const val CURVE_EXP = 1
    const val CURVE_SMOOTH = 2

    /** 免费主题（3 套）：经典黑、纯白、墨白（极简）；其余 9 套 VIP 专属 */
    val FREE_THEME_IDS = setOf("classic_dark", "pure_white", "ink_white")

    fun isThemeFree(id: String): Boolean = id in FREE_THEME_IDS

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- 高级摇杆参数 ----------------

    fun deadZone(c: Context): Float =
        sp(c).getFloat("pro_deadzone", 0.06f).coerceIn(0f, 0.30f)

    fun setDeadZone(c: Context, v: Float) {
        sp(c).edit().putFloat("pro_deadzone", v.coerceIn(0f, 0.30f)).apply()
    }

    fun sensitivity(c: Context): Float =
        sp(c).getFloat("pro_sensitivity", 1f).coerceIn(0.5f, 2f)

    fun setSensitivity(c: Context, v: Float) {
        sp(c).edit().putFloat("pro_sensitivity", v.coerceIn(0.5f, 2f)).apply()
    }

    fun curve(c: Context): Int = sp(c).getInt("pro_curve", CURVE_LINEAR).coerceIn(0, 2)

    fun setCurve(c: Context, v: Int) {
        sp(c).edit().putInt("pro_curve", v.coerceIn(0, 2)).apply()
    }

    fun invertX(c: Context): Boolean = sp(c).getBoolean("pro_invert_x", false)

    fun setInvertX(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("pro_invert_x", on).apply()
    }

    // ---------------- 摇杆和按键布局 ----------------

    /** 摇杆 / 波轮视图大小：60% ~ 140%，默认 100% */
    fun stickSize(c: Context): Int = sp(c).getInt("pro_stick_size", 100).coerceIn(60, 140)

    fun setStickSize(c: Context, v: Int) {
        sp(c).edit().putInt("pro_stick_size", v.coerceIn(60, 140)).apply()
    }

    /** 摇杆 / 波轮视图透明度：30% ~ 100%，默认 100% */
    fun stickAlpha(c: Context): Int = sp(c).getInt("pro_stick_alpha", 100).coerceIn(30, 100)

    fun setStickAlpha(c: Context, v: Int) {
        sp(c).edit().putInt("pro_stick_alpha", v.coerceIn(30, 100)).apply()
    }

    // ---------------- 按键和波轮高级映射 ----------------

    fun wheelSens(c: Context): Float =
        sp(c).getFloat("pro_wheel_sens", 1f).coerceIn(0.5f, 2f)

    fun setWheelSens(c: Context, v: Float) {
        sp(c).edit().putFloat("pro_wheel_sens", v.coerceIn(0.5f, 2f)).apply()
    }

    fun wheelInvert(c: Context): Boolean = sp(c).getBoolean("pro_wheel_invert", false)

    fun setWheelInvert(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("pro_wheel_invert", on).apply()
    }

    // ---------------- 声音和震动反馈 ----------------

    fun vibrate(c: Context): Boolean = sp(c).getBoolean("pro_vibrate", false)

    fun setVibrate(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("pro_vibrate", on).apply()
    }

    // ---------------- 连接和网络优化 ----------------

    /** UDP / WiFi 发送频率（次/秒）：20 / 50 / 100，默认 50 */
    fun sendHz(c: Context): Int {
        val v = sp(c).getInt("pro_send_hz", 50)
        return if (v == 20 || v == 50 || v == 100) v else 50
    }

    fun setSendHz(c: Context, v: Int) {
        val hz = if (v == 20 || v == 100) v else 50
        sp(c).edit().putInt("pro_send_hz", hz).apply()
    }

    // ---------------- 摇杆曲线运算 ----------------

    /**
     * 把 -1..1 的原始摇杆值按 死区 → 曲线 → 灵敏度 处理，返回 -1..1。
     * 死区外的部分重新映射到 0..1，避免过死区后突然跳一下。
     */
    fun shape(v: Float, deadZone: Float, curve: Int, sens: Float): Float {
        val a = abs(v)
        if (a <= deadZone) return 0f
        var n = ((a - deadZone) / (1f - deadZone)).coerceIn(0f, 1f)
        n = when (curve) {
            CURVE_EXP -> n.pow(1.8f)
            CURVE_SMOOTH -> n * n * (3f - 2f * n)
            else -> n
        }
        return (sign(v) * n * sens).coerceIn(-1f, 1f)
    }

    // ---------------- 多方案管理（3 个槽位） ----------------

    private val PROFILE_KEYS = listOf(
        "target_ip", "target_port", "mouse_mode", "invert_y",
        "pro_deadzone", "pro_sensitivity", "pro_curve", "pro_invert_x",
        "pro_stick_size", "pro_stick_alpha", "pro_wheel_sens", "pro_wheel_invert",
        "pro_vibrate", "pro_send_hz",
        "output_mode", "cns_mode", "cns_gear", "app_theme"
    )

    private fun profileKey(slot: Int) = "pro_profile_$slot"

    fun hasProfile(c: Context, slot: Int): Boolean = sp(c).contains(profileKey(slot))

    /** 把当前配置保存到方案槽位（0..2） */
    fun saveProfile(c: Context, slot: Int) {
        val all = sp(c).all
        val obj = JSONObject()
        for (k in PROFILE_KEYS) {
            val v = all[k] ?: continue
            obj.put(k, v)
        }
        sp(c).edit().putString(profileKey(slot), obj.toString()).apply()
    }

    /** 读取方案槽位并写回当前配置；没有这个方案返回 false */
    fun loadProfile(c: Context, slot: Int): Boolean {
        val raw = sp(c).getString(profileKey(slot), null) ?: return false
        return try {
            val obj = JSONObject(raw)
            val e = sp(c).edit()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                when (val v = obj.get(k)) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Double -> e.putFloat(k, v.toFloat())
                    is String -> e.putString(k, v)
                }
            }
            e.apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun deleteProfile(c: Context, slot: Int) {
        sp(c).edit().remove(profileKey(slot)).apply()
    }

    // ---------------- 模拟器专属预设 ----------------

    /**
     * 一键套用模拟器预设：
     *   w3     悟3模拟器（Y 轴反向 + 默认死区）
     *   fpv    DJI FPV 虚拟飞行（低死区 + 线性）
     *   acro   穿越机 / 穿越机模拟器（指数曲线 + 灵敏度 1.2）
     *   reset  恢复默认（关闭所有高级参数）
     */
    fun applyPreset(c: Context, id: String) {
        when (id) {
            "w3" -> {
                setDeadZone(c, 0.05f)
                setSensitivity(c, 1f)
                setCurve(c, CURVE_LINEAR)
                setInvertX(c, false)
                setWheelSens(c, 1f)
                setWheelInvert(c, false)
                PadConfig.setInvertY(c, true)
            }
            "fpv" -> {
                setDeadZone(c, 0.03f)
                setSensitivity(c, 1f)
                setCurve(c, CURVE_LINEAR)
                setInvertX(c, false)
                setWheelSens(c, 1f)
                setWheelInvert(c, false)
                PadConfig.setInvertY(c, false)
            }
            "acro" -> {
                setDeadZone(c, 0.08f)
                setSensitivity(c, 1.2f)
                setCurve(c, CURVE_EXP)
                setInvertX(c, false)
                setWheelSens(c, 1.2f)
                setWheelInvert(c, false)
                PadConfig.setInvertY(c, false)
            }
            else -> {
                setDeadZone(c, 0.06f)
                setSensitivity(c, 1f)
                setCurve(c, CURVE_LINEAR)
                setInvertX(c, false)
                setStickSize(c, 100)
                setStickAlpha(c, 100)
                setWheelSens(c, 1f)
                setWheelInvert(c, false)
                setVibrate(c, false)
                setSendHz(c, 50)
                PadConfig.setInvertY(c, false)
            }
        }
    }
}
