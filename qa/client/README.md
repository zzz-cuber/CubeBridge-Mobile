# 独立客户端互操作测试

运行在 Windows，使用 Node.js 22、支持 --release 8 的 JDK 17 以上版本、esbuild 0.27.2，以及 [poliva/smartcube-web-bluetooth 固定版 ZIP](https://codeload.github.com/poliva/smartcube-web-bluetooth/zip/2077416d6c828ec926dee424cf1bbfe4c0f25a47)。源码包不含外部库、录制或 npm 依赖。

1. 下载该 ZIP，保留原件，另解压到工作目录。ZIP 的 SHA-256 为 78915a064a43130ad2e0a8d58c1eadba7274de14a71a38f0e76521bc37caa094。脚本检查这一份归档，重新打包会改变哈希。
2. 在解压后含 package-lock.json 的目录执行 `npm.cmd ci --omit=dev --ignore-scripts --no-audit --no-fund`，准备好 node_modules。另备 esbuild 的 Windows 原生程序。本轮使用上游锁定的 @esbuild/win32-x64 0.27.2，esbuild.exe 的 SHA-256 为 2c9cd2a3e77a434394e4de328dad9fc09c85d2b528db3ae040f07ff84877f5c3。
3. 在 CubeBridgeMobile 根目录执行以下命令，路径换成实际位置。

~~~powershell
.\qa\client\run.ps1 -Zip ".\dependencies\poliva.zip" -Modules ".\dependencies\client\node_modules" -Esbuild ".\dependencies\esbuild.exe" -JdkBin ".\dependencies\jdk\bin"
~~~

脚本在临时目录编译 Java 虚拟外设，将 Check.ts 和未改动的上游 TypeScript 驱动一起构建，测试时不访问互联网。运行结束清除该临时目录。19 组包含 GAN iCarry、i3、i4，魔域 MY32 A/B 和奇艺 SC。奇艺分别用普通设置和旧 XMD 偏好，均须输出 SC 且姿态为零，各测默认逐条接收、附带历史逐条接收、附带历史每六步抽收一包三组。每组 360 步，核对侧面、方向、顺序、最终图案、启动查询、控制指令和姿态输出为零。

蓝牙服务和通知由模拟器连接。GAN 客户端显式请求硬件、图案和电量。奇艺与 GAN 使用虚拟广播中的厂商标识。上游的 MY32 驱动假设两字节前缀，项目采用的安卓布局有三字节前缀，因此此项用已知的合成标识单独核对收发。广播布局另由 qa/ble 验证。不能用此项断言官方 WCU 一定能识别某台手机的广播。

第 20 版的 MY32 额外测试每 2、3 帧读取一次。跳过中间通知仅用于检查上游对历史的处理，不代表运行时总会合发。魔方星球只消费当前步的对照见 qa/ble 下的 ThreeSimulation。旧版兼容对照见 [验证记录](../../验证记录.md)。
