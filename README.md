# CubeBridge Mobile · 魔友测试版

[![APK 和 ZIP 累计下载次数](https://raw.githubusercontent.com/zzz-cuber/CubeBridge-Mobile/download-badge/downloads.svg)](https://github.com/zzz-cuber/CubeBridge-Mobile/releases)

**制作者：z的三次方**（[zzz-cuber](https://github.com/zzz-cuber)）　｜　Android 8.0 及以上　｜　0.2.0-beta.14

**手里是 GAN 智能魔方，想用奇艺的 Smart Player Pro 练习，怎么搜都搜不到？**

不同品牌的智能魔方和 App 往往不能直接连接。我做 CubeBridge Mobile 的初衷很简单，**希望魔友能用自己最顺手的魔方，搭配自己最喜欢的练习 App。**

CubeBridge Mobile 就是一个装在安卓手机里的「魔方翻译器」。你拧一下魔方，手机就把这一步的转动码翻译成另一个品牌的 App 能读懂的信号，让屏幕上的魔方跟着转。

**不用买开发板，也不用电脑或热点。** 只在负责中转的安卓手机上安装 CubeBridge Mobile。另一台可以是手机、平板，或其他能运行原厂 App 并通过蓝牙连接智能魔方的设备。

**[下载安卓安装包 APK](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14.apk)**　·　[下载完整测试包 ZIP](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-test-kit.zip)　·　[本次更新与校验值](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.14)

> **beta.14 · 构建 17 · 测试版**　重点复测三阶奇艺 SC 连接魔方星球后不跟转的问题。已通过录制数据回放和电脑模拟，仍需真机验证。请先在练习页测试。

[快速上手](docs/quickstart.txt) · [奇艺 SC 专项复测](docs/sc-gan.txt) · [二阶操作与复测](docs/g2m.txt) · [反馈模板](docs/feedback.txt) · [验证记录](验证记录.md) · [核对安装包](#来源与版本核对)

## beta.14 · 奇艺 SC 转魔方星球

**能连接，练习页却不跟转？** 选「三阶 → 奇艺 → 魔方星球」，先用「默认」和「标准」。另一台设备连接 `GAN356iCarry`。进入练习页慢拧 R、U，分别核对手机步数和魔方星球画面。

- 手机已收到步数，魔方星球没动时，先看是否已订阅。等「补发当前图案」可用后，停手两秒，点 **补发当前图案**。只重发中转手机记录的当前图案，不改实体，也不补记计时。
- 仍不动，先复制连接摘要，停止转译，切换 **兼容** 并重新搜索。刷新魔方星球的设备列表，选择本次显示的 `GANi4_XXXX`。兼容方案使用 Gen4，逐步发送，暂不合发。它只影响这个方向。搜不到时再按提示尝试临时改名。
- 手机也不计步，请先做单机验转、核对实物尾号。手机收到蓝牙发送回执后，仍要在目标 App 里核对画面。两种方案均需真机复测。[逐步排查和反馈](docs/sc-gan.txt)

<img src="docs/sc-choice.png" width="235" alt="选择兼容方案的模拟界面"> <img src="docs/sc-live.png" width="235" alt="奇艺 SC 转魔方星球补发图案的模拟界面">

## 新版怎么用

全新安装首次打开为**三阶连接页**。从用过的 beta.13 覆盖安装会保留上次选择，如果停在二阶，请先切回三阶。已在运行的连接不会因切回应用而改变阶数。双设备转译需要支持低功耗蓝牙扫描和广播的安卓中转手机。只有一部手机时，点 **单机验转** 可以查看本地步数和图案。

<img src="docs/home.png" width="240" alt="三阶默认首页"> <img src="docs/g2m-entry.png" width="240" alt="二阶品牌和陀螺仪选择"> <img src="docs/g2m-scan.png" width="240" alt="二阶蓝牙列表">

## 二阶 · G2M Bridge V1.1

**原作者 [hjleva](https://github.com/hjleva/G2M-Bridge)**　｜　**CubeBridge 集成与魔域转 GAN 反向适配 · z的三次方**

| 手上的实物 | 自动匹配的 App | 在另一台设备里选择 | 验证情况 |
| --- | --- | --- | --- |
| GAN 251 UI | 魔域 WCU CUBE | `WCU_MY22_XXXX` | 原版有真机反馈，新界面需复测 |
| 魔域威魄 V5 AI | GAN 魔方星球 | `GAN251Ui_XXXX` | 反向扩展待真机验证 |

1. 先复原魔方，断开其他 App 的直连。点 **二阶**，选择实物品牌，目标 App 自动匹配。
2. 点 **蓝牙搜索魔方**，按名称和尾号点选实物。搜索不会自动连接。若需临时更改蓝牙名，确认后本机才会更名并连接。停止时自动尝试恢复。
3. 等 **手机广播** 亮起，再用另一台设备的原厂 App 连接屏幕显示的虚拟魔方。XXXX 以本次显示的尾号为准。
4. 拧 R、R′、U、U′、F、F′ 核对方向。整体转动魔方检查朝向。**陀螺仪转体转发** 默认开启，可随时关闭。转体不计步，关闭后仍可拧面跟转。
5. 出现断开时，先保存「查看连接摘要」，再在目标 App 刷新并重连。二阶图案不一致时，请复原实物并重新连接。二阶不提供写回或校准按钮。

<img src="docs/g2m-live.png" width="250" alt="GAN 转魔域模拟演示"> <img src="docs/two-reverse.png" width="250" alt="魔域转 GAN 模拟演示">

二阶双向均在主界面操作，使用 G2M 会话和收发流程。魔域转 GAN 的反向处理由本项目新增。已转发数量来自中转手机的蓝牙回调，目标 App 上的图案和转体效果请另行核对。页面中的图片均为模拟演示。[查看二阶实现和验证范围](docs/two-engine.md)

## 三阶连接

三阶可以在 GAN、魔域和奇艺之间尝试六种跨品牌组合。以 GAN 转奇艺为例，按下面四步连接。

1. **在安卓手机上安装。** 下载 APK，从浏览器的下载列表或文件管理的「下载」文件夹里打开，按提示安装。如果下载的是 ZIP，请先解压，再打开里面的 APK。打开蓝牙，允许「附近设备」权限。Android 8 至 11 还需开启定位并授权。
2. **连上手里的魔方。** 先在其他 App 里断开魔方。在 CubeBridge Mobile 里选「三阶」，魔方选 GAN，App 选奇艺。点「搜索附近魔方」，拧两下唤醒实物，核对尾号，点「连接这只魔方」。
3. **在另一台设备上连接。** 等中转手机显示「广播已开启」，记下虚拟魔方的名字。在另一台设备的 Smart Player Pro 里搜索这个名字并连接。
4. **拧一下，看画面跟不跟。** 手机显示「已订阅」后，在练习页试试 R、R′、U、U′。每一步都应跟转，最后回到开始时的图案。

三阶除奇艺转 GAN 兼容方案外，可以选择**标准**或**极速**。前者逐步发出动作，后者在有积压时使用历史字段合并。练习时请核对目标端是否正确记录每一步。若图案偏离，先把实物六面复原、停手两秒，再按「复原同步」的确认提示操作。三阶标准模式可在有实际姿态数据时手动试发，目标 App 是否显示取决于型号和版本。

### 三阶组合与测试状态

| 实物 | 魔方星球 | WCU CUBE | Smart Player Pro |
| --- | --- | --- | --- |
| 魔域 WCU_MY3 系列 | 转译待测 | 直连 | 转译待测 |
| GAN Gen2 / 3 / 4 | 直连 | 转译待测 | 转译待测 |
| 奇艺 QY-QYSC 系列 | 转译待测 | 转译待测 | 直连 |

同品牌请直接从官方 App 连接实物。首次使用默认三阶。手机按阶数和来源品牌分别标记上次同步成功的设备，仍需手动点选。需要更换实物可直接点“断开并换一只”。

## 换一只魔方

1. 点 **断开并换一只**。旧连接和重连任务会停止，手机停止广播并搜索附近魔方。只想断开请点 **停止并释放蓝牙**。
2. 唤醒想用的魔方。列表显示扫描到且可识别的二、三阶魔方。同名设备按地址分开，核对尾号、品牌和阶数后再连接。信号强弱仅供参考。同名同尾号时会显示更长的尾号，必要时增加序号。
3. 需要跨品牌或换阶数时，先点 **切换组合**，核对后再点 **连接这只魔方**。需要其他目标 App 可返回选择。双设备模式下，平板也要重新连接。

## 测试提示

请在练习模式测试。不要通过虚拟魔方绑定账号或升级固件。部分手机改蓝牙名时会同步修改设备名，停止后请核对原名。强制退出后可重新打开应用以尝试恢复。排查问题时请遮挡个人信息和设备地址。

### 三阶 GAN i4 转奇艺 Smart Player Pro

第一次先保留原名，在奇艺设备列表里搜索。搜不到时，点中转手机的「临时改名并重新广播」并确认。连接后做 R、R′，确认每步都能跟转。再整颗转动魔方，观察手机「空间姿态」的帧数。确认能持续收到数据后，可在练习页开启试发。请分别反馈面转动、整方朝向、停止转译后蓝牙名是否恢复。详见[连接复测](docs/retest.txt)。

### 三阶 GAN 转 WCU CUBE

安卓中转手机覆盖安装后，选三阶、GAN、WCU CUBE，先用原来的 A 或 B 方案。另一台设备在 WCU 里连接虚拟魔方。能连上就不需要改蓝牙名。操作和复测步骤见 [连接复测](docs/retest.txt)。

- **WCU 通知等待中**　请短暂停手。系统明确未受理的通知会稍后按顺序重试。已受理的转动不会重复发送。单次回调报错时尝试补发当前图案，无法补回完整计时记录。
- **正在重读三阶图案**　若 GAN 漏步且无法补齐，手机会在原连接上暂停转发，最多重读三次。恢复后请核对两端图案，漏掉的动作不补算。
- **WCU 已断开**　先复制连接摘要。手机已恢复广播时，在 WCU 里重连。若手机仍显示“WCU 已订阅”，可点 **只重开 WCU 广播** 并确认。手机保留实体连接和步数，另一台设备需重新连接。仅在异常时使用。

<img src="docs/my32.png" width="265" alt="三阶 GAN 转 WCU，转动通知计数与单独重开广播入口，模拟界面">

[三阶快拧说明](docs/speed.md) · [姿态协议及验证](docs/gyro-protocol.md) · [GAN 型号资料](docs/gyro-gan.md) · [魔域与奇艺型号资料](docs/gyro-moyu-qiyi.md)

## 来源与版本核对

**CubeBridge Mobile · Android 版移植与开发　z的三次方（[zzz-cuber](https://github.com/zzz-cuber)）**

CubeBridge 主程序基于 CubeBridge3 开源项目开发，遵循 GNU GPL v3（GPL-3.0-only）。授权集成的 G2M Bridge V1.1 由 hjleva 开发，详见 [G2M 原作者和集成范围](licenses/G2M-Bridge.txt)。原项目版权、协议参考和修改说明见[来源与许可](THIRD_PARTY_NOTICES.md)。本项目独立开发，与各品牌及官方 App 无隶属关系。

安装后打开「关于作者、签名与开源许可」核对版本。原发布证书 SHA-256 为 `3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7`。

- 本次发布的 APK SHA-256 为 `e25985ab61c509ad1708cb0380cd02ef696623161a6c7bb03f42f7d3aa3ec232`。
- [下载离线核对页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-apk-check.html)，用浏览器打开并选择 APK。文件只在本机读取。也可以对照 [全部附件的 SHA-256](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/SHA256SUMS.txt) 核验下载文件。
- 单独下载 [安装说明](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-quickstart.txt) · [奇艺 SC 复测说明](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-sc-gan.txt) · [二阶 G2M 指南](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-g2m-guide.txt) · [连接复测](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-retest.txt) · [陀螺仪速查表](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.14/CubeBridge-Mobile-0.2.0-beta.14-gyro-guide.html)。

## 二阶代码与测试

- g2m/BridgeProtocol.kt 保留 hjleva 的原文件。G2mForward.kt 提取原版 GAN 251 UI 处理，G2mSession.kt 对接主界面和前台服务。
- g2m/G2mReverse.kt 与 G2mRadio.kt 实现反向图案、动作、姿态和双端蓝牙会话。旧二阶蓝牙驱动已移除，参考编解码器仅保留在 tests 供离线比对。
- 运行 `./qa/g2m/ble/run.ps1` 可复测两个方向的 Android 蓝牙回调。实机测试请参考 [二阶操作与复测](docs/g2m.txt)。

## 从源码构建

在 Windows 的 PowerShell 中使用 JDK 17 或更新的完整 JDK、Android SDK Platform 35 和 Build Tools 35.0.0，指定 JAVA_HOME 与 ANDROID_HOME。若安装目录不同，可给 build.ps1 传入 -JdkBin、-AndroidJar 和 -BuildTools 三个绝对路径。CubeBridge 使用 Java 8 语言级别，G2M 使用 Kotlin 2.0.21，JVM 目标 17。最低 API 26，目标 API 35。首次构建从 Maven Central 获取 Kotlin 编译依赖，脚本按 g2m/dependencies.txt 核对 SHA-256。可用 -KotlinCache 指定已缓存这 8 个 JAR 的文件夹进行离线构建，默认缓存在 %LOCALAPPDATA%/CubeBridgeBuild/kotlin-2.0.21。手机上无需下载额外组件。

~~~powershell
.\build.ps1 -Test
~~~

脚本用 aapt2、javac、Kotlin 编译器、D8、zipalign 和 apksigner 构建。APK 在 release 中。-Test 执行 tests 下主机回放，包括独立参考帧、八条跨品牌组合和本机核对，并运行 qa/g2m/G2mTests.java 的原版协议测试。运行 .\qa\ble\run.ps1 可用 JDK 和模拟蓝牙回调分别测试实体与广播两端。模拟类不进入 APK。前端另可在有 Node.js 和 Playwright Chromium 的环境中运行 node qa/ui-check.cjs。可用环境变量 CB_BROWSER 指向本机的 Chromium。

首次构建会将新生成的签名材料单独存放于当前 Windows 用户主目录 .cubebridge-mobile，口令按 Windows 用户保护。请自行妥善保管，不随分发包提供。其他电脑重建默认采用不同签名，无法直接覆盖已安装的原测试版。

CubeBridge 主程序按 GPL-3.0-only 分发。G2M Bridge V1.1 保留 hjleva 的署名和授权说明，详见 [第三方来源](THIRD_PARTY_NOTICES.md)。本版的自动化检查尚未覆盖手机、实体魔方和原厂 App 的完整实测。
