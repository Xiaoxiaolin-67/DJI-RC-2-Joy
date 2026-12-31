package com.example.djirc2joysender

/**
 * GitHub 开源 / 下载页链接（v0.1.4）。
 *
 * 仓库：https://github.com/Xiaoxiaolin-67/DJI-RC-2-Joy
 *   · GITHUB_REPO      开源仓库首页
 *   · GITHUB_RELEASES  全部 Releases（下载页）
 *   · GITHUB_DOWNLOAD  最新 Release（「下载最新版 → 开源项目（开源项目下载）」用，直接跳到最新版本的 APK）
 */
object AppLinks {
    const val GITHUB_USER = "Xiaoxiaolin-67"
    const val REPO_NAME = "DJI-RC-2-Joy"

    val GITHUB_REPO: String get() = "https://github.com/$GITHUB_USER/$REPO_NAME"
    val GITHUB_RELEASES: String get() = "$GITHUB_REPO/releases"
    val GITHUB_DOWNLOAD: String get() = "$GITHUB_REPO/releases/latest"

    fun isPlaceholder(): Boolean = GITHUB_USER == "YOUR_GITHUB_USERNAME"
}
