# 搬瓦工助手

搬瓦工助手是面向 BandwagonHost VPS 的第三方 Android 客户端，支持 Android 8.1 及以上版本。

在 KiwiVM 控制面板打开 API 页面，取得该主机的 VEID 和 API Key。在应用中选择「添加主机」，输入两项凭据，再点「验证并保存」。可以在「主机列表」中切换多台主机。

- **概览**显示运行状态、资源和本周期流量，以及近 32 个 CPU、网络和磁盘采样点。可直接打开 SSH 终端。
- **用量**绘制 KiwiVM 返回的 CPU、网络 I/O 和磁盘 I/O 采样。
- **维护 → 快照与备份**支持创建、保留、删除和恢复快照，也可以把自动备份复制为快照后再恢复。
- **维护**支持开机、关机、重启、强制关机、重置 root 密码、重装系统和迁移机房。重装、恢复快照和迁移需要输入目标 VEID 确认。
- **维护 → SSH 终端**打开交互式终端。确认 SSH 地址、端口和用户名后，在手机上输入 SSH 密码，或选择私钥文件并输入对应口令。首次连接时核对服务器的 SHA-256 主机指纹。终端支持同一会话内的当前目录、环境变量和连续输出，以及方向键、Tab、Esc 和 Ctrl+C。可用 `echo $?` 查看上一条命令的退出码。
  选中「记住 SSH 密码」后，App 在登录成功时使用 Android Keystore 加密保存密码。再次打开相同主机时可留空使用。可在登录页删除已保存的密码。
- **右上角 ⋮ → 外观**可切换浅色和深色。默认浅色，应用会记住主题选择。
- **右上角 ⋮ → 检查更新**读取 GitHub 上的最新正式版。发现新版本时可在 App 内下载，校验通过后点「安装更新」，按 Android 提示完成安装。首次使用时，系统会要求允许此应用安装 APK。

应用直接通过 HTTPS 请求 `api.64clouds.com`。主机资料使用 Android Keystore 中的密钥加密保存。KiwiVM 返回的新 root 密码仅在操作结果对话框中显示，可按需复制。迁移、重装和快照等任务的成功回执表示 KiwiVM 已接受请求，进度可在控制面板查看。

## 构建

构建需要 JDK 17 或 21 以及 Android SDK 36。可用 Android Studio 打开工程根目录。命令行构建需要先配置 `JAVA_HOME` 和 `ANDROID_HOME`，再运行下面的命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

本地调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。构建可自行签名的包使用 `:app:assembleRelease`。覆盖安装要求使用现有签名证书或 Android 认可的签名轮换链。

正式 APK 在 [GitHub Releases](https://github.com/Che-Eridanus/bandwagonhost-assistant/releases) 下载。发布时递增 `versionCode`，使用同一发布签名及其签名轮换链，按 `v<versionName>` 创建 Release，附件命名为 `BandwagonHost-Assistant-<versionName>.apk`。应用使用该附件的 GitHub SHA-256 校验值、包名、版本及签名判断是否可安装。

SSH 使用 [JSch](https://github.com/mwiede/jsch) 和 [Bouncy Castle](https://www.bouncycastle.org/download/bouncy-castle-java/)。终端页面内置 xterm.js 6.0.0 和 Fit Addon 0.11.0，许可证位于终端资源目录。

## 接口参考

[BandwagonHost 官方网站](https://bandwagonhost.com/) · [KiwiVM API 字段参考](https://pkg.go.dev/github.com/lroolle/bwg-cli@v0.2.1/kiwivm)
