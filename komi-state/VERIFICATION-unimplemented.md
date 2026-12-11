# 未做项核实文档（升级无关部分）

> 用途：后续回溯"哪些还没做、卡在哪、证据在哪"。
> 核实方式：全仓源码检索（排除 `build/`）+ 构建产物 + 设备 APK 逆向。
> 核实时间：2026-10-20。仓库：`<worktrees-root>/komi-fix-1040`（分支 `fix/starred-media-type-and-parse`）。
> 范围约定：**只含不依赖 AGP9/依赖升级的项**；需升级的项列在文末"推迟"。

---

## 0. 本次已落地（未提交）

| 项 | 位置 | 状态 |
|---|---|---|
| `FlowRow` → `Row`（平台标签不用流式容器）| `core/presentation/.../cards/KomiRepoCard.kt` | ✅ 已改，编译 + spotless + detekt + assembleDebug 通过 |
| 卡片根 `semantics(mergeDescendants = true)` | 同上 | ✅ 已改，同上 |

工作区状态：`M KomiRepoCard.kt`（20 insertions, 5 deletions），**尚未 commit**。

---

## A. 平台能力

### A1 帧率协商（`setRequestedFrameRate` / `Window.setFrameRate`）
- **现状**：❌ 完全没有
- **证据**：全仓检索 `setFrameRate|setRequestedFrameRate|preferredDisplayModeId|frameRate` → **0 处**
- **已有可复用代码**：无
- **要做**：新建 `DeviceTier` → `MainActivity` 里按档位请求 120/96/60；`FRAME_RATE_COMPATIBILITY_FIXED_SOURCE`
- **参照**：AppShare（`info.muge.appshare`）dex 中含 `setFrameRate` + `setRequestedFrameRate`
- **验证**：`framestats` 对比请求 120 与 96 时的坏帧率

### A2 设备分档
- **现状**：❌ 完全没有
- **证据**：`isLowRamDevice|SOC_MODEL|totalMem|DeviceTier|deviceTier|lowRam` → **0 处**
- **已有可复用代码**：无（`AndroidAggressiveOemDetector` 只做 OEM 识别，不涉及性能分档）
- **要做**：`ActivityManager.isLowRamDevice` + `Build.SOC_MODEL` + `MemoryInfo.totalMem` → 三档
- **参照**：AppShare dex 含 `isLowRamDevice`

### A3 预测返回
- **现状**：❌ 未启用
- **证据**：源 manifest 无 `enableOnBackInvokedCallback`；全仓无 `PredictiveBack|OnBackInvoked`
- **要做**：manifest 加 `android:enableOnBackInvokedCallback="true"`（+ 如需自定义转场再接 `PredictiveBackHandler`）
- **参照**：AppShare manifest `enableOnBackInvokedCallback=true`

### A4 manifest 对齐
- **现状**：⚠️ 部分
- **已设**：`android:usesCleartextTraffic="false"`（`AndroidManifest.xml:60`）
- **未设**：`largeHeap`、`extractNativeLibs`
- **参照**：AppShare 两者都设（`largeHeap=true`、`extractNativeLibs=false`）
- **注意**：`largeHeap` 对内存压力有帮助、对帧率无直接作用；`extractNativeLibs=false` 属现代默认，收益有限

### A5 热状态 / 省电自适应
- **现状**：❌ 没有
- **证据**：`PowerManager` 仅出现在 `core/data/src/androidMain/.../AndroidAggressiveOemDetector.kt:22`（用于 OEM 省电策略识别，与帧率无关）；无 `getThermalStatus|getThermalHeadroom|isPowerSaveMode`
- **要做**：`getThermalHeadroom` + `isPowerSaveMode` → 下调帧率或关闭装饰动画

### A6 持续性能模式
- **现状**：❌
- **证据**：`setSustainedPerformanceMode` → 0 处

---

## B. 固定成本（实测 2.99ms/帧）

### B1 去除 `BoxWithConstraints`（SubcomposeLayout）
- **现状**：❌ 仍在（2 处）
- **证据**：
  - `composeApp/src/commonMain/.../navigation/AppNavigation.kt:108`
  - `core/presentation/src/commonMain/.../adaptive/AdaptiveListDetail.kt:91`（`:98` 有 `return@BoxWithConstraints`）
- **⚠️ 反向证据**：此前实测移除后 `measureAndLayout` 每帧从 0.155 → 0.538（3.5×），属"搬移类"改动
- **要做**：改读 `LocalWindowInfo.currentWindowSize`；**必须先做前后对比**，否则不动

### B2 语义按需（减少每帧重建）
- **现状**：⚠️ 部分
- **已做**：卡片根 `mergeDescendants`（本次）；`StatusDotCluster` 用 `contentDescription = ""` 清装饰
- **未做**：每帧语义失效源未审计
- **证据范围**：全仓 `semantics { ... }` 21 处；`stateDescription` 2 处，均是展开/折叠态（`AppsSectionHeader.kt:86`、`ApkInspectSheet.kt:379`），**不是每帧变化**
- **实测**：0 节点帧仍有 0.354ms 语义遍历（`getAllUncoveredSemanticsNodesToIntObjectMap`）
- **要做**：确认无滚动驱动语义；必要时对列表容器用 `clearAndSetSemantics` 收口

### B3 动画相位跳过（`graphicsLayer{}` / `drawWithContent{}` 里读动画值）
- **现状**：❌ 未采用
- **证据**：`animateFloatAsState|animateDpAsState|animateColorAsState|Animatable(` 全仓 **51 处**，读取位置都在组合里
  - 例：`KomiButton.kt:170,172`、`KomiIconButton.kt:123,125`、`KomiFab.kt:92`、`KomiChip.kt:155`、`KomiBadge.kt:84`
- **已有可复用代码**：`MotionLevel.OFF` 门控已存在（`KomiBadge.kt:83`、`KomiSheet.kt:218`、`KomiToast.kt:108`）+ `ReducedMotionProvider.android.kt:9`
- **参照**：AppMarket 的 `AnimatedRectModifier.kt`（`layout{}` 内读值）、`DampedDragAnimation.kt`（裸 Float getter）
- **要做**：把这些动画的读取迁到 `graphicsLayer{}`/`drawWithContent{}`，值改为 `Animatable.value` 直接读

### B4 列表项 `graphicsLayer`（让卡片内容不逐帧重录）
- **现状**：❌ 列表项没有
- **证据**：`graphicsLayer` 16 处，但分布在 `KomiBadge:96,167`、`KomiSheet:242`、`KomiToast:286,325`、`AppsSectionHeader:134` —— **列表项/卡片根均无**
- **实测**：0 节点帧绘制录制仍 0.317ms（`AndroidOwner:draw`）+ 0.241ms（`Record View#draw()`）
- **要做**：`KomiRepoCard` 根加空 `graphicsLayer {}`，用 trace 验证 `AndroidOwner:draw` 是否下降；成立再推广

---

## C. 进入成本（每卡约 16 文本节点 / 27 个绘制 op）

### C1 文本节点合并（9 → 5）
- **现状**：❌ 未做
- **证据**：`KomiRepoCard.kt` 内 `KomiText/Text` 调用 **14 处**、`Stat(` **4 处**；实际渲染约 **9 个文本节点**
  - 三个统计：`Stat(` 于 `KomiRepoCard.kt:246/251/258` 附近
  - `@owner`（`:136`）与语言（`:148`）分列两个文本
- **要做**：统计行 3→1、`@owner`+语言 2→1
- **算术收益**：−4 节点/卡 × 0.30ms/节点 ≈ **−1.2ms/卡**

### C2 去掉多余层（`rotate` / elevation 阴影）
- **现状**：❌ 仍在
- **证据**：
  - `KomiSurface.kt:149` `Modifier.rotate(tilt)`（Manga 卡倾斜 ±0.4°）→ 每卡一层
  - `KomiSurface.kt:263` `shadowElevation`（Classic 分支，Card=1.dp）→ 每卡离屏+模糊
  - `KomiChip.kt:160` chip 也会 `Modifier.rotate`（倾斜主题下）
  - `KomiRepoCard.kt:529` `Modifier.rotate(-6f)`（角标）
- **已有可复用代码**：`InkModifiers.kt:49` `Modifier.hardShadow`（纯平移轮廓，无模糊、无额外层）
- **要做**：Classic 阴影改 `hardShadow` 或 `Flat`+边框；Manga 倾斜改为整组一次性变换或不建层

### C3 卡片层级扁平化
- **现状**：❌ 未做
- **证据**：`KomiRepoCard` 结构 `Surface → Column → Row → Column → Row → ...`（`:112` 起）
- **要做**：合并外层 `Column/Row`，`HorizontalDivider` 评估改为相邻节点背景绘制（注意 1dp 对齐风险）

### C4 预取策略 / 缓存窗口
- **现状**：❌ 未配置
- **证据**：`rememberLazyStaggeredGridState()` 均为无参调用，共 8 处：
  - `FeedRoot.kt:88`、`HomeRoot.kt:82`、`CategoryListRoot.kt:75`、`FavouritesRoot.kt:125`、`SearchRoot` 等
- **API 可用性**：本机 `androidx.compose.foundation:foundation-android:1.10.4` 已含 `LazyListPrefetchStrategy`、`PrefetchStrategy`、`LazyLayoutCacheWindow`；`LazyStaggeredGridState` 构造已接受 `PrefetchScheduler`，内部有 `prefetchingEnabled`
- **实测**：预取已在运行（trace 中 `compose:lazy:prefetch:compose` 324 次），但 `prefetch:idle_frame` 仅 6 次
- **要做**：接入自定义 `PrefetchStrategy`/`cacheWindow`（需确认瀑布流可用的重载签名）

### C5 滚动中禁用 `animateItem()`
- **现状**：❌ 9 处全部无条件启用
- **证据**：
  - `FeedRoot.kt:298`、`HomeRoot.kt:293`、`SearchRoot.kt:625`、`FavouritesRoot.kt:159`
  - `StarredReposRoot.kt:218`、`RecentlyViewedRoot.kt:135`、`DeveloperProfileRoot.kt:219`
  - `details/.../sections/Header.kt:133,142`
- **要做**：`animateItem()` 仅在 `!state.isScrollInProgress` 时挂载

---

## 推迟（需 AGP9 / 依赖升级）

| 项 | 原因 |
|---|---|
| CMP 1.12 / Kotlin 2.4 升级 | 正在推进的升级本身 |
| 自带 baseline profile | 需新增 `androidx.baselineprofile` 插件 + macrobenchmark 依赖 |
| `JankStats` | 需新增 `androidx.metrics:metrics-performance` |
| `RuntimeShader` 液态玻璃 | 无依赖，但属新特性，前排做完再议 |

## 参照物（已核实）

| 参照 | 关键事实 |
|---|---|
| `info.muge.appshare`（AppShare 5.1.5.vip）| Compose；compile/target **37**、min **26**；**自带 baseline profile 14.8KB**；dex 含 `setFrameRate`/`setRequestedFrameRate`/`RuntimeShader`/`RenderEffect`/`PrefetchStrategy`/`cacheWindow`/`isLowRamDevice`/`OnBackInvokedCallback`；manifest `enableOnBackInvokedCallback=true`、`largeHeap=true`、`extractNativeLibs=false`；瀑布流 + `animateItem` |
| `zeroedx/AppMarket` | CMP **1.12.0**、Kotlin **2.4.10**、AGP **9.4.0**；无 baseline profile；主界面 `HorizontalPager`（无无限列表）；动画走 `layout{}`/`drawWithContent{}` 相位跳过 |
| 我们 | Compose foundation **1.10.4**；目前无帧率协商/分档/预测返回；自带 profile 仅 7,942B 且全部来自依赖库 |

---

## 推迟项执行计划（D1–D5）

| ID | 项 | 依赖 | 前置可否现在准备 |
|---|---|---|---|
| D1 | AGP9 + CMP 1.12 + Kotlin 2.4 | 构建逻辑 / 应用模块形态 | 升级本身在推进 |
| D2 | 自带 baseline profile | `androidx.baselineprofile` 插件（版本须与 AGP9 对齐）+ `androidx.benchmark:benchmark-macro-junit4` + `com.android.test` 模块 | ✅ 可先写用户旅程与 macrobenchmark 测试清单 |
| D3 | JankStats | `androidx.metrics:metrics-performance` | ✅ 可先定指标口径与落盘方式 |
| D4 | RuntimeShader 液态玻璃 | 无依赖（API 33+ 运行时判断）| 属于产品决定，非技术阻塞 |
| D5 | Coil 3.6 / Ktor 3.6 / Koin 4.2.2 | 各自版本线 | 与 CMP 升级解耦，可并行 |

**接续顺序**：D1 →（D1 强制验收）→ D2 → D3 → D5 → D4。
先 D2 后 D3：baseline profile 是直接收益，JankStats 是观测手段。

### D1 落地后的强制验收（必须复跑同一协议）

| 指标 | 当前基线 | 要求 |
|---|---|---|
| 0 节点帧均值（固定成本）| 2.99ms | ≤ 2.99ms |
| 16+ 节点帧均值（进入成本）| 7.08ms | ≤ 7.08ms |
| p50 帧时长（release 未 trace）| 6.34ms | ≤ 6.34ms |

### D2 技术前提
- 需要 `com.android.test` 模块 + 可 profile 的 release 变体
- 生成 `baseline-prof.txt` 并提交
- 生效验证：`adb shell dumpsys package zed.rainxch.githubstore` 的 dexopt 状态应含 `speed-profile`

---

## 附：屏幕帧率设置（已实现 + 实测结论）

### 实现（与 PiliPlus / Kazumi 同机制）

| 环节 | 实现 | 文件 |
|---|---|---|
| 读设备模式 | `DisplayManager.getDisplay(DEFAULT_DISPLAY).supportedModes` | `core/presentation/.../utils/DisplayModeOption.android.kt` |
| 桌面 | 返回空，入口隐藏 | `.../DisplayModeOption.jvm.kt` |
| 持久化 | KSafe key `display_mode_id`，0 = 自动 | `TweaksRepository(+Impl)` |
| 应用 | `window.attributes.preferredDisplayModeId` | `composeApp/.../utils/DisplayModePreference.kt` |
| 启动应用 | `MainActivity` 内收集 `getDisplayModeId()` | `MainActivity.kt` |
| 入口 | 一行 `SettingsDrillRow`，显示 `1440 × 3200 · 120 Hz` | `AppearanceSectionContent.kt` |
| 列表 | `KomiSheet` 内单选：自动 + 每个 `Display.Mode` | `DisplayModePickerSheet.kt` |

API 版本：`getSupportedModes` / `preferredDisplayModeId` 均 API 23（minSdk 26，无需守卫）。
`Window.getDisplay()` 与 `Window.setFrameRate()` **不在公开 SDK**（javap android-36 验证），故未使用。

### 实测（Xiaomi 23116PN5BC / HyperOS / SD 8 Gen 3）

| 环节 | 结果 |
|---|---|
| 模式列表 | ✅ 读到 5 个：60/120/90/40/30 Hz，均 1440x3200 |
| UI 与持久化 | ✅ 选中后入口行显示 60 Hz，重启后仍显示 |
| 请求送达系统 | ✅ 窗口属性 `preferredDisplayMode=1` |
| **面板实际切换** | ❌ 帧间隔仍 8.33ms（120Hz） |
| **参照 App 同样失效** | ✅ PiliPlus / Kazumi 在同机同样不生效 |

系统侧原因（logcat）：`DisplayModeDirector` 把应用请求转成 `render: (0.0 120.0)` 区间并取上限。
这是厂商显示策略，应用层无法绕过。两个参照 App 界面上"没有生效？重启app试试"的提示即对应此限制。

### 未采用的备选

| 方案 | 原因 |
|---|---|
| `View.setRequestedFrameRate`（API 30） | 同样是提示；用户决定不再追加 |
| `Surface.setFrameRate`（API 30） | 需自持 Surface，普通 Activity 不可用 |
| 绘制层自我跳帧 | 总工作量不减，且破坏 Compose 帧时钟 |

---

## 附：靠机制确定、不再复测的结论

| 结论 | 依据 | 状态 |
|---|---|---|
| 瀑布流每帧重录整屏（6 卡 ≈ 162 op，干净帧 0.31ms、进入帧 1.71ms）| 平板 release trace 实测 + Compose 单 View 模型 | 已确认 |
| **每项 `graphicsLayer` 能让内容不逐帧重录** | Compose 层复用机制；`Modifier.graphicsLayer` 与 `rememberGraphicsLayer` 在我们的 1.10.x 均已存在（已查 jar）| 机制确定，**不再单独实验**，重构落地后直接实施 |
| ① 不依赖任何库升级 | 同上，API 现成 | 已确认 |
| `cacheWindow` / prefetch 属"组合/测量"侧，与 ① 是两件事 | 1.10.4 符号已验证 | 已确认 |
| 升级卡住的只有：baseline profile（插件）、JankStats（依赖）、Coil/Ktor/Koin 版本 | 依赖树实测 | 已确认 |
| 小米机型不采信 `preferredDisplayModeId` | 窗口属性已设 + 帧间隔仍 8.33ms + 参照 App 同样失效 | 已确认 |
| 同机同协议滚动：我们 0.0% 掉帧 / AppShare 2.5%（文本节点 34 vs 13）| 20 次滑动 framestats | 已确认，说明差距不在滚动绘制 |

### 因此当前的执行边界

- **现在可做**：平台/数据层（无 UI、无依赖升级）
- **等 UI 重构**：瀑布流绘制与列表项的所有改动（① 也在其中）
- **等升级**：baseline profile（最大一块）、JankStats、依赖版本

### 已定的产品取舍

- 每帧预算不足时优先"不重录"（①），而不是继续削 UI 元素
- 内容密度（每屏几卡、每卡几个文本）属产品决定，代码层不擅自调整
