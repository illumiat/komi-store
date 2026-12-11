# 帧成本结构：按阶段分解（trace2 场景窗口）

> 数据源：`atrace -t 8 -b 8000 -a zed.rainxch.githubstore gfx view sched freq`
> 场景：4 次切 tab（发现 ⇄ 应用库）+ 18 次快速滑动
> 应用：`zed.rainxch.githubstore` 1.9.3（未修改的官方测试包）
> 分析：`frame_tree.py`（自耗时）/ `verify_decode.py` / `cadence.py`

---

## 1. 主判据：帧节奏正常（H1 否证）

```
IntendedVsync 间隔：p50 = 8.33 ms，p90 = 8.34 ms，98.3% 落在 8.33 ms 档
```

→ **应用每个 vsync 都请求重绘。帧节奏不是限制因素。**
→ 问题在"请求之后到帧完成"的兑现环节（H2）。

（该判据由 `cadence.py` 输出，不依赖 A/B、不依赖干净环境。）

---

## 2. 主线程帧成本：自耗时排行（去掉嵌套重复计算）

**必须用自耗时**——`Record View#draw()` 总耗时 891ms 几乎全是子节点，用它排序会误导。

| 切片 | n | 自耗时 | 每帧 | 占 9.42ms 帧成本 |
|---|---|---|---|---|
| `AndroidOwner:draw` | 137 | **331.9 ms** | 2.44 ms | **26%** |
| `Compose:recompose` | 710 | **246.0 ms** | 1.81 ms | **19%** |
| `decodeFileDescriptor` | **84** | **192.5 ms** | 1.42 ms | **15%** |
| `postAndWait`（等渲染线程） | 136 | 145.5 ms | 1.07 ms | 11% |
| `AndroidOwner:measureAndLayout` | 200 | 135.7 ms | 1.00 ms | 11% |
| `getAllUncoveredSemanticsNodesToIntObjectMap` | 150 | 69.0 ms | — | 5% |
| `Compose:applyChanges` | 495 | 64.0 ms | — | 5% |
| `sendAccessibilitySemanticsStructureChangeEvents` | 100 | 26.4 ms | — | 2% |
| `sendSemanticsPropertyChangeEvents` | 100 | 15.3 ms | — | 1% |

**无障碍语义相关合计约 110ms**（69 + 26 + 15），是可单独考虑的一类开销。

### RenderThread 侧（每帧）

| 阶段 | p50 | p90 | max |
|---|---|---|---|
| `Drawing` | **2.50 ms** | **4.50 ms** | 12.51 |
| `flush commands` | 1.45 | 2.66 | 4.26 |
| `Vulkan finish frame` | 1.44 | 2.65 | 4.25 |
| `syncFrameState` | 0.36 | 0.80 | 5.92 |
| `prepareTree` | 0.25 | 0.68 | 5.80 |

---

## 3. 关键发现：每次进入应用库 tab，21 个图标在主线程重新解码

`decodeFileDescriptor` 的 84 次**不是连续分布，而是精确分成 4 组、每组恰好 21 次**：

```
second 0:  21 decodes   50.5 ms
second 1:  21 decodes   46.9 ms
second 2:  21 decodes   44.7 ms
second 4:  21 decodes   50.4 ms
```

- 场景中共切了 **4 次** tab → 与 4 组一一对应
- **21 = 应用库网格的可见项数**
- 全部落在 `Compose:recompose` 内部，调用栈为：
  `decodeFileDescriptor < Compose:recompose < AndroidOwner:measureAndLayout < Record View#draw() < draw-VRI`
- **每次进入约 47ms**，在 8.33ms/帧 的预算下相当于 **约 6 帧**

**结论**：这是一个**每次进入该 tab 都复现的固定成本**，且与网络无关（图标来自本地 APK/系统）。
它同时贡献了：
- **tab 切换延迟**的一部分（每次进入 +47ms）
- **滑动掉帧**的一部分（滚动时新卡片进入视口会触发新的解码）

### 代码位置与矛盾

`core/presentation/src/androidMain/.../InstalledAppIcon.android.kt:27-32`：

```kotlin
val packageManager = LocalContext.current.packageManager
val iconBitmap =
    remember(packageName, apkFilePath, packageManager) {
        resolveInstalledIcon(packageManager, packageName)   // → getApplicationIcon().toBitmap()
            ?: apkFilePath?.let { resolveApkIcon(packageManager, it) }   // → loadIcon().toBitmap()
    }
```

`:55` `getApplicationIcon(packageName)` 与 `:75` `loadIcon(packageManager)` 正是
`BitmapFactory.decodeFileDescriptor` 的典型来源。

**矛盾**：`remember` 的键 `(packageName, apkFilePath, packageManager)` 看起来都是稳定的，
理论上切回 tab 不应重新解码。但实测**每次进入都重新解码 21 次**。
→ 说明这三个键中至少有一个在每次进入时发生变化，或该 `remember` 所在的组合作用域每次进入都被重建。

**该矛盾尚未定位到具体行**。定位需要插桩（见 §5）。

---

## 4. 本轮已否证的方向（避免重走）

| 方向 | 判据 | 结果 |
|---|---|---|
| 帧节奏不足 | `IntendedVsync` 间隔 | **否证**（98.3% 在 8.33ms） |
| 主线程被丢到小核 | 核归属分布 | **否证**（37.5% 在超大核） |
| CPU 降频 | 频率采样 | **否证**（活跃升至 2000–2241MHz） |
| 场景内有内存压力 | `kswapd0`/`CachedAppOptimi` 计数 | **否证**（场景窗口为 0） |
| 漫画装饰层 | 人格 A/B | **否证**（61.4% vs 63.3%） |
| tab 转场动画 | transition=None | **否证**（仍有 ~150ms 停顿） |
| Coil 图片管线线程模型 | 同构建类型 A/B | **否证**（冷 67.4% vs 67%，热 p90 均 40ms） |

---

## 5. 下一步（需要插桩，且是唯一能定论的路径）

**目标**：确认 `remember` 为何失效，进而把图标解码移出主线程/移出重组期。

**最小插桩**（在可写工作树，不影响上游 PR）：
1. 在 `InstalledAppIcon.android.kt` 的 `remember` 块内加一行日志，打印
   `packageName`、`apkFilePath`、`System.identityHashCode(packageManager)` 与线程名
2. 重装 → 切 4 次 tab → 看日志出现多少次、键有没有变

**判读**：
- 日志出现 4×21 次且 `identityHashCode` 变化 → 键不稳定（`packageManager` 实例每次新建）
- 日志出现 4×21 次但键完全相同 → 组合作用域被重建（tab 的 saveState/restoreState 未保留该子树）
- 日志只出现 21 次 → 与 trace 读数矛盾，需重新校准解析

**不做的**：不改上游代码、不发 PR、不动用户的 11 个分支。

---

## 6. 诚实标注的不确定项

| 项 | 状态 |
|---|---|
| `decodeFileDescriptor` 的确切调用者 | **未定**。调用栈只到 `Compose:recompose`，`BitmapFactory` 的调用方在系统/依赖内部，trace 不可见。代码候选是 `InstalledAppIcon.android.kt:55/75`（有 `remember` 保护，与实测矛盾）与 Coil SVG 解码器（无直接证据） |
| `remember` 失效的确切机制 | **未定**，需 §5 插桩 |
| `Compose:recompose` 与 `decodeFileDescriptor` 的包含关系 | 已证实嵌套（84/84 在 `draw-VRI` 内）；但 "recompose 自耗时 246ms 与 decode 192ms 的差值≈54ms" 这类推断**不足以**证明 decode 发生在重组函数体内 |
