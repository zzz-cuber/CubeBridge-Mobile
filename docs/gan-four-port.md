# GAN Gen4 输出移植与验证

CubeBridge Mobile 0.2.0-beta.15 · 2026-12-26

本页记录三阶转魔方星球的 GAN i4 兼容输出。Android 移植与适配由 z的三次方完成。原项目 [Alex-Beng/GAN](https://github.com/Alex-Beng/GAN/tree/25e1573b74432de084f9322a5a40cf386e2cfc5e) 的作者是 [Alex Beng](https://github.com/Alex-Beng)。原作 [MIT 许可](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/LICENSE) 与版权声明完整保留在 GanFour.java 文件头。

## 移植了哪些部分

| 上游代码 | Android 实现 | 实际改变 |
| --- | --- | --- |
| [shared/src/protocol.rs](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/shared/src/protocol.rs) 中的 parse_command_type | GanFour.parse | 按完整的两字节请求类型和子类型分类。硬件、图案和电量查询允许第三个字节为非零值。五类单字段且尾部补零的控制帧单独标记，不触发设备操作。 |
| [proxy/src/server.rs](https://github.com/Alex-Beng/GAN/blob/25e1573b74432de084f9322a5a40cf386e2cfc5e/proxy/src/server.rs) 的查询分发和多条硬件信息应答 | GanFour.command、hardware、report | 分开处理设备信息、当前图案和电量。设备报告使用本次虚拟设备的标识，图案和电量来自当前会话。 |
| v3_write_state、build_facelets、build_move、build_move_history | GanFour.writeState、snapshot、buildMove、history | 按顺序写入角块位置、方向、棱块位置和翻转。每步记录一次面和方向，实时通知、历史查询各自使用相应映射，历史动作按新到旧两步一组。 |

## 为适配实物保留的区别

- [poliva 的公开 GANi4 样本](https://github.com/poliva/smartcube-web-bluetooth/tree/2077416d6c828ec926dee424cf1bbfe4c0f25a47) 用于核对已知图案、型号和电量记录。上游固件的长度与校验字段布局和这份样本有差异。这里继续使用样本对应的 20 字节格式、设备报告顺序和姿态布局。
- 按 [Andy Fedotov 的 GAN 接收库](https://github.com/afedotov/gan-web-bluetooth/blob/65173e2cdd0fa38ef384f237f6da8d76c177ed1e/src/gan-cube-protocol.ts#L804-L834) 核对 D1 请求。历史应答沿用从记录长度推算动作数量的方式。支持短序号和包含高字节的序号，历史不足时发送当前图案，不合成缺失转动。接收库只作对照。
- 沿用 CubeBridge 的步数、时间、姿态与复原确认流程。保留按真实序号回送的初始图案和停手后补发机制。不会执行绑定、任意图案写入或未经确认的复原。更换虚拟身份时只复制图案和电量，重新建立会话。
- 未移植原作的 ESP32 广播地址设置、硬件或网页控制台。未运行上游固件。安卓系统仍然管理实际蓝牙地址。

## 验证范围

GanFourTests 独立测试覆盖真实 i4 样本中的型号、图案、电量向量，另用合成请求覆盖五组第三字节取值、五类控制帧、异常数据、复原确认、身份切换、历史补步和重新订阅。连续转动测试以每秒 20 步的模拟时间运行 1200 步。

魔友的 beta.14 摘要只有 16 次未识别写入的计数，没有请求内容。测试不能证明实际的 16 条指令属于本次新增的类别。请在原厂 App 的练习页复测，并同时核对手机是否收到有效图案查询、每步是否跟转以及双方图案是否一致。
