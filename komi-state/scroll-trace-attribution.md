# 滑动期间 UI 线程归因（Perfetto/atrace 逐帧）

数据：`trace-scroll.txt`（49 MB，460,335 行），解析器 `parse-trace-frames.py`。

采集：`atrace -t 10 -b 32768 -a <pkg> gfx view`，50 次快滑。**解析按 tid 维护 B/E 栈，帧维度是 `Choreographer#doFrame`**，所有切片先归到所在帧再聚合 —— 不做 flatten。

**配对正确性已自证**：B=57,234、E=57,234、E 无对应 B=0、不平衡=0。

## 读数

```
帧数 637
p50 = 5.79 ms   p90 = 29.57 ms   p99 = 68.27 ms   max = 112.02 ms
超 8.33ms 预算: 270/637 = 42.4%
```

## ⚠️ 首要警示：trace 本身改变了被测负载

| | 未开 trace（framestats） | 开 trace（本次） |
|---|---|---|
| 超预算比例 | **19.7%** | **42.4%** |
| p50 | 7.26 ms | 5.79 ms |
| p99 | 27.65 ms | 68.27 ms |

`atrace` 写 49 MB 本身就拖慢主线程，**尖刺被放大约 2 倍**。因此本次结果**只能用于相对排序**，不能与未 trace 的读数混比。

## 分组归因（分母 = 进程内切片自耗时合计 9,050 ms；含主线程与渲染线程，故大于帧内墙钟 7,697 ms）

| 分组 | self ms | 占比 |
|---|---|---|
| **Compose 重组/应用** | 1,898.6 | **21.0%** |
| **Compose 测量/布局** | 989.9 | **10.9%** |
| **无障碍语义（a11y）** | 892.9 | **9.9%** |
| **渲染线程等待** | 898.2 | **9.9%** |
| **位图上传** | 732.3 | **8.1%** |
| Compose 绘制 | 623.0 | 6.9% |
| 文本测量 | 491.9 | 5.4% |

### 单项前 12

| 切片 | self ms | 占比 | 次数 |
|---|---|---|---|
| `AndroidOwner:measureAndLayout` | 989.9 | 10.9% | 465 |
| `Compose:recompose` | 980.2 | 10.8% | 1,557 |
| `getAllUncoveredSemanticsNodesToIntObjectMap` | 703.2 | 7.8% | 457 |
| `AndroidOwner:draw` | 529.1 | 5.8% | 441 |
| `animation`（框架阶段） | 520.1 | 5.7% | 455 |
| `Compose:applyChanges` | 472.2 | 5.2% | 982 |
| `waitForever` | 415.7 | 4.6% | 892 |
| `TextAnnotatedStringNode:measure` | 392.6 | 4.3% | 1,941 |
| `uploadHardwareBitmap` | 368.6 | 4.1% | 218 |
| `operator()` | 294.3 | 3.3% | 218 |
| `getAndroidPixels` | 251.4 | 2.8% | 218 |
| `postAndWait` | 213.0 | 2.4% | 441 |

另有 `sendAccessibilitySemanticsStructureChangeEvent` 167.6 ms（2.2%）、`sendSemanticsPropertyChangeEvents` 107.3 ms（1.4%）。

## 三条可用结论

**① a11y 是真实成本，且是本机特有。** `getAllUncoveredSemanticsNodesToIntObjectMap` 单一项 703 ms / 457 次 ≈ **1.54 ms/帧**；连同两项语义事件合计 **9.9%**。本机启用 11 个无障碍服务，**没有 a11y 的设备不会有这部分**。

**② 位图路径 8.1%**：`uploadHardwareBitmap` + `getAndroidPixels` + `allocateHelper`。这是头像位图上传到 GPU 的成本，与图标/图片尺寸直接相关 —— 目标尺寸栅格化（PR-A 的 64dp 上限）影响的正是这里。

**③ 文本测量 5.4%**：`TextAnnotatedStringNode:measure` 1,941 次 / 392.6 ms ≈ 0.20 ms/次。次数多（每帧约 3 次），单价不高。

## 一处**尚未解释的矛盾**（不掩盖）

`framestats` 说 `measure_layout`（`PerformTraversalsStart→DrawStart`）只有 **0.05 ms p50、占超出量 0.1–0.2%**；
而本次 trace 说 `AndroidOwner:measureAndLayout` 占 **10.9%**（≈2.1 ms/帧）。

两者对同一进程、同一手势给出相反量级。可能原因（**均未验证**）：
- trace 开销改变了配比（本节首要警示）；
- `framestats` 的 `DrawStart` 可能晚于 Compose 的 measure/layout 完成点，两者覆盖区间不同；
- `animation` 切片（incl 3,543 ms）可能**包含**了 Compose 的 measure/layout，导致同一份时间在两个口径里被记到不同桶。

**在这条矛盾被解释前，"measure 便宜"这个结论不能用于决策。**

## 下一步

1. 用 **未开 trace** 的条件重做一次 `framestats`，并同步记下 `Choreographer#doFrame` 的数量，把两套口径对齐到同一次运行；
2. 若要继续追 a11y：对比"关闭部分 a11y 服务"前后（但用户明确要求不刨除环境噪声，此路不可用）—— 只能在代码侧减少语义节点遍历。
