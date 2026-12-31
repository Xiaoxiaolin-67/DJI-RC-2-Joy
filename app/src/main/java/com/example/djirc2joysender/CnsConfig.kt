package com.example.djirc2joysender

import android.content.Context

/**
 * CNS 键（飞行模式 C / N / S）和测试页设置的统一读写。
 * 主界面「设置」页 和 测试通信页里的「设置」共用同一份 SharedPreferences（rc2_prefs）。
 */
object CnsConfig {

    const val PREFS = "rc2_prefs"

    // ---- CNS 键形态 ----
    /** 合并单键：一个 CNS 键（按下 = B 掩码 bit6） */
    const val MODE_SINGLE = "single"
    /** 分开三键：C / N / S 三个按键，点哪个切哪档 */
    const val MODE_SPLIT = "split"
    /** 滑条：C — N — S 三档滑条，靠近自动吸附 */
    const val MODE_SLIDER = "slider"

    const val KEY_MODE = "cns_mode"
    const val KEY_GEAR = "cns_gear"     // 0=C 1=N 2=S
    const val KEY_ACRO = "acro_mode"    // 穿越机模式（测试页设置里）

    const val GEAR_C = 0
    const val GEAR_N = 1
    const val GEAR_S = 2

    val GEAR_NAMES = arrayOf("C", "N", "S")

    fun getMode(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, MODE_SINGLE) ?: MODE_SINGLE

    fun setMode(ctx: Context, mode: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode).apply()
    }

    fun getGear(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_GEAR, GEAR_N).coerceIn(GEAR_C, GEAR_S)

    fun setGear(ctx: Context, gear: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_GEAR, gear.coerceIn(GEAR_C, GEAR_S)).apply()
    }

    fun isAcro(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ACRO, false)

    fun setAcro(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ACRO, on).apply()
    }

    fun modeLabel(mode: String): String = when (mode) {
        MODE_SPLIT -> "分开三键"
        MODE_SLIDER -> "滑条"
        else -> "合并单键"
    }

    fun hint(mode: String): String = when (mode) {
        MODE_SPLIT -> "分开三键：点 C / N / S 哪个键就切到哪一档，并保持住；点哪个发 CNS,0 / CNS,1 / CNS,2。"
        MODE_SLIDER -> "滑条：C — N — S 三档，向左拨到 C、向右拨到 S；靠近某一档会自动吸附并输出该档。"
        else -> "合并单键：只显示一个 CNS 键，按住 = 发 CNS 信号（按键掩码 bit6）。"
    }
}