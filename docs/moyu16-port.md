# 三阶 GAN、奇艺转魔域 WCU CUBE

CubeBridge Mobile 0.2.0-beta.16 · MY32 输出适配 · z的三次方

三阶 GAN 和奇艺共用独立的 [MoyuBridge.java](../src/cn/cubebridge/mobile/MoyuBridge.java)。它接收实体魔方的图案、动作、电量和可用的姿态数据，为 WCU CUBE 生成 `WCU_MY32` 通知。输入魔方的品牌由上游接收模块处理。二阶继续走自己的 MY22 流程。

## 原作者与借鉴范围

- [hjleva（碧绿小兔）](https://github.com/hjleva) 的 [G2M Bridge V1.1](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7) 是本次三阶输出的主要参考。按 [BridgeProtocol.kt 的设备和姿态应答](https://github.com/hjleva/G2M-Bridge/blob/d0496d137f6bde7da33d2f322a49b163c7f985f7/app/src/main/java/com/example/cubebridge/BridgeProtocol.kt#L282-L306)、[图案格式](https://github.com/hjleva/G2M-Bridge/blob/d0496d137f6bde7da33d2f322a49b163c7f985f7/app/src/main/java/com/example/cubebridge/BridgeProtocol.kt#L354-L370)、[五步转动包](https://github.com/hjleva/G2M-Bridge/blob/d0496d137f6bde7da33d2f322a49b163c7f985f7/app/src/main/java/com/example/cubebridge/BridgeProtocol.kt#L398-L412) 和 MainActivity.kt 的[转动处理](https://github.com/hjleva/G2M-Bridge/blob/d0496d137f6bde7da33d2f322a49b163c7f985f7/app/src/main/java/com/example/cubebridge/MainActivity.kt#L943-L1005)与[查询处理](https://github.com/hjleva/G2M-Bridge/blob/d0496d137f6bde7da33d2f322a49b163c7f985f7/app/src/main/java/com/example/cubebridge/MainActivity.kt#L1108-L1145)重写 Java 会话。保留[作者署名及既有集成说明](../licenses/G2M-Bridge.txt)和[原作非商业学习研究说明](../g2m/README.upstream.md)。此前二阶集成记录没有单独说明此次三阶改写的授权范围，联系作者时请一并说明。
- [bazingamc](https://github.com/bazingamc) 的 [cubebridge 设备接收代码](https://github.com/bazingamc/cubebridge/blob/0dfcb2a9d05ee0325c14e7401dcb4f30cc146475/main/cube_client.c#L488-L578) 用于交叉核对 MY3 面序、姿态开关和动作序号。其接收端用前后序号差决定读取几步，并从旧到新应用动作。

## 采用和调整的行为

| 功能 | 本版处理 |
| --- | --- |
| 设备信息与电量 | A1 使用 G2M 的三阶型号和固定版本字段。A4 返回实体最近一次有效电量，电量查询不会触发实体重读。 |
| 首次连接和重复查询 | 每次 A3 都带当前 48 个非中心色块及当前序号。首次同步前已完成的转动直接体现在图案中。重复查询保留历史。对未主动查询的客户端，仍支持超时后补送缺失的初始化通知。 |
| 快速转动 | A5 在最前面放最新一步，最多携带五步。间隔限制在 1 至 65535 毫秒。180° 动作分成两个 90° 动作，分配两个序号并平分时间，避免按序号差读取的客户端漏掉第二步。 |
| 断点与补步 | 保留 CubeBridge 的 A8 六步补发。独立历史最多保存 28 步。重新订阅、实体重读出现间断或实际图案改变后，不跨越断点补发。缺少完整六步时返回当前 A3。 |
| 陀螺仪 | AC 应答报告开启或关闭。AB 使用有符号小端 Q30。项目已在输入阶段统一轴向，输出采用 w、x、y、z。关闭后同时屏蔽实时和空闲姿态。引擎提供空闲姿态接口，供调度层按需使用。 |
| 复原同步 | 保留用户确认及实体读回。收到 A2 复原请求时先等待确认，只有实体读回已复原且确认成立，才返回复原应答。未确认时仍发送当前真实图案。 |

沿用 CubeBridge 的 `Cube`、`Wire`、`Attitude`、通知调度和确认流程。`OutputCodec.Reply` 仅传递命令结果。G2M 的界面、整套安卓蓝牙服务和重试定时器均未复制进帧引擎。来源于 GAN 或奇艺的姿态只有在实体实际上报且手机允许转发时才可用。

## 验证范围

[MoyuBridgeTests.java](../tests/cn/cubebridge/mobile/MoyuBridgeTests.java) 在纯 Java 环境运行基础测试。构建测试的类路径包含原版 G2M Kotlin 库时，还会直接调用原作函数比较。项目内 `g2m/BridgeProtocol.kt` 与上述固定提交中的文件 SHA-256 一致，为 `604545df8d7a43aab03372416ab22a1d1d028f5465c61e57f88a0fd7626b8c47`。

- **645 个对照帧逐字节一致**，含设备信息、电量、两种姿态开关、一个由 GAN 姿态转出的 AB，以及 320 个 A3 和 320 个 A5。该姿态样本的各分量绝对值均为 0.5。其他样本因项目 Q30 采用四舍五入，可能与原作截断值相差一个最低有效位。
- **两条模拟链路各 1,200 步**，分别模拟 GAN Gen4 和奇艺，以每秒 20 步输入。每五个 A5 仅向接收器交付最后一包，验证五步恢复、重复包处理、序号回绕与最终图案。连续缺失超过历史深度时不能据此保证无损。
- [安卓外设模拟](../qa/ble/periph/cn/cubebridge/mobile/GattSimulation.java) 在 API 26、33、35 三种模拟环境下分别测试 A、B 两个广播配置。每种配置模拟一小时、3,600 步，另测通知拥塞、重读与重连。这里的一小时是测试时钟推进的时间。
- 还覆盖初始打乱、连接前转动、重复查询、180° 跨序号回绕、复原确认、无效请求、历史过期、姿态禁用和新订阅。

以上是本机协议验证。仍需用两台设备在 WCU CUBE 练习页检查首次转动、快速连拧、整颗转体、静置及断开后重连。请分别记录安卓中转设备、目标设备、魔方型号和连接摘要。
