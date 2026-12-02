# Android 普通 App 获取整机 CPU 占用率：踩坑与最终算法

记录在 **Xiaomi Redmi 24090RA29G (MIUI)** 上，一个无 root、无系统权限的普通 App 如何拿到接近"真实利用率"的整机 CPU 占用，以及三种方案的演进与实测对比。

---

## 0. 什么是"CPU 占用率"

标准定义（与系统设置、CPU Bar 同口径）：

```
usage = busy时间 / 墙上总时间
```

- 单核：`busy_c = Δt - idle_c`，`usage_c = busy_c / Δt`
- 整机（N 核）：`usage = Σ busy_c / (Δt × N)`

其中 `Δt` 是两次采样的墙上时间差（µs），`idle_c` 是该核在 `Δt` 内处于 idle 的累计时间。

普通 App 的问题：**没有任何一个接口能直接给出这个数**，必须从内核暴露的计数文件里自己算，而这些文件大多被 SELinux 拦了。

---

## 1. 方案一：`/proc/stat`（失败）

经典做法：读第一行 `cpu user nice system idle iowait irq softirq steal ...`，两次采样求差：

```
total = Σ 所有字段
idle  = idle + iowait
usage = (Δtotal - Δidle) / Δtotal × 100
```

### 实测结论：被 SELinux 禁止
用 App 自身的 SELinux 上下文验证：

```bash
adb shell run-as com.example.cpumonitr cat /proc/stat
# cat: /proc/stat: Permission denied
```

shell 身份能读，App 身份（`untrusted_app` 域）被拦。原代码 `File("/proc/stat").readLines()` 抛异常被 `catch` 吞掉 → **CPU 恒为 0%**。

> 教训：`catch { return 0f }` 会掩盖 SELinux 拒绝，排查时应先打印异常。

`/proc/loadavg` 同样被禁。

---

## 2. 方案二：`cpufreq/stats/time_in_state`（不准）

`/sys/devices/system/cpu/cpuN/cpufreq/stats/time_in_state` App **可读**，每行 `频率 累计驻留时间(µs)`。

第一版尝试：用"最低频档驻留 ≈ idle"：

```
usage = (Δtotal - ΔminFreqTime) / Δtotal × 100
```

### 实测结论：口径错误 + 数据不可靠
诊断日志：

```
busy=1621 wall=2018879 cores=8 usage=0.01
```

即使跑 6 个满载进程，`time_in_state` 增量也几乎为 0。原因：
1. **`time_in_state` 只在核心 active 时累加**，核心被 park/offline 时完全不增长 → 活跃核数据缺失。
2. 该比值 `(total - 最低档)/total` 本质是"频率活跃度"，**不是利用率口径**。

结果：空闲时偏低（15%）、与 CPU Bar 差距巨大。放弃。

---

## 3. 方案三：`cpuidle/stateN/time`（最终方案 ✅）

`/sys/devices/system/cpu/cpuN/cpuidle/stateM/time` App **可读**，记录该核在每个 idle 状态（WFI、各深度睡眠）的累计驻留时间(µs)。

核心思想：**直接量 idle，busy = 容量 - idle**。

```
idle_c(Δt) = Σ_M Δ(state_M.time)        // 该核所有 idle 状态时间增量之和
busy_c     = Δt - idle_c
usage      = Σ_c busy_c / (Δt × N) × 100
```

### 实测验证
| 场景 | 读数 |
|------|------|
| 空闲 | ~26% |
| 6 进程满载 | ~62% |

量级与趋势正确，与 CPU Bar 同口径。空闲有 ~20% 底噪属正常（浅 idle、调度开销、监控自身与后台进程）。

### 最终实现（Kotlin）
```kotlin
private val lastIdle = HashMap<Int, Long>()
private var lastWallUs = 0L

fun getCpuUsage(): Float {
    return try {
        val nowUs = System.nanoTime() / 1000L          // 墙上时间(µs)
        val cores = onlineCores()                       // 解析 /sys/.../online
        var idleSum = 0L
        for (c in cores) {
            var idleC = 0L
            for (s in 0..7) {                           // 每个核最多 8 个 idle 状态
                val f = File("/sys/devices/system/cpu/cpu$c/cpuidle/state$s/time")
                if (f.exists()) idleC += f.readText().trim().toLongOrNull() ?: 0L
            }
            val prev = lastIdle[c]
            if (prev != null) idleSum += idleC - prev   // 首次只记基线
            lastIdle[c] = idleC
        }
        val wall = if (lastWallUs == 0L) 0L else nowUs - lastWallUs
        lastWallUs = nowUs
        if (wall <= 0L || cores.isEmpty()) return 0f
        val capacity = wall * cores.size                // 总"核·µs"容量
        var busy = capacity - idleSum
        if (busy < 0) busy = 0                          // 时间戳抖动保护
        (busy.toFloat() / capacity.toFloat() * 100f).coerceIn(0f, 100f)
    } catch (e: Exception) {
        0f
    }
}

private fun onlineCores(): List<Int> {
    val res = ArrayList<Int>()
    try {
        val s = File("/sys/devices/system/cpu/online").readText().trim() // 如 "0-7"
        for (part in s.split(",")) {
            if (part.contains("-")) {
                val r = part.split("-")
                for (i in r[0].toInt()..r[1].toInt()) res.add(i)
            } else if (part.isNotBlank()) res.add(part.trim().toInt())
        }
    } catch (e: Exception) {}
    if (res.isEmpty()) res.add(0)
    return res
}
```

### 关键细节
- **单位一致**：`cpuidle time` 与 `System.nanoTime()/1000` 都是 µs，可直接相减。
- **首次返回 0**：第一次只建立基线（`prev==null` 跳过、`wall==0` 返回 0），第二次起才有有效值。所以采样周期(本应用 2s)要保证至少调用两次。
- **park 核的处理**：核心被下线时其 idle 增量≈0、但 `wall×N` 仍计入 → 该核按"全忙"算会虚高，按"全 idle"会虚低。这里用 `online` 列表只统计在线核，被 park 的核不在 `online` 中，避免污染。
- **抖动保护**：多状态时间相加偶发 > wall，`busy<0` 钳到 0。

---

## 4. 数据源可读性速查（App 上下文，run-as 实测）

| 路径 | 可读 | 用途 |
|------|:---:|------|
| `/proc/stat` | ❌ | 经典利用率来源，被 SELinux 拦 |
| `/proc/loadavg` | ❌ | 平均负载，被拦 |
| `/sys/.../cpu/online` | ✅ | 在线核心范围 |
| `/sys/.../cpuN/cpufreq/scaling_cur_freq` | ✅ | 当前频率（非利用率） |
| `/sys/.../cpuN/cpufreq/scaling_max_freq` | ❌ | 被拦 |
| `/sys/.../cpuN/cpufreq/stats/time_in_state` | ✅ | 频率驻留（park 核不累加，不准） |
| `/sys/.../cpuN/cpuidle/stateM/time` | ✅ | **idle 时间（最终采用）** |

---

## 5. 为什么和 CPU Bar 数值仍可能有小幅出入

1. **采样窗口**：本应用 2s，CPU Bar 多为 1s；瞬时尖峰平滑程度不同。
2. **大小核聚合**：是否按 big.LITTLE 分组、是否显示单核峰值。
3. **idle 边界**：浅 idle（WFI）计入 idle 还是 busy 的细微差别。
4. **监控自身开销**：本 App 每 2s 读 8×8 个文件，会给读数加一点底噪。

但口径已统一为 `busy/墙上时间`，量级与趋势与 CPU Bar 一致，不再有"恒 0 / 15% vs 90%"的悬殊差。
