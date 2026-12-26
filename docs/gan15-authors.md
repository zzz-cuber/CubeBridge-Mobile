# 三阶转魔方星球 · 原作者与移植清单

CubeBridge Mobile 0.2.0-beta.15 开发记录　｜　2026 年 12 月 26 日　｜　Android 移植与集成　[z的三次方](https://github.com/zzz-cuber)

以下记录 beta.15 阶段的适配范围。bazingamc、douduidou、Alex Beng 的部分实现已移植到 Java。CadenAlgo 的 Windows 桥接流程已按安卓接口重新实现。三阶转魔域和转奇艺的后续改动见 [beta.16 适配记录](routes16.md)。

本次涉及三阶魔域转魔方星球、三阶奇艺转魔方星球。中转手机仍使用 CubeBridge 的操作界面。设备接收和其他转译路径保持原有实现。以下记录的是开发来源，跟转效果仍需在实际设备的练习页核对。

## 一、本次新采用的四个项目

### 1. [bazingamc](https://github.com/bazingamc)　·　GAN Gen2 基础输出

- [cubebridge 原作](https://github.com/bazingamc/cubebridge/tree/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475)　·　[GPL-3.0](https://github.com/bazingamc/cubebridge/blob/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475/LICENSE)　·　[B 站原理介绍](https://www.bilibili.com/video/BV1ghY76QEZT/)
- 将 main/gan_proto.c 和 main/cube_state.c 中的部分设备应答、步序号、最近转动记录及状态更新逻辑移植到 [GanTwo.java](../src/cn/cubebridge/mobile/GanTwo.java)。保留原有版权声明，沿用 CubeBridge 的魔方模型、蓝牙服务和复原确认。
- [Gen2 修改说明](gan-two-port.md) · 上游的[连接反馈](https://github.com/bazingamc/cubebridge/issues/1)

### 2. [douduidou](https://github.com/douduidou)　·　iCarry、i3 设备资料与姿态

- [cubebridge 衍生项目](https://github.com/douduidou/cubebridge/tree/06d8d383b1c0b4c279aa11c93dcafeacee08a79d)　·　[GPL-3.0](https://github.com/douduidou/cubebridge/blob/06d8d383b1c0b4c279aa11c93dcafeacee08a79d/LICENSE)　·　[上游来源](https://github.com/douduidou/cubebridge/blob/06d8d383b1c0b4c279aa11c93dcafeacee08a79d/THIRD_PARTY_NOTICES.md)
- 从 main/gan_profile.c 和 main/gan_proto.c 移植两种设备资料、双四元数姿态布局和帧尾标记到 [GanTwo.java](../src/cn/cubebridge/mobile/GanTwo.java)。安卓版本分别处理设备信息和姿态。两份 cubebridge 代码的共同上游是 bazingamc。

### 3. [Alex Beng（Alex-Beng）](https://github.com/Alex-Beng)　·　GAN Gen4 兼容输出

- [General-cube Adapter Nexus](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e)　·　[MIT 许可及署名](../licenses/Alex-Beng-MIT.txt)
- 将 shared/src/protocol.rs 与 proxy/src/server.rs 的部分请求识别、应答、图案、实时动作和历史处理移植到 [GanFour.java](../src/cn/cubebridge/mobile/GanFour.java)。保留 Copyright (c) 2026 Alex Beng 和完整 MIT 文本。输入和虚拟输出分开的设计也参考了原作。没有移植 ESP32 硬件配置、控制网页或计时盒。
- [Gen4 修改说明](gan-four-port.md)

### 4. [CadenAlgo](https://github.com/CadenAlgo)　·　Windows 桥接流程的安卓适配

- [moyuconnectgan 的 Program.cs](https://github.com/CadenAlgo/moyuconnectgan/blob/8082e366a0679f97c38df3fbc62fbffcb358ba76/src/GanBridgeProbe/Program.cs)　·　[GPL-3.0](https://github.com/CadenAlgo/moyuconnectgan/blob/8082e366a0679f97c38df3fbc62fbffcb358ba76/LICENSE)　·　[该项目注明的上游来源](https://github.com/CadenAlgo/moyuconnectgan/blob/8082e366a0679f97c38df3fbc62fbffcb358ba76/THIRD_PARTY_NOTICES.md)
- 采用 Windows 项目的订阅启动顺序、会话状态和本机广播标识处理思路，在 [GanBridge.java](../src/cn/cubebridge/mobile/GanBridge.java) 与 [Virtual.java](../src/cn/cubebridge/mobile/Virtual.java) 中按安卓蓝牙服务重新实现。GanNotifications.cs 只用于核对 Gen2 字段。实际蓝牙广播地址仍由安卓系统管理。
- **单独归档的同作者项目**　[魔域连 GAN 安卓改版](https://github.com/CadenAlgo/moyuconnectganapp/tree/8d7159f9d8a612be94767183b52a6fd91fed9912) 只见说明和 [v0.16 发布附件](https://github.com/CadenAlgo/moyuconnectganapp/releases/tag/v0.16)，未见完整源码或明确的源码许可。没有移植该 APK，也没有集成其资源、安装包或证书。

## 二、已集成、仅对照或仅归档的项目

| 作者与项目 | 实际关系 |
| --- | --- |
| [hjleva（碧绿小兔）](https://github.com/hjleva) · [G2M Bridge V1.1](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7) · [B 站开源公告](https://www.bilibili.com/video/BV15HHw6pEbX/) | 已有二阶模块，沿用此前作者授权和非商业学习研究说明。详见[二阶集成记录](../licenses/G2M-Bridge.txt)。 |
| [Andy Fedotov（afedotov）](https://github.com/afedotov) · [gan-web-bluetooth](https://github.com/afedotov/gan-web-bluetooth/tree/65173e2cdd0fa38ef384f237f6da8d76c177ed1e)（MIT） | 用接收端逻辑核对消息类型及历史请求。未移植 TypeScript 源码。 |
| 同一作者的 [gan-cube-sample](https://github.com/afedotov/gan-cube-sample/tree/4bf0e31062be9a2952fe5d70abfb4d9a9eb3841f)（MIT） | 仅归档为浏览器对照工具，未集成到 APK。 |
| [Pau Oliva（poliva）](https://github.com/poliva) 与 Andy Fedotov · [smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47)（[MIT](../licenses/smartcube-web-bluetooth.txt)） | 此前使用的公开录制与向量，继续用于校核奇艺 SC、GAN i4。未将整套录制随 APK 分发。 |

本轮归档的八个仓库中，四个用于新移植或流程适配，一个是原有二阶模块，一个用于接收端对照，另外两个仅存档。最后一行的 smartcube-web-bluetooth 属于此前已有的资料。其他历史来源和构建依赖见[第三方声明](../THIRD_PARTY_NOTICES.md)。


列出项目和参考范围不表示原作者参与了 CubeBridge Mobile 的兼容性测试或对本版本作出背书。
