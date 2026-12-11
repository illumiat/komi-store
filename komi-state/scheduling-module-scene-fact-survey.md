# Komi Store 全仓模块具体场景、网络客户端与 JS 动态源客观事实调研底账

> **调研工单**：`SCHED-ALL-MODULES-FACT-SURVEY@v1`  
> **调研日期**：2026-12-10（Asia/Shanghai）  
> **调研基线（100% 只读，未改动任何源码/构建配置）**：
> - 主代码工作树：`<workspace-root>/worktrees\komi-sched-gk-update-tasks`（分支 `feat/sched-gk-update-tasks`，HEAD `9d2f6437bd4f5996a2883e96dc68da703711381d`）
> - JS 动态源探索树：`<workspace-root>/worktrees\komi-js-spike`（detached HEAD `19eb74474` 及未提交 Stage 0 探索代码）
> - JS 与资源目录契约文档：`<workspace-root>/komi-state\` 下 7 份既有文档（`js-handoff-contract.md`、`js-source-contract.md`、`js-source-scripts.md`、`js-kotlin-container.md`、`js-container-script-split.md`、`stage0-feasibility.md`、`2026-12-01-resource-catalog-schema-v1.md`）
>
> **文档性质声明**：本文为 **100% 客观源码与既有文档事实底账**，不含任何主观判断、设计裁决、改造排序、注册范围预设或实施提议。所有事实条目均标注源码/文档相对路径、精确行号范围与符号名，供后续逐模块逐场景讨论注册与注销边界时直接查证。

---

## 目录导航

- [第零部分：全仓全局横断事实索引](#第零部分全仓全局横断事实索引)
  - [0.1 全仓 `UpdateTasks` 当前接入点总清单](#01-全仓-updatetasks-当前接入点总清单)
  - [0.2 全仓脱离调用方/页面生命周期的独立与常驻作用域清册](#02-全仓脱离调用方页面生命周期的独立与常驻作用域清册)
  - [0.3 全仓模块 × 场景生命周期与注册/注销现状横断矩阵（应用外壳 + 14 个 `feature/` 模块）](#03-全仓模块--场景生命周期与注册注销现状横断矩阵应用外壳--14-个-feature-模块)
  - [0.4 全仓 13 类底层网络客户端生命周期、代理响应与目标域总览](#04-全仓-13-类底层网络客户端生命周期代理响应与目标域总览)
- [第一部分：应用外壳、导航分栏与全部 14 个 `feature/` 模块逐页场景事实](#第一部分应用外壳导航分栏与全部-14-个-feature-模块逐页场景事实)
- [第二部分：`core/data` 与 `core/presentation` 非页面后台、下载、缓存与图片入口事实](#第二部分coredata-与-corepresentation-非页面后台下载缓存与图片入口事实)
- [第三部分：全仓 13 类底层网络客户端（Network Clients）客观维度底账](#第三部分全仓-13-类底层网络客户端network-clients客观维度底账)
- [第四部分：JS 动态源现有探索代码、契约文档草案与未决空白客观事实](#第四部分js-动态源现有探索代码契约文档草案与未决空白客观事实)

---

## 第零部分：全仓全局横断事实索引

### 0.1 全仓 `UpdateTasks` 当前接入点总清单

经全仓生产源码检索（`UpdateTasks`、`checkAllForUpdates`、`checkForUpdates(`、`checkForUpdatesResult(`），截至 HEAD `9d2f6437bd4f5996a2883e96dc68da703711381d`，全仓接入 `UpdateTasks` 的全部入口如下（其余全部 11 个 `feature/` 模块及所有非更新检查网络路径均未接入 `UpdateTasks` / `DefaultNetworkGateway`）：

| 接入形态 | 所属模块 | 精确源码位置与符号 | 触发路径与实际参数 |
| :--- | :--- | :--- | :--- |
| **直接注入 `UpdateTasks`** | `feature/apps` | `feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/AppsViewModel.kt:88,328,337-388 (checkAllForUpdates, refresh)` | 自动检查传 `NormalProgress, userInitiated = false`；手动点击检查/下拉刷新传 `ForegroundNeeded, userInitiated = true` |
| **直接注入 `UpdateTasks`** | `core/data`（Android 后台 Worker） | `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/UpdateCheckWorker.kt:41,48,62 (doWork, runCheck)` | 在 `withContext(BackgroundRequest())` 下调用 `updateTasks.checkAll(...)` |
| **经 `InstalledAppsRepositoryImpl` 间接接入** | `composeApp`（应用外壳） | `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/MainViewModel.kt:169 (init)` -> `InstalledAppsRepositoryImpl.kt:157-158 (checkAllForUpdates)` | 冷启动本地同步完成后以 `TaskDemand.NormalProgress, userInitiated = false` 调用 `updateTasks.checkAll` |
| **经 `InstalledAppsRepositoryImpl` 间接接入** | `core/data`（系统广播） | `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/PackageEventReceiver.kt:285,351` -> `InstalledAppsRepositoryImpl.kt:112-121 (checkForUpdates)` | 在 `BackgroundRequest` 上下文中以 `NormalProgress, userInitiated = false` 调用 `updateTasks.checkWindow` |
| **经 `InstalledAppsRepositoryImpl` 间接接入** | `feature/apps`（单应用设置） | `feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/AppsViewModel.kt:886,920,934` -> `InstalledAppsRepositoryImpl.kt:112-121` | 单应用切换 Pre-releases / 跳过版本 / 取消跳过时触发单包 `checkWindow`（前景上下文为 `ForegroundNeeded`） |
| **经 `InstalledAppsRepositoryImpl` 间接接入** | `feature/details`（仅 Beta 开关） | `feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/DetailsViewModel.kt:862 (toggleIncludeBetas)` -> `InstalledAppsRepositoryImpl.kt:112-121` | 仅切换 `IncludeBetas` 一处走 `checkWindow(ForegroundNeeded)`；详情页主加载与手动 `refresh()` 均未接入 `UpdateTasks` |
| **经 `InstalledAppsRepositoryImpl` 间接接入** | `feature/tweaks`（仅取消跳过） | `feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/skipped/SkippedUpdatesViewModel.kt:63 (unskip)` -> `InstalledAppsRepositoryImpl.kt:112-121` | 仅已跳过更新子页的 `OnUnskip` 一处走 `checkWindow`；`tweaks` 其余页面与代理/镜像/Token 探测均未接入 |
| **仓库内部偏好变更自调** | `core/data` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/InstalledAppsRepositoryImpl.kt:349,375,395,429` | 仓库内部更新正则过滤/固定资产等字段后自动调用 `checkForUpdates(packageName)` |

### 0.2 全仓脱离调用方/页面生命周期的独立与常驻作用域清册

全仓生产源码**不存在** `GlobalScope` 调用，但存在以下 **15 处独立创建的 `CoroutineScope(SupervisorJob() + ...)`**、**4 处窗口/宿主级常驻 `ViewModel` 与收集器**，以及 **1 条无限循环守护线程**：

| 序号 | 类别 | 精确位置与符号 | 生命周期与关闭/取消现状 | 承载的真实任务 |
| :--- | :--- | :--- | :--- | :--- |
| 1 | Koin 全局 `appScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:94-98` | `CoroutineScope(Dispatchers.IO + SupervisorJob())`，进程存活期常驻，无取消方法 | 注入 `DefaultDownloadOrchestrator`、`CacheManager`、`UpdateTasksImpl`、`ProxyManager`、`MirrorRepositoryImpl`、`GitHubAuthApi`、`AuthenticationViewModel`、`AppsViewModel`、`DetailsViewModel`、`DownloadNotificationObserver`、`SilentInstallerDispatcher`、`DownloadCancelReceiver`、`MainActivity.onRestart` |
| 2 | Android Application 私有 `appScope` | `androidApp/src/main/kotlin/zed/rainxch/githubstore/app/GithubStoreApp.kt:43` | 与序号 1 为**两套独立实例**；`SupervisorJob() + Dispatchers.IO`，无取消调用 | `GithubStoreApp.onCreate` 内 7 项启动协程（含外部扫描排期、`BackgroundRequest` 签名种子网络同步、WorkManager 排期、自注册、代理 bootstrap） |
| 3 | `PackageEventReceiver` 私有 `scope` | `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/PackageEventReceiver.kt:54,82` | `SupervisorJob() + Dispatchers.IO`，无取消调用 | 系统包安装/覆盖/卸载广播 `goAsync()` 协程及 `explicitAppScope`/Koin 不可用时的回退 Scope |
| 4 | `GitHubClientProvider` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/GitHubClientProvider.kt:28,64` | `SupervisorJob() + Dispatchers.Default`；定义 `close()` 但全仓零调用方 | 持续订阅 `ProxyManager.configFlow(DISCOVERY)` 并在变更时重建/关闭主 GitHub `HttpClient` |
| 5 | `BackendApiClient` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/BackendApiClient.kt:55,95-98` | `SupervisorJob() + Dispatchers.Default`；定义 `close()` 但全仓零调用方 | 持续订阅 `ProxyManager.configFlow(DISCOVERY)` 并在变更时先关闭旧 `httpClient` 再重建 |
| 6 | `ForgejoClientRegistry` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ForgejoClientRegistry.kt:21,46-52` | `SupervisorJob() + Dispatchers.Default`；定义 `suspend fun close()` 但全仓零调用方 | 持续订阅 `ProxyManager.configFlow(DISCOVERY)` 并在变更时清空 map 并关闭全部缓存 Forgejo 客户端 |
| 7 | `TranslationClientProvider` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/TranslationClientProvider.kt:20,43-46` | `SupervisorJob() + Dispatchers.Default`；定义 `close()` 但全仓零调用方 | 持续订阅 `ProxyManager.configFlow(TRANSLATION)` 并在变更时重建/关闭翻译 `HttpClient` |
| 8 | 4 处 DataStore->KSafe 迁移/预加载私有 Scope | `AnnouncementsCacheStoreImpl.kt:30`、`ProxyRepositoryImpl.kt:38`、`TweaksRepositoryImpl.kt:46`、`DefaultTokenStore.kt:39`、`HostTokenRepositoryImpl.kt:38`（共 5 类） | 各自私建 `CoroutineScope(SupervisorJob() + Dispatchers.Default)`，无关闭/取消方法 | 构造时异步执行旧 DataStore 到 KSafe 迁移或加密 Token 预加载 |
| 9 | DB 启动私有 Scope | `core/data/src/androidMain/.../db/initDatabase.kt:24`、`jvmMain/.../db/initDatabase.kt:25` | `SupervisorJob() + Dispatchers.IO`，无取消调用 | 数据库引导与兼容备份协程 |
| 10 | `DiagnosticRecorder` 默认 Scope | `core/domain/src/commonMain/kotlin/zed/rainxch/core/domain/diagnostics/DiagnosticRecorder.kt:32` | `SupervisorJob() + Dispatchers.Default`，无关闭方法 | 诊断事件异步落盘/分发 |
| 11 | `CheckAllRunner.RunState` 子树 Scope | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/CheckAllRunner.kt:194-195,212-219` | 挂在父 `Job` 下的受控 `SupervisorJob(parentJob)` | `closeAndDetach()` 显式对子单包窗口调 `detachWait()` 并停止聚合协程 |
| 12 | `AuthenticationViewModel` 永久收集器 | `feature/auth/presentation/.../AuthenticationViewModel.kt:43,67-81,711-715` | 经 `ViewModelsModule.kt:46` 注入全局 `appScope`，未保存 `Job`，`onCleared()` 不取消 | `state.onStart` 在全局 `appScope` 上永久 `collect` `accessTokenFlow`；每次关闭认证页后原收集协程及已销毁 VM 引用持续留在全局 `appScope` |
| 13 | 4 个根级窗口常驻 ViewModel | `composeApp/.../Main.kt:50-51`（`MainViewModel`, `WhatsNewViewModel`）、`AppNavigation.kt:101-106`（`AppsViewModel`, `WhatsNewViewModel`, `AnnouncementsViewModel`） | 绑定根 Activity / Desktop Window 的 `ViewModelStoreOwner`，不随任何子页出栈或 Tab 切换销毁 | 冷启动即创建并贯穿整个窗口生命周期（含公告刷新、应用库观察、下载镜像、更新检查、版本日志监听） |
| 14 | 弹窗级/双栏级寄生 ViewModel | `AdaptiveDetailPaneContent.kt:96-176`（`DetailsViewModel`, `DetailsAboutViewModel`, `DetailsWhatsNewViewModel`）、`FeedbackBottomSheet.kt:55`（`FeedbackViewModel`） | 寄生于外层列表页或 `TweaksScreen` 的 `NavBackStackEntry.viewModelStore` | 双栏切换选中 App 或关闭右栏时，旧 App 的全部 ViewModel 与在途协程不触发 `onCleared()`；关闭 `FeedbackBottomSheet` 不销毁 `FeedbackViewModel` |
| 15 | 桌面单实例 Socket 监听线程 | `composeApp/src/jvmMain/kotlin/zed/rainxch/githubstore/DesktopDeepLink.kt:122-143` | 无限循环 daemon `Thread("DeepLinkListener")` | 监听 `127.0.0.1:47632` 转发 DeepLink URI |

### 0.3 全仓模块 × 场景生命周期与注册/注销现状横断矩阵（应用外壳 + 14 个 `feature/` 模块）

> 本表汇总自第一部分全部 15 个章节的精确源码核验（全部核对一致，无遗漏或口误）。场景代号对应：A = BottomNav/侧栏切 Tab；B = 压栈遮挡 `A -> B`；C = 宽屏双栏右栏切换；D = Dialog/BottomSheet 开关；E = 快切筛选/输入/连点刷新；F = 旋转/跨 1080dp 断点重建；G = 列表快滚与 Markdown 多图；H = 跨页长寿命 vs 页面绑定。

| 模块 | `UpdateTasks` 接入现状 | 主要底层出网客户端 | 快切/重入/取消现状（场景 E） | 核心退场与生命周期存活现状（场景 A/B/C/D/F/G/H） |
| :--- | :--- | :--- | :--- | :--- |
| **0. 应用外壳**（`androidApp` / `composeApp`） | **间接接入**（`MainViewModel.kt:169` 冷启动调 `checkAllForUpdates()`） | `GitHubClientProvider`（`UserSessionRepository`）、`BackendApiClient`（签名种子、公告）、`Coil`、本地 `InetAddress.getAllByName` | `MainViewModel.init` 内 `isUserLoggedIn().collect` 触发 `getUser().first()` 未存 `Job`；`Main.kt:80-92` 头像 `enqueue` 未持 `Disposable` | A：主 Tab 用 `popUpTo(ExploreScreen){saveState=true}` 保活，切 Tab 不触发 `onCleared()`；B：压栈下层 VM 全存活；C：`AdaptiveDetailPaneContent` 与左栏共用 `ViewModelStore`，按 key 不断累积旧 `DetailsViewModel`；F：跨 1080dp 断点重建 `list` 子树，`AdaptiveListDetailStateSaver` 漏存 `packageName`；H：双 `appScope` 与 4 个根级 VM 常驻 |
| **1. `feature/home`**（Charts + CategoryList） | 否 | `BackendApiClient` -> `fallbackHttpClient`（静态离线 JSON）-> `GitHubClientProvider`（搜索+`Semaphore(25)` 查 Release）、`Coil` | `HomeViewModel.loadChart` 取消旧 `loadJob`/`loadMoreJob`；`CategoryListViewModel.loadPage` 无 `Job` 不互消；`OnRefresh` 不绕过 `CachedRepositoriesDataSourceImpl` 1h 内存缓存 | A/B：`ChartsScreen` `saveState` 保活；在别处切 `BrowseFilterStore.platform` 时后台存活的 `HomeViewModel` **在不可见态立刻出网重拉**；C：右栏累积 `DetailsViewModel`；G：卡片头像随组合取消 |
| **2. `feature/feed`**（Explore） | 否 | `BackendApiClient` -> `offlineClient`（静态离线 JSON）、`GitHubClientProvider`（`UserSession`）、`Coil` | `reload` 取消旧 `loadJob`/`pageJob`；支持 `forceRefresh = true`；`OnResetFilters` 连触发一次 `rebuild()` 与一次 `reload()` | A/B：`ExploreScreen` 为 `startDestination` 永不出栈，`FeedViewModel` 终身不 `onCleared()`；后台切 `BrowseFilterStore.platform` 立即在不可见态出网重拉；C：右栏在根页永久累积 `DetailsViewModel`；G：头像随组合取消 |
| **3. `feature/search`** | 否 | `BackendApiClient`、`GitHubClientProvider`（私有仓 + `Semaphore(15)` 查 Release）、`ForgejoClientRegistry`、`Coil` | **无输入防抖**（按 IME 键才搜）；`performSearch(isInitial=true)` 取消旧 `currentSearchJob`；**`OnClearClick` 未取消 `currentSearchJob`**；`performExplore` 无 `Job` 永不取消；`verifyBatch` 内部捕获 `CancellationException` 转 `null` | A：Desktop 侧栏 `saveState` 保活，后台改平台会重搜；移动端出栈销毁；B：压栈存活；C：右栏累积 `DetailsViewModel`；E：开启隐藏已看且当前页全已看时 `LaunchedEffect` 自动连续翻页；F：重建时 4 个 `LaunchedEffect` 重评估 |
| **4. `feature/details`**（Details / About / WhatsNew / MarkdownViewer） | **部分间接接入**（仅 `DetailsViewModel.kt:862 toggleIncludeBetas` 走 `checkWindow`） | `GitHubClientProvider`、`BackendApiClient`、`ForgejoClientRegistry`、`TranslationClientProvider`、`BackendReviewsApi`、`Downloader`/`Orchestrator`、`named("test")`（`MarkdownImageTransformer`）、`Coil` | 主页 `reviewsJob`/翻译/`currentDownloadJob` 有 `Job` 取消；`loadInitial`/`refresh`/`Retry`/`Attestation` 无 `Job`；**3 个子页 `About`/`WhatsNew`/`MarkdownViewer` 的 `load`/`translate` 全无 `Job` 与防重入且 `runCatching` 吞取消** | B：压栈全部存活；C：双栏切换时旧 `DetailsViewModel` 不 `onCleared()`、`downgradeToDeferred` 不触发；D：关 `ApkInspectSheet` 不取消检查；G：`About`/`WhatsNew` 内 `ProgressiveMarkdown` 位于单 item，多图涌入静态单锁 `probeMutex` 串行 HEAD 且 `runCatching` 把取消误缓存为 `Allowed`；H：编排下载走 `appScope` 降级延续，外部安装器/AppManager 直连下载绑 `viewModelScope` |
| **5. `feature/apps`**（Apps / ExternalImport / StarredPicker） | **直接 + 间接接入**（`AppsViewModel.kt:88,344,384,886,920,934`） | `UpdateTasks`、`BackendReviewsApi`（批量评分）、`DownloadOrchestrator`、`ExternalImportRepository`（Backend + Forgejo `Semaphore(8)` + 60/5s 复核）、`AppsRepository`、`StarredRepository`、`Coil` | 全量更新交 `UpdateTasks`；`updateSingleApp` 按包 `activeUpdates` 去重；`importNative`/`importObtainium` 串行循环内 `catch(Exception)` **吞 `CancellationException`**；`StarredPicker` 纯串行扫全量星标 Release | A/B：`AppsViewModel` 提升至根级 `AppNavigation.kt:101` 窗口级常驻；每次切回/返回 `AppsRoot` 触发 `ON_RESUME -> autoCheckForUpdatesIfNeeded`；D：关 `LinkAppBottomSheet` 不取消 `validateAndLinkRepo`，关 `VariantPickerDialog` 不取消预览；H：下载由 `DownloadOrchestrator` 后台托管，`onCleared()` 借 `appScope` 降级 |
| **6. `feature/auth`** | 否 | `GitHubAuthApi`（双客户端 `http` + `validationHttp`）、`WebAuthApi` | `PatSignInSheet` 关闭取消 `patSubmissionJob`；`startLogin` 无 `Job` 无防重入；`pollOnce` 无 `Job` 可与 `pollingJob` 重叠；`pollDeviceToken*` 的 `catch(Exception)` **吞 `CancellationException`** | **脱离作用域**：`state.onStart` 在全局 `appScope` 永久收集 `accessTokenFlow` 且 `onCleared()` 不取消；B：切外部浏览器保活，返回 `ON_RESUME` 立即补一次 `pollOnce`；F：`SavedStateHandle` 恢复后自动重启轮询与倒计时 |
| **7. `feature/starred`** | 否 | `GitHubClientProvider`（翻页 `/user/starred`）、`BackendApiClient` -> `GitHubClientProvider`（`Semaphore(25)` 查 Release）、`Coil` | `syncStarredRepos` 无 `Job` 且无防重入，连点刷新/Retry 并发叠加多轮全量 25 并发扫描 | B：压栈进 `Details` 期间 25 并发扫描在后台继续跑完并写 Room；H：未做应用级托管，出栈随 `viewModelScope` 立即中止 |
| **8. `feature/favourites`**（Favourites + ImportStars） | 否 | `Favourites` 仅 `UserSession.getUser()` 缓存未命中出网；`ImportStars` 走 `StarredRepository`（翻页 + `Semaphore(25)` 查 Release）、`Coil` | `ImportStars` 有 `importJob?.cancel()` + `ensureActive()`；`OnAddAll` 有 `isBulkAdding` 门控 | A：Desktop DeepLink `githubstore://favourites` 走 `saveState/restoreState` 保活；Profile 压栈进入则正常出栈销毁；H：扫描与批量写库绑定 `ImportStarsViewModel.viewModelScope` |
| **9. `feature/recently-viewed`** | 否 | 无 API 出网（仅 `Coil` 加载作者头像） | 纯本地 Room Flow 订阅与单条删除 | B：压栈保持 Room 订阅，出栈注销；G：卡片头像随组合取消 |
| **10. `feature/dev-profile`** | 否 | `BackendApiClient` -> `GitHubClientProvider`（资料/仓库 + `Semaphore(20)` 查 Release）、第三方 `github-contributions-api.jogruber.de`、`Coil` | `loadDeveloperData`、`loadContributions`、`applyFiltersAndSort` 均无 `Job` 且无防重入（快输搜索词可在 `Dispatchers.Default` 并发乱序写回） | B：点击 Bio/公司 `@mention` 可递归压栈多个 `DeveloperProfileViewModel`，各页 20 并发扫描同时在后台存活；无跨页缓存，重进全量重扫 |
| **11. `feature/repo-pages`**（Issues / IssueDetail / Pulls / Security） | 否 | 全部直连 `GitHubClientProvider`（不走 Backend）；`RepoMarkdown` 注入 `named("test")` + `Coil` | `Issues`/`Pulls` 切筛选仅递增 `requestGeneration` 丢弃旧回调，**不取消旧在途 HTTP 请求**；`IssueDetail`/`Security` 加载无防重入；写操作具布尔/Set 门控 | B：压栈进 `IssueDetail` 时 `IssuesViewModel` 保活；D：关闭 `NewIssueSheet` **不取消**在途 `submitNewIssue`；G：正文+最多 100 条评论与安全公告均经 `RepoMarkdown` 触发静态锁 `probeMutex` 与 Coil 加载 |
| **12. `feature/reviews`**（Reviews + Moderation） | 否 | `BackendReviewsApi`（`BackendApiClient`）、`UserSession.getUser()`、`Coil` | `Reviews`/`Moderation` 切排序/筛选/队列仅递增 `requestGeneration`，**不取消旧在途请求**；同评论投票按 per-reviewId `Mutex` 串行；`deleteMine`/`deleteReply` 无防重入 | B：跳 `AuthenticationScreen` 登录返回不清空 `ReviewsViewModel`，`isUserLoggedIn().collectLatest` 自动触发 `loadMine()`；D：关闭 `Composer`/`Report`/`Reply` Sheet **不取消**在途提交 |
| **13. `feature/profile`**（Profile / Announcements / WhatsNewHistory） | 否 | `Profile` 走 `UserSession`（`GitHubClientProvider`）+ `Coil`；`Announcements` 走 `BackendApiClient`；`WhatsNew` 纯本地 | `Profile` 用 `userProfileJob?.cancel()` 单活；`Announcements.refresh()` 无 `Job` 且无防重入 | A：`Profile` 主 Tab `saveState` 保活；**脱离作用域**：`AnnouncementsViewModel` 与 `WhatsNewViewModel` 挂在根级 `AppNavigation.kt:104-105`，退出 `AnnouncementsScreen` 不取消刷新与标已读；`AnnouncementsCacheStoreImpl` 自建 `migrationScope` |
| **14. `feature/tweaks`**（Tweaks + 6 子页 + 9 弹窗） | **部分间接接入**（仅 `SkippedUpdatesViewModel.kt:63` 调 `checkForUpdates`） | `ProxyTesterImpl`（每次新建 8s 客户端）、`named("test")`（Mirror 探测/测速、HostToken 校验）、`BackendApiClient`（Mirror 目录）、`Coil`（`AppInfo` 5 个 `cdn.simpleicons.org` 图标） | `MirrorPicker` 4 条网络操作全无 `Job` 与门控（`Pick fastest` 行未禁用，可叠加多轮 6 并发冷热探针）；`HostTokens` 删除 host 不取消在途校验；更新间隔滑块拖动无防抖即刻重排 | C/D：折叠代理区、切桌面左侧分组、关 `PasteProxyUrlSheet` **均不取消**在途代理测试；`FeedbackBottomSheet` 的 VM 寄生于 `TweaksScreen`，关弹窗不销毁不取消；`MirrorRepositoryImpl` 在 `appScope` 自动刷新；3 个 Repository 自建 `migrationScope`/`initScope` |

### 0.4 全仓 13 类底层网络客户端生命周期、代理响应与目标域总览

| # | 客户端/工厂 | 实例生命周期 | 引擎与超时（connect / read(socket) / request） | 自带重试与关键拦截器 | 代理切换实际行为 | 目标域名维度 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `HttpClientFactory`（Android / JVM） | 无状态工厂，按需新建 | Ktor `OkHttp`（默认连接池 5 空闲 / 5m）；工厂层不设超时（OkHttp 默认 10s/10s/10s） | 依上层 `.config`；**`Authenticator.setDefault(...)` 覆写进程全局认证器** | 依传入 `ProxyConfig`；JVM 叠加 `OsTrustManager` | 依调用方 |
| 2 | `GitHubClientProvider` | Koin `single`；私有 `scope`（`close()` 零调用） | `OkHttp`；30s / ∞ / ∞ | `installGitHubRetry(3)`；`RateLimit`、`Unauthorized`、`HostToken`、`defaultRequest(blockingCurrentToken)`、`MirrorRewrite` | `DISCOVERY` 变更时 Mutex 下重建并**立即 `previous.close()`** | `api.github.com`、`raw/objects/github.com`、镜像域、`github-contributions-api.jogruber.de` |
| 3 | `BackendApiClient`（含 Reviews/Mirror/ExternalMatch） | Koin `single`；私有 `scope`（`close()` 零调用） | `OkHttp`；默认 3s / 5s / 5s（接口逐点覆写 15s / 30s） | 无自动重试；`BackgroundRequestMarker`、`BackendRateLimitTracker`、`X-GitHub-Token` | `DISCOVERY` 变更时**先 `httpClient.close()` 再赋值新实例** | 固定 `https://api.github-store.org/v1/*` |
| 4 | `ForgejoClientRegistry` / `ForgejoApiClient` | Koin `single`；按规范化小写 `host` 懒建 Map；私有 `scope`（`close()` 零调用） | 每 host 独立 `OkHttp`；30s / 30s / 60s | `maxRetries = 3`；`HostTokenInterceptor`、`HttpRedirect(checkHttpMethod=false)` | `DISCOVERY` 变更时清空 Map 并对全部已缓存实例调 `.close()` | 动态 host（Codeberg 及用户自定义 `host:port`） |
| 5 | `GitHubAuthApi`（`http` + `validationHttp`）& `WebAuthApi` | Koin `single`；在全局 `appScope` 监听，无 `close()` | 两个独立 `OkHttp`：`http` 30s/30s/60s；`validationHttp` 10s/10s/10s | `http` 内置 2 次重试 + `startDeviceFlowDirect` 外套 3 次重试；`validationHttp` 无重试 | `DISCOVERY` 变更时**无锁替换引用**并立即 `previous*.close()` | `github.com/login/*`、`api.github.com/user`、`api.github-store.org/v1/*`、`github-store.org/auth/register` |
| 6 | `TranslationClientProvider` | Koin `single`；私有 `scope`（`close()` 零调用） | 裸 `OkHttp`（默认 10s/10s/10s，未装 Ktor `HttpTimeout`/`Retry`） | 无 Ktor 插件 | `TRANSLATION` 变更时 Mutex 下替换并 `previous.close()` | Google / DeepL / Microsoft / Youdao / 用户自定义 `libreTranslateBaseUrl` |
| 7 | `SharedModule` `named("test")` | Koin `single`；永不重建、永不关闭 | `OkHttp`；5s / 5s / 5s（`MirrorLatencyProbeImpl` 内联覆写 12s/5s） | 无重试/无镜像/无鉴权；静态固定 `ProxyConfig.System` | **不订阅 `ProxyManager`** | `api.github.com/user`、自定义 Forgejo、镜像模板、Markdown 任意外链图 |
| 8 | `CachedRepositoriesDataSourceImpl.fallbackHttpClient` | 仓库私有常驻单例，永不关闭 | 裸 `HttpClient{}`（不走工厂）；5s / 10s / 10s | 无重试/无代理/无 `OsTrustManager` | **不订阅 `ProxyManager`** | 固定 `raw.githubusercontent.com/komi-store/komi-store-backend-data/main` |
| 9 | `FeedRepositoryImpl.offlineClient` | 仓库私有常驻单例，永不关闭 | 裸 `HttpClient{}`（不走工厂）；5s / 10s / 10s | 无重试/无代理/无 `OsTrustManager` | **不订阅 `ProxyManager`** | 固定 `raw.githubusercontent.com/komi-store/komi-store-backend-data/main` |
| 10 | `ProxyTesterImpl` 临时客户端 | 每次 `test()` 新建并在 `finally` 中 `client.close()` | 临时 `OkHttp`；8s / 8s / 8s | 无重试；`expectSuccess = false` | 按入参 `config` 单次构建 | `api.github.com/zen`、`github.com/robots.txt`、`translate.disroot.org` |
| 11 | `AndroidDownloader` 原生 `OkHttpClient` | `None`/`Http`/无认证 `Socks` 复用；`System`/认证 `Socks` 每次新建不缓存 | 原生 `OkHttpClient`；**30s / 60s / 60s**；64KB `byteStream()` | 外层 `PartialRetry(3)` + `MAX_RESTARTS=2`；`Range` + GitHub Auth；覆写全局 `Authenticator` | 下次下载检测 `DOWNLOAD` 变更时对缓存池调 `evictAll()` | GitHub Release CDN、镜像地址、Forgejo 域与 302 目标域 |
| 12 | `DesktopDownloader` 原生 `OkHttpClient` | 同 `AndroidDownloader` | 原生 `OkHttpClient`；**未覆写超时（默认 10s / 10s / 10s）**；64KB `byteStream()` | 同 `AndroidDownloader`；`System` 分支为空块走 JVM 默认 `ProxySelector` | 同 `AndroidDownloader` | 同 `AndroidDownloader` |
| 13 | Coil `SingletonImageLoader` 内部网络层 | 进程级单例，永不重建 | `coil3-network-ktor3:3.6.3` 默认内部 Ktor `HttpClient` | 不走 `createPlatformHttpClient` / `OsTrustManager` / `MirrorRewrite` | **不订阅 `ProxyManager`** | `avatars.githubusercontent.com`、Forgejo 头像、`raw.githubusercontent.com`、Markdown 任意外链图、`cdn.simpleicons.org` |

---

## 第一部分：应用外壳、导航分栏与全部 14 个 `feature/` 模块逐页场景事实

### 0. 应用外壳、冷启动、导航与自适应分栏布局（`androidApp` + `composeApp`）

#### 0.1 具体入口/组件/弹窗与触发场景清单

| 平台/组件 | 入口文件与符号 | 真实触发场景 |
| :--- | :--- | :--- |
| Android Application | `androidApp/src/main/kotlin/zed/rainxch/githubstore/app/GithubStoreApp.kt:47-85 (onCreate)` | 进程冷启动：安装崩溃日志 `CrashLogs.install`、初始化 Koin、并行启动 7 项 `appScope.launch`（创建通知渠道、动态注册 `PackageEventReceiver`、启动 `DownloadNotificationObserver`、排期后台更新检查 WorkManager、注册自身为已安装应用、触发首次外部应用扫描排期、触发签名指纹种子网络同步）以及 `ProxyManager.bootstrap`。 |
| Android Activity | `androidApp/src/main/kotlin/zed/rainxch/githubstore/MainActivity.kt:57-174 (onCreate / onResume / onRestart / handleIncomingIntent)` | 冷启动创建 SplashScreen 拦截首帧直到 `onContentPainted`；预先获取 `MainViewModel`；处理入站 `ACTION_VIEW`/`ACTION_SEND` Intent；`STARTED` 生命周期内持续收集语言变化（变化时 `recreate()`）、显示刷新率模式、以及 Android 17+ (`CINNAMON_BUN`) 本地网络权限检查 (`localNetworkHosts`)；`onResume` 调用 `systemInstallSerializer.onAppResumed()`；`onRestart` 在 `appScope` 发起 `syncInstalledAppsUseCase()`；`DisposableEffect` 注册/注销 `onNewIntentListener`。 |
| Desktop 入口 | `composeApp/src/jvmMain/kotlin/zed/rainxch/githubstore/DesktopApp.kt:70-257 (main)` | 桌面冷启动：安装 macOS 外观/崩溃上报/A11y Guard；检查单实例 DeepLink 转发（端口 47632）；设置 JVM DNS TTL (`30s`/`5s`)；`initKoin()`；`runBlocking(Dispatchers.IO)` 阻塞等待 `AppDatabase` 初始化完成；`runBlocking` 带 2000ms 超时读取语言偏好；`bootstrapProxy()`；注册 Windows/Linux URI Scheme；启动 Compose `application`、加载窗口状态、防抖 500ms 持久化窗口尺寸位置、启动独立守护线程监听单实例 Socket（`DesktopDeepLink.startInstanceListener`）、挂载 AWT `APP_OPEN_URI`/`APP_ABOUT`、顶部 `MenuBar` 菜单项与 `Ctrl/Meta+F` 快捷键监听。 |
| Compose 根容器 | `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/Main.kt:44-190 (App)` | 实例化活动级/应用级 `MainViewModel` 与 `WhatsNewViewModel`；设置 Coil `setSingletonImageLoaderFactory`（追加 `SvgDecoder.Factory()`）；以 `mainState.isAppearanceLoaded` 阻塞渲染首帧；`LaunchedEffect(mainState.signedInAvatarUrl, avatarSizePx)` 预加载用户头像；监听键盘事件与 DeepLink 通道；条件弹出全局 `RateLimitDialog`、`SessionExpiredDialog` 与 `WhatsNewSheet`。 |
| 全局主 ViewModel | `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/MainViewModel.kt:41-172 (init)` | 在 `init` 中一次性并发启动 8 个 `viewModelScope.launch` 协程：会话预热、登录态监听与头像懒拉取、外观+语言偏好组合流（带 2000ms 超时兜底）、滚动条开关流、内容宽度流、全局限流状态流、全局限流耗尽事件流、会话过期事件流，以及冷启动 `syncUseCase().onSuccess { installedAppsRepository.checkAllForUpdates() }`。 |
| 顶层导航容器 | `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/navigation/AppNavigation.kt:96-1129 (AppNavigation)` | 在 `NavHost` 外层直接实例化 `AppsViewModel`、`WhatsNewViewModel`、`AnnouncementsViewModel`；桌面端在左渲染 `DesktopSidebar`（宽 `< 1140.dp` 折叠为 Rail）；移动端在允许的 4 个底栏页（Explore/Charts/Apps/Profile）底部渲染 `BottomNavigation`（Manga 为 `KomiBottomBar`，Classic 为 `KomiTabCardState`）。 |
| 自适应双栏容器 | `core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/components/adaptive/AdaptiveListDetail.kt:81-146 (AdaptiveListDetailScaffold)`、`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/navigation/AdaptiveDetailPaneContent.kt:43-213 (AdaptiveDetailPaneContent)` | 接入于 4 个页面：`ExploreScreen`（`AppNavigation.kt:223-262`）、`ChartsScreen`（`AppNavigation.kt:274-310`）、`SearchScreen`（`AppNavigation.kt:354-423`）、`AppsScreen`（`AppNavigation.kt:1016-1072`）。当容器宽度 `>= max(840dp, 480dp + 600dp) = 1080dp` 时进入双栏模式，点击列表项在右栏展示 `DetailsRoot` / `AboutRoot` / `WhatsNewRoot`。 |
| 全局弹窗 | `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/components/RateLimitDialog.kt:38-135 (RateLimitDialog)`、`SessionExpiredDialog.kt:21-76 (SessionExpiredDialog)`、`app/whatsnew/WhatsNewSheet.kt:30-71 (WhatsNewSheet)` | `RateLimitDialog` 由 `rateLimitRepository.rateLimitExhaustedEvent` 触发且在 `AuthenticationScreen` 上自动通过 `LaunchedEffect` 派发 `DismissRateLimitDialog` 隐藏；`SessionExpiredDialog` 由 `userSessionRepository.sessionExpiredEvent` 触发；`WhatsNewSheet` 仅当 `pendingEntry != null && currentScreen is ExploreScreen && !showRateLimitDialog` 时展示。 |

#### 0.2 精确调用链与协程作用域归属

1. **Android 进程冷启动（`GithubStoreApp.onCreate`）**
   - 作用域：`GithubStoreApp.appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`（`GithubStoreApp.kt:43`），以及 Koin 单例 `CoroutineScope(Dispatchers.IO + SupervisorJob())`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:96-98`）。两者为独立的两个无生命周期取消的常驻 Scope。
   - **签名指纹种子同步（出网）**：`GithubStoreApp.onCreate` -> `scheduleSigningSeedSync()` -> `appScope.launch(BackgroundRequest())` -> `ExternalImportRepository.syncSigningFingerprintSeed()`（`GithubStoreApp.kt:108-116`）。
   - **首次外部应用扫描排期（本地 DB + 平台扫描）**：`GithubStoreApp.onCreate` -> `scheduleInitialExternalScan()` -> `appScope.launch` -> `ExternalImportRepository.scheduleInitialScanIfNeeded()`（`GithubStoreApp.kt:98-106`）。
   - **后台更新检查 WorkManager 排期（纯本地 DataStore + WorkManager）**：`GithubStoreApp.onCreate` -> `scheduleBackgroundUpdateChecks()` -> `appScope.launch` -> `TweaksRepository.getUpdateCheckEnabled().first()` / `getUpdateCheckInterval().first()` -> `UpdateScheduler.schedule(...)` / `cancel(...)`（`GithubStoreApp.kt:180-199`）。
   - **自注册已安装应用（纯本地 Room DB + PackageManager）**：`GithubStoreApp.onCreate` -> `registerSelfAsInstalledApp()` -> `appScope.launch` -> `InstalledAppsRepository.getAppByPackage()` / `saveInstalledApp()` / `updateApp()` / `discardParkedInstall()`（`GithubStoreApp.kt:201-333`）。
   - **代理配置初始化（纯本地 DataStore + 全局状态流）**：`GithubStoreApp.onCreate` -> `bootstrapProxy()` -> `ProxyManager.bootstrap(proxyRepository, appScope)`（`GithubStoreApp.kt:87-96`）；Desktop 端同等调用但传入 Koin 单例 `appScope`（`DesktopApp.kt:259-273`）。
   - **下载通知观察器（常驻监听）**：`GithubStoreApp.onCreate` -> `startDownloadNotificationObserver()` -> `DownloadNotificationObserver.start(get<CoroutineScope>())`（`GithubStoreApp.kt:118-120`）。

2. **Android Activity 生命周期与 LAN 权限检查**
   - `MainActivity.onCreate` -> `lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { localNetworkHosts(tweaksRepository).collect { ... } } }`（`MainActivity.kt:124-137`）-> `localNetworkHosts`（`LocalNetworkHosts.kt:15-53`）组合 `ProxyManager.configFlow`（全部 `ProxyScope`）、`tweaksRepository.getCustomForgeHosts()`、`tweaksRepository.getTranslationProvider()` + `getLibreTranslateBaseUrl()`，并在 `Dispatchers.IO` 调用 `InetAddress.getAllByName(host)` 执行同步 DNS 解析。
   - `MainActivity.onRestart` -> `appScope.launch { syncInstalledAppsUseCase() }`（`MainActivity.kt:144-152`）-> 纯本地 `PackageMonitor` + `InstalledAppsRepository`（`InstalledAppDao` / `UpdateStore`）（`SyncInstalledAppsUseCase.kt:41-60`）。

3. **冷启动 UI 首帧与 `MainViewModel.init`**
   - **会话预热（纯本地 TokenStore + CacheDao）**：`MainViewModel.init` -> `viewModelScope.launch(Dispatchers.IO)` -> `UserSessionRepositoryImpl.primeSession()` -> `TokenStore.currentToken()` + `CacheManager.get/getStale("profile:me")`（`MainViewModel.kt:42-55`, `UserSessionRepositoryImpl.kt:90-94`）。
   - **登录态监听 + 用户资料拉取（缓存未命中时出网）**：`MainViewModel.init` -> `viewModelScope.launch(Dispatchers.IO)` -> `userSessionRepository.isUserLoggedIn().collect` -> 若 `isLoggedIn && avatarUrl == null`，内嵌 `launch` 调用 `UserSessionRepositoryImpl.getUser().first()` -> 命中缓存读 `CacheManager("profile:me")`，未命中走 `GitHubClientProvider.client.executeRequest<UserProfileNetwork> { get("/user") }`（`MainViewModel.kt:57-94`, `UserSessionRepositoryImpl.kt:96-160`）。
   - **用户头像预取（出网/Coil 缓存）**：`Main.kt:80-92` `LaunchedEffect(mainState.signedInAvatarUrl, avatarSizePx)` -> `SingletonImageLoader.get(imageContext).enqueue(ImageRequest)`。
   - **冷启动全量应用同步与更新检查（经 `UpdateTasks` 出网）**：`MainViewModel.init` -> `viewModelScope.launch(Dispatchers.IO)` -> `SyncInstalledAppsUseCase()`（本地 DB + PackageManager）-> `.onSuccess { InstalledAppsRepositoryImpl.checkAllForUpdates() }` -> `UpdateTasks.checkAll(demand = TaskDemand.NormalProgress, userInitiated = false).await()`（`MainViewModel.kt:167-171`, `InstalledAppsRepositoryImpl.kt:157-175`）。
   - **外观偏好（纯本地 DataStore）**：`MainViewModel.init` -> `viewModelScope.launch` 收集 `tweaksRepository` 6 个偏好流，附带 2000ms `withTimeoutOrNull(STARTUP_PREFERENCE_TIMEOUT_MS)` 超时释放 `isAppearanceLoaded = true`（`MainViewModel.kt:96-131`, `StartupPreferences.kt:3`）。
   - **全局提升的三个跨页 ViewModel（冷启动即运行）**：
     - `Main.kt:51` & `AppNavigation.kt:104`: `WhatsNewViewModel`（在 `init` 中通过 `viewModelScope.launch` 监听 `tweaksRepository.getAppLanguage()` 并读取打包资源 `WhatsNewLoaderImpl.loadAll` / `forVersionCode` -> `Res.readBytes("files/whatsnew/...")`，纯本地无出网，`WhatsNewViewModel.kt:36-90`, `WhatsNewLoaderImpl.kt:21-81`）。
     - `AppNavigation.kt:101`: `AppsViewModel`（立即触发 `AppsViewModel.init`，包含本地 DB 观察、下载状态镜像、待定安装清理、以及外部导入候选扫描流，详见第 5 节）。
     - `AppNavigation.kt:105`: `AnnouncementsViewModel`（立即触发 `AnnouncementsViewModel.init` -> `viewModelScope.launch { repository.refresh() }` 出网拉取公告，详见第 13 节）。

4. **DeepLink 与快捷键处理链**
   - 入站 URI -> Android `MainActivity.handleIncomingIntent` 赋值 `deepLinkUri`（`MainActivity.kt:154-174`）或 Desktop `DesktopApp`（命令行参数 / `DesktopDeepLink.startInstanceListener` Socket 线程 / AWT `OpenURIHandler` / `MenuBar` 点击）赋值 `deepLinkUri`（`DesktopApp.kt:78-249`）-> `Main.kt:59-62` `LaunchedEffect(deepLinkUri)` 写入 `Channel<String>(Channel.UNLIMITED)` -> `HandleDesktopToolbarDeeplinks`（`HandleDesktopToolbarDeeplinks.kt:21-137`）`LaunchedEffect(deepLinkUris)` 串行消费，调用 `DeepLinkParser.parse(uri)`（`DeepLinkParser.kt:46-124`），再执行 `navController.navigate(...)`；其中 `AuthHandoff`/`AuthError` 发布到全局 `AuthDeepLinkBus`，`Feedback` 发布到 `TweaksDeepLinkBus.requestOpenFeedback()`。
   - Desktop `Ctrl/Meta+F` -> `DesktopApp.kt:171-182` `KeyboardNavigation.onKeyClicked(OnCtrlFClick)` -> `HandleKeyboardEvents.kt:16-31` 导航至 `SearchScreen`。

#### 0.3 并发、去重、缓存与取消现状事实

- **冷启动并发形态**：
  - `GithubStoreApp.onCreate` 并发启动 7 个独立 `appScope.launch` 协程，互不等待；
  - `MainViewModel.init` 并发启动 8 个 `viewModelScope.launch` 协程；其中 `isUserLoggedIn().collect` 内部在 `isLoggedIn && avatarUrl == null` 时以子协程 `launch` 调用 `getUser().first()`，未取消前一次子协程也无单飞锁（`MainViewModel.kt:82-92`）；
  - `MainViewModel.init` 的 `checkAllForUpdates()` 已接入 `UpdateTasks.checkAll(TaskDemand.NormalProgress, userInitiated = false)`（`InstalledAppsRepositoryImpl.kt:158`）；
  - `DesktopApp.kt:91-109` 使用两段 `runBlocking` 同步阻塞主线程初始化 `AppDatabase` 与读取语言偏好。
- **Coil 全局配置**：`Main.kt:64-69` 在每次 `App()` 组合时调用 `setSingletonImageLoaderFactory`（Coil 内部仅首次生效），仅配置 `SvgDecoder.Factory()`，未在此处额外覆盖 HTTP 客户端或缓存上限。
- **头图预取去重/取消**：`Main.kt:80-92` 调用 `SingletonImageLoader.get(imageContext).enqueue(...)` 属于异步投递，未持有 `Disposable` 句柄，因此 `LaunchedEffect` 取消时不主动 dispose 预取请求。
- **全局限流与 401 防抖现状**：
  - `UserSessionRepositoryImpl.notifySessionExpired` 使用 `sessionExpiredMutex` 串行保护，要求同一 `tokenKey` 在 60 秒窗口内连续 2 次 401 才清空 `TokenStore`、清空 `profile:me` 缓存并发射 `_sessionExpiredEvent`（`UserSessionRepositoryImpl.kt:162-204`）。
  - 登录成功后 `MainViewModel.init` 自动调用 `rateLimitRepository.clear()`（`MainViewModel.kt:78-80`）。

#### 0.4 状态与错误反向呈现事实

- **全局错误拦截**：
  - 403/429 限流：`RateLimitRepository.rateLimitExhaustedEvent` -> `MainViewModel` 置 `showRateLimitDialog = true` -> `Main.kt:143-156` 弹出 `RateLimitDialog`（显示已用额度、距重置剩余分钟数、未登录时给出 Sign In 按钮跳转 `AuthenticationScreen`）。在 `AuthenticationScreen` 上时自动关闭该弹窗（`Main.kt:104-109`）。
  - 401 过期：`UserSessionRepository.sessionExpiredEvent` -> `MainViewModel` 置 `showSessionExpiredDialog = true, signedInAvatarUrl = null` -> `Main.kt:158-168` 弹出 `SessionExpiredDialog`（Sign In Again / Continue as Guest）。
- **静默降级点**：
  - `GithubStoreApp.onCreate` 内 7 项启动任务全部 `runCatching` / `try-catch` 仅打日志，无 UI 报错；
  - `MainViewModel.init` 内 `primeSession()` 失败、`getUser()` 失败（回退 stale cache 或返回 null）、外观加载超过 2000ms 超时或异常、以及 `checkAllForUpdates()` 返回 `Failed`/`Cancelled` 均仅打日志或用默认值继续，不向 UI 展示错误态；
  - `MainActivity.onRestart` 的 `syncInstalledAppsUseCase()` 失败仅 `Logger.w`。

#### 0.5 场景生命周期与注册/注销现状事实（场景 A~H + 独立作用域）

| 场景类别 | 源码位置与客观现状事实 |
| :--- | :--- |
| **脱离调用方的常驻作用域源点** | 1) `GithubStoreApp.kt:43` 自建 `appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`；2) `core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:96-98` 注册 Koin 单例 `CoroutineScope(Dispatchers.IO + SupervisorJob())`；3) `DesktopDeepLink.kt:122-143` 启动无限循环 daemon `Thread("DeepLinkListener")`；4) `core/data` 下多个组件自带独立 `CoroutineScope(SupervisorJob() + ...)`（如 `initDatabase.kt`、`PackageEventReceiver.kt`、`DefaultTokenStore.kt`、`TweaksRepositoryImpl.kt`、`ProxyRepositoryImpl.kt`、`HostTokenRepositoryImpl.kt`、`AnnouncementsCacheStoreImpl.kt`、`BackendApiClient.kt`、`GitHubClientProvider.kt`、`ForgejoClientRegistry.kt`、`TranslationClientProvider.kt`）。 |
| **场景 A：BottomNav / Desktop 侧栏同级切 Tab** | `AppNavigation.kt:125-131`（DesktopSidebar）与 `AppNavigation.kt:1110-1117`（BottomNavigation）执行 `popUpTo(GithubStoreGraph.ExploreScreen) { saveState = true }; launchSingleTop = true; restoreState = target != GithubStoreGraph.ExploreScreen`。切走时旧 Tab 的 Composable 离开组合（其 `LaunchedEffect` 取消、`DisposableEffect` 触发 `onDispose`），但 `ExploreScreen` 始终留在回退栈底，非 `ExploreScreen` Tab（`ChartsScreen`/`SearchScreen`/`AppsScreen`/`ProfileGraph`）的 `NavBackStackEntry` 与 `ViewModelStore` 被 `NavController` 保存在 saved state 中——因此各 Tab 的 `ViewModel` **不会触发 `onCleared()`**，`viewModelScope` 中在途协程继续运行；切回非 `ExploreScreen` Tab 时恢复原 `ViewModel` 实例但重新进入组合，所有无守卫的 `LaunchedEffect(Unit)` 会再次运行。此外 `AppsViewModel`、`WhatsNewViewModel`、`AnnouncementsViewModel` 挂在 `AppNavigation` 顶层（Activity/App 级 `ViewModelStoreOwner`），与 Tab 切换完全解耦且终身存活。 |
| **场景 B：导航压栈遮挡 `A -> B`** | 压栈进入子页（如 `Explore -> Details -> Reviews -> Authentication`）时，下层 `A` 仍在 `NavHost` 回退栈中：`A` 的 Composable 随转场动画结束退出组合，其 `LaunchedEffect`/`DisposableEffect` 被取消/dispose，但 `A` 的 `NavBackStackEntry` 与 `ViewModel` 仍存活，**`A` 的 `viewModelScope` 中所有未完成请求、分页或轮询均继续在后台运行**。仅当从栈中真正 `popBackStack` / `navigateUp` 弹出 `A` 时（且未 `saveState`），`A` 的 `ViewModel.onCleared()` 才被调用。特例：`AuthenticationScreen` 登录成功且前页非 `ReviewsScreen` 时执行 `popUpTo(0) { inclusive = true }`（`AppNavigation.kt:785-789`），清空整个回退栈并销毁栈内所有 `NavBackStackEntry` 对应的 ViewModel（但不销毁挂在 `AppNavigation` 顶层的 `AppsViewModel`/`AnnouncementsViewModel`/`WhatsNewViewModel` 和 `MainViewModel`）。 |
| **场景 C：宽屏/桌面双栏 `AdaptiveDetailPaneContent` 切换选中项** | `AdaptiveDetailPaneContent.kt:49-176`：`AdaptiveDetailPaneContent` 位于外层列表页（`ExploreScreen`/`ChartsScreen`/`SearchScreen`/`AppsScreen`）的 `composable` 内，`LocalViewModelStoreOwner` 为外层列表页的 `NavBackStackEntry`。切换右侧选中项（App 1 -> App 2）时：`key(args)`（第 49 行）使 App 1 的 Composable 退出组合，其内部 `LaunchedEffect`/`DisposableEffect` 取消；随后 `MainDetailPane` 以 `vmKey = "$repositoryId|$owner|$repo|$sourceHost|$packageName"` 调用 `koinViewModel(key = vmKey)`（第 154-176 行），`About` 以 `aboutKey`（第 96-116 行）、`WhatsNew` 以 `whatsNewKey`（第 121-137 行）调用 `koinViewModel(key = ...)`。因为每个 App 的 key 唯一且写入外层 `ViewModelStore`，**切换或清空右栏（`listDetailState.clear()`）不会从外层 `ViewModelStore` 移除 App 1 的 `DetailsViewModel` / `DetailsAboutViewModel` / `DetailsWhatsNewViewModel`，也不触发其 `onCleared()`**——App 1 的 `viewModelScope` 及在途网络请求、DB 监听流、下载状态订阅全部继续存活，直到外层列表页（如 `ExploreScreen`，通常为整个应用生命周期）被彻底销毁。 |
| **场景 D：全局 Dialog / Sheet 开关** | `RateLimitDialog` / `SessionExpiredDialog` 无自身网络请求，关闭仅改 `MainState` 布尔值；`WhatsNewSheet` 关闭时调用 `whatsNewViewModel.markSeen()` 在应用级 `viewModelScope` 异步写入 `DataStore`（`WhatsNewViewModel.kt:92-104`）。 |
| **场景 F：配置旋转重建 / 桌面窗口跨越单双栏断点** | 1) Android 旋转或语言切换 `recreate()`（`MainActivity.kt:79`）：`Activity` 重建，顶层 `MainViewModel`/`AppsViewModel`/`WhatsNewViewModel`/`AnnouncementsViewModel` 及 `NavBackStackEntry` 中的 `ViewModel` 跨配置保留（不触发 `onCleared()`，在途请求继续跑）；但整个 Compose 树重建，`Main.kt:76,80,105,112` 的 `LaunchedEffect` 重新执行（头像再次 `enqueue`）；`AdaptiveListDetailState` 通过 `rememberSaveable(saver = AdaptiveListDetailStateSaver)` 恢复选中项，但 `AdaptiveListDetail.kt:49-78` 的 `Saver` **未保存 `packageName` 字段**（旋转后 `packageName` 变为 `null`）。2) 窗口宽度跨越 `effectiveBreakpoint = max(840dp, 480dp + 600dp) = 1080dp`（`AdaptiveListDetail.kt:95-144`, `FormFactor.kt:22`）：从 `if (!isExpanded) { Box { list(false) } }` 切换到 `Row { Box { list(true) } ... detail(args) }`，左右两个分支结构不同导致 `list(...)` 子树卸载并重建（触发其内部 `LaunchedEffect` 重新运行，但 `ViewModel` 仍从外层 `NavBackStackEntry` 复用）；窗口缩回 `< 1080dp` 时右侧 `detail(args)` 退出组合，但已创建的带 key 的 `DetailsViewModel` 仍留在外层 `ViewModelStore` 中未销毁。3) Desktop 侧栏宽 `< 1140.dp` 仅改参数 `rail`（`AppNavigation.kt:113`），未更换分支。 |
| **场景 H：跨页面长寿命 vs 页面绑定** | `MainViewModel`、`AppsViewModel`、`WhatsNewViewModel`、`AnnouncementsViewModel` 均绑定到根 Activity/App `ViewModelStoreOwner`，生命周期等同于整个 UI 存活期；`MainActivity.onRestart` 和 `GithubStoreApp.onCreate` 启动的任务运行在 `appScope`（进程级无取消）。 |

---

### 1. `feature/home`（Charts / Top Charts 与 CategoryList）

#### 1.1 具体页面/弹窗/区块与触发场景清单

| 页面/弹窗/区块 | 源码位置 | 触发场景 |
| :--- | :--- | :--- |
| Top Charts 主屏 (`HomeRoot` / `HomeScreen`) | `feature/home/presentation/src/commonMain/kotlin/zed/rainxch/home/presentation/HomeRoot.kt:45-191 (HomeRoot, HomeScreen)` | 首次订阅 `state`（`onStart` 一次）；切换榜单 Chip (`Trending` / `Releases` / `Popular`)；Android 下拉刷新 (`OnRefresh`)；失败页点击重试 (`OnRetry`)；列表触底剩余 4 项自动翻页 (`DiscoveryFeed.kt:128-145 LoadMoreAtEnd`)；切换平台筛选（移动端经 `DiscoveryPlatformPicker` 弹窗、桌面端经 `DesktopSidebar` 写入共享 `BrowseFilterStore`）；长按卡片打开 `RepositoryActionsSheet`（分享/浏览器打开/标记已看或未看/隐藏仓库）；卡片点击进入详情/右栏分栏。 |
| 平台选择弹窗 (`DiscoveryPlatformPicker`) | `HomeRoot.kt:155-161` | 点击顶栏平台按钮打开；选中平台后关闭并写入 `BrowseFilterStore.setPlatform`。 |
| 仓库操作底栏 (`RepositoryActionsSheet`) | `HomeRoot.kt:163-189`, `feature/home/presentation/src/commonMain/kotlin/zed/rainxch/home/presentation/components/RepositoryActionsSheet.kt` | 长按卡片打开，触发纯本地 DB 写操作（`SeenReposRepository` / `HiddenReposRepository`）或分享/外链打开。 |
| 分类列表页 (`CategoryListRoot` / `CategoryListScreen`) | `feature/home/presentation/src/commonMain/kotlin/zed/rainxch/home/presentation/categorylist/CategoryListRoot.kt:43-158` | 路由 `CategoryListScreen(category)` 进入（`ViewModel.init` 立即加载第 1 页）；滚动至距末尾 4 项触发 `LaunchedEffect(shouldLoadMore)` 派发 `OnLoadMore`；Action 中存在 `OnRefresh` 分支但当前 `CategoryListScreen` UI 未绑定下拉刷新组件。 |

#### 1.2 精确调用链与协程作用域归属

- **榜单加载 / 刷新 / 翻页（出网）**：
  - `HomeRoot` -> `HomeViewModel.state.onStart` / `onAction(OnChartSelected / OnRefresh / OnRetry / OnLoadMore)` / `observeBrowseFilter()` (`HomeViewModel.kt:88-144,227-330,406-417`)
  - 协程作用域：`viewModelScope`（`loadJob` / `loadMoreJob`），`HomeRepositoryImpl` 内部 `flowOn(Dispatchers.IO)`。
  - 下游链路：`HomeRepositoryImpl.getTrendingRepositories` / `getHotReleaseRepositories` / `getMostPopular` (`HomeRepositoryImpl.kt:102-322`)
    1. `page == 1` 时优先走 `CachedRepositoriesDataSourceImpl.getCachedTrendingRepos` / `getCachedHotReleaseRepos` / `getCachedMostPopularRepos` (`CachedRepositoriesDataSourceImpl.kt:64-128`)：
       - 先查进程内存 `memoryCache`（TTL 1h）；
       - 未命中则调 `BackendApiClient.getCategory(categorySlug, platformSlug)`（`All` 平台时在 `coroutineScope` 并发 4 个 `async` 分别请求 `android`/`windows`/`macos`/`linux`，`CachedRepositoriesDataSourceImpl.kt:159-205`）；
       - 后端任一平台失败或返回空时回退 `fetchCategoryFromFallback`：在 `coroutineScope` 并发 4 个 `async` 用自建独立 `fallbackHttpClient.get("$OFFLINE_MIRROR_BASE/cached-data/...")`（`CachedRepositoriesDataSourceImpl.kt:45-53,274-355,422-460`）。
    2. 镜像/后端均无数据时查 `CacheManager.get("home:$category:$token:page$page")`（Room `CacheDao`）。
    3. 仍未命中时走 `searchReposWithInstallersFlow`（`HomeRepositoryImpl.kt:381-542`）：调 `GitHubClientProvider.client.executeRequest { get("/search/repositories") }`（最多翻 5 页），每页筛出最多 50 个候选仓，在 `coroutineScope` 内以 `Semaphore(25)` + `withTimeoutOrNull(5000ms)` 并发调 `GitHubClientProvider.client.executeRequest { get("/repos/{owner}/{name}/releases?per_page=10") }`（`HomeRepositoryImpl.kt:437-479,616-669`）。
- **分类列表页加载（出网）**：
  - `CategoryListRoot` -> `CategoryListViewModel.init` / `onAction(OnLoadMore / OnRefresh)` -> `viewModelScope.launch` (`CategoryListViewModel.kt:36-43,73-132`) -> `HomeRepositoryImpl.getHotReleaseRepositories` / `getTrendingRepositories` / `getMostPopular`（同上链路）。
- **初始化同步与多路本地状态订阅**：
  - `HomeViewModel.state.onStart` 启动 10 个 `viewModelScope.launch`：
    - `observeCurrentUser()` -> `UserSessionRepositoryImpl.getUser()`（缓存未命中时出网 `GET /user`，`HomeViewModel.kt:454-461`）；
    - `syncSystemState()` -> `SyncInstalledAppsUseCase()`（纯本地 `PackageMonitor` + `InstalledAppDao`，`HomeViewModel.kt:382-395`）；
    - 其余 8 个为纯本地 Room/DataStore/内存 Flow：`InstalledAppsRepository` (`InstalledAppDao`)、`FavouritesRepository` (`FavoriteRepoDao`)、`StarredRepository` (`StarredRepoDao`)、`SeenReposRepository` (`SeenRepoDao`)、`HiddenReposRepository` (`HiddenRepoDao`)、`BrowseFilterStore`（内存 `StateFlow`）、`TweaksRepository.getHideSeenEnabled()` / `getRepoGridLayout()`（DataStore）。
- **卡片列表头像加载（出网/Coil 缓存）**：
  - `DiscoveryRepoCard` -> `KomiRepoCard` -> `CardIconTile` -> `GitHubStoreImage`（`KomiRepoCard.kt:371,398`, `GitHubStoreImage.kt:42-53`）通过 `rememberAsyncImagePainter` 触发 Coil `SingletonImageLoader`。

#### 1.3 并发、去重、缓存与取消现状事实

- **并发与取消**：
  - `HomeViewModel.loadChart` 显式调用 `loadJob?.cancel(); loadMoreJob?.cancel()`（`HomeViewModel.kt:241-242`），单榜单内按 `ChartTab` 在内存中维护 `cache: Map<ChartTab, ChartCache>`（`HomeViewModel.kt:63-70`），切换已加载的 `ChartTab` 直接读内存缓存不重发请求（`HomeViewModel.kt:227-235`）。
  - `HomeViewModel.loadMore` 通过 `if (!c.hasMore || isLoadingMore || isLoading) return` 防重入，但未在赋值前取消旧 `loadMoreJob`（`HomeViewModel.kt:266-274`）。
  - `HomeViewModel.fetchPage` 使用 `chartFlow(tab, page).first()`（`HomeViewModel.kt:282`），`CategoryListViewModel.loadPage` 使用 `flow.firstOrNull()`（`CategoryListViewModel.kt:84`）。当落到 `searchReposWithInstallersFlow` 分支时，该 Flow 每收集满 3 个仓即 `emit`，调用方 `.first()` 收到第一批 3 个即取消上游 Flow（同时中止该次 `coroutineScope` 内剩余未完的 `/releases` `async` 请求，并且跳过 `HomeRepositoryImpl.kt:523-541` 的 `cacheManager.put` 缓存写入）。
  - `CategoryListViewModel.loadPage`（`CategoryListViewModel.kt:73-132`）未保存 `Job`，`OnRefresh` 与在途 `OnLoadMore` 不会互相取消。
  - `CachedRepositoriesDataSourceImpl` 内部使用 `cacheMutex` 仅包裹 `memoryCache`/`topicMemoryCache` 的单次读写，不包裹网络请求（`CachedRepositoriesDataSourceImpl.kt:55,106-124`），无单飞合并（两个并发调用如 `HomeViewModel` 与 `CategoryListViewModel` 会并发触发相同的后端请求）。
- **缓存与强制刷新现状**：
  - `HomeRepositoryImpl` 的 `getTrendingRepositories`/`getHotReleaseRepositories`/`getMostPopular` 不接受 `forceRefresh` 参数；`HomeViewModel.onAction(OnRefresh)` 传入 `isRefresh = true` 仅影响 UI `isRefreshing` 标志而不绕过 `CachedRepositoriesDataSourceImpl.memoryCache`（TTL 1 小时）和 `CacheManager`（TTL `HOME_REPOS`）。
  - `HomeViewModel` 未接入 `UpdateTasks`。

#### 1.4 状态与错误反向呈现事实

- `HomeViewModel.fetchPage` 捕获非 `CancellationException` 异常后写入 `HomeState.errorMessage`（仅保留首个非空错误 `it.errorMessage ?: t.message ?: fallback`，`HomeViewModel.kt:301-315`）。`DiscoveryFeed` 仅在 `status.errorMessage != null && status.isEmpty` 时展示整页错误态与 Retry 按钮（`DiscoveryFeed.kt:182-186`）；若列表已有数据（例如下拉刷新失败或翻页失败），UI **不显示错误提示**。
- `HomeRepositoryImpl.searchReposWithInstallersFlow` 捕获 `RateLimitException` 或其他异常时直接 `break` 并发射已收集部分或空列表（`HomeRepositoryImpl.kt:488-521`），不向上抛出 `RateLimitException`（全局限流仍由 `RateLimitInterceptor` 驱动 `RateLimitDialog`）。
- `CategoryListViewModel` 捕获异常后写入 `CategoryListState.errorMessage`（`CategoryListViewModel.kt:121-129`），但 `CategoryListScreen`（`CategoryListRoot.kt:106-155`）未读取或渲染 `state.errorMessage`。
- 长按隐藏/标记已看/未看失败仅打 `logger.warn`（`HomeViewModel.kt:185,206,218`），分享失败通过 `HomeEvent.OnMessage` 弹 Toast。

#### 1.5 场景生命周期与注册/注销现状事实（场景 A~H）

- **独立/常驻作用域**：`HomeRepositoryImpl` 与 `CachedRepositoriesDataSourceImpl` 均未私建 `CoroutineScope`；但 `CachedRepositoriesDataSourceImpl.kt:45-53` 持有独立的未 `close()` 的 `fallbackHttpClient` 单例（绕过代理/鉴权/重试插件）。
- **场景 A（同级切 Tab）**：`ChartsScreen` 切走时通过 `saveState = true` 保存 `NavBackStackEntry`，`HomeViewModel` 不触发 `onCleared()`。虽然 `state` 使用 `SharingStarted.WhileSubscribed(5_000L)`，但 `onStart` 内启动的 10 个 `viewModelScope.launch` 观察流及在途 `loadJob`/`loadMoreJob` **继续存活运行**；切走后再切回 `ChartsScreen` 时 `hasLoadedInitialData == true` 不会重发首屏加载，但如果用户在 Explore Tab 或 Desktop 侧栏改变了 `BrowseFilterStore.platform`，后台存活的 `observeBrowseFilter()` 会**立刻在不可见状态下**执行 `resetAllCharts()` 并出网调用 `loadChart()`（`HomeViewModel.kt:406-416`）。
- **场景 B（压栈遮挡 `Charts -> Details/Search`）**：`HomeViewModel` 仍在回退栈存活，`loadJob`/`loadMoreJob` 与 `observeBrowseFilter` 继续跑。
- **场景 C（宽屏双栏切换右侧 Details）**：`HomeRoot` 位于左栏不受右栏切换影响；右栏详情实例累积在 `ChartsScreen` 的 `NavBackStackEntry.viewModelStore` 中（同第 0 节场景 C）。
- **场景 D（弹窗开关）**：`DiscoveryPlatformPicker`、`RepositoryActionsSheet` 无独立异步请求。
- **场景 E（快速切榜/切平台/连点刷新）**：切榜/切平台/连点刷新走 `loadChart()`，会先 `loadJob?.cancel(); loadMoreJob?.cancel()` 取消旧任务再发新任务；但在 `CategoryListViewModel` 中无旧任务取消机制。
- **场景 F（旋转/跨越 1080dp 单双栏断点）**：`HomeRoot` 组合树重建时，`HomeViewModel` 复用且 `hasLoadedInitialData == true` 不重发初始请求；但 `DiscoveryFeed.kt:134-144` 的 `LoadMoreAtEnd` 和 `CategoryListRoot.kt:72-84` 的 `LaunchedEffect(shouldLoadMore)` 会随新 `listState` 重建重新评估一次（新 `listState` 默认在顶部，若条目数 `<= 4` 且 `hasMore == true` 会立即触发一次 `OnLoadMore`）。
- **场景 G（快速滚动列表）**：每个卡片的头像通过 `GitHubStoreImage` -> Coil `rememberAsyncImagePainter` 绑定到列表项 Composable 生命周期，条目滑出 `LazyVerticalStaggeredGrid` 组合范围时 Coil 取消该 `AsyncImagePainter` 对应的在途请求。
- **场景 H（长寿命 vs 页面绑定）**：无跨页下载/更新长寿命任务；`HomeViewModel` 任务绑定于被 `saveState` 保活的 `ChartsScreen` `viewModelScope`，`CategoryListViewModel` 绑定于独立栈路由并在出栈时销毁。

---

### 2. `feature/feed`（Explore / 首页推荐流）

#### 2.1 具体页面/弹窗/区块与触发场景清单

| 页面/弹窗/区块 | 源码位置 | 触发场景 |
| :--- | :--- | :--- |
| Explore 主屏 (`FeedRoot` / `FeedScreen`) | `feature/feed/presentation/src/commonMain/kotlin/zed/rainxch/feed/presentation/FeedRoot.kt:60-194` | 作为 `NavHost.startDestination`，冷启动首屏即订阅 `FeedViewModel.state` 触发 `onStart`；切换分类 Chip（移动端顶部 Chip 行 / Desktop 侧栏 `BrowseFilterStore.category`，纯本地过滤 `rebuild()` 不出网）；切换平台（移动端 `DiscoveryPlatformPicker` / Desktop 侧栏 `BrowseFilterStore.platform`，触发重新拉取第 1 页）；Android 下拉刷新 (`OnRefresh`，带 `forceRefresh = true`)；失败页重试 (`OnRetry`)；触底剩 4 项自动翻页 (`OnLoadMore`)；空态点击重置筛选 (`OnResetFilters`)；长按卡片弹出 `DiscoveryRepoCard` 内置 `KomiSheet`（分享/GitHub 打开/已看切换/隐藏）。 |
| 平台选择弹窗 (`DiscoveryPlatformPicker`) | `FeedRoot.kt:187-193` | 点击顶栏平台按钮打开；选择后写入 `BrowseFilterStore.setPlatform`。 |

#### 2.2 精确调用链与协程作用域归属

- **Feed 列表加载 / 刷新 / 翻页（出网）**：
  - `FeedRoot` -> `FeedViewModel.state.onStart` / `onAction(OnRefresh / OnRetry / OnLoadMore)` / `observeBrowseFilter()` (`FeedViewModel.kt:77-137,216-288,319-340`)
  - 协程作用域：`viewModelScope`（`loadJob` / `pageJob`），`FeedRepositoryImpl.getFeed` 内 `withContext(Dispatchers.IO)`。
  - 下游链路：`FeedRepositoryImpl.getFeed(platform, page, forceRefresh)` (`FeedRepositoryImpl.kt:51-128`)：
    1. `!forceRefresh` 时查 Room `CacheManager.get<BackendFeedResponse>("feed:$token:$page:$todayUtc")`（`FeedRepositoryImpl.kt:62-66`）；
    2. 缓存未命中或 `forceRefresh = true` 时调 `BackendApiClient.getFeed(slug, page)`（`FeedRepositoryImpl.kt:68`）；
    3. 成功则写入 `CacheManager.put(writeKey, response, CacheManager.FEED)`；
    4. 失败则先回退 `CacheManager.getStale(readKey)`；若仍为空且 `page == 1`，走 `fetchOffline(platform)`：在 `coroutineScope` 内按平台并发 `async`（`All` 时 4 个并发）通过独立 `offlineClient.get("$OFFLINE_MIRROR_BASE/cached-data/feed/$slug.json")` 拉取离线镜像（`FeedRepositoryImpl.kt:41-49,74-127`）。
- **其他并发监听与本地操作**：
  - `FeedViewModel.state.onStart` 额外启动 9 个 `viewModelScope.launch`：`observeCurrentUser()`（缓存未命中时出网 `GET /user`）、`observeInstalledApps()`、`observeFavourites()`、`observeStarredRepos()`、`observeSeenRepos()`、`observeHiddenRepos()`、`observeHideSeenEnabled()`、`observeFeedLayout()`、`observeBrowseFilter()`（内含 2 个独立 `viewModelScope.launch`，分别订阅 `platform` 与 `category`）。
  - 长按操作写入 `HiddenReposRepository` (`HiddenRepoDao`) / `SeenReposRepository` (`SeenRepoDao`)，分享调用 `ShareManager`。

#### 2.3 并发、去重、缓存与取消现状事实

- `FeedViewModel.reload(isRefresh)` 先调用 `loadJob?.cancel(); pageJob?.cancel()` 再启动新 `loadJob`（`FeedViewModel.kt:216-230`）；`loadMore()` 检查 `!hasMore || isLoadingMore || isLoading` 后 `pageJob?.cancel()` 再启动 `pageJob`（`FeedViewModel.kt:232-239`）。
- **OnResetFilters 双连触发事实**：`FeedViewModel.onAction(OnResetFilters)`（`FeedViewModel.kt:129-132`）顺序调用 `browseFilterStore.setCategory(All)` 和 `browseFilterStore.setPlatform(All)`，由 `observeBrowseFilter` 的两个协程分别触发一次 `rebuild()` 与一次 `reload(isRefresh = false)`。
- **缓存与强制刷新**：支持 `forceRefresh = true`（下拉刷新跳过新鲜缓存直连后端，但后端失败时仍会读取 `getStale` 或离线 JSON 兜底）。无进程内单飞锁。
- `FeedViewModel` 未接入 `UpdateTasks`。

#### 2.4 状态与错误反向呈现事实

- `FeedViewModel.loadPage` 失败时：仅当 `feedRepos.isEmpty()` 才设置 `FeedState.errorMessage`（`FeedViewModel.kt:278-283`），此时 `DiscoveryFeed` 渲染整页错误与 Retry 按钮；若列表已有数据（刷新/翻页失败），`errorMessage` 保持原值（通常为 `null`），UI 仅停止加载指示器而不展示任何错误提示或 Toast。
- 命中离线回退镜像时，设置 `isOffline = true`，在网格顶部展示 `DiscoveryOffline` 横幅（`DiscoveryFeed.kt:201-203`）。
- 隐藏/已看/未看异常仅 `logger.warn`；分享失败通过 `FeedEvent.OnMessage` 弹 Toast。

#### 2.5 场景生命周期与注册/注销现状事实（场景 A~H）

- **独立/常驻作用域**：`FeedRepositoryImpl` 未私建 `CoroutineScope`，但持有独立的未 `close()` 的 `offlineClient` 单例（`FeedRepositoryImpl.kt:41-49`，绕过代理/鉴权/重试）。
- **场景 A（同级切 Tab）**：`ExploreScreen` 作为 `NavHost.startDestination` 永远留在回退栈底，`FeedViewModel` 终身不触发 `onCleared()`。切走后 `onStart` 启动的 10 个 `viewModelScope.launch` 与在途 `loadJob`/`pageJob` 持续存活；若用户在 Charts/Search/Desktop 侧栏切换 `BrowseFilterStore.platform`，后台存活的 `FeedViewModel.observeBrowseFilter()` 会**在不可见状态下立即发起网络请求 `reload(isRefresh = false)`**（`FeedViewModel.kt:321-327`）。
- **场景 B（压栈遮挡 `Explore -> Details/Search/Profile`）**：同场景 A，`FeedViewModel` 及在途请求继续运行。
- **场景 C（宽屏双栏）**：右栏每次点击不同 App 在 `ExploreScreen` 的 `NavBackStackEntry.viewModelStore` 中累积带 key 的 `DetailsViewModel`（直到进程结束或 `AuthenticationScreen` 登录成功触发 `popUpTo(0) { inclusive = true }` 才清理）。
- **场景 D（弹窗开关）**：`DiscoveryPlatformPicker` 与长按 `KomiSheet` 均不承载独立网络协程。
- **场景 E（快切平台/分类/连点刷新）**：平台切换与刷新会取消旧 `loadJob` 与 `pageJob`；分类切换仅内存过滤 `rebuild()`。
- **场景 F（旋转/跨越 1080dp 单双栏断点）**：`FeedViewModel` 跨重建保留不重拉第 1 页；`LoadMoreAtEnd` 随新 `listState` 重估，若过滤后条目数 `<= 4` 且 `hasMore == true` 触发 `OnLoadMore`。
- **场景 G（快滚列表）**：卡片头像通过 Coil `rememberAsyncImagePainter` 随条目退出组合取消。
- **场景 H（长寿命 vs 页面绑定）**：无应用级托管下载/更新任务，但因 `ExploreScreen` 为 `NavHost.startDestination`，`FeedViewModel.viewModelScope` 实际与导航栈同寿命。

---

### 3. `feature/search`（仓库搜索、剪贴板链接解析与 GitHub 探索）

#### 3.1 具体页面/弹窗/区块与触发场景清单

| 页面/弹窗/区块 | 源码位置 | 触发场景 |
| :--- | :--- | :--- |
| 搜索主屏 (`SearchRoot` / `SearchScreen`) | `feature/search/presentation/src/commonMain/kotlin/zed/rainxch/search/presentation/SearchRoot.kt:130-653` | 进入页面订阅 `state`（`onStart` 一次，不自动发起搜索，仅加载本地历史/监听与读剪贴板）；`LaunchedEffect(Unit)` 在 `query` 为空时聚焦输入框；输入文本 (`OnSearchChange`，**无自动防抖搜索**，仅实时解析 GitHub 链接）；按 IME 搜索键 (`OnSearchImeClick`) 触发搜索并存历史；点历史记录项 (`OnHistoryItemClick`) 立即搜索；切换平台条 (`PlatformPicker`) / 源 / 语言 / 排序字段 / 排序方向若当前 `query.length >= 2` 立即重搜；三个 `LaunchedEffect` 驱动自动翻页（滚动超 80% / 底部留白延迟 100ms / 开启隐藏已看导致 `visibleRepos` 全空时自动连续拉下一页，`SearchRoot.kt:253-328`）；底部/空态点击“从 GitHub 探索更多” (`ExploreFromGithub`)；点击 FAB 读取剪贴板链接直跳详情或列出多链接。 |
| 筛选总弹窗 (`SearchFiltersSheet`) | `SearchRoot.kt:184-210`, `feature/search/presentation/src/commonMain/kotlin/zed/rainxch/search/presentation/components/SearchFiltersSheet.kt` | 点击顶栏筛选图标打开；选择 Source（GitHub / Codeberg / 自定义 Forgejo Host）、Platform，跳转语言/排序弹窗，或点击 Reset（在单次点击回调内依次派发 3 个 Action：`OnLanguageSelected`、`OnPlatformTypeSelected`、`OnSortBySelected`，`SearchRoot.kt:201-205`）。 |
| 语言筛选弹窗 (`LanguageFilterBottomSheet`) | `SearchRoot.kt:212-222` | 切换编程语言立即触发 `performSearch(isInitial = true)`。 |
| 排序弹窗 (`SortByBottomSheet`) | `SearchRoot.kt:224-238` | 切换排序字段或升/降序立即触发 `performSearch(isInitial = true)`。 |
| 剪贴板横幅 / 链接识别区 / 历史区 | `SearchRoot.kt:367-439,708-800` | 纯本地展示与点击触发导航或历史删除/清空。 |

#### 3.2 精确调用链与协程作用域归属

- **常规搜索与翻页（出网）**：
  - `SearchRoot` -> `SearchViewModel.onAction(OnSearchImeClick / OnHistoryItemClick / LoadMore / Retry / 筛选切换)` -> `performSearch(isInitial)` -> `currentSearchJob = viewModelScope.launch` (`SearchViewModel.kt:381-551`) -> `SearchRepositoryImpl.searchRepositories(...)`（`channelFlow { ... }.flowOn(Dispatchers.IO)`，`SearchRepositoryImpl.kt:80-118`）：
    - **Forgejo 源**：`ForgejoClientRegistry.clientFor(host).searchRepositories(query, page, limit = 100)`（`SearchRepositoryImpl.kt:90-93,179-224`）。
    - **GitHub 源**：
      1. `page == 1 && query.isNotBlank()` 且已登录（`TokenStore.currentToken()` 非空）时，**先串行执行** `searchPrivateRepos` -> `GitHubClientProvider.client.executeRequest { get("/search/repositories?q=...is:private&per_page=20") }`；若选了非 `All` 平台则再走 `verifyBatch` 并发查每个私有仓 `/releases?per_page=5`（`SearchRepositoryImpl.kt:97-102,129-166`）。
      2. 查 Room `CacheManager.get("search:$queryHash:...")`（TTL `SEARCH_RESULTS`）。
      3. 未命中且 `sortBy != MostForks && platform != Ios` 时走 `tryBackendSearch` -> `BackendApiClient.search(query, platform, sort, limit = 20, offset)`（`SearchRepositoryImpl.kt:110-115,226-286`）；若后端失败由 `shouldFallbackToGithubOrRethrow(e, signedIn)` 决定抛错还是回退 GitHub。
      4. 回退 `fallbackGithubSearch`（`SearchRepositoryImpl.kt:288-391`）：最多自动跳空页 `MAX_AUTO_SKIP_PAGES = 3`（即最多连续查 4 页），每页调 `GitHubClientProvider.client.executeRequest { get("/search/repositories?per_page=100") }`，再对 100 个仓调用 `verifyBatch`（`coroutineScope` + `Semaphore(15)` + 每仓 `withTimeoutOrNull(2000ms)` 查内存 LRU 500 条缓存 `releaseCheckCache` 或调 `GET /repos/{owner}/{name}/releases?per_page=5`）。
- **从 GitHub 探索更多（出网）**：
  - `SearchRoot` -> `SearchViewModel.onAction(ExploreFromGithub)` -> `performExplore()` -> `viewModelScope.launch`（无 Job 字段保存，`SearchViewModel.kt:878-950`）-> `SearchRepositoryImpl.exploreFromGithub` -> `BackendApiClient.searchExplore(query, platform, page)`（`SearchRepositoryImpl.kt:575-603`）。
- **初始化监听与搜索历史（本地 + 1 处可能出网）**：
  - `SearchViewModel.state.onStart`（`SearchViewModel.kt:95-118`）启动 13 个 `viewModelScope.launch`：`observeCurrentUser()`（缓存未命中时出网 `GET /user`）、`syncSystemState()`（本地 `SyncInstalledAppsUseCase`）、`observeInstalledApps()`、`observeFavouriteApps()`、`observeStarredRepos()`、`observeSeenRepos()`、`observeHiddenRepos()`、`observeHideSeenEnabled()`、`observeRepoGridLayout()`、`observeCustomForgeHosts()`、`observeClipboardSetting()`（且内部 `if (enabled) checkClipboardForLinks()` 与外层第 114 行 `checkClipboardForLinks()` 并行触发两次剪贴板读取）、`observeSearchHistory()`（Room `SearchHistoryDao`）、Desktop 下 `observeBrowseFilter()`。

#### 3.3 并发、去重、缓存与取消现状事实

- **搜索任务取消现状**：
  - `performSearch(isInitial = true)` 先调用 `currentSearchJob?.cancel()`（`SearchViewModel.kt:399`）；`OnSearchChange` 输入变空或全为 GitHub URL 时调用 `currentSearchJob?.cancel()`（`SearchViewModel.kt:595,606`）。
  - `OnClearClick`（点击清空按钮，`SearchViewModel.kt:704-716`）重置 UI 状态，但**未调用 `currentSearchJob?.cancel()`**，在途搜索仍继续跑并在返回时写回 `_state`。
  - `performSearch(isInitial = false)`（触底 `LoadMore`）**未取消旧 `currentSearchJob`**（依赖 `isLoadingMore`/`isLoading` 标志防重入），若 `OnClearClick` 将 `isLoading = false` 后马上触发新搜索，旧任务仍未被取消。
  - `performExplore()`（`SearchViewModel.kt:905`）未持有 `Job` 引用，切换搜索词/筛选条件或点击清空时**不会取消在途的 `searchExplore` 请求**（仅用 `exploreStatus == LOADING` 阻止连续点击自身）。
  - `SearchFiltersSheet` 的 `onReset`（`SearchRoot.kt:201-205`）同步触发最多 3 次 `performSearch(isInitial = true)`，前两次立即被后一次 `currentSearchJob?.cancel()` 取消。
- **底层并发与缓存现状**：
  - `SearchRepositoryImpl.verifyBatch`（`SearchRepositoryImpl.kt:399-414`）在 `coroutineScope` 内对单页最多 100 个仓开 `async`（经 `Semaphore(15)` 限流，每仓 2000ms 超时），但第 409 行 `catch (_: CancellationException) { null }` 捕获了子协程取消异常转为 `null`；循环外第 418 行通过 `currentCoroutineContext().ensureActive()` 感知取消。
  - 进程内 `releaseCheckCache = LruCache(500)` 以 `cacheMutex` 保护单次 get/put（其中第 557-566 行对同一次查询加锁两次以区分负缓存 `null`），不跨网络调用加锁，无单飞去重；另有 Room `CacheManager` 缓存整页结果（TTL `SEARCH_RESULTS`）。
  - `SearchViewModel` 未接入 `UpdateTasks`。

#### 3.4 状态与错误反向呈现事实

- `performSearch` 捕获 `RateLimitException` 后计算剩余秒数，写入 `SearchState.errorMessage`（`SearchViewModel.kt:522-537`，同时全局 `RateLimitDialog` 也会触发）；捕获其他 `Exception` 写入 `errorMessage`（`SearchViewModel.kt:540-549`）。但 `SearchScreen` 仅在 `state.errorMessage != null && state.repositories.isEmpty()` 时渲染错误态与 Retry 按钮（`SearchRoot.kt:451-472`）；若是在翻页 `LoadMore` 时出错（已有旧结果），错误态不展示。
- `SearchRepositoryImpl.fallbackGithubSearch` 在捕获普通 `Exception`（非 `RateLimitException`/`CancellationException`）时静默吞掉并返回空列表 `hasMore = false`（`SearchRepositoryImpl.kt:382-390`），UI 将其呈现为“未找到仓库”而非错误态；`forgejoSearch` 失败时 `result.getOrNull()` 同样返回空列表不报错（`SearchRepositoryImpl.kt:186`）。
- `performExplore` 失败时恢复 `exploreStatus = IDLE` 并通过 `SearchEvent.OnMessage` 弹 Toast（`SearchViewModel.kt:944-948`）。

#### 3.5 场景生命周期与注册/注销现状事实（场景 A~H）

- **独立/常驻作用域**：`SearchRepositoryImpl` 与 `SearchHistoryRepositoryImpl` 均未私建 `CoroutineScope`。
- **场景 A（Desktop 侧栏切 Tab / DeepLink 切换）**：Desktop 侧栏切走时 `SearchScreen` 通过 `saveState = true` 保存 `NavBackStackEntry`，`SearchViewModel` 不调用 `onCleared()`，在途 `currentSearchJob`、`performExplore` 及 `observeBrowseFilter`（仅 Desktop 启动）持续存活；在其它 Tab 切换 Desktop 侧栏平台会通过 `observeBrowseFilter()` 立即在后台触发 `performSearch(isInitial = true)`（若 `query.length >= 2`，`SearchViewModel.kt:150-156`）。移动端从 TopBar/TabCard 压栈进入 `SearchScreen`，返回时正常出栈并触发 `onCleared()`（取消 `currentSearchJob` 与 `viewModelScope`）。
- **场景 B（压栈遮挡 `Search -> Details / DevProfile`）**：`SearchViewModel` 存活，在途搜索与 `exploreFromGithub` 均继续跑完。
- **场景 C（宽屏双栏切换右侧 Details）**：右栏详情实例按 `vmKey` 累积在 `SearchScreen` 的 `NavBackStackEntry.viewModelStore` 中；移动端退出 `SearchScreen` 出栈时连带清空，Desktop 侧栏 `saveState = true` 保留时持续存活。
- **场景 D（筛选/语言/排序弹窗开关）**：弹窗本身无协程，但选择任意筛选项立即触发 `performSearch(isInitial = true)` 并取消旧 `currentSearchJob`。
- **场景 E（快速切换筛选 / 清空 / 连续搜索）**：切筛选/重搜会 `currentSearchJob?.cancel()`；但 `OnClearClick` 未取消 `currentSearchJob`，且 `performExplore` 从不取消。另外当 `isHideSeenEnabled = true` 且搜索结果全部已看过时，`SearchRoot.kt:289-306` 的 `LaunchedEffect` 会在每次加载完成后自动连续触发 `SearchAction.LoadMore` 直到出现未看项或 `hasMorePages == false`。
- **场景 F（旋转 / 跨越 1080dp 单双栏断点）**：`SearchRoot` 重建时 `SearchViewModel` 复用，但 `SearchRoot.kt:283-334` 的 4 个 `LaunchedEffect` 会重新运行（包括若顶部条目不满屏延迟 100ms 触发 `LoadMore`，以及空输入时重新 `requestFocus()`）。
- **场景 G（快滚列表）**：卡片头像通过 Coil `rememberAsyncImagePainter` 随条目退出组合取消。
- **场景 H（长寿命 vs 页面绑定）**：搜索与探索请求全部绑定 `SearchViewModel.viewModelScope`（无应用级托管）；移动端退出 `SearchScreen` 出栈即取消，Desktop 侧栏 `saveState` 下跨 Tab 保活。

---

### 4. `feature/details`（仓库详情、About、WhatsNew、MarkdownViewer 与翻译/安装）

#### 4.1 具体页面/弹窗/区块与触发场景清单

| 页面/弹窗/区块 | 源码位置 | 触发场景 |
| :--- | :--- | :--- |
| 详情主屏 (`DetailsRoot` / `DetailsScreen`) | `feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/DetailsRoot.kt:107-715` | 路由 `DetailsScreen` 压栈或双栏右栏 `AdaptiveDetailPaneContent` 选中后首次订阅 `state` 触发 `onStart -> loadInitial()`；顶栏操作（刷新按钮 / Android 下拉刷新 / Desktop `Ctrl/Meta+R`、收藏、星标、分享、浏览器打开、解绑外部应用）；切换 Release 频道/版本/多包已装应用/Asset 变体（含首次固定变体写入 DB）；切换 `IncludeBetas` 触发更新检查；点击安装/更新/暂停/恢复/丢弃/下载资产/外部安装器安装/AppManager 打开/Obtainium 打开/卸载；展开/查看 README (`About` 区块) 或 `WhatsNew` 区块（内嵌 `MarkdownContent` / `ExpandableMarkdownContent` 触发图片 HEAD 探测与 Coil 加载）；Classic 主题下 `rememberIconSeedColor` 提取图标主色（`DetailsRoot.kt:169-177`）；顶栏刷新冷却倒计时 `LaunchedEffect(cooldownUntilMs)` 每 500ms 轮询时钟（`DetailsRoot.kt:746-753`）。 |
| 详情页弹窗集合 | `DetailsRoot.kt:245-546` | `PlatformHandoffSheet`（跨平台下载链接/分享）、降级警告 `KomiDialog`、签名指纹变更警告 `KomiDialog`、卸载确认 `KomiDialog`、解绑外部应用确认 `KomiDialog`、安装权限被拒外部安装器提示 `KomiDialog`、`ApkInspectSheet`（点击检测 APK 触发本地 `ApkInspector` 读取）。 |
| README 全屏页 (`AboutRoot` / `AboutScreen`) | `feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/about/AboutRoot.kt:49-220` | 独立路由 `DetailsAboutScreen` 或双栏内 `DetailPaneRoute.About` 进入：`DetailsAboutViewModel.init -> load()`；若传入 `translateTo`，`LaunchedEffect(translateTo, state.readmeMarkdown.isNotBlank())` 自动调用 `viewModel.translate(translateTo)`（`AboutRoot.kt:63-67`）；手动点击翻译/切换语言弹窗 `LanguagePicker`/切换原文译文；Markdown 内图片 HEAD 探测与 Coil 加载。 |
| 更新日志全屏页 (`WhatsNewRoot` / `WhatsNewScreen`) | `feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/whatsnew/WhatsNewRoot.kt:51-218` | 独立路由 `DetailsWhatsNewScreen` 或双栏内 `DetailPaneRoute.WhatsNew` 进入：`DetailsWhatsNewViewModel.init -> load()`；手动点击翻译首条 Release notes / 切换 `LanguagePicker`；多条 Release Markdown 图片探测与加载。 |
| Markdown 文档查看器 (`MarkdownViewerRoot` / `MarkdownViewerScreen`) | `feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/markdownviewer/MarkdownViewerScreen.kt:47-201` | 点击 README 内部 `.md` 链接进入：`MarkdownViewerViewModel.init -> load()` 拉取原始 Markdown；支持重试、翻译与 `LanguagePicker`、分块解析（延迟 350ms 后渲染）。 |

#### 4.2 精确调用链与协程作用域归属

- **详情页首屏加载 `loadInitial()`（出网 + 本地 DB）**：
  - `DetailsRoot` -> `DetailsViewModel.state.onStart` -> `loadInitial()` -> `viewModelScope.launch` (`DetailsViewModel.kt:191-208,2772-3122`)：
    1. 串行执行 `SyncInstalledAppsUseCase()`（本地 DB + PackageManager）；
    2. 串行获取仓库元信息：`DetailsRepositoryImpl.getRepositoryByOwnerAndName`（GitHub 优先 Room `CacheManager` -> `BackendApiClient.getRepo` -> 回退 `GitHubClientProvider.client.get("/repos/$owner/$name")`；Forgejo 走 `ForgejoClientRegistry.clientFor(host).getRepository`）或 `getRepositoryById`（`GitHubClientProvider.client.get("/repositories/$id")`）（`DetailsRepositoryImpl.kt:144-228,771-793`）；
    3. Fire-and-forget 子协程 `launch { seenReposRepository.markAsSeen(repo) }`（Room `SeenRepoDao`）；
    4. 第一批并发 2 个 `async`：`favouritesRepository.isFavoriteSync(repo.id)`（Room `FavoriteRepoDao`）与 `starredRepository.isStarred(repo.id)`（Room `StarredRepoDao`）；
    5. 第二批并发 5 个 `async` 并全部 `await()`：
       - `allReleasesDeferred`：先查 `DetailsRepositoryImpl.getCachedReleases`（Room `CacheDao`），未命中调 `getAllReleases`（GitHub 走 `BackendApiClient.getReleases` -> 空/失败回退 `GitHubClientProvider.client.get("/repos/$owner/$repo/releases?per_page=30")`；Forgejo 走 `ForgejoApiClient.getReleases`）（`DetailsRepositoryImpl.kt:337-494,795-823`）；
       - `statsDeferred`：`DetailsRepositoryImpl.getRepoStats`（GitHub 走 `CacheManager` -> `BackendApiClient.getRepo` -> 回退 `GET /repos/$owner/$repo`；Forgejo 调 `getRepository` + 串行探测 4 个 LICENSE 文件 `getContentsFile` + 拉 Releases 统计下载量）（`DetailsRepositoryImpl.kt:631-702,893-992`）；
       - `readmeDeferred`：`DetailsRepositoryImpl.getReadme`（GitHub 走 `CacheManager` -> `BackendApiClient.getReadme` -> 回退 `GitHubClientProvider.client.get("https://raw.githubusercontent.com/$owner/$repo/$defaultBranch/README.md")`；Forgejo 走 `getContentsFile` / `listContentsRoot`）（`DetailsRepositoryImpl.kt:512-629,838-887`）；
       - `userProfileDeferred`（仅 GitHub）：`DetailsRepositoryImpl.getUserProfile`（`CacheManager` -> `BackendApiClient.getUser` -> 回退 `GET /users/$username`）（`DetailsRepositoryImpl.kt:704-752`）；
       - `installedAppsDeferred`：纯本地 `InstalledAppsRepository.getAppsByRepoId` + `PackageMonitor.isPackageInstalled`；
    6. 主体加载完成后继续触发 4 个后续 `viewModelScope` 异步动作：
       - 若 releases 命中缓存：`revalidateReleases()`（`DetailsViewModel.kt:3125-3163`），仅当缓存年龄 `>= 1h` 才调 `getAllReleases(bypassCache = true)`；
       - `observeInstalledApp(repo.id)`（Room `InstalledAppDao` 持续流）；
       - `loadReviewsPreview(repo)` -> `ReviewsRepositoryImpl.getReviews(target)`（`BackendApiClient` 出网，`DetailsViewModel.kt:231-241`）；
       - `maybeAutoTranslate(...)`（若设置开启自动翻译，并发启动 `aboutTranslationJob` 和 `whatsNewTranslationJob` -> `TranslationRepositoryImpl.translate` -> 串行分块调用 `TranslationClientProvider.client` 访问 Google/Youdao/LibreTranslate/DeepL/Microsoft，`DetailsViewModel.kt:3409-3536`, `TranslationRepositoryImpl.kt:43-92,172-222`）。
- **手动刷新 `refresh()`（出网 + 本地同步）**：
  - `DetailsViewModel.refresh()` -> `viewModelScope.launch` (`DetailsViewModel.kt:3204-3351`) -> 非 Forgejo 且未冷却时调 `DetailsRepositoryImpl.refreshRepository` (`BackendApiClient.refreshRepo` + 清除 5 个 `CacheManager` key，`DetailsRepositoryImpl.kt:230-245`) -> 并发 2 个 `async`（`getAllReleases(bypassCache = true, allowStale = false, preferDirectSource = true)` 与 `getRepoStats`）-> `loadReviewsPreview` + `syncLibraryUpdateState`（对同仓每个已装包调用 `installedAppsRepository.checkForUpdatesWithReleases`，不经 `UpdateTasks`）。
- **星标 / Beta 开关 / 安装与下载 / Attestation**：
  - 星标：`toggleStar()` -> `viewModelScope.launch` -> `StarredRepository.setStarred`（`PUT/DELETE /user/starred/$owner/$repo`）-> 成功后调用 `starredRepository.syncStarredRepos(forceRefresh = true)`（`DetailsViewModel.kt:1732-1757`）。
  - Beta 开关：`toggleIncludeBetas()` -> `viewModelScope.launch` -> `InstalledAppsRepository.setIncludePreReleases` + `InstalledAppsRepository.checkForUpdates(packageName)`（经 `UpdateTasks.checkWindow(TaskDemand.ForegroundNeeded)`，`DetailsViewModel.kt:852-869`）。
  - 主安装/下载资产：`installAsset` / `downloadAsset` -> `viewModelScope.launch`（`currentDownloadJob`）-> `DownloadOrchestrator.enqueue(DownloadSpec)` + `observeOrchestratorEntry`（`DetailsViewModel.kt:1958-2100,2638-2712`）；下载完成进入安装时并发启动 `launchAttestationCheck` -> `viewModelScope.launch` -> `AttestationVerifierImpl.verify` -> 计算 SHA-256 + `GitHubClientProvider.client.get("/repos/$owner/$repo/attestations/sha256:$digest")`（`DetailsViewModel.kt:2536-2556`, `AttestationVerifierImpl.kt:16-42`, `DetailsRepositoryImpl.kt:994-1013`）。
  - 外部安装器 / AppManager：`installViaExternalApp`（`1319-1409`）与 `openAppManager`（`1512-1602`）绕过 `DownloadOrchestrator`，直接在 `currentDownloadJob` (`viewModelScope`) 中调 `downloader.download(url, name).collect`。
  - 退出降级：`DetailsViewModel.onCleared()` -> `appScope.launch { downloadOrchestrator.downgradeToDeferred(packageKey) }`（`DetailsViewModel.kt:2754-2769`）。
- **子页面 (`About` / `WhatsNew` / `MarkdownViewer`) 与 Markdown 图片管线**：
  - `DetailsAboutViewModel`（`viewModelScope.launch`）-> `DetailsRepositoryImpl.getRepositoryByOwnerAndName`/`getRepositoryById` + `getReadme`；`translate` -> `TranslationRepositoryImpl.translate`（`DetailsAboutViewModel.kt:41-85,133-165`）。
  - `DetailsWhatsNewViewModel`（`viewModelScope.launch`）-> `DetailsRepositoryImpl.getRepositoryByOwnerAndName`/`getRepositoryById` + `getAllReleases`；`translate` -> `TranslationRepositoryImpl.translate`（`DetailsWhatsNewViewModel.kt:48-92,138-165`）。
  - `MarkdownViewerViewModel`（`viewModelScope.launch`）-> `DetailsRepositoryImpl.fetchRawMarkdown(url)` (`GitHubClientProvider.client.get(fetchUrl)`)；`translate` -> `TranslationRepositoryImpl.translate`（`MarkdownViewerViewModel.kt:53-97,145-166`）。
  - Markdown 图片探测与加载：`About.kt:92-97`, `WhatsNew.kt:154-159`, `AboutRoot.kt:97-98`, `WhatsNewRoot.kt:88-89`, `MarkdownViewerScreen.kt:82-83` 均注入 `named("test") HttpClient` 构造 `MarkdownImageTransformer` -> 每张图片在 `LaunchedEffect(normalizedLink)` 内 `withContext(Dispatchers.IO) { probeOnce(normalizedLink) }`，全程持有静态 `companion object` 单例 `probeMutex` 执行 `probeClient.head(url)`，同时并行通过 `rememberAsyncImagePainter` 触发 Coil GET 下载（`MarkdownImageTransformer.kt:70-104,197-215,262-263`）。

#### 4.3 并发、去重、缓存与取消现状事实

- **`DetailsViewModel` 取消与防重入**：
  - `reviewsJob`、`aboutTranslationJob`、`whatsNewTranslationJob`、`currentDownloadJob` 有 Job 引用并在重触发时先 `cancel()`。
  - `loadInitial()`、`revalidateReleases()`、`retryReleases()`、`refresh()`、`launchAttestationCheck()`、`toggleStar()`、`openApkInspectSheet()` 均未持有 Job 字段；其中 `retryReleases` 与 `refresh` 通过布尔标志 `isRetryingReleases`/`isRefreshing` 防重入，但 `Retry`（`DetailsViewModel.kt:323-326`）无防重入也不取消前一次 `loadInitial()` 或前一次 `observeInstalledApp(repo.id)` 流。
- **三个子页 ViewModel（`DetailsAboutViewModel` / `DetailsWhatsNewViewModel` / `MarkdownViewerViewModel`）**：
  - `load()` 与 `translate()` **均无 Job 引用、无取消旧请求、无并发防重入**；连切翻译语言会并发执行多次完整分块翻译请求；且 `runCatching { ... }.onFailure` 未重新抛出 `CancellationException`。
- **翻译缓存与分块**：`TranslationRepositoryImpl` 内部使用 `cacheMutex` + 50 条 LRU 内存缓存（TTL 30min），不包裹网络请求，按段落分块**串行循环**翻译（`TranslationRepositoryImpl.kt:39-70`）。
- **Markdown 图片探测并发与缓存现状**：`MarkdownImageTransformer.probeMutex` 为全进程静态单锁，包裹 `probeClient.head(url)` 网络调用，多图文档内全部 HEAD 探测**全局串行排队**；`probeCache` 为全进程无上限 `mutableMapOf`（永不淘汰）；`probeOnce` 中 `runCatching { ... }.getOrElse { ProbeResult.Allowed }`（`MarkdownImageTransformer.kt:201-211`）未区分 `CancellationException`，协程被取消时会将其错误写入 `probeCache[url] = ProbeResult.Allowed`。
- **更新检查接入现状**：`toggleIncludeBetas` 通过 `installedAppsRepository.checkForUpdates` 间接接入 `UpdateTasks.checkWindow`；`refresh()` 的 `syncLibraryUpdateState` 走 `checkForUpdatesWithReleases`（注释标明 `Unmanaged on purpose`）。

#### 4.4 状态与错误反向呈现事实

- **整页加载失败**：`loadInitial()` 顶层捕获 `RateLimitException`（构造倒计时+未登录提示）或其他 `Throwable`，设置 `DetailsState.errorMessage`，`DetailsScreen` 渲染整页 `ErrorState`（带 Retry）（`DetailsRoot.kt:586-590`, `DetailsViewModel.kt:3090-3120`）。
- **部分子区块失败**：
  - 若 5 个并行子块中任意一个抛出 `RateLimitException`，`rateLimited.set(true)` 使整个 `loadInitial()` 提前返回：`isLoading = false, errorMessage = null, releasesLoadFailed = true`（此时页面展示仓库基础信息，Release 区展示失败卡片，同时全局 `RateLimitDialog` 弹出）（`DetailsViewModel.kt:2982-2990`）。
  - `releases` 失败置 `releasesLoadFailed = true`（显示 `ReleasesStatusCard` 重试入口）；`stats`/`readme`/`userProfile`/`reviews`/`revalidateReleases`/`syncLibraryUpdateState` 失败静默返回 `null` 或保留旧值，对应区块隐藏不报错。
- **手动刷新错误**：`refresh()` 捕获 `RefreshException` 更新冷却时间戳（驱动顶栏按钮禁用与倒计时），发送 `DetailsEvent.OnRefreshError` 弹 Toast（注意内层 `refreshRepository` 捕到 `RefreshException` 时仅更新冷却时间戳并继续走直连 GitHub，不立刻弹 Toast，直到 `freshReleases == null` 才发 `RefreshError.UPSTREAM` Toast，`DetailsViewModel.kt:3231-3291`）。
- **下载/安装/翻译/星标错误**：下载错误写入 `downloadError`、安装错误写入 `installError` 并追加 `installLogs`；翻译手动失败写入 `translation.error` 并弹 Toast，自动翻译失败静默忽略（`notifyFailure = false`）；星标失败回滚 `isStarred` 并弹 Toast。
- **子页面错误**：`AboutScreen` 展示 `errorMessage` 与 Retry 文字，但该 Retry `KomiText`（`AboutRoot.kt:134-142`）未绑定 `.clickable`；`WhatsNewScreen` 展示 `errorMessage` 无重试按钮（`WhatsNewRoot.kt:115-126`）；`MarkdownViewerScreen` 展示 `errorMessage` 与可点击 Retry（`MarkdownViewerScreen.kt:109-136`）。

#### 4.5 场景生命周期与注册/注销现状事实（场景 A~H）

- **脱离调用方作用域源点**：`DetailsViewModel.onCleared()` 通过 `appScope.launch` 调 `downloadOrchestrator.downgradeToDeferred(packageKey)`（`DetailsViewModel.kt:2759-2768`）；下载本身由 `DownloadOrchestrator` 后台独立作用域托管；`MarkdownImageTransformer` 的 `probeCache`/`probeMutex` 为进程级静态对象。
- **场景 A（同级切 Tab）**：`DetailsScreen` / `AboutScreen` / `WhatsNewScreen` / `MarkdownViewerScreen` 非独立主 Tab；当以右栏嵌入 4 个主 Tab 时，其生命周期随外层主 Tab 的 `saveState` 保活规则。
- **场景 B（压栈 `Details -> About / WhatsNew / Reviews / Issues / Security / DevProfile / MarkdownViewer`）**：下层 `DetailsViewModel` 仍在回退栈中，其 `loadInitial` / `refresh` / `aboutTranslationJob` / `whatsNewTranslationJob` / `currentDownloadJob` / `observeOrchestratorForDisplay` / `observeInstalledApp` 全部持续存活；仅在 `DetailsScreen` 真正出栈时调用 `onCleared()`。
- **场景 C（宽屏双栏 `AdaptiveDetailPaneContent` 切换选中项）**：右栏通过 `koinViewModel(key = vmKey)` / `aboutKey` / `whatsNewKey` 在外层列表页 `ViewModelStore` 累积实例（`AdaptiveDetailPaneContent.kt:96-176`）。从 App 1 切到 App 2 或点击关闭右栏时，App 1 的 `DetailsViewModel` / `DetailsAboutViewModel` / `DetailsWhatsNewViewModel` **不触发 `onCleared()`**——App 1 的在途加载、翻译、Attestation 校验、直接下载（`installViaExternalApp`/`openAppManager`）、`observeInstalledApp`、`observeOrchestratorForDisplay` 全部继续运行，且 `downgradeToDeferred` 不会触发；不过 App 1 的 Composable 被 `key(args)` 销毁，所以 `DetailsRoot` 的 `rememberIconSeedColor`、冷却定时器 `LaunchedEffect(cooldownUntilMs)` 和 `MarkdownImageTransformer` 的 `LaunchedEffect` 会被取消。
- **场景 D（弹窗开关）**：关闭 `ApkInspectSheet` 不取消正在执行的 `apkInspector.inspectInstalled/inspectFile`（无 Job）；关闭 `LanguagePicker` 无网络请求。
- **场景 E（快切 Release/频道/语言/连点刷新）**：切 Release/频道先取消 `whatsNewTranslationJob`；主详情页切翻译语言取消对应 `aboutTranslationJob`/`whatsNewTranslationJob`；子页 `About`/`WhatsNew`/`MarkdownViewer` 快切翻译语言**不取消前一次翻译**，多请求叠加竞争写回。
- **场景 F（旋转重建）**：`DetailsViewModel` 跨旋转保留，但 `AboutRoot.kt:63-67` 的 `LaunchedEffect(translateTo, state.readmeMarkdown.isNotBlank())` 在传入了 `translateTo` 时会随旋转重建再次调用 `viewModel.translate(translateTo)`（若命中 `TranslationRepositoryImpl` 30min 内存缓存则本地返回，否则重发翻译请求）；`DetailsRoot.kt:173-176` 的 `rememberIconSeedColor` 会随重建重跑 `produceState`。
- **场景 G（Markdown 多图滚动与分块渲染）**：`About.kt` 和 `WhatsNew.kt` 的 `ProgressiveMarkdown` 位于外层 `LazyColumn` 的单个 `item` 内（一次性展开全部 chunk 的 `Column`，而非独立 Lazy 项），图片多时所有图片的 `LaunchedEffect(normalizedLink)` 几乎同时启动，全部涌入静态单锁 `probeMutex` 串行排队发 HEAD 请求，同时全部向 Coil 发起 GET 请求；滚出 `LazyColumn` 视口卸载该 item 时，`LaunchedEffect` 取消（但正在进行的 `probeClient.head` 若被取消会被 `runCatching` 吞掉并缓存为 `Allowed`），Coil `rememberAsyncImagePainter` 取消对应请求。`MarkdownViewerScreen` 按顶层 AST 节点拆分为 `LazyColumn` 多个 `items`，随视口进出创建和取消图片加载。
- **场景 H（长寿命下载 vs 页面绑定任务）**：通过 `installAsset`/`downloadAsset` 入队到 `DownloadOrchestrator` 的下载在页面 `onCleared()` 时**不取消**，仅在 `appScope` 中调用 `downgradeToDeferred`；只有用户点 `PauseDownload`/`DiscardDownload` 才调用 `downloadOrchestrator.cancel`/`discard`。而 `installViaExternalApp` 与 `openAppManager` 的下载绑定在 `currentDownloadJob`（`viewModelScope`），`onCleared()` 时会被取消。

---

### 5. `feature/apps`（已安装应用库、外部应用导入向导与星标选择器）

#### 5.1 具体页面/弹窗/区块与触发场景清单

| 页面/弹窗/区块 | 源码位置 | 触发场景 |
| :--- | :--- | :--- |
| 应用库主屏 (`AppsRoot` / `AppsScreen`) | `feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/AppsRoot.kt:98-566` | 顶层 `AppNavigation.kt:101` 在 App 启动即实例化 `AppsViewModel` 并订阅 `state` 触发 `onStart -> loadApps()` + `observePendingExternalImports()`；每次 `AppsRoot` 宿主 `Lifecycle.Event.ON_RESUME` 触发 `OnLifecycleResume -> autoCheckForUpdatesIfNeeded()`（`AppsRoot.kt:109-119`）；下拉刷新 (`OnRefresh`)；顶栏点击检查更新 (`OnCheckAllForUpdates`)；单应用点击更新 (`OnUpdateApp`) / 全部更新 (`OnUpdateAll`) / 取消全部更新 (`OnCancelUpdateAll`)；进行中下载行的暂停/恢复/重试/丢弃/安装/关闭；待安装项安装/丢弃；切换单应用 `PreReleases` / `UpdateCheck` / 跳过版本 / 取消跳过；搜索过滤/排序规则切换；导入导出 JSON / Obtainium JSON；点击横幅或菜单进入 `ExternalImportScreen` 或 `StarredPickerScreen`。 |
| 应用库弹窗集合（6 个） | `AppsRoot.kt:165-209` | 1) `LinkAppBottomSheet`（手动关联设备应用：加载未追踪设备应用 -> 选中触发智能匹配 `startSmartMatch` -> 输入或选中仓库 URL 校验并拉取最新 Release -> 选资产绑定）；2) `AdvancedAppSettingsBottomSheet`（正则资产过滤 + 回退旧版开关，输入 350ms 防抖调用预览接口）；3) `VariantPickerDialog`（拉取匹配资产列表选择固定变体）；4) `ImportSummarySheet`（JSON 批量导入结果汇总）；5) `PendingUninstallSheet`（确认卸载）；6) `PendingDiscardSheet`（确认丢弃已下载待安装包）。 |
| 外部应用导入向导 (`ExternalImportRoot`) | `feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/import/ExternalImportRoot.kt:48-250` | 进入页面时 `state.onStart` 与 `LaunchedEffect(Unit)` 触发 `startScanIfIdle()`（权限请求后重新触发）；扫描超过 5s 显示 Skip 按钮 (`OnSkipLongScan`)；自动关联汇总页继续或全部撤销 (`OnAutoSummaryUndoAll`)；逐卡片接受/选候选/展开搜索覆盖 (`OnSearchOverrideSubmit`)/跳过/全部跳过/撤销上一步。 |
| 星标应用选择器 (`StarredPickerRoot`) | `feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/starred/StarredPickerRoot.kt:59-286` | 路由 `StarredPickerScreen` 进入：`StarredPickerViewModel.init -> bootstrap()` 同步星标并逐个扫描 Release 是否含 APK；限流时展示 Resume 按钮 (`OnResume`)；本地搜索、排序、显示无 APK 开关；点击条目跳转详情。 |

#### 5.2 精确调用链与协程作用域归属

- **应用库观察与评分拉取（本地 + 出网）**：
  - `AppNavigation` -> `AppsViewModel.init` -> `viewModelScope.launch` -> `downloadOrchestrator.downloads.collect`（长驻下载进度镜像，`AppsViewModel.kt:140-142,1756-1769`）。
  - `AppNavigation` -> `AppsViewModel.state.onStart` -> `loadApps()`（`viewModelScope.launch`，`AppsViewModel.kt:228-291`）-> `SyncInstalledAppsUseCase()` -> `combine(appsRepository.getApps(), tweaksRepository.getAppsSortRule(), TimeZoneChangeSignal.revision).collect` -> 每次仓集合变更调用 `refreshRatings(apps)` -> `ratingsJob = viewModelScope.launch` -> `ReviewsRepositoryImpl.getSummaries(wanted.toList())`（`BackendApiClient` 批量出网，`AppsViewModel.kt:296-318`）；同时启动 `observePendingExternalImports()`（`ExternalImportRepository.pendingCandidateCountFlow()` + DataStore，`AppsViewModel.kt:205-223`）。
- **更新检查（已接入 `UpdateTasks`）**：
  - `OnLifecycleResume` -> `autoCheckForUpdatesIfNeeded()`（受 `AppsUpdateCheckPolicy.shouldAutoCheck` 冷却/退避门控）-> `checkAllForUpdates(userInitiated = false)` -> `viewModelScope.launch` -> `SyncInstalledAppsUseCase()` + `UpdateTasks.checkAll(TaskDemand.NormalProgress, userInitiated = false).await()`（`AppsViewModel.kt:322-376`）。
  - `OnCheckAllForUpdates` -> `checkAllForUpdates(userInitiated = true)` -> `UpdateTasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true).await()`。
  - `OnRefresh` -> `refresh()` -> `viewModelScope.launch` -> `SyncInstalledAppsUseCase()` + `UpdateTasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true).await()`（`AppsViewModel.kt:378-418`）。
  - 单应用切换 Beta / 跳过 / 取消跳过 -> `viewModelScope.launch` -> `InstalledAppsRepository.set...` + `InstalledAppsRepository.checkForUpdates(packageName)` -> `UpdateTasks.checkWindow(packageName, TaskDemand.ForegroundNeeded, userInitiated = false)`（`AppsViewModel.kt:879-943`）。
- **单应用更新与批量全部更新（出网解析 + 长寿命下载编排）**：
  - `updateSingleApp(app)` -> `activeUpdates[pkg] = viewModelScope.launch` (`AppsViewModel.kt:1334-1553`) -> `resolveUpdateTarget`（优先读 DB 缓存的 `latestAsset*`，失败/缺失走 `InstalledAppsRepository.resolveTrackedRelease(packageName)` 出网读 Releases）-> `DownloadOrchestrator.enqueue(DownloadSpec)` -> `waitForOrchestratorReady` 挂起等待结果 -> `SystemInstallSerializer.awaitFreeAndMarkPending` + `Installer.install` -> `downloadOrchestrator.dismiss`。
  - `updateAllApps()` -> `updateAllJob = viewModelScope.launch` (`AppsViewModel.kt:1555-1628`) -> 串行循环 `appsToUpdate`，逐个启动 `updateSingleApp(app, waitForInstallGate = true)` 并 `activeUpdates[pkg]?.join()` + `delay(1000ms)`。
  - `AppsViewModel.onCleared()` -> 取消 `updateAllJob` 与所有 `activeUpdates`，然后在 `appScope.launch` 中对每个在途包调用 `downloadOrchestrator.downgradeToDeferred(packageName)`（`AppsViewModel.kt:2545-2563`）。
- **弹窗内网络调用**：
  - `LinkAppBottomSheet`：`startSmartMatch` -> `smartMatchJob = viewModelScope.launch` -> `ExternalImportRepository.resolveMatches`（`AppsViewModel.kt:2055-2113`）；`validateAndLinkRepo` -> `viewModelScope.launch` -> `AppsRepositoryImpl.fetchRepoInfo`（`BackendApiClient.getRepo` -> 回退 `GitHubClientProvider.client.get("/repos/$owner/$repo")` + `getReleases`；Forgejo 走 `ForgejoApiClient`）+ `AppsRepositoryImpl.getLatestRelease`（`BackendApiClient.getReleases` -> 回退 20s 超时 `GitHubClientProvider.client.get("/repos/$owner/$repo/releases?per_page=10")`）（`AppsViewModel.kt:2225-2382`, `AppsRepositoryImpl.kt:82-264`）。
  - `AdvancedAppSettingsBottomSheet`：`schedulePreviewRefresh`（防抖 350ms）-> `advancedPreviewJob = viewModelScope.launch` -> `InstalledAppsRepository.previewMatchingAssets(...)`（`AppsViewModel.kt:974-1047`）。
  - `VariantPickerDialog`：`openVariantPicker` -> `viewModelScope.launch` -> `InstalledAppsRepository.previewMatchingAssets(...)`（`AppsViewModel.kt:1049-1118`）。
  - JSON 导入：`importAppsFromFile` -> `viewModelScope.launch` -> `AppsRepositoryImpl.importApps` -> 串行循环每条导出记录调用 `fetchRepoInfo(owner, repo)` 并 `linkAppToRepo`（`AppsViewModel.kt:2498-2521`, `AppsRepositoryImpl.kt:468-625`）。
- **外部应用导入向导 (`ExternalImportViewModel`)**：
  - `startScanIfIdle` -> `scanJob = viewModelScope.launch` (`ExternalImportViewModel.kt:215-330`) -> `ExternalImportRepository.runFullScan(includeUnverified = true)` -> `pendingCandidatesFlow().first()` -> `ExternalImportRepository.resolveMatches(candidates)` -> `autoMaterialize(matches)`（逐个串行调 `AppsRepositoryImpl.fetchRepoInfo` + `linkAppToRepo` + `externalImportRepository.linkManually`）。
  - `submitSearchOverride` -> `searchJob = viewModelScope.launch` (`ExternalImportViewModel.kt:381-478`) -> URL 解析或 `ExternalImportRepository.searchRepos(query)`。
  - `pickSuggestion` -> `viewModelScope.launch` -> `materializeAndMark` -> `AppsRepositoryImpl.fetchRepoInfo` + `linkAppToRepo` + `externalImportRepository.linkManually`（`ExternalImportViewModel.kt:538-605,864-915`）。
- **星标选择器 (`StarredPickerViewModel`)**：
  - `init -> bootstrap()` -> `scanJob = viewModelScope.launch` (`StarredPickerViewModel.kt:111-241`) -> `StarredRepository.syncStarredRepos(forceRefresh = false)` -> 读 Room `starredRepository.getAllStarred().first()` + `installedAppsRepository.getAllInstalledApps().first()` -> 串行循环全量星标仓调用 `AppsRepositoryImpl.getLatestRelease(candidate.owner, candidate.name)`。

#### 5.3 并发、去重、缓存与取消现状事实

- **并发与去重**：
  - `AppsViewModel` 的全量检查更新已接入 `UpdateTasks.checkAll`；`updateSingleApp` 用 `activeUpdates: MutableMap<String, Job>` 按包名去重；`updateAllApps` 用 `isUpdatingAll` 防重入并串行更新；`ratingsJob` 每次仓集合变化先取消旧任务，且失败后 5 分钟内不重试（`RATINGS_RETRY_MS`）。
  - `checkAllForUpdates` 与 `refresh` 未保存 `Job` 亦无 ViewModel 层防重入标志（依赖 `UpdateTasks` 内部合并）。
  - `AppsRepositoryImpl.importNative` / `importObtainium`（`486-610`）、`ExternalImportViewModel.autoMaterialize`（`823-858`）、`StarredPickerViewModel.scanReleases`（`198-237`）均为**无并发限制的纯串行 `for`/`forEach` 网络循环**；其中 `AppsRepositoryImpl.importNative` 与 `importObtainium` 的 `catch (e: Exception)`（`526`, `606`）**吞掉了 `CancellationException`**，取消协程时不会立即中止循环而是把后续每条记为 failed。
  - `AppsRepositoryImpl.getLatestRelease`（`82-145`）与 `fetchRepoInfo`（`156-221`）**未读写 `CacheManager`**，每次调用直发后端/GitHub/Forgejo 请求。
- **取消遗漏点**：
  - `AppsViewModel.validateAndLinkRepo`（`2229`）、`openLinkSheet`（`2116`）、`openVariantPicker`（`1063`）均未持有 `Job`，关闭对应弹窗时不取消在途网络调用；`OnBackToAppPicker`（`611-627`）未取消 `smartMatchJob`；`validateAndLinkRepo` 第 2287-2290 行 `getLatestRelease` 失败早退时未把 `isValidatingRepo` 复位为 `false`。
  - `ExternalImportViewModel.toggleCardExpanded`（`192-211`）收起卡片时不取消 `searchJob`（返回后以 `activeSearchPackage` 校验丢弃）。

#### 5.4 状态与错误反向呈现事实

- `AppsViewModel.checkAllForUpdates` 与 `refresh` 收到 `TaskOutcome.Failed`/`Cancelled` 或异常时仅打日志并更新冷却策略，**无页面错误态或 Toast**（`AppsViewModel.kt:348-375,390-417`）。
- 单应用更新遇到 `RateLimitException` 清状态并弹 `ShowError` Toast；`NoReleaseFoundException` 置 `Idle` 并弹 Toast；其他失败置行级 `UpdateState.Error(msg)` 并弹 Toast；下载编排器失败通过 `observeOrchestratorDownloads` 同步为行级 `UpdateState.Error`（`AppsViewModel.kt:1441-1546,1813-1829`）。
- `LinkAppBottomSheet` 校验失败显示 `repoValidationError` 内联文本（含 404/限流/通用错误）；`AdvancedAppSettingsBottomSheet` 预览失败显示 `AdvancedPreviewMessage.PreviewFailed`；`VariantPickerDialog` 失败显示 `VariantPickerError`；`ImportSummarySheet` 分桶展示 imported/skipped/notInstalled/nonGitHub/failed 明细。
- `ExternalImportViewModel` 扫描异常回退 `ImportPhase.Idle` 并弹 `ShowError` Toast；单条关联失败弹网络错误 Toast；搜索覆盖失败显示 `searchError`。
- `StarredPickerViewModel` 遇 `RateLimitException` 停止循环、置 `rateLimited = true` 显示错误文案与 Resume 按钮（`StarredPickerRoot.kt:162-186`）；单个仓库普通异常静默跳过仅递增 `scanProgress`；未登录展示 `Phase.Empty` 提示需要登录。

#### 5.5 场景生命周期与注册/注销现状事实（场景 A~H）

- **脱离调用方/顶层常驻作用域**：
  - `AppsViewModel` 在 `AppNavigation.kt:101` 提升至根 Activity/App 级 `ViewModelStoreOwner`，**冷启动即创建且永不因切 Tab 或出栈触发 `onCleared()`**（直到整个 Activity 销毁退出）。
  - `AppsViewModel.onCleared()` 通过 `appScope.launch` 对活跃下载执行 `downgradeToDeferred`。
- **场景 A（同级切 Tab）**：切离 Apps Tab 时，`AppsRoot` 的 `DisposableEffect(lifecycleOwner)` 注销 `ON_RESUME` 监听；但顶层 `AppsViewModel` 仍在运行，所有 `loadApps` 监听、`observeOrchestratorDownloads`、`checkAllForUpdates`、`updateSingleApp`/`updateAllApps` 均继续运行。切回 Apps Tab 时 `DisposableEffect` 重新挂载，因宿主 Activity 早已处于 `RESUMED` 状态，Lifecycle 会立刻向新注册的 `LifecycleEventObserver` 补发一次 `ON_RESUME` 事件，进而立即触发 `OnLifecycleResume -> autoCheckForUpdatesIfNeeded()`（受冷却策略约束）。
- **场景 B（压栈遮挡 `Apps -> Details / ExternalImport / StarredPicker`）**：
  - `AppsViewModel` 在顶层持续存活；返回 `AppsScreen` 时 `AppsRoot` 重新进入组合并再次注册 `LifecycleEventObserver` 触发 `ON_RESUME -> autoCheckForUpdatesIfNeeded()`。
  - 从 `StarredPickerScreen` 压栈进 `DetailsScreen` 时，`StarredPickerViewModel` 仍在回退栈存活，其串行 `scanJob` 继续逐仓扫描 Releases；仅当退出 `StarredPickerScreen` 出栈时 `viewModelScope` 才取消 `scanJob`。
  - 从 `ExternalImportScreen` 压栈进 `DetailsScreen` 时，`ExternalImportViewModel` 存活；退出出栈时 `viewModelScope` 取消 `scanJob`/`searchJob`/`skipRevealJob`。
- **场景 C（宽屏双栏切换右侧 Details）**：在 `AppsScreen` 右栏切不同 App 时，右栏 `DetailsViewModel` 累积于 `AppsScreen` 的 `NavBackStackEntry.viewModelStore`（不销毁）。
- **场景 D（弹窗开关）**：`AdvancedAppSettingsBottomSheet` 关闭取消 `advancedPreviewJob`；`LinkAppBottomSheet` 关闭取消 `smartMatchJob` 但**不取消** `validateAndLinkRepo`/`openLinkSheet`；`VariantPickerDialog` 关闭**不取消** `openVariantPicker`；JSON 导入无弹窗取消按钮且循环内吞 `CancellationException`。
- **场景 E（快切筛选/连点刷新/输入正则）**：`AdvancedAppSettingsBottomSheet` 正则输入有 350ms 防抖并取消旧 `advancedPreviewJob`；`ExternalImport` 搜索覆盖取消旧 `searchJob`；`AppsViewModel` 连点刷新/检查更新依赖 `UpdateTasks` 内部去重。
- **场景 F（旋转/跨越 1080dp 单双栏断点）**：`AppsRoot` 重建时 `DisposableEffect(lifecycleOwner)` 重新绑定并收到一次 `ON_RESUME`，触发 `autoCheckForUpdatesIfNeeded()`（受冷却窗口保护）；`ExternalImportRoot.kt:84-88` 的 `LaunchedEffect(Unit)` 有 `if (state.phase == ImportPhase.Idle)` 守卫（扫描进行中/已完成时不重扫，但若之前扫描失败回退到了 `ImportPhase.Idle`，旋转重建会立即自动重扫）。
- **场景 G（快滚应用列表）**：`LibraryAppRow` 使用 `InstalledAppIcon`（本地图标加载）或 `GitHubStoreImage`（Coil 随组合取消）。
- **场景 H（长寿命下载与后台更新检查）**：下载交由 `DownloadOrchestrator`，应用库页面切换或退出均不中断下载，用户显式点 Pause/Discard/CancelUpdateAll 才发 `cancel`/`discard`；更新检查走 `UpdateTasks`，`AppsViewModel` 退出后 `UpdateTasks` 内部行为见 Part B。

---

### 6. `feature/auth`

#### 6.1 页面、弹窗、区块与触发场景清单
- **主认证页**：`AuthenticationRoot` / `AuthenticationScreen`（`feature/auth/presentation/src/commonMain/kotlin/zed/rainxch/auth/presentation/AuthenticationRoot.kt:71-232`）
  - 生命周期钩子：`LifecycleEventEffect(Lifecycle.Event.ON_RESUME)`（`AuthenticationRoot.kt:114-121`）在页面恢复前台时派发 `AuthenticationAction.OnResumed`，触发设备流轮询尝试与登录状态检查。
  - 按 `AuthLoginState` 渲染 5 种视图状态：`LoggedOut`（点击主按钮触发 `StartWebAuth` 启动浏览器 PKCE OAuth；备选入口触发 `StartLogin` 启动 Device Flow；备选入口触发 `OpenPatSheet` 打开 PAT 输入弹窗）、`DevicePrompt`（展示 `userCode` 与倒计时，提供复制并打开验证页与手动 `PollNow`）、`Pending`（浏览器授权等待态，提供取消 `CancelWebAuth` / 重试 / 切回 Device Flow）、`LoggedIn`（触发 `OnLoginSuccess` 导航回调）、`Error`（展示错误信息与重试按钮）。
- **PAT 登录弹窗**：`PatSignInSheet`（`AuthenticationRoot.kt:222-229,706-787`）
  - 仅在 `state.isPatSheetVisible == true` 时挂载；输入 Personal Access Token 后点击提交触发 `AuthenticationAction.SubmitPat`，`isPatSubmitting == true` 时屏蔽外部点击关闭与取消按钮。

#### 6.2 精确调用链与协程作用域归属
1. **Token 流监听（绑定全局作用域且未取消）**：
   - `AuthenticationViewModel.state.onStart`（`feature/auth/presentation/src/commonMain/kotlin/zed/rainxch/auth/presentation/AuthenticationViewModel.kt:62-84`）-> `scope.launch { authenticationRepository.accessTokenFlow.collect { ... } }`（`AuthenticationViewModel.kt:67-81`）。
   - 该 `scope: CoroutineScope` 参数在 `AuthenticationViewModel.kt:43` 构造函数中注入；DI 绑定 `composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/di/ViewModelsModule.kt:46`（`viewModelOf(::AuthenticationViewModel)`）为其注入 `core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:94-98` 定义的 Koin 单例 `CoroutineScope(Dispatchers.IO + SupervisorJob())`（全局 `appScope`）。
   - 该 `scope.launch` 未保存 `Job` 引用，且 `AuthenticationViewModel.onCleared()`（`AuthenticationViewModel.kt:711-715`）未取消它。
2. **Web OAuth (PKCE) 注册与回调消费链路**：
   - `AuthenticationAction.StartWebAuth` -> `AuthenticationViewModel.startWebAuth()`（`AuthenticationViewModel.kt:252-294`，运行于 `viewModelScope.launch`，无 `Job` 字段，有 `isWebAuthInFlight` 布尔门控）-> `AuthenticationRepositoryImpl.registerWebAuth()`（`feature/auth/data/src/commonMain/kotlin/zed/rainxch/auth/data/repository/AuthenticationRepositoryImpl.kt:335-351`，`Dispatchers.IO`）-> `WebAuthApi.register()`（`feature/auth/data/src/commonMain/kotlin/zed/rainxch/auth/data/network/WebAuthApi.kt`：`POST $WEB_ORIGIN/auth/register`，复用 `GitHubAuthApi.http`）-> 写 `savedStateHandle[KEY_WEB_AUTH_STATE]` -> 调 `browserHelper.openUrl` -> 启动 `webAuthWatchdogJob`（`AuthenticationViewModel.kt:377-393`，`viewModelScope.launch`，`delay(660_000L)` 超时复位）。
   - 浏览器回跳 DeepLink 经 `HandleDesktopToolbarDeeplinks` / Android Intent 写入单例 `AuthDeepLinkBus`（`MutableSharedFlow(replay = 1)`，`feature/auth/presentation/src/commonMain/kotlin/zed/rainxch/auth/presentation/AuthDeepLinkBus.kt:9-27`）-> `AuthenticationViewModel.observeAuthDeepLinks()`（`AuthenticationViewModel.kt:234-250`，`viewModelScope.launch`）-> `consumeAuthHandoff()`（`AuthenticationViewModel.kt:296-348`，`viewModelScope.launch`）-> `WebAuthApi.consumeHandoff()`（`POST $BACKEND_ORIGIN/v1/oauth/handoff/$handoffId`）-> `AuthenticationRepositoryImpl.saveTokenWithVerification()`（`AuthenticationRepositoryImpl.kt:240-266`，最多重试 5 次写入并校验 `TokenStore`）。
3. **Device Flow 发起与轮询链路**：
   - `AuthenticationAction.StartLogin` -> `AuthenticationViewModel.startLogin()`（`AuthenticationViewModel.kt:478-534`，`viewModelScope.launch`，无 `Job` 字段且无防重入）-> `AuthenticationRepositoryImpl.startDeviceFlow()`（`AuthenticationRepositoryImpl.kt:43-91`）：优先调 `GitHubAuthApi.startDeviceFlowViaBackend()`（`POST $BACKEND_ORIGIN/v1/auth/device/start`，10s 超时）；遇到基础设施错误或 HTTP 429 时回退直连 `GitHubAuthApi.startDeviceFlowDirect()`（`POST https://github.com/login/device/code`，外包 `withRetry(maxAttempts = 3)` 且底层 `HttpClient` 安装 `HttpRequestRetry` 重试 2 次）-> 写入 `savedStateHandle` -> 启动 `countdownJob`（`AuthenticationViewModel.kt:423-447`，每 1s 递减）与 `pollingJob`（`AuthenticationViewModel.kt:536-556`，循环 `delay(pollingIntervalMs)` + `doPoll()`）。
   - `AuthenticationAction.PollNow`（`forcePollNow`，`AuthenticationViewModel.kt:461-476`，2s 间隔门控）与 `AuthenticationAction.OnResumed`（`tryPollIfReady`，`AuthenticationViewModel.kt:449-459`）会调用 `startPolling()` 并额外启动独立的 `pollOnce()`（`AuthenticationViewModel.kt:558-563`，`viewModelScope.launch`，无 `Job` 字段）-> `doPoll()` -> `AuthenticationRepositoryImpl.pollDeviceTokenOnce()`（`AuthenticationRepositoryImpl.kt:268-292`）：优先 `POST $BACKEND_ORIGIN/v1/auth/device/poll`，遇到基础设施错误后在本次实例内永久升级为 `AuthPath.Direct` 调用 `POST https://github.com/login/oauth/access_token`。
4. **PAT 登录与校验链路**：
   - `AuthenticationAction.SubmitPat` -> `AuthenticationViewModel.submitPat()`（`AuthenticationViewModel.kt:194-232`，`patSubmissionJob = viewModelScope.launch`，有 `isPatSubmitting` 门控）-> `AuthenticationRepositoryImpl.signInWithPat()`（`AuthenticationRepositoryImpl.kt:376-426`）：格式校验（`ghp_` / `github_pat_`，长度 >= 20）-> `GitHubAuthApi.validatePersonalAccessToken()`（`GET https://api.github.com/user`，使用独立 `validationHttp`，10s 超时；401/403/4xx 拒接，网络不可达时乐观保存）-> `saveTokenWithVerification()`。
5. **代理变更底层常驻监听**：
   - `GitHubAuthApi`（`feature/auth/data/src/commonMain/kotlin/zed/rainxch/auth/data/network/GitHubAuthApi.kt:42,67`）在注入的全局 `appScope` 上永久 `collect` `proxyConfigFlow`，变更时 `close()` 旧的 `currentHttp` 与 `currentValidationHttp` 并重建客户端。

#### 6.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与防重入**：
  - `startWebAuth` 有 `isWebAuthInFlight` 门控，无 `Job` 取消机制；
  - `startLogin` 无 `Job` 字段且无防重入标记，连续点击会并发发起多轮设备码申请；
  - `forcePollNow` / `OnResumed` 触发的 `pollOnce()` 未保存 `Job`，可与 `pollingJob` 周期轮询重叠并发执行；
  - `submitPat` 保存了 `patSubmissionJob` 且有 `isPatSubmitting` 门控，`DismissPatSheet`（`AuthenticationViewModel.kt:145-156`）会显式 `patSubmissionJob?.cancel()`。
- **取消异常吞噬事实**：`GitHubAuthApi.pollDeviceTokenDirect`（`GitHubAuthApi.kt:199-201`）与 `GitHubAuthApi.pollDeviceTokenViaBackend`（`GitHubAuthApi.kt:303-305`）中的 `catch (e: Exception) { Result.failure(e) }` 未单独重抛 `CancellationException`。
- **缓存与状态持久化**：设备码状态与 Web OAuth 状态写入 `SavedStateHandle`（`KEY_DEVICE_CODE`、`KEY_WEB_AUTH_STATE`）；访问令牌经 `TokenStore` 持久化。

#### 6.4 状态与错误反向呈现事实
- 认证接口均不走主 `GitHubClientProvider`（无全局 `RateLimitDialog` / `SessionExpiredDialog` 触发）。
- Web OAuth、Device Flow 错误写入 `AuthenticationState.loginState = AuthLoginState.Error(message)` 在主页面展示；PAT 格式或 401/403 校验失败写入 `patErrorMessage` 在 `PatSignInSheet` 底部内联展示；Web OAuth 回调超时（660s）由 `webAuthWatchdogJob` 写入错误态。

#### 6.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：
  1. `AuthenticationViewModel.kt:43,67-81` 在全局 `appScope` 启动永久 `accessTokenFlow.collect` 且 `onCleared()` 不取消，每次进入并离开认证页后，该收集协程均在全局 `appScope` 中持续存活并继续持有已清除 ViewModel 的 `_state`/`_events` 引用；
  2. `GitHubAuthApi.kt:42,67` 在全局 `appScope` 常驻监听 `proxyConfigFlow`。
- **场景 A（切 Tab）**：认证页为独立全屏栈页面（非 BottomNav Tab），不涉及 Tab 切换；登录成功且前页非 `ReviewsScreen` 时，`AppNavigation.kt:785-789` 执行 `popUpTo(0) { inclusive = true }` 清空整个返回栈。
- **场景 B（压栈遮挡 / 切外部浏览器再返回）**：Web OAuth 或 Device Flow 跳转到系统浏览器时，当前页进入 `ON_STOP` 但未出栈，`viewModelScope`、`countdownJob`、`pollingJob`、`webAuthWatchdogJob` 保持存活；返回前台触发 `ON_RESUME -> OnResumed -> tryPollIfReady()`。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（认证页全屏独立渲染）。
- **场景 D（Dialog/BottomSheet 开关）**：`PatSignInSheet` 处于 `isPatSubmitting == true` 时拦截关闭；非提交态关闭触发 `DismissPatSheet` 并显式取消 `patSubmissionJob`。
- **场景 E（快速操作/重试）**：连点 `StartLogin` 无防重入并发起多轮 `startDeviceFlow`；每 2s 内连点 `PollNow` 被间隔防抖拦截，超 2s 后启动的 `pollOnce()` 不取消正在进行中的轮询请求。
- **场景 F（旋转重建/进程恢复）**：`AuthenticationViewModel.restoreFromSavedState()`（`AuthenticationViewModel.kt:666-709`）在重建后若 `SavedStateHandle` 中的 `KEY_DEVICE_CODE` 未过期，自动重启 `countdownJob`、`pollingJob` 并立即触发 `pollOnce()`。
- **场景 G（列表快滚与多图）**：无列表与远程图片加载。
- **场景 H（长寿命 vs 页面绑定）**：`onCleared()`（`AuthenticationViewModel.kt:711-715`）显式取消 `countdownJob`/`pollingJob`，其余 `viewModelScope` 协程随 VM 销毁取消；唯独 `scope.launch { accessTokenFlow.collect }` 绑定在全局 `appScope` 永不注销。

---

### 7. `feature/starred`

#### 7.1 页面、弹窗、区块与触发场景清单
- **星标仓库页**：`StarredReposRoot` / `StarredReposScreen`（`feature/starred/presentation/src/commonMain/kotlin/zed/rainxch/starred/presentation/StarredReposRoot.kt:67-277`）
  - 未登录视图：展示空态与“Sign in”按钮（导航至 `AuthenticationScreen`）。
  - 已登录视图：包含 `PullToRefreshBox`（下拉刷新触发 `StarredReposAction.OnRefresh`）、本地搜索输入框（`OnSearchQueryChange`）、排序下拉菜单（`OnSortRuleSelected`）、`NotInstallableHint` 开关（切换 `showAllStarred`）、`LazyVerticalStaggeredGrid` 仓库卡片网格（含 `GitHubStoreImage` 加载头像、收藏按钮 `OnToggleFavorite`、跳转详情或开发者主页），以及底部悬浮错误条（带 `OnRetry` 与关闭按钮）和空态重试按钮。

#### 7.2 精确调用链与协程作用域归属
1. **初始化鉴权与本地订阅**：
   - `StarredReposViewModel.state.onStart`（`feature/starred/presentation/src/commonMain/kotlin/zed/rainxch/starred/presentation/StarredReposViewModel.kt:43-62`，`SharingStarted.WhileSubscribed(5_000L)`）-> `checkAuthAndLoad()`（`StarredReposViewModel.kt:95-106`，`viewModelScope.launch`）读取 `authenticationState`；若已登录并行调用：
     - `loadStarredRepos()`（`StarredReposViewModel.kt:108-142`，`viewModelScope.launch`）：`combine` Room `StarredRepoDao.getAllStarredRepos()`、Room `FavoriteRepoDao.getAllFavoriteIds()`、DataStore `getStarredSortRule()` 与 `UserSessionRepository.getUser()`（当内存/缓存未命中时触发 `GET /user` 出网）。
     - `syncIfNeeded()`（`StarredReposViewModel.kt:162-172`，`viewModelScope.launch`）：对比距上次同步时间是否超过 `SYNC_THRESHOLD_MS`（24 小时），超过则调用 `syncStarredRepos(forceRefresh = false)`。
2. **全量星标同步与 Release 并发扫描链路**：
   - `syncStarredRepos(forceRefresh)`（`StarredReposViewModel.kt:174-203`，`viewModelScope.launch`，无 `Job` 字段、无防重入判断）-> `StarredRepositoryImpl.syncStarredRepos()`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/StarredRepositoryImpl.kt:198-288`，`Dispatchers.IO`）：
     - 阶段 1：串行 `while` 翻页请求 `GitHubClientProvider.client.get("/user/starred?per_page=100&page=N")` 拉取用户全部星标仓库；
     - 阶段 2：在 `coroutineScope` 内对全部星标仓库发起并发 `async` + `Semaphore(25)`，逐仓调用 `checkForValidAssets()`（优先 `BackendApiClient.getReleases(perPage = 10)`，遇到基础设施错误回退 `GitHubClientProvider.client.get("/repos/$owner/$repo/releases?per_page=10")`）；
     - 阶段 3：调用 `starredRepoDao.replaceAllStarred(...)` 全量覆写 Room 缓存并记录同步时间戳。
3. **收藏切换与排序写入**：`OnToggleFavorite` / `OnSortRuleSelected` 在 `viewModelScope.launch` 中纯本地写入 Room `FavoriteRepoDao` 与 DataStore。

#### 7.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与防重入**：`syncStarredRepos` 未保存 `Job` 引用且未校验 `isRefreshing` / `isSyncing`，快速重复下拉刷新或连点底部错误条 Retry 会并发启动多轮全量翻页 + 25 并发 Release 扫描，最后完成的轮次覆写 Room。
- **缓存**：Room `StarredRepoDao` 持久化缓存 + 24 小时同步间隔阈值（`SYNC_THRESHOLD_MS`）。
- **取消**：全部任务挂在 `viewModelScope`，出栈时自动取消，无全局 `appScope` 脱离调用。

#### 7.4 状态与错误反向呈现事实
- `StarredRepositoryImpl` 直接调用 `GitHubClientProvider.client.get`（未包装 `executeRequest`），Ktor 拦截器在 403/429 时抛出 `RateLimitException` 并更新全局 `RateLimitHandler`（可弹出全局 `RateLimitDialog`），同时被 `syncStarredRepos` 捕获并转为 `Result.failure`。
- ViewModel 将失败原因写入 `StarredReposState.errorMessage`，在无数据时展示空态 + Retry，在已有缓存列表时展示底部悬浮错误条（带 Retry 与关闭）。

#### 7.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无。
- **场景 A（切 Tab）**：非独立主 Tab（从 `Profile` 压栈进入），不触发 Tab `saveState/restoreState`。
- **场景 B（压栈遮挡 `Starred -> Details / DevProfile`）**：压栈跳转详情页期间 `StarredReposViewModel` 保留在 NavBackStackEntry 中不销毁，正在运行的 25 并发全量星标同步继续在后台跑完并写入 Room；仅当用户返回出栈时随 `viewModelScope` 取消。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：仅有本地排序 DropdownMenu，无网络请求弹窗。
- **场景 E（快切筛选/连点刷新）**：搜索、排序与 `showAllStarred` 均为内存同步过滤排序；连点刷新/Retry 无防重入，会叠加多轮全量网络扫描。
- **场景 F（旋转重建/跨越断点）**：`StarredReposViewModel` 在配置变更重建时存活，5 秒 `WhileSubscribed` 窗口内 `state` 不断流，不重新触发 `checkAuthAndLoad`；跨 24h 重进会触发增量全量重同步。
- **场景 G（StaggeredGrid 快滚与多图）**：卡片内通过 `GitHubStoreImage` 加载作者头像，由 Coil 随 Composable 退出组合取消。
- **场景 H（长寿命 vs 页面绑定）**：全量星标同步未做应用级托管，完全绑定页面 `viewModelScope`，用户中途退出页面则同步立即中止且未写入 Room。

---

### 8. `feature/favourites`

#### 8.1 页面、弹窗、区块与触发场景清单
- **本地收藏列表页**：`FavouritesRoot` / `FavouritesScreen`（`feature/favourites/presentation/src/commonMain/kotlin/zed/rainxch/favourites/presentation/FavouritesRoot.kt:51-254`）
  - 含 TopBar（含跳转 `ImportStarsScreen` 的导入按钮）、本地搜索框、排序规则下拉菜单、`LazyVerticalStaggeredGrid` 收藏卡片（含 `GitHubStoreImage` 加载头像、取消收藏按钮、点击跳转详情或开发者主页）。
- **按用户名导入公开星标页**：`ImportStarsRoot` / `ImportStarsScreen`（`feature/favourites/presentation/src/commonMain/kotlin/zed/rainxch/favourites/presentation/import/ImportStarsRoot.kt:59-310`）
  - 两阶段界面：`UsernameInputPanel`（输入任意 GitHub 用户名 + 点击 `OnImportClick` 发起扫描，展示扫描进度或内联红色错误文案）与 `ResultsPanel`（扫描结果列表，支持本地搜索过滤、单条勾选加入/移除收藏、顶部 `OnAddAll` 批量加入收藏、点击 `OnResetImport` 重置回输入面板）。

#### 8.2 精确调用链与协程作用域归属
1. **`FavouritesViewModel`（`feature/favourites/presentation/src/commonMain/kotlin/zed/rainxch/favourites/presentation/FavouritesViewModel.kt:27-163`）**：
   - `state.onStart`（`WhileSubscribed(5_000L)`）-> `loadFavouriteRepos()`（`FavouritesViewModel.kt:68-98`，`viewModelScope.launch`）：`combine` Room `FavoriteRepoDao.getAllFavorites()`、DataStore `getFavouritesSortRule()`、`TimeZoneChangeSignal.revision` 与 `UserSessionRepository.getUser()`（唯一潜在出网点：当用户资料缓存未命中时发起 `GET /user`）。`FavouritesState.isLoading` 默认值为 `false`（`feature/favourites/presentation/src/commonMain/kotlin/zed/rainxch/favourites/presentation/FavouritesState.kt:11`）。
   - `OnToggleFavorite` / `OnSortRuleSelected`：在 `viewModelScope.launch` 内纯本地写 Room / DataStore。
2. **`ImportStarsViewModel`（`feature/favourites/presentation/src/commonMain/kotlin/zed/rainxch/favourites/presentation/import/ImportStarsViewModel.kt:29-279`）**：
   - `ImportStarsAction.OnImportClick` -> `importByUsername()`（`ImportStarsViewModel.kt:127-194`）：显式 `importJob?.cancel(); importJob = viewModelScope.launch` -> 先读 `favouritesRepository.getAllFavorites().first()` -> 调 `StarredRepositoryImpl.fetchStarredForUsername(username)`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/StarredRepositoryImpl.kt:101-188`，`Dispatchers.IO`）：
     - 阶段 1：串行翻页请求 `GitHubClientProvider.client.get("/users/$sanitized/starred?per_page=100&page=N")`；
     - 阶段 2：`coroutineScope` 内全量并发 `async` + `Semaphore(25)` 调用 `checkForValidAssets(..., ::matchesAnyPlatform)`（先 `BackendApiClient.getReleases(perPage = 10)`，失败回退 `GitHubClientProvider.client.get("/repos/$owner/$repo/releases?per_page=10")`），仅保留含任意平台可安装资产的仓库返回。
   - `ImportStarsAction.OnAddAll`（`ImportStarsViewModel.kt:231-278`）：在 `viewModelScope.launch` 内串行循环逐条写入 Room `favouritesRepository.toggleFavorite(...)`（期间 `isBulkAdding = true` 禁用按钮）。
   - `ImportStarsAction.OnResetImport`（`ImportStarsViewModel.kt:82-95`）：显式执行 `importJob?.cancel()` 并清空结果回到输入面板。

#### 8.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与取消**：`ImportStarsViewModel.importByUsername` 采用 `importJob?.cancel()` 实现单活替换，且 `ImportStarsViewModel.kt:152-156,184` 包含 `ensureActive()` 检查并重抛 `CancellationException`；重置或页面出栈时在途的 25 并发 Release 扫描立即随 `Job`/`viewModelScope` 取消。
- **缓存**：收藏列表持久化于 Room `FavoriteRepoDao`；`ImportStarsScreen` 扫描结果仅存于 ViewModel 内存态，无持久化缓存。

#### 8.4 状态与错误反向呈现事实
- `FavouritesScreen` 无页面级错误态 UI。
- `ImportStarsScreen` 将扫描失败原因映射后写入 `ImportStarsState.errorMessage` 在 `UsernameInputPanel` 内联红色文本展示（区分 HTTP 404 用户未找到与 403 限流）；若底层触发 `RateLimitException`，同步更新全局 `RateLimitHandler` 触发全局 `RateLimitDialog`。

#### 8.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无。
- **场景 A（切 Tab / Desktop DeepLink 切页）**：从 Profile 压栈进入 `FavouritesScreen` 时按普通入栈管理（返回即销毁）；但通过桌面端菜单 DeepLink `githubstore://favourites`（`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/utils/HandleDesktopToolbarDeeplinks.kt:112-120`）进入时使用 `popUpTo(ExploreScreen) { saveState = true }; restoreState = true`，切往其他主 Tab 时 `FavouritesViewModel` 随保存状态存活。
- **场景 B（压栈遮挡 `Favourites -> ImportStars / Details`）**：`FavouritesScreen` 进入 `ImportStarsScreen` 或 `DetailsScreen` 期间 `FavouritesViewModel` 保持存活并持续监听 Room `FavoriteRepoDao` 变更，返回即见最新收藏状态。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：无弹窗网络请求。
- **场景 E（快速切换/重试）**：`ImportStarsViewModel` 连点导入会取消旧 `importJob` 重启新扫描；`OnAddAll` 有 `isBulkAdding` 门控防重入。
- **场景 F（旋转重建/跨越断点）**：两个 ViewModel 在配置重建期间均保留状态与在途扫描任务。
- **场景 G（StaggeredGrid 快滚与多图）**：卡片作者头像通过 `GitHubStoreImage` 加载，随列表项退出组合取消。
- **场景 H（长寿命 vs 页面绑定）**：用户名星标导入扫描与批量落库均绑定于 `ImportStarsViewModel.viewModelScope`，退出页面即中止。

---

### 9. `feature/recently-viewed`

#### 9.1 页面、弹窗、区块与触发场景清单
- **最近浏览页**：`RecentlyViewedRoot` / `RecentlyViewedScreen`（`feature/recently-viewed/presentation/src/commonMain/kotlin/zed/rainxch/recentlyviewed/presentation/RecentlyViewedRoot.kt:33-137`）
  - 含 Compact TopBar（仅返回按钮，界面未暴露 `OnClearAllHistory` 触发按钮）与 `LazyVerticalStaggeredGrid` 卡片网格（`RecentlyViewedItem`，`feature/recently-viewed/presentation/src/commonMain/kotlin/zed/rainxch/recentlyviewed/presentation/components/RecentlyViewedItem.kt:44-165`）。
  - 卡片交互：点击卡片进入 `DetailsScreen`（`OnRepositoryClick`）、点击作者行进入 `DeveloperProfileScreen`（`OnDeveloperProfileClick`）、点击右上角关闭图标移除该历史记录（`OnRemoveFromHistory`）。

#### 9.2 精确调用链与协程作用域归属
- **列表订阅链路**：`RecentlyViewedViewModel.state.onStart`（`feature/recently-viewed/presentation/src/commonMain/kotlin/zed/rainxch/recentlyviewed/presentation/RecentlyViewedViewModel.kt:26-37`，`WhileSubscribed(5_000L)`）-> `loadRecentlyViewed()`（`RecentlyViewedViewModel.kt:39-53`，`viewModelScope.launch`）-> `combine(seenReposRepository.getAllSeenRepos(), TimeZoneChangeSignal.revision)` -> `SeenReposRepositoryImpl.getAllSeenRepos()`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/SeenReposRepositoryImpl.kt:20-23`）-> Room `SeenRepoDao.getAllSeenRepos()`，经 `.flowOn(Dispatchers.Default)` 映射为 UI 模型。
- **删除/清空链路**：`OnRemoveFromHistory`（`RecentlyViewedViewModel.kt:63-67`）-> `viewModelScope.launch` -> `SeenReposRepositoryImpl.removeFromHistory()` -> `SeenRepoDao.deleteById()`；`OnClearAllHistory`（`RecentlyViewedViewModel.kt:69-73`）-> `SeenReposRepositoryImpl.clearAll()` -> `SeenRepoDao.clearAll()`。
- **图片加载**：仅 `RecentlyViewedItem.kt:70-76` 通过 `GitHubStoreImage` 加载 `repo.repoOwnerAvatarUrl`；模块自身无任何 API 网络请求。

#### 9.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与缓存**：全链路为 Room 本地 Flow 观察与单条删除；`RecentlyViewedState.isLoading` 默认为 `false`（`RecentlyViewedState.kt:9`）且从未被置为 `true`；无并发竞态或网络重试逻辑。

#### 9.4 状态与错误反向呈现事实
- 无网络错误来源，亦无错误 UI 状态字段或弹窗呈现。

#### 9.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无。
- **场景 A（切 Tab）**：非独立主 Tab（从 `Profile` 压栈进入）。
- **场景 B（压栈遮挡）**：压栈进入 `Details` 或 `DeveloperProfile` 时 `RecentlyViewedViewModel` 存活，Room 变更实时回流；出栈即随 `viewModelScope` 注销收集器。
- **场景 C/D/E/F（双栏/弹窗/快切/重建）**：无双栏、无弹窗、无网络刷新；配置重建时 Room 订阅在 5 秒窗口内无缝保持。
- **场景 G（StaggeredGrid 快滚与多图）**：卡片作者头像经 Coil (`GitHubStoreImage`) 按可见性加载与取消。
- **场景 H（长寿命 vs 页面绑定）**：纯页面绑定本地观察，无跨页长寿命任务。

---

### 10. `feature/dev-profile`

#### 10.1 页面、弹窗、区块与触发场景清单
- **开发者主页**：`DeveloperProfileRoot` / `DeveloperProfileScreen`（`feature/dev-profile/presentation/src/commonMain/kotlin/zed/rainxch/devprofile/presentation/DeveloperProfileRoot.kt:59-376`）
  - TopBar（`DevProfileTopbar`，`314-336`）：展示用户名，加载完 profile 后右侧显示外部浏览器打开按钮（`OnOpenLink`）。
  - 主体 `LazyColumn`（`143-222`）：
    1. `ProfileInfoCard`（`components/ProfileInfoCard.kt:57-125`）：`GitHubStoreImage` 头像、名称、组织标识、可点击 `@mention` 的 Bio（点击触发 `OnNavigateToUser` 跳转另一开发者主页）、仓数/粉丝/关注指标条；
    2. `ContributionCalendarCard`（仅非组织账号渲染，`156-163`）：近一年 GitHub 贡献热力图；
    3. `IdentityRailCard`（`ProfileInfoCard.kt:240-301`）：公司（`@org` 可点击跳开发者主页）、地点、博客链接、Twitter 链接；
    4. `FilterSortControls`（`172-181`）：搜索框（`OnSearchQueryChange`）、4 种过滤条件（`WITH_RELEASES` / `WITH_INSTALLABLE` / `INSTALLED` / `FAVORITES`，默认 `WITH_RELEASES`）、3 种排序（`UPDATED` / `STARS` / `NAME`）；
    5. `DeveloperRepoItem` 仓库列表（`206-220`）：点击进 `DetailsScreen`、点击收藏图标触发本地 `OnToggleFavorite`。
  - 错误态区域：`profile == null` 时居中渲染全屏 `ErrorContent` 带 Retry 按钮（`127-133,339-376`）；`profile != null` 时渲染底部悬浮错误条带 Retry 与关闭按钮（`227-270`）。

#### 10.2 精确调用链与协程作用域归属
1. **开发者资料 + 贡献日历 + 仓库 Release 全量扫描链路**：
   - `DeveloperProfileViewModel.state.onStart`（`feature/dev-profile/presentation/src/commonMain/kotlin/zed/rainxch/devprofile/presentation/DeveloperProfileViewModel.kt:35-46`，`WhileSubscribed(5_000L)`）或 `OnRetry`（`265-267`）-> `loadDeveloperData()`（`DeveloperProfileViewModel.kt:48-124`，`viewModelScope.launch`，无 `Job` 字段）：
     - **步骤 1（拉取资料）**：`DeveloperProfileRepositoryImpl.getDeveloperProfile(username)`（`feature/dev-profile/data/src/commonMain/kotlin/zed/rainxch/devprofile/data/repository/DeveloperProfileRepositoryImpl.kt:51-81`，`Dispatchers.IO`）：优先 `BackendApiClient.getUser(username)`，遇基础设施错误回退 `GitHubClientProvider.client.get("/users/$username")`（遇 `RateLimitException` 直接重抛）。
     - **步骤 2（并行拉取贡献日历，仅非组织账号）**：资料成功后触发 `loadContributions()`（`DeveloperProfileViewModel.kt:126-141`，独立 `viewModelScope.launch`，无 `Job` 字段）-> `DeveloperProfileRepositoryImpl.getContributionCalendar(username)`（`DeveloperProfileRepositoryImpl.kt:83-110`，`Dispatchers.IO`）：使用 `GitHubClientProvider.client.get` 直连第三方外部域名 `https://github-contributions-api.jogruber.de/v4/$username?y=last`，请求头显式 `headers { remove("X-GitHub-Token") }`。
     - **步骤 3（串行拉取全量仓库并并发扫描 Release）**：`DeveloperProfileRepositoryImpl.getDeveloperRepositories(username)`（`DeveloperProfileRepositoryImpl.kt:112-201`，`Dispatchers.IO`）：
       - `while (true)` 串行翻页（`per_page = 100`, `sort = "updated"`, `type = "owner"`）：优先 `BackendApiClient.getUserRepos(...)`，失败触发回退后将循环局部变量 `useBackend = false` 永久降级为直连 `GitHubClientProvider.client.get("/users/$username/repos")`；
       - 过滤掉 `archived` 与 `fork` 仓库，一次性读取 `favouritesRepository.getAllFavorites().first()`；
       - 在 `coroutineScope` 内为每个仓库启动并发 `async` + `Semaphore(20)` 执行 `processRepository()`（`203-224`）：查本地 Room `InstalledAppDao.getAppsByRepoId(repo.id)` + `checkReleaseInfo()`（`237-340`：先 `BackendApiClient.getReleases(owner, repoName, perPage = 10)`，失败回退 `GitHubClientProvider.client.get("/repos/$owner/$repoName/releases?per_page=10")`）。
2. **本地过滤排序与收藏切换**：
   - `applyFiltersAndSort()`（`DeveloperProfileViewModel.kt:143-198`）：每次筛选/排序/输入搜索词均启动新的 `viewModelScope.launch(Dispatchers.Default)`（无防抖、无 `Job` 取消）；
   - `OnToggleFavorite`（`DeveloperProfileViewModel.kt:223-259`）：`viewModelScope.launch` 写 Room `favouritesRepository.toggleFavorite(...)` 并同步更新内存列表。

#### 10.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与防重入**：
  - `loadDeveloperData()` 与 `loadContributions()` 均未保存 `Job` 且无防重入判断，连点底部或全屏 Retry 会并发启动多轮全量资料/贡献/仓库 + 20 并发 Release 扫描；
  - `applyFiltersAndSort()` 无 `Job` 取消与防抖，快速连续键入搜索词会并发在 `Dispatchers.Default` 上排序并可能乱序覆写 `filteredRepositories`。
- **缓存**：模块无任何持久化或内存跨页缓存，每次新入栈同一开发者页面均重新发起全套网络请求与 20 并发 Release 扫描。
- **取消**：`DeveloperProfileRepositoryImpl` 各网络方法均重抛 `CancellationException` 与 `RateLimitException`，退出页面时 `viewModelScope` 取消所有在途请求。

#### 10.4 状态与错误反向呈现事实
- **限流**：`RateLimitException` 经 Repository 重抛后在 `DeveloperProfileViewModel.kt:108-111` 被捕获，仅重置 `isLoading = false, isLoadingRepos = false` 而**不写入 `errorMessage`**，完全交由全局 `RateLimitDialog` 呈现。
- **资料/仓库加载失败**：写入 `DeveloperProfileState.errorMessage`，依 `profile == null` 与否分别渲染全屏 `ErrorContent` 或底部悬浮错误条。
- **贡献日历加载失败**：`DeveloperProfileViewModel.kt:137-139` 仅置 `isLoadingContributions = false`，完全静默不提示错误。

#### 10.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无。
- **场景 A（切 Tab）**：非主 Tab，按独立栈路由压栈（含从 `Details`、`RecentlyViewed`、`Favourites` 或其他 `DeveloperProfile` 进入）。
- **场景 B（压栈遮挡 `DevProfile -> Details` 或 `DevProfile(A) -> DevProfile(B)`）**：点击 Bio/公司中的 `@handle` 或点击仓库卡片进入详情页时，原 `DeveloperProfileViewModel` 保留在返回栈中，正在运行的 20 并发 Release 扫描继续执行不中断；递归打开多个开发者主页时多个 ViewModel 及并发扫描同时存活。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：无弹窗网络请求。
- **场景 E（快切筛选/连点重试）**：筛选/排序/搜索纯本地计算但无 `Job` 替换存在乱序覆写可能；连点 Retry 叠加多轮 20 并发扫描。
- **场景 F（旋转重建/跨越断点）**：ViewModel 存活，5 秒窗口内不重发请求；退出再进入则全量重拉。
- **场景 G（LazyColumn 快滚与多图）**：仅顶部 `ProfileInfoCard` 加载 1 张开发者头像（`GitHubStoreImage`），仓库项无额外图片加载。
- **场景 H（长寿命 vs 页面绑定）**：所有加载任务均绑定于 `DeveloperProfileViewModel.viewModelScope`，出栈即全部取消。

---

### 11. `feature/repo-pages`

#### 11.1 页面、弹窗、区块与触发场景清单
模块包含 4 个独立栈路由页面（均从 `DetailsScreen` 压栈进入）：
1. **Issues 列表页**：`IssuesRoot` / `IssuesScreen`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/issues/IssuesRoot.kt:57-360`）
   - 顶部 Open / Closed 筛选 `KomiChip`（`OnFilterChange`）；
   - `LazyColumn` 列表，滚至倒数第 4 项时 `LaunchedEffect(shouldLoadMore)` 触发 `OnLoadMore`（`IssuesRoot.kt:251-260`）；
   - 右下角 FAB（`!isLoading && errorMessage == null` 时可见）点击触发 `OnOpenNewIssue` -> 校验登录后挂载 `NewIssueSheet` BottomSheet（`IssuesRoot.kt:73-89,197-242`），填写标题/正文并点击提交触发 `OnSubmitNewIssue`；
   - 点击列表项进入 `IssueDetailScreen`；加载失败时展示 `RepoPagesError` 带 `OnRetry`。
2. **Issue 详情页**：`IssueDetailRoot` / `IssueDetailScreen`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/issuedetail/IssueDetailRoot.kt:61-358`）
   - `LazyColumn` 依次渲染标题/作者、Issue 正文（经 `RepoMarkdown` 渲染）+ 点赞按钮（`OnReactIssue`）、全部评论卡片（每条均经 `RepoMarkdown` 渲染）+ 评论点赞按钮（`OnReactComment`）；
   - 底部常驻 `CommentComposer`（已登录显示输入框与发送按钮触发 `OnPostComment`，未登录显示登录提示文本）；加载失败展示 `RepoPagesError` 带 `OnRetryClick`。
3. **Pull Requests 列表页**：`PullsRoot` / `PullsScreen`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/pulls/PullsRoot.kt:54-245`）
   - 顶部 Open / Closed 筛选 `KomiChip`（`OnFilterChange`）、`LazyColumn` 触底倒数第 4 项 `LaunchedEffect(shouldLoadMore)` 触发 `OnLoadMore`（`146-155`）、点击跳转外部浏览器或详情回调、加载失败展示 `RepoPagesError` 带 `OnRetry`。
4. **Security 概览页**：`SecurityRoot` / `SecurityScreen`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/security/SecurityRoot.kt:48-243`）
   - `LazyColumn` 渲染已发布安全公告列表（`AdvisoryCard`，含严重级别标签、CVE/日期及 `RepoMarkdown` 描述）与安全策略正文（`SECURITY.md`，经 `RepoMarkdown` 渲染）；加载失败展示 `RepoPagesError` 带 `OnRetry`。

#### 11.2 精确调用链与协程作用域归属
全部 4 个 ViewModel 均直连 `RepoPagesRepositoryImpl`（`feature/repo-pages/data/src/commonMain/kotlin/zed/rainxch/repopages/data/repository/RepoPagesRepositoryImpl.kt:47-369`），底层全部使用 `GitHubClientProvider.client`（**不走 `BackendApiClient`**），方法内部统一 `withContext(Dispatchers.IO)`：
1. **`IssuesViewModel`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/issues/IssuesViewModel.kt:24-170`）**：
   - `init`（`38-43`）：立即调用 `load(IssueState.OPEN)` 并在 `viewModelScope.launch` 中查 `userSessionRepository.isCurrentlyUserLoggedIn()`；
   - `loadPage`（`133-169`，`viewModelScope.launch`，无 `Job` 字段）-> `RepoPagesRepositoryImpl.getIssues()`（`53-85`）-> `GET /repos/$owner/$repo/issues?state=...&per_page=30&page=N&sort=created&direction=desc`（过滤掉 `pullRequest != null` 项）；
   - `submitNewIssue`（`93-116`，`viewModelScope.launch`，`isCreatingIssue` 门控）-> `RepoPagesRepositoryImpl.createIssue()`（`252-280`）-> `POST /repos/$owner/$repo/issues`，成功后重置弹窗并自动调用 `load(IssueState.OPEN)` 刷新列表。
2. **`IssueDetailViewModel`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/issuedetail/IssueDetailViewModel.kt:26-233`）**：
   - `init`（`39-44`）：立即调用 `load()` 及查登录态；
   - `load()`（`194-217`，`viewModelScope.launch`，无 `Job` 字段）-> `RepoPagesRepositoryImpl.getIssueDetail()`（`87-146`）：在 `coroutineScope` 内并行 `async` 发起 `GET /repos/$owner/$repo/issues/$number` 与 `GET /repos/$owner/$repo/issues/$number/comments?per_page=100`；
   - `postComment()`（`72-106`，`viewModelScope.launch`，`isPostingComment` 门控）-> `RepoPagesRepositoryImpl.addIssueComment()`（`222-250`）-> `POST /repos/$owner/$repo/issues/$number/comments`；
   - `reactToIssue()`（`108-154`，`isReactingIssue` 门控）与 `reactToComment(commentId)`（`156-192`，`reactingCommentIds` Set 门控）：乐观计数 +1 -> `POST /repos/$owner/$repo/issues/$number/reactions` 或 `POST /repos/$owner/$repo/issues/comments/$commentId/reactions`（body `{"content":"+1"}`），失败或非 HTTP 201 Created 时回滚计数。
3. **`PullsViewModel`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/pulls/PullsViewModel.kt:17-108`）**：
   - `init`（`27-29`）：立即调用 `load(IssueState.OPEN)`；
   - `loadPage`（`67-103`，`viewModelScope.launch`，无 `Job` 字段）-> `RepoPagesRepositoryImpl.getPullRequests()`（`316-347`）-> `GET /repos/$owner/$repo/pulls?state=...&per_page=30&page=N&sort=created&direction=desc`。
4. **`SecurityViewModel`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/security/SecurityViewModel.kt:14-50`）**：
   - `init`（`22-24`）：立即调用 `load()`；
   - `load()`（`33-49`，`viewModelScope.launch`，无 `Job` 字段）-> `RepoPagesRepositoryImpl.getSecurityOverview()`（`148-172`）：在 `coroutineScope` 内并行 `async` 调用：
     - `fetchAdvisories()`（`174-195`）-> `GET /repos/$owner/$repo/security-advisories?per_page=30&state=published`；
     - `fetchSecurityPolicy()`（`198-220`）-> 串行循环探测 3 个路径（`SECURITY.md` -> `.github/SECURITY.md` -> `docs/SECURITY.md`），命中首个非空 Base64 内容即返回：`GET /repos/$owner/$repo/contents/$path`。
5. **Markdown 图片探测链路**：
   - `RepoMarkdown`（`feature/repo-pages/presentation/src/commonMain/kotlin/zed/rainxch/repopages/presentation/components/RepoMarkdown.kt:20-46`）通过 `koinInject<HttpClient>(qualifier = named("test"))` 构造 `MarkdownImageTransformer(probeClient)`，在 Issue 正文、每条评论、每条安全公告描述及 `SECURITY.md` 中加载内嵌图片时触发 Ktor 探测请求与 Coil 图片请求。

#### 11.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **世代号去重但不取消旧请求**：`IssuesViewModel`（`36,118-168`）与 `PullsViewModel`（`25,52-102`）切换筛选或重试时递增 `requestGeneration += 1`，仅在响应返回后丢弃过时世代结果，**未保存 `Job` 且不取消旧的在途 HTTP 请求**。
- **防重入事实**：
  - `IssuesViewModel.submitNewIssue`（`isCreatingIssue`）、`IssueDetailViewModel.postComment`（`isPostingComment`）、`reactToIssue`（`isReactingIssue`）、`reactToComment`（`reactingCommentIds`）具备并发防重入门控；
  - `IssueDetailViewModel.load()` 与 `SecurityViewModel.load()` 无防重入与 `Job` 取消；
  - `IssuesViewModel.loadNextPage` 与 `PullsViewModel.loadNextPage` 靠 `isLoading || isLoadingMore || endReached || errorMessage != null` 拦截重复翻页。
- **缓存**：全模块 0 本地/内存缓存，每次进入均重新请求 GitHub API。
- **取消**：`RepoPagesRepositoryImpl` 所有方法均显式重抛 `CancellationException`，页面出栈时随 `viewModelScope` 取消。

#### 11.4 状态与错误反向呈现事实
- `RepoPagesRepositoryImpl` 在每个方法内捕获 `RateLimitException` 并包装为 `Result.failure(e)` 返回（`77-78,138-139,164-165,242-243,272-273,307-308,339-340`）；底层拦截器触发 `RateLimitHandler` 弹出全局 `RateLimitDialog` 的同时，页面层也会把错误文本写入页面 `errorMessage` 或 Toast 事件。
- 主列表/详情加载失败展示 `RepoPagesError`（含 Retry 按钮）；创建 Issue、发表评论、点赞失败通过 `Channel` 事件发至 `KomiToastState` 显示 Toast；`getIssueDetail` 中评论接口失败时静默降级为 `emptyList()`（`RepoPagesRepositoryImpl.kt:116-121`）；`fetchAdvisories`/`fetchSecurityPolicy` 非限流失败各自静默降级为空列表/`null`（`191-194,215-217`）。

#### 11.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无。
- **场景 A（切 Tab）**：均为独立栈页面，不触发 BottomNav `saveState/restoreState`。
- **场景 B（压栈遮挡 `Issues -> IssueDetail`）**：从 `IssuesScreen` 进入 `IssueDetailScreen` 时，`IssuesViewModel` 保留在返回栈中不销毁，状态与在途翻页请求保持存活。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：`IssuesScreen` 的 `NewIssueSheet` 关闭触发 `dismissNewIssue()`（`IssuesViewModel.kt:81-83`），仅置 `showNewIssueSheet = false` 而**不取消**正在进行的 `submitNewIssue` 协程，提交成功后仍会发出 Toast 并触发 `load(IssueState.OPEN)`。
- **场景 E（快切筛选/连点重试）**：在 `Issues`/`Pulls` 中快速反复切换 Open/Closed 会产生多条并发在途请求（旧请求不被取消，仅通过 `requestGeneration` 忽略其回调）。
- **场景 F（旋转重建/跨越断点）**：4 个 ViewModel 在配置变更重建时存活（`init` 仅在首次创建执行一次，不会重复发请求）。
- **场景 G（LazyColumn 快滚与 Markdown 多图）**：`IssueDetailScreen`（正文 + 最多 100 条评论）与 `SecurityScreen` 在 `LazyColumn` 中对每条内容调用 `RepoMarkdown`，列表快滚时触发多个 `MarkdownImageTransformer`（`named("test")` Ktor 客户端）与 Coil 图片任务并随 item 回收退出组合。
- **场景 H（长寿命 vs 页面绑定）**：发 Issue、发评论、点赞等写操作均绑定 `viewModelScope`，请求返回前用户按返回键出栈即被取消。

---

### 12. `feature/reviews`

#### 12.1 页面、弹窗、区块与触发场景清单
模块包含 2 个全屏栈路由页面及 5 个弹窗/Sheet：
1. **应用评论页**：`ReviewsRoot` / `ReviewsScreen`（`feature/reviews/presentation/src/commonMain/kotlin/zed/rainxch/reviews/presentation/ReviewsRoot.kt:88-407`）
   - TopBar：返回按钮；若 `state.isModerator == true` 右侧显示盾牌图标跳转 `ModerationScreen`（`164-176`）。
   - FAB：`!isUnavailable && cannotReviewReason == null` 时展示“Sign in”/“Write a review”/“Edit yours”，点击触发 `OnOpenComposer`（`180-197`）。
   - `LazyColumn` 列表（`224-303`）：
     - `RatingSummaryPanel`（点击星级条切换星级筛选 `OnRatingFilterChange`）；
     - `Filters`（`KomiSegmented` 切换 4 种排序 `TOP/NEWEST/HIGHEST/LOWEST` 及已选星级 Chip 清除按钮）；
     - 置顶当前用户自己的评论卡 `state.pinnedMine`（含编辑/删除菜单）；
     - 公开评论列表（`ReviewCard`，含 `ReviewAvatar` 加载作者头像、`OnVote` 投票、举报菜单 `OnOpenReport`、维护者回复/删回复菜单 `OnOpenReply`/`OnDeleteReply`）；
     - 触底倒数第 3 项由 `LaunchedEffect(nearEnd, state.reviews.size, state.isLoadingMore, state.loadMoreFailed)` 触发 `OnLoadMore`（`241-243`）；加载更多失败时底部展示 `reviews_retry` 按钮（`291-301`）。
   - 4 个弹窗/BottomSheet（`104-137`）：`ComposerSheet`（撰写/编辑评论并提交 `OnSubmitReview` 或触发删除）、`ReportSheet`（选择举报原因与备注提交 `OnSendReport`）、`ReplySheet`（仓库维护者回复评论提交 `OnSendReply`）、`DeleteReviewDialog`（二次确认删除评论 `OnConfirmDelete`）。
2. **评论审核队列页（版主专用）**：`ModerationRoot` / `ModerationScreen`（`feature/reviews/presentation/src/commonMain/kotlin/zed/rainxch/reviews/presentation/moderation/ModerationRoot.kt:78-406`）
   - 顶部状态筛选 Chip：`REPORTED` / `HIDDEN`（`OnStatusChange`，`168-194`）；
   - `LazyColumn` 队列列表（触底倒数第 3 项自动 `OnLoadMore`，`214-216`），每项含可点击跳转仓库详情的标签、`ReviewCard`（含 `ReviewAvatar`）、举报原因列表与操作按钮（Hide / Dismiss / Unhide / Delete / Ban）；
   - 确认弹窗：`ConfirmDialog`（Delete 与 Ban 二次确认，`92-98,331-362`）。

#### 12.2 精确调用链与协程作用域归属
评论与审核全链路走 `ReviewsRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/ReviewsRepositoryImpl.kt:27-129`）-> `BackendReviewsApi`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/BackendReviewsApi.kt:39-300`）-> `BackendApiClient.request(authed)`（请求自有后端 `/v1/reviews/...`，鉴权接口附带 `X-GitHub-Token` 请求头；**不走 `GitHubClientProvider`**）：
1. **`ReviewsViewModel`（`feature/reviews/presentation/src/commonMain/kotlin/zed/rainxch/reviews/presentation/ReviewsViewModel.kt:47-563`）**：
   - `init`（`92-114`）：立即调用 `load()`（`GET reviews/repo/$owner/$name?...`）并启动常驻 `viewModelScope.launch` 监听 `userSessionRepository.isUserLoggedIn().distinctUntilChanged().collectLatest`：登录后读取 `userSessionRepository.getUser().firstOrNull()`（缓存未命中时走 GitHub `GET /user`）并执行 `loadMine()`（`GET reviews/repo/$owner/$name/mine`，返回当前用户评论、投票记录、是否可评论/回复/审核）；
   - 列表与翻页：`loadPage()`（`242-281`，`viewModelScope.launch`，无 `Job` 字段）-> `ReviewsRepositoryImpl.getReviews()` -> `BackendReviewsApi.getReviews()`（若该 target 在写操作后 5 分钟 `freshUntil` 窗口内，附加 `fresh=<timestamp>` 参数绕过 CDN）；
   - 写操作（均在 `viewModelScope.launch`）：
     - `submit()`（`370-400`）-> `PUT reviews/repo/$owner/$name` -> 成功后更新 5 分钟 `freshUntil` 并向单例 `ReviewsRepositoryImpl._changes`（`MutableSharedFlow(extraBufferCapacity = 8)`）广播，触发 `DetailsViewModel` 同步刷新评分；
     - `deleteMine()`（`402-417`）-> `DELETE reviews/repo/$owner/$name` -> 同样记录 `freshUntil` 并广播 `_changes`；
     - `vote()`（`438-465`）：按 `reviewId` 从 `voteLocks: MutableMap<String, Mutex>` 取专属互斥锁，在 `viewModelScope.launch { lock.withLock { ... } }` 内串行执行 `PUT/DELETE reviews/item/$reviewId/vote`，结合递增计数器 `voteTaps[reviewId]` 仅当最后一次点击失败时回滚乐观分数；
     - `sendReport()`（`478-493`）-> `POST reviews/item/$reviewId/report`；
     - `sendReply()`（`505-522`）-> `PUT reviews/item/$reviewId/reply`；
     - `deleteReply()`（`524-533`）-> `DELETE reviews/item/$reviewId/reply`。
2. **`ModerationViewModel`（`feature/reviews/presentation/src/commonMain/kotlin/zed/rainxch/reviews/presentation/moderation/ModerationViewModel.kt:30-232`）**：
   - `init`（`41-43`）：立即调用 `load(ModerationStatus.REPORTED)`；
   - `loadPage()`（`108-144`，`viewModelScope.launch`，无 `Job` 字段）-> `GET reviews/moderation/queue?status=...&page=N`；
   - `decide()`（`164-181`，`busyIds` Set 门控）-> `POST reviews/moderation/item/$reviewId/{hide|unhide|dismiss}` 或 `DELETE reviews/moderation/item/$reviewId`，成功后从本地列表移除，若列表清空则自动触发 `loadNextPage()`；
   - `ban()`（`183-193`，`busyIds` Set 门控）-> `POST reviews/moderation/users/$githubId/ban`。

#### 12.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **世代号去重但不取消旧请求**：`ReviewsViewModel`（`82,214-281`）与 `ModerationViewModel`（`39,83-144`）在切排序、切星级筛选、切审核状态或重试时递增 `requestGeneration += 1`，丢弃过时结果但**不取消旧的在途 `viewModelScope.launch` 请求**。
- **并发控制细节**：
  - `ReviewsViewModel.vote` 对同一条评论使用 per-reviewId `Mutex` 严格串行化，不同评论可并发投票；
  - `submit`（`composer.isSubmitting`）、`sendReport`（`report.isSending`）、`sendReply`（`reply.isSending`）、`ModerationViewModel.decide/ban`（`busyIds`）均具备防重入门控；
  - `deleteMine()`（`402-417`）与 `deleteReply()`（`524-533`）无防重入标记，连点可并发发出重复 DELETE 请求。
- **缓存**：无 Room/磁盘缓存；`ReviewsRepositoryImpl` 仅在内存中保存 5 分钟 CDN 绕过时间戳 `freshUntil`（`ReviewsRepositoryImpl.kt:35,119,127`）。
- **取消**：全部操作挂在 `viewModelScope`，出栈时随作用域取消（`BackendReviewsApi.errorCode()` 正确重抛 `CancellationException`，`BackendReviewsApi.kt:271-272`）。

#### 12.4 状态与错误反向呈现事实
- `BackendReviewsApi` 将全部后端业务错误码、429 限流、401/404 与网络异常统一封装为 `ReviewException(ReviewError)`（`BackendReviewsApi.kt:210-265`），**不触发**全局 `RateLimitDialog` 或 `SessionExpiredDialog`。
- 首屏不可用（404 / 5xx）展示 `reviews_unavailable` 占位；首屏其他失败展示 `ErrorBlock` 带 Retry；翻页失败显示底部 `reviews_retry` 按钮并弹出 Toast；提交/删除/投票/举报/回复/审核操作失败全部经 `Channel` 发至 `KomiToastState` 弹窗提示。

#### 12.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：无（`ReviewsRepositoryImpl._changes` 为无协程的纯 `MutableSharedFlow` 事件总线）。
- **场景 A（切 Tab）**：均为独立栈路由，不触发 BottomNav `saveState/restoreState`。
- **场景 B（压栈遮挡 `Reviews -> Authentication / Moderation` 或 `Moderation -> Details`）**：未登录点击撰写/投票/举报跳转 `AuthenticationScreen` 时 `ReviewsViewModel` 保持存活；登录成功返回时（`AppNavigation.kt:785-789` 对来自 `ReviewsScreen` 的登录仅 `popBackStack` 不清栈），`ReviewsViewModel` 内永久监听的 `isUserLoggedIn().collectLatest` 立即触发 `loadMine()`，且当 `composerPending == true` 时自动弹出 `ComposerSheet`（`ReviewsViewModel.kt:312-315`）。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：关闭 `ComposerSheet`（`OnDismissComposer`）、`ReportSheet`（`OnDismissReport`）、`ReplySheet`（`OnDismissReply`）仅将对应 state 置 `null`，**不取消**已发射在途的 `submit()` / `sendReport()` / `sendReply()` 协程。
- **场景 E（快切筛选/连点投票）**：快切排序/星级筛选/审核队列状态会叠加并发请求（旧请求不被取消，靠 `requestGeneration` 丢弃旧回调）；连点同一条评论的投票按钮按 `Mutex` 串行排队发出。
- **场景 F（旋转重建/跨越断点）**：ViewModel 存活，状态与在途任务保留，不重复执行 `init`。
- **场景 G（LazyColumn 快滚与多图）**：`ReviewCard`（`core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/components/reviews/ReviewCard.kt:100,248-262`）通过 `ReviewAvatar` -> `GitHubStoreImage` 加载评论作者头像，快滚时由 Coil 随组合生命周期自动取消。
- **场景 H（长寿命 vs 页面绑定）**：评论发布、投票排队、审核决策均绑定页面 `viewModelScope`，退出页面时未完成请求被取消。

---

### 13. `feature/profile`

#### 13.1 页面、弹窗、区块与触发场景清单
模块涵盖 3 个页面及 2 个弹窗/Sheet：
1. **个人中心主 Tab 页**：`ProfileRoot` / `ProfileScreen`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/ProfileRoot.kt:38-167`）
   - 渲染区块（`ProfileSections.kt:58-449`）：
     - `HeroIdentityCard`：未登录展示登录引导按钮（跳 `AuthenticationScreen`）；已登录通过 `GitHubStoreImage` 展示头像、昵称、`@username`、Bio 与仓数/粉丝/关注指标条（点击仓数跳自己的 `DeveloperProfileScreen`）；
     - 菜单组：Stars（仅登录可见）、Favourites、Recently Viewed、What's New、Announcements（带 `hasUnreadAnnouncements` 未读红点）、Tweaks、About、Logout（仅登录可见，点击打开 `LogoutDialog` 触发 `OnLogoutConfirmClick`）。
2. **公告列表页**：`AnnouncementsScreen`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/announcements/AnnouncementsScreen.kt:34-133`）
   - `LaunchedEffect(Unit)` 进入即触发 `OnEnterScreen` 自动将非强制确认的常规公告标记已读；
   - `KomiPullToRefresh` 下拉刷新触发 `OnRefresh`；TopBar 右侧调音按钮打开 `MuteSettingsBottomSheet`（`124-132`，切换公告分类免打扰 `OnToggleMute`）；
   - `LazyColumn` 展示 `AnnouncementCard`（展开/折叠、CTA 外链跳转并标已读、确认已读、关闭忽略）；刷新失败时在空态或列表顶部提示 `announcements_refresh_failed`。
3. **版本更新日志历史页**：`WhatsNewHistoryScreen`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/whatsnew/WhatsNewHistoryScreen.kt:31-107`）
   - 纯本地 `LazyColumn` 展示各版本 `WhatsNewEntryCard`，无网络请求与交互写操作。

#### 13.2 精确调用链与协程作用域归属
1. **`ProfileViewModel`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/ProfileViewModel.kt:16-125`）**：
   - `init`（`31-33`）-> `observeLoggedInStatus()`（`39-56`，`viewModelScope.launch`）：持续收集 `userSessionRepository.isUserLoggedIn()`；已登录时启动 `userProfileJob = viewModelScope.launch { userSessionRepository.getUser().collect { ... } }`（`58-69`，调用 `UserSessionRepositoryImpl.getUser()`，缓存未命中时发起 `GitHubClientProvider.client.get("/user")`）；登出态时显式 `userProfileJob?.cancel()` 并清缓存；
   - `OnLogoutConfirmClick`（`81-97`，`viewModelScope.launch`）-> `userSessionRepository.logout()`（清 `TokenStore` 与 `UserSessionRepository` 内存缓存，无网络撤销接口）。
2. **`AnnouncementsViewModel`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/announcements/AnnouncementsViewModel.kt:24-194`）**：
   - **作用域挂在根级 `AppNavigation`（应用窗口级寿命）**：`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/navigation/AppNavigation.kt:105-106,882,926-933`，由 `AnnouncementsScreen` 与 Profile 红点共用同一实例；
   - `init`（`73-83`，`viewModelScope.launch`）与手动下拉 `refresh()`（`99-112`，`viewModelScope.launch`，无 `Job` 字段、无防重入）：调用 `AnnouncementsRepositoryImpl.refresh()`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/AnnouncementsRepositoryImpl.kt:80-103`）-> `BackendApiClient.getAnnouncements()` -> 序列化写入 `AnnouncementsCacheStoreImpl`（KSafe 加密持久化，`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/AnnouncementsCacheStoreImpl.kt:50-57`）并记录 `tweaksRepository.setAnnouncementsLastFetchedAt(...)`；
   - **独立常驻迁移作用域**：`AnnouncementsCacheStoreImpl`（`AnnouncementsCacheStoreImpl.kt:30-40`）自建 `migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` 在 `init` 中执行一次旧 DataStore 到 KSafe 的异步迁移（`migrationDeferred` 阻塞首次读写直至完成）；
   - `observeFeed()`（`AnnouncementsRepositoryImpl.kt:43-70`）`combine` 缓存载荷、已忽略/已确认/免打扰偏好、安装器类型、应用语言及内存态 `lastRefreshFailed`，在 `AnnouncementsViewModel` 中以 `SharingStarted.WhileSubscribed(5_000L)` 驱动 `state` 与 `unreadCount`；
   - `OnEnterScreen` / `OnDismissClick` / `OnAcknowledgeClick` / `OnCtaClick` / `OnToggleMute` 均在根级 `viewModelScope.launch` 中持久化至 `TweaksRepository`。
3. **`WhatsNewViewModel`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/whatsnew/WhatsNewViewModel.kt:18-105`）**：
   - **同样挂在根级 `AppNavigation`**：`AppNavigation.kt:104,918-924`；
   - `init`（`36-53`，`viewModelScope.launch`）持续监听 `tweaksRepository.getAppLanguage().distinctUntilChanged()`，每次语言变化重读本地打包资源 `whatsNewLoader.loadAll(tag)` 与 `forVersionCode(...)`，无网络请求。

#### 13.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：否。
- **并发与防重入**：
  - `ProfileViewModel.loadUserProfile()` 使用 `userProfileJob?.cancel()` 保证单活收集；
  - `AnnouncementsViewModel.refresh()` 未保存 `Job` 且无 `_isRefreshing` 入口门控，连续下拉刷新可并发发起多轮 `BackendApiClient.getAnnouncements()`，并在首个返回时将 `_isRefreshing` 置 `false`；
  - `ProfileViewModel.OnLogoutConfirmClick` 无防重入保护。
- **缓存**：
  - 用户资料在 `UserSessionRepositoryImpl` 内存缓存；
  - 公告原始 JSON 持久化于 `AnnouncementsCacheStoreImpl`（KSafe 加密存储），离线或刷新失败时继续展示缓存条目；
  - 更新日志完全来自本地打包 JSON 资源。
- **取消**：`ProfileViewModel` 的 `userProfileJob` 随登出或 VM 销毁取消；`AnnouncementsViewModel` 与 `WhatsNewViewModel` 随根级 `AppNavigation` 存活至整个应用窗口退出。

#### 13.4 状态与错误反向呈现事实
- `ProfileScreen` 登出失败时通过 `ProfileEvent.OnLogoutError` 显示危险色 Toast；`getUser()` 静默失败则停留在骨架占位符（`SignedInContent` 当 `profile == null` 显示 `PlaceholderLine`），若遇到 401/403 限流则由底层全局 `SessionExpiredDialog`/`RateLimitDialog` 处理。
- `AnnouncementsScreen` 刷新失败仅记录日志并将 `AnnouncementsRepositoryImpl.lastRefreshFailed` 置 `true`，页面内展示非阻塞提示文案 `announcements_refresh_failed`，不触发全局弹窗。

#### 13.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：
  1. `AnnouncementsViewModel` 与 `WhatsNewViewModel` 在 `AppNavigation.kt:104-105` 创建于根导航作用域，生命周期独立于 `AnnouncementsScreen`/`WhatsNewHistoryScreen` 页面进出；
  2. `AnnouncementsCacheStoreImpl.kt:30` 自建 `CoroutineScope(SupervisorJob() + Dispatchers.Default)` 执行冷启动迁移。
- **场景 A（切 Tab `saveState/restoreState`）**：`ProfileScreen` 为底部导航/侧边栏主 Tab 之一，切换主 Tab 时 `ProfileGraph` 执行 `saveState/restoreState`，`ProfileViewModel` 持续存活，保持 `isUserLoggedIn()` 与 `getUser()` 收集；根级 `AnnouncementsViewModel` 与 `WhatsNewViewModel` 亦全程存活。
- **场景 B（压栈遮挡 `Profile -> Starred / Tweaks / Announcements`）**：离开 `Profile` 压栈子页时 `ProfileViewModel` 存活；退出 `AnnouncementsScreen` 时由于 `AnnouncementsViewModel` 归属根级 `AppNavigation`，在途的手动 `refresh()` 与批量 `markRoutineItemsSeen()` 协程**不会被取消**，会继续跑完并落盘。
- **场景 C（宽屏双栏切换右侧选中项）**：不适用（全屏单栈路由）。
- **场景 D（Dialog/BottomSheet 开关）**：`LogoutDialog` 与 `MuteSettingsBottomSheet` 均不承载独立网络请求，开关仅改状态或写本地偏好。
- **场景 E（快切语言/连点刷新）**：切语言时根级 `WhatsNewViewModel` 重新加载本地更新日志，`AnnouncementsRepositoryImpl.observeFeed()` 因 `combine` 了 `tweaksRepository.getAppLanguage()` 而立即按新语言重新解析过滤本地缓存公告（不触发网络请求）；在 `AnnouncementsScreen` 连续下拉刷新无防重入会并发多条 `getAnnouncements()` 请求。
- **场景 F（旋转重建/跨越断点）**：3 个 ViewModel 均跨配置变更存活；进入 `AnnouncementsScreen` 重建时 `LaunchedEffect(Unit)` 会再次派发 `OnEnterScreen`（幂等检查后对已确认项跳过）。
- **场景 G（LazyColumn 快滚与多图）**：仅 `ProfileScreen` 顶部 `HeroIdentityCard` 展示 1 张用户头像（`GitHubStoreImage`）；公告与更新日志无远程图片。
- **场景 H（长寿命 vs 页面绑定）**：公告首屏刷新（应用冷启动即触发）及手动刷新均落在窗口级 `AnnouncementsViewModel.viewModelScope`，属于跨页存活作用域。

---

### 14. `feature/tweaks`（全量子页与弹窗）

模块包含 1 个主设置页（`TweaksRoot`，分移动端单列与桌面端双栏布局）、6 个独立路由子页（`MirrorPickerRoot`、`HostTokensRoot`、`SkippedUpdatesRoot`、`HiddenRepositoriesRoot`、`AppInfoRoot`、`LicensesRoot`）以及 9 类内嵌/弹出 Dialog 与 BottomSheet。

#### 14.1 页面、弹窗、区块与触发场景清单
1. **主设置页**：`TweaksRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/TweaksRoot.kt:59-323`）
   - 生命周期钩子：`DisposableEffect(lifecycleOwner)`（`TweaksRoot.kt:71-81`）在每次 `Lifecycle.Event.ON_RESUME` 时派发 `OnRefreshCacheSize` 与 `OnReevaluateBatteryOptimizationCard`。
   - 桌面端布局：`TweaksDesktopContent`（`components/desktop/TweaksDesktopContent.kt:73-246`），左侧 230dp 固定导航列切换 4 个分组（`LOOK`、`CONNECTIVITY`、`PRIVACY`、`APP`，不展示 Android 专属的 `installsSection` 与 `diagnosticsSection`）；移动端单列纵向滚动展示全部分组。
   - **外观与语言区块（`lookAndFeelSection`）**：主题色、Personality、Accent、Manga Paper、AMOLED、深浅色、字体、网格/列表布局、滚动条、内容宽度、刷新率模式、语言选择弹窗 `LanguagePickerSheet`（`TweaksRoot.kt:289-300`）。
   - **连接与代理区块（`connectivitySection` -> `ConnectionSectionContent.kt:52-261`、`SourcesSectionContent.kt:26-72`、`Translation.kt:50-341`）**：
     - **主代理折叠区（`Main Proxy`）**：切换 None/System/HTTP/SOCKS、编辑 Host/Port/Username/Password、打开粘贴 URL 弹窗 `PasteProxyUrlSheet`（`ConnectionSectionContent.kt:171-179`）、点击“Test”触发 `OnMasterProxyTest`、点击“Save”触发 `OnMasterProxySave`；
     - **分作用域覆盖折叠区（`DISCOVERY` / `DOWNLOAD` / `TRANSLATION`）**：切换 Use Main / Custom，Custom 模式下提供独立配置、“Test”（`OnProxyTest(scope)`）与“Save”（`OnProxySave(scope)`）；
     - **源与镜像区块（`SourcesSectionContent`）**：入口跳 `MirrorPickerScreen`、入口打开 `CustomForgesDialog`（`SourcesSectionContent.kt:66-71`，新增/删除自定义 Forge 域名）；
     - **翻译配置区块（`Translation`）**：展开选择 5 种引擎（Google / Youdao / LibreTranslate / DeepL / Microsoft）并保存各自凭证、开启自动翻译与打开目标语言选择弹窗 `LanguagePickerSheet`（`Translation.kt:169-179`）。
   - **安装与自动更新区块（仅 Android，`installsSection` -> `Installation.kt:48-538`）**：
     - 安装器类型选择（Default / Shizuku / Dhizuku / Root / Third-Party）与权限申请、第三方安装器选择弹窗 `ExternalInstallerPickerSheet`（`Installation.kt:162-193`）；
     - 静默安装器就绪（Shizuku/Dhizuku/Root 为 `READY`）时展示 Auto-Update 开关（`OnAutoUpdateToggled`）与 Installer Attribution 配置；
     - 激进 OEM 电池优化卡片（`BatteryOptimizationGroup`，跳系统设置或忽略）；
     - 后台更新检查开关（`OnUpdateCheckEnabledToggled`）、检查间隔滑块（`IntervalStops`: 3/6/12/24/72/168/336/720 小时，`OnUpdateCheckIntervalChanged`）、包含预发布版本开关（`OnIncludePreReleasesToggled`）、入口跳 `SkippedUpdatesScreen`。
   - **存储与缓存区块（`StorageSectionContent` + `TweaksRoot.kt:281-287`）**：展示计算后的下载缓存大小，点击清空打开 `ClearDownloadsDialog` 确认触发 `OnClearDownloadsConfirm`。
   - **隐私区块（`PrivacySectionContent.kt:37-111`）**：隐藏已浏览开关、清空浏览历史确认弹窗（`KomiSheet(Center)`，`84-110`）、入口跳 `HiddenRepositoriesScreen`、入口跳 `HostTokensScreen`、剪贴板链接自动检测开关。
   - **反馈与诊断区块（`appSection`、`DiagnosticsSectionContent.kt:25-53`、`TweaksRoot.kt:302-322`）**：
     - 反馈入口（及 DeepLink 总线 `TweaksDeepLinkBus`）打开 `FeedbackBottomSheet`（Android 为 `KomiSheet`，Desktop 为 `Dialog`，`FeedbackBottomSheet.kt:51-106`），自动采集诊断信息并经浏览器/邮件外链发送；
     - Android 诊断日志区块点击“Share”触发 `OnShareDiagnosticLogs` 生成并分享 `komi-store-diagnostics.txt`。
2. **镜像选择与测速子页**：`MirrorPickerRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/mirror/MirrorPickerRoot.kt:76-311`）
   - 官方/社区镜像单选列表、顶部“Pick fastest”整行（`OnAutoPickFastest`）及右侧测速图标按钮（`OnMeasureLatencies`）、自定义镜像行打开 `CustomMirrorDialog`（`237-245`）、底部“Test connection”按钮（`OnTestConnection`）及结果文本、自建部署说明外链。
3. **Host Token 管理与校验子页**：`HostTokensRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/hosttokens/HostTokensRoot.kt:101-620`）
   - 已登录 GitHub OAuth 时顶部显示共存说明卡；空态显示预设 Forge 卡片与自定义 Forge 入口；非空态以 `LazyColumn` 列出已存 Host Token，每行含手动校验按钮（`OnValidate`）、溢出菜单（编辑标签、替换 Token、打开令牌创建页、删除并附带撤销 Toast），FAB 触发 `PickerDialog`（`207-217`）与 `AddTokenDialog`（`218-224,548-620`）。
4. **已跳过更新子页**：`SkippedUpdatesRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/skipped/SkippedUpdatesRoot.kt:50-145`）
   - 列出已跳过某 Release Tag 的已安装应用，每行提供“Unskip”按钮触发 `SkippedUpdatesAction.OnUnskip`。
5. **已隐藏仓库子页**：`HiddenRepositoriesRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/hidden/HiddenRepositoriesRoot.kt:48-142`）
   - 列出已隐藏仓库，支持单条 `OnUnhide` 与右上角 `OnUnhideAll` 全部恢复。
6. **关于应用子页**：`AppInfoRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/appinfo/AppInfoRoot.kt:85-462`）
   - 展示本地图标与版本号、`CommunityCard`（6 个社交外链瓷砖，其中 5 个通过 `GitHubStoreImage` 加载 `https://cdn.simpleicons.org/...` 图标）、商务联系按钮、Licenses 入口（跳 `LicensesScreen`）、隐私政策与源码外链；页面无自更新检查网络请求。
7. **开源许可子页**：`LicensesRoot`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/licenses/LicensesRoot.kt:38-149`）
   - 展示从本地打包资源 `files/licenses.json` 解析出的第三方库清单，点击跳转项目外链。

#### 14.2 精确调用链与协程作用域归属
1. **`TweaksViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/TweaksViewModel.kt:65-1887`）**：
   - **初始化订阅**：`state.onStart`（`103-141`，`SharingStarted.WhileSubscribed(5_000L)`）首次启动 30+ 条 `viewModelScope.launch` 分别订阅 `TweaksRepositoryImpl`、`ProxyRepositoryImpl`、`InstallerStatusProvider` 与 `TweaksDeepLinkBus`；每次 `onStart` 及 `ON_RESUME` 执行 `refreshCacheSize()`（`155-165`，复用单一 `cacheSizeJob` -> `CacheRepositoryImpl.observeCacheSize()`，`Dispatchers.IO` 统计本地下载目录字节数）与 `evaluateBatteryOptimizationCard()`（`543-565`，1s 超时读 KSafe 偏好 + OEM 检测）。
   - **独立迁移作用域源点**：`TweaksRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/TweaksRepositoryImpl.kt:46-62`）与 `ProxyRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/ProxyRepositoryImpl.kt:38-50`）各自私建 `migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` 在构造时异步迁移旧 DataStore 数据到 KSafe（`migrationDeferred.await()` 阻塞后续读写）。
   - **代理保存链路**：`OnProxySave(scope)` / `OnMasterProxySave` / `OnProxyTypeSelected(NONE|SYSTEM)` / `OnScopeUseMainToggled` -> `viewModelScope.launch` -> `ProxyRepositoryImpl.setProxyConfig(...)`（`ProxyRepositoryImpl.kt:139-173`，`Dispatchers.IO` 写 KSafe 并调用 `ProxyManager.setConfig(scope, config)` 触发全仓代理监听客户端关闭重建）。
   - **代理测试链路（出网）**：
     - 单作用域测试：`OnProxyTest(scope)`（`TweaksViewModel.kt:800-818`，`viewModelScope.launch`，无 `Job` 字段，有 `form.isTestInProgress` 门控）-> `ProxyTesterImpl.test(config)`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ProxyTesterImpl.kt:19-74`）：临时创建 `createPlatformHttpClient(config)`（8s 超时）执行 `GET https://api.github.com/zen`，`finally` 中调用 `client.close()`；
     - 主代理三探针并发测试：`OnMasterProxyTest`（`TweaksViewModel.kt:1500-1544`，`viewModelScope.launch`，无 `Job` 字段，有 `masterProxyForm.isTestInProgress` 门控）-> `coroutineScope` 内并发 3 个 `async { runProbe(...) }` -> 分别调用 `ProxyTesterImpl.test(config, url)` 请求 `https://api.github.com/zen`、`https://github.com/robots.txt`、`https://translate.disroot.org`（各自临时创建并关闭 8s 超时客户端）。
   - **定时更新调度链路**：`OnUpdateCheckEnabledToggled` / `OnUpdateCheckIntervalChanged`（`926-944`，`viewModelScope.launch`）-> 写 `TweaksRepository` 并调用 `UpdateScheduleManager.reschedule(hours)` 或 `cancel()`（Android 调度 WorkManager `UpdateCheckWorker`，Desktop 调度 `DesktopUpdateScheduleManager`）。
   - **缓存清理链路**：`OnClearDownloadsConfirm`（`979-999`，`viewModelScope.launch`）-> `CacheRepositoryImpl.clearCache()`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/CacheRepositoryImpl.kt:23-27`：删除下载目录文件 + `CacheManager.clearAll()` 清 Room `cache_entries` 表；不清理 Coil 磁盘/内存图片缓存与 KSafe）-> 取消旧 `cacheSizeJob` 并重启统计。
   - **诊断日志分享链路**：`OnShareDiagnosticLogs`（`1587-1618`，`viewModelScope.launch`）-> `diagnosticSession.buildShareBundle()` -> `shareManager.shareFile("komi-store-diagnostics.txt", ...)`（纯本地采集分享，无网络请求）。
2. **`FeedbackViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/feedback/FeedbackViewModel.kt:28-182`）**：
   - 宿主作用域：`FeedbackBottomSheet.kt:55` 通过 `koinViewModel()` 获取，其 `ViewModelStoreOwner` 为当前路由 `TweaksScreen` 的 `NavBackStackEntry`（与 `TweaksViewModel` 同寿命）；
   - `init`（`41-45`，`viewModelScope.launch`）调用 `collectDiagnostics()`（`146-173`）：读取多项本地 `TweaksRepository` 偏好及 `userSessionRepository.getUser().firstOrNull()`（唯一潜在出网点：已登录且缓存未命中时发起 `GET /user`）；
   - `send(channel)`（`107-129`，`viewModelScope.launch`）：本地拼装 `mailto:` 或 GitHub Issue URL 后调 `browserHelper.openUrl(url)` 跳转外部应用，`delay(250)` 后重置表单，不直接发起 HTTP 请求。
3. **`MirrorPickerViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/mirror/MirrorPickerViewModel.kt:29-240`）**：
   - **底层独立作用域**：`MirrorRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/mirror/MirrorRepositoryImpl.kt:43-98`，DI 绑定 `SharedModule.kt:191-205`）在构造时通过注入的全局 `appScope.launch` 执行旧 DataStore 迁移、加载缓存/内置镜像表，并在缓存超 1 小时 TTL（`cacheTtlMs = 3_600_000`）时自动执行 `refreshCatalog()`（`MirrorApiClient.fetchList()` -> `BackendApiClient.getMirrorList()`）；同时启动 `ProxyManager.startMirrorCollector(repo, appScope)`；
   - **页面内 4 条网络调用链（全部在 `MirrorPickerViewModel.viewModelScope.launch`，均未保存 `Job`）**：
     - `init`（`59`）与 `OnMeasureLatencies`（`92-94`）-> `measureLatencies(force)`（`156-163`）-> `MirrorRepositoryImpl.measureLatencies()`（`159-169`）-> `MirrorLatencyProbeImpl.probe(mirrors)`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/mirror/MirrorLatencyProbeImpl.kt:22-73`）：使用单例 `HttpClient(qualifier = named("test"))`（`SharedModule.kt:185-189,360-366`，固定 `ProxyConfig.System`，不感知 `ProxyManager`），在 `coroutineScope` 内以 `Semaphore(6)` 并发探测全部镜像，每个镜像串行执行冷探（12s 超时）+ 热探（5s 超时）GET 并读完 `bodyAsText()`，取较小延迟；
     - `OnAutoPickFastest`（`96-98`）-> `pickFastest()`（`165-183`）-> 再次调用 `mirrorRepository.measureLatencies()`（同上 6 并发全量冷热探针）-> 选出最快可用 Release 镜像写入 `setPreference(...)`；
     - `OnTestConnection`（`100-102`）-> `runTest()`（`186-231`）：直接使用注入的 `testHttpClient`（即 `HttpClient(named("test"))`，`ViewModelsModule.kt:199-203`）在 `withTimeoutOrNull(5_000ms)` 内 `GET MirrorRewriter.probeUrl(template)`；
     - `OnRefreshCatalog`（`104-106`）-> `refresh()`（`233-239`）-> `MirrorRepositoryImpl.refreshCatalog()` -> `BackendApiClient.getMirrorList()`（注意：当前 `MirrorPickerRoot.kt` UI 未提供触发 `OnRefreshCatalog` 的按钮）。
4. **`HostTokensViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/hosttokens/HostTokensViewModel.kt:35-381`）**：
   - **底层独立作用域**：`HostTokenRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/HostTokenRepositoryImpl.kt:38,47-50`）私建 `initScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` 在构造时预加载 KSafe 中的加密 Token 列表；
   - **保存与校验出网链路**：`OnAddConfirm` -> `persistDraft()`（`231-260`，`viewModelScope.launch`）-> `HostTokenRepositoryImpl.set(...)`（KSafe 写入，受 `rmwLock` 互斥保护）-> `closeDraft()` -> 自动调用 `validateExisting(host, fromAdd = true)`（`305-360`）；手动点击校验按钮亦调用 `validateExisting(host)`；
   - `validateExisting`（`viewModelScope.launch`，per-host `validatingHosts` Set 门控，无 `Job` 保存）-> `HostTokenRepositoryImpl.validate(host, token)`（`HostTokenRepositoryImpl.kt:93-142`）：使用单例 `HttpClient(qualifier = named("test"))`（`SharedModule.kt:353-358`，静态 `ProxyConfig.System`）发送 `GET https://api.github.com/user` 或 `GET https://$host/api/v1/user`（携带 `Authorization: token $token`），解析 `login`、`X-OAuth-Scopes`、`X-RateLimit-Remaining`；若 `fromAdd == true` 且校验成功且未填写 `displayName`，自动二次写 KSafe 将 `login` 设为显示名。
5. **`SkippedUpdatesViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/skipped/SkippedUpdatesViewModel.kt:17-73`）**：
   - `init`（`27-47`）订阅 Room `installedAppsRepository.getAppsWithSkippedReleaseTag()`；
   - **`OnUnskip` 间接接入 `UpdateTasks` 链路**：`unskip(packageName)`（`55-72`，`viewModelScope.launch`，无防重入）-> `installedAppsRepository.setSkippedReleaseTag(packageName, null)` 写 Room -> 立即调用 `installedAppsRepository.checkForUpdates(packageName)`（内部转交 `UpdateTasks` 调度执行单应用更新检查网络请求）。
6. **`HiddenRepositoriesViewModel`（`feature/tweaks/presentation/src/commonMain/kotlin/zed/rainxch/tweaks/presentation/hidden/HiddenRepositoriesViewModel.kt:17-87`）**：
   - `init` 订阅 Room `HiddenReposRepositoryImpl.getAllHiddenRepos()`（`HiddenRepoDao`），`OnUnhide`/`OnUnhideAll` 纯本地删库，无网络调用。
7. **`AppInfoViewModel`（`AppInfoViewModel.kt:8-13`）与 `LicensesViewModel`（`LicensesViewModel.kt:16-55`）**：
   - `AppInfoViewModel` 仅同步读取 `appVersionInfo.versionName`，无协程与 API 请求；`AppInfoRoot.kt:251-291` 中 5 个社交瓷砖经 `GitHubStoreImage`（Coil）请求 `https://cdn.simpleicons.org/{telegram|discord|mastodon|reddit|github}/000000`；
   - `LicensesViewModel` 在 `init` 中 `viewModelScope.launch` 读取本地资源 `Res.readBytes("files/licenses.json")`，无网络请求。

#### 14.3 并发、去重、缓存与取消现状事实
- **是否接入 `UpdateTasks`**：主设置页与其余 5 个子页均未接入；唯独 `SkippedUpdatesViewModel.unskip()`（`SkippedUpdatesViewModel.kt:63`）经 `InstalledAppsRepository.checkForUpdates(packageName)` 间接接入 `UpdateTasks`。
- **并发与防重入细节**：
  - `TweaksViewModel`：`OnProxyTest(scope)` 与 `OnMasterProxyTest` 均有 `isTestInProgress` 门控防重入；`refreshCacheSize()` 通过 `cacheSizeJob?.isActive == true` 去重；`OnClearDownloadsConfirm`、`OnShareDiagnosticLogs`、`OnUpdateCheckIntervalChanged`（拖动滑块每步立即触发一次 `setUpdateCheckInterval` + `updateScheduleManager.reschedule`）均无防抖或 `Job` 替换；
  - `MirrorPickerViewModel`：`measureLatencies()`、`pickFastest()`、`runTest()`、`refresh()` 均未保存 `Job` 且入口均无状态门控；UI 侧 `MirrorPickerRoot.kt:164` 的 `Pick fastest` 整行在 `isMeasuringLatencies == true` 时未禁用，测速期间点击会与 `init` 自动测速或手动测速并发运行多轮 6 并发探针并互相覆写 `_measuredLatencies` 与 `isMeasuringLatencies`；
  - `HostTokensViewModel`：`validateExisting(host)` 有 per-host `validatingHosts` Set 门控，但未保存 per-host `Job`；删除某 host（`deleteHost`，`262-284`）仅清理状态集合而不取消该 host 在途的 `validateExisting` 协程，后者返回后会将已删除 host 的 `ValidationLine` 回写到 `validationByHost`；
  - `SkippedUpdatesViewModel`：`unskip(packageName)` 无 per-package 防重入，连点可并发触发多次 `checkForUpdates`。
- **缓存**：代理/主题/翻译/更新偏好/Mirror 目录与选择/Host Token 均经 KSafe 加密持久化；Mirror 目录带 1 小时内存+磁盘 TTL 缓存（冷启动按 TTL 刷新），本地实测延迟仅存于 `MirrorRepositoryImpl._measuredLatencies` 内存 `MutableStateFlow`；`SkippedUpdates`/`HiddenRepositories` 为 Room 持久化。
- **取消**：`ProxyTesterImpl`、`MirrorLatencyProbeImpl`、`HostTokenRepositoryImpl`、`TweaksViewModel`、`MirrorPickerViewModel`、`HostTokensViewModel`、`SkippedUpdatesViewModel`、`HiddenRepositoriesViewModel`、`LicensesViewModel` 的异常分支均显式重抛 `CancellationException`；所有页面级任务在页面出栈时随 `viewModelScope` 取消。

#### 14.4 状态与错误反向呈现事实
- 全部测试、测速、校验网络请求均不走 `GitHubClientProvider`（`ProxyTesterImpl` 用临时客户端，Mirror 测速/测试与 Host Token 校验用 `HttpClient(named("test"))`，Mirror 目录刷新走 `BackendApiClient`），因此**不触发**全局 `RateLimitDialog` 或 `SessionExpiredDialog`（唯一例外：`FeedbackViewModel.collectDiagnostics()` 内 `userSessionRepository.getUser().firstOrNull()` 缓存未命中时走 `GitHubClientProvider`）。
- 错误呈现：
  - `TweaksRoot`：代理校验/保存/测试结果、缓存清理、诊断分享失败全部经 `Channel` 发至 `KomiToastState`；自定义 Forge 和自定义 Installer Attribution 校验错误在表单内联展示；
  - `MirrorPickerRoot`：单次测试结果内联展示于按钮下方（`TestResult` 区分 Success/HttpError/Timeout/DnsFailure/Other）；全部镜像无响应或选中镜像被服务端移除经 Toast 提示；测速单项失败静默记为不可达（不写入延迟 map）；
  - `HostTokensRoot`：表单格式校验内联报错；Token 校验结果直接渲染于对应行副标题（绿色/普通色显示登录名与剩余配额，红色显示 HTTP 状态或不可达错误）；保存/删除/撤销失败发 Toast；
  - `SkippedUpdatesRoot` / `HiddenRepositoriesRoot`：操作成功与失败均发 Toast；
  - `LicensesRoot`：资源读取失败展示红色错误文案。

#### 14.5 场景生命周期与注册/注销现状事实
- **脱离调用方作用域源点**：
  1. `MirrorRepositoryImpl`（`MirrorRepositoryImpl.kt:64`，`SharedModule.kt:198-203`）：在全局 `appScope` 执行冷启动迁移、超 1h 自动拉取镜像列表以及 `ProxyManager.startMirrorCollector`；
  2. `ProxyRepositoryImpl.kt:38`、`TweaksRepositoryImpl.kt:46`、`HostTokenRepositoryImpl.kt:38`：各自私建 `CoroutineScope(SupervisorJob() + Dispatchers.Default)` 在构造时执行异步迁移或预加载。
- **场景 A（切 Tab）**：主设置页及全部 6 个子页均为从 `Profile` 压栈进入的独立全屏路由，不触发 BottomNav `saveState/restoreState`。
- **场景 B（压栈遮挡 `Tweaks -> MirrorPicker / HostTokens / SkippedUpdates / HiddenRepositories`）**：从 `TweaksRoot` 压栈跳转任一子页时，`TweaksViewModel`（以及已创建挂载在同 `NavBackStackEntry` 上的 `FeedbackViewModel`）保持存活，正在进行的代理测试或清理任务继续跑完并向 `Channel(BUFFERED)` 投递事件，返回 `TweaksRoot` 后重触发 `ON_RESUME` 刷新缓存大小与电池优化卡片并消费缓冲 Toast。
- **场景 C（宽屏双栏 / Desktop `TweaksDesktopContent` 切换左侧分组）**：桌面端 `TweaksDesktopContent`（`TweaksDesktopContent.kt:161-190`）在单个 `TweaksViewModel` 内切换 `state.desktopSection`（`LOOK/CONNECTIVITY/PRIVACY/APP`），切换分组卸载旧分组 UI 但**不会取消** `TweaksViewModel` 中正在进行的单作用域或主代理三探针测试协程，测试完成后仍会在顶部弹出 Toast。
- **场景 D（Dialog / BottomSheet / 折叠区开关）**：
  - **代理折叠区与 `PasteProxyUrlSheet`**：收起主代理或分作用域折叠区（`OnConnectionMasterExpandToggle` / `OnProxyScopeExpandToggle`）或关闭 `PasteProxyUrlSheet` **不取消**正在进行的 `OnProxyTest` / `OnMasterProxyTest` 协程；
  - **`FeedbackBottomSheet`**：其 `FeedbackViewModel` 绑定在 `TweaksScreen` 的 `NavBackStackEntry` 而非 Sheet 自身，关闭弹窗仅调用 `resetForm()` 清空表单文字，**不销毁 `FeedbackViewModel` 也不取消 `collectDiagnostics()` 或 `send()` 协程**，再次打开复用已采集的 `diagnostics`；
  - **`ClearDownloadsDialog` / `ClearSeenHistorySheet`**：点击确认即先关弹窗再在 `TweaksViewModel.viewModelScope` 内执行异步删文件/删库；
  - **`CustomMirrorDialog`（`MirrorPickerRoot`）**：纯表单弹窗无网络请求；
  - **`PickerDialog` / `AddTokenDialog`（`HostTokensRoot`）**：确认保存后立即关闭弹窗，随后在 `HostTokensViewModel.viewModelScope` 自动发起 `validateExisting(host)`，关闭弹窗不取消任何校验请求；
  - **`ExternalInstallerPickerSheet`**：打开时触发一次本地 `externalInstallerRepository.listInstallers()`，关闭仅改布尔标志不取消协程。
- **场景 E（快切操作/滑块拖动/连点）**：
  - 拖动更新检查间隔滑块（`IntervalBlock`）每经过一个刻度即刻发射一次 `OnUpdateCheckIntervalChanged` -> 写 KSafe + `updateScheduleManager.reschedule(hours)`（无防抖）；
  - 在 `MirrorPickerRoot` 测速进行中点击 `Pick fastest` 整行会并发第二轮 6 并发冷热探针；
  - 在 `HostTokensRoot` 中正在校验某 host 时点击删除该 host，原校验协程不被取消，返回后会向 `validationByHost` 写入残留条目；
  - 在 `TweaksRoot` 切语言后，Android 立即触发配置变更与多处监听语言流的仓库重算，Desktop 弹重启提示 Toast。
- **场景 F（旋转重建/跨越断点）**：各页面 ViewModel 均跨配置变更存活；但 `TweaksRoot` 在 `ON_RESUME` 重触发 `refreshCacheSize()`（若已活跃则跳过）与 `evaluateBatteryOptimizationCard()`；`MirrorPickerViewModel` 存活期间不重复执行 `init` 自动测速，出栈重进因 `_measuredLatencies` 非空（存于单例 `MirrorRepositoryImpl`）也会跳过自动测速（`if (!force && state.value.measuredLatencies.isNotEmpty()) return@launch`）。
- **场景 G（列表快滚与多图）**：仅 `AppInfoRoot` 中 5 个 `SocialTile` 通过 `GitHubStoreImage` 加载 `cdn.simpleicons.org` 远程图标；其余子页均无远程图片加载。
- **场景 H（长寿命 vs 页面绑定）**：
  - 退出 `TweaksRoot` / `MirrorPickerRoot` / `HostTokensRoot` / `SkippedUpdatesRoot` 时，未完成的代理测试、6 并发镜像测速、Token 校验均随页面 `viewModelScope` 取消；
  - 例外 1：`SkippedUpdatesViewModel.unskip()` 调用的 `installedAppsRepository.checkForUpdates(packageName)` 经 `UpdateTasks` 调度执行，其底层任务调度行为取决于 `UpdateTasksImpl` 实现（与单页 `viewModelScope` 协作取消）；
  - 例外 2：`MirrorRepositoryImpl` 冷启动超 1h 自动刷新镜像目录与 `ProxyManager.startMirrorCollector` 运行在全局 `appScope`，不随任何页面退出而注销；
  - 例外 3：`TweaksViewModel` 修改更新检查周期/开关后提交给 `UpdateScheduleManager`（WorkManager / Desktop 定时器）持久化常驻运行。

---

## 第二部分：`core/data` 与 `core/presentation` 非页面后台、下载、缓存与图片入口事实

### 2.1 后台外部应用扫描、签名指纹种子与公告刷新

#### 2.1.1 `ExternalImportRepositoryImpl` 与平台外部扫描器
- **启动触发与作用域**：
  - Android 端 `GithubStoreApp.onCreate` 调用 `scheduleInitialExternalScan()`（`androidApp/src/main/kotlin/zed/rainxch/githubstore/app/GithubStoreApp.kt:47-107`）与 `scheduleSigningSeedSync()`（`GithubStoreApp.kt:108-117`），均在其私有 `appScope`（`CoroutineScope(SupervisorJob() + Dispatchers.IO)`，`GithubStoreApp.kt:43`）中启动。
  - `ExternalImportViewModel` 在组合触发 `ExternalImportAction.OnStart`（`feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/import/ExternalImportRoot.kt:48-84`、`ExternalImportViewModel.kt:57-226`）时于 `viewModelScope` 中执行手动或初始扫描，退出时受 `ViewModel` 生命周期约束。
- **核心函数、并发与限流参数**（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/ExternalImportRepositoryImpl.kt`）：
  - `pendingCandidatesFlow()` / `pendingCandidateCountFlow()`：`ExternalImportRepositoryImpl.kt:60-70` 暴露待处理候选流 `candidateSnapshot` 与数量流。
  - `scheduleInitialScanIfNeeded()`：`ExternalImportRepositoryImpl.kt:71-85, 624-641` 检查初始扫描时间戳键 `K_INITIAL_SCAN_AT`（`:698`）及历史迁移标记，未完成则执行首次全量扫描。
  - `runFullScan(includeUnverified)` & `runDeltaScan(changedPackageNames)`：`ExternalImportRepositoryImpl.kt:86-192` 调用平台 `ExternalAppScanner` 获取设备包列表，并在匹配前调用 `pruneExpiredSkips()`（`:618-621`，按 `SKIP_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000`（`:701`，7 天）清理过期跳过记录）。
  - `resolveMatches(candidates)`：`ExternalImportRepositoryImpl.kt:193-351` 执行三类远端/本地匹配控制参数：
    - 后端批量匹配 API：按 `MATCH_BATCH_SIZE = 25`（`:727`）分片调用 `ExternalMatchApiSelector`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ExternalMatchApiSelector.kt:1-31`），由 `tweaks.getExternalMatchSearchEnabled()` 流控制路由到 `BackendExternalMatchApi`（调用 `BackendApiClient.postExternalMatch`，`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/BackendExternalMatchApi.kt:1-26`）或本地 `MockExternalMatchApi`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ExternalMatchApi.kt:1-8`、`ExternalImportRepositoryImpl.kt:257-350`）。
    - Forgejo 实例搜索：`forgejoSearchHosts()` 与 `searchForgejoHostForSuggestions()`（`ExternalImportRepositoryImpl.kt:651-696`）最多查询 `FORGEJO_SEARCH_MAX_HOSTS = 5`（`:703`）个 host、候选预算 `FORGEJO_SEARCH_CANDIDATE_BUDGET = 12`（`:706`）、单 host 并发信号量 `FORGEJO_SEARCH_CONCURRENCY = 8`（`Semaphore(8)`，`:710`）、单次超时 `FORGEJO_SEARCH_PER_CALL_TIMEOUT_MS = 4_000L`（`:712`）、每页上限 `FORGEJO_SEARCH_LIMIT = 5`（`:704`）。
    - Release 存在性复核：`dropSuggestionsWithoutReleases()` / `hasInstallableRelease()`（`ExternalImportRepositoryImpl.kt:352-419`）总上限 `RELEASE_VERIFY_BUDGET = 60`（`:717`）、单次超时 `RELEASE_VERIFY_TIMEOUT_MS = 5_000L`（`:718`）、分页大小 `RELEASE_VERIFY_PAGE_SIZE = 10`（`:719`）。
  - `syncSigningFingerprintSeed()`：`ExternalImportRepositoryImpl.kt:565-617` 按 `SIGNING_SEED_SYNC_INTERVAL_MS = 24 * 60 * 60 * 1000L`（`:700`，24 小时）间隔从 `BackendApiClient.getSigningSeeds`（`BackendApiClient.kt:368-394`）分页拉取签名种子，最多拉取 `MAX_SEED_PAGES = 50`（`:732`）页写入本地指纹库。
  - 平台扫描器：`AndroidExternalAppScanner`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/external/AndroidExternalAppScanner.kt:14-141`）通过 `PackageManager` 扫描非系统非商店预装包，`GRANT_THRESHOLD = 30`（`:134`）；桌面端 `DesktopExternalAppScanner`（`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/external/DesktopExternalAppScanner.kt:7-20`）返回 `isPermissionGranted() = true`（`:8`）且 `snapshot()` 返回空列表（`:17`）。

#### 2.1.2 `AnnouncementsRepositoryImpl` 与 `AnnouncementsCacheStoreImpl`
- `AnnouncementsRepositoryImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/AnnouncementsRepositoryImpl.kt:24-171`）：
  - `observeFeed()`（`:43-71`）结合本地缓存与配置输出公告列表；
  - `refresh()`（`:80-104`）调用 `BackendApiClient.getAnnouncements()`（`BackendApiClient.kt:405-414`），维护内部 `lastRefreshFailed` `MutableStateFlow`；
  - `parseAndFilter()`（`:136-169`）按平台、安装器类型、应用版本号、过期时间与发布时间过滤公告条目。
- `AnnouncementsCacheStoreImpl`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/AnnouncementsCacheStoreImpl.kt:25-87`）：
  - 初始化私有未受管控的 `migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`（`:30`）执行从 DataStore 到 `KSafe`（键 `K_CACHED_PAYLOAD = "announcements_cached_payload"`，`:85`）的迁移函数 `migrateIfNeeded()`（`:59-83`）。
- UI 生命周期挂载：`AnnouncementsViewModel`（`feature/profile/presentation/src/commonMain/kotlin/zed/rainxch/profile/presentation/announcements/AnnouncementsViewModel.kt:24-194`）在 `AppNavigation` 根部通过 `koinViewModel()` 实例化（`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/navigation/AppNavigation.kt:105`），而非在公告页内部创建，在导航图存活期间常驻。

---

### 2.2 下载编排、原生下载器、前台服务与安装交接链路

#### 2.2.1 `DefaultDownloadOrchestrator` 队列与状态流转
- **并发与作用域**（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/services/DefaultDownloadOrchestrator.kt`）：
  - Koin `single`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:304-318`），注入全局 `appScope: CoroutineScope`（`DefaultDownloadOrchestrator.kt:53`）。
  - 并发上限 `DEFAULT_MAX_CONCURRENT = 3`（`:58`），轮询间隔 `QUEUE_POLL_DELAY_MS = 200L`（`:59`）。
  - `enqueue(spec)`（`:76-148`）：若 `spec.packageName` 已有排队条目且新 `InstallPolicy` 优先级更高，则原地升级 `installPolicy`（优先级顺序为 `DeferUntilUserAction = 0 < InstallWhileForeground = 1 < AlwaysInstall = 2`，`:109-113, 1064-1069`）；首次入队时触发 `maybeReclaimOrphanedPartials()`（`:121, 149-178`）并在 `appScope.launch` 中启动 `runDownload(spec)`（`:124-147, 183-380`）。
- **下载、源失效恢复与校验**（`DefaultDownloadOrchestrator.kt:183-380`）：
  - `runDownload` 在轮询到并发槽位空余后调用 `multiSourceDownloader.download(...)`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/download/MultiSourceDownloaderImpl.kt:19-58`）；
  - `MultiSourceDownloaderImpl.mirrorFirstWithFallback`（`:37-58`）读取 `ProxyManager.currentMirror()` 对 `TrafficKind.RELEASE_ASSET` 重写 URL（`MirrorRewriter.applyTemplate`），镜像失败后自动以 `bypassMirror = true` 回退直连（使用 `channelFlow { ... }.flowOn(Dispatchers.IO)`）；
  - 捕获 `AssetSourceGoneException` 时依次尝试 `assetSourceRefetcher.refetch(spec)`（`DefaultAssetSourceRefetcher.kt:23-55` 使用 `GitHubClientProvider.client` 请求 `GET /repos/{owner}/{repo}/releases?per_page=10`、`RELEASE_WINDOW = 10`）及 `resolveTrackedReplacement(spec)`（`:405-447`），若命中 GitHub 私有资产再走 `retryViaAuthenticatedAssetApi`（`:229-380, 381-404`）；
  - 文件落盘后通过 `digestVerifier.verify(filePath, expectedDigest)`（`:314`）校验 SHA-256，若校验不匹配则绕过镜像重新下载并二次验证（`:348`）。
- **安装策略与退场/取消/孤儿收编**（`DefaultDownloadOrchestrator.kt:371-1046`）：
  - `InstallPolicy.AlwaysInstall`：下载完成后直接进入 `runInstall`（`:375, 448-505`）；
  - `InstallPolicy.InstallWhileForeground`：调用 `parkForUser(effectiveSpec, filePath, notify = false)`（`:376, 542-590`）；
  - `InstallPolicy.DeferUntilUserAction`：调用 `parkForUser(effectiveSpec, filePath, notify = true)`（`:377, 542-590`），发送待安装通知；
  - `downgradeToDeferred(packageName)`（`:617-682`）：将处于 `InstallWhileForeground` 的任务降级为 `DeferUntilUserAction`（`:638-643`），使页面退出后仍可在 `appScope` 完成下载并在完成后停靠提醒安装；
  - `cancel(packageName)`（`:691-752`）、`resume(packageName)`（`:753-758`）、`retry(packageName)`（`:759-791`）、`discard(packageName)`（`:792-863`）、`installPending(packageName)`（`:864-898`）、`adoptUntrackedDownload`（`:952-1028`）。

#### 2.2.2 `AndroidDownloader` 与 `DesktopDownloader` 原生分块与流式下载
- 两者均直接使用原生 `okhttp3.OkHttpClient`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidDownloader.kt:57-609`、`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/DesktopDownloader.kt:55-594`）。
- **文件级锁与 `.part` / `.part.meta` 续传**：
  - 使用按目标文件名分配的 `nameLocks` 保证单文件互斥写入；
  - 使用 `.part` 与 `.part.meta`（`PartialNaming.PART_SUFFIX` / `META_SUFFIX`，`core/data/src/commonMain/kotlin/zed/rainxch/core/data/download/PartialDownload.kt:5-7`）保存 `PartialIdentity`（`readIdentity` / `writeIdentity`，`AndroidDownloader.kt:416-434`、`DesktopDownloader.kt:408-426`），发生标签/大小/ETag 不一致时抛出 `PartialRestart`，受 `MAX_RESTARTS = 2`（`AndroidDownloader.kt:607`、`DesktopDownloader.kt:592`）限制；
  - 外层重试使用 `PartialRetry`（`PartialDownload.kt:209-216`，`MAX_ATTEMPTS = 3`）；
  - 请求头带 `Range: bytes=<offset>-`，GitHub 域名请求附加 `Authorization: Bearer <token>`（`GithubAssetAuth.isGithubHost`），`api.github.com` 附加 `Accept: application/octet-stream`（`AndroidDownloader.kt:408-410`、`DesktopDownloader.kt:400-402`）；
  - 响应体以 `response.body.byteStream()` + 64KB 缓冲区（`BUFFER_SIZE = 64 * 1024` / `DEFAULT_BUFFER_SIZE = 64 * 1024`，`AndroidDownloader.kt:346-348, 606`、`DesktopDownloader.kt:338-340, 591`）顺序流式写入 `.part`，完成后 `moveAtomic`（`AndroidDownloader.kt:460-475`、`DesktopDownloader.kt:452-467`）。
- **取消与孤儿清理**：
  - `cancelDownload(fileName)`（`AndroidDownloader.kt:564-576`、`DesktopDownloader.kt:550-561`）记录 `cancelRequested` 并取消活动中的 `okhttp3.Call`，保留 `.part` 供 `resume`；`discardPartial`（`AndroidDownloader.kt:577-589`、`DesktopDownloader.kt:562-574`）删除 `.part`/`.part.meta`；
  - `reclaimOrphanedPartials(claimedNames)`（`AndroidDownloader.kt:476-527`、`DesktopDownloader.kt:468-519`）清理未被当前队列认领且满足 `OrphanPolicy.classify` 的残余 `.part` 文件。

#### 2.2.3 前台服务、通知观察与广播动作（Android / Desktop）
- **`DownloadForegroundService`**：`AndroidManifest.xml:217-221` 声明为 `android:foregroundServiceType="dataSync"`；实现见 `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/DownloadForegroundService.kt:14-113`，超时回调 `onTimeout`（`:17-27`）主动调用 `stopSelf()`（含 API >= 34 dataSync 前台服务时限超时处理）。
- **`DownloadForegroundController`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/DownloadForegroundController.kt:12-82` 控制启停前台服务（`ensureRunning` `:24-62`、`stop` `:63-81`）。
- **`DownloadNotificationObserver`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/DownloadNotificationObserver.kt:15-133` 由 `GithubStoreApp.startDownloadNotificationObserver()`（`GithubStoreApp.kt:118-121`）在 Koin 全局 `appScope` 上启动订阅 `downloadOrchestrator.downloads`，进度节流间隔 `PROGRESS_UPDATE_INTERVAL_MS = 400L`（`:131`），并在全部活跃下载结束时停止前台服务与清除进度通知。
- **`DownloadCancelReceiver`**：`AndroidManifest.xml:194-200` 静态注册广播接收器；`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/DownloadCancelReceiver.kt:14-86` 在 `onReceive` 中使用 `goAsync()` 并在 Koin 全局 `CoroutineScope` 异步调用 `downloadOrchestrator.cancel` / `resume` / `discard`（对应通知按钮 `ACTION_CANCEL` / `ACTION_RESUME` / `ACTION_DISCARD`）。
- **通知投递实现**：`AndroidDownloadProgressNotifier`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidDownloadProgressNotifier.kt:17-150`）、`AndroidPendingInstallNotifier`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidPendingInstallNotifier.kt:16-100`）、桌面端无操作占位实现 `DesktopDownloadProgressNotifier`（`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/DesktopDownloadProgressNotifier.kt:1-17`）。

#### 2.2.4 安装交接链与系统安装串行闸
- **`DefaultSystemInstallSerializer`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/services/DefaultSystemInstallSerializer.kt:9-60`（Koin `single`，`SharedModule.kt:319-324`）通过 `awaitFreeAndMarkPending`（`:12-47`）序列化系统安装弹窗；由 `MainActivity.onResume()`（`androidApp/src/main/kotlin/zed/rainxch/githubstore/MainActivity.kt:139-143`）调用 `onAppResumed()`（`:54-60`）以及失败/完成后调用 `markCompleted(packageName)`（`:48-53`）解除挂起。
- **`AndroidInstaller` 与 `SilentInstallerDispatcher`**：
  - `AndroidInstaller`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidInstaller.kt:25-267`）通过 `ACTION_VIEW` + `FileProvider` 启动系统安装界面并返回 `InstallOutcome.DELEGATED_TO_SYSTEM`（保留待安装文件至 `PackageEventReceiver` 证实版本落地）；
  - `SilentInstallerDispatcher`（`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/installer/SilentInstallerDispatcher.kt:27-329`）注入 `scope: CoroutineScope`（`:34`）持续监听 `tweaksRepository.getInstallerType()`（`observeInstallerPreference()`，`:49-69`），对 `SHIZUKU`/`DHIZUKU`/`ROOT` 模式通过对应后台服务直接安装并返回 `InstallOutcome.COMPLETED`（`:115-246`），失败后视情形回退标准安装。
- **`DesktopInstaller`**：`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/DesktopInstaller.kt:24-800+` 按操作系统（Windows/macOS/Linux deb/rpm/pacman/AppImage/Flatpak）与终端打开安装。
- **页面退出对下载与安装的交接行为**：
  - `DetailsViewModel` 在 `downloadAsset`（`feature/details/presentation/src/commonMain/kotlin/zed/rainxch/details/presentation/DetailsViewModel.kt:2638-2699`）以 `InstallPolicy.DeferUntilUserAction` 入队；若任务处于前景可安装策略，在 `DetailsViewModel.onCleared()`（`:2754-2765`）调用 `downloadOrchestrator.downgradeToDeferred(packageKey)`（`:2762`）。
  - `AppsViewModel` 更新任务（`updateSingleApp`，`feature/apps/presentation/src/commonMain/kotlin/zed/rainxch/apps/presentation/AppsViewModel.kt:1334-1553`）根据安装器类型设置 `AlwaysInstall`（Shizuku/Dhizuku/Root）或 `InstallWhileForeground`（默认/第三方，`:1395-1402`）；在 `waitForOrchestratorReady`（`:1851-1891`）等待文件就绪并执行 `systemInstallSerializer.awaitFreeAndMarkPending` + `installer.install`（`:1472-1476`），取消更新任务会调用 `cleanupUpdate` 与清除 pending 状态（`:1501-1510`）。

---

### 2.3 后台 Worker、系统广播与任务协调器

#### 2.3.1 WorkManager 定时与即时检查任务
- **`UpdateScheduler`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/UpdateScheduler.kt:15-122` 注册 WorkManager 周期与一次性任务：
  - `UpdateCheckWorker`（周期默认 `DEFAULT_INTERVAL_HOURS = 12L`，`:16, 19-82`）：约束 `NetworkType.CONNECTED`（`:26, 58`），`BackoffPolicy.EXPONENTIAL` 起始退避 30 分钟；
  - `AutoUpdateWorker`（`:83-109`）：约束 `NetworkType.CONNECTED`（`:87`），`BackoffPolicy.EXPONENTIAL` 起始退避 15 分钟；
  - `AndroidManifest.xml:202-206` 声明 `androidx.work.impl.foreground.SystemForegroundService` 为 `dataSync`。
- **`UpdateCheckWorker`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/UpdateCheckWorker.kt:35-230`
  - `doWork()` 以 `withContext(BackgroundRequest()) { runCheck() }`（`:48`）携带后台请求标记，使 `BackendApiClient` 切换请求头；
  - `runCheck()`（`:50-107`）调用 `UpdateTasks.checkAll(trigger = UpdateCheckTrigger.BackgroundPeriodic)` 或经由 `InstalledAppsRepositoryImpl.checkAllForUpdates()` 进行全局检查，重算次数上限 `MAX_RETRY_ATTEMPTS = 3`（`:228`）；
  - `runPeriodicExternalDeltaScan()`（`:108-136`）在后台检查窗口内最多扫描 `MAX_DELTA_PACKAGES = 50`（`:227`）个变更外部包并触发匹配解析。
- **`AutoUpdateWorker`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AutoUpdateWorker.kt:41-385`
  - `doWork()` 以 `withContext(BackgroundRequest()) { runAutoUpdate() }`（`:56`）运行，读取发现的新版本并调用 `updateApp(app)`（`:147-271`）下载与通过支持静默安装器的通道安装。

#### 2.3.2 系统广播接收器与开机恢复
- **`BootReceiver`**：`AndroidManifest.xml:169-175` 静态注册；`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/BootReceiver.kt:12-60` 在 `ACTION_BOOT_COMPLETED`（`:17`）下使用 `runBlocking`（`:22, 37`）读取 `tweaksRepository` 开关与检查周期，同步调用 `UpdateScheduler.schedule` 或 `UpdateScheduler.cancel`（`:46-52`）。
- **`PackageEventReceiver`**：`AndroidManifest.xml:177-191` 静态注册，且 `GithubStoreApp.registerPackageEventReceiver()`（`GithubStoreApp.kt:158-179`）在应用进程启动时另行通过 `PackageEventReceiver.createIntentFilter()` 动态注册；实现见 `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/PackageEventReceiver.kt:37-440`：
  - 类内自建私有 `private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`（`:54`）；
  - `onReceive()`（`:84-123`）调用 `goAsync()` 在上述私有 `scope` 中串行化单包锁 `eventLocks`（`Mutex`，`:429`）；
  - 已追踪应用安装落地时更新版本记录、清理待安装挂起状态及 `.apk` 停靠文件（`handleTrackedInstall` / `settlePendingFromEvent`，`:164-228`）；
  - `getBackstopScope().launch`（优先 Koin `appScope`，回退私有 `scope`，`:82`）在后台执行外部包增量扫描 `externalImportRepository.runDeltaScan`、触发版本重验、或包卸载后延迟 `UNLINK_RETRY_DELAY_MS = 1_000` ms（`:423`）再校验是否真卸载（防止系统覆盖升级误删记录，`onPackageRemoved` `:360-421`）。
- **`AndroidPackageMonitor` / `DesktopPackageMonitor`**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidPackageMonitor.kt:15-139` 在 `Dispatchers.IO` 下通过 `PackageManager` 查询安装包与签名指纹；`DesktopPackageMonitor`（`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/DesktopPackageMonitor.kt:7-17`）为空桩实现（`canEnumerateInstalledPackages() = false`）。

#### 2.3.3 `UpdateTasksImpl`、`CheckAllRunner`、`GatewayWindowFetcher` 与 `DefaultNetworkGateway` 协同边界
- **`UpdateTasksImpl`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/UpdateTasksImpl.kt:46-785`
  - 关键限制常量（`:769-783`）：并发窗口上限 `DEFAULT_IN_FLIGHT_CAP = 6`、退避最大重调度 `DEFAULT_MAX_DEFER_RETRIES = 6`、等待信号最大重调度 `DEFAULT_MAX_WAIT_SIGNAL_RETRIES = 12`、停止确认超时 `DEFAULT_STOP_CONFIRM_TIMEOUT_MS = 5_000L`、僵尸晋级等待 `DEFAULT_ZOMBIE_L1_WAIT_MS = 2_000L` / `DEFAULT_ZOMBIE_L2_WAIT_MS = 6_000L`、慢心跳与零进展超时 `DEFAULT_SLOW_HEARTBEAT_INTERVAL_MS = 2_000L` / `DEFAULT_ZERO_PROGRESS_TIMEOUT_MS = 45_000L`、手动全量检查冷却 `DEFAULT_MANUAL_CHECK_ALL_COOLDOWN_MS = 4_000L`、自动检查失败退避 `DEFAULT_AUTO_CHECK_ALL_FAILURE_BACKOFF_MS = 180_000L`。
  - 内部多处结算与停止监督使用 `withContext(NonCancellable)`（`UpdateTasksImpl.kt:325, 547, 580, 650`，覆盖 `settleWindowAttempt`、`launchWindowStopSupervisor`、`awaitZombieAndPromote`、`executeCheckAllOperation.finally`），确保取消信号到达后租约回收与状态收尾不被半途中止。
- **`CheckAllRunner`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/CheckAllRunner.kt:25-225`
  - 其内部状态容器 `RunState` 创建 `SupervisorJob(parentJob)`（`:194-195`）并于 `closeAndDetach()`（`:212-219`）仅对每个子检查任务调用 `detachWait()`（`:159, 760`），不强杀仍在被前台页面引用的单包共享窗口检查。
- **`GatewayWindowFetcher`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/GatewayWindowFetcher.kt:34-453` 在 `executeAdmittedHop`（`:119-158`）内捕获 `CancellationException` 并在 `withContext(NonCancellable)`（`:136`）中确保归还 `NetworkGateway.Lease`。
- **`InstalledAppsRepositoryImpl` & `InstalledAppsWindowCheckRunner`**：`InstalledAppsRepositoryImpl.checkForUpdatesResult`（`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/InstalledAppsRepositoryImpl.kt:114-137`）检测协程上下文中的 `BackgroundRequest` 以切换 `NormalProgress` 与 `ForegroundNeeded`；`checkAllForUpdates`（`:157-176`）以 `NormalProgress, userInitiated = false` 提交全量检查。
- **`DefaultNetworkGateway`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/DefaultNetworkGateway.kt:27-763` 在 `release`（`:115`）、`buildAuthFreezeLease.release`（`:233`）、`recoverLeakedLease`（`:473`）、`releaseFreezeByTimeout`（`:535`）、`launchPiggybackProbe`（`:666`）与 `runConnectivityJudgement`（`:686`）使用 `withContext(NonCancellable)` 更新互斥账本状态；在 `onNetworkGenerationChanged()`（`:202-208`）递增 `networkGen` 并发射可用性信号。

---

### 2.4 缓存管理与图片 / Markdown 管线

#### 2.4.1 `CacheManager`、`CacheRepositoryImpl` 与磁盘文件目录
- **`CacheManager`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/cache/CacheManager.kt:16-181`
  - 初始化时若注入 `appScope`，启动无限后台循环，每 `CLEANUP_INTERVAL_MS = 60L * 60L * 1000L`（1 小时，`:34-42, 176`）执行 `cleanupExpired()`（`:155-166`），同时删除内存 `HashMap` 与 Room `CacheDao` 过期行；单条写入上限 `MAX_DISK_CHARS = 600_000`（`:179`）。
- **`CacheRepositoryImpl`**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/CacheRepositoryImpl.kt:12-28`
  - `clearCache()`（`:23-28`）调用平台 `fileLocationsProvider.clearCacheFiles()` 删除应用下载目录与临时安装包（`AndroidFileLocationsProvider.kt:74-100`、`DesktopFileLocationsProvider.kt:115-145`），并调用 `cacheManager.clearAll()`（清空 Room `CacheDao` 与 `memoryCache`）；
  - 实际代码边界：`CacheRepositoryImpl.clearCache()` **未**清理 Coil 内存缓存与磁盘图片缓存，也**未**清理 `KSafe` 中保存的公告缓存、镜像列表缓存与令牌数据。

#### 2.4.2 Coil `SingletonImageLoader`、图片组件与 Markdown 图片探针
- **全局加载器初始化**：`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/Main.kt:64-69` 通过 `setSingletonImageLoaderFactory` 构建 `ImageLoader.Builder(context)`，仅添加 `SvgDecoder.Factory()`，未配置自定义 `OkHttpNetworkFetcherFactory` / `KtorNetworkFetcherFactory` 客户端实例、未配置独立 `memoryCache` / `diskCache` 配额限制，依赖 `core/presentation/build.gradle.kts:16` 声明的 `libs.coil3.network.ktor`（`gradle/libs.versions.toml:50, 148` 映射 `io.coil-kt.coil3:coil-network-ktor3:3.6.3`）在运行时通过 `ServiceLoader` 加载默认内部 Ktor `HttpClient`。
- **图片请求组件与作用域绑定**：
  - `GitHubStoreImage`（`core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/components/GitHubStoreImage.kt:28-88`）：使用 `rememberAsyncImagePainter(model = request)`（`:52`），请求绑定至 Composable 组合作用域，离开组合时自动取消。
  - `InstalledAppIcon` / `FallbackAppIcon`（`core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/components/InstalledAppIcon.kt:13-43`、`InstalledAppIcon.android.kt:18-86`）：Android 优先本地 `PackageManager` 读取已安装或 `.apk` 图标，不可用或桌面端回退 `AsyncImage`（`InstalledAppIcon.kt:29`）。
  - `rememberIconSeedColor`（`core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/utils/IconSeedColor.kt:16-33`、`IconSeedColor.android.kt`、`IconSeedColor.jvm.kt`）：通过 `produceState` + `SingletonImageLoader.execute` 采样 `ICON_SEED_SIZE = 96` 尺寸位图，随 Composable 退出自动取消。
- **`MarkdownImageTransformer` 全局探针锁与无界缓存**：
  - 位置：`core/presentation/src/commonMain/kotlin/zed/rainxch/core/presentation/components/markdown/MarkdownImageTransformer.kt:42-265`。
  - 调用方：通过 `koinInject<HttpClient>(qualifier = named("test"))` 注入并在以下 5 个界面 `remember` 创建：`AboutRoot.kt:97-98`、`MarkdownViewerScreen.kt:82-83`、`RepoMarkdown.kt:29-30`、`About.kt:92-96`、`WhatsNew.kt:154-158`。
  - 并发与生命周期特征：`companion object` 持有全局静态 `probeMutex`（`MarkdownImageTransformer.kt:263`）与无容量上限静态 `probeCache`（`:262`）；每张 Markdown 图片触发 `probeOnce(url)`（`:197-215`）前先抢占全局唯一 `probeMutex`，并以 `probeClient.head(url)`（`:202`）串行发出 `HEAD` 请求验证体积上限 `MAX_IMAGE_BYTES = 5L * 1024 * 1024`（`:234`）与位图尺寸上限 `MAX_BITMAP_DIMENSION_PX = 2048`（`:232`）；当某个图片项因列表滚动滑出屏幕使 `LaunchedEffect` 取消时，等待中的 `probeMutex` / 当前 `head` 协程随之取消，但已完成条目永久留在进程级静态 `probeCache` 中，且未接入 `ProxyManager`。

---

### 2.5 `#51` 专项事实 1/3：生命周期注册/注销对、独立 Scope、`NonCancellable` 与退场队列清册

#### 2.5.1 页面、Navigation 与多 Pane `ViewModel` 存活边界
- **根级常驻 `ViewModel`**：`AppNavigation`（`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/app/navigation/AppNavigation.kt:96-105`）直接持有 `appsViewModel`（`:101`）、`whatsNewViewModel`（`:104`）、`announcementsViewModel`（`:105`），生命周期与整个导航宿主一致。
- **Tab 切换状态保留**：`AppNavigation.kt:125-131, 1110-1117` 使用 `popUpTo(ExploreScreen) { saveState = true }`、`launchSingleTop = true` 与 `restoreState`，切换底部/侧边 Tab 时非当前 Tab 的 Composable 卸载，但对应的 `HomeViewModel` / `FeedViewModel` / `SearchViewModel` / `AppsViewModel` / `ProfileViewModel` / `TweaksViewModel` 在返航栈中保留，不触发 `onCleared()`。
- **双栏 Detail Pane 共享 `ViewModelStore`**：`AdaptiveDetailPaneContent.kt:43-176` 使用 `key(args)` 重置 UI 树并直接调用 `koinViewModel(key = vmKey)`（`:109, 130, 167`），未在列表与详情分栏外包裹独立局部 `ViewModelStoreOwner`。当在分栏中由 App A 切换为 App B 时，App A 的 `DetailsViewModel` 不触发 `onCleared()`，继续滞留在外层所属屏幕的 `ViewModelStore` 中直至退出该列表页。
- **全部 `ViewModel.onCleared()` 注册点（全仓仅 6 处）**：
  1. `AppsViewModel.onCleared()`（`AppsViewModel.kt:2545`）：释放自身维护的更新任务取消清理；
  2. `AuthenticationViewModel.onCleared()`（`AuthenticationViewModel.kt:711-715`）：显式取消 `countdownJob?.cancel()` 与 `pollingJob?.cancel()`；
  3. `DetailsViewModel.onCleared()`（`DetailsViewModel.kt:2754-2765`）：调用 `downloadOrchestrator.downgradeToDeferred(packageKey)`（`:2762`）；
  4. `FeedViewModel.onCleared()`（`FeedViewModel.kt:421-425`）：取消 `loadJob` 与 `pageJob`；
  5. `HomeViewModel.onCleared()`（`HomeViewModel.kt:481-485`）：取消 `loadJob` 与 `loadMoreJob`；
  6. `SearchViewModel.onCleared()`（`SearchViewModel.kt:992-995`）：取消 `currentSearchJob`。
- **关键 `DisposableEffect` 注册/反注册对**：
  1. `AppsRoot.kt:110-119`：对 `LocalLifecycleOwner.current` 注册 `LifecycleEventObserver`，于 `ON_RESUME` 派发 `AppsAction.OnLifecycleResume`，`onDispose` 移除监听。
  2. `TweaksRoot.kt:72-81`：对 `LocalLifecycleOwner.current` 注册 `LifecycleEventObserver`，于 `ON_RESUME` 刷新缓存体积与电池优化状态卡片，`onDispose` 移除监听。
  3. `MainActivity.kt:97-108`：调用 `addOnNewIntentListener` 处理深链接并在 `onDispose` 调用 `removeOnNewIntentListener`。
  4. `DesktopApp.kt:119-125`：管理窗口关闭状态钩子。

#### 2.5.2 双应用级 `appScope` 与全部独立/私有 `CoroutineScope` 清单
全仓**不存在** `GlobalScope` 调用，但存在多个进程级独立创建的 `CoroutineScope(SupervisorJob() + ...)` 实例，其中多个从无外部取消调用：

| 归属组件 | 位置与符号 | Dispatcher / Job | 关闭或取消路径 |
|---|---|---|---|
| Koin 全局共享 `CoroutineScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:97` | `SupervisorJob() + Dispatchers.IO` | 进程存活期常驻，无关闭方法（供 `DefaultDownloadOrchestrator`、`CacheManager`、`GitHubAuthApi`、`UpdateTasksImpl` 及 `PlatformModule.android.kt:98, 110, 125, 188`、`PlatformModule.jvm.kt:109` 中 `DownloadNotificationObserver`/`SilentInstallerDispatcher` 等复用） |
| Android Application 私有 `appScope` | `androidApp/src/main/kotlin/zed/rainxch/githubstore/app/GithubStoreApp.kt:43` | `SupervisorJob() + Dispatchers.IO` | **与 Koin 单例为两套独立实例**；仅由 `GithubStoreApp.kt:98-117` 发起后台扫描与种子同步，无 `cancel()` 调用（注意同文件 `:119` 与 `:165` 另通过 Koin `get<CoroutineScope>()` 获取全局作用域） |
| `PackageEventReceiver` 私有 `scope` | `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/PackageEventReceiver.kt:54` | `SupervisorJob() + Dispatchers.IO` | 进程静态/动态接收广播时执行 `goAsync()` 协程，无 `cancel()` 调用 |
| `GitHubClientProvider` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/GitHubClientProvider.kt:28` | `SupervisorJob() + Dispatchers.Default` | 定义了 `close()`（`:64`）取消该 `scope` 并关闭当前 client，但全仓无任何 DI/宿主代码调用其 `.close()` |
| `BackendApiClient` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/BackendApiClient.kt:55` | `SupervisorJob() + Dispatchers.Default` | 定义了 `close()`（`:95-98`），全仓无任何调用方 |
| `ForgejoClientRegistry` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ForgejoClientRegistry.kt:21` | `SupervisorJob() + Dispatchers.Default` | 定义了 `suspend fun close()`（`:46-52`），全仓无任何调用方 |
| `TranslationClientProvider` 私有 `scope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/TranslationClientProvider.kt:20` | `SupervisorJob() + Dispatchers.Default` | 定义了 `close()`（`:43`），全仓无任何调用方 |
| `AnnouncementsCacheStoreImpl.migrationScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/AnnouncementsCacheStoreImpl.kt:30` | `SupervisorJob() + Dispatchers.Default` | 一次性迁移后无引用或取消逻辑 |
| `HostTokenRepositoryImpl.initScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/HostTokenRepositoryImpl.kt:38` | `SupervisorJob() + Dispatchers.Default` | 初始化加载与缓存用，无关闭/取消方法 |
| `ProxyRepositoryImpl.migrationScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/ProxyRepositoryImpl.kt:38` | `SupervisorJob() + Dispatchers.Default` | 启动迁移 `DataStore -> KSafe` 用，无关闭/取消方法 |
| `TweaksRepositoryImpl.migrationScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/TweaksRepositoryImpl.kt:46` | `SupervisorJob() + Dispatchers.Default` | 启动迁移 `DataStore -> KSafe` 用，无关闭/取消方法 |
| `DefaultTokenStore.migrationScope` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/data_source/impl/DefaultTokenStore.kt:39` | `SupervisorJob() + Dispatchers.Default` | 启动迁移令牌用，无关闭/取消方法 |
| `initDatabase.kt` 私有 `databaseStartupScope` | `core/data/src/androidMain/.../db/initDatabase.kt:24`、`jvmMain/.../db/initDatabase.kt:25` | `SupervisorJob() + Dispatchers.IO` | 数据库启动引导与兼容备份协程用，无外部取消 |
| `DiagnosticRecorder` 默认 `scope` | `core/domain/src/commonMain/kotlin/zed/rainxch/core/domain/diagnostics/DiagnosticRecorder.kt:32` | `SupervisorJob() + Dispatchers.Default` | 默认构造成员无取消 |
| `CheckAllRunner.RunState` 子树 `SupervisorJob` | `core/data/src/commonMain/kotlin/zed/rainxch/core/data/scheduling/CheckAllRunner.kt:194-195` | `SupervisorJob(parentJob)` | 受控局部 Scope，于 `closeAndDetach()`（`:212-219`）显式分离取消 |

#### 2.5.3 退场遗留队列与后台延续行为汇总
1. **下载队列**：页面退出或双栏切换时，`DefaultDownloadOrchestrator` 的下载运行在 Koin `appScope` 中继续执行；`DetailsViewModel.onCleared()` 仅将策略降级为 `DeferUntilUserAction` 并于完成后发待安装通知；应用被系统强杀或进程重启时，残留 `.part` 文件在下一次任意下载入队时经由 `maybeReclaimOrphanedPartials()` 按 `OrphanPolicy` 判定清理或留存。
2. **后台检查与静默安装**：`AutoUpdateWorker` / `UpdateCheckWorker` 由 Android WorkManager 调度并在进程外唤醒运行，附带 `BackgroundRequest()` 上下文；`BootReceiver` 负责开机重建调度；`PackageEventReceiver` 在应用退至后台甚至进程已被回收后仍可被 `PACKAGE_ADDED`/`PACKAGE_REPLACED`/`PACKAGE_REMOVED` 系统广播唤醒以完成安装结算、残留删除与增量扫描。

---

## 第三部分：全仓 13 类底层网络客户端（Network Clients）客观维度底账

### 3.1 全仓网络客户端总览与显式排除项
经过全仓静态检索（覆盖 `HttpClient(`、`HttpClient {`、`OkHttpClient`、`HttpURLConnection`、`URL.openConnection`、`openStream`、`SingletonImageLoader`、`Socket(`、`ServerSocket(`），`<workspace-root>/worktrees\komi-sched-gk-update-tasks` 中实际存在 **13 类**底层 HTTP 客户端实例/构建器。以下为显式排除的非 HTTP 或空桩项目：
- **桌面单实例本地 IPC Socket**（非外部 HTTP 客户端）：`composeApp/src/jvmMain/kotlin/zed/rainxch/githubstore/DesktopDeepLink.kt:111-144` 使用 `Socket("127.0.0.1", SINGLE_INSTANCE_PORT)` 与 `ServerSocket(SINGLE_INSTANCE_PORT, 50, InetAddress.getLoopbackAddress())`（仅本地 `127.0.0.1` 转发 deep link URI）。
- **调度网关默认无网络探针空桩**：`SchedulingModule.kt:29, 38, 47, 93` 构建 `DefaultNetworkGateway` 时未传入实际网络探针，默认使用 `ChannelGate.Prober { false }` 与 `ConnectivityJudge { ConnectivityJudge.Verdict.Online }`（`DefaultNetworkGateway.kt:32-33`）。
- **已核验不存在的原生通道**：全仓生产代码中**无任何** `java.net.HttpURLConnection`、`URL.openConnection`、或未归入下方列表的隐式 `HttpClient` 实例。

---

### 3.2 分客户端客观测度明细

#### 客户端 1：`HttpClientFactory`（平台底层 Ktor OkHttp 工厂）
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/HttpClientFactory.kt:26`（`expect fun createPlatformHttpClient`）、`core/data/src/androidMain/kotlin/zed/rainxch/core/data/network/HttpClientFactory.android.kt:12-93`、`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/network/HttpClientFactory.jvm.kt:13-74`、`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/network/OsTrustManager.kt:17-100`。
- **① 生命周期与动态重建/关闭**：无自身状态，按调用方传入的 `ProxyConfig` 即时构造新的 Ktor `HttpClient(OkHttp)` 实例，由上游调用方决定复用、重建与 `close()`。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：`io.ktor.client.engine.okhttp.OkHttp`（Ktor `3.6.0`）；未显式配置 OkHttp `ConnectionPool`，采用 OkHttp 默认连接池参数（每实例最多 5 个空闲连接、5 分钟 keep-alive）与内置 HTTP/2 + HTTP/1.1 ALPN。
  - 超时：本工厂不设置 Ktor `HttpTimeout`，依赖上层 `.config { ... }` 覆写或 OkHttp 默认（connect/read/write 均为 10 秒）。
  - 代理与**进程全局副作用**：Android 端 `ProxyConfig.System` 调用 `resolveAndroidSystemProxy()` 读取系统属性 `https.proxyHost`/`http.proxyHost`，无则 `Proxy.NO_PROXY`（`HttpClientFactory.android.kt:79-93`）；JVM 端 `ProxyConfig.System` 使用默认 `ProxySelector.getDefault()` 且通过 `OsTrustManager` 叠加系统根证书（Windows 读取 `Windows-ROOT`，macOS 读取 `KeychainStore`，`OsTrustManager.kt:41-42`）。无论 Android 或 JVM，构建非 SOCKS 认证代理时调用 **`Authenticator.setDefault(null)`**，构建带用户名密码的 SOCKS 代理时调用 **`Authenticator.setDefault(...)`**（`HttpClientFactory.android.kt:13, 57-59`、`HttpClientFactory.jvm.kt:21, 55-57`），直接覆盖 JVM 进程全局 `java.net.Authenticator`。
- **③ 目标域与动态 host 维度**：通用基础设施工厂，目标域完全取决于上层调用方。

#### 客户端 2：`GitHubClientProvider`（`createGitHubHttpClient` 主发现与仓库 API 客户端）
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/GitHubClientProvider.kt:21-68`、`HttpClientFactory.kt:35-114`、`MirrorRewriteInterceptor.kt:11-37`、`HostTokenInterceptor.kt:14-41`、`RateLimitInterceptor.kt:14-104`、`UnauthorizedInterceptor.kt:10-66`。
- **① 生命周期与动态重建/关闭**：
  - Koin `single`（`SharedModule.kt:326-334`）。
  - 在私有 `scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`（`GitHubClientProvider.kt:28`）中监听 `ProxyManager.configFlow(ProxyScope.DISCOVERY).drop(1).distinctUntilChanged()`。
  - 代理配置变更时在 `Mutex` 下重建 `HttpClient`，随即直接调用 **`previous.close()`**（`GitHubClientProvider.kt:55-58`）；`close()`（`:64-67`）未接入 DI 销毁钩子。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：通过 `createPlatformHttpClient(proxyConfig)` 构建（独立 OkHttp 实例与连接池）。
  - 超时（`HttpClientFactory.kt:58-61`）：`requestTimeoutMillis = INFINITE_TIMEOUT_MS`、`connectTimeoutMillis = 30_000`、`socketTimeoutMillis = INFINITE_TIMEOUT_MS`（唯一显式调用处限流为 `AppsRepositoryImpl.getLatestRelease` 外层 `withTimeoutOrNull(20_000L)`）。
  - 重试（`HttpClientFactory.kt:96-114`）：`installGitHubRetry()`，`maxRetries = 3`，对 5xx 与非耗尽的 403（当 `X-RateLimit-Remaining != 0` 且无 `Retry-After`）、`HttpRequestTimeoutException`、`UnresolvedAddressException`、`IOException` 使用指数退避 `exponentialDelay()`。
  - 拦截器管线：
    1. `RateLimitInterceptor`（`HttpReceivePipeline.State`，`RateLimitInterceptor.kt:38-61`）：解析 `X-RateLimit-*`，耗尽时抛出 `RateLimitException` 阻止重试并更新 `RateLimitRepository`；
    2. `UnauthorizedInterceptor`（`HttpReceivePipeline.After`，`UnauthorizedInterceptor.kt:31-65`）：401 时经 `UserSessionRepository.notifySessionExpired` 计数（60 秒窗口连续两次 401 触发过期）；
    3. `HostTokenInterceptor`（`HostTokenInterceptor.kt:18-40`）：仅在请求无 `Authorization` 头且为 HTTPS 时从 `HostTokenRepository` 注入 `token <token>`；
    4. `defaultRequest`（`HttpClientFactory.kt:79-92`）：基址 `https://api.github.com`，附加 `Accept: application/vnd.github+json`、`X-GitHub-Api-Version: 2022-11-28`、`User-Agent: GithubStore/1.0 (KMP)`，并调用 `tokenStore.blockingCurrentToken()` 写入 `Authorization: Bearer <token>`（同步阻塞读取）；
    5. `installMirrorRewrite()`（`MirrorRewriteInterceptor.kt:13-37`）：拦截发送管线重写 `github.com`/`raw.githubusercontent.com`/`objects.githubusercontent.com`，主机名变更时移除 `Authorization`（可用 `NO_MIRROR_REWRITE` 跳过）。
  - 重定向与状态检查：`install(HttpRedirect) { checkHttpMethod = false }`（`HttpClientFactory.kt:66`），`expectSuccess = false`（`:76`）。
  - 响应消费与线程：全部调用方一次性消费（`body<T>()` / `bodyAsText()`），无 `prepareGet` 流式分页，无流式写入。
- **③ 目标域与动态 host 维度**：`api.github.com`、`raw.githubusercontent.com`、`github.com`、镜像改写后动态域名，以及 `DeveloperProfileRepositoryImpl.kt:87-92` 请求第三方贡献日历 `https://github-contributions-api.jogruber.de/v4/$username?y=last`（显式移除 `X-GitHub-Token`）。

#### 客户端 3：`BackendApiClient`（含共享复用方 `BackendReviewsApi`、`MirrorApiClient`、`BackendExternalMatchApi`）
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/BackendApiClient.kt:51-526`、`BackendReviewsApi.kt:39-300`、`MirrorApiClient.kt:5-9`、`BackendExternalMatchApi.kt:1-26`、`BackendEndpoints.kt:3-8`、`BackgroundRequest.kt:1-26`。
- **① 生命周期与动态重建/关闭**：
  - Koin `single`（`SharedModule.kt:251-260`），作为 `BackendReviewsApi`、`MirrorApiClient` 与 `BackendExternalMatchApi` 唯一底层通信宿。
  - 在私有 `scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`（`:55`）订阅 `ProxyManager.configFlow(ProxyScope.DISCOVERY)`；收到新配置时 **先调用 `httpClient.close()` 再赋值 `httpClient = buildClient(config)`**（`:67-68`）；`close()`（`:95-98`）未接入 DI 销毁钩子。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：通过 `createPlatformHttpClient(proxyConfig)` 创建。
  - 超时：默认全局 `requestTimeoutMillis = 5_000`、`connectTimeoutMillis = 3_000`、`socketTimeoutMillis = 5_000`（`BackendApiClient.kt:78-81`）；部分接口逐点覆盖：`getFeed` 与 `searchExplore` 为 `30_000 / 30_000`（`:162-164, 187-189`）；`refreshRepo`、`getReleases`、`getReadme`、`getUserRepos`、`getUser` 为 `15_000 / 15_000`（`:240-242, 267-269, 288-290, 316-318, 334-336`）。
  - 重试与拦截器：无自动 `HttpRequestRetry`，无 `HostTokenInterceptor` 与 `MirrorRewriteInterceptor`。安装 `ContentNegotiation(Json)`、`BackgroundRequestMarker`（检测 `BackgroundRequest` 协程上下文元素以追加 `X-Komi-Background: 1` 及切换 `User-Agent` 为 `KomiStore-Background`，`:83`）与 `ResponseObserver { BackendRateLimitTracker.record(response) }`（`:84-86`）；带身份态路由经请求头 `X-GitHub-Token`（`:523`）传递用户 GitHub 令牌。
  - 重定向与响应：使用 Ktor 默认设置，全量一次性解析 JSON，无流式传输。
- **③ 目标域与动态 host 维度**：固定指向后端源 `BACKEND_ORIGIN = "https://api.github-store.org"`（`BackendEndpoints.kt:3`）下 `/v1/*` 路径（`repos`、`feed`、`search`、`reviews`、`external-match`、`signing-seeds`、`mirrors`、`announcements`）。

#### 客户端 4：`ForgejoClientRegistry` 与 `ForgejoApiClient`
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ForgejoClientRegistry.kt:17-53`、`ForgejoApiClient.kt:27-140`。
- **① 生命周期与动态重建/关闭**：
  - `ForgejoClientRegistry` 为 Koin `single`（`SharedModule.kt:124-129`），内部用 `Mutex` 管理 `clients: MutableMap<String, ForgejoApiClient>`（`ForgejoClientRegistry.kt:23`），按规范化小写 `host` 懒加载并缓存每台 Forgejo 实例一个独立 `HttpClient` 实例。
  - 在私有 `scope`（`:21`）监听 `ProxyScope.DISCOVERY`：代理配置变化时清空缓存表并对所有已缓存 `ForgejoApiClient` 逐一调用 `.close()`（`:46-52`）；注册表自身的 `close()` 无 DI 关闭调用。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：每个实例各自调用 `createPlatformHttpClient(proxyConfig)` 创建独立 OkHttp 引擎与连接池。
  - 超时（`ForgejoApiClient.kt:39-42`）：`requestTimeoutMillis = 60_000`、`connectTimeoutMillis = 30_000`、`socketTimeoutMillis = 30_000`。
  - 重试（`:44-53`）：`maxRetries = 3`（5xx 与超时/断连异常，指数退避）。
  - 拦截器与重定向：`install(HttpRedirect) { checkHttpMethod = false }`（`:54`）、`install(HostTokenInterceptor) { repository = hostTokenRepository }`（`:55`）、`expectSuccess = false`（`:56`）。无 `RateLimitInterceptor`、无 `UnauthorizedInterceptor`、无 `MirrorRewriteInterceptor`。
- **③ 目标域与动态 host 维度**：全动态 host 维度，由内置受支持的 Forge 实例（如 `codeberg.org` 等）及用户在 Tweaks 中自由配置的 `customForgeHosts`（含自定义 `host:port`）决定，构造基础路径 `"https://$host/api/v1"`（`ForgejoApiClient.kt:32`）。

#### 客户端 5：`GitHubAuthApi`（双客户端 `http` 与 `validationHttp`）及共享方 `WebAuthApi`
- **文件位置与符号**：`feature/auth/data/src/commonMain/kotlin/zed/rainxch/auth/data/network/GitHubAuthApi.kt:37-369`、`WebAuthApi.kt:16-100`、`feature/auth/data/src/commonMain/kotlin/zed/rainxch/auth/data/di/SharedModule.kt:13-34`。
- **① 生命周期与动态重建/关闭**：
  - Koin `single`（`auth/data/.../SharedModule.kt`），持有两个内部 `var` 客户端：`currentHttp` 与 `currentValidationHttp`（`GitHubAuthApi.kt:51-54`）。
  - 使用注入的全局 `appScope`（`:42, 67`）监听 `ProxyScope.DISCOVERY` 变更流（**未加互斥锁保护并发读写**）：先替换变量引用，后立即调用 `previousHttp.close()` 与 `previousValidationHttp.close()`（`:61-66`）。无全局 `close()` 方法；`WebAuthApi` 复用 `gitHubAuthApi.http`。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：`http` 与 `validationHttp` 分别调用 `createPlatformHttpClient(proxyConfig)` 形成两个独立连接池。
  - `http` 配置（`:74-90`）：`requestTimeoutMillis = 60_000`、`connectTimeoutMillis = 30_000`、`socketTimeoutMillis = 30_000`（轮询设备码覆写 socket 30 秒，经后端启动设备流覆写 `request/socket = 10_000`，`:157, 210-211, 261`）；内置 `HttpRequestRetry`（`retryOnServerErrors(maxRetries = 2)`、`retryOnException(maxRetries = 2, retryOnTimeout = true)`，`:85-86`）；此外 `startDeviceFlowDirect` 外层另套自定义 `withRetry(maxAttempts = 3, initialDelay = 1000)`（`:102, 348-368`）。
  - `validationHttp` 配置（`:91-100`）：`10_000 / 10_000 / 10_000`，无重试插件，用于验证 PAT 权限 `Scope`。
  - `WebAuthApi` 使用 `gitHubAuthApi.http` 执行无额外重写的常规 JSON POST/GET。
- **③ 目标域与动态 host 维度**：`https://github.com/login/device/code`、`https://github.com/login/oauth/access_token`、`https://api.github.com/user`（`GitHubAuthApi.kt:104, 151, 311`）、`${BACKEND_ORIGIN}/v1/auth/device/*`（`:204, 250`）、`https://github-store.org/auth/register`（`WebAuthApi.kt:25`）与 `https://api.github-store.org/v1/oauth/handoff/{id}`（`WebAuthApi.kt:57`）。

#### 客户端 6：`TranslationClientProvider`（翻译客户端提供者）
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/TranslationClientProvider.kt:17-47`、`feature/details/data/src/commonMain/kotlin/zed/rainxch/details/data/repository/TranslationRepositoryImpl.kt:23-311`、及 5 个翻译实现（`GoogleTranslator.kt`、`DeeplTranslator.kt`、`LibreTranslator.kt`、`MicrosoftTranslator.kt`、`YoudaoTranslator.kt`）。
- **① 生命周期与动态重建/关闭**：
  - Koin `single`（`SharedModule.kt:336-340`），私有 `scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`（`TranslationClientProvider.kt:20`）订阅 `ProxyScope.TRANSLATION`；在 `Mutex` 内构建新客户端后立即调用 `previous.close()`（`:33-36`）；`close()`（`:43-46`）无 DI 调用方。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 直接返回裸 `createPlatformHttpClient(config)`（`TranslationClientProvider.kt:24, 33`），未在 Ktor 层安装 `HttpTimeout`、`ContentNegotiation` 或 `HttpRequestRetry`（全部依赖 OkHttp 10s/10s/10s 默认与调用方手写序列化/表单解析）。
- **③ 目标域与动态 host 维度**：`translate.googleapis.com`、`api-free.deepl.com` / `api.deepl.com`、`api.cognitive.microsofttranslator.com`、`openapi.youdao.com`、以及用户通过 Tweaks 配置的动态 `libreTranslateBaseUrl`（默认 `https://translate.disroot.org`，`TranslationRepositoryImpl.kt:295`）。

#### 客户端 7：`SharedModule` `named("test")` 共享探测客户端
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/SharedModule.kt:360-371`；消费方：`MirrorLatencyProbeImpl.kt:19-78`、`HostTokenRepositoryImpl.kt:36, 93-143`、`MarkdownImageTransformer.kt:42-44, 197-215`、`MirrorPickerViewModel.kt:31, 205-227`。
- **① 生命周期与动态重建/关闭**：
  - Koin 全局 `single<HttpClient>(qualifier = named("test"))`，初始化时硬编码传入 **`ProxyConfig.System`**（`SharedModule.kt:361`），**不订阅 `ProxyManager` 变更流、从不动态重建、永不关闭**。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 默认 `requestTimeoutMillis = 5_000`、`connectTimeoutMillis = 5_000`、`socketTimeoutMillis = 5_000`，默认请求头 `User-Agent: GithubStore/1.0 (KMP)`；无重试、无镜像重写、无鉴权插件。
  - 各消费方行为差异：
    - `MirrorLatencyProbeImpl`：按单个请求内联 `timeout {}` 覆写为 `COLD_TIMEOUT_MS = 12_000L` / `WARM_TIMEOUT_MS = 5_000L`（`MirrorLatencyProbeImpl.kt:53-56, 70-71`），并发 `Semaphore(6)`（`MAX_PARALLEL_PROBES = 6`，`:69`），执行 `bestOfTwo` 测试延迟；
    - `HostTokenRepositoryImpl.validate`（`HostTokenRepositoryImpl.kt:93-122`）：用该客户端校验 GitHub/Forgejo PAT 有效性与 scopes（意味着即使用户在设置页配置了全局代理，令牌验证与镜像探测仍仅走 `ProxyConfig.System`）；
    - `MarkdownImageTransformer`（`MarkdownImageTransformer.kt:197-215`）：全局串行 `probeMutex` 下发 `HEAD` 探测（`BROWSER_UA`）；
    - `MirrorPickerViewModel`（`MirrorPickerViewModel.kt:205-227`）：在 `viewModelScope` 中嵌套 `withTimeoutOrNull(5_000)` 发 `GET` 请求测速。
- **③ 目标域与动态 host 维度**：`api.github.com/user`、用户自定义 Forgejo 域名 `/api/v1/user`、预置及自定义镜像模板（如 `fastly.jsdelivr.net`、`ghfast.top`、`gh-proxy.com`、`github.moeyy.xyz`、`ghps.cc`、`gh.api.99988866.xyz` 等，`BundledMirrors.kt:23-54`）探测 URL `raw.githubusercontent.com/octocat/Hello-World/master/README`，以及 README Markdown 中的任意第三方图片域名。

#### 客户端 8 & 9：`CachedRepositoriesDataSourceImpl.fallbackHttpClient` 与 `FeedRepositoryImpl.offlineClient`
- **文件位置与符号**：
  - `feature/home/data/src/commonMain/kotlin/zed/rainxch/home/data/data_source/impl/CachedRepositoriesDataSourceImpl.kt:45-53`（`fallbackHttpClient`）；
  - `feature/feed/data/src/commonMain/kotlin/zed/rainxch/feed/data/repository/FeedRepositoryImpl.kt:41-49`（`offlineClient`）。
- **① 生命周期与动态重建/关闭**：两者均为所在 Koin `single` 仓库内的私有成员属性，随仓库实例常驻进程期，**不订阅 `ProxyManager`，从不关闭或重建**。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 两者均直接调用 `HttpClient { ... }` 裸构造（**不经由 `createPlatformHttpClient`**，不触发 `ProxyManager` 配置、`OsTrustManager` 与 `Authenticator` 控制），通过 `ServiceLoader` 加载默认 OkHttp 引擎并各自持有一份独立的连接池；
  - 两者均配置 `HttpTimeout`（`10_000 / 5_000 / 10_000`）与 `expectSuccess = false`，无重试、无镜像重写。
- **③ 目标域与动态 host 维度**：专用于在主后端不可达时拉取 `OFFLINE_MIRROR_BASE = "https://raw.githubusercontent.com/komi-store/komi-store-backend-data/main"`（`BackendEndpoints.kt:8`）下的离线 JSON 静态目录（绕过应用级代理与镜像重写）。

#### 客户端 10：`ProxyTesterImpl` 临时代理探测客户端
- **文件位置与符号**：`core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/ProxyTesterImpl.kt:18-80`；调用方：`TweaksViewModel.kt:1500-1544`（`OnMasterProxyTest`）。
- **① 生命周期与动态重建/关闭**：Koin `single`（`SharedModule.kt:231-232`），但**无长驻客户端成员**；每次 `test(config, targetUrl)` 调用内部新建临时 `createPlatformHttpClient(config)` 并在 **`finally` 块显式关闭 `client.close()`**。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：每次调用建立临时 OkHttp 连接池，设置 `HttpTimeout` `8_000 / 8_000 / 8_000`（`TEST_TIMEOUT_MS = 8_000L`，`ProxyTesterImpl.kt:78`），`expectSuccess = false`，无重试。调用方在 `TweaksViewModel` 的 `viewModelScope` 中以 `async` 并发探测 3 个目标（`TweaksViewModel.kt:1510-1524`）。
- **③ 目标域与动态 host 维度**：默认测试 `https://api.github.com/zen`（`ProxyTesterImpl.kt:77`）；`TweaksViewModel` 主代理测试固定并发探测 `https://api.github.com/zen`、`https://github.com/robots.txt`、`https://translate.disroot.org`（`TweaksViewModel.kt:1513, 1517, 1521`）。

#### 客户端 11：`AndroidDownloader` 原生 `OkHttpClient`
- **文件位置与符号**：`core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/AndroidDownloader.kt:69-141, 239-446`。
- **① 生命周期与动态重建/关闭**：
  - 读取即时 `ProxyManager.currentConfig(ProxyScope.DOWNLOAD)`（`AndroidDownloader.kt:74`）。
  - 缓存规则（`isCacheable`，`:86-91`）：仅 `None`、`Http` 与无认证 `Socks` 缓存在 `cachedClient` 中复用；当 `ProxyConfig` 改变时，同步对旧实例执行 `cachedClient?.connectionPool?.evictAll()`（`:78`）然后重建；遇到 **`ProxyConfig.System` 或带用户名密码 `ProxyConfig.Socks` 时每次下载调用都新建独立 `OkHttpClient` 实例且不缓存，下载结束后不调用连接池驱逐/关闭**。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：
  - 引擎：原生 `OkHttpClient`（不经由 Ktor）。
  - 超时：显式设置 `.connectTimeout(30, TimeUnit.SECONDS)`、`.readTimeout(60, TimeUnit.SECONDS)`、`.writeTimeout(60, TimeUnit.SECONDS)`（`:98-100`）。
  - 代理副作用：每次 `buildClient`（`:93-140`）先调用全局 `Authenticator.setDefault(null)`（`:94`），若为带认证 `Socks` 则覆盖全局 `Authenticator.setDefault(...)`（`:128-131`）；HTTP 认证使用 OkHttp `.proxyAuthenticator`（`:114-122`）。
  - 重试、流式与鉴权：支持 `Range` 续传、外层 `PartialRetry`（3 次）+ `MAX_RESTARTS = 2`（`:199, 214`）；`response.body.byteStream()` + 64KB 顺序写磁盘（`:346-348`）；对 GitHub 域名请求附加 `Authorization: Bearer` 与 `Accept: application/octet-stream`（`:408-410`）。
- **③ 目标域与动态 host 维度**：GitHub release CDN / `github.com` / `objects.githubusercontent.com` / `api.github.com/repos/.../releases/assets/{id}`、用户配置的 `MirrorConfig` 镜像地址、各 Forgejo 自定义域名下载地址，以及上述重定向目标域名。

#### 客户端 12：`DesktopDownloader` 原生 `OkHttpClient`
- **文件位置与符号**：`core/data/src/jvmMain/kotlin/zed/rainxch/core/data/services/DesktopDownloader.kt:67-134, 231-438`。
- **①②③ 与 `AndroidDownloader` 的完全对照及唯一实证差异**：
  - 生命周期、缓存复用与 `evictAll()` 逻辑、`ProxyConfig.System`/认证 `Socks` 每次重建、全局 `Authenticator.setDefault` 副作用、64KB 流式写入、GitHub Auth 头与目标域均与 `AndroidDownloader` 一致；
  - **关键超时差异**：`DesktopDownloader.buildClient`（`DesktopDownloader.kt:91-134`）**未调用** `.connectTimeout(...)` / `.readTimeout(...)` / `.writeTimeout(...)`，直接采用 OkHttp 默认超时（10s connect / 10s read / 10s write），且 `ProxyConfig.System` 分支保留为空块 `{}`（`:102`，直接使用 JVM 默认 `ProxySelector`）。

#### 客户端 13：Coil `SingletonImageLoader` 内部网络客户端
- **文件位置与符号**：`composeApp/src/commonMain/kotlin/zed/rainxch/githubstore/Main.kt:64-69`（`setSingletonImageLoaderFactory`）、`core/presentation/build.gradle.kts:16`（依赖声明）。
- **① 生命周期与动态重建/关闭**：随进程级 Coil `SingletonImageLoader` 单例存活，不订阅任何 `ProxyManager` 流，切换代理或镜像后不会重建。
- **② 协议、引擎、连接池、超时、重试、拦截器、重定向、流式与线程**：由 `coil3-network-ktor3`（`3.6.3`）在运行时构建其默认内部 Ktor `HttpClient`（不经由 `createPlatformHttpClient`，不应用 `ProxyManager`、`MirrorRewriteInterceptor`、`HostTokenInterceptor` 与 `OsTrustManager`）。
- **③ 目标域与动态 host 维度**：`avatars.githubusercontent.com`、Forgejo 头像域、`raw.githubusercontent.com` / Markdown 内任意外链图片 URL，以及 `AppInfoRoot.kt:253-287` 中的 `cdn.simpleicons.org`。

---

### 3.3 `#51` 专项事实 2/3：动态代理/镜像/Token 切换与连接清理影响对照

| 变更信号源 | 触发切换位置 | 受影响客户端与清理动作 | 对在途请求与全局副作用的实际行为 |
|---|---|---|---|
| `ProxyScope.DISCOVERY` | `ProxyManager.configFlow(DISCOVERY)` | `GitHubClientProvider`（Mutex 下重建后立刻 `previous.close()`）；`BackendApiClient`（先 `httpClient.close()` 后再赋值新实例）；`ForgejoClientRegistry`（清空 map 并对全部实例调 `.close()`）；`GitHubAuthApi`（无锁替换引用后 `previousHttp.close()`） | **正持有旧 `HttpClient` 引用的在途请求不会按业务感知迁移，会因底层 `previous.close()` 关闭调度器与连接池而立即/相继中止报错**；`BackendApiClient` 存在极短窗口先关闭旧实例再赋值 |
| `ProxyScope.TRANSLATION` | `ProxyManager.configFlow(TRANSLATION)` | `TranslationClientProvider`（Mutex 下替换并 `previous.close()`） | 在途翻译请求随旧实例关闭而失败 |
| `ProxyScope.DOWNLOAD` | `ProxyManager.currentConfig(DOWNLOAD)` | `AndroidDownloader` & `DesktopDownloader`（下次下载检查 config 不同时调 `cachedClient?.connectionPool?.evictAll()`） | 下次触发新下载若切换了代理，先同步驱逐旧空闲池连接（`evictAll()` 不中断已获取连接的流）；**修改系统代理或认证 SOCKS 时旧的未缓存 `OkHttpClient` 不会被回收清理，但会频繁重置 JVM 全局 `Authenticator.setDefault(...)`** |
| 不感知 `ProxyManager` 的通道 | N/A | `SharedModule` `named("test")`（固定 `ProxyConfig.System`）、`CachedRepositoriesDataSourceImpl.fallbackHttpClient`、`FeedRepositoryImpl.offlineClient`、Coil `SingletonImageLoader` | 切换软件内独立 HTTP/SOCKS 代理后，上述 4 类客户端均完全不重建也不走应用代理通道；`ProxyTesterImpl` 每次全新临时创建并随调用方取消或 `finally` 关闭 |
| `MirrorConfig` / `MirrorActive` 变更 | `ProxyManager.currentMirror()` | `GitHubClientProvider`（`MirrorRewriteInterceptor` 每次发送读快照）与 `MultiSourceDownloaderImpl`（每次 `download` 读快照） | 不涉及池重建，已发出请求沿用发送时已改写的 URL，下一次请求直接采用新镜像并剥离跨主机 `Authorization` |
| `TokenStore` / `HostToken` 变更 | `blockingCurrentToken()` / `HostTokenInterceptor` | `GitHubClientProvider`（`defaultRequest` 每次发请求阻塞读 Token）、`HostTokenInterceptor`（`GitHubClientProvider`/`ForgejoApiClient` 每次读库）、`BackendApiClient`（`currentUserGithubToken()`） | 每次新建请求动态读取最新凭据，无需重建客户端连接池（复用同一个 HTTP/2 连接池发送不同用户的 `Authorization`/`X-GitHub-Token`） |

---

## 第四部分：JS 动态源现有探索代码、契约文档草案与未决空白客观事实

> **严格三分区分声明**：在主调度工作树 `<workspace-root>/worktrees\komi-sched-gk-update-tasks` 中，**当前没有任何 JS 运行时、QuickJS 依赖、JS bridge、JS catalog 或动态源契约的实现代码**。以下事实严格按 **【已有探索代码实证】**、**【仅契约文档草案】** 与 **【明确尚未细化的未决空白点】** 三类分述。

---

### 4.1 【已有探索代码实证】

#### 4.1.1 `<workspace-root>/worktrees\komi-js-spike` 代码与构建差异实证
- **Gradle 构建与依赖引入**（`git diff` 于 `<workspace-root>/worktrees\komi-js-spike` 工作区未提交改动）：
  - `gradle/libs.versions.toml:97` 新增 `quickjs-kt = { module = "io.github.dokar3:quickjs-kt", version = "1.0.19" }`；
  - `androidApp/build.gradle.kts:16` 新增 `implementation(libs.quickjs.kt)`；
  - `core/data/build.gradle.kts:62` 在 `jvmTest` 测试依赖中新增 `implementation(libs.quickjs.kt)`（`commonMain` 生产源码未接入）。
- **基础 QuickJS 沙盒语法与 JSON 验证**（`core/data/src/jvmTest/kotlin/zed/rainxch/core/data/QuickJsSpikeTest.kt:8-30`）：
  - `evaluates_a_basic_expression`（`:9-14`）：验证 `quickJs { evaluate<Int>("1 + 2") }`；
  - `transforms_json_in_a_sandbox`（`:16-29`）：验证 QuickJS 内 `JSON.parse` / `Array.map` / `JSON.stringify` UTF-8 JSON 字符串往返转换。
- **Stage 0 进程隔离与沙盒能力探针**（`core/data/src/jvmTest/kotlin/zed/rainxch/core/data/stage0/HandlerIsolationProbeTest.kt:37-684` & `HandlerProbeMain.kt:26-416`）：
  - **父子进程隔离启动形态**（`HandlerIsolationProbeTest.kt:50-59, 494-551`）：通过 `java.exe` 启动独立子进程，设置 `--limit-modules`（默认 `java.base,jdk.unsupported,java.management`，另测最小集 `java.base,java.management`，`:164-180, 406, 510`）、`-XX:+DisableAttachMechanism`、`-XX:-UsePerfData`、`-Xmx128m`、`-Xss512k`、显式 4 项 classpath（`testClasses`、`quickJsJar`、`kotlinStdlib`、`coroutines`），并清空子进程环境变量仅保留 6 项系统目录键（消除 `PATH`/`CLASSPATH`/`JAVA_HOME`/`JAVA_TOOL_OPTIONS`/`JDK_JAVA_OPTIONS`/`_JAVA_OPTIONS`，`:119-129, 531-539`）。
  - **双向 length-prefixed UTF-8 二进制帧 IPC**（`HandlerProbeMain.kt:27-35, 317-341`，`HandlerIsolationProbeTest.kt:541-576`）：通过 `stdin`/`stdout` 传输前置长度 + UTF-8 字符串，子进程把 `System.out` 重定向至 `System.err`（`HandlerProbeMain.kt:34`），字段上限 `MAX_FIELD = 16 * 1024 * 1024`（16MB，`:27`）。
  - **JS 全局攻击面与模块阻断实证**（`HandlerProbeMain.kt:116-170`，`HandlerIsolationProbeTest.kt:135-161`）：QuickJS 全局对象上 `fetch`、`require`、`process`、`std`、`os`、`java`、`File`、`Socket` 均为 `undefined`；静态 `import fs from 'fs'` 与动态 `import('fs')` 均被阻断抛错（`stage0-feasibility.md:96-97` 记录为 `ReferenceError: could not load module 'fs'`）。
  - **摘要门控、超时与内存上限**（`HandlerProbeMain.kt:172-261`，`HandlerIsolationProbeTest.kt:183-285`）：
    - `runWithParentDigestGate`（`HandlerIsolationProbeTest.kt:212-226, 375-393`）与子进程 `runHandler`（`HandlerProbeMain.kt:173-178`）均先验证 SHA-256 摘要，`digest_mismatch` 在派发或执行 `evaluate` 前拦截；
    - 死循环保护：`evaluationTimeoutMillis = 500` 在引擎侧中断 `while (true) {}`（`HandlerProbeMain.kt:238-248`），外部硬杀：`runKilled` 使用 `process.destroyForcibly()` 终止无限循环并确认无残留子孙进程（`HandlerIsolationProbeTest.kt:247-259, 449-492`）；
    - 内存上限：`memoryLimit = 8L * 1024 * 1024`（8MB）阻断超大数组分配并返回 `memory_error`（`HandlerProbeMain.kt:250-261`，`HandlerIsolationProbeTest.kt:273-285`），常规 handler 用 16MB 与 `evaluationTimeoutMillis = 2_000`（`HandlerProbeMain.kt:189-190`）。
  - **Native DLL 显式路径与强杀泄漏实证**（`HandlerIsolationProbeTest.kt:288-329, 578-594`）：设置 `-Dcom.dokar.quickjs.library.path=$nativeDir` 且提前解压 `jni/windows_x64/libquickjs.dll` 后不在沙盒留临时 DLL；未设置时进程被 `TerminateProcess` 强杀会在工作/临时目录遗留抽取的 `.tmp` 原生库（`deleteOnExit` 失效）。
  - **Windows 非沙盒 NO-GO 实证（Probe B）**（`HandlerProbeMain.kt:263-307`，`HandlerIsolationProbeTest.kt:332-373`）：子进程在当前 Medium integrity 令牌下仍可执行 `FileChannel.open` 打开 `%APPDATA%/Komi-Store/github_store.db`（`fileOpened=true`）、`Socket.connect` 连接父进程回环端口（`socketConnected=true`）以及 `ProcessBuilder` 派生 `cmd /c exit 0`（`processSpawned=true`），证实仅进程隔离不构成 OS 级安全沙盒。

#### 4.1.2 `stage0-feasibility.md` 载明的其他已执行探针观测结果
- **Windows JVM 测试实证**（`stage0-feasibility.md:36-38, 71-108`）：`HandlerIsolationProbeTest` 13 个用例全部通过，耗时 6.366s；但仅证明进程隔离形态而非 OS 沙盒，故 Stage 0 裁定第三方 Level 2/3 Kotlin handler 为 **NO-GO**（`:22-23, 176-177`），仅 Level 0/1 纯 JS 解析器与宿主声明规划为 **GO, with prerequisites**（`:21, 175`）。
- **Range 参考模型本地探针**（`stage0-feasibility.md:35, 42-59`）：Python 脚本 `<workspace-root>/komi-state\probes\range\range_probe.py` 在本地 fixture 上通过 8/8 用例（206 `Content-Range`、服务器忽略 Range 回退 200 单流、坏 `Content-Range` 拒绝、ETag 变更清半包重启一次、单分片失败有界重试、`ArtifactPlan.parts` 跳过自动分片、host 并发上限可观测、Redirect allowlist 连接前拦截），文档明确说明其并非 Komi 生产下载器，不代表生产支持。
- **Android 探针构建实证**（`stage0-feasibility.md:39-40, 111-169`）：单独工作树 `<workspace-root>/worktrees\komi-android-probe` 仅完成编译打包（`assembleDebug` 及 `--project-prop komi.warningsAsErrors=false` 下 `assembleDebugAndroidTest`；裸 `compileDebugAndroidTestKotlin` 因 HEAD 既有告警失败），声明了 `android:isolatedProcess="true"` 的 `IsolatedHandlerProbeService`；**真机运行零设备连接（`adb devices -l` 为空），10 项运行时断言全部未执行，Android 运行时为 NO-GO**（`:26, 40, 147-159`）。

---

### 4.2 【仅契约文档草案】

> 以下结构与规则全部源自 `<workspace-root>/komi-state\` 7 份设计文档，**当前未在仓库任何生产代码中实现**（`js-source-contract.md:3`：`"not an implementation or a platform support claim"`；`js-handoff-contract.md:3`：`"not a shipped API or a frozen serialization schema"`；`2026-12-01-resource-catalog-schema-v1.md:3`：`"冻结前不开始实现"`）。

#### 4.2.1 7 份文档分工索引
- `js-source-contract.md:1-29`：总设计索引与三段交付顺序（先共审交接与跨端测试语料，再分别评审纯 JS 与 Kotlin 容器 PR，最后经真实容器集成门控通过才开放端到端工作流，`:15-21`）。
- `js-container-script-split.md:1-13`：旧编号 `pre-review-split` 文档与新拆三分文档的兼容性映射表（明确现行调度规则允许 JS 在宿主限额内选择保守默认值任一侧，取代旧的仅串行/仅降级规则，`:8`）。
- `js-source-scripts.md:1-66`：纯 JS 扩展脚本侧的翻译职责、声明边界、调度偏好规则、脚本自报诊断接口（`reportDiagnostic`）与仅测试探针（`emitProbe`）规范。
- `js-kotlin-container.md:1-77`：Kotlin 宿主容器与本地文件处理器职责分工、受限输入输出检查、调度落实现界、原子发布验证、复用正常安装/DB 回调、以及 `DiagnosticReporter` 事件接入点。
- `js-handoff-contract.md:1-208`：跨端共享版本化数据结构（规范拟置于 `js/contract` 中立契约位置，`:7`）、命名规则、调度所有权、本地文件处理状态机、8 个边界诊断事件清单、合并验收测试语料门控。
- `stage0-feasibility.md:1-228`：Stage 0 可行性关闭报告，界定 Stage 1~Stage 5 准入前提与各环节 Go/NO-GO 台账（`:171-228`）。
- `2026-12-01-resource-catalog-schema-v1.md:1-445`：全仓与 JS 外部源共享的资源目录（Resource Catalog v1）JSON Schema 草案、模板、生命周期字段与 21 条启动/构建校验不变量。

#### 4.2.2 面向核心问题 1：JS 动态源与容器/宿主交互机制（草案）
1. **边界定位与数据载体**（`js-handoff-contract.md:6-19`，`js-source-scripts.md:7-25`，`js-kotlin-container.md:5-20`）：
   - 仅传输有界 UTF-8 JSON 字符串（属性与枚举采用 `lowerCamelCase`，`:9`）；脚本**不能**传出回调函数、可执行代码字符串、Kotlin 对象、DAO、原始凭据或文件句柄（`js-source-scripts.md:21`，`js-kotlin-container.md:19`）。
   - 核心交互模型（`js-handoff-contract.md:11-19`）：
     - `ParseInput`：宿主传入目标上下文、存在时的有界响应与受限只读已安装状态视图；不传原始密钥/令牌或文件句柄；
     - `ParseOutput`：四选一联合结构（观测数据、`RequestPlan`、验证结果 `VerificationOutcome`、或类型化错误），禁止混杂形态；
     - `ObservedRelease` / `ObservedAsset` / `AppPresentation`：仅视为来源观测，不能覆盖宿主对包身份、签名、更新判定与信任校验的所有权（`js-source-scripts.md:9-17`）；
     - 宿主只读/动作面：提供如 `findInstalledApp`、`observeInstalledApps` 等受限读模型（`js-handoff-contract.md:38`）；脚本提交观测或动作意图不等于落库提交，数据库与权限写入全部由宿主校验后决定（`js-kotlin-container.md:40-44`、`js-handoff-contract.md:118-123`）。
2. **三类声明强度与调度所有权划分**（`js-handoff-contract.md:45-99`，`2026-12-01-resource-catalog-schema-v1.md:107-127, 370-410`）：
   - 宿主全权拥有（Hard Invariants，源声明不可逾越）：凭据与账户归属（JS 仅能引用 `scoped capability`，不能获取明文 token）、`quotaGroup` 划分（基于真实上游/账号限制）、全局与分组并发/公平硬上限（防止单源独占，显式超限直接报错拒收而**不静默钳位/clamp**，`:70-82`）、执行器（`executor`）注册白名单、流量语义类别（`traffic`）、完整性/签名校验、取消传播与 429 组内共享冷却（同组镜像切换不能逃逸冷却，`:51-63, 93`）。
   - 条件承诺（Guarantees）：满足前置条件时兑现准入顺序、空位推进及借用归还，但不承诺立即执行；合乎范围的声明在拥塞时进入排队/限流而不改写源声明本身（`:66, 83`）。
   - 默认偏好（Preferences）：JS 可在宿主闭区间安全范围内自由高于或低于默认值设置镜像顺序、单镜像并发、请求间隔、首字节/总超时、测速频率与预取积极性（`:64-78`）；省略取保守默认值；用户显式刷新/下载意图优先级高于源默认值，不可被后台预取降级，但仍受硬约束制约（`:68`）。
3. **诊断与测试探针双向隔离**（`js-handoff-contract.md:124-179`，`js-source-scripts.md:37-55`，`js-kotlin-container.md:46-63`）：
   - **生产诊断 `DiagnosticReporter`**：JS 仅可调用有界结构化 `reportDiagnostic` 附带自定义代码与严重级别（映射到宿主统一的 `source.scriptReport` 事件名），且不得包含密钥、完整 URL、文件路径或未脱敏异常；宿主自动绑定真实 `sourceId` 与 `operationId`，脚本的 `ERROR` 级别不能升级或伪造宿主业务结果；Kotlin 侧在 7 个边界发出事件（`source.parseOutcome`、`source.schedulingConfigOutcome`、`source.admissionOutcome`、`source.routeOutcome`、`artifact.dispatchOutcome`、`artifact.processingOutcome`、`artifact.handoffOutcome`，`:141-151`）。
   - **测试探针 `emitProbe`**：独立接口用于测试断言分支与输出，常规运行未注入接收器时不激活，不进入生产持久化日志或导出包，也不授予 I/O 权限（`:176-178`）。
4. **Resource Catalog Schema v1 边界规则**（`2026-12-01-resource-catalog-schema-v1.md:52-445`）：
   - JS 源不得改写全局目录，仅在宿主允许范围内声明实例引用 `browsing.text`、`browsing.image`、`bulk.transfer` 模板（`:224-248, 370-396`）；
   - 草案列出了 21 条启动/构建校验不变量（`:337-362`），例如：`bulk.transfer` 强制 `prefetchable=false`、`defaultDemand=null`、`cacheProfile=null`、`storageClass=persistentDownload`、`cancellation=continueWhenUnobserved`（`:105, 353`）；`freshness`（区分 `etag`/`lastModified`/`sourceRevision` 与 `softStaleAfterMs`/`hardStaleAfterMs`）与 `cacheProfile.retention`（`slidingIdle` 的 `idleTtlMs`）严格正交分离、访问续期不重置新鲜度（`:157-175, 360-361`）；外部 JS 源目录校验失败仅隔离禁用该源（`:365-367`）。

#### 4.2.3 面向核心问题 2：多步状态机、并发提示、验证挑战、多源解析转下载与 JS 沙盒/HTTP 隔离（草案）
1. **声明式多步解析状态机（`parse` / `resolve` 与 `RequestPlan` / `ResolveStep`）**（`js-handoff-contract.md:14-15, 37`，`js-source-scripts.md:21`）：
   - 脚本入口命名为 `parse` 与 `resolve`，均为**纯内存数据转换、禁止在调用中直接发网络 I/O**；
   - 若单次响应不足，脚本返回描述下一跳请求参数与解析目标的 `RequestPlan` / 有界 `ResolveStep`（继续请求 / 产出可用资产或加工计划 / 失败），由 Kotlin 宿主调度层携带宿主管理的凭据、重定向策略、限流与重试预算完成 HTTP 获取后再将新响应投喂给下一步 `resolve`（`js-kotlin-container.md:17`）。
2. **多源路由与测速提示机制（`single` vs `smart`、`networkGeneration`、平滑切换）**（`js-handoff-contract.md:85-94`，`js-kotlin-container.md:25-27`，`2026-12-01-resource-catalog-schema-v1.md:177-185`）：
   - 源脚本提供的延迟仅作 `hint`（先验 Schema 与新鲜度校验，不可直接赋予调度优先权）；草案规定由宿主基于真实网络路径实测与历史 attempt 结果裁决。
   - 路由模式显式区分：`single` 严格仅使用用户指定镜像、失败不静默切换；`smart` 在用户与宿主允许的候选集合内按配额、冷却与健康度挑选；草案要求任何偏离源默认偏好的选择在 `source.routeOutcome` 中记录透明路由 ID 与原因。
   - 当 VPN、代理或网络路径变更时，宿主递增不含隐私的 `networkGeneration`，旧测速记录立即对后续新准入失效并重新测速，但**不强停仍在正常推进的在途工作**（`js-handoff-contract.md:91`、`js-kotlin-container.md:25`）。
   - 动态变更并发、镜像渠道或凭据仅作用于新增 attempt：调低并发让在途任务自然排水完成，旧 attempt 保留原有账本计数与配置，不中途改写（`js-handoff-contract.md:93`、`js-kotlin-container.md:27`）。
3. **验证挑战与凭据边界（`VerificationOutcome`）**（`js-handoff-contract.md:18, 122`，`js-source-scripts.md:15`，`js-kotlin-container.md:19, 44`）：
   - 当源站触发人机验证（human challenge）或特定源认证时，脚本可返回 `VerificationOutcome`，由宿主 UI 弹出允许的挑战交互并使用宿主秘密存储托管凭据引用（仅宿主作用域句柄跨桥，严禁原始 Token 进入 JS），且禁止为此 Flow 新增独立的验证历史表。
4. **多输入文件解析转本地处理与下载安装交接**（`js-handoff-contract.md:101-123`，`js-source-scripts.md:23-25`，`js-kotlin-container.md:29-44`）：
   - 下载器只负责传输分块与 `.part` 断点续传，**不承载压缩包或分卷格式解读**（`js-kotlin-container.md:38`，`js-handoff-contract.md:116`）；
   - 当脚本返回加工请求（声明处理器 ID、所需执行形式 `executionForm`、基于声明下载项的引用集合——如多个分卷文件——与有界 JSON 参数），或另行给出可独立执行的备选路线（`alternate`）：
     1. **分派校验**：宿主核对处理器与执行形式是否在已注册能力白名单与当前平台策略内，未安装/未声明时立即以类型化原因拒收（`artifact.dispatchOutcome`），严禁下载期间私自安装处理器或静默把未处理的原始输入送给安装器（`js-kotlin-container.md:31`，`js-handoff-contract.md:110`）；
     2. **隔离暂存执行**：宿主完成声明输入文件下载校验后，为其分配单次调用隔离暂存目录（staging output），禁止暴露最终安装目录（`js-kotlin-container.md:32`）；内置归档处理器强制防路径穿越（拒绝 `../`、绝对路径、链接与特殊文件）、条目数与嵌套大小限制、且永不执行解包产物（`js-kotlin-container.md:38`）；
     3. **验证与唯一发布**：处理器返回成功不代表合格产物；宿主独立验证包身份、摘要与签名后方通过 `publishVerifiedArtifact`（`js-handoff-contract.md:40`）交入现有 `AndroidInstaller`/`DesktopInstaller` 与 Room 状态写入流程，保持与普通下载完全一致的回调/落库范围；失败、取消或验签失败立即销毁本次暂存输出且不触发安装结果伪造（`js-kotlin-container.md:33-34, 42-44`，`js-handoff-contract.md:110-113`）。
5. **JS 沙盒执行隔离与宿主 HTTP 生命周期正交性**（`js-kotlin-container.md:9-19, 25`，`js-source-scripts.md:21`，`HandlerProbeMain.kt:187-192`）：
   - 契约层规定 JS 沙盒由宿主控制超时预算、内存预算、版本号校验、输入大小边界与取消句柄；因为 JS 脚本无网络 API 且永不持有连接、I/O 会话或跨次回调，单次 `parse`/`resolve` 的沙盒超时、异常或进程强杀**仅产生当步转换的失败/超时结果**，不会泄漏宿主侧 OkHttp/Ktor 连接池或篡改进行中的大文件下载/镜像租约；反之宿主侧的代理切换、429 冷却、多跳重试、Range 续传与 `networkGeneration` 演进完全封装在宿主网络/调度器层，JS 容器只按需在下一步 `resolve` 时收到纯 JSON 响应载荷。

---

### 4.3 【明确尚未细化的未决空白点】

1. **生产代码零落地状态**（`js-source-contract.md:3`，`js-handoff-contract.md:3, 182`，`2026-12-01-resource-catalog-schema-v1.md:3`）：
   - `js/contract` 共享契约文件、跨端 JSON Schema 与测试语料库（fixture corpus）、Kotlin JS 容器宿主接口、`ArtifactPlan`/内置参考处理器、`DiagnosticReporter` 的 JS 边界埋点、`Resource Catalog v1` JSON 文件与 CI 校验器**均尚不存在，尚未进入编码或冻结状态**。
2. **第三方处理器（Level 2）与安装包修改（Level 3）明确被否决/未立项**（`stage0-feasibility.md:20-26, 173-186, 223-227`，`js-kotlin-container.md:73-77`，`js-handoff-contract.md:103`）：
   - 外部可加载二进制/插件的加载器 ABI、精确线缆字面量（wire literals）、发行者代码签名/证书固定（key pinning，目前仅做了分离 SHA-256 摘要验证，`stage0-feasibility.md:167`）、以及扩展能力更新授权交互界面均已延期。
3. **Windows 桌面端未验证/阻断项**（`stage0-feasibility.md:36-38, 101-108, 179-182, 192-201`）：
   - AppContainer / 受限令牌（Restricted Token）/ Job Object 原生沙盒规则未编写或测试（Probe B 证实无 OS 隔离）；
   - Windows ARM64 原生支持缺失：`quickjs-kt 1.0.19` 仅内嵌 `jni/windows_x64/libquickjs.dll`，无 ARM64 二进制；
   - QuickJS 原生库 `%TEMP%` 泄漏修复未做：强制终止子进程后 `deleteOnExit` 无法回收 `quickjs_quickjs<random>.tmp`（856,064 字节），`stage0-feasibility.md` 将显式 `com.dokar.quickjs.library.path` 配送或启动/崩溃清扫机制记录为尚未实现的生产化前置项；
   - 正式打包产物（`jpackage` + `includeAllModules=true`）运行时兼容性未测试；目前探针使用的 `jvmTest` 全类目录未替换为独立的精简生产 harness jar。
4. **Android 端完全缺少真机运行验证**（`stage0-feasibility.md:39-40, 118, 147-169, 183-184, 202-204`）：
   - 10 项核心安全/运行断言（包括孤立进程 UID 验证、App 私有目录与 Socket `EACCES` 拒绝、`/system/bin/toybox` 执行拦截、PFD + `InMemoryDexClassLoader` API 26 加载、解绑 5s 停进程、以及最重要的 **`GithubStoreApp.Application.onCreate`（Koin/WorkManager/Room/Receivers）在 `isolatedProcess="true"` 下是否崩溃**）**全部处于未验证状态**；
   - Android API 26 单 `ByteBuffer` `InMemoryDexClassLoader` 无法加载多 dex，且如何在不引入整个宿主 ClassLoader 的前提下为动态 Kotlin 代码打包传递 `kotlin-stdlib`（`stage0-feasibility.md:157, 164`）尚未解决；
   - `isolatedProcess` 不受 CPU/内存 cgroup 约束且各 OEM ROM 兼容性未知，归档扩展资源因 `AssetManager.addAssetPath` 非公开 API 而不可加载（`:166, 169`）。
5. **生产级分段/Range 下载与动态 Profile 数值未定**（`stage0-feasibility.md:25, 60-67, 185-186, 205-207`，`2026-12-01-resource-catalog-schema-v1.md:5, 179, 184`）：
   - `range_probe.py` 仅校验了 8 个本地模拟场景，未针对真实 CDN / 对象存储（R2、S3、OSS、签名 URL 过期）、HTTP/2 多路复用、代理与 TLS、跨进程 `.part` 恢复或弱网超时/半关闭（half-close）做生产端到端验证；
   - 各网络/缓存 Profile 的具体数值阈值（并发上下限、冷却时长、缓存字节数与配额切分比例等）在 Schema 文档中明确留白待模块实测确定。
6. **既有文档迁移与后续演进范围限制**（`js-container-script-split.md:13`，`js-source-contract.md:25-27`，`stage0-feasibility.md:208-228`）：
   - 目标分支诊断合约须同步 `worktrees/komi-main-pr/DIAGNOSTICS.md` 与 `DB27` 绑定计划（`db27-binding-plan.md`）后才具备结合条件；
   - `archive/js-source-contract.pre-review-split.md` 中的场景 S0A–S59 与早期信任/商店/设置界面设计未纳入首批交付验收范畴。
