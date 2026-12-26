# 三阶转奇艺、转魔域 · 四条路径与作者

CubeBridge Mobile 0.2.0-beta.16 开发记录　｜　2026 年 12 月 26 日　｜　安卓移植与集成 [z的三次方](https://github.com/zzz-cuber)

四条路径共用两套目标端实现。CubeBridge 继续负责读取实体魔方、蓝牙通知排队和复原确认。

| 手上的三阶魔方 | 另一台设备上的 App | 本版采用的实现 |
| --- | --- | --- |
| GAN | 奇艺 Smart Player Pro | [QiyiBridge](../src/cn/cubebridge/mobile/QiyiBridge.java) 依据 Alex Beng 的奇艺模拟器构造握手和带实时图案的转动通知。 |
| 魔域 | 奇艺 Smart Player Pro | 同一套奇艺输出。两路都沿用 CubeBridge3 的 SC 历史布局与复原回显保护。 |
| GAN | 魔域 WCU CUBE | [MoyuBridge](../src/cn/cubebridge/mobile/MoyuBridge.java) 参考 hjleva 的 G2M 三阶 MY32 输出，用 Java 重写设备查询、图案、转动和姿态处理。 |
| 奇艺 | 魔域 WCU CUBE | 将 CubeBridge 的奇艺输入接到相同的 MY32 输出。此组合由 z的三次方适配。 |

## 原作者和使用范围

1. **[hjleva（碧绿小兔）](https://github.com/hjleva)**　[原作 G2M Bridge V1.1](https://github.com/hjleva/G2M-Bridge/tree/d0496d137f6bde7da33d2f322a49b163c7f985f7) · [B 站开源公告](https://www.bilibili.com/video/BV15HHw6pEbX/) · [本次魔域适配](moyu16-port.md)。此前已获二阶集成授权。原仓库有非商业学习研究说明，未见单独 LICENSE。三阶适配与二阶集成的范围见 [G2M 署名与授权记录](../licenses/G2M-Bridge.txt)。
2. **[Alex Beng](https://github.com/Alex-Beng)**　[原作 General-cube Adapter Nexus](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e) · [本次奇艺移植](qiyi16-port.md)。本次采用 shared/src/protocol.rs 与 emu/src/ble.rs 的部分实现，保留[完整 MIT 声明](../licenses/Alex-Beng-MIT.txt)。

## 对照资料与实测范围

[bazingamc](https://github.com/bazingamc) 和 [douduidou](https://github.com/douduidou) 的 GPL-3.0 网关用于对照奇艺接收行为，前者还用于核对 MY32 计步和姿态开关。[Pau Oliva](https://github.com/poliva) 与 [Andy Fedotov](https://github.com/afedotov) 的 [smartcube-web-bluetooth](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47) 提供接收端参考和测试样本，保留 [MIT 声明](../licenses/smartcube-web-bluetooth.txt)。这些对照资料和下载归档的成品都没有作为独立应用装入 APK。

本版记录的是软件模拟和协议对照结果。四个方向仍需在两台实际设备上分别验证首次跟转、高速连拧、复原和重连。三阶转魔方星球的来源见 [beta.15 移植清单](gan15-authors.md)，二阶授权与扩展见 [G2M 署名记录](../licenses/G2M-Bridge.txt)。
