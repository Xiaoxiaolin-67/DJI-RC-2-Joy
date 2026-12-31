package com.example.djirc2joysender

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView

/** 一套黑白主题的配色 */
data class ThemeSpec(
    val id: String,
    val zh: String,
    val en: String,
    val bg: Int,        // 页面底色
    val surface: Int,   // 输入框 / 卡片底色
    val surface2: Int,  // 次要按钮 / 分隔底色
    val text: Int,      // 主文字
    val text2: Int,     // 次要文字
    val muted: Int,     // 弱化文字
    val accent: Int,    // 强调色（主按钮 / 选中态）
    val onAccent: Int,  // 强调色上的文字
    val light: Boolean  // 是否浅色主题
)

/**
 * 主题系统（v0.1.4 新增）：黑白系列共 12 套，全部集中在「设置 → 外观（主题 · 语言）」里点选。
 *
 * 原理：XML 里原来的颜色都是硬编码的深色配色，这里在 setContentView 之后遍历视图树，
 * 把「旧深色配色的原色值」按当前主题替换成新配色（背景 ColorDrawable / 文字颜色 / 按钮 tint /
 * 单选框与开关的 buttonTint），不用改 activity_main / activity_settings 里的每一个颜色属性。
 * 切换主题后调用 activity.recreate()，XML 恢复原色再按新主题重新映射一次。
 */
object AppTheme {
    private const val PREFS = "rc2_prefs"
    private const val KEY_THEME = "app_theme"
    private const val KEY_PICKED_VERSION = "theme_picked_version"

    private const val BG_MAIN = 0xFF0A0E13.toInt()
    private const val BG_INPUT = 0xFF141C27.toInt()
    private const val TINT_ACCENT = 0xFF1F6FEB.toInt()
    private const val TINT_SURFACE2 = 0xFF26313F.toInt()

    val THEMES: List<ThemeSpec> = listOf(
        // ---------- 黑色系 ----------
        ThemeSpec(
            "classic_dark", "经典黑", "Classic Black",
            0xFF0A0E13.toInt(), 0xFF141C27.toInt(), 0xFF26313F.toInt(),
            0xFFE8EDF5.toInt(), 0xFF93A1B4.toInt(), 0xFF5E6B7C.toInt(),
            0xFF1F6FEB.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "pure_black", "纯黑（OLED）", "Pure Black (OLED)",
            0xFF000000.toInt(), 0xFF0C0C0C.toInt(), 0xFF1E1E1E.toInt(),
            0xFFF2F2F2.toInt(), 0xFFA3A3A3.toInt(), 0xFF6E6E6E.toInt(),
            0xFF3B82F6.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "space_gray", "深空灰", "Space Gray",
            0xFF17191D.toInt(), 0xFF22252B.toInt(), 0xFF33373F.toInt(),
            0xFFEAECEF.toInt(), 0xFFA3A9B3.toInt(), 0xFF6D747F.toInt(),
            0xFF4C8DFF.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "ocean_night", "深海蓝", "Ocean Night",
            0xFF06172A.toInt(), 0xFF0D2439.toInt(), 0xFF173650.toInt(),
            0xFFE3EEF9.toInt(), 0xFF8FB0CC.toInt(), 0xFF5B7893.toInt(),
            0xFF2D9CDB.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "forest_night", "森林绿", "Forest Night",
            0xFF071C13.toInt(), 0xFF0E2A1D.toInt(), 0xFF1A4030.toInt(),
            0xFFE4F2EA.toInt(), 0xFF8DB6A0.toInt(), 0xFF5C8270.toInt(),
            0xFF22A55B.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "violet_night", "暗夜紫", "Violet Night",
            0xFF140C24.toInt(), 0xFF1F1435.toInt(), 0xFF31214F.toInt(),
            0xFFEEE8FA.toInt(), 0xFFA99BC7.toInt(), 0xFF756790.toInt(),
            0xFF8B5CF6.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        ThemeSpec(
            "warm_night", "暖夜棕", "Warm Night",
            0xFF1A120C.toInt(), 0xFF261B13.toInt(), 0xFF3A2A1E.toInt(),
            0xFFF3EAE0.toInt(), 0xFFB8A492.toInt(), 0xFF83705E.toInt(),
            0xFFE07A1F.toInt(), 0xFFFFFFFF.toInt(), false
        ),
        // ---------- 白色系 ----------
        ThemeSpec(
            "pure_white", "纯白", "Pure White",
            0xFFFFFFFF.toInt(), 0xFFF3F5F8.toInt(), 0xFFE3E8EF.toInt(),
            0xFF101820.toInt(), 0xFF5A6776.toInt(), 0xFF8A97A6.toInt(),
            0xFF1F6FEB.toInt(), 0xFFFFFFFF.toInt(), true
        ),
        ThemeSpec(
            "soft_gray", "浅灰", "Soft Gray",
            0xFFECEFF3.toInt(), 0xFFF8FAFC.toInt(), 0xFFDCE2EA.toInt(),
            0xFF1B2430.toInt(), 0xFF5C6B7C.toInt(), 0xFF8B98A8.toInt(),
            0xFF2563EB.toInt(), 0xFFFFFFFF.toInt(), true
        ),
        ThemeSpec(
            "warm_white", "暖白（护眼）", "Warm White",
            0xFFFAF5EA.toInt(), 0xFFFFFBF2.toInt(), 0xFFEDE4D3.toInt(),
            0xFF2B2418.toInt(), 0xFF6E6350.toInt(), 0xFF9A8D78.toInt(),
            0xFFD97706.toInt(), 0xFFFFFFFF.toInt(), true
        ),
        ThemeSpec(
            "eye_green", "护眼绿", "Eye Green",
            0xFFE6F2E8.toInt(), 0xFFF2FAF3.toInt(), 0xFFD3E6D6.toInt(),
            0xFF14261A.toInt(), 0xFF4F6B57.toInt(), 0xFF7E997F.toInt(),
            0xFF16A34A.toInt(), 0xFFFFFFFF.toInt(), true
        ),
        ThemeSpec(
            "ink_white", "墨白（极简）", "Ink White",
            0xFFF7F7F5.toInt(), 0xFFFFFFFF.toInt(), 0xFFE8E8E4.toInt(),
            0xFF111111.toInt(), 0xFF555555.toInt(), 0xFF888888.toInt(),
            0xFF111111.toInt(), 0xFFFFFFFF.toInt(), true
        )
    )

    fun get(c: Context): ThemeSpec {
        val id = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_THEME, "") ?: ""
        return THEMES.firstOrNull { it.id == id } ?: THEMES[0]
    }

    fun set(c: Context, id: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_THEME, id).apply()
    }

    /** 当前版本是否已经选过主题（首次启动 / 每次更新后首次启动 = false） */
    fun pickedForVersion(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PICKED_VERSION, "") == AppChangelog.VERSION

    fun markPickedForVersion(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PICKED_VERSION, AppChangelog.VERSION)
            .apply()
    }

    /** 命名：中文模式显示中文名，英文模式显示英文名 */
    fun name(c: Context, t: ThemeSpec): String = AppLang.t(c, t.zh, t.en)

    /** 在 setContentView 之后调用：按当前主题重绘整页颜色 */
    fun apply(activity: Activity) {
        val spec = get(activity)
        try {
            activity.window.statusBarColor = spec.bg
            activity.window.navigationBarColor = spec.bg
        } catch (_: Throwable) {
        }
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        content.setBackgroundColor(spec.bg)
        restyle(content, spec)
    }

    private fun restyle(v: View, t: ThemeSpec) {
        if (v is TextView) {
            val cur = v.currentTextColor
            val mapped = mapTextColor(cur, t)
            if (mapped != null) v.setTextColor(mapped)
            if (v is EditText) {
                v.setTextColor(t.text)
                v.setHintTextColor(t.muted)
            }
        }
        if (v is CompoundButton) {
            try {
                v.buttonTintList = ColorStateList.valueOf(t.accent)
            } catch (_: Throwable) {
            }
        }
        val bg = v.background
        if (bg is ColorDrawable) {
            when (bg.color) {
                BG_MAIN -> v.setBackgroundColor(t.bg)
                BG_INPUT -> v.setBackgroundColor(t.surface)
            }
        }
        val tint = try {
            v.backgroundTintList?.defaultColor
        } catch (_: Throwable) {
            null
        }
        if (tint != null) {
            when (tint) {
                TINT_ACCENT -> v.backgroundTintList = ColorStateList.valueOf(t.accent)
                TINT_SURFACE2 -> v.backgroundTintList = ColorStateList.valueOf(t.surface2)
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) restyle(v.getChildAt(i), t)
        }
    }

    private fun mapTextColor(color: Int, t: ThemeSpec): Int? = when (color) {
        0xFFE8EDF5.toInt(), 0xFFD5E0EE.toInt(), 0xFFC9D5E5.toInt(), 0xFFB9C6D8.toInt() -> t.text
        0xFF93A1B4.toInt(), 0xFF8FA0B8.toInt() -> t.text2
        0xFF6F7B8C.toInt(), 0xFF5E6B7C.toInt(), 0xFF7C8A9C.toInt(),
        0xFF6E7B8C.toInt(), 0xFF54606F.toInt() -> t.muted
        else -> null
    }
}
