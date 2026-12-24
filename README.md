# CubeBridge Mobile · 魔友测试版

**制作者：z的三次方**（[zzz-cuber](https://github.com/zzz-cuber)）　｜　Android 8.0 及以上　｜　0.1.0-beta.1

想拿魔域的魔方试试魔方星球？用安卓手机连接实体魔方，再用平板或另一部手机打开目标 App。CubeBridge 在手机上把转动转换成目标 App 使用的蓝牙消息。无需开发板、电脑或热点。

> **本版正在招募魔友实测。** 六条跨品牌路线已通过电脑模拟回放。手机能否同时连接和广播、官方 App 能否识别和跟转，仍需真机验证。请先在普通练习模式下测试，避免绑定账号或升级固件。

## 下载

| 文件 | 适合谁 |
| --- | --- |
| **[魔友测试包 ZIP](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.1.0-beta.1/CubeBridge-Mobile-0.1.0-beta.1.zip)** | 首次体验。含 APK、快速上手、图文说明、反馈模板、校验清单和对应源码 |
| [安卓安装包 APK](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.1.0-beta.1/CubeBridge-Mobile-0.1.0-beta.1.apk) | 只想直接安装，或已装过同签名的 0.1.0 |
| [四页图文说明 PDF](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.1.0-beta.1/CubeBridge-Mobile-Guide.pdf) | 安装前先看操作步骤、界面和排查方法 |

[查看本次预发布及校验文件](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.1.0-beta.1) · [提交测试反馈](https://github.com/zzz-cuber/CubeBridge-Mobile/issues/new)

只在负责转译的安卓手机上安装 APK。能安装安卓应用的鸿蒙机型需要实测。iPhone 和 iPad 无法安装此 APK。若系统拦截安装，请保留安全设置并记下提示。GitHub 自动生成的 Source code 压缩包仅供开发者使用。

## 能试哪些组合

| 手上的智能三阶 | 魔方星球 | WCU CUBE | Smart Player Pro |
| --- | --- | --- | --- |
| 魔域 WCU_MY3 系列 | 转译待实测 | 同品牌直连 | 转译待实测 |
| GAN Gen2 / 3 / 4 | 同品牌直连 | 转译待实测 | 转译待实测 |
| 奇艺 QY-QYSC 系列 | 转译待实测 | 转译待实测 | 同品牌直连 |

同品牌时，在原厂 App 里直接连接实物。跨品牌时，手机分别模拟 GAN Gen2、魔域 MY32 或奇艺 QYSC。WCU CUBE 默认用方案 B，若失败请先保存摘要，停止后再试 A。

## 第一次怎么测

**只有手机和魔方，也能测。** 先在其他 App 里断开魔方。打开蓝牙，允许“附近设备”。Android 8 至 11 还需允许定位并打开定位开关。

1. 在手机上选实体品牌和目标 App，例如“魔域 → 魔方星球”。点 **单机验转**。
2. 转几下唤醒魔方，点自己的设备，等到“已同步实体魔方”。
3. 记下图案和步数，再做 **R、R′、U、U′**。图案应回到原样，步数应增加 4。若本次只转了这四步，本机应显示 **4 / 4**。这个模式只核对手机内部转译，不对外广播。

**有平板或第二部手机时**，先点“停止并释放蓝牙”，选好组合后点蓝色搜索按钮，连接自己的魔方。等手机开始广播，再到第二台设备的官方 App 内搜索手机显示的虚拟魔方。看到“平板已订阅”后试同样四步，再检查断开重连后的第一步。

- 搜不到时可以按提示临时修改手机蓝牙名，再点“重新开启广播”。先记下原名，测试后恢复。首次测试建议手机保持前台亮屏。
- 复原同步是可选测试。请确认实物六面已复原，停手两秒后再在目标 App 点复原。手机提示时再次核实，确认后才会写回实物。若不确定，请取消。
- 没有魔方时，可点“运行自检”，在手机内存中测试六条路线共 72 步。

<details>
<summary>查看首页和单机验转示例（模拟数据）</summary>

<img src="docs/home.png" width="300" alt="CubeBridge Mobile 首页，选择魔域魔方和魔方星球"> <img src="docs/local.png" width="300" alt="单机验转示意，四步后回到初始图案">

</details>

## 怎样反馈

换组合或重新搜索前，先点 **查看连接摘要**。请在 [Issues](https://github.com/zzz-cuber/CubeBridge-Mobile/issues/new) 写下手机型号和系统、魔方型号、目标 App 和版本、停在哪一步，以及四步动作是否一致。也可以填写测试包里的反馈模板。

摘要只在本机生成，由你决定是否分享。**Issues 对所有人公开**，提交前请删去蓝牙地址、设备全名、账号、姓名、照片等个人信息。成功和失败的结果都有用。

## 兼容性限制

本版一次只连接一只实体魔方和一个目标设备。暂不提供 GAN Gen1、魔域旧 MHC、任意面贴写回、陀螺仪、绑定和固件升级功能。遇到无法识别的中层动作或异常状态时，应用会尝试重读实体状态。

手机须具备可用的 Android BLE 客户端功能。向其他设备广播还要求系统允许蓝牙外设模式、GATT 服务端和双角色并发。手机真实蓝牙地址由系统管理，普通应用不能保证重现厂商硬件的地址及服务布局。只在系统蓝牙名与建议名完全一致时才尝试带名广播。名称过长时可能回退到无名广播。程序不自动改系统名称或地址。收发模拟通过也不能保证官方 App 识别。

## 来源与版本核对

本 Android 版由 **z的三次方** 制作。原项目版权、协议参考和修改说明见 [来源与许可](THIRD_PARTY_NOTICES.md)。本项目为独立的兼容性测试，与各品牌及官方 App 无隶属关系。请保留原有版权、署名和许可信息。

可在 [GitHub 发布页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.1.0-beta.1) 核对文件 SHA-256。此版沿用 0.1.0 的 APK 签名，证书 SHA-256 为 `3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7`。

## 代码结构

- MainActivity 管理本地 WebView、权限与分享。只加载 APK 中的内嵌页面，不申请互联网权限。
- RelayService 在前台服务中协调单个实体、单个平板、复原确认及诊断。只有用户点选实体后才连接，掉线时只重试已选设备。每个来源品牌本机记住一个上次同步成功的设备，用于在下次列表做标记。
- Physical 与 InputCodec 负责扫描、订阅、协议读取、历史恢复和复原读回。Virtual 与 OutputCodec 负责广播、GATT 服务、通知队列和 App 请求。
- Cube、Wire 负责面贴和报文处理。LocalCheck 在单机模式核对每步目标报文。SelfCheck 在内存检查 6 条跨品牌路线。
- 本机摘要只记录版本、阶段、计数与相对时间。蓝牙名用于本地识别与显示。不要把真实地址、名字、旧固件备份或私钥打包发布。

## 从源码构建

在 Windows 的 PowerShell 中使用 JDK 17 或更新的完整 JDK、Android SDK Platform 35 和 Build Tools 35.0.0，指定 JAVA_HOME 与 ANDROID_HOME。若安装目录不同，可给 build.ps1 传入 -JdkBin、-AndroidJar 和 -BuildTools 三个绝对路径。本版使用 Java 8 语言级别、API 26 至目标 API 35，无第三方运行依赖。

~~~powershell
.\build.ps1 -Test
~~~

脚本用 aapt2、javac、D8、zipalign 和 apksigner 构建。APK 在 release 中。-Test 执行 tests 下主机回放，包括独立参考帧、六条跨品牌组合和本机核对。前端另可在有 Node.js 和 Playwright Chromium 的环境中运行 node qa/ui-check.cjs。可用环境变量 CB_BROWSER 指向本机的 Chromium。

首次构建会将新生成的签名材料单独存放于当前 Windows 用户主目录 .cubebridge-mobile，口令按 Windows 用户保护。请自行妥善保管，不随分发包提供。其他电脑重建默认采用不同签名，无法直接覆盖已安装的原测试版。

源代码基于 CubeBridge3 的 GPL-3.0 代码移植，按 GPL-3.0-only 分发。参见 LICENSE 和 THIRD_PARTY_NOTICES.md。测试版未在手机或平板上验证，模拟数据不属于真机结果。
