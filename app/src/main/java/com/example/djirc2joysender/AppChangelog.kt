package com.example.djirc2joysender

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView

/**
 * 版本更新日志。
 *  - 启动时调用 showOnStartup()：弹窗里「知道了」左边有「以后不再提示」勾选框；
 *    勾上再点「知道了」，以后启动都不再弹出，直到版本升级（VERSION 变了）才会重新弹。
 *  - 界面里点「更新日志」按钮调用 show()：随时查看，不带勾选框。
 */
object AppChangelog {

    const val VERSION = "v0.1.4"
    const val UPDATE_TIME = "2026-12-31"

    private const val PREFS = "rc2_prefs"
    private const val KEY_SUPPRESS = "changelog_suppress_version"

    val TEXT: String = """
        1. 补全 RC2 输入检测：连接状态 / 握手阶段 / sessionId / PUSH、OSD 帧计数 / 最近一帧时间，主界面「检测」区实时显示
        2. 补全按键与波轮：录像、拍照（半按 / 全按）、返航按键 + 左 / 右两个波轮（走 40007 PUSH 帧），和摇杆一起发送
        3. 修复 40007 总掉线：补全会话握手（hello → session → ack → 1 秒轮询）＋看门狗重连，修复快速开关监听时新旧线程抢 40007 端口的竞态
        4. 新增中 / 英双语：首次启动、每次更新后首次启动先选语言（中英同显），设置页可随时切换
        5. 新增 12 套黑白主题（设置页集中点选）：首次选完主题后锁定，以后要改主题需先在灵动岛输入激活码（兑换码）激活
        6. 新增 GitHub 开源仓库与下载页：「下载最新版 → 选择下载源」第一个入口为「开源项目（开源项目下载）」，设置页直达 GitHub 仓库 / Releases
        7. 新增高级功能（VIP）：高级主题（经典黑 / 纯白 / 墨白 3 套免费，其余 9 套 VIP 专属）、摇杆死区 / 灵敏度 / 曲线（线性 / 指数 / S 曲线）/ X 轴反向、摇杆大小与透明度、波轮灵敏度与反向、按键震动反馈、UDP / WiFi 发送频率（20 / 50 / 100 次/秒）、3 个配置方案保存 / 读取 / 删除、模拟器专属预设（悟3模拟器 / DJI FPV / 穿越机 / 恢复默认）
        8. 新增高级激活码（与灵动岛兑换码不同，不能混用）：永久 / 一年 / 一个月 / 一周 / 一天 五档，在「设置 → 高级功能」或首页「输入兑换码 / 激活码」里输入
        9. 补丁修复（版本号仍为 v0.1.4）：恢复原来的 40007 读取方式（每 1 秒 13 号轮询，不再因握手判定导致「已连接又断开（无响应）、PUSH 0 帧 / OSD 0 帧」），摇杆、按键、波轮检测全部保留
        10. 修复已知问题
    """.trimIndent()

    val TEXT_EN: String = """
        1. Complete RC2 detection: connection / handshake stage / session id / PUSH & OSD frame counters / last-frame time, shown live on the home screen
        2. Buttons and dials added: Record, Shutter (half / full), RTH + Left / Right dials (from the 40007 PUSH frame), sent together with the sticks
        3. Fixed the 40007 disconnects: full session handshake (hello -> session -> ack -> 1 s poll) + watchdog reconnect; fixed the old/new thread race on port 40007
        4. Chinese / English UI: language picker (both languages shown) on first launch and after each update; switchable in Settings
        5. 12 black & white themes picked in Settings: theme locks after the first pick; changing it later requires activating the Dynamic Island with a redeem code
        6. GitHub repository & download entries: "Download Latest -> Choose a Download Source" lists "Open-source Project (open-source download)" first; Settings links to the GitHub repo / Releases
        7. New VIP advanced features: premium themes (Classic Black / Pure White / Ink White free, the other 9 VIP), stick dead zone / sensitivity / curve (linear / exponential / S-curve) / invert X, stick size & opacity, dial sensitivity & invert, button vibration, UDP / WiFi send rate (20 / 50 / 100 Hz), 3 config profiles (save / load / delete), simulator presets (W3 sim / DJI FPV / Acro / Reset)
        8. New VIP activation codes (different from Dynamic Island redeem codes): lifetime / 1 year / 1 month / 1 week / 1 day, entered in Settings -> Advanced Features or Home -> Enter Redeem / Activation Code
        9. Patch fix (version stays v0.1.4): restored the original 40007 reading (13-type poll every 1 s) so sticks, buttons and dials are received again instead of "connected then disconnected, PUSH 0 / OSD 0"
        10. Bug fixes
    """.trimIndent()

    /** 启动时调用：该版本已被勾选「以后不再提示」就不再弹出；升级版本后重新弹 */
    fun showOnStartup(activity: Activity) {
        val sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (sp.getString(KEY_SUPPRESS, "") == VERSION) return
        showDialog(activity, startup = true)
    }

    /** 手动点「更新日志」按钮：始终显示，不显示「以后不再提示」勾选框 */
    fun show(activity: Activity) {
        showDialog(activity, startup = false)
    }

    private fun showDialog(activity: Activity, startup: Boolean) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_changelog, null)
        val tvTime = view.findViewById<TextView>(R.id.tvChangelogTime)
        val tvBody = view.findViewById<TextView>(R.id.tvChangelogText)
        val cbNever = view.findViewById<CheckBox>(R.id.cbChangelogNever)
        val btnOk = view.findViewById<Button>(R.id.btnChangelogOk)

        val en = AppLang.isEn(activity)
        tvTime.text = if (en) "$VERSION  Updated: $UPDATE_TIME" else "$VERSION　更新时间：$UPDATE_TIME"
        tvBody.text = if (en) TEXT_EN else TEXT
        cbNever.text = AppLang.t(activity, "以后不再提示", "Don't show again")
        btnOk.text = AppLang.t(activity, "知道了", "OK")
        cbNever.visibility = if (startup) View.VISIBLE else View.GONE

        val dialog = Dialog(activity, R.style.DarkDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(view)
        dialog.setCanceledOnTouchOutside(false)

        btnOk.setOnClickListener {
            if (startup) {
                val sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (cbNever.isChecked) {
                    sp.edit().putString(KEY_SUPPRESS, VERSION).apply()
                } else {
                    sp.edit().remove(KEY_SUPPRESS).apply()
                }
            }
            dialog.dismiss()
        }

        dialog.show()
        dialog.window?.let { w ->
            val dm = activity.resources.displayMetrics
            w.setLayout((dm.widthPixels * 0.9f).toInt(), (dm.heightPixels * 0.85f).toInt())
        }
    }
}
