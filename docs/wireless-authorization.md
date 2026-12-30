# 内置无线调试授权的离线使用与排查

内置授权在启动后通过本机回环端口工作。要在断开 Wi-Fi、切流量、关闭无线调试或进入飞行模式时尽量保持授权，可先在开发者选项里手动打开 **USB 调试**，并在使用期间保持开启，无需接线。只授权可信电脑。应用不会替用户开启 USB 调试。若不想启用 USB 调试，可以保留无线调试，但断开 Wi-Fi 时系统仍可能关闭它。

普通 Android 应用无法保证服务持续到重启。厂商策略、调试服务重启、内存压力或用户停止授权均可能中断服务。重启后须重新启动服务，已配对的设备通常不用重新配对。

## 为什么会断

1. [AdbDebuggingManager](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/adb/AdbDebuggingManager.java) 会在 Wi-Fi 关闭或网络断开等情况下清除 `adb_wifi_enabled`。[AdbService](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/adb/AdbService.java) 在 USB、无线两种调试都关闭时请求停止 `adbd`。3.1.0 自动恢复开关也能触发这条路径，而且在恢复前就报告了成功。
2. [init](https://android.googlesource.com/platform/system/core/+/android16-release/init/service.cpp) 和 [libprocessgroup](https://android.googlesource.com/platform/system/core/+/master/libprocessgroup/processgroup.cpp) 可按 cgroup 清理服务进程。若内置进程仍在该组，会一并退出。`setsid`、二次派生和 PPID 变为 1 都不能证明 cgroup 已改变。客户端探测不到进程也无法单独证明它收到了 SIGKILL。
3. [AOSP shell 策略](https://android.googlesource.com/platform/system/sepolicy/+/refs/heads/main/private/shell.te) 提供 cgroup 读取权限，不能假定 shell 有写权限。[Shizuku 启动器](https://github.com/RikkaApps/Shizuku/blob/master/manager/src/main/jni/starter.cpp) 仅在 UID 0 下尝试迁移。[Shizuku 使用指南](https://shizuku.rikka.app/guide/setup/) 也提醒保留 USB 调试。[Sui](https://github.com/RikkaApps/Sui) 使用 Magisk 等特权环境，[Brevent 公开仓库](https://github.com/brevent/Brevent) 未提供足以确认其当前服务进程机制的源码。没有找到适用于普通 UID 2000、跨厂商且公开支持的系统服务启动接口来保证此进程脱离原 cgroup。
4. [PhantomProcessList](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/am/PhantomProcessList.java) 从 AMS 管理的应用进程及其 cgroup 查找子进程。由 adbd 派生的 shell 进程不能直接归因于应用的 phantom 进程上限。本实现不更改系统清理策略。

## 实现选择

- [ADB services](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/services.cpp) 和 [shell_service](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/shell_service.cpp) 表明旧式 `shell:` 和 `exec:` 都可能转为 raw 模式的 PTY。使用 `shell,v2,raw:`，处理拆包、标准错误和退出帧。令牌只通过启动管道传递，不写进脚本、临时文件或诊断。启动时切到根目录，使用新会话和短生命周期中间 shell，关闭临时输入描述符、重定向输出、设置进程名。缺少 setsid 时回退到 nohup。未引入原生库，也没有在 ART 启动后遍历关闭虚拟机正在使用的文件描述符。
- [Settings.Global.ADB_ENABLED](https://developer.android.com/reference/android/provider/Settings.Global#ADB_ENABLED) 对第三方应用固定返回 0。启动时由已获授权的 shell 读取。用户手动开的无线调试保持原样。仅当应用临时打开且 USB 调试关闭或未知时，提示是否保留这次的无线调试。取消、离开或 60 秒超时按恢复处理。恢复后延迟 1.2 秒并复查同一 PID，再读回开关。延迟清理也会由后续前台探测发现。
- 保留仅绑定 `127.0.0.1` 的协议。可离线重连，沿用二进制流、独立错误输出、输入和退出码。[AOSP 网络过滤](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/bpf/progs/netd.c) 对回环豁免 BACKGROUND 规则，但无法由此推断所有厂商、防火墙和省电策略都会放行。拒绝权限与普通连接失败分开提示。Android 17 的局域网权限继续用于发现，活跃会话不依赖 mDNS。
- Binder 可跳过网络栈并监听进程死亡。大流需经文件描述符传递，还需处理背压、取消、进程退出和应用重启后的 Binder 重发。[Shizuku 的服务](https://github.com/RikkaApps/Shizuku/blob/master/server/src/main/java/rikka/shizuku/server/ShizukuService.java) 依赖非 SDK 的 Provider 获取和兼容调用。Binder 或双通道仍会随同一服务进程死亡，且引入 Android 11–17 的跨版本维护成本。没有增加导出 Provider 或隐藏 API。
- 探活统一检查协议、UID、PID，瞬时失败间隔 200 和 400 毫秒重试。连接建立前可重试一次，命令发送后不自动重放。命令应答有超时，传输时取消超时。旧 PID 文件不再用于杀进程，文件锁防止重复启动。保持协议版本 1，APK 更新后可尝试重连旧服务。更新前启动的实例不会自动获得新启动逻辑，必要时手动停止再启动。

## 真机验收

请在 Android 11–17 可用设备上分别测试，覆盖原生系统和 HyperOS、ColorOS、OriginOS、兼容 Android 应用的 HarmonyOS、One UI。记录系统版本、SELinux 状态和省电设置。验证 USB 调试关闭场景时不要靠连接着的 USB 调试会话观测，这会改变实验条件。

1. 分别以 USB 调试开启、关闭两种状态配对，记录诊断中的 `adbEnabledAtLaunch`、`adbWifiEnabled`、`adbdPidAtLaunch`、`wirelessLastPid`、`wirelessParentAtLaunch`、`wirelessCgroupAtLaunch`。查看 cgroup 路径中是否含 adbd 的 PID。无法读取时保留未知。
2. 手动打开、自动打开分别测试。自动打开时覆盖“关闭并复查”、保留、超时和离开。确认失败时无提前成功通知，并核对 `wirelessRestore`、`wirelessRestoreTimeMs`、`wirelessLastDisconnect` 和 `wirelessLastProbeError`。`probe_failed` 只表示恢复后失联。
3. 依次关闭无线调试、断 Wi-Fi、切流量、开飞行模式。每项单独从已启动状态开始，等待至少两轮概览探测，读取游戏目录并做一次大文件导出。核对 `wirelessDaemonPid` 与启动 PID 一致。重试时不要重复执行写入命令。
4. 退后台、锁屏省电、限制后台联网、杀应用后无网重开、覆盖更新后再读目录。区分进程消失、权限拒绝和暂时探活失败。手动停止后应保持停止。重启后旧端口不得继续使用。
5. 复测外部 Shizuku、Root、手填端口、配对通知和撤销配对。诊断不得包含私钥、令牌、配对码或原始启动响应。

## 本地验证记录

基于 `9837f38`（v3.1.0）。以下命令通过，使用 JDK 25 和 Android SDK 37。`-x syncLoaderAssets` 跳过载荷同步，Debug 包仅用于构建和 DEX 验证。

```powershell
$env:ANDROID_HOME = "D:\Android\Sdk"
.\gradlew.bat --no-daemon --console=plain --no-configuration-cache :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.hiynet.aspatoys.installer.wireless.*" --tests "com.hiynet.aspatoys.ui.loader.OverviewStepTest" --tests "com.hiynet.aspatoys.data.diagnostics.DiagnosticExporterTest" -x syncLoaderAssets :app:assembleDebug
python tools/check-dex-visibility.py --apk app/build/outputs/apk/debug/app-debug.apk
```

- 无线授权 43 项、概览 11 项、诊断 9 项，共 63 项通过，无跳过。覆盖 shell v2 分帧、恢复后关闭本机服务、重连、6 MiB + 13 字节双向二进制流与并发探活。旧客户端在新增 raw 通道断言下失败。
- Debug APK 共 19 个 DEX、21,545 个类，跨包可见性违规 0 项。Git Bash 下通过模拟命令检查了两条启动脚本的输入管道和端口发布。未在 Android 的 mksh、ART 或 SELinux 下实测。
- `adb devices -l` 无连接设备，本机 SDK 无模拟器。上面的真机验收仍待执行。

### 改动文件

- `app/src/main/java/com/hiynet/aspatoys/installer/wireless/` 下的 `AdbClient.kt`、`BuiltinRemoteProcess.kt`、`ShellDaemon.kt`、`ShellDaemonProtocol.kt`、`SystemPages.kt`、`WirelessFailure.kt`、`WirelessPairingService.kt`、`WirelessSession.kt`、`WirelessShellManager.kt`。
- `app/src/main/java/com/hiynet/aspatoys/ui/loader/` 下的 `OverviewScreen.kt`、`WirelessSetupSheet.kt`、`WirelessSetupSteps.kt`。
- `app/src/main/java/com/hiynet/aspatoys/data/diagnostics/DiagnosticExporter.kt`。
- `app/src/test/java/com/hiynet/aspatoys/installer/wireless/` 下的 `ShellDaemonProtocolTest.kt`、`WirelessFailureTest.kt`、`WirelessSessionTest.kt`。
- `docs/wireless-authorization.md`。
