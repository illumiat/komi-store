# komi-store 掉帧归因：测试方案

> 目的：用一个**预先定义、结论无关**的方案，判定 120→70 掉帧的责任归属，
> 并给出可被别人独立复现的过程。取代此前"边看边猜"的临时探查。
> 基线：设备 SM-X730（gts11wifi, Android 16 / SDK 36），应用 `zed.rainxch.githubstore` 1.9.3。

---

## 0. 在此之前的方法论教训（为什么需要这份方案）

本次调查前期的失败模式，逐条写下来以免重犯：

| 失败模式 | 具体表现 | 后果 |
|---|---|---|
| **无对照就下结论** | 早期把"漫画装饰层"列为每帧成本，未做 A/B | 人格 A/B 后**否证**（61.4% vs 63.3%） |
| **混淆变量** | 用 debug 构建与 release 基线对比 | 结论不可用，重做 |
| **测量污染** | "PATCHED-cold"未真正清缓存（release 不可 `run-as`） | 该组数据**作废撤回** |
| **仪器假象当现象** | `gfxinfo` 的 `Total frames rendered` 出现 326fps（不可能） | 一度误判为"帧产出完全停止" |
| **未区分"空闲"与"卡顿"** | 早期把脚本 `sleep` 期间的帧空隙当成 stall | 得出"idle 91%"的无效结论 |
| **指标语义未验证** | 混用"主线程运行次数""出帧次数""合成次数" | 推理出现漏洞（87 vs 192） |

**本方案的核心要求：每个结论都必须有配对的对照、明确的判据、以及可复现的命令。**

---

## 1. 待判定的问题

**主问题**：滑动掉帧（120Hz 面板，实测有效帧率约 87–100fps，帧时间 p90 = 40ms）的责任在哪一侧？

拆成三个互斥假设：

| 假设 | 含义 | 若成立，修法 |
|---|---|---|
| **H1 帧请求不足** | 应用每秒请求重绘的次数 < 120 | 改**帧节奏**（动画/无效化策略） |
| **H2 管线饱和** | 应用请求 120 次/秒，但渲染/合成来不及 | 改**渲染成本**（绘制层数、位图、布局） |
| **H3 环境干扰** | 应用请求且能完成，但被系统抢占/节流 | 非应用可修，需记录为环境条件 |

**预注册判据**（先写死，避免事后解释）：

令 `Req` = 应用每秒请求帧的次数，`Pres` = 每秒实际呈现帧数。

- `Req < 108`（120 的 90%）→ **H1 成立**，帧节奏问题
- `Req ≥ 108` 且 `Pres < 108` → **H2 成立**，管线饱和
- `Req ≥ 108` 且 `Pres ≥ 108` → 未复现问题，需重测
- H3 只在"配对差值的离散度 > 效应量"时才允许援引，且必须给出被抢占的定量证据

---

## 2. 变量定义

### 独立变量（要控制的）

| 变量 | 取值 | 控制方式 |
|---|---|---|
| 图片缓存状态 | 冷 / 热 | `run-as ... rm -rf cache/coil3_disk_cache` + force-stop（**需 debuggable 构建**） |
| 构建设置 | 固定同一构建 | 全部对比在同一 APK 内完成 |
| 手势负载 | 固定脚本 | 相同的 `input swipe` 序列、相同间隔 |
| 起始页面 | 固定 | 每次先 `tap 160 2484` 回发现页并等 2s |

### 因变量（要测的）

| 量 | 采集方式 | 判定用途 |
|---|---|---|
| `Req`（帧请求率） | perfetto/atrace 的 Choreographer 帧回调计数 | **主判据** |
| `Pres`（呈现帧率） | `dumpsys SurfaceFlinger --latency` 或 `gfxinfo` 时间戳 | 主判据 |
| 帧时间分布 p50/p90/p99 | `gfxinfo framestats` | 效应量 |
| 应用自身主线程 CPU（未被抢占的连续段） | trace 的 sched_switch 连续段时长 | 区分 H1/H2 |
| 被抢占时间 | 主线程 off-CPU 且 CPU 忙（非 idle） | H3 证据 |
| RenderThread / SurfaceFlinger CPU | trace 按 tid 聚合 | H2 证据 |

### 环境变量（不可控，用配对抵消）

系统后台负载（`kswapd0`、`CachedAppOptimi`、其他进程）。**不消除、不重启**，改用同会话交替配对。

---

## 3. 实验设计

### 3.1 设计类型

**同会话交替配对（paired, alternating）**，而非两组独立比较。

理由：环境负载在本次测量中变化极大（同一应用、同一协议，`CachedAppOptimi` 出现 2154 次 vs 0 次），独立比较会被漂移污染。配对可让漂移对两侧影响相同，差值即效应。

### 3.2 轮次与样本量

- 交替 A/B/B/A 顺序（消除顺序效应），共 **8 对 = 16 次运行**
- 每次运行：单次场景 **8 秒**（4 次切 tab + 20 次滑动）
- 每对之间停 **5 秒** 让系统回落

**样本量依据**：目标准确分辨的效应量为 p90 从 40ms 降到 25ms（相对 37%）。以早期观察到的运行间 p90 波动（12–40ms）估计，配对差值的设计可在这 8 对下给出一致的符号（8/8 或 7/8），足以支持/否证一个假设；不追求 p 值，追求**一致的符号与量级**。

### 3.3 预注册的"有效运行"条件

一次运行计入统计，当且仅当：
1. `gfxinfo` 在运行前后均可读，且 `Total frames rendered` 增量 > 300
2. trace 在窗口内未丢事件（`entries-in-buffer == entries-written`）
3. 应用处于前台（`mCurrentFocus` 命中 komi）

不满足即剔除并补测，**上限 4 次补测**，超过则该组标记为"未取得有效样本"。

---

## 4. 采集方法（逐条可执行）

### 4.1 帧请求率 `Req` —— 主判据

`atrace` 的类别里**没有** Choreographer 标记（已验证：`gfx`/`view`/`sched` 中无 `doFrame`）。
因此用 **perfetto + atrace 数据源**，取 `android.frames.timeline`：

```bash
adb shell perfetto -o /data/misc/perfetto-traces/req.pftrace -t 10s \
  -a zed.rainxch.githubstore \
  sched freq gfx view
```

或退而用 **`dumpsys gfxinfo <pkg> framestats`** 的 `IntendedVsync` 列：
相邻 `IntendedVsync` 的差值即"应用被调度去出帧"的节拍，
若差值稳定 = 8.33ms(120Hz) 则应用每帧都请求；若稳定 = 11.9ms(84Hz) 则应用自身每 1.4 帧才请求一次。

**这是本方案的关键判据，必须先确认它能区分三种情形：**

| 观察 | 结论 |
|---|---|
| `IntendedVsync` 间隔 ≈ 8.33ms | 应用每帧请求 → 支持 H2 |
| 间隔 ≈ 11.9ms 或更粗 | 应用请求不足 → 支持 H1 |
| 间隔在两者间抖动 | 帧节奏不稳 → H1 变体（脉动） |

### 4.2 呈现帧率 `Pres`

```bash
adb shell dumpsys SurfaceFlinger --latency <layer-name>
adb shell dumpsys SurfaceFlinger --list          # 先找 layer 名
```
取 128 行时间戳，第三列（actual present time）非 0 的行数 / 时间跨度 = 实际呈现率。

### 4.3 应用自身工作与抢占（区分 H2/H3）

```bash
adb shell atrace -t 8 -b 16000 -a zed.rainxch.githubstore \
  -o /data/local/tmp/t.ctrace gfx view sched freq
```
抓取后按脚本分析：
- **连续段时长** = 应用自身工作（`own_work` 口径）
- **off-CPU 且 CPU 非 idle** = 被抢占（H3 证据）
- **off-CPU 且 CPU idle** = 应用在等（不计入卡顿）

分析脚本（本次已写好，可复用）：
`own_work.py` / `split_time.py` / `pipeline.py` / `blocked.py` / `markers.py`

### 4.4 帧时间分布

```bash
adb shell dumpsys gfxinfo <pkg> reset
# 运行场景
adb shell dumpsys gfxinfo <pkg> framestats > framestats.csv
```
指标：`Janky frames (legacy)` 比例、p50/p90/p95/p99、`Slow UI thread`、`Slow bitmap uploads`、`Slow issue draw commands`。

⚠️ **不得使用** `Total frames rendered` 作为帧率——它计的是提交到 RenderThread 的绘制次数，
会得出 326fps 这类不可能值（本次已踩）。

---

## 5. 执行顺序

```
for round in 1..8:
    set cold-cache                  # A 组条件
    reset gfxinfo
    start trace (8s)
    run scenario                    # 4 tab switches + 20 swipes
    stop trace; pull; parse
    wait 5s

    set warm-cache                  # B 组条件
    reset gfxinfo
    start trace (8s)
    run scenario
    stop trace; pull; parse
    wait 5s
```

每轮记录：`Req`, `Pres`, p50/p90/p99, legacy janky%, 应用自身 CPU, 被抢占时间, RT/SF CPU。

**两侧条件交替而非分组**，使系统负载漂移对 A/B 影响相同。

---

## 6. 结果判读

1. 对每轮算 **配对差值** Δ = (A − B)，得到 8 个 Δ
2. **符号一致性**：8 个 Δ 同号 → 强证据；6–7 同号 → 中等；≤5 → 噪声主导，判"未检出"
3. **量级**：中位 Δ 与效应量比较（p90 目标 15ms、legacy janky 目标 20 个百分点）
4. 若配对无法分离 → 用 trace 的 `Req` 直接判 H1/H2，**不依赖 A/B**

**报告格式**（每个结论必须成对给出）：
```
结论：<假设> 成立/否证
证据：Req=<值>/s (阈值 108)，Pres=<值>/s
配对：Δp90 中位=<值>ms，符号一致性=<k>/8
反证：已检查并排除 <列出>
```

---

## 7. 本方案明确不做的事

- **不重启设备消噪**——会改变被测环境，测到的不是用户的问题
- **不用 `Total frames rendered` 当帧率**
- **不在 debug 构建与 release 之间做绝对值对比**
- **不用"看起来更流畅"作为判据**——只认上面定义的量
- **不在未确认清缓存成功的情况下标称"冷缓存"**（用 `run-as ... du -sh` 复核）

---

## 8. 已知局限（诚实标注）

| 局限 | 影响 | 缓解 |
|---|---|---|
| `atrace` 无 Choreographer 标记 | `Req` 需从 `IntendedVsync` 间隔间接推 | 优先用 perfetto 的 `android.frames.timeline` |
| `adb input swipe` ≠ 真实手指滑动 | 输入路径不同，`InputDispatcher` 开销可能不同 | 结论限定为"注入手势下"；用手动滑动做一次定性复核 |
| 构建差异（我的 R8 构建 vs 官方测试包） | 绝对值不可跨构建比较 | 全部对比在同一 APK 内完成 |
| 系统后台负载不可控 | 可能掩盖真实效应 | 配对 + 符号一致性；不做绝对值对比 |
| 无法在设备上跑 benchmark harness | 无法用 Macrobenchmark 的官方指标 | 用上面的事件级 trace 替代 |

---

## 9. 本次已可复用的产物

| 脚本 | 用途 |
|---|---|
| `record-perf.ps1` | 1 秒粒度录制面板刷新率 / gfxinfo 计数 |
| `measure-scroll.ps1` | 冷/热缓存滑动协议（含缓存清空与复核） |
| `measure-tab-frames.ps1` | tab 切换的逐帧间隔 |
| `own_work.py` | 应用自身连续运行时长（排除抢占） |
| `split_time.py` | 分离"自身工作 / 被抢占 / 空闲" |
| `pipeline.py` | 主线程 / RenderThread / SurfaceFlinger / CPU 频率 |
| `blocked.py` | 主线程阻塞原因与唤醒来源 |
| `markers.py` | 热点标记归属到进程 |
| `placement.py` | 线程落在小核/大核/超大核的分布 |
