package com.example.djirc2joysender

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/**
 * 激活码 / 兑换码输入弹窗（原生安卓深色弹窗样式）
 *  - showActivation：首次启动 / 每次更新后的首次启动，必须输入激活码通过才能进入
 *  - showRedeem    ：首页按钮 / 设置页开关打开的灵动岛兑换码输入
 */
object CodeDialogs {

    /** 首次启动 / 更新后首次启动的激活验证弹窗（不可取消：只能「验证」或「退出」） */
    fun showActivation(activity: Activity, onPass: () -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_code_input, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvCodeTitle)
        val tvSub = view.findViewById<TextView>(R.id.tvCodeSubtitle)
        val et = view.findViewById<EditText>(R.id.etCodeInput)
        val tvErr = view.findViewById<TextView>(R.id.tvCodeError)

        tvTitle.text = AppLang.t(activity, "激活验证", "Activation")
        tvSub.text = AppLang.t(
            activity,
            "首次启动（以及每次更新后的首次启动）需要输入激活码验证",
            "Enter the activation code (required on first launch and after each update)"
        )
        attachFormatter(et)

        val dlg = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setView(view)
            .setPositiveButton(AppLang.t(activity, "验证", "Verify"), null)
            .setNegativeButton(AppLang.t(activity, "退出", "Exit"), null)
            .setCancelable(false)
            .create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (Codes.matchesActivation(et.text.toString())) {
                Codes.markActivated(activity)
                dlg.dismiss()
                onPass()
            } else {
                tvErr.text = AppLang.t(activity, "激活码不正确，请重新输入", "Wrong activation code, please try again")
                tvErr.visibility = View.VISIBLE
            }
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            dlg.dismiss()
            activity.finishAffinity()
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
    }

    /** 灵动岛兑换码弹窗（可取消）；兑换成功回调参数是有效期描述，如「一天（有效期至 2026-12-20 20:30）」 */
    fun showRedeem(activity: Activity, onUnlocked: (String) -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_code_input, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvCodeTitle)
        val tvSub = view.findViewById<TextView>(R.id.tvCodeSubtitle)
        val et = view.findViewById<EditText>(R.id.etCodeInput)
        val tvErr = view.findViewById<TextView>(R.id.tvCodeError)

        tvTitle.text = AppLang.t(activity, "输入兑换码", "Enter Redeem Code")
        tvSub.text = AppLang.t(
            activity,
            "输入兑换码激活灵动岛（有效期：永久 / 一年 / 一个月 / 一周 / 一天）",
            "Enter a redeem code to activate Dynamic Island (lifetime / 1 year / 1 month / 1 week / 1 day)"
        )
        attachFormatter(et)

        val dlg = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setView(view)
            .setPositiveButton(AppLang.t(activity, "兑换", "Redeem"), null)
            .setNegativeButton(AppLang.t(activity, "取消", "Cancel"), null)
            .create()
        dlg.show()

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val rc = Codes.findRedeem(et.text.toString())
            if (rc != null) {
                val desc = Island.unlock(activity, rc)
                dlg.dismiss()
                onUnlocked(desc)
            } else {
                tvErr.text = AppLang.t(activity, "兑换码不正确，请重新输入", "Wrong redeem code, please try again")
                tvErr.visibility = View.VISIBLE
            }
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
    }

    /**
     * 高级功能（VIP）激活码弹窗（可取消）；回调参数是有效期描述，如「高级会员 · 一年（有效期至 2027-12-31 20:30）」
     * 高级激活码和灵动岛兑换码是两套不同的码，这里只认 Vip.VIP_CODES。
     */
    fun showVip(activity: Activity, onUnlocked: (String) -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_code_input, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvCodeTitle)
        val tvSub = view.findViewById<TextView>(R.id.tvCodeSubtitle)
        val et = view.findViewById<EditText>(R.id.etCodeInput)
        val tvErr = view.findViewById<TextView>(R.id.tvCodeError)

        tvTitle.text = AppLang.t(activity, "输入高级激活码", "Enter VIP Code")
        tvSub.text = AppLang.t(
            activity,
            "输入高级激活码解锁 VIP 高级功能（有效期：永久 / 一年 / 一个月 / 一周 / 一天）",
            "Enter a VIP code to unlock advanced features (lifetime / 1 year / 1 month / 1 week / 1 day)"
        )
        attachFormatter(et)

        val dlg = AlertDialog.Builder(activity, R.style.DarkDialog)
            .setView(view)
            .setPositiveButton(AppLang.t(activity, "激活", "Activate"), null)
            .setNegativeButton(AppLang.t(activity, "取消", "Cancel"), null)
            .create()
        dlg.show()

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val vc = Vip.findCode(et.text.toString())
            if (vc != null) {
                val desc = Vip.unlock(activity, vc)
                dlg.dismiss()
                onUnlocked(desc)
            } else {
                tvErr.text = AppLang.t(activity, "高级激活码不正确，请重新输入", "Wrong VIP code, please try again")
                tvErr.visibility = View.VISIBLE
            }
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
    }

    /**
     * 输入时自动转大写、过滤非法字符，并按 XXXXX-XXXXX-XXXXX-XXXXX-XXXXX（5-5-5-5-5）自动加横杠
     */
    private fun attachFormatter(et: EditText) {
        et.addTextChangedListener(object : TextWatcher {
            private var busy = false
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy || s == null) return
                val raw = s.toString().uppercase()
                    .filter { it in 'A'..'Z' || it in '0'..'9' }
                    .take(25)
                val sb = StringBuilder()
                for (i in raw.indices) {
                    if (i > 0 && i % 5 == 0) sb.append('-')
                    sb.append(raw[i])
                }
                val out = sb.toString()
                if (out != s.toString()) {
                    busy = true
                    et.setText(out)
                    et.setSelection(out.length)
                    busy = false
                }
            }
        })
    }
}