# CubeBridge Mobile · 魔友测试版

**[下载安卓 APK · beta.28](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28.apk)**　·　[安装教程](docs/install.md)　·　[更新说明](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.28)

[![APK 和 ZIP 累计下载次数](https://raw.githubusercontent.com/zzz-cuber/CubeBridge-Mobile/download-badge/downloads.svg)](https://github.com/zzz-cuber/CubeBridge-Mobile/releases)

**制作者 z的三次方**（[zzz-cuber](https://github.com/zzz-cuber)）　｜　Android 8.0 及以上　｜　0.2.0-beta.28

**用手上已有的两台设备，拿自己习惯的魔方连接原版 App。** 一台安卓手机做中转，另一台手机或平板照常打开魔方星球、WCU CUBE 或 Smart Player Pro。中转端只装一个 APK，不需要 root、开发板、电脑或虚拟机。

1. 安卓中转机选阶数、实体品牌和目标 App，点 **双机转译**，按名称和尾号连接实物。
2. 另一台设备保留原厂 App。在 App 的设备页搜索中转端当前的广播名。若提示「本次广播未带名称」且找不到设备，可选择临时改名并重开广播。
3. 等待订阅，打开原版练习页。三阶转魔方星球遇到「写入未识别」且不跟转，先[检查开场写入](docs/gan28.md)。两边起始图案一致后，再在中转端点 **在练习页核对四步**，慢拧 **R、U、U′、R′**。每一步都看原版画面，最后手动确认。详见[四步核对、旧手机和小窗](docs/steps28.md)。

**beta.28 · 记录魔方星球的开场写入。** 选三阶魔域或奇艺转魔方星球，在「测试与反馈」点 **逐包日志 → 仅下一轮**，再点双机转译。每次连接前可标记一次。停止后等约两秒，点「保存逐包日志 → 保存 TXT」。原始值可能含设备标识，仅私下分享。默认关闭，普通摘要只列计数。[操作图解](docs/packets28.md) · [离线查看器](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-packet-review.html) · [G2M 开场原理](docs/g2m28.md)

**魔域三阶转 iCarry，先试「开发板顺序」。** 用现有安卓手机即可。点「全面版」→「魔方星球」→「iCarry」，确认「开发板顺序」。沿用 beta.27，直接发送开场资料、图案和电量，按实物间隔记录面转，在同一连接重订阅时保留动作历史。停手不自动补图。想复测旧版可在停止后选「兼容补图」。[看两种方式及停止结果](docs/carry28.md)

**三阶停止转译后看首页提示。** 中转手机会等待安卓报告目标设备断开。等约两秒，点「查看摘要」，记录停止结果和系统连接状态。若对方仍显示连接，先在原版设备页检查、断开并刷新。二阶和三阶保持关闭姿态转译。仅有一台手机时，「单机跟转」可检查本机收步，不向同机原版 App 广播。

<img src="docs/carry-default.png" width="215" alt="iCarry 发送选择，模拟"> <img src="docs/gan-frames.png" width="215" alt="面转核对，模拟"> <img src="docs/stop-warning.png" width="215" alt="目标断开未确认，模拟">

以上为模拟界面。**原厂画面、进房和成绩需分开核实。** 软件不代登录、不代拧、不接管比赛房间。原厂 App 的设备识别、固件兼容性、房间规则和赛事许可需独立确认。使用前请核对平台和主办方要求。

**复原同步**　先把实物六面复原，停手两秒，再在原厂 App 或中转手机发起同步。看到提示后确认写回，等「实体回读已确认复原」。原厂按钮有时仅重置本地画面。[三款 App 按钮核对](docs/controls24.md)

**第一次也先直接连魔方星球。** 奇艺、魔域三阶用安卓手机做中转。另一台是安卓或 iPad，都先只打开魔方星球。按手机显示的名称连接，在练习页逐步确认跟转。部分设备仍需安卓协助。[看首次连接图解](docs/direct23.md)

简洁版、全面版在同一 APK 内，点顶部就能切换。默认简洁版，升级保留上次选择。切换不重连、不清空步数。[看两版对比和操作图](docs/panels21.md)

## 下载安装

**[下载安卓版 APK](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28.apk)**　·　[完整测试包 ZIP](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-test-kit.zip)　·　[全部发布版本](https://github.com/zzz-cuber/CubeBridge-Mobile/releases)

**平时只需在中转安卓手机上安装 APK。** 另一台设备打开魔方星球、WCU CUBE 或 Smart Player Pro 即可。使用内置回传或常用协助时，协助的安卓设备也装同一版。

1. **打开下载链接。** 在安卓手机的浏览器里点上面的「下载安卓版 APK」。如果微信里打不开，点右上角「…」选择「在浏览器打开」，或复制链接到浏览器。
2. **找到下载好的 APK。** 点下载完成通知，或在浏览器「下载管理」里点 `CubeBridge-Mobile-0.2.0-beta.28.apk`。没弹出安装界面时，打开手机「文件管理」→「下载」或 `Download`，点同一个文件，选择「软件包安装程序」。
3. **确认安装。** 在系统界面核对应用名「CubeBridge 测试版」，点「安装」。从本项目同签名的 beta.27 等旧版升级可直接选「更新」，无需先卸载。若提示需要授权，核对来源后只为打开文件的浏览器或文件管理器临时允许「安装未知应用」，返回后再确认。装完可以关闭这项权限。

**从电脑下载**可通过 USB 把 APK 传到手机再点开。**下载了完整测试包 ZIP** 请先解压，打开里面的 APK。GitHub 的 `Source code` 和 `Code → Download ZIP` 只提供源码。

[更多安装方法与常见报错](docs/install.md)　·　[快速上手](docs/quickstart.txt)　·　[二阶操作](docs/g2m.txt)　·　[反馈模板](docs/feedback.txt)　·　[历史版本](https://github.com/zzz-cuber/CubeBridge-Mobile/releases)

## 界面怎么选

- **简洁版**适合日常使用。选阶数、手上的魔方和另一台设备上的 App，点搜索。连接后可以看跟转、步数和必要的异常提示。二阶自动匹配目标 App。
- **全面版**适合调整和排查。搜索前可选虚拟型号、标准或极速、奇艺计时选项。转译中可以看排队耗时、通知分类和二阶运行日志。

两种界面沿用相同转译设置。简洁版出现「去全面版调整」时，表示之前选过特定方案，按需调整即可。**正常跟转就不用核对广播。**

<img src="docs/home.png" width="245" alt="简洁版首页，模拟演示"> <img src="docs/full-home.png" width="245" alt="全面版首页，模拟演示">

## 奇艺或魔域三阶转魔方星球

1. 中转手机装 CubeBridge。选「三阶」→「奇艺」或「魔域」→「魔方星球」。通常可用自动模式。要复测魔域三阶转 iCarry，建议固定 iCarry 和「开发板顺序」。搜索并选择实物。
2. 出现提示时点**「临时改名并广播」**。等手机显示「广播已开启」，再在安卓或 iPad 的魔方星球里刷新，选择手机上显示的虚拟名称。
3. 到练习页慢拧 **R、U、U′、R′**，每步都看屏幕。保持握法不变，最后两步会把前两步还原。能跟转就无需额外核对广播。

<img src="docs/simple-name.png" width="218" alt="选择广播名"><img src="docs/simple-direct.png" width="218" alt="魔方星球按名称连接"><img src="docs/simple-confirmed.png" width="218" alt="收到查询和转动回执">

以上为模拟画面。**手机收到系统回执，只说明发送已在本机完成。** 已用官网计时练习网页和模拟蓝牙做离线回放。安卓与 iPad 上的原厂 App 均需另行核实。曾有魔友在 beta.18 用奇艺 SC 经双机核对后恢复跟转。

| 遇到的情况 | 下一步 |
| --- | --- |
| 搜不到或指令未识别 | 退出练习，等待提交归零。简洁版展开「搜不到或不跟转？」，点「换方式直连」。若已显示指令未识别，可直接点按钮。魔方星球刷新重连。 |
| 两种广播方式都试过 | 自动模式可换到另一个 GAN 型号。确认新名称再连接，保留实物连接和步数。 |
| 已收到查询且图案和转动有手机回执 | 记住这条路线的直连偏好。可单独勾选下次自动临时改名。停止转译时会尝试恢复原名。 |
| 面转数增加 4，原版没动 | 点「没有跟转」，复制摘要。普通直连可按提示「重开并核对广播」。已核对过的路线先保留记录。[排查指南](docs/gan28.md) |
| 已载入以前的核对记录 | 可先直接连接。若安卓轮换地址，可能需重新核对。 |
| 仍然零条有效指令、未识别指令增加 | 备份摘要。下一轮可以[单独记录写入](docs/packets28.md)。需要时可借另一台安卓设备装同版 CubeBridge 协助核对。iPad 只开魔方星球。 |

[第 23 版连接图解和限制](docs/direct23.md)　·　[手动核对与常用协助](docs/sc-gan.txt)　·　[反馈模板](docs/feedback.txt)　·　[验证记录](验证记录.md)

## 平板已复原，手机还显示打乱

1. 先退出计时或对战，确认**手里的魔方六面都已复原**，停手两秒。手里的魔方还乱着时不要写回。
2. 在原厂 App 点重置。手机收到支持的复原请求后会显示来源。若手机没弹出提示，直接点 CubeBridge 里的「复原同步」，二阶和三阶都有这个按钮。
3. 在中转手机点「已复原，写回实物」，继续保持静止。看到「实体回读已确认复原」后，再慢拧 R、R′，核对三处图案。若超时、转动或断开，先核对状态再决定是否重试。

手机显示已发送、平板自己变回六色，都不能单独证明写回成功。同步只改魔方内记录的图案，无法替人拧回六面，也无法补回缺失的计时步骤。[查看原厂 App 控制范围](docs/controls24.md)

<img src="docs/pocket-confirm.png" width="245" alt="二阶 WCU CUBE 请求复原，中转手机等待确认，模拟画面">

## 奇艺提示「复原步骤不完整」怎么办

**三阶 GAN、魔域 → Smart Player Pro** 默认只发送当前步。选好实物和奇艺后，直接搜索、连接即可。标准和极速都会为每次 90° 转动发送一条通知，180° 分两条。

1. **先看跟转。** 在练习页把 R U R′ U′ 连做 6 组。中转手机应增加 24 步，实物、中转图案和奇艺画面都应回到原状。
2. **再测计时。** 另开一局，照奇艺给出的打乱操作并复原，核对步骤和成绩。即使最后图案一致，少记或重复记录一步也可能影响结算。
3. **仍有漏步或 DNF 时**，先复制「测试与反馈 → 查看连接摘要」。停止转译，切到全面版，展开「转译模式」下的「奇艺计时」，打开「附带历史步骤」，重新连接后用相同的型号和速度对照。手机会记住选择。

默认方式避免把旧动作反复放进新消息。若目标设备漏收一条通知，默认方式也没有旧步供它补读。打开开关后，每条消息会附带最多 11 个旧动作。两个方案都不能挽回已经判定的那一局。

第 19 版起的计时设置参考了[开发板的实测记录](docs/qiyi16-port.md)。模拟回放已通过，原厂 App 的结算仍需真机复测。

[计时设置示意图](docs/qiyi-timing.png) · [24 步对照和计时复测](docs/qiyi-timing.txt) · [验证记录](验证记录.md)

## 三阶 · 从第一次连接到速拧

1. **打开手机蓝牙**。安卓 12 及以上允许「附近设备」权限，安卓 8 至 11 允许定位权限并打开系统定位。中转手机须同时支持低功耗蓝牙扫描和广播。没有第二台设备时，可用「单机跟转」检查实物到手机这段连接。
2. **选实物品牌和目标 App**。全新安装默认三阶。要检查型号，先切到「全面版」。转魔方星球首次选「自动」，若要单独查 iCarry 可以明确指定。相同品牌可直接在原厂 App 连接实物。
3. **点「双机转译」**。先在其他 App 里断开实物，轻拧唤醒。按名称和尾号点「连接这只魔方」。等「手机广播」亮起，在另一台设备的原厂 App 中刷新，选手机此时显示的名字。
4. **在练习页检查每一步**。先拧 R、U、U′、R′，每一步停一秒。再握紧六面，整体转动魔方，检查没有新增步数。最后正常速拧。勿通过中转设备绑定账号或升级固件。

| 手上的三阶魔方 | 目标 App | 在目标设备上选什么 |
| --- | --- | --- |
| 魔域或奇艺 | 魔方星球 | 首次自动选 iCarry。已记住或手动指定的型号看本次显示。i3、i4 也只传面转及必要状态 |
| GAN 或奇艺 | WCU CUBE | WCU_MY32，按手机显示的尾号选。先试 B，必要时再用 A 对照 |
| GAN 或魔域 | Smart Player Pro | 选手机显示的 QY-QYSC 名称。只同步面转动，整颗翻转不传朝向 |

**整颗旋转**　此版所有路线都不转发姿态。已开过旧版开关也保持关闭。移动整颗魔方时，转动计数应不变。电量、图案仍可按需更新。若目标画面一直旋转或电量跳变，先记录「面转核对」的各项数值和两端型号。

**速拧**　全面版可查看转译性能。新装时，在可选的组合中预选「极速」。魔方星球和奇艺都把每 90° 作为一条转动通知，180° 分两条。WCU 极速模式只在积压时合发相邻动作，每包最多 3 步。若出现「有积压」，先停手等「待提交」归零，再核对图案与记录。[速拧对照方法](docs/speed.md) · [六个方向复测](docs/retest.txt) · [面转与接口核对](docs/gan28.md)

**验证范围**　64 组合成输入下，魔域三阶转 iCarry 的开发板顺序与参考代码提交的 1,088 个通知内容一致。模拟提交时间仍有差异。真实原版跟转、断开显示、计时和进房需另测。[查看验证记录](验证记录.md)

<img src="docs/gan-exchange.png" width="215" alt="已识别请求，模拟界面"> <img src="docs/qiyi-policy.png" width="215" alt="选择奇艺时说明只同步面转动，模拟界面"> <img src="docs/gan-frames.png" width="215" alt="分类核对 GAN 通知，模拟界面">

### 能连接却不跟转

- **手机步数不动**　先核对实体连接和「实体跟转」，必要时单机跟转。
- **魔方星球已订阅，指令未识别**　先复制摘要，重点看「GAN 有效指令」「未识别指令」「图案查询」。若原版不跟转，停手退出练习，按提示[换方式直连](docs/direct23.md)一次。仍无效可试[安卓协助](docs/sc-gan.txt)，保留前后两次摘要。
- **指令已识别，图案不动**　先复制摘要，看「面转」有没有逐步增加。有回调仍不跟转时按四步核对结果操作。若仅起始图案不一致，可停手三秒，画面仍有差异时点「补发当前图案」。这不会修改实物。复原同步须先确认实物六面复原。
- **奇艺仍在协商**　等几秒再看初始化、查询、确认及 MTU。**WCU 已断开** 时先保存摘要，若手机仍显示已订阅，可点「只重开 WCU 广播」并确认，然后在目标 App 刷新重连。

<img src="docs/gan-match.png" width="220" alt="核对本次广播入口，模拟界面"> <img src="docs/gan-i3.png" width="220" alt="魔域转 i3，模拟界面"> <img src="docs/sc-choice.png" width="220" alt="奇艺转 i4，模拟界面">

<img src="docs/g2m-entry.png" width="240" alt="二阶双向选择"> <img src="docs/g2m-scan.png" width="240" alt="二阶蓝牙列表">

## 二阶 · G2M Bridge V1.1

**原作者 [hjleva](https://github.com/hjleva/G2M-Bridge)**　｜　**CubeBridge 集成与魔域转 GAN 反向适配 · z的三次方**

| 手上的实物 | 自动匹配的 App | 在另一台设备里选择 | 验证情况 |
| --- | --- | --- | --- |
| GAN 251 UI | 魔域 WCU CUBE | `WCU_MY22_XXXX` | 原版有真机反馈，新界面需复测 |
| 魔域威魄 V5 AI | GAN 魔方星球 | `GAN251Ui_XXXX` | 反向扩展待真机验证 |

1. 先复原魔方，断开其他 App 的直连。点 **二阶**，选择实物品牌，目标 App 自动匹配。
2. 点 **双机转译**，按名称和尾号点选实物。搜索不会自动连接。若需临时更改蓝牙名，确认后本机才会更名并连接。停止时自动尝试恢复。
3. 等 **手机广播** 亮起，再用另一台设备的原厂 App 连接屏幕显示的虚拟魔方。XXXX 以本次显示的尾号为准。
4. 拧 R、R′、U、U′、F、F′ 核对方向。握住六面整体转动，步数应不变。此版暂停了二阶的姿态转发。
5. 出现断开时，先保存「查看连接摘要」，再在目标 App 刷新并重连。二阶图案不一致时，先复原实物、停手两秒，再按上面的「复原同步」步骤操作。

<img src="docs/g2m-live.png" width="250" alt="GAN 转魔域模拟演示"> <img src="docs/two-reverse.png" width="250" alt="魔域转 GAN 模拟演示">

二阶双向均在主界面操作，使用 G2M 会话和收发流程。魔域转 GAN 的反向处理由本项目新增。已转发数量来自中转手机的蓝牙回调，目标 App 上的图案和每一步请另行核对。页面中的图片均为模拟演示。[查看二阶实现和验证范围](docs/two-engine.md)

## 搜不到虚拟魔方

请先看手机当前广播名，退出目标 App 的设备列表再进入。转魔方星球时，按提示选「临时改名并广播」，等手机显示名称后再搜。其他路线仍搜不到时，点「临时改名并重新广播」。停止转译时会尝试恢复。已经能正常搜到并连接，无需手动改名。

## 换一只魔方

1. 点 **断开并换一只**。旧连接和重连任务会停止，手机停止广播并搜索附近魔方。只想断开请点 **停止并释放蓝牙**。
2. 唤醒想用的魔方。列表显示扫描到且可识别的二、三阶魔方。同名设备按地址分开，核对尾号、品牌和阶数后再连接。信号强弱仅供参考。同名同尾号时会显示更长的尾号，必要时增加序号。
3. 需要跨品牌或换阶数时，先点 **切换组合**，核对后再点 **连接这只魔方**。需要其他目标 App 可返回选择。双设备模式下，平板也要重新连接。

## 测试提示

请在练习模式测试。不要通过虚拟魔方绑定账号或升级固件。部分手机改蓝牙名时会同步修改设备名，停止后请核对原名。强制退出后可重新打开应用以尝试恢复。排查问题时请遮挡个人信息和设备地址。

### 资料与移植范围

- [beta.17 的三个目标 App 核对记录](docs/routes17.md) · [魔方星球 6.8 核对](docs/cubestation16.md) · [历史姿态资料，仅供离线分析](docs/gyro-protocol.md)
- 三阶转魔方星球的 Gen2 处理移植自 bazingamc 和 douduidou，Gen4 处理移植自 Alex Beng，订阅与广播流程参考 CadenAlgo。[作者清单](docs/gan15-authors.md)
- 三阶转 WCU 的 MY32 输出参考 hjleva 的 G2M，转奇艺的部分输出移植自 Alex Beng。[四条路线来源与适用范围](docs/routes16.md) · [魔域](docs/moyu16-port.md) · [奇艺](docs/qiyi16-port.md)
- G2M 的授权记录针对二阶集成。三阶参考部分另见[适配与署名记录](licenses/G2M-Bridge.txt)。本项目不分发三家原厂 App。

## 来源与版本核对

**CubeBridge Mobile · Android 版移植与开发　z的三次方（[zzz-cuber](https://github.com/zzz-cuber)）**

CubeBridge 主程序基于 CubeBridge3 开源项目开发，遵循 GNU GPL v3（GPL-3.0-only）。授权集成的二阶 G2M Bridge V1.1 由 hjleva 开发，详见 [G2M 原作者和集成范围](licenses/G2M-Bridge.txt)。原项目版权、协议参考和修改说明见[来源与许可](THIRD_PARTY_NOTICES.md)。本项目独立开发，与各品牌及官方 App 无隶属关系。

- [离线核对页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-apk-check.html)下载到本机后，用浏览器打开，选择 APK 即可比较文件摘要。[查看全部附件的 SHA-256](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/SHA256SUMS.txt)。
- 单独下载 [四步核对说明](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-steps.md) · [安装及上手说明](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-quickstart.txt) · [魔方星球复测](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-sc-gan.txt) · [二阶 G2M 指南](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-g2m-guide.txt) · [奇艺计时复测](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-qiyi-timing.txt) · [三阶复测](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-retest.txt) · [面转核对速查表](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.28/CubeBridge-Mobile-0.2.0-beta.28-turn-guide.html)。

安装后打开「关于作者、签名与开源许可」核对版本。原发布证书 SHA-256 为 `3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7`。测试包内 SHA256SUMS.txt 可用于核对文件是否完整。

## 二阶代码与测试

- g2m/BridgeProtocol.kt 保留 hjleva 的原文件。G2mForward.kt 提取原版 GAN 251 UI 处理，G2mSession.kt 对接主界面和前台服务。
- g2m/G2mReverse.kt 与 G2mRadio.kt 实现反向图案、动作和双端蓝牙会话。旧二阶蓝牙驱动已移除，参考编解码器仅保留在 tests 供离线比对。
- 运行 `./qa/g2m/ble/run.ps1` 可复测两个方向的 Android 蓝牙回调。实机测试请参考 [二阶操作与复测](docs/g2m.txt)。

## 从源码构建

在 Windows 的 PowerShell 中使用 JDK 17 或更新的完整 JDK、Android SDK Platform 35 和 Build Tools 35.0.0，指定 JAVA_HOME 与 ANDROID_HOME。若安装目录不同，可给 build.ps1 传入 -JdkBin、-AndroidJar 和 -BuildTools 三个绝对路径。CubeBridge 使用 Java 8 语言级别，G2M 使用 Kotlin 2.0.21，JVM 目标 17。最低 API 26，目标 API 35。首次构建从 Maven Central 获取 Kotlin 编译依赖，脚本按 g2m/dependencies.txt 核对 SHA-256。可用 -KotlinCache 指定已缓存这 8 个 JAR 的文件夹进行离线构建，默认缓存在 %LOCALAPPDATA%/CubeBridgeBuild/kotlin-2.0.21。手机上无需下载额外组件。

~~~powershell
.\build.ps1 -Test
~~~

脚本用 aapt2、javac、Kotlin 编译器、D8、zipalign 和 apksigner 构建。APK 在 release 中。-Test 执行 tests 下主机回放，包括独立参考帧、八条跨品牌组合和本机核对，并运行 qa/g2m/G2mTests.java 的原版协议测试。运行 .\qa\ble\run.ps1 可用 JDK 和模拟蓝牙回调分别测试实体与广播两端。模拟类不进入 APK。前端另可在有 Node.js 和 Playwright Chromium 的环境中运行 `node qa/ui-check.cjs` 和 `node qa/ui-panels.cjs`。可用环境变量 CB_BROWSER 指向本机的 Chromium。

日志与离线查看器的合成测试见[验证记录](验证记录.md)。另可单独运行 [完整连接服务模拟](qa/relay/README.md) 和 [独立客户端对照](qa/client/README.md)。前者用虚拟时钟检查会话状态，后者由上游独立驱动读取输出。

首次构建会将新生成的签名材料单独存放于当前 Windows 用户主目录 .cubebridge-mobile，口令按 Windows 用户保护。请自行妥善保管，不随分发包提供。其他电脑重建默认采用不同签名，无法直接覆盖已安装的原测试版。

CubeBridge 主程序按 GPL-3.0-only 分发。G2M Bridge V1.1 保留 hjleva 的署名和授权说明，详见 [第三方来源](THIRD_PARTY_NOTICES.md)。本版的自动化检查尚未覆盖手机、实体魔方和原厂 App 的完整实测。
