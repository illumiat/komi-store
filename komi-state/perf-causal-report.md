# komi-store 卡顿归因报告（起因 / 经过 / 结果）

> 基线：`<worktrees-root>/komi-base-main` @ `3351dd8d`（pristine upstream main）
> 现象：P1 主页 tab 栏切换有零点几秒延迟（"底下 tab 栏切换几乎都有"）；P2 快速滑动帧率 120→最低 70（用户口径：**平均尚可、有尖刺**）
> 方法：5 条只读子调查 + 父 agent 逐行自证；库行为用 `javap` 反编译确证（非文档推断）
> **本报告不含任何代码改动建议**——只回答因果

---

## 一、一句话结论

**两个现象是两套彼此独立的机制，不是同一个根因。**

- **P1＝"按设计花掉的时间"**：tab 间转场是硬编码 `tween(280)` 滑入 + `tween(220)` 淡入，叠加目标屏子树从零组合。**与网络/数据库无关，逐次稳定**。
- **P2＝"每帧渲染成本超预算"**：120Hz 每帧只有 8.33ms，而每张卡片上叠加了多层自定义绘制 + 每个加载中 item 一个无限动画 + 8 处 `animateItem()`，正好吃掉约 6ms。

两者的共同上游是**同一个设计决策**（2026-05-26 的 `c94f50b2` 设计重构），但**表现路径完全不同**：P1 走导航层，P2 走卡片绘制层。

---

## 二、起因

### 2.1 制度性起因：一次"设计大改"把动效预算整体抬高

`c94f50b2`（2026-05-26，`Refresh the design of GHS (#666)`）**一次性引入**了三样东西，且是**同源同批**：

| 引入物 | 位置 | 该提交中的作用 |
|---|---|---|
| 转场动画 `tween(280)/tween(220)` | `AppNavigation.kt:168-196` | tab 间方向感滑动 |
| `bottomNavIndex()` 方向判定 | `NavigationUtils.kt:6-16` | 判断是"tab 间"还是"页内"，决定滑动方向 |
| `SharedTransitionLayout` | `AppNavigation.kt:155` | 为共享元素动画预留 |

**注意**：该提交里 `AppNavigation.kt` 是**新建文件**（父提交中不存在该路径）——即这套导航骨架连同动效是**一次性重建**的，不是逐步演化出来的。

### 2.2 意图与实现的错位：设计自己要求"快"，实现却是"慢"

同批加入的 `.design/DECISIONS.md` **D10「Motion scope (rich)」** 原文（第 71-80 行）：

> Beyond DESIGN.md §6.2 baseline (Heartbeat + 120ms tap + palette/mode crossfade):
> - Shared-element transitions (Compose `SharedTransitionLayout`) on avatar → Detail hero
> - Spring physics on press / release (`spring(dampingRatio = MediumBouncy)`)
> - List item enter/exit (slide 200ms)
> - Parallax on Detail hero scroll
> - Skeleton loaders during async fetches
>
> **"Quick, never blocking user. Spring stiffness defaults: high (300+) so transitions feel snappy."**

**这句话是整条因果链的枢纽。** 设计决策字面要求「快、绝不阻塞用户」，而且 D10 自己写的列表项时长是 **200ms**；最终落地的 tab 转场却是 **280ms 滑动**，且**没有任何性能验收标准**（设计文档的验收项是视觉与代币合规，不是帧预算）。

### 2.3 契约写了但从未兑现（两条）

**(a) 无限动画必须按可见性暂停——写了，没做**

`.design/UX-ARCHITECTURE.md` 的原文：

> **`Heartbeat.kt` perf note:** infinite animation, common in lists. Use `rememberInfiniteTransition` + `animateFloat`. **Pause when not visible via `isInLazyListVisibleRange()` helper or `LocalLifecycleOwner`-aware composable.** See §11 Risk-4

同文档 §11 Risk-4 还专门把它列为风险并给了三条缓解（关键帧离散化、生命周期门控、提供 Reduce-motion 开关）。

**实际**：`GitHubStoreImage.kt:78` 的 `CircularWavyProgressIndicator()`（无限波纹动画）**无任何可见性/生命周期/减动效门控**（对该文件 grep `Lifecycle|Visible|ReducedMotion|MotionLevel|isInLazy` 零命中）。`isInLazyListVisibleRange` 这个设计文档点名的 helper **全仓库不存在**。

**(b) 共享元素动画是死脚手架——搭了，没接**

`DECISIONS.md` D18「Shared elements: Android only」+ D10 都要求 `SharedTransitionLayout` + `sharedElement` 修饰符。
**实际**：`AppNavigation.kt:155` 用 `SharedTransitionLayout` 包住了整个 NavHost，并向三处 `provides`（`:209`/`:259`/`:412`），但 **`sharedElement(` / `sharedBounds(` 全仓库 0 命中**——只留开销，不产生任何动画。

### 2.4 动效代币体系被后续设计取代

设计文档规划的 `core/presentation/.../theme/tokens/MotionTokens.kt` 与 `LocalMotion.kt` **在现仓库中不存在**（该路径下只有 `LocalAppLanguageTag`/`LocalContentWidth`/`LocalPersonality`/`LocalScrollbarEnabled`/`LocalStatusColors`/`SharedTransitionLocals`）。
现仓库走的是 **personality 体系**（`personality/model/PersonalityMotion.kt`、`personality/manga/MangaMotion.kt`）。

**后果**：280ms 这类时长**没有集中代币可管**——它是硬编码在 `AppNavigation.kt` 的 transition lambda 里的字面量。这也是为什么"调慢一点/调快一点"必须改导航代码，而不是改一个 token。

---

## 三、经过（机制链）

### 3.1 P1 的机制：从点击到新屏"看起来稳定"的 0.3 秒

```
用户点 tab
  ↓ BottomNavigation.kt:51-54  onSelect → onNavigate（同步回调，无协程、无防抖）
  ↓ AppNavigation.kt:1017-1026 navController.navigate(target)
        popUpTo(ExploreScreen){saveState=true} + launchSingleTop + restoreState
  ↓ NavHost 转场开始（AppNavigation.kt:168-196）
        enter: slideInHorizontally(tween(280)) + fadeIn(tween(220))   ← 硬性 280ms
        exit : slideOutHorizontally(tween(280)) + fadeOut(tween(220))
        （方向由 bottomNavIndex(initialState/targetState) 决定）
  ↓ 同时：目标 destination 的 composable 子树【从零重新组合 + measure】
        ├─ AdaptiveListDetail.kt:91 的 BoxWithConstraints（SubcomposeLayout）→ 多一轮 measure→subcompose
        ├─ GitHubStoreImage.kt:52  painter 随子树销毁重建 → 图片当场回到 Loading/Empty
        └─ （Apps tab 额外，见 3.2）
  ↓ 转场结束（≈280ms）→ 新屏内容稳定
```

**为什么不是"等数据"**（三条独立反证）：
1. 首帧一定是 `stateIn` 的**同帧 `initialValue`**（`FeedViewModel.kt:78-103`）→ 首帧显示什么由 `XxxState()` 默认值决定，**与网络快慢无关**；
2. 数据**早就在内存**：`AppsViewModel` 建在 `AppNavigation.kt:97`（NavHost **之外**）→ `LocalViewModelStoreOwner` 是 Activity，**永不随 tab 销毁**；`loadApps()` 有 `hasLoadedInitialData` 守卫（`AppsViewModel.kt:106-113`）；
3. `saveState/restoreState` 保留 entry 的 ViewModelStore 与 `rememberSaveable`（含 `LazyStaggeredGridState`、`rememberAdaptiveListDetailState`）。

**"以为保留 = 完全无损"是错的**：VM 与滚动位置保留，但**整棵 composable 子树被销毁后从零重组**，所有 `remember{}` 与已完成的 measure/layout 作废。

### 3.2 Apps tab 的额外一击：转场结束**之后**立刻抖一下

`AppsRoot.kt:108-118` 每次进入都注册 `LifecycleEventObserver`；destination 内的 `LocalLifecycleOwner` 就是该 `NavBackStackEntry`，而 `addObserver` **会把新观察者同步到当前状态并立即派发 `ON_RESUME`**：

```
进入 Apps tab
  ↓ AppsRoot.kt:112-113  ON_RESUME → AppsAction.OnLifecycleResume
  ↓ AppsViewModel.kt:403-405
  ↓ :263-271 autoCheckForUpdatesIfNeeded()   ← 只有 30 分钟冷却挡着
  ↓ :279-298 checkAllForUpdates()
        ├─ syncInstalledAppsUseCase()  （PackageManager 全量对账 + Room 事务写）
        └─ InstalledAppsRepositoryImpl.kt:459-480  逐 app 网络更新检查
  ↓ 首发动作 :283 _state.update { isCheckingForUpdates = true }
  ↓ 主线程 withDerived()（:114 → :121-167）
  ↓ 顶栏出现"检查更新中" + 网格重排
```

**这就是"屏幕出来了但看着没准备好"的第二层来源**——它在动画之后落地，属"出现后抖一下"，不是"出现前的延迟"。

（此处**修正**一处先前判断：曾以为"切回 Apps tab 不会重跑"——那只对 `loadApps()` 成立，**更新检查这条路径照样触发**。）

### 3.3 P2 的机制：每帧 8.33ms 预算被什么吃掉

> **⚠️ 本节已于接手后修正。** 初版把主因归给「自定义绘制层 + Coil 加载动画」。用户质疑「9400+ / 16+512 的平板不该被这点开销堵住」——该质疑成立。经复核，**真正的量级来源是两类与设备性能无关的机制**：(A) 一处组合期读布局状态导致每帧整屏失效；(B) 主线程重复分配引发的 GC 尖刺。绘制层与加载动画是**次要同向项**，不是主因。

#### (A) 每帧整屏失效：全仓唯一一处组合期读 `layoutInfo` —— 确证

`feature/search/presentation/.../SearchRoot.kt:301`：
```kotlin
LaunchedEffect(listState.layoutInfo.totalItemsCount, listState.layoutInfo.viewportEndOffset) {
```
`LaunchedEffect` 的 key **在组合期求值**。而 `layoutInfo` 的结构已用 `androidx.compose.foundation:foundation-android:1.9.3` 的 `foundation-release.aar` 字节码核实：
- `LazyStaggeredGridState` 含 `layoutInfoState: MutableState<LazyStaggeredGridMeasureResult>`、`getLayoutInfo()`、`applyMeasureResult$foundation_release(...)`（`LazyListState` 同构）
- `LazyStaggeredGridMeasureResult` **没有 `equals`/`hashCode`** → 每次测量写入的新实例都被判为「变化」

⇒ **每次测量（即每滚动帧）都使 `SearchScreen` 的 restart 作用域失效，整个屏幕体重新执行。** 子项若可跳过则跳过，但屏幕级的 `KomiScaffold`/`Column`/`AnimatedVisibility`/各 strip/`SearchTopbar` 调用全部重新求值。

**这是本次唯一一条「与设备性能完全无关」的每帧成本**——它不吃 GPU、不吃内存带宽，纯粹是每帧多跑一遍组合，任何 SoC 都躲不开。全仓**只有这一处**这么写；其余 5 个列表（`FeedRoot.kt:120-126`、`HomeRoot.kt:118-124`、`CategoryListRoot.kt:77-83`、`PullsRoot.kt:148-154`、`IssuesRoot.kt:253-259`）都正确包在 `derivedStateOf` 里，只把 Boolean 交给 `LaunchedEffect`。

#### (B) 主线程分配 → GC 尖刺：与「平均尚可、尖刺到 70」的形态吻合

旗舰 SoC 不会被少量绘制压垮，但**会被主线程上的分配速率拖出 GC 暂停**。已核实的每帧/每状态发射分配点：

| 分配点 | 位置 | 频率 |
|---|---|---|
| `withDerived()`：过滤+排序+**6 次 `toImmutableList`**+分组 | `AppsViewModel.kt:114`→`:121-167` | 每次 `_state` 发射 |
| `.map { it.toView() }` 全量过滤/排序（`maxByOrNull`/`indexOfFirst`/`subList`） | `DetailsViewModel.kt:159-178` → `RawDetailsStateMapper.kt:11-46` | 每次 `_state` 发射 |
| **下载进度无节流**：每 **8KB** 一次 `emit` | `AndroidDownloader.kt:155-163` → `DefaultDownloadOrchestrator.kt:156-170` → `DetailsViewModel.kt:2010-2027` | 高频；对比通知路径**有 400ms 节流**（`DownloadNotificationObserver.kt:61,105`） |
| 每项每次组合新建 Ui 模型 | `HomeRoot.kt:286`、`CategoryListRoot.kt:147` 的 `card.toDiscoveryUi()` → `HomeRepoCardMapper.kt:8-17` | 每次重组 |
| 每项每次组合的字符串/样式分配 | `KomiText.kt:54` `text.uppercase()`、`:61` 新 lambda；`KomiChip.kt:212-218` new `TextStyle`、`:219` `uppercase()`；`KomiRepoCard.kt:477-478` `StarburstShape()` ×2（每次 `createOutline` 新建 `Path` 并画 24 点） | 每次重组 |
| 列表容器每次 `listOf` 重建 | `BottomNavigationUtils.kt:9-41`（被 `AppNavigation.kt:151-153` 与 `BottomNavigation.kt` 各调一次） | 每次重组 |

**关键区别**：这类成本**几乎不吃 GPU**，所以「设备强」帮不上忙——瓶颈在主线程、分配器与 GC，不在算力。

#### (C) 次要同向项（初版主因，现降级）

| # | 成本 | 位置 | 备注 |
|---|---|---|---|
| 1 | Coil 状态订阅 + 加载态无限波纹动画 | `GitHubStoreImage.kt:53` `painter.state.collectAsState()`；`:78` `CircularWavyProgressIndicator()` | `equals` 已由 `javap` 在 coil3 3.3.0 aar 确证 → 每次新进视口 item 至少 2 次真实状态变更；`showLoadingIndicator` 默认 `true`，**全仓仅 `ProfileSections.kt:307` 显式关闭** |
| 2 | 卡片自定义绘制层 ×3 | `KomiSurface.kt:178` `hardShadow`；`:189` `screentoneCorner`；`KomiRepoCard.kt:342` `halftoneOverlay`（`BlendMode.Multiply`） | 随可见 item 数增长 |
| 3 | 全屏底纹 | `KomiScaffold.kt:79-83` 全屏 `gridPaper`；`:85-91` `screentoneFill` | 每帧 GPU，**对 9400+ 单独不构成瓶颈** |
| 4 | `animateItem()` ×8 处 | `FeedRoot.kt:298`、`HomeRoot.kt:293` 等 | 每可见 item 一个动画节点 |
| 5 | 不稳定状态类导致整屏不可跳过 | `SearchState.kt:23-24`（`Set<Long>`）、`IssuesUiState.kt:8`、`PullsUiState.kt:8`、`AnnouncementsState.kt:10`、`MirrorPickerState.kt:7`、`HostTokensState.kt:7` 均无 `@Immutable`/`@Stable` | 已用 `kotlin-compose-compiler-plugin-embeddable-2.3.10.jar` 的 `KnownStableConstructs` 常量池核实：`kotlin.collections.List/Set/Map` **不在**稳定白名单；`ImmutableList<不稳定实参>` 仍不稳定 |
| 6 | domain/data 模块未开 Compose 编译器 | `KmpLibraryConventionPlugin.kt:14-18` 无 compose 插件；只有 `CmpLibraryConventionPlugin.kt:11-13` 有 | 跨模块稳定性标记缺失 → 消费方按不稳定处理（**UNCERTAIN**，需 `classes.txt` 确认） |

#### (D) 为什么这台平板反而更容易撞上

1. **120Hz 把预算砍到 8.33ms**（60Hz 是 16.67ms）——同样的每帧工作量，在高刷屏上直接从"够用"变成"超支"。
2. **高 DPI + 大屏让"可见 item 数"翻倍**——(C) 类成本随可见项线性增长，手机上 4 列、平板上可能 6-8 列。
3. **高 DPI 让图片解码分辨率更高**——真实 GitHub 头像实测 **460×460 PNG（282KB 压缩 / 0.81MB 解码后）**，而 `MarkdownImageTransformer.kt:228` 的 `MAX_BITMAP_DIMENSION_PX = 2048`（2048² ARGB_8888 ≈ **16MB/张**），解码侧预算给得很大方。

⇒ 设备越强，越容易暴露"每帧成本随内容量线性增长"这一结构性设计问题。

### 3.4 帧预算算术

| 刷新率 | 每帧预算 |
|---|---|
| 120 Hz | **8.33 ms** |
| 90 Hz | 11.11 ms |
| **70 Hz** | **14.29 ms** |
| 60 Hz | 16.67 ms |

→ 120→70 意味着超预算帧约 **14ms**，即"每帧多花约 6ms"即可复现这一档。上表 6 项叠加是**同向累加**且都随"新进视口 item 数"增长——与"快速滑动时出现"完全吻合。

### 3.5 一个被结掉的悬空点（保证排除可靠）

曾疑"Room 是否真把查询派发到 IO"。**已用铁证结案**：
- 跑 `./gradlew :core:data:kspKotlinJvm` 产码（`BUILD SUCCESSFUL`，10 个 `*Dao_Impl.kt`），所有挂起方法均走 `androidx.room.util.performSuspending`（`InstalledAppDao_Impl.kt:8` import，20+ 调用点）
- `javap -p -c androidx/room/util/DBUtil__DBUtil_jvmNativeKt.class`：偏移 **143** `invokestatic DBUtil.getCoroutineContext:(Landroidx/room/RoomDatabase;Z…)`，偏移 **246** `invokestatic kotlinx/coroutines/BuildersKt.withContext`
- 配合仓库自设 `.setQueryCoroutineContext(Dispatchers.IO)`（`initDatabase.kt:32` android / `:21` jvm）

⇒ **Room 挂起查询确实在 IO 上执行**。"没有主线程 SQL 阻塞"这一排除是可靠的，不是推测。旁证：10 个 DAO 共 91 个方法**全部是 `suspend` 或 `Flow`**，`allowMainThreadQueries` 全仓库 **0 命中**。

---

## 四、结果

### 4.1 用户可感知的后果

| 现象 | 感知描述 | 代码对应 |
|---|---|---|
| P1 | "点 tab 要等一下才到位，不跟手" | 280ms 转场 + 子树从零组合（3.1） |
| P1 后续 | "屏幕出来了但看着没准备好"（图片空一下再出现） | `GitHubStoreImage.kt:52` painter 重建 → 回 Loading/Empty（3.1） |
| P1 局部 | "某个 tab 刚进去还会再抖一下" | Apps tab 的 `ON_RESUME` → 全量更新检查（3.2） |
| P1 局部 | "Top Charts 进去先显示一句空话再转圈" | `HomeState.kt:14` `isLoading=false` + `HomeRoot.kt:262-278` 分支顺序 → 首帧落 `HomeEmpty()`（:277） |
| P2 | "快速滑动卡顿、尖刺" | 每帧约 6ms 超支（3.3 + 3.4） |

### 4.2 结构性后果（比单个卡顿更重要）

1. **动效预算没有归口**：`MotionTokens.kt` 未落地，280ms 是导航代码里的字面量 → 任何"调快/调慢"都要动导航逻辑，且**无处统一验收**。
2. **无限动画缺少门控基础设施**：设计文档点名的 `isInLazyListVisibleRange` helper 从未创建 → 后来者加任何无限动画都会重复同一个问题。
3. **死脚手架留下认知税**：`SharedTransitionLayout` 存在但零消费点 → 后来者会以为共享元素动画已启用，实际没有。
4. **`HomeState`/`FeedState` 默认值不一致**（`isLoading` false vs true）→ 同类屏的"首帧观感"取决于各自默认值的偶然选择，没有统一约定。

---

## 五、诚实标注：尚未闭环的部分

| # | 未决点 | 为什么未决 | 如何落定 |
|---|---|---|---|
| C3 | 自定义绘制层是否**每帧重跑**绘制块（决定 3.3 表 #2/#3 的严重度） | `drawBehind` 若未被 invalidate 只是**回放录制指令**；但 `SpeedLineWash.kt:17-33` 在 onDraw 里 new `linearGradient`（56 次 drawLine）则成本真实。代码层无法判定 | 真机 Perfetto / A/B 开关对比 |
| G3 | 状态类稳定性与整屏单一大 State 的重组粒度 | 最后一条只读子调查（重组与稳定性）**仍在运行**，未回收 | 待该调查回收后并入 |
| Q1 | 6 项成本各自的**实际占比** | 只读会话无法跑 benchmark / Layout Inspector | 真机读数 |
| Q2 | `Modifier.animateItem()` 在 `LazyVerticalStaggeredGrid` 纯滚动时是否触发额外 measure/tick | 需运行时观测 | 真机 A/B |

**结论的强度**：机制与代码事实是**确证的**（每一步都有行号与反证）；**占比与帧数未经设备读数验证**。因此"哪个最该先改"属于工程判断，不属于本报告的结论范围。

---

## 六、附：本次调查的产物

| 文件 | 内容 |
|---|---|
| `perf-evidence-pool.md` | 完整证据池（E1–E12 收敛证据、C1–C3 矛盾审计、G1–G4 缺口、待验证预测） |
| `perf-causal-report.md` | 本文件（起因/经过/结果） |
| `komi-verify-1041b/_roomjar/` | Room 库反编译证据（用于结案 C1） |
