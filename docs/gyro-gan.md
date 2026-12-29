# GAN 智能魔方的陀螺仪与姿态数据

> **历史资料**。以下内容用于查阅旧版和离线编解码记录。beta.26 暂停所有实时姿态转发，不再依据传感器选择广播型号。当前操作见[面转核对](gan26.md)。

资料核对日期为 2026 年 12 月 25 日。下表供魔友核对硬件和排查问题，**不参与软件识别**。同名产品的批次、地区、固件和省电设置可能不同，表中没有列出的新品保留为未知。

**怎样看出差别？** 单独转动右面再转回，屏幕跟着转，说明面转动已传到 App。握住整个魔方，保持六个面不拧动，缓慢翻转或倾斜，屏幕上的整颗魔方也跟着改变朝向，才能确认这一条连接实现了姿态显示。只看步数、计时、磁力定位或霍尔传感器宣传，无法判断是否有陀螺仪。

## 按型号查硬件

[GAN 官方系列对照表](https://www.gancube.com/pages/introduction)的 Gyroscope 一行中，ui 和 i 系列打勾，i Carry 系列打叉。老款和特别版优先查各自的说明书。例如 i Play 是早期的例外。型号可查 [GAN 说明书目录](https://www.gancube.com/pages/user-manual)。

| 阶数与型号 | 陀螺仪 | 证据与范围 |
| --- | --- | --- |
| 三阶 GAN356 i 初代 | 有 | [TheCubicle 产品页](https://www.thecubicle.com/products/gan-356i)和 [CubeSmith 兼容说明](https://help.electricks.info/docs/cubesmith/compatible-cubes)均写到整方朝向感应。 |
| 三阶 GAN356 i2 | 有 | [TheCubicle i2 规格](https://www.thecubicle.com/en-europe/products/gan356-i2)列出内置陀螺仪。 |
| 三阶 GAN356 i3（GAN i3） | 有 | [GAN FreePlay 产品手册第 16 页](https://rubik.bg/img/gan-12-ui-free-play-booklet-en.pdf#page=16)对比三款产品，i3 的 Gyroscope 栏为 Yes。 |
| 三阶 GAN i4 MagLev、i4 Minions | 有 | [官网 i4](https://www.gancube.com/products/gan-i4-smart-cube)说明可追踪整方朝向。[Minions 版](https://www.gancube.com/products/gan-i4-maglev-minions-edition)和 [i4 说明书](https://cdn.shopify.com/s/files/1/0703/2389/6537/files/GAN_i4_User_Manual.pdf?v=1788510868)均提及可关闭陀螺仪省电。 |
| 三阶 GAN12 ui 早期版 | 有，证据较弱 | [早期用户实测](https://www.reddit.com/r/GANCUBE_Official/comments/y61qhd)记录到陀螺仪跟随，和官网 ui 系列说明一致。未核实全部早期批次。 |
| 三阶 GAN12 ui FreePlay、GAN mini ui FreePlay | 有 | [两款共用的说明书](https://manuals.plus/m/84cdeb26c9ed873ca7f5389ca3451f7607deede625a3695771a37afe43ac5aff.pdf)说明姿态漂移，[手册对比页](https://rubik.bg/img/gan-12-ui-free-play-booklet-en.pdf#page=16)逐款标明。 |
| 三阶 GAN12 ui Maglev | 有 | [官网产品页](https://www.gancube.com/products/gan12-ui-maglev-3x3-magnetic-smart-cube)说明陀螺仪累积偏差可能影响同步。另见[厂商说明书](https://cdn.shopify.com/s/files/1/0703/2389/6537/files/GAN12_ui_Maglev_User_Manual.pdf?v=1788428865)。 |
| 三阶 GAN12 ui SP | 有 | [官网型号页](https://www.gancube.com/products/gan12-ui-sp-3x3-smart-speed-cube)与 [SP 说明书第 2 页](https://cdn.shopify.com/s/files/1/0703/2389/6537/files/GAN12_ui_SP_Smart_Cube_User_Manual.pdf?v=1788429051#page=2)可交叉核对。 |
| 三阶 GAN16 ui Maglev MAX | 有 | [官网续航说明](https://www.gancube.com/products/gan16-ui-maglev-max)明确列出关闭陀螺仪的省电模式。仅写「GAN16 ui Maglev」时建议再核对包装是否有 MAX 后缀。 |
| 二阶 GAN251 ui | 有 | [官网智能球轴图](https://www.gancube.com/products/gan251-ui-2x2-smart-cube)列出陀螺仪。[公开驱动](https://github.com/poliva/smartcube-web-bluetooth#gan-251-ui-22)也记录了二阶姿态数据，但姿态本身无法区分共用同一转动码的对面。 |
| 三阶 GAN356 i Play | 无 | [TheCubicle 对比](https://www.thecubicle.com/en-europe/products/gan356-i-play)和 [CubeSmith](https://help.electricks.info/docs/cubesmith/compatible-cubes)都指出此款省去了陀螺仪。 |
| 三阶 GAN356 i Carry 初代（常简称 356 iC） | 无 | [TheCubicle 规格](https://www.thecubicle.com/en-global/products/gan-356-i-carry)与官方系列对照一致。 |
| 三阶 GAN356 i Carry S | 无 | [小丸号产品说明](https://store.maru.tw/index.php?manufacturer_id=28&page=6&product_id=2734&route=product%2Fproduct)明确说明移除了陀螺仪。 |
| 三阶 GAN356 i Carry 2 | 无 | [MasterCubeStore 产品说明](https://mastercubestore.com/smart-cubes/2332-gan-356-i-carry-2-bluetooth-3x3-stickerless-frosted-6970697965323.html)和 [社区驱动测试记录](https://github.com/gisketch/kitsune-cube)一致。 |
| 三阶 GAN356 i Carry E、E V2 | 无 | [GAN 官网 E 型号页](https://www.gancube.com/products/gancube-gan356-i-carry-e-smart-cube)、[官方系列对照](https://www.gancube.com/pages/introduction)与 [SpeedCubeShop 的 E V2 说明](https://speedcubeshop.com/products/gan-356-i-carry-e-3x3-magnetic-bluetooth-smart-cube)可交叉核对。 |
| 三阶 GAN i Carry 4 | 无 | [官网系列对照](https://www.gancube.com/pages/introduction)将这款列在 i Carry 系列。[独立产品对比](https://cubefluent.com/en/articles/smart-cube/)也指出其只记录面转动。注意与 i4 区分。 |
| 三阶 Monster Go AI（MG3 Ai，GAN 相关产品） | 公开资料倾向无 | [经销商对比](https://strefa-kostek.pl/en/monster-go-ai-3x3x3-5347.html)明确写明其仅追踪面转动。限该文所述版本，其他批次待核实。 |

**资料冲突和空缺。** [Kitsune Cube 的兼容表](https://github.com/gisketch/kitsune-cube)把 i Carry 初代、S 和 Monster Go 3Ai 标为有陀螺仪，但同一表格也明确标为尚待测试。i Carry 两款以上述官方系列对照和各自的规格为准，Monster Go 保留不确定性。该表也提到 GAN 14 ui FreePlay，本次未找到足以确认这一名称和硬件的官方资料。仅凭「GAN」「i」「Maglev」或某个协议代际，不能认定具体硬件。没有查到单独规格的联名版、特别版和未指明后缀的型号，建议用真机核实。

## 从本次连接能判断什么

公开实现给出的姿态是随时间变化的**四元数**，用四个数描述魔方朝向，还可带三轴角速度。面转动码用来记录哪一面拧了多少。用户可以只转动整个魔方而不改变任何面，所以只看面转动无法补出准确朝向。

| 协议 | 可以观察的信号 | 如何理解 |
| --- | --- | --- |
| GAN Gen2 | [硬件信息的支持位](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L488-L506)与[类型 0x1 的姿态事件](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L383-L410) | 设备声明支持和本次正在上报可以分开记录。 |
| GAN Gen3 | [参考驱动的 Gen3 实现](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L533-L821)没有处理姿态事件 | 仅据该实现无法判断全部同代硬件。 |
| GAN Gen4 | [类型 0xEC 的姿态事件](https://github.com/poliva/smartcube-web-bluetooth/blob/2077416d6c828ec926dee424cf1bbfe4c0f25a47/src/gan-cube-protocol.ts#L1127-L1164) | 参考驱动观察本次是否收到姿态帧。只收到转动帧时，仍可能处于省电模式。 |

这些协议资料来自社区驱动，并非厂商对所有固件的承诺。以 GAN251 ui 为例，公开驱动记录了 `GAN251ui_` 和 `GANic251_` 两种名称。按 `GANic` 前缀一律排除陀螺仪会误判。对新品应分别观察**设备声明、当前姿态帧、目标 App 显示**，避免把其中一项当作另外两项的证据。

## 魔友复测建议

1. 用魔方星球直连，选择可显示整方朝向的练习页面。若该型号有陀螺仪开关，记录当前设置。保持六个面不动，把整方分别绕两个不同方向缓慢转动，再转回原位。
2. 断开直连，改由中转手机连接。在另一台设备的目标 App 内重复同样动作，再做一次 R、R′。分别观察整方朝向、面转动和恢复后的图案。
3. 反馈时注明型号全称、固件版本、节电设置、中转软件版本、目标 App 版本，以及直连与转译两次的表现。无需提供蓝牙地址、账号或完整设备名称。

目前已有魔友反馈 GAN i4 转奇艺 Smart Player Pro 时面转动正常，整方朝向没有跟随。这条记录适用于该次测试，不能据此推断 GAN i4 缺少陀螺仪，或奇艺所有硬件和软件均不显示姿态。
