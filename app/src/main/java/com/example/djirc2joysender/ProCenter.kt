package com.example.djirc2joysender

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.util.Locale

/**
 * 高级功能中心（VIP）—— v0.1.4 新增
 *
 * 从「设置 → 高级功能（VIP）」打开，或从主题选择里的 VIP 主题提示打开。
 * 列表里的功能都需要先输入高级激活码（Vip.VIP_CODES，和灵动岛兑换码不同）才能修改：
 *
 *   1) 激活高级会员 / 查看 VIP 状态
 *   2) 摇杆死区、灵敏度、曲线（线性 / 指数 / S 曲线）、X 轴反向
 *   3) 摇杆大小、摇杆透明度
 *   4) 波轮灵敏度、波轮反向
 *   5) 按键震动反馈
 *   6) UDP / WiFi 发送频率（20 / 50 / 100 次/秒）
 *   7) 多方案管理（3 个配置方案槽位：保存 / 读取 / 删除）
 *   8) 模拟器专属预设（悟3模拟器 / DJI FPV / 穿越机 / 恢复默认）
 */
object ProCenter {

    fun show(a: Activity) {
        val en = AppLang.isEn(a)
        val tag = if (en) "  (VIP)" else "（高级）"
        val items = arrayOf(
            if (en) "① Activate VIP (enter VIP code)" else "① 激活高级会员（输入高级激活码）",
            (if (en) "Status: " else "状态：") + Vip.stateText(a),
            (if (en) "Stick dead zone: " else "摇杆死区：") + fmt(ProConfig.deadZone(a)) + tag,
            (if (en) "Stick sensitivity: " else "摇杆灵敏度：") + fmt(ProConfig.sensitivity(a)) + tag,
            (if (en) "Stick curve: " else "摇杆曲线：") + curveName(a) + tag,
            (if (en) "Invert X axis: " else "X 轴反向：") + onOff(a, ProConfig.invertX(a)) + tag,
            (if (en) "Stick size: " else "摇杆大小：") + ProConfig.stickSize(a) + "%" + tag,
            (if (en) "Stick opacity: " else "摇杆透明度：") + ProConfig.stickAlpha(a) + "%" + tag,
            (if (en) "Dial sensitivity: " else "波轮灵敏度：") + fmt(ProConfig.wheelSens(a)) + tag,
            (if (en) "Invert dials: " else "波轮反向：") + onOff(a, ProConfig.wheelInvert(a)) + tag,
            (if (en) "Button vibration: " else "按键震动反馈：") + onOff(a, ProConfig.vibrate(a)) + tag,
            (if (en) "UDP / WiFi send rate: " else "UDP / WiFi 发送频率：") + ProConfig.sendHz(a) + (if (en) " Hz" else " 次/秒") + tag,
            if (en) "Config profiles (save / load / delete, 3 slots)" else "配置方案（多方案保存 / 读取 / 删除，3 个槽位）",
            if (en) "Simulator presets (W3 sim / DJI FPV / Acro / Reset)" else "模拟器专属预设（悟3模拟器 / DJI FPV / 穿越机 / 恢复默认）"
        )

        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(if (en) "VIP Center" else "高级功能中心（VIP）")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> askVipCode(a)
                    1 -> {}
                    2 -> if (requireVip(a)) editNumber(
                        a, if (en) "Stick dead zone (0 ~ 0.30)" else "摇杆死区（0 ~ 0.30）",
                        fmt(ProConfig.deadZone(a)), 0f, 0.30f
                    ) { ProConfig.setDeadZone(a, it); afterChange(a) }
                    3 -> if (requireVip(a)) editNumber(
                        a, if (en) "Stick sensitivity (0.5 ~ 2.0)" else "摇杆灵敏度（0.5 ~ 2.0）",
                        fmt(ProConfig.sensitivity(a)), 0.5f, 2f
                    ) { ProConfig.setSensitivity(a, it); afterChange(a) }
                    4 -> if (requireVip(a)) pickCurve(a)
                    5 -> if (requireVip(a)) { ProConfig.setInvertX(a, !ProConfig.invertX(a)); afterChange(a) }
                    6 -> if (requireVip(a)) editNumber(
                        a, if (en) "Stick size (60 ~ 140%)" else "摇杆大小（60 ~ 140%）",
                        ProConfig.stickSize(a).toString(), 60f, 140f, integer = true
                    ) { ProConfig.setStickSize(a, it.toInt()); afterChange(a) }
                    7 -> if (requireVip(a)) editNumber(
                        a, if (en) "Stick opacity (30 ~ 100%)" else "摇杆透明度（30 ~ 100%）",
                        ProConfig.stickAlpha(a).toString(), 30f, 100f, integer = true
                    ) { ProConfig.setStickAlpha(a, it.toInt()); afterChange(a) }
                    8 -> if (requireVip(a)) editNumber(
                        a, if (en) "Dial sensitivity (0.5 ~ 2.0)" else "波轮灵敏度（0.5 ~ 2.0）",
                        fmt(ProConfig.wheelSens(a)), 0.5f, 2f
                    ) { ProConfig.setWheelSens(a, it); afterChange(a) }
                    9 -> if (requireVip(a)) { ProConfig.setWheelInvert(a, !ProConfig.wheelInvert(a)); afterChange(a) }
                    10 -> if (requireVip(a)) { ProConfig.setVibrate(a, !ProConfig.vibrate(a)); afterChange(a) }
                    11 -> if (requireVip(a)) pickHz(a)
                    12 -> if (requireVip(a)) pickProfile(a)
                    13 -> if (requireVip(a)) pickPreset(a)
                }
            }
            .setNegativeButton(if (en) "Close" else "关闭", null)
            .show()
    }

    private fun afterChange(a: Activity) {
        show(a)
    }

    private fun askVipCode(a: Activity) {
        CodeDialogs.showVip(a) { desc ->
            Toast.makeText(a, AppLang.t(a, "高级功能已激活 · $desc", "VIP activated · $desc"), Toast.LENGTH_LONG).show()
            show(a)
        }
    }

    private fun requireVip(a: Activity): Boolean {
        if (Vip.isPro(a)) return true
        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(AppLang.t(a, "需要高级会员（VIP）", "VIP required"))
            .setMessage(
                AppLang.t(
                    a,
                    "该功能需要先输入高级激活码激活。\n高级激活码和灵动岛兑换码不同，有效期分 5 档：一天 / 一周 / 一个月 / 一年 / 永久。",
                    "This feature needs a VIP activation code.\nVIP codes are different from Dynamic Island redeem codes; 5 durations: 1 day / 1 week / 1 month / 1 year / lifetime."
                )
            )
            .setPositiveButton(AppLang.t(a, "输入高级激活码", "Enter VIP code")) { _, _ -> askVipCode(a) }
            .setNegativeButton(AppLang.t(a, "取消", "Cancel"), null)
            .show()
        return false
    }

    private fun editNumber(
        a: Activity, title: String, cur: String, min: Float, max: Float,
        integer: Boolean = false, onOk: (Float) -> Unit
    ) {
        val et = EditText(a).apply {
            inputType = if (integer) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = (if (integer) min.toInt().toString() else fmt(min)) + " ~ " +
                    (if (integer) max.toInt().toString() else fmt(max))
            setText(cur)
            setSelection(text.length)
        }
        val box = LinearLayout(a).apply {
            setPadding(56, 24, 56, 0)
            addView(et)
        }
        val dlg = AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(AppLang.t(a, "确定", "OK"), null)
            .setNegativeButton(AppLang.t(a, "取消", "Cancel"), null)
            .create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val v = et.text.toString().trim().toFloatOrNull()
            if (v == null) {
                Toast.makeText(a, AppLang.t(a, "请输入数字", "Please enter a number"), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onOk(v.coerceIn(min, max))
            dlg.dismiss()
        }
    }

    private fun pickCurve(a: Activity) {
        val en = AppLang.isEn(a)
        val names = if (en) arrayOf("Linear (default)", "Exponential (finer near center)", "S-curve (smooth)")
        else arrayOf("线性（默认）", "指数（中心更细腻）", "S 曲线（平滑）")
        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(if (en) "Stick curve" else "摇杆曲线")
            .setSingleChoiceItems(names, ProConfig.curve(a)) { d, which ->
                ProConfig.setCurve(a, which)
                d.dismiss()
                show(a)
            }
            .setNegativeButton(if (en) "Cancel" else "取消", null)
            .show()
    }

    private fun pickHz(a: Activity) {
        val en = AppLang.isEn(a)
        val hz = intArrayOf(20, 50, 100)
        val names = hz.map { "$it " + (if (en) "Hz (times/s)" else "次/秒") }.toTypedArray()
        val cur = hz.indexOf(ProConfig.sendHz(a)).coerceAtLeast(0)
        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(if (en) "UDP / WiFi send rate" else "UDP / WiFi 发送频率")
            .setSingleChoiceItems(names, cur) { d, which ->
                ProConfig.setSendHz(a, hz[which])
                d.dismiss()
                show(a)
            }
            .setNegativeButton(if (en) "Cancel" else "取消", null)
            .show()
    }

    private fun pickProfile(a: Activity) {
        val en = AppLang.isEn(a)
        val items = (0 until 3).map { i ->
            val saved = if (ProConfig.hasProfile(a, i)) (if (en) "saved" else "已保存") else (if (en) "empty" else "空")
            (if (en) "Profile ${i + 1}: " else "方案 ${i + 1}：") + saved
        }.toTypedArray()
        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(if (en) "Config profiles" else "配置方案（多方案管理）")
            .setItems(items) { _, idx ->
                AlertDialog.Builder(a, R.style.DarkDialog)
                    .setTitle((if (en) "Profile " else "方案 ") + (idx + 1))
                    .setMessage(if (en) "Save the current settings to this profile, or load it?" else "保存当前配置到该方案，还是读取该方案？")
                    .setPositiveButton(if (en) "Load" else "读取") { _, _ ->
                        val ok = ProConfig.loadProfile(a, idx)
                        Toast.makeText(
                            a,
                            if (ok) AppLang.t(a, "已读取方案 ${idx + 1}", "Loaded profile ${idx + 1}")
                            else AppLang.t(a, "该方案还是空的", "Profile is empty"),
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) show(a)
                    }
                    .setNeutralButton(if (en) "Save" else "保存") { _, _ ->
                        ProConfig.saveProfile(a, idx)
                        Toast.makeText(a, AppLang.t(a, "已保存到方案 ${idx + 1}", "Saved to profile ${idx + 1}"), Toast.LENGTH_SHORT).show()
                        show(a)
                    }
                    .setNegativeButton(if (en) "Delete" else "删除") { _, _ ->
                        if (ProConfig.hasProfile(a, idx)) {
                            ProConfig.deleteProfile(a, idx)
                            Toast.makeText(a, AppLang.t(a, "已删除方案 ${idx + 1}", "Deleted profile ${idx + 1}"), Toast.LENGTH_SHORT).show()
                        }
                        show(a)
                    }
                    .show()
            }
            .setNegativeButton(if (en) "Close" else "关闭", null)
            .show()
    }

    private fun pickPreset(a: Activity) {
        val en = AppLang.isEn(a)
        val ids = arrayOf("w3", "fpv", "acro", "reset")
        val names = arrayOf(
            if (en) "W3 simulator (Invert Y + default dead zone)" else "悟3模拟器（Y 轴反向 + 默认死区）",
            if (en) "DJI FPV virtual flight (low dead zone + linear)" else "DJI FPV 虚拟飞行（低死区 + 线性）",
            if (en) "Acro / FPV sim (exponential curve + sens 1.2)" else "穿越机 / 穿越机模拟器（指数曲线 + 灵敏度 1.2）",
            if (en) "Reset to defaults (all advanced params off)" else "恢复默认（关闭所有高级参数）"
        )
        AlertDialog.Builder(a, R.style.DarkDialog)
            .setTitle(if (en) "Simulator presets" else "模拟器专属预设")
            .setItems(names) { _, which ->
                ProConfig.applyPreset(a, ids[which])
                Toast.makeText(a, AppLang.t(a, "已套用：", "Applied: ") + names[which], Toast.LENGTH_SHORT).show()
                show(a)
            }
            .setNegativeButton(if (en) "Close" else "关闭", null)
            .show()
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)

    private fun onOff(a: Activity, on: Boolean): String =
        if (on) AppLang.t(a, "开", "On") else AppLang.t(a, "关", "Off")

    private fun curveName(a: Activity): String = when (ProConfig.curve(a)) {
        ProConfig.CURVE_EXP -> AppLang.t(a, "指数", "Exponential")
        ProConfig.CURVE_SMOOTH -> AppLang.t(a, "S 曲线", "S-curve")
        else -> AppLang.t(a, "线性", "Linear")
    }
}
