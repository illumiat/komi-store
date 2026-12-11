# 基线证据、交付范围与待实测项

[返回调度设计索引](2026-12-01-parallel-scheduling-design.md) · 保留原章节编号，方便与历史评审对照。

本页是迁移参考，不是另一套规范或进度账。原观察基线：Main `817e3ac35`，UI `73746933d`。

## 1. 当前事实与未证明项

### 1.1 代码与已有实测证据

| 区域 | 事实 | 结论边界 |
|---|---|---|
| Android 启动 | MainActivity 构造 MainViewModel 时经 Koin 触发 DB `openBlocking`，setContent 在其后 | 首帧前存在同步等待；IO 上执行不等于 Main 不等待 |
| Android 重复扫描 | 只读调用链确认 MainViewModel、AppsViewModel 和 Application.onCreate 存在多条 installed_apps 全表读取及系统包扫描，Application 每次启动还执行外部扫描 | 启动需要按用户结果去重、定向恢复和真实依赖排序，不能把 Room open/migration 当成全表扫描 |
| Desktop 启动 | DB 使用 runBlocking，另有偏好、窗口文件、Windows 注册表子进程 | 各阶段需要分别计时并移出首帧关键路径 |
| 更新检查 | `checkAllMutex` 单飞，内部逐 app 检查；第二个调用者等锁后直接返回 | 独立 app 被串行；JoinExisting 必须共享真实结果，不能复制“空返回” |
| 更新全部/自动更新 | 各自 forEach 串行下载 | 外层入口抵消下载器并行能力 |
| APK 下载 | 目标 3 槽，但 200ms 轮询计数与置 Downloading 非原子 | 存在 TOCTOU 超额窗口，真机频率仍需压测 |
| 下载资源 | 字节、SHA-256、安装混在阶段计数中 | 应拆为独立资源阶段，不能持有网络槽做 hash/安装 |
| 元数据 | 多功能分别使用 8/15/20/25 Semaphore，更新检查没有统一预算 | 无共享执行预算；实际 egress 还可能是 backend、mirror、CDN |
| DB | Room 单 writer；sync 将多个 per-app 循环放进一个长 immediateTransaction | 单写者正确，长事务放大等待；先改事务边界，不并行化 DB |
| 系统安装 | 现有 serializer 默认 15s，并存在 timeout=0 强抢与 DELEGATED 异步结算 | 不能宣称安装永远严格串行；新协调层不得绕过或复制该机制 |
| 协程 scope | 共享 IO scope 与多个功能自建 scope 并存 | scope 不是调度策略，不能继续无约束 launch |
| Coil | 统一 ImageLoader 仅增加 SVG decoder，无应用内图片串行队列 | 不为图片再造调度队列；当前 3.6.3 行为要重新验证 |
| 图片尺寸 | 通用 GitHubStoreImage 已按约束尺寸请求 | “主列表都按原图解码”不成立 |
| Android 应用图标 | 组合期存在 PackageManager/APK 读取和 toBitmap 候选路径 | 实测每次进应用库出现 21 次 decode、约 47ms，但确切调用者仍需插桩确认 |
| Apps 派生状态 | Main.immediate 上反复全量过滤、排序、分组，下载进度又重写全量列表 | 快滚不能只归因图片；需要独立优化增量派生 |
| Markdown 图片 | 固定 2048px；不同 URL 的 HEAD probe 被全局 `probeMutex` 串行化，通过后才创建 painter；probeCache 是普通 mutableMap，组合线程读、IO 线程写 | 贡献者头像等高扇出小资源会被人为串行；同时存在尺寸、数据竞争和容量问题 |

已有专项证据：

- `frame-cost-breakdown.md` 记录 4 组各 21 次 `decodeFileDescriptor`，每组约 47ms，位于应用库进入/滚动场景；确切调用者与 remember 失效机制尚未定位。
- `image-pipeline-main-thread.md` 对 Coil 3.3.0 的字节码分析显示 interceptor 编排可继承组合线程，fetcher/decoder 在 IO；该结论不能直接代替当前 3.6.3 的运行时验证。

### 1.2 仍需验证

- Coil 3.6.3 的 interceptor、fetcher、decoder 回调线程与 item dispose 取消行为。
- 快滚主要耗时来自图标、Apps 派生、Coil 编排、decode、动画、语义还是 GC。
- 下载并发超额在真机上的频率。
- 启动 sync 与页面刷新 sync 的冲突。
- IO 池饥饿和各阶段启动耗时。
- 任何固定并发数是否适合所有设备。

## 11. 交付范围参考

本节保留原切分的技术说明，不是进度清单，也不代表固定施工顺序。统一编号及当前依赖见 [调度改造 PR 台账](scheduling-pr-tracker.md)。原 `PR-I0`、`PR-A`、`PR-I1` 分别归入 `SCHED-U1`、`SCHED-U2`、`SCHED-U3`；其余同名后缀对应 `SCHED-*`。

### PR-I0：图标与 Apps 派生，独立先行

- 插桩确认 remember 失效与 decode 调用者。
- 图标异步缓存、Apps 增量派生。
- 用已有帧成本场景复测，不依赖调度层。

### PR-D：调度设计文档

包含[设计索引](2026-12-01-parallel-scheduling-design.md)及子规范、决策与评审追溯、指标与测试模型，不修改当前 stacked PR。

### PR-K：ResourceController + UpdateTasks 一个真实消费者

- 只实现 UpdateTasks 需要的 readiness、Metadata/Compute、Join、取消和指标。
- 同 PR 将 check-all 从逐 app 串行迁到受控并行，证明 deletion test：删除哪段全局串行和等待空返回，得到什么可测改善。
- 不提前实现无消费者的 lane、公平机制大全或通用重试。

### PR-M：其他元数据入口

- Home/Search/Starred 等逐步共享真实 egress 执行预算。
- 复用现有 RateLimitRepository cooldown，不重复建 owner。
- 不再重复实现 UpdateTasks。

### PR-B0：DownloadExecutionHost 与前台适配器

- 将 `DownloadNotificationObserver` / `DownloadForegroundController` / `DownloadForegroundService` 收口到下载模块内部的 `DownloadExecutionHost`。
- 通知由下载模块拥有，不回到 notification-only guard。
- `startForeground()` 在任何 DB/网络/文件等待前立即执行，先使用占位通知。
- 同一 session 去重 start；超时/失败进入 Degraded，禁止连续三次启动。
- FGS 是 best-effort，Degraded 不取消下载，不删除 `.part`，下载进入 RunningBestEffort 或 Interrupted。
- 用户发起的下载不因切后台暂停；进程被杀进入 Interrupted，依靠断点续传恢复。
- 最后一个 BulkTransfer 结束后只 stop 一次。
- 默认同进程；不把 notification-only 独立进程作为本 PR 方案。
- 该 PR 可以独立于 AutoUpdate canonical key/digest 的共享仲裁迁移先行修复崩溃；独立 digest 修复证据不等于该 PR 已完成。
- 该 PR 不依赖调度 kernel、SceneFocus 或 DownloadTasks 全量迁移，可作为独立 correctness PR 先落地。

### PR-B：下载编排

- 原子 lease 替代轮询计数。
- 字节/hash/安装拆阶段，阻塞取消等待真实停止。
- AutoUpdate 的 canonical 身份与 digest 门控已有独立修复证据；接入前仍需验证共享仲裁、恢复和与 DownloadTasks 的归属，不能把独立修复等同于本 PR 已完成。
- DownloadTasks 接入 PR-B0 的 DownloadExecutionHost；FGS 失败不阻塞字节传输，进程被杀后按断点续传恢复。

### PR-S：启动与同步

- 改造 Android/JVM AppDatabase DI 与首帧策略，接 DatabaseGateState。
- Desktop 文件/注册表移出首帧。
- sync 单飞与短事务化；已有下载/安装工单先定向 reconcile，当前页面结果优先，默认维护扫描在恢复结果明确后提档，不按全量扫描阻塞恢复。

### PR-A：贡献者头像与 Markdown 并行管线

- 不同 URL 的 HEAD/probe 有界并行，同 URL single-flight，移除覆盖网络调用的全局 probeMutex。
- 有界线程安全缓存、尺寸修正、可见区域加载与 100+ 头像基准。
- 可与调度 kernel 独立推进，不等待通用调度层。

### PR-I1：Coil 与 Lazy 调优

- 在 I0/A 和 Coil 3.6.3 EventListener 证据后，决定 context/decode/Lazy prefetch。
- 不重复实现 PR-A 的 probe 并行与缓存。

这些 PR 不混合更新检测修复，也不强行叠成一条长栈；按真实依赖和共享文件排序。

## 12. 明确负面清单

- 不提供任意 suspend lambda 的全局提交器。
- 不用 lane 取代 serializer、Room writer 或平台下载取消。
- 不做全局 FIFO、全局共享等待队列或全局 Semaphore。
- 不用 repo host 代替真实 egress。
- 不新建第二个 rate-limit cooldown owner。
- 不把 Join 的寿命绑定到第一个 caller。
- 不把取消协程当作平台调用已停止。
- 不把 Replace 当作撤销旧 DB 写的能力。
- 不把 readiness 等待放进有界 lane 队列。
- 不把 Coil 3.3.0 证据直接当作 3.6.3 实测。
- 不把 AutoUpdate 独立 digest 修复等同于共享仲裁已完成；接入 DownloadTasks 前必须另行验证其 owner、恢复和归属。
- 不把 DownloadExecutionHost 放进调度 kernel。
- 不在 `startForeground` 前查询 DB、网络、文件或等待下载 controller。
- 不对同一 FGS session 连续重试 `startForegroundService`。
- 不把 FGS Degraded 当作下载 Failed，也不因此删除 `.part`。
- 不把 notification-only guard 或 notification-only 独立进程重新引入。
- 不因用户切后台主动暂停已开始的用户下载。
- 不用无限保活、自动复活或忽略 `onTimeout` 对抗 Android。
- 不把独立进程当作主线程阻塞的根因修复。
- 不在没有帧数据时宣称滚动改善。
- 不把设计文档、调度实现、图片专项和之前的更新修复混成一个 PR。

## 13. 仍需实测才能定稿的参数

1. 各资源的并发值和队列容量。
2. 每 egress 的并发与 cooldown 等待策略。
3. 快滚主因：图标、Apps 派生、Coil 编排、decode、动画、语义或 GC。
4. Coil 3.6.3 缓存与 dispose 行为。
5. Desktop DB/窗口/注册表启动耗时。
6. 长事务拆分后的 writer wait 与一致性边界。
7. Join 无 waiter 后，各操作应停止还是后台完成。
8. 每个镜像的实测延迟、健康判据、连接/首字节/停滞超时和测量有效期。
9. 页面可逆重动作的稳定窗口、停放条件和停止确认时限。
10. Refresh 短合并窗口与各 source 的强制刷新额度。
11. 日志单文件预算、快照条目上限、逐行编码与解码、轮转和淘汰成本。

这些参数未定，不妨碍先确定操作语义和迁移顺序；不能用固定线程数代替验证。
