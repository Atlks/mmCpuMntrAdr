# CpuMonitr 技术实现总结

状态栏实时显示 CPU / 内存占用百分比的 Android 应用。本文档记录关键技术点、踩坑与解决方案。

---

## 1. 运行环境（实测）

| 项 | 值 |
|----|----|
| 设备 | Xiaomi Redmi 24090RA29G (MIUI) |
| minSdk / target / compile | 24 / 34 / 34 |
| AGP | 8.2.0 |
| Gradle | 8.9（用本地 wrapper 缓存，免联网下载） |
| JDK | 21（AGP 8.2 + Gradle 8.9 兼容；本机无 JDK 17） |
| Kotlin | 1.9.20 |
| build-tools | 34.0.0 |

构建命令（用缓存 gradle，避免 wrapper jar 缺失）：
```powershell
$env:JAVA_HOME = "...jdk-21..."
$env:ANDROID_HOME = "...Android\Sdk"
& "...gradle-8.9\bin\gradle.bat" assembleDebug --no-daemon --console=plain
```

---

## 2. CPU 占用采集

### 关键结论：`/proc/stat` 在 MIUI 上被 SELinux 禁止
用 `run-as com.example.cpumonitr cat /proc/stat`（以 App 的 SELinux 上下文）实测 → **`Permission denied`**；而 shell 身份能正常读到 `cpu ...` 行。
即高版本 Android/MIUI 的 SELinux 域 `untrusted_app` 不允许读 `/proc/stat`，原实现 `File("/proc/stat").readLines()` 抛异常被 catch 吞掉 → **CPU 恒为 0%**。

### 数据源可读性实测（App 上下文）
| 路径 | App 可读 | 说明 |
|------|---------|------|
| `/proc/stat` | ❌ Permission denied | SELinux 拦截 |
| `/proc/loadavg` | ❌ | 同样被禁 |
| `/sys/devices/system/cpu/online` | ✅ `0-7` | 在线核心范围 |
| `/sys/.../cpuN/cpufreq/scaling_cur_freq` | ✅ | 当前频率(kHz) |
| `/sys/.../cpuN/cpufreq/scaling_max_freq` | ❌ | 被禁 |
| `/sys/.../cpuN/cpufreq/stats/time_in_state` | ✅ | 频率驻留时间(µs)，但 park 核不累加、口径为"频率活跃度"→ **不准** |
| `/sys/.../cpuN/cpuidle/stateM/time` | ✅ | **各 idle 状态累计时间(µs)** ← 采用 |

### 最终方案：`cpuidle` idle 时间法
`time_in_state` 实测在满载时增量几乎为 0（核心 park 时不累加），且其比值是"频率活跃度"非利用率，导致读数偏低（15% vs CPU Bar 90%）。改用 `cpuidle/stateM/time` 直接量 idle：
```
idle_c = Σ_M Δ(state_M.time)        // 该核所有 idle 状态时间增量
busy_c = Δt - idle_c
usage  = Σ busy_c / (Δt × N) × 100   // 与 CPU Bar 同口径
```
- `lastIdle` 用 `HashMap<Int,Long>` 按核保存，`lastWallUs` 用 `System.nanoTime()/1000` 记墙上时间(µs)。
- 首次只建基线返回 0，第二次起有效；采样周期 1s。
- `busy<0` 钳到 0（多状态时间抖动保护）。
- 详见 [`CPU_ALGORITHM.md`](CPU_ALGORITHM.md)。

### 验证
真机：空闲 ~26%、6 进程满载 ~62%，量级与趋势与 CPU Bar 一致，不再恒 0/偏低。

### 踩坑
- **`RandomAccessFile.readLines()` 不存在** → 改 `java.io.File(...).readLines()`。
- **CPU 恒 0 排查**：`run-as` 读 `/proc/stat` 确认 SELinux 拦截 → 换 `time_in_state`。

---

## 3. 内存占用采集

`ActivityManager.getMemoryInfo(MemoryInfo)`：
```
usage = (totalMem - availMem) / totalMem * 100
```
同时给出 `Used: xMB / yMB` 明细。`totalMem` 需 API 16+（已满足 minSdk 24）。

---

## 4. 状态栏显示 —— 两种方案

普通 App 无法把自定义内容插入系统状态栏的自动布局队列。实现"状态栏显示"只有两条路：

### 方案 A：悬浮窗 Overlay（浮动覆盖）
- `WindowManager` + `TYPE_APPLICATION_OVERLAY`，flags 含 `FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，`gravity = TOP`，`height = status_bar_height`。
- 半透明黑底 + 白字 TextView，每 2 秒 `setText`。
- 优点：可显示任意文字。缺点：**浮在状态栏之上，与系统图标重叠，不会"自动排列"**。
- `status_bar_height` 通过 `resources.getIdentifier("status_bar_height","dimen","android")` 获取。
- 权限：`SYSTEM_ALERT_WINDOW`。

### 方案 B：通知小图标动态渲染（自动排列）✅ 推荐
- 用 `Canvas` 把百分比文字画成 `Bitmap`（**白色文字 + 透明背景**），转 `Icon.createWithBitmap()`，`setSmallIcon(Icon)`。
- 通知小图标由系统**自动排列进状态栏**，不浮动、不重叠。
- 关键：状态栏图标是 **alpha mask**（只取透明度通道，颜色被系统前景色替换），所以必须用**白色不透明文字 + 透明背景**，否则显示不出。
- 宽度自适应：`widthPx = max(textWidth + padding, heightPx)`，高度取 24dp×density，系统按状态栏高度缩放。
- 每次刷新重新生成 Icon 并 `notify()`。
- 限制：单条通知只有一个 smallIcon，文字过长会被状态栏裁切，宜用紧凑格式（如 `C0% M66%`）。

### 图标工厂（方案 B 核心）
```kotlin
object StatusBarIconFactory {
    fun create(context: Context, text: String): Icon {
        val density = context.resources.displayMetrics.density
        val h = (24 * density).toInt().coerceAtLeast(48)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD)
            textSize = h * 0.60f
        }
        val tw = paint.measureText(text)
        val w = (tw + 6 * density).toInt().coerceAtLeast(h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(text, (w - tw) / 2f,
            h / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        return Icon.createWithBitmap(bmp)   // API 23+
    }
}
```

### 方案 B 的 MIUI 限制（实测）
`dumpsys notification` 确认系统已接受动态图标 `Icon(typ=BITMAP size=156x49)`，但 **MIUI 不渲染第三方服务通知的状态栏图标**（即使 `IMPORTANCE_LOW`）。结论：方案 B 在原生 Android 自动排列生效，在小米上被屏蔽。

### 找空位算法（Auto Position，方案 A 增强）
普通 App 运行时截屏只能用 `MediaProjection`（需用户授权录屏，Android 14 还要 `FOREGROUND_SERVICE_MEDIA_PROJECTION` + 服务声明 `mediaProjection` 类型）。
流程：`MainActivity` 发起授权 → 把 `resultCode/data` 连同挖孔区间传给 `MonitorService` → 服务 `createVirtualDisplay` 截一帧 → `autoPosition(bitmap, exLeft, exRight)`：
- 取状态栏高度那一带，逐列算最大亮度 `colMax[x]`。
- 连续 `colMax < 阈值(90)`（黑底）的区间即空位，要求长度 ≥ 文字宽 + 边距。
- **避开摄像头挖孔**：挖孔在截屏里是纯黑，会被误判为空位。故从 `DisplayCutout.boundingRects` 取挖孔水平区间 `[exLeft,exRight]`，扫描时把该带强制视为"有内容"断开连续区，从而不会落到挖孔上。

### overlay 交互
- 手指拖动：`OnTouchListener` 改 `params.x` + `updateViewLayout`，`ACTION_UP` 存 `SharedPreferences("overlay_prefs")`。
- App 内滑杆 `◀ SeekBar ▶`：滑杆设绝对 x，按钮 ±60px 微调。
- 默认位置：避开中心挖孔带（放挖孔右侧，放不下则左侧）。

---

## 5. 保活架构（多层）

| 层级 | 机制 |
|------|------|
| 1 | Foreground Service（`specialUse` 类型，Android 14 必须声明） |
| 2 | 双服务互保：`MonitorService` ↔ `GuardService` 每 3 秒互查拉起 |
| 3 | `START_STICKY`：被杀后系统重建 |
| 4 | `AlarmManager.setExactAndAllowWhileIdle` 每 60 秒心跳 → `AliveReceiver` 检查拉起 |
| 5 | `BootReceiver`：开机自启（含厂商 QUICKBOOT 广播） |
| 6 | 电池优化白名单引导（防 Doze） |

- `explicitStop` 标志：用户主动停止时所有自启逻辑失效，避免"杀不掉"。
- 通知渠道 `IMPORTANCE_MIN` + `PRIORITY_MIN`，静默常驻。

---

## 6. 踩坑清单（构建期）

1. **adaptive-icon 报错 `<adaptive-icon> requires sdk >= 26`**：不能放在 `mipmap-mdpi/hdpi/...`。
   - 正解：`mipmap-anydpi-v26/` 放 `<adaptive-icon>`；`mipmap/`（无密度）放完整 vector 作 minSdk<26 fallback。
2. **清理脚本误删 `drawable/ic_launcher_foreground.xml`**：递归删 `ic_launcher*.xml` 时范围过宽，需重建。
3. **ViewBinding 未启用**：`buildFeatures { viewBinding = true }`，否则 `ActivityMainBinding` 找不到。
4. **`0x99000000` 超 Int 范围**：Kotlin 需写 `0x99000000.toInt()`。
5. **`RandomAccessFile.readLines()` 不存在**：见 §2。

---

## 7. 安装 / 权限（MIUI 专项）

- `adb install` 报 `INSTALL_FAILED_USER_RESTRICTED`：需在「开发者选项」开启 **「USB 调试（安全设置）」**（需登录小米账号），命令无法绕过。
- 悬浮窗权限：`adb shell appops set <pkg> SYSTEM_ALERT_WINDOW allow` 可放行 `addView`，但 MIUI 的 `Settings.canDrawOverlays()` 仍可能返回 `false`（两套开关）。
  - 对策：`OverlayMonitor.show()` **不依赖 `canDrawOverlays()` 拦截**，直接 `try addView`，靠异常兜底。
- 通知权限（Android 13+）：`POST_NOTIFICATIONS` 运行时申请。

---

## 8. 组件一览

```
MainActivity            启停 / 状态栏开关 / 权限引导 / 实时预览
service/MonitorService  核心前台服务，2 秒刷新通知 + overlay + 动态图标
service/GuardService    守护服务，互保拉起
receiver/BootReceiver   开机自启
receiver/AliveReceiver  闹钟心跳检查
util/SystemMonitor      CPU/内存采集
util/OverlayMonitor     状态栏悬浮窗（方案 A）
util/StatusBarIconFactory 状态栏动态文字图标（方案 B）
util/KeepAliveHelper    AlarmManager 封装
```
