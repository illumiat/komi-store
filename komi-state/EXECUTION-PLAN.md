# 后续执行步骤

> 依据：本次会话的全部测量与核实结果。按"价值 / 风险"排序，每一步都带验收判据与前置门。

## 现在的状态

| 资产 | 状态 |
|---|---|
| 5 个 PR（A 图标缓存 / B 搜索分页 / C 删共享转场 / D 加载指示器 / F 进度节流）| 全部核对通过，**未合并** |
| `spike/compose-1.13` | Compose 1.13 + AGP 9 + Kotlin 2.4，**卡在 `composeApp` 是 KMP+application** |
| `spike/kotlin-first` | Kotlin 2.4.21 + AGP 8.13.2 **编译通过**，附带修了 `_root_ide_package_` |
| `test/combined-all` | 五 PR 合并包 |
| 关键新发现 | `LazyLayoutCacheWindow` 默认 **0%**，而 1.10 的 `LazyGridState` **已支持**传入 |

---

## 并行轨 · 现在就发出去

**把 [DEPENDENCY-UPGRADES-FOR-REVIEW.md](DEPENDENCY-UPGRADES-FOR-REVIEW.md) 发给对接人**，附 [GREETING-AND-INTENT.md](GREETING-AND-INTENT.md) 的开场话术。

需要的只是一个决定：**`composeApp` 要不要拆成 Android 应用模块 + KMP 模块。** 其余步骤都不等这个。

---

## 第 1 步 · 合并已有的 5 个 PR

| 项 | 内容 |
|---|---|
| 做什么 | A / B / C / D / F 正常走审阅合并 |
| 为什么先做 | 它们是清理性质、已核对，继续挂着只会让后续分支越堆越乱 |
| 验收 | 已通过（PR-A 设备验证：主线程解析 28→0、预热 24/27）|
| 注意 | **不要指望它们改善 tab 延迟或滑动** —— 实测无可测贡献 |

---

## 第 2 步 · 缓存窗口实验（一行改动，不升级任何东西）

| 项 | 内容 |
|---|---|
| 做什么 | `AppsRoot.kt:300` 的 `rememberLazyGridState()` 改为传入 `LazyLayoutCacheWindow(0.5f, 0.5f)` |
| 依据 | 1.10 字节码实测：默认是 **`fconst_0 / fconst_0`（0% / 0%）**，即视口外零保留；而带 `cacheWindow` 的重载**已经存在** |
| 为什么先做 | 用最小成本验证整个升级方案的核心假设：**"保留视口外的项，能不能减少重复组合"** |
| 验收 | 同一构建对照：每帧 `Compose:recompose` 次数、`StaticLayout` 次数、回滚时的计数 |
| 判决 | **计数下降** → 升级（第 6 步）的收益有据；**无变化** → 升级收益预期同步下调，别为它做模块拆分 |

⚠️ 缓存窗口调大意味着内存与首屏组合成本上升，必须用计数确认，不能凭直觉设大。建议同时试 0.25f / 0.5f / 1.0f 三档。

---

## 第 3 步 · PR-1 页签保活

| 项 | 内容 |
|---|---|
| 做什么 | 底部五个 tab 不再各自作为 `NavHost` 路由，改为同容器内保持组合 |
| 依据 | tab 重切每次 **36–81 次重组**、35–60 次 `applyChanges`；这是唯一不依赖任何升级的大杠杆 |
| 风险 | 中高 —— 影响返回栈、深链、状态恢复 |
| 验收 | 每次切换的重组次数（目标：从 36–81 降到个位数）+ 返回栈/深链回归测试 |
| 前置 | 无（可与第 2 步并行）|

---

## 第 4 步 · 阶段 0 依赖升级（不动工具链）

| 升级 | 目标 |
|---|---|
| **coil** | 3.3.0 → **3.4.0**（下限恰好 2.3.10）|
| **coroutines** | 1.10.2 → **1.11.0** |
| kotlinx-collections-immutable | 0.4.0 → 0.5.2 |
| room / datastore / work | 2.8.5 / 1.2.1 / 2.12.0 |
| activity-compose | 1.12.4 → 1.13.0（新增类 0 个）|
| **core-ktx** | 1.16.0 → **1.18.0**（1.19.1 要 compileSdk 37）|
| material-icons-core | 1.7.3 → 1.7.8 |

验收：`assembleDebug` + 第 2 步建立起来的计数基线不退化 + 图片路径（24 次预热 / 主线程 0 次解析）不退化。

风险点：**coroutines 1.11 弃用 `CoroutineDispatcher` 作 context key**，需先自查一遍。

---

## 第 5 步 · Kotlin 2.4 的 release 验证（门）

| 项 | 内容 |
|---|---|
| 做什么 | 在 `spike/kotlin-first` 上跑**一次 release 构建**（开 R8）|
| 为什么是门 | debug 已编译通过，但 **AGP 8.13.2 的 R8 报"无法解析 Kotlin 2.4 元数据"**；release 是否真的出问题，直接决定第 6 步能不能独立落地 |
| 判决 | **release 正常** → 第 6 步可以单独做；**release 出问题** → 第 6 步与第 7 步（AGP 9）必须合并成一次改动 |

---

## 第 6 步 · 阶段 1 依赖升级（Kotlin 2.4.21）

| 升级 | 拿到什么 |
|---|---|
| **coil → 3.6.3** | **失败缓存可刷新的修复**（最接近用户报障的一条）+ 内存缓存按 `maxMemory` 定尺 |
| **ktor → 3.6.0** | OkHttp 读响应体减少调度与分配 |
| **koin → 4.2.2** | 启动并行加载（**必须直接到 4.2.2**，4.2.0/4.2.1 有解析器回归）|
| kermit / serialization | 2.2.0 / 1.11.0 |

前置：第 5 步通过；`_root_ide_package_` 已修（`spike/kotlin-first` 里已改）。

---

## 第 7 步 · 阶段 2（AGP 9 / compileSdk 37）

**前置：对接人同意拆分 `composeApp`。** 拿到之后：

| 内容 | 价值 |
|---|---|
| 35 个库模块迁到 `com.android.kotlin.multiplatform.library` + `androidLibrary {}` | 改动集中在 6 个 convention 文件（无模块直接写 `androidTarget`）|
| Compose 1.13 | **`ItemSizeCalculator` 直接替掉计划中的 PR-3**；瀑布流缓存窗口（`LazyStaggeredGridCacheWindowLogic`）|
| core-ktx → 1.19.1 | 解除封顶 |

---

## 第 8 步 · 视情况决定

| 项 | 条件 |
|---|---|
| **取消 PR-3（高度缓存）** | 第 7 步落地即可取消 |
| **PR-2（文本布局缓存）** | 1.13 无文本测量改进，仍需自建；**若将来 `LocalBackgroundTextMeasurementExecutor` 发布，可替换掉** |
| **PR-5（分帧解码）** | 继续暂缓 —— 与"首帧有图"方向冲突 |
| **a11y 语义按需** | 无库方改进，需自建；判据必须是"系统是否报告有 a11y 服务在运行" |

---

## 一页速查

```
并行  发文档 → 等 composeApp 拆分决定
 1    合并 5 个 PR
 2    缓存窗口实验（一行，验证核心假设）   ← 最该先做
 3    PR-1 页签保活                        ← 最大用户可见收益
 4    阶段 0 依赖（不动工具链）
 5    Kotlin 2.4 的 release 验证            ← 门
 6    阶段 1 依赖（coil 3.6.3 等）
 7    阶段 2（AGP 9 + Compose 1.13）        ← 等拆分决定
 8    PR-3 取消 / PR-2 待定
```

**两条纪律**：每步都用**设备无关计数**验收（毫秒会抖，计数不该抖）；每步都记录采集参数，别再把"静置后的尾巴"当成整体。
