# komi-store 流畅性修复 · 待办与积压

> 判据：**A 同一场景省绝对量** · **B 清除不必要的开销**（收益与设备无关）
> 弱设备兼容：绝对阈值按 **60Hz 单帧预算 16.7ms 的 50%** 设上限，单帧主线程成本 **≤ 8ms**
> 设备 SM-X730 ｜ 应用 1.9.3 ｜ 基线 `3351dd8d` ｜ 证据为现场实测或字节码核实
> **验收指标一律用设备无关的工作量计数**（次数 / 分配 / 趟数），不用延迟 ms——因为延迟依赖测量设备，而我没有弱设备

> **配套文件**
> - 可视化图景：`%TEMP%\komi-perf-repair-map.html`
> - 每任务方案书：`proposals/PR-*.md`（7 份，可直接贴进 PR 描述）
> - **副作用清单：`proposals/SIDE-EFFECTS.md`**
> - **逐项核查记录：`proposals/VERIFICATION.md`** ← 反向核查"我声称缺失、其实已有"
>
> **副作用收录标准**：任务**做对之后仍然躲不掉的代价**。
> 不收录"做对就没事"的实现要求——那是本分，不是副作用。
>
> **复核结论：7 个任务里没有一项留下躲不掉的代价。** 三项曾判为"定义性代价"的，全部是我把
> "手段"与"不加处理"绑在一起得出的错误结论：
>
> | 曾判 | 复核结论 |
> |---|---|
> | **PR-A** 首帧没有图标 | ❌ 推翻 —— 可用**预热**处理（列表就绪时后台预热可见范围） |
> | **PR-F** 进度条变阶梯状 | ❌ 推翻 —— 进度条有 **350ms 补间**；且现状 **6,400 次动画重启**是缺陷 |
> | **PR-G** 覆盖面必然收窄 | ❌ 推翻 —— 两条触发条件不同、覆盖互补，**两个场景都不必丢** |
>
> **核查记录里改动了 5 处**，其中 **PR-E 一处是"按原样实现会不生效"**：
> `Main.kt:112-128` 每次组合都新建 `personality` 实例 → `remember(personality, …)` **永不命中**。
> 另有 **PR-A 漏了第二条更重的同步路径**（`resolveApkIcon` 同步解析 APK 归档，
> 待安装卡片必然走它）。详见 `proposals/VERIFICATION.md`。

---

# 第一部分 · 进行中（PR 计划）

## 1.0 分组依据

**按"文件作用面"切，不按收益切。** 收益决定该不该做，作用面决定能不能独立审、会不会打架。
每个 PR 恰好 1 个逻辑变更，携带设备无关判据，审核者可自行复核代码事实。

## 1.1 与在飞 PR 的重叠（已用各自的真实 base 重算）

> 注意：我方 PR 是**栈式**的，`origin/main...fork/X` 的 diff 会包含底座，**不能用来判断某个 PR 自身改了什么**。
> 下表用每个 PR 的**真实 base** 计算。

| 在飞 PR | 自身改动命中的本次修复目标 |
|---|---|
| #1011 | 无 |
| #1012 | `DownloadNotificationObserver` |
| #1013 | `InstalledAppsRepositoryImpl`、`AppsRoot`、`AppsViewModel` |
| #1017 | + `AndroidDownloader` |
| #1018 | 同上 4 个 |
| **#1021** | **+ `InstalledAppIcon.kt` / `.android.kt` / `.jvm.kt`** |
| #1023 | `DetailsRepositoryImpl` |
| #1024 | `InstalledAppsRepositoryImpl` |
| #1033 | `InstalledAppsRepositoryImpl`、`AppsViewModel` |
| #1034 | `AndroidDownloader` |
| #1035 | `InstalledAppsRepositoryImpl` |

**结论：P0 项正好全在重叠区。** 因此分两类处理：能从 `origin/main` 独立开的（第 1 批）与必须基于栈的（第 2 批）。

## 1.2 第 1 批 · 独立可审（不依赖栈）

### PR-B · 搜索页每帧失效　`零冲突 · 1 文件`

| 项 | 内容 |
|---|---|
| **文件** | `feature/search/presentation/…/SearchRoot.kt` |
| **含** | B2 |
| **冲突** | **无**（我方 11 个 PR 都不碰 SearchRoot） |
| **判据** | 每滚动帧的整屏失效次数 **1 → 0** |
| **修法** | `:301` 的 `LaunchedEffect` key 改 `derivedStateOf`；**照抄同文件 `:246-272` 既有写法** |
| **风险** | 极低 |

### PR-C · 删除共享元素脚手架　`零冲突 · 1 文件`

| 项 | 内容 |
|---|---|
| **文件** | `composeApp/…/app/navigation/AppNavigation.kt` |
| **含** | B3 |
| **冲突** | **无** |
| **判据** | 包装层 **1 → 0**；首帧组合成本不升 |
| **修法** | 移除 `SharedTransitionLayout`(:155) 与 3 处 `LocalSharedTransitionScope provides`(:209/:259/:412) |
| **风险** | 低（已 grep 全仓确认 `sharedElement(`/`sharedBounds(` 0 命中） |

### PR-E · ColorScheme 缓存　`零冲突 · 1 文件`

| 项 | 内容 |
|---|---|
| **文件** | `core/presentation/…/personality/utils/PersonalityThemeProvider.kt` |
| **含** | A5 |
| **冲突** | **无** |
| **判据** | 每次组合的 `resolved` 与 `colorScheme` 构造次数 **1 → 0**（缓存命中） |
| **现状** | L34-38 `personality.copy(...)` + L39 `toMaterialColorScheme()`（L52-79，`darkColorScheme()`+25 字段 copy），**无 `remember`** |
| **风险** | 低 |

### PR-A · 应用图标缓存　`P0 · 3 文件 · 与 #1021 需合一次`　✅ **已完成并推送**

| 项 | 内容 |
|---|---|
| **文件** | `InstalledAppIcon.kt` + `.android.kt` + `.jvm.kt` + 新增 `AppIconCache.kt` ×3 |
| **含** | B1 |
| **冲突** | ⚠️ **#1021** 改同样三个文件 |
| **处理** | 从 `origin/main` 开；与 #1021 手动合一次。两者都落地时 #1021 需 rebase |
| **提交** | `1ebde030` ｜ 分支 `perf/app-icon-cache` ｜ 已推 `fork/perf/app-icon-cache` ｜ **4 文件 +274 / −65** |
| **验证** | **同配置配对**（两包都无 R8、都 debuggable、都带同格式探针）：<br>resolve **90 次（90/90 在 main，3.75 次/包）→ 24 次（24/24 在 IO，1.00 次/包）**<br>主线程 `decodeFileDescriptor` **65–71 → 0**；p99 **92.42 ms → 7.50 ms** |
| **详见** | [`proposals/PR-A-verification.md`](proposals/PR-A-verification.md) |

**⚠️ 落地后复核结果：图标解码不是那 6 帧的成因。已复核，见下。**

### 🔴 复核结论（已完成）：那 6 帧的真正落点是「measure 期文本测量 + 重组」

修复后重测（25 秒 trace，覆盖启动 + 5 次进入应用库）：**图标解码已彻底消失**
（探针 24 次全在 IO worker；主线程 `decodeFileDescriptor` = 0），**但 190–317 ms 的停顿仍在。**

```
nav 段 624 帧：p50=2.50  p90=3.35  p95=3.66  p99=9.63 ms；>50ms 的帧 = 4

  t+14.13s  317.71 ms   measureLayout=300.1ms  recompose=141.4ms(n=31)  text=60.8ms(n=211)
  t+17.20s  194.66 ms   measureLayout=147.4ms  recompose= 40.3ms(n=24)  text=22.6ms(n=378)
  t+19.34s  135.45 ms   measureLayout=122.4ms  recompose= 45.4ms(n=29)  text=15.0ms(n=199)
  t+22.41s  162.79 ms   measureLayout=120.4ms  recompose= 33.1ms(n=24)  text=21.3ms(n=378)
```

**最慢的单次 `measureAndLayout` = 302 ms，其内部自耗时：**

| 自耗时 | 次数 | 切片 |
|---|---|---|
| 87.7 ms | 10 | `Compose:recompose` |
| **80.2 ms** | **168** | **`TextAnnotatedStringNode:measure`**（单次最高 **56.56 ms**） |
| 35.9 ms | 10 | `Compose:applyChanges` |

**直接子节点里有 8–9 个并列的 `Compose:recompose`** → **measure 阶段在重组**。

**成因线索**：`AdaptiveListDetail.kt:91` 的 `BoxWithConstraints`（`SubcomposeLayout`），
而 `AppsRoot` 就被渲染在它内部。`rememberWidthCappedGridCells` 只是自定义 `GridCells`，**无 subcompose**（已排除）。

**→ 这使 `B-2a` 从积压 P2 升为最大剩余项。** 详见
[`proposals/PR-A-followup-sixframes.md`](proposals/PR-A-followup-sixframes.md)。

### PR-D · 加载态不再泄漏到 interface　`零冲突 · 15 文件`

| 项 | 内容 |
|---|---|
| **文件** | `GitHubStoreImage.kt` + 13 个吃默认值的调用点 |
| **含** | B5 |
| **冲突** | **无** |
| **判据** | 列表内加载中 item 的无限动画实例数 **N → 0** |
| **修法** | 从 interface 移除 `showLoadingIndicator`，由实现按场景决定 |
| **审核特点** | 面广而浅（每处只删一个参数）——**正因为如此才单独成 PR**，不与逻辑变更混在一起 |
| **风险** | 低；需确认视觉上加载态仍可辨 |

## 1.3 第 2 批 · 必须基于栈（不能从 main 开）

### PR-F · 下载进度节流

| 项 | 内容 |
|---|---|
| **文件** | `AndroidDownloader.kt` |
| **含** | B4 |
| **冲突** | ⚠️ **#1017 / #1018 / #1034** 都改此文件 |
| **基线** | **基于 `fork/fix/pending-install-rollback`（#1017 tip）** |
| **判据** | 50MB 下载进度事件数 **≈6,400 → ≤500**；**末次必须发出** |
| **修法** | 时间节流 100ms + 末次兜底 |
| **风险** | 低（唯一陷阱：漏末次 emit） |

### PR-G · 应用库触发去重

| 项 | 内容 |
|---|---|
| **文件** | `AppsRoot.kt` + `AppsViewModel.kt` + `MainActivity.kt` |
| **含** | A1 |
| **冲突** | ⚠️ **#1013 / #1017 / #1018 / #1021 / #1033** 五条都改 AppsRoot/AppsViewModel |
| **基线** | **基于 `fork/feat/download-controls-unification`（#1021 tip，链最下游）** |
| **判据** | 单次回前台的 `syncInstalledApps` 调用次数 **最多 2 → 1**；全量包查询减半 |
| **修法** | ① 两条路径二选一；② 去重/节流放在 **use case 层**（一处覆盖两处调用点）；③ observer 跳过 `addObserver` 的立即回放 |
| **风险** | 中（两处覆盖面需先对比） |

## 1.4 建议提交顺序

```
第 1 批  PR-B → PR-C → PR-E → PR-A → PR-D
第 2 批  PR-F（基于 #1017）→ PR-G（基于 #1021）
```

**先 B 后 A 的理由**：PR-B/C/E 零冲突、1 文件、判据归零，风险最低；PR-A 是 P0 但与 #1021 需合一次，放在零冲突项之后。

---

## 1.5 实际产出（全部已完成，**未推 fork**）

| PR | 分支 | 提交 | 改动 | 状态 |
|---|---|---|---|---|
| **PR-A** | `perf/app-icon-cache` | `1ebde030` | 4 文件 **+274 / −65** | ✅ 已设备验证 |
| **PR-B** | `perf/search-layoutinfo` | `a0a0939a` | 1 文件 **+22 / −17** | ✅ 编译 + ktlint 通过 |
| **PR-C** | `chore/drop-shared-transition-scaffold` | `eb68516a` | 2 文件 **+147 / −177** | ✅ 编译 + ktlint 通过 |
| **PR-D** | `perf/image-loading-indicator-loading-state` | `ef564698` | 1 文件 **+28 / −1** | ✅ 编译通过 |
| **PR-F** | `perf/throttle-download-progress` | `4195b845` | 2 文件 **+25 / −0** | ✅ 编译通过（基于 `0b0bc2a7`）|
| ~~PR-E~~ | — | — | — | ❌ **否证 · 放弃** |
| ~~PR-G~~ | — | — | — | ❌ **否证 · 放弃** |

**worktree**：`<worktrees-root>/komi-perf-icon` · `<worktrees-root>/komi-perf-search` · `<worktrees-root>/komi-perf-nav` · `<worktrees-root>/komi-perf-img` · `<worktrees-root>/komi-perf-throttle`

### 两项被否证的原因

| PR | 原因 | 详见 |
|---|---|---|
| **PR-E** ColorScheme 缓存 | 量化后落在**噪声里**（纯对象分配，数十微秒；同帧 `TextAnnotatedStringNode:measure` 单次高达 56 ms）。且 `VERIFICATION.md` 里"key 永不命中"的说法**是错的** —— `MangaPersonality`/`ClassicPersonality` 都是 `@Immutable data class`，按值比较会命中 | [`proposals/PR-E-refuted.md`](proposals/PR-E-refuted.md) |
| **PR-G** 触发去重 | **前提不成立**：`AppsRoot` 那条只调 `autoCheckForUpdatesIfNeeded()`，被 30 分钟冷却挡住后在任何 sync 之前返回 → **同一次回前台只跑 1 次，不是 2 次**。且"修掉 addObserver 回放"会**抑制合法行为**（前台停留超 30 分钟后切到应用库时，那个回放是唯一会触发更新检查的路径） | [`proposals/PR-G-refuted.md`](proposals/PR-G-refuted.md) |

---

# 第二部分 · 积压（Backlog）

> **本区域专门存放"已定位但当前不做"的项。**
> 查待办时的规则：**看"解除条件"是否已满足**；满足则升入第一部分，否则继续留在此处。
> 每项都必须写清「为什么推迟」和「什么条件下能捡起来」，避免将来只看到"被推迟"却不知何时可做。

## 2.1 等栈落地（`B-1`）

### ~~B-1a · repository dispatcher 统一~~ → ❌ **已核查 · 决定不做**

> 详细核查见 [`proposals/B-1-dispatcher-decision.md`](proposals/B-1-dispatcher-decision.md)

| 项 | 内容 |
|---|---|
| **核查结论** | **前提不成立。** `HttpClient(OkHttp)` 自己用专用线程池做 I/O（`enqueue`），网络读写**不在主线程**；且用 sched 数据做主线程 CPU/等待拆分时，**切片清单里没有任何网络或 JSON 相关项** → 反序列化也没压在主线程 |
| **原建议为何不可行** | "在共享 HTTP 封装层统一加" —— `HttpClientFactory.kt:102` 的 `executeRequest` 是 **`suspend inline fun <reified T>`**（为了 `body<T>()` 反序列化），**`withContext` 不能在 inline 函数体内使用** |
| **若将来确需，落点已记档** | `BackendApiClient`（`core/data`，15 个 `suspend fun`）= 覆盖面最大的单点；`ForgejoApiClient`（6 个）同类；20 处裸调用需逐点（`RepoPages` 9 · `Starred` 5 · `DeveloperProfile` 4 · `Details` 1 · `HostToken` 1） |
| **数字更正** | 先前的"4 个 repository / 19–26 处"不准。按共享客户端 vs 裸 `httpClient` 重算 = **裸调用 20 处** |

### ~~B-1b · `fetchReleaseWindow` 补 dispatcher~~ → ❌ **同上，不做**

### B-1c · `AppsViewModel.withDerived` 移出 Main　`[保留 · 待决策]`

| 项 | 内容 |
|---|---|
| **位置** | `AppsViewModel.kt:114`（`.map { it.withDerived() }`，L121 起含 **6 处 `toImmutableList`** + 过滤 + 排序，**全文 0 处 `flowOn`**）|
| **为何它不同于 B-1a** | 这一项是**纯 CPU 工作**（列表过滤/排序/构造不可变列表），**确实跑在 `viewModelScope` 的 Main 上** —— 与网络无关，不受"OkHttp 已隔离 I/O"那条结论影响 |
| **为什么推迟** | ① 撞 **#1013 / #1033** 两条在飞 PR；② **收益未量化** —— 未测过 6 次 `toImmutableList` 的实际耗时 |
| **解除条件** | 栈内 #1013 / #1033 合并后；**且先量化**（在 `withDerived` 内打点，看单次耗时的量级）|
| **待你决策** | 是否现在就做（需先量化），还是等栈落地 |

## 2.1ter 等新思路（`B-2c`）

### B-2c · 进入应用库的 `measure` 成本（lazy grid subcompose）　`[保留 · 待决策]`

| 项 | 内容 |
|---|---|
| **实测** | 受控复测（启动 → 静置 15s → 进入 ×6）：每次进入产生**一次 `measure`**，稳定在 **106–232 ms**（衰减后 ~106 ms）。这是**每次都付**，不是一次性代价 |
| **构成** | `Compose:recompose` 33–123 ms（主导）+ measure 自耗 33–82 ms + `applyChanges` 16–33 ms。**文本测量只占 12%**（11–14 ms）|
| **机制** | `LazyVerticalGrid` 的 `SubcomposeLayout`：**视口内 item 的组合发生在 measure 阶段** |
| **已否证的两条修法** | ① **`AppsState` 加 `@Immutable`** —— 实测逐帧几乎逐位相同（见 [`proposals/B-2a-fix1-refuted.md`](proposals/B-2a-fix1-refuted.md)）；报告里 `skippable=false: 0`，**55 个 composable 全部可跳过**，不稳定性没阻止任何跳过。<br>② **保活子树** —— `onForgotten = 0`，**离开时没有任何销毁发生**，这条修法无从下手 |
| **为什么推迟** | **没有已验证的修法。** 剩下的方向是架构级（状态下推 / 分层，让进入时的组合量下降），**收益未知**且是重构 |
| **解除条件** | 出现"有依据的、能把进入时的组合量降下来"的方案；或确认这 106 ms 就是 20 张卡组合的固有成本、不值得动 |
| **待你决策** | 是否投入做架构级方案 |

## 2.1quater 已改判 · 无障碍语义（原 B-3a）

> **原判「收益条件化」是错的，已改判。** 保留此条以记录改判过程。

| 项 | 内容 |
|---|---|
| **原判词** | "设备上没有 a11y 服务时不会发生，故不是普适缺陷"，优先级 P2 |
| **改判依据** | 本机启用 **11 个 a11y 服务**：StayFree / ZD一键设置 / Anywhere / Termux / AutoJS Pro / GKD / GameOCR / Folder Widget / 投屏 / Bixby / 购物助手 —— **全是玩机与自动化工具，无一是屏幕阅读器**。`accessibility_enabled=1` |
| **结论** | **对玩机用户是常态，不是条件化。** komi-store 自身集成 Shizuku/Dhizuku，目标人群与该人群高度重合（证据一直在代码里） |
| **判据（实测）** | 语义切片 **3.6 次/秒**；**37 次里 27 次（73%）落在那 6 帧的 ±150ms 内**，每个慢帧配 4–5 次；墙钟合计 237ms/10.26s，CPU 38.8ms（主线程 5.0%），**等待占 84%** |
| **危害在时机，不在总量** | 由变化的**规模**驱动：22 张卡整体重建 → 一次巨大语义 delta → `getAllUncoveredSemanticsNodesToIntObjectMap()` 重建整棵 **232 节点**的树（字节码核实：该调用在 `isEnabled` 门控**之外**，无条件执行） |
| **❌ 已撤回的修法** | "合并语义节点、减少 `semantics{}`" —— 实测 `--compressed` 只省 **5 个**节点（232→227），**无冗余可裁** |
| **✅ 正确处置** | **不是独立修复项，是 PR-A 的下游验收项。** PR-A 让 22 张卡不再重建 → 语义 delta 归零 → 那 27 次同步随之消失 |
| **附带判据** | 每个慢帧 ±150ms 内的语义同步次数 **4–5 → ≤1** |

## 2.2 原因未诊断（`B-2`）

### B-2a · 文本测量 6.4 次/卡（B6）

| 项 | 内容 |
|---|---|
| **现象（已实测）** | 22 张卡产生 **140 次** `TextAnnotatedStringNode:measure`；同帧 `TextLayout:initLayout` 93 次、`Constructing StaticLayout` 71 次；`AndroidOwner:measureAndLayout` 单帧 **17.42 ms** |
| **判据** | 每帧文本测量 **140 → ≤44**；`measureAndLayout` **17.42 → <6 ms** |
| **为什么推迟** | **原因未确定**。可疑点是 `AdaptiveListDetail.kt:91` 的 `BoxWithConstraints`（`SubcomposeLayout`，首帧需多轮 measure→subcompose），**但未证实**。不查清就改会打偏 |
| **解除条件** | 先做**只读诊断**：为什么每卡测 6.4 次（subcompose 多轮？文本 invalidation 循环？），产出"可修/不可修"判定 |

### B-2b · 无限动画的可见性门控

| 项 | 内容 |
|---|---|
| **背景** | 官方 a11y 文档与设计文档 `UX-ARCHITECTURE.md` 都要求无限动画按可见性暂停（`isInLazyListVisibleRange()` helper 或 `LocalLifecycleOwner` 感知），**但该 helper 全仓不存在** |
| **与 PR-D 的关系** | PR-D 只**移除**列表内的无限动画；若将来要在别处保留无限动画，需要先设计这套门控 |
| **为什么推迟** | 需要设计，不是"删参数"级别 |
| **解除条件** | 出现"必须在列表内保留无限动画"的需求时 |

## 2.3 收益条件化（`B-3`）

### B-3a · 无障碍语义收敛

| 项 | 内容 |
|---|---|
| **现象（已实测）** | 语义相关切片合计 **110ms/8s**：`getAllUncoveredSemanticsNodesToIntObjectMap` 69ms + 两项事件 26/15ms |
| **为什么条件化** | **Compose 的入口受 `isEnabled` 门控**（字节码核实 `onSemanticsChange`/`onLayoutChange`）；本机启用 **11 个 a11y 服务**才显现。**设备上没有 a11y 服务时不会发生，故不是普适缺陷** |
| **旁证** | AndroidX 自己为这类开销引入了 `isAccessibilityPerformanceEnabled`（`AndroidComposeUiFlags.android.kt:106`，默认 true，带 TODO b/529420099） |
| **解除条件** | 若要在"启用 a11y 的设备"上做优化（这类设备通常正是性能敏感设备） |

---

# 第三部分 · 已否证（不得重走）

| 假说 | 否证方式 | 结论 |
|---|---|---|
| 漫画装饰层是主因 | 人格 A/B（Manga vs Classic） | 无关（61.4% vs 63.3%） |
| tab 转场动画是主因 | transition=None | 无关（仍有 ~150ms 停顿） |
| Coil 线程模型是主因 | 同构建类型对照 | 无关（冷 67.4% vs 67%，热 p90 均 40ms） |
| 主线程被丢到小核 | 核归属统计 | 无关（37.5% 时间在 3.73GHz 超大核） |
| CPU 降频 | 频率采样 | 无关（活跃升至 2000–2241MHz） |
| 主线程"算"得太多 | sched 数据拆 CPU/等待 | **68% 时间在等，不是算** |
| `NavHost` 缺 state 接缝 | nav 库字节码 | **接缝已存在**：`NavHostKt:1524` 内置 `rememberSaveableStateHolder()` |
| `postAndWait` 可修 | 调用链核实 | **不可修**：`RenderNode.commit` 同步等 RenderThread，管线固有 |
| 分帧能解决那 6 帧 | 帧内计数 | **6 帧里 `animation` 计数全为 0**：22 张卡是**单次同步块**，无让出点 |
| "实测测不出差别 → 不值得改" | 判据更换 | **错误推理**：旗舰上测不出 ≠ 弱设备无收益。改用设备无关的工作量计数 |

---

# 第四部分 · 每项的标准动作

```
1. 记录起点：该场景的绝对工作量计数（次数 / 分配 / 趟数）
2. 只改一处（一个 commit）
3. 构建 → 安装 → 跑同一手势脚本
4. 记录终点：同一组计数
5. 达标 → 保留；不达标 → 回退 + 写否证记录（不是失败，是信息）
6. 同轮发现的新问题 → 只登记进第二部分，不展开
```

**工具**
- `run-measure.ps1` — 一次原子运行内取刷新周期 + 主线程帧成本 + decode 次数
- `per_frame.py` — 慢帧与快帧逐切片对比
- `counterfactual.py` — 在同一批数据上算"若去掉某项，尾部会变成多少"
- `cpu_vs_wait.py` — 把"算"与"等"拆开（**这张表推翻了全部基于墙钟时长的结论**）
- `locate_bursts.py` — 定位重组簇在时间轴上的位置
- `measure.py` — 量纲自检 + C/B 归一化

**工具纪律**
- `run-measure.ps1` 在刷新率漂移时会**拒绝给出结论**——不得绕过该拒绝
- 不得用 `Total frames rendered` 推算帧率（会得出 326fps 这类不可能值）
- 新引入的每个读数先做量纲自检，再用于判据
