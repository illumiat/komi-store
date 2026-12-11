# 滑动掉帧：逐帧阶段归因（2026-10-18）

## 方法与采样修正

`dumpsys gfxinfo <pkg> framestats` 逐帧 CSV（24 列、纳秒时间戳），每帧一行，**帧维度是数据结构自带的**，不经过任何脚本分组。

原始数据：`scroll-data/<label>-run<N>-<ts>-framestats.txt`，分析产物 `scroll-data/analysis.json`。

**一次采样错误已修正**：初版脚本在滑动结束后睡 3 秒才抓，而 `framestats` 只保留**最后约 120 帧** —— 120Hz 下 3 秒 = 360 帧，等于把整批样本换成了"滑动已停下"的帧。那批数据里 `measure_layout` 只有 0.04ms，正是"没有新项在组合"的签名。改成滑动结束 250ms 内抓取后，数值完全不同（janky 4.7% → 25.6%）。

## 配对读数（同设备、同手势负载、同 debug 配置、各 3 轮 × 120 帧）

| | 基线 `3351dd8d` | 组合包（5 PR） |
|---|---|---|
| 卡顿帧 | **92 / 360 = 25.6%** | **71 / 360 = 19.7%** |
| p50 帧耗时 | 7.50 ms | 7.26 ms |
| p99 帧耗时 | 26.85 ms | 27.65 ms |
| max | 41.75 ms | 35.80 ms |
| 非卡顿帧 p50 | 6.95 ms | 6.94 ms |
| 预算 | 8.33 ms（120Hz，逐帧由 `FrameInterval` 给出）| 同 |

**非卡顿帧 p50 = 6.94ms，预算 8.33ms ⇒ 平时只剩 ~1.4ms 余量。**

## 各阶段耗时（3 轮平均，ms）

| 阶段 | 含义 | 基线 p50 | 基线 p99 | 基线 max | 组合 p50 | 组合 p99 | 组合 max |
|---|---|---|---|---|---|---|---|
| input | HandleInputStart→AnimationStart | 0.02 | 1.01 | 3.78 | 0.01 | 1.02 | 3.10 |
| **animation** | AnimationStart→PerformTraversals | 1.20 | **7.50** | **11.92** | 1.19 | **8.80** | **11.24** |
| **measure_layout** | PerformTraversals→DrawStart | **0.05** | **0.11** | 0.20 | **0.06** | **0.10** | 0.14 |
| **draw** | DrawStart→SyncQueued | 1.46 | **6.06** | **13.05** | 1.43 | **4.86** | 11.45 |
| sync | SyncQueued→SyncStart | 0.12 | 0.35 | 0.93 | 0.12 | 0.33 | 1.38 |
| issue_draw | IssueDrawCommandsStart→SwapBuffers | 1.84 | 2.89 | 3.27 | 1.93 | 3.13 | 4.07 |
| gpu_swap | SwapBuffers→FrameCompleted | 1.42 | 2.67 | 3.00 | 1.39 | 2.39 | 2.90 |

## 卡顿帧内的耗时占比

| 阶段 | 基线 | 组合 |
|---|---|---|
| animation | 26.7% | **30.3%** |
| draw | **27.7%** | 23.2% |
| issue_draw | 20.1% | 20.6% |
| gpu_swap | 17.3% | 16.8% |
| input | 6.3% | 7.0% |
| sync | 1.4% | 1.5% |
| measure_layout | **0.6%** | **0.6%** |

## 结论

**① `measure_layout` 只占卡顿帧的 0.6%，p99 仅 0.10ms** —— **B-2c（`BoxWithConstraints`/`SubcomposeLayout` 的 measure 成本）在滑动场景下被否证**。它是"进入应用库"tab 切换的成本，不是滚动的成本。之前把它列为滑动嫌疑是错的。

**② 滑动的三大来源是 `animation` + `draw` + `issue_draw`：**
- `animation` 26.7–30.3%，且 **p99 达到 7.5–8.8ms、max 11.9ms** —— 单这一阶段就能吃掉整个 8.33ms 预算
- `draw` 23–28%，p99 4.9–6.1ms，max 13.05ms
- `issue_draw` 20.6%，p99 ~3ms —— 这是 RenderThread 侧

⇒ **其中 `issue_draw` + `gpu_swap` 合计约 37% 不在 UI 线程**，改 Compose 代码修不动。

**③ 五个 PR 对滑动的作用有限**：卡顿率 25.6% → 19.7%（相对降 23%），但 p99 反而略升（26.85 → 27.65），max 下降（41.75 → 35.80）。**方向对、量级不够，且单次方差大。**

## 下一步（未做）

隔离 `animation` 阶段 7.5–8.8ms 的成因。最省的一次对照实验：**热图片缓存下滑动**（没图在加载 ⇒ 无无限进度指示器动画）对比 **冷缓存滑动**，若 `animation` 阶段显著下降，则锁定"无限动画"这一类；若不变，则需 Perfetto 逐帧钻取 `Choreographer#doFrame` 的子切片。

## 已知局限

- 每轮只有 120 帧（`framestats` 缓冲区上限），3 轮共 360 帧/构建；尾部尖刺样本量小，p99 不稳。
- `framestats` 只给 UI 线程阶段边界，**给不出阶段内部的切片归属**（哪个 Composable、哪次动画），细粒度需 Perfetto。
- 卡顿判据用逐帧 `FrameInterval`（本批全为 8.33ms），未出现 48/120Hz 振荡。
