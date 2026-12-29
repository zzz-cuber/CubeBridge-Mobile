# 三阶互通核对 · beta.17

> **历史资料**。以下内容用于查阅旧版和离线编解码记录。beta.26 暂停所有实时姿态转发，不再依据传感器选择广播型号。当前操作见[面转核对](gan26.md)。

> 此页保留早期版本的实现记录。第 24 版转到奇艺仅使用 SC，不再转发陀螺仪。二阶、三阶复原与目标按钮以[当前指南](controls24.md)为准。

**安卓移植与开发　z的三次方**　｜　构建 20　｜　2026 年 12 月 26 日

本次检查关注名称、设备信息、蓝牙通知、初始化、面转动与整方姿态。正式 APK 的静态分析能帮助核对客户端识别哪些信息，无法代替两台设备上实际的连接和显示。此次没有发现能与安装包版本逐项对应的官方完整公开源码，也没有直接证据表明厂商在主动阻止转译。

## 从哪里取得样本

| 目标 | 样本 | 核对范围 |
| --- | --- | --- |
| [WCU CUBE](https://wcucube.club/) | [国内 Android 2.0.15](https://yytech-cube.oss-rg-china-mainland.aliyuncs.com/web/apk/WCU_CUBE_2.0.15.apk) · com.yi.aicube · 50 | 官网[版本返回](https://wcucube.club/api/app/latest-version)、安卓 BLE 接口、Unity 托管层的设备信息、图案、动作历史和姿态分发 |
| [Smart Player Pro](https://www.one-think.com/smartplayer.html) | [Android 2.4.6](https://dl.one-think.com/release-APK/SmartPlayerPro.apk) · com.ex.rubik · 1044 | 蓝牙插件接口、型号、姿态相关名称和资源。该 URL 内容会随更新变化 |
| [魔方星球](https://cubestation.com/) | 国服及国际版 Android 6.8 · com.gan.cubestation · 105 | 结合[上一轮记录](cubestation16.md)，核对名称、广播内容和订阅后的交互 |

官网 APK 单独保留在开发机。以上两个新增包的 v1、v2 签名均通过本地 apksigner 校验。哈希用于精确标识下载样本，不代表厂商提供了这些哈希。这里没有复制 APK、应用资源或反编译源码。

## 魔域 WCU CUBE

- 安卓侧出现名称、地址、通知、MTU 和连接优先级相关调用。托管端设备信息中，前 13 字节之后还会读取状态标志、当前步序号和最后动作。旧版用固定尾部答复，可能让设备信息与实时图案相互矛盾。
- MY32 的信息应答现在从实际虚拟步序写入 8 位序号和最近的 5 位动作。识别到实物姿态且转发开关允许时使用有姿态标志，未收到时不声明开启。结合公开 MY32、MY33 的 8 组设备信息和图案对照，核实对应时刻的序号。对照不能推断所有固件的硬件标志含义完全一样。
- 图案和转动历史分别处理。接收端要求关闭姿态时停止发送。整方姿态按 w、x、y、z 输出，不重复应用画面端的旋转变换。目标端实际坐标方向仍需三轴复测。
- 连接方案 B 和 A 保留。应用丢失订阅而手机仍能收到实物步数时，先留存摘要，再尝试只重开目标广播。

## 奇艺 Smart Player Pro

- 包内可见 QY-QYSC 系列、XMD-TornadoV4-i 以及姿态处理相关标识。仅靠名称无法证明任意型号在任意练习模式都会显示姿态。
- 公开 SC 录制有 30 次动作、没有姿态记录。风四 AI 录制有 214 帧姿态。程序在真实样本到达后才选择 XMD 路径，否则优先 SC。名称与厂商信息分别布置以适应传统广播包长度限制。
- 若初始连接时只广播了 SC，后来才收到姿态，用户可在继续保留实物连接的情况下换成 XMD，再到目标端重连。也能切回 SC 排查型号兼容性。普通转动和姿态分开处理，无数据时不发送虚构方向。
- 加入对奇艺输入的过长历史缺口和过期图案防护。输出诊断分开记录初始化、图案查询和确认。需要较大通知的应答等待 MTU 协商，最多约 4 秒，避免发送半帧。96 字节通知需要至少 99 的 MTU。

## GAN 魔方星球

- 旧版反馈中订阅已成功，但 i3 与 i4 都没有识别到有效指令。现在单独显示这个状态，提示检查广播。在广播和指令尚未核实时，不以手机回执判定画面正常。
- 默认按实物样本选 i3 或 iCarry，保留按来源手动选择的 iCarry、i3、i4。i4 逐步发送。i3 只在采集到真实数据且允许转发时声明有姿态。iCarry 用于对照面转动。
- 安卓平板协助核对时，可在手机更新本次广播后做第二次扫描，比较实际看到的名称、地址和厂商广播标识。回传需用户确认，附近设备可在 8 秒内看到该地址和部分标识。可在手机本地手填。复查不等于目标 App 已确认兼容。见[对照实验](sc-gan.txt)。
- [Gen3 公开驱动](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L530-L818)针对 i Carry 2，在硬件信息中标记无姿态。没有在缺乏实物样本的情况下猜测 Gen3 格式。

## 速拧和实物验收

1. 转动和协议应答优先。按 [Android 通知回调](https://developer.android.com/reference/android/bluetooth/BluetoothGattServerCallback#onNotificationSent(android.bluetooth.BluetoothDevice,int)) 顺序提交。若输入在半秒内达到 5 步，尝试[请求较高连接优先级](https://developer.android.com/reference/android/bluetooth/BluetoothGatt#CONNECTION_PRIORITY_HIGH)。系统可能拒绝，速率仍取决于两端蓝牙和系统调度。
2. 转动有积压时，极速模式才使用可用的历史槽位。标准模式逐步提交。姿态单独保留一帧，过期丢弃，遇到拥塞降频。无实物数据不发空闲姿态。快拧时可能跳过中间姿态，目标是及时更新当前朝向。
3. [公开录制](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47/captures)用于验证输入和图案。[独立客户端对照](../qa/client/README.md)用于核对输出。模拟测试没有覆盖原厂 App 渲染、射频干扰、手机厂商的省电策略或系统地址变化。
4. [复测步骤](retest.txt) · [快拧数据解读](speed.md) · [姿态说明](gyro-protocol.md) · [验证记录](../验证记录.md) · [第三方来源](../THIRD_PARTY_NOTICES.md)
