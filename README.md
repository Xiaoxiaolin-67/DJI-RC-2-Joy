# DJIRC2JoySender

大疆 RC2 遥控器 → 电脑 / 手机虚拟手柄（Android，Kotlin）。把 RC2 的打杆操作读出来，发给电脑的 Python 接收端（UDP / WiFi TCP）或直接通过蓝牙 HID 当标准手柄用，用来玩 FPV 模拟器等。

- 开源仓库：https://github.com/Xiaoxiaolin-67/DJI-RC-2-Joy
- 下载页（Releases）：https://github.com/Xiaoxiaolin-67/DJI-RC-2-Joy/releases

> 中文说明在前，英文简介在后。 / Chinese first, English summary below.

## 功能（v0.1.4）

- **RC2 本机输入（127.0.0.1:40007）**：不用大疆 MSDK、不用 root；和「悟3模拟器 RC2 版」走同一条通道。
  - 摇杆：左 / 右摇杆 4 轴（`Rc331Input.kt`）
  - 按键：录像、拍照（半按 / 全按）、返航（PUSH 30 字节帧）
  - 波轮：左 / 右两个波轮（PUSH 帧 b[24..25] / b[26..27]，中心 1024，±660 满量程）
  - 完整会话握手（hello → session → ack → 1 秒轮询）+ 看门狗重连，修掉了「一会连上一会掉」
- **检测区**：输入设备列表 + RC331 连接状态 + 握手阶段 / sessionId / PUSH、OSD 帧计数 / 最近一帧时间
- **三种输出**：UDP 数据包 / WiFi（TCP 长连接）/ 蓝牙 HID 手柄
- **映射设置**：摇杆 / 波轮 / 按键映射（含一键内八，仅 DJI FPV 虚拟飞行用）
- **灵动岛**：仿苹果灵动岛浮窗（需兑换码激活：永久 / 一年 / 一月 / 一周 / 一天）
- **v0.1.4 新增**：
  - 中 / 英双语（首次启动先选语言，中英同显；设置页可随时切换）
  - 12 套黑白主题（设置页集中点选；3 套免费：经典黑 / 纯白 / 墨白，其余 9 套 VIP 专属；首次选完锁定，改主题需先在灵动岛输入激活码 / 兑换码激活）
  - 首次启动 / 每次更新后首次启动流程：语言选择 → 激活码 → 主题选择 → 备注 → 更新日志
  - GitHub 开源仓库入口 +「下载最新版」里的「开源项目（开源项目下载）」
  - **高级功能（VIP，需高级激活码，和灵动岛兑换码是两套不同的码）**：摇杆死区 / 灵敏度 / 曲线（线性 / 指数 / S 曲线）/ X 轴反向、摇杆大小与透明度、波轮灵敏度与反向、按键震动反馈、UDP / WiFi 发送频率（20 / 50 / 100 次/秒）、3 个配置方案（保存 / 读取 / 删除）、模拟器专属预设（悟3模拟器 / DJI FPV / 穿越机 / 恢复默认）
    - VIP 激活码（有效期 5 档，永久有效、可重复使用，按当前时间重新计时）：见 [CODES.md](CODES.md) 里的 `VIP_CODES`

## 激活与授权（首次启动 / 兑换码 / VIP 码）

完整码表、有效期、输入入口和免费 / VIP 功能对照见 **[CODES.md](CODES.md)**。摘要：

- **首次启动激活码（每个版本一次）**：`K7Q2M-9XMF4-TB8W3-NZ6HD-PV5RC`
- **灵动岛兑换码（5 档）**：永久 `P7K4Q-9XMF2-TB8W3-NZ6HD-5RC2V`、一年 `A8M3T-4QXK7-2WN9H-D6PV5-3F8RC`、一个月 `M5R9Q-2XK7W-8N3HD-6PV4F-9TQ2B`、一周 `W8T4Q-3XW9N-6K2HD-5PV7R-2QM8F`、一天 `D2Q7X-9W3TN-4K8HD-6PV5B-7XM3K`
- **高级功能 VIP 激活码（5 档，与灵动岛码独立、不能混用）**：永久 `VLP9Q-3XMK7-6WT2H-9NZ4D-8RCF2`、一年 `VYP3M-8XQK2-4WT9H-6NZ7D-3RCF5`、一个月 `VMP7Q-4XK9T-2WB6H-8NZ3D-5RCF2`、一周 `VWP9Q-3XMK2-8WT6H-4NZ7D-5RCF2`、一天 `VDP2Q-7XMK4-3WT9H-5NZ8D-2RCF6`

> 注意：本仓库为公开仓库，明文码任何人都能看到；若要保留发放限制，请不要公开 `CODES.md`，改为 Release 附件或私聊发放。

## 目录结构

```
app/src/main/java/com/example/djirc2joysender/
├── MainActivity.kt        主页：监听 / 发送 / 映射 / 检测 / 下载弹窗
├── Rc331Input.kt          40007 协议：握手、摇杆、按键、波轮解析
├── AppTheme.kt            12 套黑白主题 + 整页换色
├── AppLang.kt             中 / 英双语 + 字典翻译
├── Onboarding.kt          首次启动 / 更新后流程（语言 → 激活码 → 主题 → 备注）
├── CODES.md               全部激活码 / 兑换码 / VIP 码与输入入口说明
├── AppLinks.kt            GitHub 仓库 / Releases 链接（Xiaoxiaolin-67/DJI-RC-2-Joy）
├── Vip.kt                 高级功能（VIP）激活码（与灵动岛兑换码分开）
├── ProConfig.kt           高级功能参数 / 曲线运算 / 配置方案 / 模拟器预设
├── ProCenter.kt           高级功能中心弹窗（VIP 激活码、参数、方案、预设）
├── SettingsActivity.kt    设置页（外观、VIP、输出信号、CNS、灵动岛、GitHub）
├── CodeDialogs.kt         激活码 / 兑换码 / 高级激活码输入弹窗
├── AppChangelog.kt        更新日志
├── Island.kt              灵动岛浮窗
├── TestCommActivity.kt    横屏虚拟摇杆 / 通信测试页
└── ...
```

## 编译

1. 用 Android Studio 打开本目录（需要 Android SDK 36、JDK 17+）。
2. `./gradlew assembleRelease`（Windows：`gradlew.bat assembleRelease`）或 Android Studio → Build → Generate Signed Bundle / APK。
3. 产物在 `app/build/outputs/apk/release/`。
4. GitHub 仓库链接已在 `AppLinks.kt` 里配置好（`Xiaoxiaolin-67/DJI-RC-2-Joy`）。

## English summary

Android app (Kotlin, minSdk 30) that reads DJI RC2 sticks / buttons / dials from the local `127.0.0.1:40007` channel (no DJI MSDK, no root) and forwards them to a PC as UDP / WiFi TCP packets or as a Bluetooth HID gamepad. v0.1.4 adds: complete 40007 handshake + reconnect watchdog, button & dial parsing, bilingual UI (Chinese / English), 12 black & white themes (3 free, 9 VIP), a VIP centre (stick dead zone / sensitivity / curve / invert X, stick size & opacity, dial sensitivity & invert, button vibration, UDP / WiFi send rate, 3 config profiles, simulator presets with VIP codes that differ from the Dynamic Island redeem codes), and GitHub repository / Open-source Project download entries (https://github.com/Xiaoxiaolin-67/DJI-RC-2-Joy).

## License

未指定 / Not specified yet — 开源前请自行选择许可证（如 MIT、GPL-3.0）。
