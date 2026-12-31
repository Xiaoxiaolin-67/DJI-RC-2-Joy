package com.example.djirc2joysender

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView

/**
 * 中 / 英双语（v0.1.4 新增）
 *
 *  - 设置页「语言」可随时切换 中文 / English，切换后当前页面 recreate 生效；
 *  - 首次启动（以及每次更新后的首次启动）先弹语言选择弹窗，中英同显；
 *  - 静态界面文字（activity_main / activity_settings 里的中文原文）在 onCreate 末尾用
 *    applyTree() 按字典整棵替换成英文，XML 里的原文不用动，切回中文时 XML 本身就是中文。
 */
object AppLang {
    const val ZH = "zh"
    const val EN = "en"
    private const val PREFS = "rc2_prefs"
    private const val KEY_LANG = "app_lang"
    private const val KEY_PICKED_VERSION = "lang_picked_version"

    fun get(c: Context): String =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, ZH) ?: ZH

    fun isEn(c: Context): Boolean = get(c) == EN

    fun set(c: Context, lang: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LANG, if (lang == EN) EN else ZH)
            .apply()
    }

    /** 当前版本是否已经选过语言（首次启动 / 每次更新后首次启动 = false） */
    fun pickedForVersion(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PICKED_VERSION, "") == AppChangelog.VERSION

    fun markPicked(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PICKED_VERSION, AppChangelog.VERSION)
            .apply()
    }

    /** 按当前语言二选一 */
    fun t(c: Context, zh: String, en: String): String = if (isEn(c)) en else zh

    /** 只给中文原文，英文时查字典（查不到就原样返回） */
    fun tr(c: Context, zh: String): String = if (isEn(c)) ZH2EN[zh] ?: zh else zh

    /** 把整棵视图树里的中文原文替换成英文（仅英文模式调用；XML 每次重建都是中文原文） */
    fun applyTree(root: View) {
        val ctx = root.context
        if (!isEn(ctx)) return
        walk(root)
    }

    private fun walk(v: View) {
        if (v is TextView) {
            val s = v.text?.toString()
            if (!s.isNullOrEmpty()) {
                val e = ZH2EN[s]
                if (e != null) v.text = e
            }
            val h = v.hint?.toString()
            if (!h.isNullOrEmpty()) {
                val eh = ZH2EN[h]
                if (eh != null) v.hint = eh
            }
            if (v is EditText) {
                // 英文模式下的输入框示例提示不变
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
    }

    /** 中文原文 → 英文（activity_main / activity_settings / 动态按钮文字共用） */
    val ZH2EN: Map<String, String> = mapOf(
        // ---------- 主界面 ----------
        "大疆 RC2 摇杆 → 电脑虚拟手柄" to "DJI RC2 Sticks → PC Virtual Gamepad",
        "v0.1.4　设置 · 通信测试 / 手动测试 / 手柄测试 · 一键内八 · 灵动岛 · 下载最新版 · 更新日志 · 监听开关 · 映射设置 · 波轮 · C1 / C2 · 拍照 · 录像 · 返航" to
            "v0.1.4  Settings · Comm / Manual / Gamepad test · One-tap CSC · Dynamic Island · Download · Changelog · Listen · Mapping · Dials · C1 / C2 · Shutter · Record · RTH",
        "电脑 IP（同一 WiFi 下的局域网地址）" to "PC IP (LAN address on the same Wi-Fi)",
        "开始发送到电脑" to "Start Sending to PC",
        "停止发送" to "Stop Sending",
        "发送测试包" to "Send Test Packet",
        "启用监听" to "Enable Listening",
        "关闭监听" to "Stop Listening",
        "映射设置" to "Mapping Settings",
        "一键内八（仅 DJI FPV 虚拟飞行使用）" to "One-tap CSC (DJI FPV simulator only)",
        "Y 轴反向（模拟器里上下相反时勾选）" to "Invert Y axis (if up/down is reversed in sim)",
        "鼠标模式（备用：摇杆被识别成指针时用）" to "Mouse mode (fallback when sticks act as a pointer)",
        "未开始发送" to "Not sending",
        "正在检测输入设备..." to "Detecting input devices...",
        "点「映射设置」选择要识别的摇杆 / 波轮（推到底）；第一次拨波轮会自动绑定波轮轴" to
            "Tap Mapping Settings to pick the stick / dial to learn (push to the end); the first dial moved is bound automatically",
        "按键检测（点「映射设置」→ 选「按键 C1」这类条目 → 按一下实体键）" to
            "Key detection (Mapping Settings → pick an entry like Key C1 → press the physical key)",
        "半按拍照" to "Half-press",
        "全按拍照" to "Shutter",
        "录像" to "Record",
        "返航" to "RTH",
        "灰色 = 未绑定；白色 = 已绑定；按下变绿。按键会一起发到电脑的 vJoy 上。" to
            "Grey = unbound; white = bound; green = pressed. Keys are also sent to vJoy on the PC.",
        "虚拟摇杆测试（横屏，只发虚拟数据，不读实体摇杆）" to
            "Virtual stick test (landscape, sends virtual data only, does not read the real sticks)",
        "通信测试 / 手动测试 / 手柄测试" to "Comm / Manual / Gamepad Test",
        "更新日志" to "Changelog",
        "下载最新版" to "Download Latest",
        "输入兑换码 / 激活码" to "Enter Redeem / Activation Code",
        "设置" to "Settings",
        "点这里进入独立设置页：输出信号（UDP / 手柄输出 / WiFi）、Y 轴反向、CNS 键（合并单键 / 分开三键 / 滑条）、灵动岛（需兑换码激活）" to
            "Opens Settings: Output (UDP / HID / WiFi), Invert Y, CNS key, Dynamic Island (needs code), Theme, Language, GitHub",
        "左摇杆" to "Left Stick",
        "右摇杆" to "Right Stick",
        "左波轮" to "Left Dial",
        "右波轮" to "Right Dial",
        "未绑定" to "Unbound",
        "监听已开启" to "Listening",
        "监听已关闭（点“启用监听”才开始读取）" to "Listening stopped (tap Enable Listening to read)",

        // ---------- 设置页 ----------
        "改动立即保存；主界面和「测试通信」页共用这一份设置" to
            "Changes are saved immediately; shared with the main screen and the test page",
        "摇杆" to "Sticks",
        "Y 轴反向（模拟器里上下相反时打开）" to "Invert Y axis (on if up/down is reversed in sim)",
        "打开后：主界面和测试通信页发出的摇杆数据 Y 轴（上下）自动取反，X 轴（左右）不变。主界面那个「Y 轴反向」勾选和这里是同一个开关。" to
            "When on: Y axis (up/down) of stick data is inverted; X axis unchanged. Same switch as Invert Y on the main screen.",
        "输出信号" to "Output Signal",
        "选择虚拟摇杆 / 按键信号从哪里输出：UDP 数据包 / 手柄输出（蓝牙 HID）/ WiFi（TCP 长连接）" to
            "Choose where stick / key signals go: UDP packets / Gamepad output (Bluetooth HID) / WiFi (TCP)",
        "UDP（数据包发给电脑脚本）" to "UDP (packets to the PC script)",
        "手柄输出（蓝牙 HID 直接当手柄）" to "Gamepad output (Bluetooth HID)",
        "WiFi（TCP，通过 WiFi 连电脑接收端）" to "WiFi (TCP to the PC receiver)",
        "CNS 键（飞行模式 C / N / S）" to "CNS Key (flight mode C / N / S)",
        "选择 CNS 键在测试页里的形态：合并单键 / 分开三键 / 滑条" to
            "CNS key style on the test page: single key / three keys / slider",
        "合并单键（一个 CNS 键）" to "Single key (one CNS key)",
        "分开三键（C / N / S 三个按键）" to "Three keys (C / N / S)",
        "滑条（C — N — S 三档，靠近自动吸附）" to "Slider (C — N — S, snaps near a gear)",
        "当前档位：N" to "Gear: N",
        "灵动岛（仿苹果灵动岛）" to "Dynamic Island",
        "开启后在屏幕最上方显示灵动岛浮窗（切到后台也在）；开启 / 关闭监听、开始 / 停止发送时会展开提示。需先用兑换码激活（兑换码有效期分 5 种：永久 / 一年 / 一个月 / 一周 / 一天）。" to
            "Shows a Dynamic Island overlay at the top of the screen (also in background); expands on listen / send events. Needs a redeem code (lifetime / 1 year / 1 month / 1 week / 1 day).",
        "状态：未激活（请先输入兑换码）" to "Status: not activated (enter a redeem code first)",
        "开启灵动岛（需先输入兑换码激活）" to "Enable Dynamic Island (needs redeem code)",
        "灵动岛样式（激活后可选）" to "Island style (after activation)",
        "纯色黑色" to "Solid black",
        "玻璃" to "Glass",
        "灵动岛显示模式（v0.1.2 新增）" to "Island display mode",
        "简洁（展开文字提示 + 彩色小点）" to "Simple (text hint + coloured dots)",
        "详细（点灵动岛展开，可直接开关 监听 / 发送 / 测试）" to
            "Detailed (tap island to toggle Listen / Send / Test)",
        "小点颜色：绿 = 监听开启，蓝 = 开始发送，橙 = 测试发送；灰色 = 关闭。全部关闭时灵动岛只显示一条纯黑胶囊，不显示小点。" to
            "Dot colours: green = listening, blue = sending, orange = test; grey = off. All off = plain black pill, no dots.",
        "完成，返回首页" to "Done, back to Home",

        // ---------- 新增：高级功能（VIP）区 ----------
        "高级功能（VIP）" to "Advanced Features (VIP)",
        "状态：未激活（普通用户）" to "Status: Not activated (free user)",
        "打开高级功能中心（VIP 激活码 / 参数 / 方案 / 预设）" to "Open VIP Center (VIP code / params / profiles / presets)",
        "基础功能永久免费。激活高级会员后可使用：高级主题（经典黑 / 纯白 / 墨白 3 套基础主题免费，其余 9 套 VIP 专属）、摇杆死区 / 灵敏度 / 曲线 / X 轴反向、摇杆大小与透明度、波轮灵敏度与反向、按键震动反馈、UDP / WiFi 发送频率、3 个配置方案、模拟器专属预设。高级激活码与灵动岛兑换码不同。" to
            "Core features are free forever. VIP unlocks: premium themes (Classic Black / Pure White / Ink White are free; the other 9 are VIP), stick dead zone / sensitivity / curve / invert X, stick size & opacity, dial sensitivity & invert, button vibration, UDP / WiFi send rate, 3 config profiles and simulator presets. VIP codes are different from Dynamic Island redeem codes.",

        // ---------- 新增：外观 / GitHub 区 ----------
        "外观（主题 · 语言）" to "Appearance (Theme · Language)",
        "主题（黑白系列，点选即时生效）" to "Theme (black & white series, tap to apply)",
        "语言 / Language" to "Language",
        "首次选择主题后主题会锁定；以后要修改主题，需要先在灵动岛输入激活码（兑换码）激活后才能改。" to
            "Theme locks after the first pick; to change it later, activate the Dynamic Island with a redeem code first.",
        "GitHub 开源仓库" to "GitHub Repository",
        "GitHub 下载页（Releases）" to "GitHub Releases Page",
        "GitHub 开源地址还没填：把 AppLinks.GITHUB_USER 改成你的 GitHub 用户名后重新编译。" to
            "GitHub URL not set yet: change AppLinks.GITHUB_USER to your GitHub username and rebuild.",

        // ---------- 弹窗 / 动态文字 ----------
        "激活验证" to "Activation",
        "首次启动（以及每次更新后的首次启动）需要输入激活码验证" to
            "Enter the activation code (required on first launch and after each update)",
        "验证" to "Verify",
        "退出" to "Exit",
        "激活码不正确，请重新输入" to "Wrong activation code, please try again",
        "输入兑换码" to "Enter Redeem Code",
        "输入兑换码激活灵动岛（有效期：永久 / 一年 / 一个月 / 一周 / 一天）" to
            "Enter a redeem code to activate Dynamic Island (lifetime / 1 year / 1 month / 1 week / 1 day)",
        "兑换" to "Redeem",
        "取消" to "Cancel",
        "兑换码不正确，请重新输入" to "Wrong redeem code, please try again",
        "关闭" to "Close",
        "知道了" to "OK",
        "以后不再提示" to "Don't show again"
    )
}
