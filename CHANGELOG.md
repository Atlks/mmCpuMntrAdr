# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/) 规范。

## [1.0.0]

状态栏实时显示 CPU / 内存占用百分比的 Android 应用，含多层保活。

### Added
- **核心监控**：前台服务每 2 秒采集并显示 CPU、内存占用百分比；通知栏显示 `CPU:x% MEM:y%` 及内存明细（Used xMB / yMB）。
- **状态栏 overlay 显示**：用悬浮窗在状态栏区域显示紧凑 `Cx% My%`，半透明黑底白字。
- **通知小图标动态渲染**：用 Canvas 把百分比文字画成 Bitmap 作为 `setSmallIcon`，原生 Android 上自动排列进状态栏。
- **悬浮窗交互**：支持手指拖动、位置自动记忆；默认摆放避开中心摄像头挖孔。
- **移动滑杆**：App 内 `◀ SeekBar ▶` 一行，滑杆连续移动贴片、两侧按钮 ±60px 微调。
- **Auto Position 自动找空位**：通过 `MediaProjection` 截一帧状态栏，按"连续黑底且长度足够"算法找空位放置，并从 `DisplayCutout` 读取挖孔区间强制排除。
- **Keep Screen On 开关**：本 App 界面可见时保持亮屏（`FLAG_KEEP_SCREEN_ON`）。
- **多层保活**：前台服务 + 双服务互保(Monitor↔Guard) + `START_STICKY` + AlarmManager 60s 心跳 + 开机自启(含厂商 QUICKBOOT) + 电池优化白名单引导；`explicitStop` 标志保证用户主动停止后不自启。
- **应用图标**：蓝底(`#1565C0`) + 白色 `CM` 自适应图标（`mipmap-anydpi-v26` + 低版本 vector fallback）。
- **文档**：`ARCHITECTURE.md`（架构说明）、`TECH_NOTES.md`（技术实现总结）。

### Fixed
- **CPU 恒为 0%**：MIUI/Android SELinux 禁止普通 App 读 `/proc/stat`（异常被吞导致恒 0）。改用各核 `cpufreq/stats/time_in_state` 两次采样差值计算真实占用，最低频档驻留近似 idle。
- **构建失败 - adaptive-icon**：`<adaptive-icon>` 不能放在低密度目录，迁移到 `mipmap-anydpi-v26` 并补 vector fallback。
- **构建失败 - ViewBinding**：补 `buildFeatures { viewBinding = true }`。
- **构建失败 - readLines**：`RandomAccessFile` 无 `readLines()`，改用 `File.readLines()`。
- **构建失败 - Int 溢出**：`0x99000000` 加 `.toInt()`。

### Changed
- 状态栏 overlay 文本由 `CPU:x% MEM:y%` 精简为 `Cx% My%`，减少占用空间。

### 运行环境
- minSdk 24 / target & compile 34；AGP 8.2 + Gradle 8.9 + JDK 21 + Kotlin 1.9.20。
- 真机验证：Xiaomi Redmi 24090RA29G (MIUI)。
