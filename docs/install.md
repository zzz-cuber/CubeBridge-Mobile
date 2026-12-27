# 在安卓手机上安装 CubeBridge Mobile

**魔友测试版 0.2.0-beta.22 · 构建 25**　｜　制作者 **z的三次方**

**[下载 APK，直接安装](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22.apk)**　·　[下载带说明和源码的完整测试包](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22-test-kit.zip)　·　[查看本版发布页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.22)

> **最快的方法**　用安卓手机的浏览器打开本页，点「下载 APK，直接安装」。下载完成后，在浏览器的下载列表里点文件，进入系统安装界面，再点「安装」或「更新」。

## 哪台设备要装

- **中转手机**需要 Android 8.0 或更高版本，能安装安卓 APK，并支持低功耗蓝牙扫描和广播。手机只支持扫描时，可能能搜到实物，却无法让另一台设备搜到虚拟魔方。
- **另一台设备**平时只需运行原厂 App，例如魔方星球、WCU CUBE 或 Smart Player Pro。可以用另一部手机，也可以用平板等兼容设备。iPhone、iPad 和不兼容安卓 APK 的系统不能安装这份 APK。
- **魔方星球提示「指令未识别」时**，如果选用内置回传或常用协助，请在另一台安卓手机或平板也安装同一版。打开 CubeBridge，选「三阶」，在首页点「协助手机核对广播」。协助端不需要搜索实体魔方。[查看核对步骤](sc-gan.txt)
- **只有一部安卓手机和魔方**时，可用「单机验转」先检查这台手机能否收到转动。跨品牌连接还需要另一台设备运行目标 App。

## 选哪个文件

| 下载项 | 怎么用 |
| --- | --- |
| [`CubeBridge-Mobile-0.2.0-beta.22.apk`](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22.apk) | **大多数魔友只需要这一个。** 直接在安卓手机上打开，无需解压。 |
| [`CubeBridge-Mobile-0.2.0-beta.22-test-kit.zip`](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22-test-kit.zip) | 想离线看说明和复测步骤时用。先解压 ZIP，点文件夹中与上面同名的 APK。 |
| `Source code (zip)`、`Source code (tar.gz)`、`Code → Download ZIP` | GitHub 提供的源码。装软件请回到上面第一项。 |
| `SHA256SUMS.txt`、`.html`、`.txt` | 校验值、离线工具或操作说明。看过即可，无需安装。 |

## 三种安装方法，任选一种

### 方法一　用手机浏览器下载并打开

1. 在安卓手机浏览器中打开[本版发布页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.22)，点顶部的 **下载安卓安装包 APK**。也可以展开页面下方的 **Assets**，点文件名以 `.apk` 结尾的那一项。
2. 微信内置浏览器无法下载时，点右上角 **… → 在浏览器打开**。没有这个选项，可以复制发布页链接，粘贴到手机浏览器的地址栏打开。
3. 等待下载完成，点通知栏的下载完成提示。也可以在浏览器菜单里打开 **下载管理 / 下载内容**，点 `CubeBridge-Mobile-0.2.0-beta.22.apk`。
4. 看到 Android 的安装界面后，核对系统显示的应用名为「CubeBridge 测试版」，再点 **安装**。从本项目同签名的 beta.21 等旧版升级可直接点 **更新**，不用先卸载。浏览器负责下载和打开文件，最后需要你在系统界面确认。

### 方法二　用「文件管理」打开已有文件

1. 打开 **文件管理 / 文件**，进入 **下载 / Download**。找不到时搜索 `CubeBridge` 或在「安装包」分类查找。如果浏览器设置了其他下载目录，可以从下载记录查看文件位置。
2. 拿到 ZIP 时先选 **解压到当前文件夹**，进入解压后的文件夹。只要找到 `CubeBridge-Mobile-0.2.0-beta.22.apk` 就能安装，无需再解压「开发者源码与许可.zip」。
3. 点 APK。若系统询问打开方式，选 **软件包安装程序 / 应用安装器**，再按提示安装。

### 方法三　从电脑传到手机

1. 在电脑上[下载 APK](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22.apk)。不要在电脑上双击运行。
2. 用支持数据传输的 USB 线连接并解锁安卓手机。在手机的 USB 通知里选择 **文件传输**，把 APK 复制到手机的 `Download` 文件夹。
3. 传输完成后，在手机上按方法二打开文件。使用这种方法无需启用 USB 调试。

## 遇到提示怎么办

| 手机上的情况 | 建议做法 |
| --- | --- |
| 提示「不允许安装未知应用」 | 先确认文件来自 [zzz-cuber/CubeBridge-Mobile](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/tag/v0.2.0-beta.22)。若愿意继续，点系统提示里的「设置」，只为刚才打开 APK 的浏览器或文件管理器开启「允许来自此来源的应用」。返回安装界面，必要时再点一次 APK。完成后可按原路径关掉。 |
| 找不到这项设置 | 在系统「设置」里搜索「安装未知应用」或「安装外部来源应用」。常见路径是「应用 → 特殊应用权限 → 安装未知应用」。不同手机名称可能不同。若设备策略禁止安装，请联系设备管理员。 |
| 下载的文件名以 `.apk.1.1`、`.apk.zip` 结尾，或点开显示乱码 | 从[本页的 APK 直链](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-0.2.0-beta.22.apk)重新下载原文件，等待下载完成。不要靠修改未知文件的后缀来安装。 |
| 解析软件包失败、安装包损坏 | 检查系统是否支持 Android 8.0 及以上的 APK，确认下载完整、存储空间充足，再重新下载核对。不能把源码 ZIP 当作 APK 打开。 |
| 提示签名冲突、无法覆盖、版本过低 | 先在已安装版本的「关于作者、签名与开源许可」核对版本和签名。确认下载来源及是否已有更高版本。请先保留旧版和连接记录，避免误删数据。 |
| 系统报告文件有害、来源可疑或校验不一致 | 先停止安装，核对来源和文件，不要关闭系统安全检测。 |

## 两种界面只装一次

安装后在页底核对 **0.2.0-beta.22**。全新安装默认打开三阶简洁版。升级后保留原有阶数、品牌、目标 App 和转译参数。

- 直接练习用 **简洁版**。若需要核对魔方星球广播，协助端选三阶，在搜索按钮下面点「协助手机核对广播」。
- 要看详细设置，点顶部 **全面版**。这里能调型号、自动姿态和转译模式。已连接时，可先看计数和性能，切回简洁版会保留当前会话。需改设置时先停止转译。
- 同一台设备下次打开会记住上次选择。[查看界面操作图](panels21.md)

## 安装完，先试四步

1. 打开蓝牙。安卓 12 及以上按提示允许「附近设备」，安卓 8 至 11 按提示授予定位权限并打开系统定位。
2. 新安装默认进入三阶。选「手上的魔方」和目标 App，先在其他 App 中断开实物，再轻拧唤醒，点「搜索附近魔方」。二阶请切换到「二阶」后按[二阶说明](g2m.txt)操作。
3. 选择实物并等待「手机广播」亮起。在另一台设备的**原厂 App 内**搜索手机显示的虚拟魔方名称，核对尾号后连接。能搜到就不用手动改蓝牙名。
4. 进入练习页，慢拧 **R、U、U′、R′**。看中转手机的步数和目标设备的画面是否逐步同步。异常时先保持连接，复制「测试与反馈 → 查看连接摘要」，按[模板](feedback.txt)描述设备和现象，发出前遮住个人信息与完整蓝牙地址。

### 转魔方星球，下次能直接连吗？

- 先只在中转手机上安装，另一台设备开魔方星球即可。第一次提示临时改名时可以选「只改名」直接试连。
- 手机计步但魔方星球没有反应，先保存摘要。若提示「指令未识别」，在中转端点「重开并核对广播」。另一台安卓设备装同版后点「协助手机核对广播」。回传时比对名称、六位码和尾号，中转端勾选「记住成功的广播」。等复查结束再回魔方星球连接。收到可识别查询并发出初始图案后，下一次同品牌同模拟型号可以先直接连接。
- 之前的旧版没有保存跨次核对结果。升级后若仍不跟转，可能需核对一次。安卓也可能轮换地址，若经常需要核对，可选用常用协助。请在两台安卓设备的三阶首页各自设置一次，之后在中转端广播时打开协助端三阶首页即可自动核对。配对码仅限自己的设备，请勿分享。
- 「记住广播后，下次自动临时改名」需另行勾选。停止转译时会尝试恢复。清除记录时，在三阶首页选相同的源品牌和魔方星球，再点「清除此路线的广播记忆」。

[查看常用协助和直接连接图解](broadcast22.md)　·　[详细手动核对步骤](sc-gan.txt)

**用 GAN 或魔域转奇艺时**，先用默认的「仅当前步」在练习页测试。先对照 24 步，再按奇艺给出的打乱完成一局。若步骤仍不完整，保持连接复制摘要，然后停止转译，在全面版点开「奇艺计时」，打开「附带历史步骤」后重连。另一台设备只需打开 Smart Player Pro。[查看开关位置](qiyi-timing.png) · [对照方法](qiyi-timing.txt)

## 怎么核对文件

本版 APK 的 SHA-256 为

```text
f1438fb170f3d9c21bd2c28b0403903ba177c974f93ac78dcadf9687846a63c6
```

还可以[下载离线核对页](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/CubeBridge-Mobile-apk-check.html)，用支持本地文件的浏览器打开，选择 APK 核对摘要。文件内容在本机处理。每次更新 APK 的文件摘要都会变化，**文件摘要和签名证书指纹是两项不同的信息**。原发布签名证书的 SHA-256 为

```text
3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7
```

[回到项目首页](../README.md)　·　[快速上手](quickstart.txt)　·　[核对全部附件](https://github.com/zzz-cuber/CubeBridge-Mobile/releases/download/v0.2.0-beta.22/SHA256SUMS.txt)

安卓操作参考　[浏览器下载记录](https://support.google.com/chrome/answer/95759?hl=zh-Hans&co=GENIE.Platform%3DAndroid) · [安装来源权限](https://support.google.com/pixelphone/answer/7391672?hl=zh-Hans) · [通过 USB 传输文件](https://support.google.com/android/answer/9064445?hl=zh-Hans)
