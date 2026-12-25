# CubeBridge Mobile · 魔友测试版

**制作者：z的三次方**（[zzz-cuber](https://github.com/zzz-cuber)）　｜　Android 8.0 及以上　｜　0.2.0-beta.3

用安卓手机连接智能魔方，把转动转成另一个品牌的蓝牙消息，让平板或第二部手机上的原厂 App 尝试跟转。没有第二台设备也能做单机验转。无需开发板、电脑或热点。

**[下载安卓安装包 APK](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.3/CubeBridge-Mobile-0.2.0-beta.3.apk)**　·　[下载完整测试包 ZIP](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.3/CubeBridge-Mobile-0.2.0-beta.3-test-kit.zip)　·　[本次更新与校验值](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.3)

> **这次重点复测二阶掉线和魔域三阶转魔方星球。** 连接、换方和回连逻辑已做模拟测试。安卓真机、官方 App 识别、跟转及复原写回仍需实测。请用练习模式，不要绑定或升级固件。

## 本版复测

- 二阶丢步时先在原连接上重读图案，最多尝试三次，不补算漏掉的步数。重读期间暂缓转译和复原同步。实体断开时按 1、2、4、8 秒间隔重试，稳定运行 30 秒后恢复重试额度。反复失败时停止自动重连，先保存摘要再重新搜索。
- 三阶魔域转魔方星球，订阅后分开发送初始状态和转动，停手后补发当前图案。请在练习页逐步核对。“已发”按手机系统回调统计，无法确认官方 App 是否正确显示。实测步骤见 [连接复测](docs/retest.txt)。

<img src="docs/gan-recovering.png" width="245" alt="二阶重读图案的模拟界面"> <img src="docs/gan-live.png" width="245" alt="魔域转魔方星球的通知统计模拟界面">

以上两张图均为模拟示例。

## 换一只魔方

1. 点 **断开并换一只**。旧连接和重连任务会停止，手机停止广播并搜索附近魔方。只想断开请点 **停止并释放蓝牙**。
2. 唤醒想用的魔方。列表显示扫描到且可识别的二、三阶魔方。同名设备按地址分开，核对尾号、品牌和阶数后再连接。信号强弱仅供参考。同名同尾号时会显示更长的尾号，必要时增加序号。
3. 需要跨品牌或换阶数时，先点 **切换组合**，核对后再点 **连接这只魔方**。需要其他目标 App 可返回选择。双设备模式下，平板也要重新连接。

<img src="docs/nearby.png" alt="同名与跨品牌魔方的扫描列表，模拟数据" width="250">

## 下载与安装

本版支持从原签名的 0.2.0-beta.1 和 beta.2 覆盖安装。请先停止旧版转译，在安卓中转手机上打开新版 APK。

完整测试包包含内部版本号 5 的 APK、[操作说明](docs/quickstart.txt)、[上一版基础操作图解](docs/guide.pdf)、[反馈模板](docs/feedback.txt)、校验文件、源码及许可。公开版本请到 [GitHub Releases](https://github.com/zzz-cuber/CubeBridge-Mobile/releases) 查看版本号。

只在转译手机上安装 APK。可安装安卓应用的鸿蒙机型需要实测，iPhone 和 iPad 无法安装本 APK。若系统拦截，请保留防护并记下提示。GitHub 自动生成的 Source code 仅含源码。

## 二阶实验

| 实物 | 搜索时的名称前缀 | 跨品牌目标 | 手机复原同步 |
| --- | --- | --- | --- |
| 魔域威魄 V5 AI | WCU_MY22 | 魔方星球 | 仅校准本次连接，不写入魔方 |
| GAN 251 UI | GAN251Ui 或 GANic251 | WCU CUBE | 确认后请求写回，等待状态回读 |

<img src="docs/two.png" width="260" alt="二阶选择界面"> <img src="docs/two-live.png" width="260" alt="威魄 V5 AI 单机验转，六步核对界面"> <img src="docs/reset.png" width="260" alt="复原同步写回前的确认示意">

以上均为模拟界面。二阶按 8 个角块、24 个色格处理。两款设备的对面动作可能共用轴码，画面按 U、R、F 三轴记录。单凭这些数据无法区分全部手持方向和实际手转面。二阶不提供奇艺选项。

## 三阶仍可测试六条路线

| 实物 | 魔方星球 | WCU CUBE | Smart Player Pro |
| --- | --- | --- | --- |
| 魔域 WCU_MY3 系列 | 转译待测 | 直连 | 转译待测 |
| GAN Gen2 / 3 / 4 | 直连 | 转译待测 | 转译待测 |
| 奇艺 QY-QYSC 系列 | 转译待测 | 转译待测 | 直连 |

同品牌请直接从官方 App 连接实物。首次使用默认三阶。手机按阶数和来源品牌分别标记上次同步成功的设备，仍需手动点选。需要更换实物可直接点“断开并换一只”。

## 第一次怎么试

1. 打开蓝牙，在其他 App 内断开实物。允许附近设备权限。Android 8 至 11 还需要定位权限与定位开关。
2. 选阶数、实物品牌和另一家的 App，点 **单机验转**。转几下唤醒，选择自己的设备，等状态同步后记录初始图案和步数。
3. 二阶依次做 **R、R′、U、U′、F、F′**，图案应回到原样。新连接只做这六步时应显示 **6 / 6**。三阶可试前四步，预期 **4 / 4**。单机结果只验证手机内部转译。
4. 若有第二台设备，退出单机模式，点蓝色搜索按钮连接魔方。等手机开始广播，再到平板或另一部手机的官方 App 内搜索虚拟设备。看到“平板已订阅”后核对动作和重连后的第一步。
5. 搜不到时可按提示临时改手机蓝牙名，再点“重新开启广播”。记下原名，测完恢复。WCU CUBE 默认选 B，若失败请先保存摘要，停止后再试 A。首次测试建议保持亮屏和前台运行。

## 复原同步

实物六面确实复原后，停手两秒，点手机上的 **复原同步**。也可以从平板发起受支持的请求。请在手机上看清提示再确认。要检查当前图案时可点“重新读状态”。

- **已复原，写回实物** 适用于 GAN 251 UI 和已适配的三阶。保持静止，等待实体回读结果。若超时或断线，写入结果可能未知，重新读取后再判断。
- **已复原，校准本次** 适用于威魄 V5 AI 二阶，仅为当前连接建立新的复原起点。实体断开或重连后请重新核对图案。
- 在确认前转动、断开实体或 15 秒未确认会取消。标为复原不会自动转动实物。若实物未复原，请取消。

## 当前证据和反馈

魔域 MY22 使用[上游公开的真机记录](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/smartcube/protocols/moyu32.my22.moves.replay.test.ts)在电脑上回放，四段共 2,484 条通知、110 步。GAN 251 UI 使用公开协议和独立测试向量验证。两条二阶输出路线均需官方 App 实测。无实物可点“运行自检”，共 84 步。

重新搜索前，先点 **查看连接摘要**。按[反馈模板](docs/feedback.txt)写下设备型号、系统、App 版本、最远连接阶段和核对结果。可在 [Issues](https://github.com/zzz-cuber/CubeBridge-Mobile/issues/new) 提交。摘要只在本机生成，分享由你决定。**Issues 对所有人公开**，请删去蓝牙地址、设备全名、账号、姓名和照片。

## 兼容性限制

本版一次只连接一只实体魔方和一个目标设备。暂不提供 GAN Gen1、魔域旧 MHC、任意面贴写回、陀螺仪、绑定和固件升级功能。遇到无法识别的中层动作或异常状态时，应用会尝试重读实体状态。

手机须具备可用的 Android BLE 客户端功能。向其他设备广播还要求系统允许蓝牙外设模式、GATT 服务端和双角色并发。手机真实蓝牙地址由系统管理，普通应用不能保证重现厂商硬件的地址及服务布局。只在系统蓝牙名与建议名完全一致时才尝试带名广播。名称过长时可能回退到无名广播。程序不自动改系统名称或地址。收发模拟通过也不能保证官方 App 识别。

## 来源与版本核对

本 Android 版由 **z的三次方** 制作。原项目版权、协议参考和修改说明见 [来源与许可](THIRD_PARTY_NOTICES.md)。本项目为独立的兼容性测试，与各品牌及官方 App 无隶属关系。请保留原有版权、署名和许可信息。

可在本地测试包的 SHA256SUMS.txt 核对文件 SHA-256。此版沿用 0.1.0 的 APK 签名，证书 SHA-256 为 `3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7`。

## 代码结构

- MainActivity 管理本地 WebView、权限与分享。只加载 APK 中的内嵌页面，不申请互联网权限。
- RelayService 在前台服务中协调单个实体、单个平板、复原确认及诊断。只有用户点选实体后才连接，掉线时只重试已选设备。按阶数和来源品牌分别在本机记住一个上次同步成功的设备，用于在下次列表做标记。
- Physical 与 InputCodec 负责扫描、订阅、协议读取、历史恢复和复原读回。Virtual 与 OutputCodec 负责广播、GATT 服务、通知队列和 App 请求。
- Cube、Pocket、Wire 负责面贴和报文处理。LocalCheck 在单机模式核对每步目标报文。SelfCheck 在内存检查 8 条跨品牌路线。
- 本机摘要只记录版本、阶段、计数与相对时间。蓝牙名用于本地识别与显示。不要把真实地址、名字、旧固件备份或私钥打包发布。

## 从源码构建

在 Windows 的 PowerShell 中使用 JDK 17 或更新的完整 JDK、Android SDK Platform 35 和 Build Tools 35.0.0，指定 JAVA_HOME 与 ANDROID_HOME。若安装目录不同，可给 build.ps1 传入 -JdkBin、-AndroidJar 和 -BuildTools 三个绝对路径。本版使用 Java 8 语言级别、API 26 至目标 API 35，无第三方运行依赖。

~~~powershell
.\build.ps1 -Test
~~~

脚本用 aapt2、javac、D8、zipalign 和 apksigner 构建。APK 在 release 中。-Test 执行 tests 下主机回放，包括独立参考帧、八条跨品牌组合和本机核对。运行 .\qa\ble\run.ps1 可用 JDK 和模拟蓝牙回调分别测试实体与广播两端。模拟类不进入 APK。前端另可在有 Node.js 和 Playwright Chromium 的环境中运行 node qa/ui-check.cjs。可用环境变量 CB_BROWSER 指向本机的 Chromium。

首次构建会将新生成的签名材料单独存放于当前 Windows 用户主目录 .cubebridge-mobile，口令按 Windows 用户保护。请自行妥善保管，不随分发包提供。其他电脑重建默认采用不同签名，无法直接覆盖已安装的原测试版。

源代码基于 CubeBridge3 的 GPL-3.0 代码移植，按 GPL-3.0-only 分发。参见 LICENSE 和 THIRD_PARTY_NOTICES.md。测试版未在手机或平板上验证，模拟数据不属于真机结果。
