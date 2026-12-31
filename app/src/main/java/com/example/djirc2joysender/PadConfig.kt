package com.example.djirc2joysender

import android.content.Context

/**
 * 摇杆通用设置（主界面 / 「设置」页 / 测试通信页设置弹窗 共用同一份 rc2_prefs）：
 *   · Y 轴反向：打开后发出摇杆包时 ly / ry 取反（主界面和测试通信页都生效）
 *   · 一键内八（CSC，仅 DJI FPV 虚拟飞行用）的固定摇杆值和保持时间
 */
object PadConfig {

    const val PREFS = "rc2_prefs"
    const val KEY_INVERT_Y = "invert_y"
    const val KEY_PHYSICS_STICK = "test_physics_stick"

    fun isInvertY(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_INVERT_Y, false)

    fun setInvertY(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_INVERT_Y, on).apply()
    }

    /** 测试页「更真实的物理 RC2 摇杆」：开启后模拟摇杆松手会像真实 RC2 弹簧一样回弹回中 */
    fun isPhysicsStick(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PHYSICS_STICK, false)

    fun setPhysicsStick(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PHYSICS_STICK, on).apply()
    }

    // ---------- 一键内八（内八 = 两根摇杆同时往内侧下方打）----------
    // App 坐标：X 向右为正，Y 向下为正
    //   左摇杆：右下角 → lx = +1，ly = +1（油门最低 + 偏航右）
    //   右摇杆：左下角 → rx = -1，ry = +1（俯仰下 + 横滚左）
    const val CSC_LX = 1f
    const val CSC_LY = 1f
    const val CSC_RX = -1f
    const val CSC_RY = 1f

    /** 保持多久后自动松手（毫秒）：模拟“打出内八保持一下 → 立刻松手” */
    const val CSC_HOLD_MS = 1200L
}