# 图片、快滚与启动

[返回调度设计索引](2026-12-01-parallel-scheduling-design.md) · 保留原章节编号，方便与历史评审对照。

## 7. 图片与快速滚动专项

图片专项可以独立于调度层先落地，因为已有实测收益，不应排在所有调度工作之后。完整切入点、基线测量和分阶段 PR 见 [UI 图片加载与滑动掉帧切入点](2026-12-03-ui-responsiveness-plan.md)。

调度层只负责图片的优先级、网络出口、资源隔离和取消；主线程图标读取、列表派生和 Coil 编排属于 UI 响应性专项，不能用“再加一个 lane”掩盖。

### 7.1 先验证当前 Coil，再决定是否改 context

对 Coil 3.6.3 增加 EventListener，记录 interceptor/fetch/decode 回调线程、时间戳和取消：

- 验证 interceptor 编排是否落在 Main；
- 验证 fetch/decode 实际线程；
- 验证 Lazy item dispose 是否取消；
- 记录缓存命中与请求完成时间。

3.3.0 字节码证据只作为机制假设，不直接写成 3.6.3 的既成事实。只有验证后才选择 interceptor/fetcher/decoder coroutine context 或 decode 并行度。

配置能力参考：[ImageLoader.Builder](https://coil-kt.github.io/coil/api/coil-core/coil3/-image-loader/-builder/index.html)。

### 7.2 图标与 Apps 派生优先独立修复

`InstalledAppIcon.android`：

- 先用插桩确认 remember 失效原因和 decode 调用者。
- PackageManager/APK 读取移出组合期与 Main。
- 缓存键包含 packageName + lastUpdateTime，或 APK path + mtime + size。
- 缓存寿命独立于单个 Lazy item。
- 过期结果不得写入新 item。

`AppsViewModel`：

- 下载 entry 变化映射为单 item 增量更新。
- 过滤/排序/分组仅在查询、规则或 app 集合变化时重算。
- 进度节流不能替代增量模型。
- 不把 recomposition 交给调度器。

### 7.3 Markdown 与贡献者头像：不同 URL 必须有界并行

已定位的高扇出链路：

```text
README 贡献者网格 / HTML table
-> MarkdownImageTransformer
-> 每个 URL 的 LaunchedEffect
-> 全局 probeMutex.withLock
-> 串行 HEAD
-> 通过后才 rememberAsyncImagePainter
```

这把不同 URL 的网络等待人为串成一条链，几百个小头像的总耗时接近“单次 RTT × 数量”。修复不是给 Coil 再套队列，而是拆开 probe 的去重与执行：

- 全局锁只用于极短的缓存读取/登记，不覆盖 HEAD 网络调用。
- 不同 URL 进入有界并行 probe，初始实验范围 8-16；小头像不能与 APK 的 2-3 槽共用模型。
- 同 URL 使用 JoinExisting/shared result，重复 URL 只执行一次；不同 URL 不互相等待。
- probeCache 改为有界、线程安全的 owner cache，组合线程只读一致快照，不能继续并发读写普通 mutableMap。
- painter 的实际图片抓取继续走 Coil 原生管线；AvatarFetch 与 API Metadata、APK BulkDownload 分账，避免头像扇出挤占 API 更新检查。
- decode 使用较低并行度（实验 2-4），fetch/probe 使用较高并行度，避免把网络高扇出误变成内存/GC 高扇出。
- 几百个贡献者仍按可见区域和前后一个视口加载，不为不可见头像提前打满队列。
- HEAD 在 core/presentation 内完成，不为了复用 Metadata lane 破坏模块依赖方向。是否能把 HEAD+GET 合并为单次 GET，另行测量后决定，不在本方案预设。

专项验收使用至少 100 个不同头像 URL：记录首屏首个头像时间、首屏全部完成时间、总完成时间、probe/GET 并发峰值、重复请求数、帧耗时。必须证明不同 URL 确实并行、同 URL 仍只请求一次、并发峰值不超预算。

### 7.4 Lazy 列表

- 保持稳定 key。
- 快滚时减少不必要的不定进度动画和派生状态写入。
- prefetch/cache window 先核对 Compose Multiplatform 1.12.2 对应 API，再实测；不直接套 Android 新版 API。
- 对照包含冷缓存、热缓存、无下载、持续下载四种场景。

## 8. 启动依赖与首帧保护

- 首帧只等待绘制所需的最小输入。数据库在后台准备；仅 DB 读取和依赖 DB 的恢复等工作等待 `DatabaseReady`。
- 可见元数据仅等待它实际依赖的输入。已知身份的可见图片可并行加载；只有依赖某条元数据的图片才等那一条，不等整批元数据。
- 首帧保护靠预算和延后非关键预取、sync/check-all/maintenance，不用一条全局串行屏障阻塞已经就绪的可见工作。

规则：

- Main 不再通过 Koin 单例锁或 `openBlocking` 等 DB。
- 必须同时改造 Android/JVM `single<AppDatabase>` 的同步 DI 提供方式，否则非阻塞门控无法落地。
- DB 未 Ready 时不渲染“已安装列表为空”的真实空状态。
- 首帧不等待全量检查、外部扫描、Windows 注册表或全量图片。
- Desktop 窗口状态、注册表、深链分别计时并移出关键路径。

### 8.1 启动扫描、恢复与用户结果

只读调用链已确认：Android 冷启动可能存在多条 `installed_apps` 全表读取和系统包扫描，`Application.onCreate` 每次都会触发外部应用扫描；Room 打开/迁移与全表/系统扫描是不同事实。启动适配必须先核对真实入口，不能让 MainViewModel、AppsViewModel、Application 各自重复执行同一工作。

初始化由“用户进入后首先看到什么、想完成什么”决定，而不是统一 `AppReady` 闸门：

- 首帧、首个可用内容、当前操作和后台增强分别声明结果与真实依赖。缓存可读时先发布缓存结果，不因 DB、网络配置或更新检查未就绪而显示假的空列表。
- 已有下载/安装工单先做工单级定向 reconcile，不必等全量扫描；已有恢复扫描为 `NormalProgress`，当前页面直接依赖为 `ForegroundNeeded`，默认维护扫描先为 `SpareCapacityOnly`。
- 恢复扫描得到可续传、重新开始、目标替换或失败等明确结果后，默认维护扫描提升为 `NormalProgress`，不等整个 APK 下载完成。每个结果独立解除自己的等待，一个源站失败不能堵住全部启动。
- 短时清后台与长时回归按 `processSessionId`、`networkGeneration`、页面逻辑实例和真实文件/DB 状态区分；短切直接接上，长回或事实变化时重新对账，不仅凭 wall-clock 或日志猜测。

### 8.2 UI 结果投影、图片发布与通知

- 调度内部保留完整状态，UI 默认只询问“我的结果到了没”。结果型操作只显示轻量等待和最终结果；进度型操作才投影为用户关心的 `Waiting / Progress / Verifying / Installing`。
- 真实 `DownloadStage.Queued` 在 Library/Details 统一投影为“等待中”，可与 `waitReason` 详情区分等待名额、冷却或其他任务；不得再把 Queued 与 Downloading 共用“下载中”，也不新增第二套领域状态机。
- 小错误静默记录或就地显示，持续失败可汇总，只有需要用户立即决策时才打断。通知权限只影响通知可见性，不控制下载或把 FGS 降级当成下载失败。
- 图片加载期间 UI 先显示占位或已有内容，主线程不同步等待网络。后台完成磁盘缓存读取、必要校验和 decode 后再发布 `ImageReady`；磁盘文件存在不等于 decode 已完成，Coil 继续拥有内存 Bitmap 和 decode，旧 generation 不发布。
- 主线程只接收状态、处理输入和渲染。DB、网络、文件、hash、图标读取、decode、全量派生、队列快照与日志写盘必须移出主线程；高频进度、LRU 更新和列表派生按可见性合并，避免后台结果又把主线程淹没。

