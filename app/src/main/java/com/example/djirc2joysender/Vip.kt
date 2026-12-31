package com.example.djirc2joysender

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 高级功能（VIP）激活码体系（v0.1.4 新增）
 *
 * 和灵动岛兑换码（[Codes.REDEEM_CODES]）完全分开：
 *   - 灵动岛兑换码：只解锁灵动岛（悬浮窗）功能；
 *   - 高级激活码（这里的 VIP_CODES）：解锁「高级功能中心」里的全部 VIP 功能：
 *     高级主题、摇杆死区 / 灵敏度 / 曲线 / X 轴反向、摇杆大小与透明度、
 *     波轮灵敏度与反向、按键震动反馈、UDP 发送频率、多方案保存、模拟器专属预设。
 *
 * 每个高级激活码永久有效、可以重复使用（不消耗），每次输入都按该码对应的有效期从当前时间重新计时。
 * 格式同样是 XXXXX-XXXXX-XXXXX-XXXXX-XXXXX（5 组 × 5 位），但每一组内容都和灵动岛兑换码不同。
 */
object Vip {

    private const val PREFS = "rc2_prefs"
    private const val KEY_UNTIL = "vip_until"
    private const val KEY_LABEL = "vip_label"
    private const val KEY_TIER = "vip_tier"

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** 一档高级激活码：code 激活码，label 有效期名字，durationMs 有效时长（Long.MAX_VALUE = 永久） */
    data class VipCode(val code: String, val label: String, val durationMs: Long)

    /**
     * 高级激活码（5 档）：
     *   一天、一周、一个月、一年、永久
     * 注意：每一串都和灵动岛兑换码不同，不能混用。
     */
    val VIP_CODES: List<VipCode> = listOf(
        VipCode("VDP2Q-7XMK4-3WT9H-5NZ8D-2RCF6", "一天", 1L * DAY_MS),
        VipCode("VWP9Q-3XMK2-8WT6H-4NZ7D-5RCF2", "一周", 7L * DAY_MS),
        VipCode("VMP7Q-4XK9T-2WB6H-8NZ3D-5RCF2", "一个月", 30L * DAY_MS),
        VipCode("VYP3M-8XQK2-4WT9H-6NZ7D-3RCF5", "一年", 365L * DAY_MS),
        VipCode("VLP9Q-3XMK7-6WT2H-9NZ4D-8RCF2", "永久", Long.MAX_VALUE)
    )

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalize(s: String): String = s.trim().uppercase().replace(" ", "")

    /** 按输入找对应的高级激活码，找不到返回 null */
    fun findCode(input: String): VipCode? {
        val n = normalize(input)
        if (n.isEmpty()) return null
        return VIP_CODES.firstOrNull { normalize(it.code) == n }
    }

    /** 到期时间戳（毫秒）：Long.MAX_VALUE = 永久；0 = 从未激活 */
    fun until(c: Context): Long = sp(c).getLong(KEY_UNTIL, 0L)

    fun label(c: Context): String = sp(c).getString(KEY_LABEL, "") ?: ""

    /** 是否处于 VIP 有效期内 */
    fun isPro(c: Context): Boolean {
        val u = until(c)
        return u == Long.MAX_VALUE || u > System.currentTimeMillis()
    }

    /** 用高级激活码解锁：按码对应的有效期从当前时间重新算到期时间 */
    fun unlock(c: Context, vc: VipCode): String {
        val now = System.currentTimeMillis()
        val newUntil = if (vc.durationMs >= Long.MAX_VALUE / 2) Long.MAX_VALUE else now + vc.durationMs
        sp(c).edit()
            .putLong(KEY_UNTIL, newUntil)
            .putString(KEY_LABEL, vc.label)
            .apply()
        return describe(c, vc.label, newUntil)
    }

    /** 「高级会员 · 一年（有效期至 2027-12-31 20:30）」 / 「VIP · 1 year (valid until ...)」 */
    fun describe(c: Context, label: String, until: Long): String {
        val en = AppLang.isEn(c)
        val name = when {
            label.isEmpty() -> if (en) "VIP" else "高级会员"
            en -> labelEn(label)
            else -> label
        }
        return if (until == Long.MAX_VALUE) {
            if (en) "VIP · $name (lifetime)" else "高级会员 · $name（永久有效）"
        } else {
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            if (en) "VIP · $name (valid until ${f.format(Date(until))})"
            else "高级会员 · $name（有效期至 ${f.format(Date(until))}）"
        }
    }

    /** 设置页「VIP 状态」那一行用的文字 */
    fun stateText(c: Context): String {
        val en = AppLang.isEn(c)
        val u = until(c)
        if (u > 0L && isPro(c)) {
            return (if (en) "Activated · " else "已激活 · ") + describe(c, label(c), u)
        }
        if (u > 0L && u != Long.MAX_VALUE) {
            return if (en) "Expired (enter a VIP code again)" else "已过期（请重新输入高级激活码）"
        }
        return if (en) "Not activated (free user)" else "未激活（普通用户）"
    }

    private fun labelEn(label: String): String = when (label) {
        "一天" -> "1 day"
        "一周" -> "1 week"
        "一个月" -> "1 month"
        "一年" -> "1 year"
        "永久" -> "Lifetime"
        else -> label
    }
}
