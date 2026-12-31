package com.example.djirc2joysender

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AlertDialog

/**
 * 首次启动 / 每次更新后首次启动的流程（v0.1.4 新增）：
 *
 *   1) 语言选择弹窗：中文 / English 中英同显；选完 activity.recreate()
 *   2) 激活码验证弹窗（原有 CodeDialogs.showActivation）：验证通过后继续
 *   3) 主题选择弹窗：黑白系列 12 套，点一下即选中 → activity.recreate()
 *   4) 备注弹窗：「以后要修改主题，需要先在灵动岛输入激活码（兑换码）激活后才能改」
 *   5) 最后照旧弹更新日志（AppChangelog.showOnStartup）
 *
 * 设置页里改主题走 showThemePicker(firstRun = false)：直接 apply 后 recreate，不弹备注。
 */
object Onboarding {
    private const val PREFS = "rc2_prefs"
    private const val KEY_NOTE_PENDING = "theme_note_pending"

    /** MainActivity.onCreate 末尾调用 */
    fun run(activity: Activity) {
        if (!AppLang.pickedForVersion(activity)) {
            showLanguageDialog(activity, allowExit = true)
            return
        }
        if (!Codes.isActivatedForVersion(activity)) {
            CodeDialogs.showActivation(activity) { run(activity) }
            return
        }
        if (!AppTheme.pickedForVersion(activity)) {
            showThemePicker(activity, firstRun = true)
            return
        }
        if (isNotePending(activity)) {
            setNotePending(activity, false)
            showThemeNote(activity) { AppChangelog.showOnStartup(activity) }
            return
        }
        AppChangelog.showOnStartup(activity)
    }

    /**
     * 语言选择弹窗：两个选项都中英同显。
     * 选中 → 保存语言 + 记为「本版本已选」→ recreate()（重建后由 run() 接着走下一步）
     */
    fun showLanguageDialog(activity: Activity, allowExit: Boolean) {
        val items = arrayOf(
            "中文（简体） / Chinese (Simplified)",
            "English / 英文（English）"
        )
        val cur = if (AppLang.isEn(activity)) 1 else 0
        val b = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setTitle("选择语言 / Select Language")
            .setSingleChoiceItems(items, cur) { d, which ->
                AppLang.set(activity, if (which == 1) AppLang.EN else AppLang.ZH)
                AppLang.markPicked(activity)
                d.dismiss()
                activity.recreate()
            }
        if (allowExit) {
            b.setNegativeButton("退出 / Exit") { _, _ -> activity.finishAffinity() }
        }
        val dlg = b.setCancelable(!allowExit).create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()
    }

    /**
     * 主题选择弹窗（黑白系列）。
     * firstRun = true：首次/更新后流程，选完记版本号 + 挂起「备注弹窗」后 recreate；
     * firstRun = false：设置页里改主题（此时需已通过灵动岛激活），选完直接 recreate。
     */
    fun showThemePicker(activity: Activity, firstRun: Boolean) {
        val list = AppTheme.THEMES
        val en = AppLang.isEn(activity)
        val vip = Vip.isPro(activity)
        val vipTag = if (en) "  [VIP]" else "　[VIP]"
        // 3 套免费主题（经典黑 / 纯白 / 墨白）直接可选；其余 9 套标 [VIP]，需要先输入高级激活码
        val names = list.map { t ->
            val base = AppTheme.name(activity, t)
            if (ProConfig.isThemeFree(t.id) || vip) base else base + vipTag
        }.toTypedArray()
        val cur = list.indexOfFirst { it.id == AppTheme.get(activity).id }.coerceAtLeast(0)
        val title = AppLang.t(
            activity,
            "选择主题（黑白系列，点一下即生效；[VIP] 主题需高级激活码）",
            "Choose a Theme (black & white series, tap to apply; [VIP] themes require a VIP code)"
        )
        val dlg = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setTitle(title)
            .setSingleChoiceItems(names, cur) { d, which ->
                val t = list[which]
                if (!ProConfig.isThemeFree(t.id) && !Vip.isPro(activity)) {
                    d.dismiss()
                    AlertDialog.Builder(activity, R.style.DarkDialog)
                        .setTitle(AppLang.t(activity, "该主题为 VIP 专属", "VIP-only theme"))
                        .setMessage(
                            AppLang.t(
                                activity,
                                "经典黑 / 纯白 / 墨白 3 套主题免费；其余 9 套主题需要先输入高级激活码（VIP）解锁。\n高级激活码和灵动岛兑换码不同。",
                                "Classic Black / Pure White / Ink White are free; the other 9 themes need a VIP activation code.\nVIP codes are different from Dynamic Island redeem codes."
                            )
                        )
                        .setPositiveButton(AppLang.t(activity, "输入高级激活码", "Enter VIP code")) { _, _ ->
                            CodeDialogs.showVip(activity) { desc ->
                                android.widget.Toast.makeText(
                                    activity,
                                    AppLang.t(activity, "高级功能已激活 · $desc", "VIP activated · $desc"),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                showThemePicker(activity, firstRun)
                            }
                        }
                        .setNegativeButton(AppLang.t(activity, "取消", "Cancel"), null)
                        .show()
                    return@setSingleChoiceItems
                }
                AppTheme.set(activity, t.id)
                if (firstRun) {
                    AppTheme.markPickedForVersion(activity)
                    setNotePending(activity, true)
                }
                d.dismiss()
                activity.recreate()
            }
            .setCancelable(!firstRun)
            .create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()
    }

    /** 备注弹窗：以后要修改主题，需要先去灵动岛输激活码（兑换码）激活 */
    private fun showThemeNote(activity: Activity, onOk: () -> Unit) {
        val dlg = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setTitle(AppLang.t(activity, "主题已保存", "Theme saved"))
            .setMessage(
                AppLang.t(
                    activity,
                    "备注：以后如果要修改主题，需要先激活——请到灵动岛（首页「输入兑换码 / 激活码」，或 设置 → 主题）输入激活码 / 兑换码激活后，才能再修改主题。",
                    "Note: to change the theme later, you must activate first — enter an activation / redeem code for the Dynamic Island (Home: Enter Redeem / Activation Code, or Settings → Theme). Only then can you change the theme again."
                )
            )
            .setPositiveButton(AppLang.t(activity, "知道了", "OK")) { _, _ -> onOk() }
            .setCancelable(false)
            .create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()
    }

    private fun isNotePending(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOTE_PENDING, false)

    private fun setNotePending(c: Context, pending: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NOTE_PENDING, pending).apply()
    }
}
