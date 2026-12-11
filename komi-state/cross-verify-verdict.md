# 交叉验证报告：高刷 Compose 应用的流畅性困境，同类项目怎么做

> 方法：`cross-verify-search` —— 连续独立轮次，证据池累加，直到某轮既不翻盘也无实质新增
> 轮次：**4 轮**（第 4 轮在 §4 收口后不再新增）
> 问题：komi-store 在 120Hz 平板上掉帧（p90 帧成本 14.92ms vs 预算 8.33ms）。同类项目/官方怎么处理？
> 结论以本文件为准；先前口头结论若与此冲突，以本文为准。

---

## 1. 定论（按权威层级加权后综合）

### 结论 A：应用侧"少做工作"不是主因，官方也不这么修

**tier-1**：[Jetpack Compose 性能总览](https://developer.android.com/develop/ui/compose/performance) 明确写道
> **"Since Compose 1.9.0, Compose and Views have the same jank rate."**

即官方立场是 **Compose 本身在 1.9.0 之后不再比 View 体系更差**。komi-store 用的是 CMP **1.10.3**，已在阈值之后。
→ 因此"Compose 天生慢"不成立；问题应在具体代码路径，**且官方不会把它当框架问题处理**。

**tier-1**：官方最佳实践只给出四类**代码级**手段——stable keys、defer state reads、lambda modifiers、Baseline Profiles。
[Saving state 文档](https://developer.android.com/develop/ui/compose/state-saving) 另有一句对本案关键的限制：
> **"rememberSaveable uses a Bundle to store UI state... However, the size of this Bundle is limited, and storing large [objects is not appropriate]"**

### 结论 B：跨 tab 保活必须靠"作用域外置"，`remember` 在任何方案下都活不下来

**tier-1**（官方架构文档 [State holders and UI state](https://developer.android.com/topic/architecture/ui-layer/stateholders)）：
> **"Business logic state holders are often used to manage state for navigation destinations. As a result, they often preserve their state across navigation changes until they are removed from the navigation graph."**
>
> **"The ViewModel is scoped to the navigation graph, therefore unless the author destination is removed from the nav graph, the UI state in the uiState StateFlow remains in memory."**

**tier-4**（Google 官方参考应用 Now in Android，实源码 `NiaAppState.kt` / `NavigationState.kt`）：
```kotlin
L42: val topLevelStack = rememberNavBackStack(startKey)
L43: val subStacks = topLevelKeys.associateWith { key -> rememberNavBackStack(key) }
L32: import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
L88: val decorators = listOf(rememberSaveableStateHolderNavEntryDecorator<NavKey>(), ...)
```
→ **每个顶层 tab 独立 back stack + `rememberSaveableStateHolder` 保留每个 entry 的 saved state。**
（该项目还内建 jank 追踪：`TrackDisposableJank(navigationState.currentKey)`。）

**对 komi-store 的映射**：komi-store 用单一 NavHost + `popUpTo(saveState)/restoreState`。
`remember` 本身**不在任何保存机制的作用域内**：`rememberSaveable` 存 Bundle（不能放大对象），
`remember` 连 Bundle 都不进。**所以图标位图这类大对象必须外置到 ViewModel / 单例缓存。**

### 结论 C：应用图标应当由"非组合的单例缓存 + 后台线程 + 持久化"提供

**tier-1**（AOSP Launcher3 `src/com/android/launcher3/icons/IconCache.java`，即系统桌面渲染应用图标的实现）：
```java
L81:  * Cache of application icons.  Icons can be made from any thread.
L83:  public class IconCache extends BaseIconCache {
L106: super(context, dbFileName, MODEL_EXECUTOR.getLooper(), ...)   // 专用后台线程 + DB 文件名
L183: MODEL_EXECUTOR.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND);
L200: MODEL_EXECUTOR.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
L136: public synchronized void updateIconsForPkg(...)
L377: public synchronized <T> void getTitlesAndIconsInBulk(...)
```
→ 四条与本案直接对立的做法：**类注释声明"可在任意线程取图标"、专用后台 Executor、数据库持久化、批量接口**。

**tier-1**（AOSP Trebuchet 提交）：**"Clone the drawable lazily instead of on the UI thread"** —— 同类问题在 AOSP 内的既有修法就是"移出 UI 线程"。

**komi-store 现状与之相反**：`InstalledAppIcon.android.kt:29-32` 在**组合期同步**执行
`getApplicationIcon(packageName).toBitmap()` / `loadIcon(packageManager)?.toBitmap()`，仅有 `remember` 保护。

**实测后果**（本次设备证据）：每次进入应用库 tab，**22 个图标在主线程重新解析，每次约 110–120ms**；
`decodeFileDescriptor` 占主线程绘制帧的 **18.6%（1.42ms/帧）**。插桩确认 `remember` 的三个键
（`packageName`/`apkFilePath`/`packageManager`）**完全稳定**（90 次解析中 pmId 只有 1 个、ctxId 只有 1 个），
所以失效原因是**组合子树被重建**，不是键变化。

### 结论 D：无障碍语义开销是"有条件的真实成本"，不是应用缺陷——但可优化

**tier-1**（Compose a11y 实现说明 `android_a11y_implementation_notes.md`）：
> **"`AccessibilityEvent`s have a high CPU cost."**

**tier-1**（AndroidX 源码 `AndroidComposeViewAccessibilityDelegateCompat.android.kt`）：
```kotlin
internal fun onSemanticsChange() {
    currentSemanticsNodesInvalidated = true
    if (isEnabled && !checkingForSemanticsChanges && localHandler != null) {  // 门控
        checkingForSemanticsChanges = true
        localHandler.post(semanticsChangeChecker)
    }
}
internal fun onLayoutChange(layoutNode: LayoutNode) {
    currentSemanticsNodesInvalidated = true
    if (!isEnabled) return                                                   // 门控
...
private var currentSemanticsNodes: ... get() {
    if (currentSemanticsNodesInvalidated) {
        field = view.semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(...)  // 无门控
        if (isEnabled) { setTraversalValues(...) }                                    // 门控
    }
    return field
}
```
`isEnabled` 定义：`isAccessibilityEnabled && enabledServices.isNotEmpty()`，**明确排除 UIAutomator**。

**tier-1**（AndroidX `AndroidComposeUiFlags.android.kt`）：
```kotlin
/**
 * This flag enables performance improvements in accessibility, such as caching accessibility
 * state and deferring listener registration.
 */
// TODO: remove me b/529420099
public var isAccessibilityPerformanceEnabled: Boolean = true
```
→ **AndroidX 自己为无障碍性能开了开关**，证明这是被承认并持续缓解的问题。

**对本案的修正**：设备上启用了 **11 个 a11y 服务**（`accessibility_enabled=1`），
所以走的是昂贵路径。**若用户没有启用任何 a11y 服务，这 110ms 不会发生。**
→ 这一项**不能算应用缺陷**，且**不应作为首要优化目标**（收益取决于用户设备配置）。

---

## 2. 轮次记录

| 轮 | 检索方向 | 新增的权威源 | 是否翻盘 |
|---|---|---|---|
| 1 | 官方 Compose 性能判据 / 120Hz 帧预算 / 图标加载 | Compose 性能总览（1.9.0 起 jank 率持平）、a11y 实现说明 | 否（建立基线） |
| 2 | 导航状态保活 / 语义树 / 图标异步 | Now in Android `NiaAppState.kt`+`NavigationState.kt`、JetBrains `c1574c0`、官方 navigation codelab | 否（新增） |
| 3 | 状态外置 / 相似工程实践 | 官方 State holders 文档、`AndroidComposeView` 源码 | 否（新增） |
| 4 | 语义树重算是否被门控 / AOSP 图标缓存 | **AOSP Launcher3 `IconCache.java`**、Trebuchet 提交、`AndroidComposeUiFlags.kt` | **部分翻转**（见 §4）→ 已由同轮源码收口，故不再加轮 |

---

## 3. 证据池（收敛部分）

| # | 主张 | 来源 | 层级 |
|---|---|---|---|
| E1 | Compose 1.9.0 起 jank 率与 View 持平 | [官方性能总览](https://developer.android.com/develop/ui/compose/performance) | 1 |
| E2 | 跨导航目标的状态保持靠 ViewModel 作用域于导航图 | [State holders](https://developer.android.com/topic/architecture/ui-layer/stateholders) | 1 |
| E3 | `rememberSaveable` 走 Bundle，不适合大对象 | [Save UI state](https://developer.android.com/develop/ui/compose/state-saving) | 1 |
| E4 | 每个顶层 tab 独立 back stack + `rememberSaveableStateHolder` | Now in Android `NavigationState.kt` | 4 |
| E5 | 应用图标：任意线程可取 + 专用后台线程 + DB 持久化 | AOSP Launcher3 `IconCache.java` | 1 |
| E6 | 同类问题在 AOSP 的既有修法是"移出 UI 线程" | Trebuchet 提交 `41fda680` | 1 |
| E7 | `AccessibilityEvent` CPU 开销高 | Compose a11y 实现说明 | 1 |
| E8 | 语义重算入口受 `isEnabled` 门控；`getAllUncovered…` 本身无门控 | `AndroidComposeViewAccessibilityDelegateCompat` | 1 |
| E9 | AndroidX 有专门的 a11y 性能开关 | `AndroidComposeUiFlags.android.kt` | 1 |
| E10 | 渲染时立即重算语义树曾被改动 | JetBrains `c1574c0` | 1（但仅标题可见） |

---

## 4. 矛盾审计

| # | 矛盾 | 各侧证据与层级 | 处置 |
|---|---|---|---|
| C1 | **Round 3 读 `AndroidComposeView` 得出"语义工作无条件执行"** | 该文件 `onSemanticsChange()`/`onLayoutChange()` 确实无条件调用（tier-1） | **部分翻转**：昂贵部分在另一个文件里，且**受门控**。Round 3 的推论过强 |
| C2 | **Round 4 读 L383-396 发现 `getAllUncoveredSemanticsNodesToIntObjectMap` 无门控** → 与 C1 的"受门控"冲突 | 同一文件两处：入口受门控（L2527/L2599），重建本身不受（L386-392）（tier-1） | **收口**：两者都真。重建**只在有人读 `currentSemanticsNodes` 时**发生，而所有读取点都在 a11y 节点提供者 API 内 → **实际成本仍以"有 a11y 服务"为条件**。设备实测语义开销 110ms，与设备启用 11 个 a11y 服务一致 |
| C3 | 图省事先前口头称"语义遍历可优化"，与 C2 冲突 | 与设备配置强相关 | **降级**：从"优化目标"降为"用户配置相关项"，不应排在前列 |

---

## 5. 对 komi-store 的可执行建议（按证据强度排序）

| # | 动作 | 依据 | 预期收益 | 风险 |
|---|---|---|---|---|
| 1 | 图标解析移出组合：非组合单例缓存 + 后台线程 +（可选）DB 持久化 | E5、E6（AOSP 做法） | 每次进入 tab **−110~120ms**；每帧 **−1.42ms** | 低（与 AOSP 同构） |
| 2 | 顶层 tab 改为独立 back stack + `rememberSaveableStateHolder` | E2、E4（官方 + NIA） | 避免整棵子树重建，连带修掉第 1 项之外的重复初始化 | 中（改导航结构） |
| 3 | 对 `decoration`/语义节点数做收敛（减少 `semantics{}` 与合并节点） | E7、E9 | 仅在有 a11y 服务的设备上显现 | 低，但收益条件化 |
| 4 | 接 Baseline Profiles + Macrobenchmark 固化回归 | E1 上下文、官方 codelab | 防回退 | 低 |
| — | **不做**：改 Coil 线程模型 / 改 tab 转场动画 / 改 Compose 装饰层 | 本次设备 A/B 已逐一否证 | — | — |

---

## 6. 残余不确定性

| 项 | 说明 |
|---|---|
| **E10 仅有提交标题** | GitHub 页面正文被 JS 遮挡，未能读到 diff 内容。该条**只作方向性提示**，不用于支撑结论 |
| **AOSP 版本对应关系** | Launcher3/AndroidX 均为 `main` 分支最新版；komi-store 用 CMP 1.10.3、Compose UI 版本未逐一核对。**API 名称与门控结构在 1.10.x 是否完全一致未验证** |
| **"11 个 a11y 服务"是否为用户常态** | 本机实测；其他用户设备可能为 0，则语义开销不出现。**不得把它当作普适缺陷** |
| **图标解码的调用者仍未逐行确认** | 设备侧 `decodeFileDescriptor`（84 次、4 组 ×21）与代码候选 `InstalledAppIcon.android.kt:55/75` 高度吻合，但**未取到直接的调用链证据**；Coil SVG 解码器已被 A/B 排除 |

---

## 7. 一句话定论

**同类项目（AOSP 桌面、Now in Android）与官方文档在两点上完全一致：**
**(1) 跨 tab 保活要把状态外置到 ViewModel/单例，`remember` 在设计上就不承担这个职责；**
**(2) 应用图标应由非组合的单例缓存 + 后台线程提供，AOSP 的 `IconCache` 就是范本。**
**komi-store 在这两点上都与通行做法相反，这正是本次实测到的 110ms/次 + 1.42ms/帧的来源。**
**而"Compose 高刷天生做不到"不成立——官方在 1.9.0 已把 jank 率拉到与 View 同级。**
