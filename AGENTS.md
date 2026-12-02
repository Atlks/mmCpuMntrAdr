# AGENTS.md — AI 项目上下文

供 AI 编码助手（opencode / Cursor / Claude Code 等）快速理解本项目的约定、命令与关键坑点。修改代码前请先读本文档。

## 项目一句话

Android 应用，在**状态栏实时显示 CPU / 内存占用百分比**，多层保活。包名 `com.example.cpumonitr`。

## 技术栈与环境

- Kotlin + ViewBinding；AGP 8.2 / Gradle 8.9 / JDK 21 / Kotlin 1.9.20。
- minSdk 24，target & compile 34。
- 验证机型：Xiaomi Redmi 24090RA29G（MIUI）—— 很多行为以 MIUI 实测为准。

## 构建 / 安装 / 验证命令

本机无全局 gradle 与 wrapper jar，直接用缓存发行版：
```powershell
$env:JAVA_HOME = "C:\Users\attil\AppData\Local\Programs\jdk-21\jdk-21.0.6+7"
$env:ANDROID_HOME = "C:\Users\attil\AppData\Local\Android\Sdk"
& "C:\Users\attil\.gradle\wrapper\dists\gradle-8.9-bin\90cnw93cvbtalezasaz0blq0a\gradle-8.9\bin\gradle.bat" assembleDebug --no-daemon --console=plain
# 产物: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
- MIUI 安装报 `INSTALL_FAILED_USER_RESTRICTED`：需开发者选项开「USB 调试(安全设置)」。
- 悬浮窗权限：`adb shell appops set com.example.cpumonitr SYSTEM_ALERT_WINDOW allow`。
- 验证截图：`adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png`（PowerShell `>` 重定向会破坏 PNG 二进制，必须用 pull）。
- 以 App 的 SELinux 上下文测可读性：`adb shell run-as com.example.cpumonitr cat <path>`。

## 关键领域知识（务必遵守，否则功能失效）

1. **CPU 采集不能用 `/proc/stat`**：MIUI/Android SELinux 禁止普通 App 读 `/proc/stat`、`/proc/loadavg`，会抛异常被吞 → 恒 0。必须用各核 `cpuidle/stateM/time` 算 idle，`busy = Δt×核数 - Σidle`。详见 `CPU_ALGORITHM.md`。
2. **状态栏显示**：普通 App 无法把内容插入系统状态栏布局。两条路：overlay 悬浮窗（MIUI 可用，但浮动不自动排列）+ 通知小图标动态 Bitmap（原生 Android 自动排列，**MIUI 不渲染第三方服务通知图标**）。
3. **通知小图标是 alpha mask**：只能显示形状，必须用"白色不透明文字 + 透明背景"，颜色由系统决定。
4. **overlay 定位要避开中心摄像头挖孔**：从 `DisplayCutout.boundingRects` 取挖孔水平区间排除；截屏找空位算法需 `MediaProjection`（Android 14 要 `FOREGROUND_SERVICE_MEDIA_PROJECTION` + 服务声明 `mediaProjection` 类型）。
5. **保活**：前台服务(specialUse) + Monitor↔Guard 双服务互保 + START_STICKY + AlarmManager 心跳 + BootReceiver + 电池白名单。`explicitStop` 标志控制用户主动停止后不再自启。
6. **adaptive-icon 不能放低密度 mipmap 目录**：放 `mipmap-anydpi-v26`，minSdk<26 用 `mipmap/` 下 vector fallback。

## 代码约定

- 全 Kotlin，UI 用 ViewBinding（`buildFeatures { viewBinding = true }`）。
- 采集逻辑集中在 `util/SystemMonitor`；状态栏贴片在 `util/OverlayMonitor`；动态图标在 `util/StatusBarIconFactory`。
- 服务间通信走 `Intent` action + extra（见 `MonitorService` companion 常量）。
- 颜色 ARGB 整型字面量需 `.toInt()`（如 `0xE6A5D6A7.toInt()`），否则超 Int 范围编译失败。
- 采样周期当前 1s；内存变色三档：<33% 浅绿 / 33~70% 浅黄 / >70% 浅红，黑字。

## 不要提交

- `_shot.png`（临时截图）、`.env`、`software_list.md`、`local.properties`、`build/`。
- 仅提交 `app/`、根目录文档与构建配置；提交前用 `git status` 核对。

## 文档索引

- `README.md` 总览 / `ARCHITECTURE.md` 架构 / `TECH_NOTES.md` 技术总结 / `CPU_ALGORITHM.md` CPU 算法专文 / `CHANGELOG.md` 变更。
