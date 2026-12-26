# 来源与许可

**CubeBridge Mobile Android 版移植与开发：z的三次方**（GitHub 账号 zzz-cuber）

本次修改（2026-12-26）为 GAN 251 UI 与 MY22 独立重写二阶实体连接、状态核对、双向虚拟设备和通知队列，新增二阶断开摘要及回归测试。互操作行为对照了魔友提供的 G2M Bridge V1.1 及其说明。功能在本项目中独立实现，未引入该软件的代码或资源。原发布版本由 zzz-cuber 账号在项目 Releases 页面提供。

本版为 0.2.0-beta.9 测试版（构建 12）。原始发布地址为 https://github.com/zzz-cuber/CubeBridge-Mobile 。

欢迎魔友分享与改进。请保留原有版权、署名和许可信息。发布修改版时，请注明修改内容、日期和实际发布者，请勿冒充原作者发布。

本程序沿用 CubeBridge3 的 GPL-3.0-only 许可。原项目版权声明为 Copyright (C) 2026 The cubebridge authors。此分发版是面向 Android 的修改版本，修改包括将协议与状态逻辑移植到 Java，增加手机蓝牙服务、单机核对、本地控制台和模拟测试。许可正文见 LICENSE。

原项目协议资料参考包括 [csTimer](https://github.com/cs0x7f/cstimer)、[gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth)、[smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth)。本 APK 不含这些项目的独立应用或厂商 App。产品名和品牌名仅用于说明兼容目标。

构建依赖 JDK 与 Android SDK。运行依赖 Android 系统 WebView、系统蓝牙和标准 Java 加密接口。构建工具本身不随包分发。

本项目为独立的兼容性测试，与上述魔方厂商及 App 没有隶属关系。

## 二阶互操作资料与修改说明

本次 Android 版新增独立的二阶角块状态、MY22 与 GAN 251 UI 输入及虚拟输出、两条单机回放路径、复原确认和会话校准。下列资料用于实现互操作与测试。

- [smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47) 的 MY22 状态、历史及公开回放，GAN 251 UI 配置和校验向量。保留 [MIT 声明](licenses/smartcube-web-bluetooth.txt)。
- [gan2x2ui](https://github.com/thomaslekieffre/gan2x2ui/blob/4024e8d2367ec36f4830293c5d8f861b72dc42cb/docs/PROTOCOL.en.md) 的 GAN 251 UI 设备说明、指令和三轴限制。保留 [MIT 声明](licenses/gan2x2ui.txt)。
- [csTimer](https://github.com/cs0x7f/cstimer/pull/551) 的设备识别与动作处理讨论，以及 [gan-sdk-ts 的 Gen4 文档](https://github.com/vo0ov/gan-sdk-ts/blob/41ead2a5c5e2f07b2e1d9f907716be4435fbaff4/docs/cube-protocols.md#L227-L275) 用于核对报文结构。打包时不包含这些项目的应用、设备录制或运行库。

姿态字段与公开录制参考 [smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47)、[gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth/tree/65173e2cdd0fa38ef384f237f6da8d76c177ed1e) 和 [WeiLong V10 AI 协议记录](https://github.com/lukeburong/weilong-v10-ai-protocol)。本版自行实现 Java 姿态读写，公开回放数据不随程序分发。姿态试发为实验功能，未经厂商确认。
