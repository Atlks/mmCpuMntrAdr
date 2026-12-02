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

### 原理
读 `/proc/stat` 第一行 `cpu`，字段为 user/nice/system/idle/iowait/irq/softirq/steal...。
两次采样求差值：
```
total = Σ 所有字段
idle  = idle + iowait
usage = (Δtotal - Δidle) / Δtotal * 100
```
`lastTotalCpu / lastIdleCpu` 用 object 单例字段跨调用保存。

### 踩坑
- **`RandomAccessFile.readLines()` 不存在** → 改用 `java.io.File("/proc/stat").readLines()`。
- **CPU 恒为 0% 排查方向**：
  1. 高版本 Android 对 `/proc/stat` 有 SELinux 限制，非特权进程可能读到受限/归零数据。
  2. 空闲时 `Δbusy` 本就接近 0，属正常低值。
  3. `MainActivity` 与 `MonitorService` 交替调用同一单例，采样间隔不固定。
  - 诊断手段：在 `getCpuUsage()` 内 `Log.d` 打印 `line / total / idle / Δtotal / Δidle / usage`，`adb logcat -d -s CPUDBG` 观察原始数据是否为真实值。

### 备选方案（若 /proc/stat 受限）
- 遍历 `/proc/stat` 各核心行 `cpu0..cpuN` 分别计算再平均。
- 读 `/proc/self/stat` 仅得本进程占用，不能代表整机（不适用）。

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
