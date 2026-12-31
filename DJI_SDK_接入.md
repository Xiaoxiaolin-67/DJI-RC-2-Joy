# 大疆 MSDK V5 接入说明（工程：DJIRC2JoySender）

当前状态：**SDK 未启用**。代码里通道和开关都写好了，缺的是 SDK 依赖和 AppKey。

## 一、先拿 AppKey

1. 打开 https://developer.dji.com/cn/ ，注册并登录开发者账号；
2. 开发者中心 → **应用** → **创建应用**；
3. 填写：
   - App 类型：`Mobile SDK`
   - 平台：`Android`
   - App 名称：随意（例如 DJIRC2JoySender）
   - **Package Name：`com.example.djirc2joysender`**（必须和本工程 applicationId 完全一致，错一个字母都收不到数据）
4. 提交后在邮箱里点激活链接（找不到就看垃圾箱），激活后回到应用详情页复制 **App Key**。

## 二、把 Key 写进工程（两处）

1. `app/src/main/java/com/example/djirc2joysender/DjiSdkConfig.kt`

```kotlin
const val API_KEY: String = "把这里换成你的 AppKey"
const val ENABLE_MSDK: Boolean = true
```

2. `app/src/main/AndroidManifest.xml`

```xml
<meta-data
    android:name="com.dji.sdk.API_KEY"
    android:value="把这里换成你的 AppKey" />
```

## 三、打开依赖

1. `settings.gradle.kts` 里取消注释：

```kotlin
maven { url = uri("https://developer.dji.com/maven") }
```

2. `app/build.gradle.kts` 里取消注释（版本号按官方文档当前版本改）：

```kotlin
implementation("com.dji:dji-sdk-v5-aircraft:5.9.0")
compileOnly("com.dji:dji-sdk-v5-aircraft-provided:5.9.0")
```

## 四、加初始化代码

在 `MainActivity.onCreate` 末尾（`setContentView` 之后、其它逻辑之前）加：

```kotlin
if (DjiSdkConfig.ENABLE_MSDK && DjiSdkConfig.hasKey) {
    DJISDKManager.getInstance().registerApp(applicationContext,
        object : DJISDKManager.SDKManagerCallback {
            override fun onRegister(error: DJIError?) {
                runOnUiThread {
                    addLog(if (error == null) "MSDK 注册成功" else "MSDK 注册失败：${error.description}")
                }
                if (error == null) {
                    DJISDKManager.getInstance().startConnectionToProduct()
                }
            }
            override fun onProductDisconnect() { runOnUiThread { addLog("飞机已断开") } }
            override fun onProductConnect(product: BaseProduct?) { runOnUiThread { addLog("飞机已连接") } }
            override fun onProductChanged(oldProduct: BaseProduct?, newProduct: BaseProduct?) {}
            override fun onComponentChange(key: ComponentKey?, oldComponent: BaseComponent?, newComponent: BaseComponent?) {}
            override fun onInitProcess(key: DJIKey<*>?, totalProcess: Int) {}
            override fun onDatabaseDownloadProgress(current: Long, total: Long) {}
        })
}
```

对应 import：

```kotlin
import dji.sdk.sdkmanager.DJISDKManager
import dji.sdk.base.BaseComponent
import dji.sdk.base.BaseProduct
import dji.sdk.keyvalue.key.DJIKey
import dji.common.error.DJIError
import dji.sdk.keyvalue.key.ComponentKey
```

> 上面这段是**示意**，不同 MSDK 小版本回调签名可能略有差异，以你拉到的 SDK 里 `DJISDKManager.SDKManagerCallback` 为准。

## 五、代码侧已经接好的部分

`MsdkBridge.kt` 用反射找 `KeyManager`，按官方方式订阅：

```kotlin
KeyManager.getInstance().subscribe(RemoteControllerKey.KeyStickLeftHorizontal, listener)
// 关闭监听 / 切后台时
KeyManager.getInstance().unlisten(RemoteControllerKey.KeyStickLeftHorizontal, listener)
```

它负责这些槽位：

| 槽位 | 候选常量 |
|---|---|
| lx | KeyStickLeftHorizontal |
| ly | KeyStickLeftVertical |
| rx | KeyStickRightHorizontal |
| ry | KeyStickRightVertical |
| wl / wr | KeyLeftDial / KeyRightDial（也试 KeyLeftWheel / KeyRightWheel） |
| c1 / c2 | KeyCustomButton1Down / KeyCustomButton2Down |
| 半按 / 全按 | KeyFocusButtonDown / KeyShutterButtonDown |
| 录像 | KeyRecordButtonDown |
| 返航 | KeyGoHomeButtonDown |
| CNS | KeyFlightModeSwitch |

**注意**：这些常量名是常见写法，不同固件/版本存在差异。反射找不到的 Key 会打到 Logcat（TAG=`MsdkBridge`，`找不到 Key：...`），按日志里的实际名字改 `MsdkBridge.kt` 顶部的候选列表即可。

## 六、验证顺序

1. 装 APK → 打开 App → 点「启用监听」；
2. 看底部日志出现 `MSDK：已订阅 N 个 Key`；
3. 拨摇杆，`X/Y/RX/RY` 数值应该动；不动就查 AppKey 包名、飞机是否上电连上；
4. 全部正常后再点「开始发送到电脑」。

## 七、已知坑

- 本机目前访问不到大疆 Maven（`developer.dji.com/maven` 404、`repo.dji.com` 域名解析失败），所以这版 APK 不包含 SDK；
- 没 AppKey 时 `registerApp` 必然失败，一个 Key 都不会回调；
- MSDK 是「手机/带屏遥控器上的 App ↔ 遥控器 ↔ 飞机」的链路，**需要飞机上电并连上遥控器**才有数据，只开遥控器通常订阅不到；
- 加了 SDK 后 APK 会明显变大（几十 MB），属正常。
