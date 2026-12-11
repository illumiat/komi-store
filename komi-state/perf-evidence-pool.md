# 性能问题证据池（tab 切换延迟 + 滑动掉帧）

> 基线：`<worktrees-root>/komi-base-main` @ `3351dd8d`（pristine upstream main）
> 方法：5 个只读子调查 + 父 agent 逐行复核（子调查结论必须自证后才采纳）
> 状态：**进行中** —— 已回收 2/5 条子调查

---

## 0. 现象精确定义（用户口径）

| 现象 | 用户的描述 | 解析后的可测定义 |
|---|---|---|
| P1 | 主页 tab 栏切换（如「发现」→「应用库」）有零点几秒延迟，底下 tab 栏切换几乎都有 | 点击 tab 到**新屏内容稳定可见**之间的时间，约 200–350ms |
| P2 | 快速滑动时帧率从 120 掉到最低 70 | **平均尚可、有尖刺**（用户确认）；即卡顿帧/长帧，非持续低帧 |

**帧预算换算**（区分两种机制的关键）：

| 刷新率 | 每帧预算 |
|---|---|
| 120 Hz | 8.33 ms |
| 90 Hz | 11.11 ms |
| 70 Hz | 14.29 ms |
| 60 Hz | 16.67 ms |

→ 120→70 意味着**超预算帧约 14ms**。若某操作固定插入 ~14ms 主线程工作，就会稳定复现「120→70 档」的尖刺。

---

## 1. 收敛证据（已自证）

### E1 — P1 有明确的构造来源：转场动画本身就是 280ms
- `composeApp/.../app/navigation/AppNavigation.kt:168-196`
- tab 间切换时（`initialState.bottomNavIndex() != targetState.bottomNavIndex()`）：
  - `enterTransition`: `slideInHorizontally(tween(280)) + fadeIn(tween(220))`
  - `exitTransition`: `slideOutHorizontally(tween(280)) + fadeOut(tween(220))`
- **280ms 是按设计花掉的**，且转场期间新旧两屏**同时在组合**。
- 判定：P1 的「零点几秒」= 这个动画时长 + 新屏首帧组合耗时。**这是设计意图使然，不是 bug**；要"跟手"必须缩短或替换转场。

### E2 — 首帧前没有同步网络/Room 往返
- 全部 5 个 tab 的 ViewModel 都把工作交给 `viewModelScope.launch`，跨首个挂起点即让出主线程。
- 首个 emit 一定是 `stateIn` 的同帧 `initialValue`（`FeedViewModel.kt:78-103`）→ **首帧显示什么完全由 `XxxState()` 默认值决定，与网络快慢无关**。
- 真 IO 都在 `Dispatchers.IO`：`FeedRepositoryImpl.kt:54` `withContext(IO)`；`HomeRepositoryImpl.kt:166` `flowOn(IO)`。
- 判定：**排除「首帧等数据」这一机制**。

### E3 — Room 层无主线程 SQL 阻塞（强反证）
- 10 个 `@Dao` 接口 91 个方法声明，**全部是 `suspend fun` 或 `Flow<T>`，零个同步方法**；`allowMainThreadQueries` 全仓库 **0 命中**。
- `BootReceiver.kt:19,30` 与 `DesktopApp.kt:90` 确有 `runBlocking` 主线程阻塞，但**都不在 tab 切换/滑动路径**。
- Ktor 请求管线经 javap 核实跑在 engine 自己的 IO dispatcher（`HttpClientEngineBase.coroutineContext`），**不在主线程** → `HttpClientFactory.kt:91` 的 `runBlocking` token 读取不落主线程。
- 判定：**排除「主线程 SQL / 主线程网络」这一机制**。

### E4 — 切回 Apps tab 不重跑 `loadApps()`（✓ 成立），**但会重跑更新检查**（✗ 我先前漏了）
**成立部分**：`AppsViewModel.kt:93,106-113` 用 `hasLoadedInitialData` 守卫 + `SharingStarted.WhileSubscribed(5_000L)`；且 `AppsViewModel` 由 `AppNavigation.kt:97` 在**导航层**（NavHost 之外）创建并常驻订阅（`:98`）→ 其 `LocalViewModelStoreOwner` 是 **Activity**，**永不随 tab 销毁**，`loadApps()` 只在应用启动首次订阅时跑。

**漏掉部分（子调查发现，已自证）**：`AppsRoot.kt:108-118`
```kotlin
val lifecycleOwner = LocalLifecycleOwner.current
DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) viewModel.onAction(AppsAction.OnLifecycleResume)
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
}
```
destination 内的 `LocalLifecycleOwner` 就是该 `NavBackStackEntry`；`addObserver` 会**把新观察者同步到当前状态并立即派发到 `ON_RESUME`** → **每次进入 Apps tab 都触发**：
`AppsViewModel.kt:403-405` → `:263-271 autoCheckForUpdatesIfNeeded()`（仅 30 分钟冷却挡着）→ `:279-298 checkAllForUpdates()` → `syncInstalledAppsUseCase()`（PackageManager 全量对账 + Room 事务）+ `InstalledAppsRepositoryImpl.kt:459-480 checkAllForUpdates()`（**逐 app 网络**）
首发动作是 `_state.update { isCheckingForUpdates = true }`（`:283`）→ 主线程 `withDerived()`（`:114`→`:121-167`）→ 顶栏出现「检查更新中」并重排网格。

**判定**：这是「**过渡结束后立刻抖动**」而非「出现前的延迟」——属于 P1 的次级放大器，且**只在冷却窗口外触发**。

### E10 — `SharedTransitionLayout` 是死脚手架（确认无消费点）
- 声明与提供：`AppNavigation.kt:155`（包住整个 NavHost）、`:209`/`:259`/`:412`（三处 `LocalSharedTransitionScope provides`）
- **`sharedElement(` / `sharedBounds(` 全仓库 0 命中**（grep 全仓仅命中上述声明与 provide）
- 判定：共享元素动画从未被消费 → `SharedTransitionLayout` 只留开销，不产生动画。开销占比 **UNCERTAIN**

### E11 — 每个 tab 目标屏每次切换都「从零组合」（真实的次级放大器）
- **图片全部回到 Loading/Empty**：`GitHubStoreImage.kt:52` `rememberAsyncImagePainter(model)` 的 painter 随子树销毁重建 → `:76-79` 画 `CircularWavyProgressIndicator`、`:81-82` Empty 是空 Box。屏幕出来了但整屏卡片图是空的/转圈 → 正是「看着没准备好」的来源
- **每个列表都套一层 `BoxWithConstraints`**（`AdaptiveListDetail.kt:91-99`，四处：`AppNavigation.kt:214/264/337/925`）—— SubcomposeLayout，首次组合需多一轮 measure→subcompose 才出内容
- **列表 flow 无 `flowOn`，映射跑在主线程**：`AppsViewModel.kt:114` 的 `.map { it.withDerived() }`（`:121-167`：过滤+排序+**6 次 `toImmutableList`**+分组）与 `SearchViewModel.kt:120-125` 的 `.map { computeVisibleRepos(...) }` 都在 `viewModelScope` = **Dispatchers.Main.immediate** → 每次 `_state` 发射都在主线程做列表工作

### E12 — 独立隐患（非本次两个现象的主因，但值得记）
`HttpClientFactory.kt:89-97` 的 `defaultRequest { tokenStore.blockingCurrentToken() }` → `DefaultTokenStore.kt:68-69` `runBlocking { currentToken() }`（ksafe 读 + 解密，**且无内存缓存**，`:61-66`）
- 即**每个 HTTP 请求**都在请求管线里跑一次 `runBlocking`
- 当前不在主线程（请求管线在 Ktor engine 的 IO dispatcher，已证）→ **不是 P1/P2 主因**
- 但这是**埋着的地雷**：任何在 Main 上直接发 HTTP 的调用点都会因此阻塞主线程

---

## 2. 矛盾 / 待解
### E5 — Top Charts 首帧闪空态（与 loading 相反的缺陷）
- `HomeState.kt:14` `isLoading = false` **vs** `FeedState.kt:18` `isLoading = true`（不一致）
- `HomeRoot.kt:262-278` 分支顺序：`isLoading && repos.isEmpty()` → 加载态；`errorMessage != null && repos.isEmpty()` → 错误态；`repos.isEmpty()` → **`HomeEmpty()`**（:277）
- 首帧 `isLoading=false` + `repos` 空 → 落到 `:277` 渲染空态文案，下一帧才变 loading
- 判定：**真实缺陷**，成因是默认值选择 + 分支顺序；观感为「空态一闪」

### E6 — Search tab 分页追加每次都重查三张全表（范围受限）
- `SearchViewModel.kt:957-963`：`appendExploreResults` 每次调用都
  `getAllInstalledApps().first().groupBy{}` + `getAllFavorites().first().associateBy{}` + `getAllStarred().first().associateBy{}`
- 调用链：`:911 viewModelScope.launch`（Main）→ `:929 appendExploreResults`
- 判定：**真实但范围受限** —— 只在 **Search tab 的 explore 分页**上触发；主页两个 tab 用 `LazyVerticalStaggeredGrid`（`FeedRoot.kt:236`、`HomeRoot.kt:254`），**不走这条路径**。故**不列为主页滑动掉帧的成因**，单列为独立优化项。

### E7 — 滑动掉帧的主因：叠加式自定义绘制 + Coil 加载态无限动画（随新进视口 item 数线性增长）
**基线版本**：CMP `1.10.3`、material3 `1.11.0-alpha03`、coil3 `3.3.0`（`gradle/libs.versions.toml:13,39,40,45,147`）

**(a) Coil 每个 item 一个状态订阅 + 加载态永久动画**
- `core/.../components/GitHubStoreImage.kt:52-53`：`rememberAsyncImagePainter(model)` 之后又 `painter.state.collectAsState()`，`:56-83` 分支渲染
- 经 `javap -p` 在本地 coil3 3.3.0 aar 核实：`AsyncImagePainter$State$Loading/Success/Empty` **都实现 `equals`/`hashCode`** → 状态变更是真实的、可数的；每个新进视口的 item 至少 `Empty→Loading→Success` 2 次真实变更 → **2+ 次重组**
- `GitHubStoreImage.kt:78` Loading 分支是 `CircularWavyProgressIndicator()` —— **无限波纹动画**，每个处于加载态的 item 各跑一个

**(b) 每张卡片 3 个额外 DrawNode + 全屏底纹**
- `KomiSurface.kt:178` `hardShadow`；`:189` `screentoneCorner`（经 `InkModifiers.kt:118-153` 生成 ≤120×90dp 位图，每帧 `drawImage`）
- `KomiRepoCard.kt:342` `halftoneOverlay` → `InkModifiers.kt:157-169` 每帧 `drawRect(brush, BlendMode.Multiply)`（**乘算混合图层**）
- `KomiScaffold.kt:79-83` 全屏 `gridPaper(...)` → `GridPaper.kt:17-29` 在 `drawBehind` 里循环 drawLine；`:85-91` 全屏 `screentoneFill`
- 默认开启：`MangaPersonality.kt:50` `screentone = true`；`MangaColors.kt:31-32` `screentoneOpacity=0.16f, gridOpacity=0.05f`
- `KomiChip.kt:165` 每个 chip 一个 `hardShadow`；非 compact 卡片每个 platform 一个 chip（`KomiRepoCard.kt:198-222` `FlowRow`）

**(c) 8 处 `Modifier.animateItem()`** 给每个可见 item 挂 placement/appearance 动画节点：
`FeedRoot.kt:298`、`HomeRoot.kt:293`、`SearchRoot.kt:623`、`FavouritesRoot.kt:159`、`StarredReposRoot.kt:202`、`RecentlyViewedRoot.kt:135`、`DeveloperProfileRoot.kt:219`、`Header.kt:133,143`

**(d) 每次 item 组合新建 Ui 模型（破坏 skip）**
- `HomeRoot.kt:286` `card.toDiscoveryUi()`、`CategoryListRoot.kt:147` 同——`HomeRepoCardMapper.kt:8-17` 每次 new `DiscoveryRepositoryUi`
- 对比 `FeedRoot.kt:284`、`SearchRoot.kt:588` 直接传既有对象 ✅
- `DiscoveryRepositoryUi.kt:3` / `GithubRepoSummaryUi.kt:7` 是 `data class` 全 `val`，**但无 `@Immutable`**

### E8 — 强反证：主榜单**全部**有稳定 key，且无「组合期读滚动状态」
- key 齐全：`FeedRoot.kt:282`、`HomeRoot.kt:283`、`SearchRoot.kt:586`、`CategoryListRoot.kt:144`、`FavouritesRoot.kt:146`、`StarredReposRoot.kt:185`、`RecentlyViewedRoot.kt:122`、`DeveloperProfileRoot.kt:209`、`AppsRoot.kt:405/433/459`
- `scrollState.value` 在 feature 下 **0 命中**；`listState.layoutInfo` 全在 `derivedStateOf`/`LaunchedEffect`/`SideEffect`/`snapshotFlow` 里（`FeedRoot.kt:120-126`、`HomeRoot.kt:118-124`、`SearchRoot.kt:246-272`、`AppsRoot.kt:506-508`）
- `InkPress.kt:30-36` 的 `Modifier.offset` 是**正确的 deferred lambda**（源码 `:16-18` 注释明确写了这是为避免逐帧重组）
- 未用 `SubcomposeAsyncImage`（0 命中）；头像**无** crossfade；图片**有**尺寸约束（`GitHubStoreImage.kt:42,49`）；`Modifier.blur` **0 命中**；Android 滚动条只是 `Box`（`ScrollbarContainer.android.kt:17-19`）
- 列表**都是** `LazyVerticalStaggeredGrid`（`FeedRoot.kt:236`、`HomeRoot.kt:254`），无 `LazyColumn` 套 `Column`；无 `HorizontalPager`/`VerticalPager`（0 命中）

### E9 — 【已结案】Room 确实把查询派发到 IO（原 C1 矛盾消解）
**方法**：跑 `./gradlew :core:data:kspKotlinJvm` 产码（BUILD SUCCESSFUL，10 个 `*Dao_Impl.kt`），再 `javap -c` 反编译 `room-runtime-jvm-2.8.4.jar`。

- 生成码：所有挂起方法都走 `androidx.room.util.performSuspending(__db, …)`（`InstalledAppDao_Impl.kt:8` import，`:524/1200/1533/2199/…` 共 20+ 处调用点）
- `javap -p -c androidx/room/util/DBUtil__DBUtil_jvmNativeKt.class`：
  - `performSuspending(RoomDatabase, boolean, boolean, Function1, Continuation)`
  - 偏移 **143**: `invokestatic DBUtil.getCoroutineContext:(Landroidx/room/RoomDatabase;Z…)`
  - 偏移 **246**: `invokestatic kotlinx/coroutines/BuildersKt.withContext:(Lkotlin/coroutines/CoroutineContext;…)`
- 仓库侧另有 `.setQueryCoroutineContext(Dispatchers.IO)`（`initDatabase.kt:32` android / `:21` jvm）

⇒ **结论：Room 的挂起查询在 `withContext(db.getCoroutineContext())` 上执行，实际即 `Dispatchers.IO`。E3 的排除成立，C1 关闭。** 也因此：`SearchViewModel.kt:960-963` 那三次全表读的 **SQL 不在主线程**（成本在 `.first()` 后的 `groupBy`/`associateBy` 与状态合并）。

---

## 2. 矛盾 / 待解

| # | 矛盾点 | 各方证据 | 处置 |
|---|---|---|---|
| ~~C1~~ | ~~Room 是否真把查询派发到 IO~~ | — | ✅ **已结案**（见 E9）：`performSuspending` 经 `javap` 确证调用 `withContext(db.getCoroutineContext())`，配合仓库 `.setQueryCoroutineContext(Dispatchers.IO)` → 派发成立。E3 的排除不动摇 |
| C2 | `AppsViewModel` 的更新检查在 Main 协程里编排逐 app HTTP（`AppsViewModel.kt:279-297` → `InstalledAppsRepositoryImpl.kt:459-480` 全程无 `withContext`） | 网络本身在 Ktor engine 的 IO dispatcher（已证）；但**编排循环 + 多次 DAO 调用在 Main 协程** | 记为「待评估」：不阻塞主线程 SQL，但发生在**应用启动**而非 tab 切换，故非 P1/P2 主因 |
| C3 | 自定义绘制层是否**每帧重跑**绘制块（E7b 的严重度取决于此） | `drawBehind` 的记法若未被 invalidate 只是**回放录制指令**；若在 `onDraw` 里 new `Brush`（`SpeedLineWash.kt:17-33` 每次 56 次 drawLine 且 new `linearGradient`）则成本真实 | **未决**。需真机 Layout Inspector / Perfetto 或 A/B 关开关对比 |

---

## 3. 缺口（待其余子调查回填）

- **G1**：`HomeRoot` / `FeedRoot` 的 `LazyVerticalStaggeredGrid` 逐帧代价 —— 是否有缺失 `key`、不稳定参数、组合期排序/过滤、Coil 加载未约束尺寸。**这是 P2 的主战场**，由「Scroll frame rate jank」子调查覆盖中。
- **G2**：`AppNavigation.kt` 顶层 `navController.currentBackStackEntryAsState()`（:112、:146）引起的重组范围是否波及 NavHost 内容 —— 由「Tab switch navigation path」子调查覆盖中。
- **G3**：状态类稳定性（`@Immutable`/`@Stable`）与整屏单一大 State 的重组粒度 —— 由「Recomposition and stability」子调查覆盖中。
- **G4**：`SharedTransitionLayout`（`AppNavigation.kt:155`）包裹整个 NavHost 的固有开销。

---

## 4. 待验证的预测（有设备时用读数落定）

| 预测 | 验证命令 |
|---|---|
| P1 的耗时与 280ms 动画强相关，缩短转场应显著改善「跟手」感 | 对比改前/改后 `adb shell am start -W` 或录屏逐帧 |
| P2 的尖刺是**主线程超预算帧**，而非 GPU/渲染管线 | `adb shell dumpsys gfxinfo <pkg> framestats`，看 janky frame 的 Draw/Prepare 阶段分布 |
| Top Charts 首帧空态只闪 1–2 帧 | 录屏逐帧（60fps 下 1 帧 ≈ 16.7ms） |
