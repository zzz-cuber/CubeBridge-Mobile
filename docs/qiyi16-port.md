# 三阶 GAN、魔域转奇艺 Smart Player Pro

CubeBridge Mobile beta.16 · 2026-12-26 · 移植与安卓适配由 z的三次方完成。

[QiyiBridge.java](../src/cn/cubebridge/mobile/QiyiBridge.java) 负责三阶虚拟奇艺魔方。它接收实体图案、步法、时间、电量和可选的姿态样本。蓝牙订阅和发送队列由 Virtual 管理，实体写回仍须用户确认。模块按 GPL 第 3 版分发。

## 移植来源

- **Alex Beng** 的 [General-cube Adapter Nexus](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e) 使用 MIT 许可。原作版权为 Copyright (c) 2026 Alex Beng。保留了[完整许可](../licenses/Alex-Beng-MIT.txt)和源码内的许可声明。
- 根据 [shared/src/protocol.rs](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/shared/src/protocol.rs#L1031-L1156) 的 build_full_qiyi 和 build_move_qiyi 移植握手载荷、转动码、时间换算、当前图案与历史转动的组合。面贴位置顺序为 URFDLB，颜色和动作索引按 LRDUFB 排列。沿用 Wire 的图案打包和消息编解码。
- [emu/src/ble.rs 的转动路径](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/emu/src/ble.rs#L898-L924) 用当前真实图案构造动作帧，省去每步额外的握手和重复绘制。[控制消息处理](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/emu/src/ble.rs#L504-L526) 中的确认包不再触发应答。通用模拟接口中用于占位的复原图案没有移入。
- 结合本项目早期 CubeBridge3 的 main/qy_proto.c 和 main/qiyi_gatt.c 实现 SC 的历史布局、复原回显保护。原声明为 Copyright (C) 2026 The cubebridge authors，GPL 第 3 版。[bazingamc](https://github.com/bazingamc/cubebridge/tree/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475) 和 [douduidou](https://github.com/douduidou/cubebridge/tree/06d8d383b1c0b4c279aa11c93dcafeacee08a79d) 的公开网关将奇艺用作实体输入。这里仅对照了接收逻辑，未从两者取得虚拟奇艺输出实现。

## 安卓适配与验证边界

- 每步提交 1 个含当前图案的 96 字节通知，内部有效长度为 94。保留 SC 的 11 条既往动作，按从新到旧排列，空槽填 FF。当前动作单列，复原标志随图案计算，电量取最近一次有效读数。初始、查询和确认消息各为 48 字节。可对照 [poliva 的奇艺接收实现](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/smartcube/protocols/qiyi.ts)。
- 虚拟时钟按每秒 1,600 个单位换算。半转拆为两步，时间戳最少相差一个单位，下一次有足够间隔时抵消补入的时间。换一只魔方或重新订阅后不继承旧历史。姿态使用原有 Attitude 与 Wire 的独立消息，能否显示取决于接收 App。
- 仅处理现有 Wire 能完整校验的 FE 控制帧。上游对 FC 4C 08 消息的直接赋值、绑定和其他未验证命令没有移植。在新的转动开始后若收到晚到的复原图案回显，返回最新状态。真正的复原请求会交给界面确认，验证实体回读后才发送确认。保留现有项目的用户确认流程。
- Alex Beng 的源码注释记录了对 App 面向、顺逆方向和重复刷新的观察。它属于作者报告，无法证明当前安卓中转手机与 Smart Player Pro 的版本组合可用。
- [QiyiBridgeTests.java](../tests/cn/cubebridge/mobile/QiyiBridgeTests.java) 在 JVM 模拟 GAN Gen2、GAN Gen4、魔域 MY32 三种来源，分别以每秒 20 步输入 1,200 步。模拟接收端分别每 1、6、12 步收到一次最新动作通知，逐步核对方向以及交付时的图案。三组共 3,600 步通过。每 12 步交付一次用于验证历史容量上限。另测复原确认、半转中途复原、姿态、时钟回绕、错误消息和重连。以上均为软件测试，不代表手机蓝牙吞吐量或官方 App 已通过实测。
