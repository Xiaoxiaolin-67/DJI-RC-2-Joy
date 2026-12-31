package com.example.djirc2joysender

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

/**
 * 主界面最下面「设置」入口打开的独立设置页：
 *   · 输出信号：UDP / 手柄输出（蓝牙 HID）/ WiFi（占位）
 *   · CNS 键设置：合并单键 / 分开三键 / 滑条
 *   · 灵动岛（仿苹果灵动岛）：输入兑换码激活 → 开启开关 → 选样式（纯色黑色 / 玻璃）
 * 点「完成，返回首页」或系统返回键 → 回到 MainActivity。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var tvGear: TextView
    private lateinit var tvModeHint: TextView
    private lateinit var tvOutHint: TextView
    private lateinit var cnsPreview: CnsSliderView

    // 灵动岛设置
    private lateinit var swIsland: SwitchCompat
    private lateinit var tvIslandState: TextView
    private lateinit var rgIslandStyle: RadioGroup
    private lateinit var rbIslandSolid: RadioButton
    private lateinit var rbIslandGlass: RadioButton
    private var updatingIslandUi = false
    private var pendingOverlay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        // 主题（v0.1.4）：先按当前主题重绘整页颜色
        AppTheme.apply(this)

        // ---- 摇杆：Y 轴反向（主界面 / 测试通信页共用同一个开关）----
        val swInvertY = findViewById<SwitchCompat>(R.id.swInvertY)
        swInvertY.isChecked = PadConfig.isInvertY(this)
        swInvertY.setOnCheckedChangeListener { _, checked ->
            PadConfig.setInvertY(this, checked)
        }

        // ---- 输出信号 ----
        val rgOut = findViewById<RadioGroup>(R.id.rgOutputMode)
        val rbOutUdp = findViewById<RadioButton>(R.id.rbOutUdp)
        val rbOutHid = findViewById<RadioButton>(R.id.rbOutHid)
        val rbOutWifi = findViewById<RadioButton>(R.id.rbOutWifi)
        tvOutHint = findViewById(R.id.tvOutHint)

        when (OutputConfig.get(this)) {
            OutputConfig.MODE_HID -> rbOutHid.isChecked = true
            OutputConfig.MODE_WIFI -> rbOutWifi.isChecked = true
            else -> rbOutUdp.isChecked = true
        }
        tvOutHint.text = OutputConfig.hint(OutputConfig.get(this))
        rgOut.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbOutHid -> OutputConfig.MODE_HID
                R.id.rbOutWifi -> OutputConfig.MODE_WIFI
                else -> OutputConfig.MODE_UDP
            }
            OutputConfig.set(this, mode)
            tvOutHint.text = OutputConfig.hint(mode)
        }

        // ---- CNS 键 ----
        val rg = findViewById<RadioGroup>(R.id.rgCnsMode)
        val rbSingle = findViewById<RadioButton>(R.id.rbCnsSingle)
        val rbSplit = findViewById<RadioButton>(R.id.rbCnsSplit)
        val rbSlider = findViewById<RadioButton>(R.id.rbCnsSlider)
        tvGear = findViewById(R.id.tvGear)
        tvModeHint = findViewById(R.id.tvModeHint)
        cnsPreview = findViewById(R.id.cnsPreview)

        // 回显当前设置
        when (CnsConfig.getMode(this)) {
            CnsConfig.MODE_SPLIT -> rbSplit.isChecked = true
            CnsConfig.MODE_SLIDER -> rbSlider.isChecked = true
            else -> rbSingle.isChecked = true
        }

        cnsPreview.setGear(CnsConfig.getGear(this))
        cnsPreview.onChange = { g ->
            CnsConfig.setGear(this, g)
            renderGear()
        }

        rg.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbCnsSplit -> CnsConfig.MODE_SPLIT
                R.id.rbCnsSlider -> CnsConfig.MODE_SLIDER
                else -> CnsConfig.MODE_SINGLE
            }
            CnsConfig.setMode(this, mode)
            renderMode()
        }

        // ---- 灵动岛（仿苹果灵动岛，需兑换码激活）----
        swIsland = findViewById(R.id.swIsland)
        tvIslandState = findViewById(R.id.tvIslandState)
        rgIslandStyle = findViewById(R.id.rgIslandStyle)
        rbIslandSolid = findViewById(R.id.rbIslandSolid)
        rbIslandGlass = findViewById(R.id.rbIslandGlass)

        // 默认纯色黑色；上次选过玻璃就回显玻璃
        if (Island.style(this) == Island.STYLE_GLASS) rbIslandGlass.isChecked = true
        else rbIslandSolid.isChecked = true

        rgIslandStyle.setOnCheckedChangeListener { _, checkedId ->
            val st = if (checkedId == R.id.rbIslandGlass) Island.STYLE_GLASS else Island.STYLE_SOLID
            Island.setStyle(this, st)
        }

        // 灵动岛显示模式：简洁 / 详细（v0.1.2 新增）
        val rgIslandMode = findViewById<RadioGroup>(R.id.rgIslandMode)
        val rbIslandSimple = findViewById<RadioButton>(R.id.rbIslandSimple)
        val rbIslandDetail = findViewById<RadioButton>(R.id.rbIslandDetail)
        if (Island.mode(this) == Island.MODE_DETAIL) rbIslandDetail.isChecked = true
        else rbIslandSimple.isChecked = true
        rgIslandMode.setOnCheckedChangeListener { _, checkedId ->
            if (updatingIslandUi) return@setOnCheckedChangeListener
            val m = if (checkedId == R.id.rbIslandDetail) Island.MODE_DETAIL else Island.MODE_SIMPLE
            Island.setMode(this, m)
            toast(if (m == Island.MODE_DETAIL) "灵动岛：详细模式（点灵动岛展开）" else "灵动岛：简洁模式")
        }

        swIsland.setOnCheckedChangeListener { _, checked ->
            if (updatingIslandUi) return@setOnCheckedChangeListener
            if (checked) {
                if (!Island.isUnlocked(this)) {
                    // 还没激活：开关先弹回去，弹兑换码窗口；兑换成功后再自动打开
                    setSwitchSilently(false)
                    toast("请先输入兑换码激活灵动岛")
                    CodeDialogs.showRedeem(this) { desc ->
                        toast("兑换成功：灵动岛已解锁 · $desc")
                        renderIslandUi()
                        swIsland.isChecked = true
                    }
                    return@setOnCheckedChangeListener
                }
                if (!Settings.canDrawOverlays(this)) {
                    // 没给悬浮窗权限：去系统设置授权，回来 onResume 里自动开启
                    pendingOverlay = true
                    setSwitchSilently(false)
                    toast("请打开「显示在其他应用的上层」权限，返回后自动开启")
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (_: Exception) {
                        pendingOverlay = false
                        toast("无法打开悬浮窗权限设置，请手动到系统设置里授权")
                    }
                    return@setOnCheckedChangeListener
                }
                Island.setEnabled(this, true)
                Island.ensureStarted(this)
                Island.notifyState(this, "灵动岛已开启")
            } else {
                Island.setEnabled(this, false)
                Island.stop(this)
            }
            renderIslandUi()
        }

        findViewById<Button>(R.id.btnDone).setOnClickListener { finish() }

        // ---- 外观：语言 / 主题（v0.1.4 新增）----
        findViewById<Button>(R.id.btnPickLang).setOnClickListener {
            // 设置页里的语言选择：可取消，选完 recreate 生效（不再触发首次流程）
            Onboarding.showLanguageDialog(this, allowExit = false)
        }
        findViewById<Button>(R.id.btnPickTheme).setOnClickListener { pickThemeWithLock() }
        findViewById<Button>(R.id.btnGithubRepo).setOnClickListener { openLink(AppLinks.GITHUB_REPO) }
        findViewById<Button>(R.id.btnGithubReleases).setOnClickListener { openLink(AppLinks.GITHUB_RELEASES) }
        findViewById<TextView>(R.id.tvGithubHint).visibility =
            if (AppLinks.isPlaceholder()) View.VISIBLE else View.GONE

        // ---- 高级功能（VIP）----
        findViewById<Button>(R.id.btnPro).setOnClickListener { ProCenter.show(this) }

        renderMode()
        renderGear()
        renderIslandUi()
        renderVipUi()

        // 英语模式：把整页静态中文按字典替换成英文（XML 原文不用改）
        AppLang.applyTree(window.decorView)
        updateAppearanceUi()
    }

    /** 刷新「语言」「主题」两个按钮文字（跟随当前语言） */
    private fun updateAppearanceUi() {
        val langBtn = findViewById<Button>(R.id.btnPickLang)
        val themeBtn = findViewById<Button>(R.id.btnPickTheme)
        val curLang = AppLang.t(this, "中文（简体）", "English")
        val other = AppLang.t(this, "English", "中文（简体）")
        langBtn.text = AppLang.t(
            this,
            "语言：$curLang（点击切换为 $other）",
            "Language: $curLang (tap for $other)"
        )
        val t = AppTheme.get(this)
        themeBtn.text = AppLang.t(
            this,
            "主题：${t.zh}（点击选择，共 ${AppTheme.THEMES.size} 套）",
            "Theme: ${t.en} (tap to choose, ${AppTheme.THEMES.size} themes)"
        )
    }

    /**
     * 设置页改主题：首次选完主题后锁定，要改主题需先在灵动岛输入激活码（兑换码）激活。
     * 已激活（Island.isUnlocked）→ 直接弹主题选择。
     */
    private fun pickThemeWithLock() {
        if (Island.isUnlocked(this)) {
            Onboarding.showThemePicker(this, firstRun = false)
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this, R.style.DarkDialog)
            .setTitle(AppLang.t(this, "修改主题需要先激活", "Activation required"))
            .setMessage(
                AppLang.t(
                    this,
                    "首次选择主题后主题已锁定。\n请先在灵动岛输入激活码 / 兑换码激活（这里会直接打开兑换码输入框），激活后就能回来修改主题。",
                    "The theme is locked after the first pick.\nActivate the Dynamic Island with a redeem code first (the code dialog opens next), then you can change the theme."
                )
            )
            .setPositiveButton(AppLang.t(this, "去输入兑换码", "Enter code")) { _, _ ->
                CodeDialogs.showRedeem(this) { desc ->
                    toast(AppLang.t(this, "兑换成功：灵动岛已解锁 · $desc", "Redeemed: Dynamic Island unlocked · $desc"))
                    renderIslandUi()
                    Onboarding.showThemePicker(this, firstRun = false)
                }
            }
            .setNegativeButton(AppLang.t(this, "取消", "Cancel"), null)
            .show()
    }

    private fun openLink(url: String) {
        if (AppLinks.isPlaceholder()) {
            Toast.makeText(
                this,
                AppLang.t(
                    this,
                    "GitHub 开源地址还没填：把 AppLinks.GITHUB_USER 改成你的 GitHub 用户名后重新编译",
                    "GitHub URL not set yet: change AppLinks.GITHUB_USER to your GitHub username and rebuild"
                ),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast(AppLang.t(this, "没有可打开网页的浏览器", "No browser available"))
        }
    }

    /** 刷新「高级功能（VIP）」状态行：未激活黄色 / 已激活绿色 */
    private fun renderVipUi() {
        val tv = findViewById<TextView>(R.id.tvVipState)
        tv.text = AppLang.t(this, "状态：", "Status: ") + Vip.stateText(this)
        tv.setTextColor(Color.parseColor(if (Vip.isPro(this)) "#57D9A3" else "#FFC24D"))
    }

    override fun onResume() {
        super.onResume()
        renderVipUi()
        if (pendingOverlay) {
            pendingOverlay = false
            if (Settings.canDrawOverlays(this)) {
                Island.setEnabled(this, true)
                Island.ensureStarted(this)
                Island.notifyState(this, "灵动岛已开启")
            } else {
                toast("没有获得悬浮窗权限，灵动岛未开启")
            }
            renderIslandUi()
        }
    }

    private fun setSwitchSilently(b: Boolean) {
        updatingIslandUi = true
        swIsland.isChecked = b
        updatingIslandUi = false
    }

    /** 刷新灵动岛区的状态文字、开关、样式单选可用状态 */
    private fun renderIslandUi() {
        updatingIslandUi = true
        val unlocked = Island.isUnlocked(this)
        swIsland.isChecked = unlocked && Island.isEnabled(this)
        tvIslandState.text = "状态：" + Island.stateText(this)
        val color = when {
            unlocked -> "#57D9A3"                              // 已激活
            Island.unlockedUntil(this) > 0L -> "#FF6B6B"       // 已过期
            else -> "#FFC24D"                                  // 未激活
        }
        tvIslandState.setTextColor(Color.parseColor(color))
        rbIslandSolid.isEnabled = unlocked
        rbIslandGlass.isEnabled = unlocked
        updatingIslandUi = false
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    private fun renderMode() {
        val mode = CnsConfig.getMode(this)
        cnsPreview.visibility = if (mode == CnsConfig.MODE_SLIDER) View.VISIBLE else View.GONE
        tvModeHint.text = CnsConfig.hint(mode)
    }

    private fun renderGear() {
        tvGear.text = "当前档位：${CnsConfig.GEAR_NAMES[CnsConfig.getGear(this)]}"
    }
}