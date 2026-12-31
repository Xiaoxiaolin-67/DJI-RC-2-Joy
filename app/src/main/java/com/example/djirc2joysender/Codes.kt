package com.example.djirc2joysender

import android.content.Context

/**
 * 激活码 / 兑换码（写死在 App 里，不联网验证）
 *
 *  格式统一为 XXXXX-XXXXX-XXXXX-XXXXX-XXXXX（5 组 × 5 位）
 *
 *  - ACTIVATION_KEY：首次启动、以及每次更新版本后的首次启动，要输入的激活验证码
 *  - REDEEM_CODES  ：灵动岛兑换码，一个码对应一种有效期：永久 / 一年 / 一个月 / 一周 / 一天
 */
object Codes {

    const val ACTIVATION_KEY = "K7Q2M-9XMF4-TB8W3-NZ6HD-PV5RC"

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** 灵动岛兑换码：code 兑换码，label 有效期名字，durationMs 有效时长 */
    data class RedeemCode(val code: String, val label: String, val durationMs: Long)

    val REDEEM_CODES: List<RedeemCode> = listOf(
        RedeemCode("P7K4Q-9XMF2-TB8W3-NZ6HD-5RC2V", "永久", Long.MAX_VALUE),
        RedeemCode("A8M3T-4QXK7-2WN9H-D6PV5-3F8RC", "一年", 365L * DAY_MS),
        RedeemCode("M5R9Q-2XK7W-8N3HD-6PV4F-9TQ2B", "一个月", 30L * DAY_MS),
        RedeemCode("W8T4Q-3XW9N-6K2HD-5PV7R-2QM8F", "一周", 7L * DAY_MS),
        RedeemCode("D2Q7X-9W3TN-4K8HD-6PV5B-7XM3K", "一天", 1L * DAY_MS),
    )
    // 注意：这些兑换码永久有效、可以重复使用（不是一次性的），每次输入都按该码对应的有效期重新计时。

    /** 输入是否等于激活码（忽略大小写 / 空格） */
    fun matchesActivation(input: String): Boolean = normalize(input) == normalize(ACTIVATION_KEY)

    /** 按输入找对应的灵动岛兑换码，找不到返回 null */
    fun findRedeem(input: String): RedeemCode? {
        val n = normalize(input)
        if (n.isEmpty()) return null
        return REDEEM_CODES.firstOrNull { normalize(it.code) == n }
    }

    private fun normalize(s: String): String = s.trim().uppercase().replace(" ", "")

    private const val PREFS = "rc2_prefs"
    private const val KEY_ACTIVATED_VERSION = "activated_version"

    /** 当前版本是否已经通过激活验证：每个版本只需要验证一次（装好后首次启动 / 更新后首次启动） */
    fun isActivatedForVersion(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVATED_VERSION, "") == AppChangelog.VERSION

    fun markActivated(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVATED_VERSION, AppChangelog.VERSION)
            .apply()
    }
}