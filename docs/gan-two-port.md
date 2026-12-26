# 三阶 GAN Gen2 输出模块与上游来源

2026 年 12 月 26 日，CubeBridge Mobile 的 z的三次方将下列开源项目中的部分 C 代码移植为 [GanTwo.java](../src/cn/cubebridge/mobile/GanTwo.java)。上游版权声明为 Copyright (C) 2026 The cubebridge authors。该文件按 [GNU GPL 第 3 版](../LICENSE) 分发，不提供担保。

## 移植范围

| 项目和固定版本 | 这次采用的部分 |
| --- | --- |
| [bazingamc/cubebridge](https://github.com/bazingamc/cubebridge/tree/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475/main) | 参照 `gan_proto.c` 移植硬件、电量、实时步和指令分发。按 `cube_state.c` 的虚拟魔方逻辑更新图案和八位步序号。转动帧最多含七步，以最新步填充未使用的槽位，半转依次产生两个四分之一转。 |
| [douduidou/cubebridge](https://github.com/douduidou/cubebridge/tree/06d8d383b1c0b4c279aa11c93dcafeacee08a79d/main) | 移植 `gan_profile.c` 的 iCarry、i3 两种设备信息，以及 `gan_proto.c` 的双四元数姿态布局和帧尾标记。姿态使用手机收到并归一化的真实样本。没有角速度数据时角速度字段为零。 |

Gen2 使用项目已有的 Cube、Wire 和 Attitude 接口处理魔方模型、图案快照、标准编解码和姿态量化。没有将 ESP32 固件或第三方安装包嵌入安卓程序。

## 对照来源

本模块用 [CadenAlgo 的 Windows 项目](https://github.com/CadenAlgo/moyuconnectgan/blob/8082e366a0679f97c38df3fbc62fbffcb358ba76/src/GanBridgeProbe/GanGen2/GanNotifications.cs) 对照设备信息、七步窗口和图案字段，用 [afedotov 的接收端](https://github.com/afedotov/gan-web-bluetooth/blob/65173e2cdd0fa38ef384f237f6da8d76c177ed1e/src/gan-cube-protocol.ts) 校核硬件与姿态消息的类别。GanTwo.java 没有复制这些 C# 或 TypeScript 源码。其他模块的来源见 [第三方说明](../THIRD_PARTY_NOTICES.md)。

## Android 适配差异

- iCarry 设备信息报告 GAN356iC，硬件 1.1，固件 1.0，姿态能力位关闭。保留手动试发姿态的能力，目标 App 是否展示需实测。
- i3 使用 GANi30rb，硬件 1.0，固件 1.0，姿态能力位开启。上游按实物广播名称推测了八字节硬件型号，仍属实验配置。和 douduidou 原版的特殊应答不同，本版将两种型号的硬件信息统一放在 mode 5，mode 1 只传姿态，避免接收端将文字当作方向数据。
- 转动历史使用独立循环缓冲区，实时帧仍含七个槽。沿用 CubeBridge Mobile 已有的历史查询，最多返回 28 个转动码或 9 个时间间隔。首次转动、同一毫秒拆出的半转和时间回退后使用 1 毫秒的最小间隔，最大间隔为 65535 毫秒。
- 订阅开始时以当前图案为基准，清空上一次订阅或尚未订阅时的转动历史。图案修正后不跨越修正点补步。更换虚拟设备标识时新建独立会话，仅保留图案、电量和选用的型号。
- 只有已初始化且完整匹配的复原请求才会上交确认。接收指令本身不会改动实体或虚拟图案。

## 验证范围

[GanTwoTests.java](../tests/cn/cubebridge/mobile/GanTwoTests.java) 在电脑上分别模拟 iCarry、i3，每种型号以每秒 20 步连续输入 1200 步，按每六步只向模拟接收端交付最后一个通知的方式验证历史恢复。另测设备信息、双四元数、半转、八位序号回绕、历史失效、复原确认、重连和更换标识。

这些测试只验证软件内部可重现的行为。它们没有连接真实魔方星球，不能证明新模块已解决特定手机的跟转问题。
