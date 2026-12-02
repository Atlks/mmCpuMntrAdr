# CpuMonitr

在 Android **状态栏实时显示 CPU / 内存占用百分比** 的轻量监控应用，内置多层保活。

状态栏贴片示例：`C18% M59%`（背景按内存占用变色：绿 / 黄 / 红）。

---

## 功能特性

- **状态栏显示**：悬浮窗贴片实时显示 `Cx% My%`，背景按内存占用三档变色（<33% 浅绿、33~70% 浅黄、>70% 浅红），黑字高对比。
- **通知栏显示**：常驻前台通知显示 `CPU:x% MEM:y%` 及内存明细（Used xMB / yMB）。
- **通知小图标动态渲染**：把百分比画成 Bitmap 作为状态栏小图标，原生 Android 上自动排列（MIUI 不渲染第三方服务通知图标）。
- **贴片定位**：手指拖动 + 位置记忆；App 内 `◀ SeekBar ▶` 滑杆与按钮微调；默认避开中心摄像头挖孔。
- **Auto Position**：经 `MediaProjection` 截一帧状态栏，按"连续黑底空位"算法自动找空白处放置，并用 `DisplayCutout` 排除挖孔。
- **Keep Screen On**：本 App 界面可见时保持亮屏。
- **多层保活**：前台服务 + 双服务互保 + `START_STICKY` + AlarmManager 心跳 + 开机自启 + 电池白名单引导。

## 权限说明

| 权限 | 用途 |
|------|------|
| `FOREGROUND_SERVICE` / `..._SPECIAL_USE` | 常驻前台服务 |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Auto Position 截屏找空位 |
| `POST_NOTIFICATIONS` | 通知栏显示（Android 13+） |
| `SYSTEM_ALERT_WINDOW` | 状态栏悬浮窗贴片 |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |
| `WAKE_LOCK` / `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | 心跳保活 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 电池优化白名单 |

> 本应用不联网、不收集或上传任何数据；所有指标仅在本地读取与显示。

## 构建与安装

```bash
# 构建 Debug APK
./gradlew assembleDebug
# 产物: app/build/outputs/apk/debug/app-debug.apk

# ADB 安装
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

环境：minSdk 24 / target & compile 34；AGP 8.2 + Gradle 8.9 + JDK 21 + Kotlin 1.9.20。

## 使用

1. 打开 App → `START MONITOR` 启动监控（首次会请求通知与电池优化权限）。
2. `STATUS BAR DISPLAY` 开关状态栏贴片；`AUTO POSITION` 自动找空位（需授权录屏）。
3. 用 `◀ SeekBar ▶` 或手指拖动微调贴片位置（自动记忆）。

## 国产 ROM 保活提示

MIUI/EMUI/ColorOS 等需在系统设置中手动允许本应用 **「自启动」** 并加入 **「电池优化白名单」**，否则仅靠代码无法完全保活。MIUI 还需在开发者选项开启 **「USB 调试(安全设置)」** 才能用 adb 安装。

## 文档索引

- [ARCHITECTURE.md](ARCHITECTURE.md) — 架构与组件说明
- [TECH_NOTES.md](TECH_NOTES.md) — 技术实现总结与踩坑
- [CPU_ALGORITHM.md](CPU_ALGORITHM.md) — CPU 采集算法专文（SELinux 限制与最终方案）
- [CHANGELOG.md](CHANGELOG.md) — 变更日志

## License

[MIT](LICENSE)
