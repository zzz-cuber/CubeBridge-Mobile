# CubeBridge Mobile · 姿态协议与验证

z的三次方 · 0.2.0-beta.17 · 构建 20 · 2026-12-26

## 先确认是哪一步

新装默认自动转发。三阶标准和极速都优先发转动，只在有实物样本、广播型号支持且目标端没有关闭时转发姿态。

1. 拧右面四分之一圈，步数应该增加，图案随之改变。这一步验证转动码。
2. 停手，记住魔方的朝向，点「以当前朝向为起点」。不拧任何一层，整体转过约 90°。若手机的姿态帧数增加，偏转角接近 90°，说明手机收到了整颗魔方的姿态。步数应保持不变。
3. 三阶双设备模式先验证普通跟转，目标 App 订阅后再观察已发计数。检查整颗魔方在屏幕上绕哪一根轴转、方向是否正确。若只有手机的帧数在变化，请分别记录接收数、已发数、目标 App 是否显示。可在连接摘要中查找 OUT_POSE_TX、OUT_POSE_PAUSED、OUT_POSE_TIMEOUT。

一个动作一般用短转动码表示，空间姿态则随时间连续变化。这三类公开记录都能用四元数描述朝向。手机显示相对起点的最小夹角，范围 0 到 180°。它不测量绝对方位，也不会根据面转动猜测姿态。设置起点只影响本机显示。

## 如何处理新型号

先看蓝牙扫描中的名称和厂商广播，再检查实际提供的服务、特征及支持的硬件回复。支持的协议能共用解析器，程序不用读型号清单。没有服务或协议依据时保留未知。设备没有上报型号、姿态已关、新协议不兼容，均可能导致未检测到姿态。昵称里有某个字母也不能证明有没有陀螺仪。

连接实体得到的是输入端信息。中转手机要用另一品牌能识别的名称与服务广播。应用先尝试保持原名，部分布局也会尝试把名称放进扫描响应。仍搜不到时用户可确认临时改名，安卓接受并读回名称后再重开广播。停止时尝试恢复。异常退出后请重开应用核对。系统拒绝时可复制建议名并手动设置。若发现相同名称，核对本次尾号。

[Android 名称接口](https://developer.android.com/reference/android/bluetooth/BluetoothAdapter#setName(java.lang.String))改动的是本机蓝牙名称。[广播名称选项](https://developer.android.com/reference/android/bluetooth/le/AdvertiseData.Builder#setIncludeDeviceName(boolean))控制是否包含该名称。系统可能同步修改设备名。此功能不会修改实体魔方或手机的蓝牙地址，也不保证所有接收设备能发现广播。

## 已有参考数据的格式

| 来源 | 公开记录中的布局 | beta.17 行为 |
| --- | --- | --- |
| [GAN Gen2](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L383-L410) | 类型 1，从第 4 位开始为 w、x、y、z，每项 16 位，符号位加数值，除以 32767 | 另读类型 5 硬件回复中的能力位。能力声明与收到姿态分开展示 |
| [GAN Gen4](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L1127-L1164) | 0xEC 记录的有效载荷开头为四个 16 位分量 | 依记录边界读入。Gen3 目前没有接入姿态，正常面转动另行处理 |
| [魔域 MY32 / MY22](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/smartcube/protocols/moyu32.ts#L364-L384) | 0xAB 后依次为 w、x、y、z，小端有符号 Q30 | 两阶都接收。三阶启用自动姿态后可在连接时请求上报，仍可停手两秒再手动请求开启或关闭姿态，0xAC 的第三字节为开关值。二阶转魔方星球时按转体开关发送此命令 |
| [奇艺风四 AI](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/smartcube/protocols/qiyi.ts#L181-L222) | CC 10，偏移 6 开始为 x、z、−y、w，大端有符号 16 位，除以 1000，尾部 CRC16 | 姿态帧与 FE 开头的面转动帧独立。转发的序号、时间和电量字段按样本拟合，接收方的具体要求仍待验证 |

解码后校验长度、适用的校验字段和四元数长度，接受 0.85 至 1.15 范围内的样本并归一化。轴约定参考上述驱动。[另一份魔域记录](https://github.com/lukeburong/weilong-v10-ai-protocol#gyroscope-0xab)使用不同轴定义。不同硬件的物理零位和坐标轴还需实测。

## 二阶整方姿态

GAN 251 UI 转 WCU CUBE 在图案应答完成并等待 250 毫秒后发送姿态。发送忙时仅保留最新的待发样本。仅在明确协商到 MTU 23 至 64、开启保活且空闲时才会补帧。威魄二阶转 GAN 尝试将 0xAB 四元数反向转换为 GAN 251 UI 的 0xEC 姿态。转体开关默认打开，可在连接前或运行中切换。单机验转不广播。

## 三阶自动姿态和降级

- 用户打开自动姿态后，对需要自动识别的目标，取得初始图案后最多观察 1.4 秒。连接实物时请拿起整颗魔方转一转。收到姿态时，奇艺用 XMD、GAN 自动用 i3。未检出时分别使用 SC、iCarry。魔域用 MY32，并随实际样本及目标开关答复状态。手动选择的 i4、i3 或 iCarry 会保留。
- 本次虚拟型号在目标连接期间保持稳定。若传感器较晚开始上报，在「空间姿态」点切换，确认后只重开目标端。原有目标连接会中断，请刷新重连。收到样本后也可手动换回普通型号作对照。手动指定 GAN 型号的组合，请先切回自动。
- 姿态只占一个待发位置，新样本替换旧样本。超过 150 毫秒的样本过期。常态最高约 25 帧每秒，按回调和积压拉长间隔。连续三次姿态发送失败会暂停该订阅的姿态，面转动可以继续。
- 应用传递整方朝向。对缺少的角速度、校准状态、传感器数据不做物理推算。GAN Gen3 实物尚无此处已验证的姿态解析。具体机型可能另需在原厂 App 的练习页打开整方显示。参见[目标端核对](routes17.md)。

## 如何复核

测试用了 [poliva 的公开真机记录](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47/captures)。13 段录制共 4,293 条蓝牙通知，含 GAN i4、12 ui、12 ui FreePlay、16 ui、魔域 MY32 和 MY22、奇艺风四以及未含姿态的对照。全部 3,665 个有参考值的姿态匹配。另有 44 帧早于参考事件起点，单独计数。回放能核实接收解码，无法验证中转手机是否有广播权限、目标 App 是否显示、各硬件轴向是否一致。

开发者可在解压后的 CubeBridgeMobile 目录运行以下命令。先准备对应的 [上游 ZIP](https://github.com/poliva/smartcube-web-bluetooth/archive/2077416d6c828ec926dee424cf1bbfe4c0f25a47.zip)，替换示例路径。发行包不含上游录制或测试设备的地址清单。

    .\qa\gyro\run.ps1 -Zip 'D:\path\smartcube-web-bluetooth.zip' -JdkBin 'D:\path\jdk\bin'
    .\qa\ble\run.ps1 -JdkBin 'D:\path\jdk\bin'

BLE 模拟覆盖 Android API 26、33、35，包括连续面转动、姿态流、系统拒收、回调报错、通知超时和蓝牙服务异常。尚无本版实体魔方经手机到原厂 App 的端到端验证。反馈只需型号、版本、现象和连接摘要，请遮挡个人信息。

## beta.13 魔域二阶反向回放

在三份 MY22 记录上，G2mReverse 与独立参考解码器均得到 98、6、6 步。连接标记后的 875、485、738 帧有效姿态共 2,098 帧，反向转换为 GAN 251 UI 格式并用 G2M 回读后，四元数各分量误差不超过 0.00006。该项验证数据转换，不涉及手机广播和魔方星球显示。运行回放脚本前先按 README 构建一次，并指定 Android SDK 35。
