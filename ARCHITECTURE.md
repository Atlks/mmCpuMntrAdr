# CpuMonitr 架构文档

在 Android 状态栏（通知栏）实时显示 CPU 与内存占用百分比，并多层保活的常驻应用。

- 包名: `com.example.cpumonitr`
- minSdk: 24 / targetSdk & compileSdk: 34 (Android 14)
- 语言: Kotlin / 构建: AGP 8.2 + Gradle

## 1. 目录结构

```
app/src/main/java/com/example/cpumonitr/
├── MainActivity.kt              # 控制界面（启动/停止、权限与电池优化引导）
├── service/
│   ├── MonitorService.kt        # 核心前台服务：通知栏显示 CPU/MEM
│   └── GuardService.kt          # 守护服务：与 Monitor 互拉保活
├── receiver/
│   ├── BootReceiver.kt          # 开机自启
│   └── AliveReceiver.kt         # AlarmManager 心跳检测拉起
└── util/
    ├── SystemMonitor.kt         # CPU/内存数据采集
    └── KeepAliveHelper.kt       # AlarmManager 定时唤醒封装
```

资源：`res/`（layout、drawable 图标、mipmap 蓝底 CM 自适应图标、values）。

## 2. 核心组件职责

### MonitorService（前台服务 / 主进程）
- `startForeground` 常驻通知，标题为应用名，内容显示 `CPU:45%  MEM:62%`，展开含 `Used: xMB / yMB`。
- `Handler` 每 **2 秒**刷新一次通知数据。
- 通知渠道 `IMPORTANCE_MIN`（静默、无声音振动）。
- `onStartCommand` 返回 `START_STICKY`：被系统杀死后自动重建。
- `onDestroy` 中 `restartSelf()`（非显式停止时 1s 后自我重启）。

### GuardService（守护服务）
- 独立前台服务，与 MonitorService 形成**双服务互保**。
- `Handler` 每 **3 秒**检测 `MonitorService.isRunning`，死亡则拉起。
- `onDestroy` 中 `restartGuard()` 自我重启。
- `explicitStop` 为真（用户主动停止）时所有自启逻辑失效，避免"杀不掉"。

### SystemMonitor（数据采集）
- **CPU**: 读 `/proc/stat`，两次采样差值计算总占用率（user+nice+system+idle+iowait...）。
- **内存**: `ActivityManager.getMemoryInfo()`，用 `(totalMem - availMem)/totalMem` 计算占用百分比及已用/总量 MB。

### KeepAliveHelper（定时唤醒）
- `AlarmManager.setExactAndAllowWhileIdle`（`ELAPSED_REALTIME_WAKEUP`），每 **60 秒**发一次 `ACTION_CHECK_ALIVE` 广播。
- Android 12+ 无精确闹钟权限时降级为 `setAndAllowWhileIdle`。

### Receiver
- `BootReceiver`: 监听 `BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED` / 厂商 `QUICKBOOT_POWERON`，开机启动 MonitorService。
- `AliveReceiver`: 收到心跳广播，若服务未运行则拉起并重新排程下一次闹钟。

### MainActivity
- 请求 Android 13+ 通知权限（`POST_NOTIFICATIONS`）。
- 引导用户加入**电池优化白名单**（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）。
- 启停开关 + 实时数据预览。

## 3. 保活策略（多层）

| 层级 | 机制 | 说明 |
|------|------|------|
| 1 | Foreground Service | 前台常驻，通知栏持续显示 |
| 2 | 双服务互保 | Monitor ↔ Guard 互相检测并拉起 |
| 3 | START_STICKY | 进程被杀后系统重建服务 |
| 4 | AlarmManager | 每分钟精确闹钟唤醒 AliveReceiver 检查存活 |
| 5 | BootReceiver | 开机自启（含厂商快速重启广播） |
| 6 | 电池优化白名单 | 防 Doze 模式杀后台 |

## 4. 权限清单（AndroidManifest.xml）

- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`（Android 14 需声明 `specialUse` 类型）
- `POST_NOTIFICATIONS`（Android 13+ 通知）
- `RECEIVE_BOOT_COMPLETED`（开机自启）
- `WAKE_LOCK`、`SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`（心跳闹钟）
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（电池白名单）

## 5. 平台限制与注意事项

- **Android 12+**：后台启动前台服务受限，依赖 BOOT / 广播 / 闹钟唤醒时需用户先主动操作或加白名单。
- **Android 14**：前台服务必须声明类型，本应用使用 `specialUse` 并附子类型说明。
- **国产 ROM**（MIUI/EMUI/ColorOS 等）：需在系统设置手动允许「自启动」「后台运行」，仅靠代码无法完全保活。
- **CPU 数据**：读 `/proc/stat` 为全系统总占用，非本应用占用。
- 图标为蓝底 (`#1565C0`) + 白色 `CM` 自适应图标。

## 6. 构建与安装

```bash
# 构建 Debug APK
./gradlew assembleDebug
# 产物: app/build/outputs/apk/debug/app-debug.apk

# ADB 安装
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
