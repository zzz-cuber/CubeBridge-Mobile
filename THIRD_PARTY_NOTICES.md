# 来源与许可

**CubeBridge Mobile 0.2.0-beta.28 · 魔友测试版**

Android 版移植与开发由 **z的三次方**（[zzz-cuber](https://github.com/zzz-cuber)）完成。项目主页为 [zzz-cuber/CubeBridge-Mobile](https://github.com/zzz-cuber/CubeBridge-Mobile)。本文件记录 2026 年 12 月 30 日的修改。可在[项目发布页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.28)核对版本和附件。

## beta.28 · 三阶转魔方星球的逐包日志

z的三次方增加可选的单轮 GATT 日志、连接尝试标记、收发与回调关联、文本导出及离线核对。记录范围为本程序的三阶转魔方星球路径，默认关闭。本版沿用下方列出的作者署名与许可。对照 [hjleva 的 G2M Bridge V1.1](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7) 区分订阅、初始图案回复和面转，未把 WCU 指令加入 iCarry 协议。未包含个人日志、原厂应用或第三方安装包。

## beta.27 · iCarry 发送顺序与停止回执

z的三次方在魔域三阶转 iCarry 路线上加入「开发板顺序」和「兼容补图」，调整订阅时的发送次序、直接读取、面转间隔和同一连接重新订阅时的历史处理。三阶转译停止时检查 Android GATT 服务的断开回调，新增超时、异常及重连测试。本版沿用下方列出的上游项目、许可和作者署名。开发板顺序为本项目的 Android 实现，逐包核对使用合成输入，原厂应用和实机无线链路仍需另测。

## beta.26 · 面转通知核对与设备兼容

z的三次方在既有三阶 BLE 服务增加了 GAN 通知特征、帧类型、面、方向和连续步号核对，调整 iCarry 启动与静置时序。在二阶 G2M 集成层和反向适配层关闭姿态转发与空闲姿态包。保留 hjleva 的 G2M Bridge V1.1 原作署名及许可，当前调整属于 CubeBridge Mobile。参考 [bazingamc 的 ESP32 网关](https://github.com/bazingamc/cubebridge)、[douduidou 的分支](https://github.com/douduidou/cubebridge)、[gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth) 和 [csTimer](https://github.com/cs0x7f/cstimer) 的公开资料。没有捆绑原厂应用、网站或实物录制数据。

### 四步核对、小窗和原生简易界面

z的三次方在现有服务上增加了四步核对、Android 系统画中画和原生简易界面。核对过程只观察使用者实际转动、图案和中转端的发送回调，最终结果由使用者对照原厂练习页确认。原生简易界面共用原连接、设备选择和复原确认逻辑。二阶沿用 hjleva 的 G2M Bridge V1.1 和下列适配。新增测试使用模拟设备和合成数据，不代表任何原厂认可或赛事准入。

## beta.24 · 复原同步与奇艺面转动

z的三次方在 hjleva 原作 G2M Bridge V1.1 的二阶接入层增加了带确认的双向复原、实体状态回读与请求分类。三阶转 Smart Player Pro 固定使用奇艺 SC，停发姿态。新增操作说明与模拟回归。未引入新的第三方运行库，未随包分发原厂 App、分析样本或私聊资料。

## beta.23 · 三阶首次直连

z的三次方为奇艺和魔域三阶转魔方星球调整了首次广播、重连与型号切换，增加了本机偏好、界面引导和公开广播字段的模拟接收测试。本版沿用原有协议实现，未新增第三方运行库或原厂 App 文件。二阶 G2M Bridge V1.1 原作者 hjleva，其他原作、许可和修改范围见下文。

## beta.22 · 三阶广播记忆与常用协助

z的三次方为奇艺、魔域转魔方星球增加了本机记录、恢复广播、用户可选的前台协助和对应测试。使用 Android 系统蓝牙接口和 Java 标准库。未新增第三方运行库。已移植的主程序、三阶协议来源以及二阶 G2M Bridge V1.1 原作者 hjleva 的署名与许可继续适用。

## beta.21 · 简洁版与全面版

z的三次方新增两种界面、本机偏好记忆和界面切换测试。两种界面共用 beta.20 的三阶转译服务和二阶 G2M Bridge V1.1（原作者 hjleva）。未新增第三方运行库。

## beta.20 · 三阶收发与连接重构

z的三次方将三阶的实体转动整理、订阅初始化、发送排队、姿态调度与分阶段诊断分开实现，新增广播复查、只重开魔方星球目标端及乱序和速拧模拟。沿用下列品牌协议适配和署名。二阶继续使用 hjleva 的 G2M Bridge V1.1 及原有反向适配。本版没有引入新的第三方运行库。新增的独立读取测试和公开录制回放仅用于验证，不随 APK 运行。

## beta.19 · 奇艺计时兼容

z的三次方依据自己此前的 [qybridge 开发板项目](https://github.com/zzz-cuber/qybridge/tree/a61161ec45edbe7beb01343fa31650702d2c7323) 的实测记录、[奇艺动作帧](https://github.com/zzz-cuber/qybridge/blob/a61161ec45edbe7beb01343fa31650702d2c7323/main/qy_codec.c#L103-L124)和当前安卓实现调整了三阶通知策略、时间戳、后台核对、计时选项与测试。该开发板仓库附有 [GPL 第 3 版许可](https://github.com/zzz-cuber/qybridge/blob/a61161ec45edbe7beb01343fa31650702d2c7323/LICENSE)。开发板代码仅在本地用于生成合成测试的对照结果，未作为新运行依赖加入 APK。保留下列原作者、移植来源与许可。测试包不包含原厂客户端代码、安装包或用户资料。

## beta.18 · 三阶奇艺计时与广播核对提示

本次由 z的三次方调整奇艺逐步通知、订阅初始图案、蓝牙诊断和核对提示。沿用下列模块与许可。新增模拟接收端仅用于测试。未加入厂商 App 或额外运行依赖。

## beta.17 · 三阶跟转和空间姿态

本版由 z的三次方在现有移植基础上修改 Android 连接、实时信息、姿态检测、通知调度和诊断，保留下列来源与署名。依据见[三阶互通核对](docs/routes17.md)。魔方星球、WCU CUBE、Smart Player Pro 的安卓包仅用于本地互操作核对，本测试包不含各厂商 APK、反编译代码或应用素材。

测试调用 [poliva / smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47) 的公开录制和独立客户端。归属与许可随上游。源码包仅提供本项目的测试适配器和复测指引，不打包外部驱动、录制或其依赖。

## beta.16 · 三阶转奇艺、转魔域

本次更新四个方向的虚拟魔方输出，沿用 CubeBridge 的操作界面、实体输入、蓝牙发送队列和复原确认。具体来源及移植范围见[四条路径与作者](docs/routes16.md)。

- **GAN、魔域 → 奇艺 Smart Player Pro**　[QiyiBridge.java](src/cn/cubebridge/mobile/QiyiBridge.java) 移植了 [Alex Beng 的 GAN](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e) 中的部分奇艺握手、实时图案和动作处理。Copyright (c) 2026 Alex Beng，[MIT 许可](licenses/Alex-Beng-MIT.txt)。历史布局与复原回显保护沿用 CubeBridge3 的 qy_proto.c 和 qiyi_gatt.c。Copyright (C) 2026 The cubebridge authors，GPL 第 3 版。详见[奇艺移植说明](docs/qiyi16-port.md)。
- **GAN、奇艺 → 魔域 WCU CUBE**　[MoyuBridge.java](src/cn/cubebridge/mobile/MoyuBridge.java) 参考 [hjleva（碧绿小兔）的 G2M Bridge V1.1](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7) 的 MY32 图案、五步转动包、查询和姿态处理，用 Java 重写三阶输出。以 [bazingamc 的接收实现](https://github.com/bazingamc/cubebridge/blob/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475/main/cube_client.c#L488-L578) 核对动作序号、面序及姿态开关。三阶改写和分发范围待与 hjleva 确认。详见[魔域适配说明](docs/moyu16-port.md)和 [G2M 署名与授权记录](licenses/G2M-Bridge.txt)。

## beta.15 起沿用 · 三阶魔域、奇艺转魔方星球

以下为三阶魔域、奇艺转 GAN 的虚拟魔方输出及会话处理来源。

| 原作与固定版本 | 采用范围 | 原作许可 |
| --- | --- | --- |
| [bazingamc/cubebridge](https://github.com/bazingamc/cubebridge/tree/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475) | 将 gan_proto.c、cube_state.c 中的部分 GAN Gen2 设备应答、实时动作、状态和步序处理移植到 GanTwo.java。 | GPL-3.0 |
| [douduidou/cubebridge](https://github.com/douduidou/cubebridge/tree/06d8d383b1c0b4c279aa11c93dcafeacee08a79d) | 在上述原作基础上，将 gan_profile.c、gan_proto.c 中的 iCarry、i3 设备资料和姿态帧布局移植到 GanTwo.java。 | GPL-3.0 |
| [Alex Beng 的 General-cube Adapter Nexus](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e) | 将 shared/src/protocol.rs 与 proxy/src/server.rs 的部分 Gen4 请求分类、响应分发、图案、转动和历史逻辑移植到 GanFour.java。参考 proxy 的输入与输出分离设计。 | [MIT](licenses/Alex-Beng-MIT.txt) |
| [CadenAlgo/moyuconnectgan](https://github.com/CadenAlgo/moyuconnectgan/tree/8082e366a0679f97c38df3fbc62fbffcb358ba76) | 参考 Windows 端 Program.cs 的订阅启动顺序、会话状态及本机广播标识处理思路，在 GanBridge.java 和 Virtual.java 中按 Android 蓝牙接口实现。GanNotifications.cs 用于核对 Gen2 字段。 | GPL-3.0 |

两个 cubebridge 项目的版权声明为 Copyright (C) 2026 The cubebridge authors。Alex Beng 原作的版权声明为 Copyright (c) 2026 Alex Beng，完整 MIT 文本保留在 GanFour.java 和 Alex-Beng-MIT.txt 中。CadenAlgo 的 Windows 项目也注明采用了 bazingamc 的部分成果，详见其[第三方声明](https://github.com/CadenAlgo/moyuconnectgan/blob/8082e366a0679f97c38df3fbc62fbffcb358ba76/THIRD_PARTY_NOTICES.md)。

本版未集成 CadenAlgo 的魔方星球改版 APK、Windows 安装包、证书或第三方固件。安卓蓝牙广播由系统管理。各项目的公开许可和本次采用的部分见源码包内的[作者与移植清单](docs/gan15-authors.md)、[Gen2 移植说明](docs/gan-two-port.md)与 [Gen4 移植说明](docs/gan-four-port.md)。列出来源不表示作者已对本版作出单独授权、参与测试或认可兼容性。

## 二阶 G2M Bridge

本版将经授权的 **G2M Bridge V1.1** 用于二阶转译。原作者 **hjleva**，来自 [hjleva/G2M-Bridge](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7)。CubeBridge Mobile 界面整合及魔域二阶转 GAN 的反向适配由 **z的三次方** 完成。

g2m/BridgeProtocol.kt 保留上游原文件。G2mForward.kt 从原程序提取 GAN 251 UI 转 WCU 的处理流程，接入主界面选择列表、独立蓝牙线程、姿态开关、图案读取及转动历史处理。G2mSession.kt 负责会话和方向选择。G2mReverse.kt、G2mRadio.kt 在 G2M 基础上实现反向协议和双端蓝牙收发。原作者说明见 g2m/README.upstream.md，集成说明见 licenses/G2M-Bridge.txt。

原作者已授权上述二阶集成。请遵循[原作者的非商业学习研究用途说明](g2m/README.upstream.md)。此前的授权记录未单独说明 beta.16 三阶改写的范围。对其他项目的授权范围请直接与原作者确认。CubeBridge 主程序的许可声明不代表原作者为 G2M 另行作出通用许可。

## 主程序与构建依赖

欢迎魔友分享与改进。请保留原有版权、署名和许可信息。发布修改版时，请注明修改内容、日期和实际发布者，请勿冒充原作者发布。

CubeBridge 主程序沿用 CubeBridge3 的 GPL-3.0-only 许可。原项目版权声明为 Copyright (C) 2026 The cubebridge authors。此分发版是面向 Android 的修改版本，修改包括将协议与状态逻辑移植到 Java，增加手机蓝牙服务、单机核对、本地控制台和模拟测试。许可正文见 LICENSE。

原项目协议资料参考包括 [csTimer](https://github.com/cs0x7f/cstimer)、[gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth)、[smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth)。本 APK 不含这些项目的独立应用或厂商 App。产品名和品牌名仅用于说明兼容目标。

构建依赖 JDK、Android SDK 和 Kotlin 2.0.21。运行依赖 Android 系统 WebView、系统蓝牙和标准 Java 加密接口。APK 内含 Kotlin 标准库 2.0.21（JetBrains 及贡献者），适用 Apache License 2.0，见 licenses/Kotlin-Apache-2.0.txt。构建工具本身不随包分发。

本项目为独立的兼容性测试，与上述魔方厂商及 App 没有隶属关系。

## 互操作资料与测试

二阶使用上文说明的 G2M 模块。下列资料用于核对协议行为和测试。

- [smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47) 的 MY22 状态、历史及公开回放，GAN 251 UI 配置和校验向量。三阶继续用奇艺 SC 与 GAN i4 的公开数据核对图案、动作和设备信息。保留 Pau Oliva 和 Andy Fedotov 的 [MIT 声明](licenses/smartcube-web-bluetooth.txt)。
- Andy Fedotov 的 [gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth/tree/65173e2cdd0fa38ef384f237f6da8d76c177ed1e)（MIT）用于核对接收端命令和消息类别。[gan-cube-sample](https://github.com/afedotov/gan-cube-sample/tree/4bf0e31062be9a2952fe5d70abfb4d9a9eb3841f)（MIT）作为独立接收演示归档。未将这两个项目的 TypeScript 代码或网页打包进 APK。
- [gan2x2ui](https://github.com/thomaslekieffre/gan2x2ui/blob/4024e8d2367ec36f4830293c5d8f861b72dc42cb/docs/PROTOCOL.en.md) 的 GAN 251 UI 设备说明、指令和三轴限制。保留 [MIT 声明](licenses/gan2x2ui.txt)。
- [csTimer](https://github.com/cs0x7f/cstimer/pull/551) 的设备识别与动作处理讨论，以及 [gan-sdk-ts 的 Gen4 文档](https://github.com/vo0ov/gan-sdk-ts/blob/41ead2a5c5e2f07b2e1d9f907716be4435fbaff4/docs/cube-protocols.md#L227-L275) 用于核对报文结构。打包时不包含这些项目的应用、设备录制或运行库。

姿态字段与公开录制还参考上文的 smartcube-web-bluetooth、gan-web-bluetooth 和 [WeiLong V10 AI 协议记录](https://github.com/lukeburong/weilong-v10-ai-protocol)。保留既有编解码及离线样本测试的来源说明。beta.26 不转译姿态，公开回放数据不随程序分发。
