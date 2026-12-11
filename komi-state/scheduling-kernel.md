# 调度内核与具名操作

[返回调度设计索引](2026-12-01-parallel-scheduling-design.md) · 保留原章节编号，方便与历史评审对照。

## 3. 外部 seam：具名操作，不是通用提交器

### 3.1 为什么不用任意 lambda + lane

任意 suspend lambda 不能向调度器证明内部真实使用了哪个 host、是否嵌套 hash、是否持有另一个 Semaphore、是否执行阻塞下载。只给 lambda 标 lane 会形成“账面调度”，并可能在嵌套 submit 时自锁。

因此首版只提供具名操作：

```kotlin
interface UpdateTasks {
    suspend fun checkWindow(
        packageName: String,
    ): TaskHandle<UpdateCheckResult>

    suspend fun checkAll(): TaskHandle<UpdateSummary>
}

interface DownloadTasks {
    suspend fun enqueue(
        request: DownloadRequest,
    ): TaskHandle<DownloadResult>

    suspend fun cancel(request: DownloadRequest)
}
```

caller scope 不拥有 operation。调用方在自己的 `viewModelScope` 中 `await()`；等待协程被取消只 detach 本次等待，不自动终止仍被其他 caller 使用的共享操作。operation 由 coordinator 的 owner registry 管理，下载等显式取消通过操作自己的 `cancel` 命令完成。

- **为何公开 `cancel` 不返回布尔/停止结果**：调用方极易把 `cancel(): Boolean` 误解为“底层句柄与文件锁已释放，现在可以立刻删改 `.part` 文件”；不可违背的方向是让 `cancel` 只做幂等停止登记，真正的资源释放与终态只能由 `await()` 在物理清理完成后交付。公开 `cancel` 只幂等登记停止意图，不以返回值冒充停止受理、实际停止或停止等待超时；真实终态仍由 `await()` 提供。

实现内部明确拆分：

```text
UpdateTasks:
  readiness -> metadata -> optional local hash -> domain commit

DownloadTasks:
  canonical key -> byte transfer -> hash -> DB park -> serializer -> async proven settlement
```

每个阶段由实现向内部 ResourceController 申请对应 lease，调用方无法随意改变资源分类。

### 3.2 共用 TaskHandle 与结果契约

- **现实痛点与设计方向**：Kotlin 协程默认用 `CancellationException` 同时表达外部取消与内部超时/异常，且把 `cancel()` 返回当作“已停妥”，结果造成 UI 把下载超时误报为用户取消，或在底层 OkHttp 流/文件句柄尚未关闭时提前覆写 `.part`。因此必须把“等待者解绑 (`detachWait`)”、“操作停止中 (`Stopping`)”与“物理收尾后的终态 (`Completed/Failed/Cancelled`)”三者正交分离。

```kotlin
enum class TaskStage {
    Queued,
    WaitingReadiness,
    Running,
    Stopping,
    Terminal,
}

sealed interface TaskOutcome<out T> {
    data class Completed<T>(val value: T) : TaskOutcome<T>
    data class Failed(val error: TaskError) : TaskOutcome<Nothing>
    data object Cancelled : TaskOutcome<Nothing>
}

interface TaskHandle<T> {
    val stage: StateFlow<TaskStage>
    suspend fun await(): TaskOutcome<T>
    fun detachWait()
}
```

约束：

- `await` 返回 Completed/Failed/Cancelled，不把普通失败和取消混成同一异常路径。对外输入输出与全局 8 个固定 `FailureCode` 统一遵守[窄门三协议](scheduling-mechanical-contracts.md#13-窄门三调用方ui--worker-具名操作taskhandle)（支持 `userInitiated` 真人单次破冰权与 `resetSoftState()` 软复位）。
- 等待方取消或调用 `detachWait` 只解除自己的等待，不能取消共享 operation。
- 操作级取消只由 operation owner 通过具名命令发起，例如 `DownloadTasks.cancel(request)`。该命令只登记停止意图，重复调用幂等，不要求调用方依据 Boolean、停止受理或超时返回值决定资源是否安全。
- 取消必须双向适配：协调层发出停止请求，模块阻止新的阶段、请求和重试，停止底层执行并收尾；协调层等待模块执行结束并取得结果，不要求另发一条「我停了」的消息。内部停止监督可以返回或记录 `StopTimedOut`，但它只表示本次监督未完成，不是公开取消结果或任务终态。
- 下载模块负责下载超时及错误反馈。下载取消时通过网络适配器断流，再处理在途写入、关闭文件和整理续传状态。对 OkHttp 等阻塞调用，适配器必须执行现有 `cancelDownload` 并 join，不能仅取消协程就报告停止。
- 正常做完返回 `Completed`；按取消要求停完返回 `Cancelled`；下载超时或执行出错，收尾后返回带原因的 `Failed`，不吞错误，也不当成用户取消。断流、错误反馈与整项任务终止是不同信号。
- 各资源在确认不再使用时分别归还；网络响应流确认结束即可归还网络并发许可，不必等文件清理。`Terminal` 只在模块执行及清理结束、剩余资源归还和最终状态可读后进入。
- 模块接入时测试双向停止和失败结果：叫停后不再发请求或重试；返回终态后不再写文件；注入下载超时或 I/O 错误，确认调用方能拿到失败原因，而不是一直等或收到取消。

### 3.3 去重由操作定义，调用方不能选择

- **现实痛点与设计方向**：Library 与 Details 等不同调用方互不知晓对方的写入约束，若允许调用方自由选择 `RunInParallel/Join/Replace`，要么造成同一 `.part` 并发写坏文件，要么把证据源不同的 `forced selection` 误 Join 进普通 `update-window` 污染结果。因此并发规则与身份去重属于领域正确性属性，必须内聚在具名操作与 `WorkKey` 内，不对 UI 开放策略开关。

首版不提供调用方自选的 RunInParallel / Join / Replace。每个具名操作自己定义 key 与策略：

```text
UpdateTasks.checkWindow(packageName):
  key = update-window:{packageName}
  同包 JoinExisting，不同包并行

UpdateTasks.checkAll:
  不创建第二个证据来源
  fan-out 到各 update-window key 并聚合结果
  相同输入 JoinExisting，用户主动请求可提升在途任务优先级

DownloadTasks.enqueue(request):
  key = canonicalAssetKey(source, releaseKey, assetKey, expectedDigest)
  同资产 JoinExisting，文件路径与安装包名不能代替资产身份
```

首版明确保持 unmanaged、不得与 `update-window` Join 的检查入口：

```text
checkForUpdatesWithReleases
recordRefreshedRelease / forced selection
```

它们使用与普通窗口不同的证据来源，forced selection 还具有 latest-wins 语义。迁移必须另设操作契约和提交令牌，不能复用普通 window key。

`TaskKey` 由操作内部生成，不需要靠泛型在运行期防止错误 Join。

### 3.4 Join 的寿命与优先级

- **现实痛点与设计方向**：若共享操作绑定第一个发起页的 `viewModelScope`，屏幕旋转或首页关闭就会误杀仍在等待该结果的其他页面甚至用户下载；而若为了服务新加入的前台需求粗暴强停在途 DB 事务或系统安装序列化器，又会破坏写入原子性并白费已下载字节。因此操作寿命归属业务 owner，提权只作用于未开始阶段及适配器明确支持的安全调节维度。

- 共享操作由 operation owner 管理，不死属于第一个 caller 的 ViewModel scope。
- 每个 caller 的 await 有独立等待生命周期；等待方取消或 detach 只解除等待，不自动取消仍被其他人使用的操作。
- 操作在无任何 waiter 且业务 owner 已结束时，按操作定义停止或继续后台完成：
  - `checkWindow`：无 waiter 可停止，避免离开页面后继续消耗网络。
  - `DownloadTasks`：用户已发起的下载不因页面离开而自动取消，必须显式 cancel。
  - `checkAll`：由 WorkManager/process owner 控制。
- 后台操作被用户主动 Join 且当前可见结果或操作正被该执行阻挡时，共享执行的有效需求应提升为 `ForegroundNeeded`，UI 等待同一个 operation 的结果，不另起高优先级重复执行。
- 提权影响尚未开始的阶段；当前阶段不重启，DB 事务和系统安装不被抢占。适配器明确支持时，当前阶段也可调整带宽或资源分配，但不能把提权当成当前响应会瞬间完成。提权方离开后按剩余需求重算，不回滚已提交结果。

#### 取消、停止与超时（SCHED-K）

- **现实痛点与设计方向**：当取消落到卡在阻塞 I/O 或文件 `close()` 上的原生调用时，若凭计时器提前标成 `Cancelled` 并放行同 key 新任务，旧线程醒来会与新任务并发写坏同一文件；但不限时死等又会让同 key 永远卡死。不可违背的方向是宁可记 `StopTimedOut` 并隔离冲突 key/槽位等待复查也不伪造已释放，同时确保无冲突任务照常推进（`L1=2s`、`L2=6s` 与 `stopConfirmTimeoutMs` 为可按平台实测调优的初版阈值）。

| 事件 | 结果 |
|---|---|
| 等待者离开，仍有有效需求或业务 owner | 只 detach，按剩余需求重排；用户下载不因离页停止 |
| 排队取消先于准入 | 原子移出待处理集合，不启动、不占执行许可 |
| 准入先于取消，或最后一个需求离开且操作允许撤销 | 进入 `Stopping`，撤销后续阶段及普通结果的提交资格，向底层发出一次停止请求；不回滚已提交事务 |
| `Stopping` 收到同 key 请求 | 不 Join 正在停止的执行；合并为有界候选，按 **L1(2s) → L2(6s)** 两段等待复查（期间 0 通道占用）：旧执行退出则立即正常接续，满 8s 仍未退出则安全结算为 `Failed(ResourceStuck)`，严禁并行写同一目标文件 |
| 模块执行结束且清理完成 | 归还剩余许可，发布实际终态；若此前已报告停止未确认，补记最终结果 |
| 停止确认超时 | 内部停止监督先记录正式版可见 `WARN` 事件（`StopTimedOut`），任务仍是 `Stopping`，不冒充 `Cancelled` 或模块的 `Failed`。响应流已确认关闭而仅本地文件收尾卡住时，立即归还网络许可、仅继续隔离冲突文件 key；物理槽位被真僵尸占满时严守硬上限返回 `Failed(ResourceStuck)`，不开破上限逃生槽（详见[僵尸隔离与自愈保险丝](scheduling-mechanical-contracts.md#43-僵尸槽三阶梯与防自身-bug-的-4-根自愈保险丝)） |

按操作/阶段 profile 配置有限的 `stopConfirmTimeoutMs`，从登记停止请求时起用单调时钟计时；重复取消不重置截止时间。调用者自己的 UI 等待期限和任务运行超时是两回事：UI 可以先解除等待；任务运行超时可触发取消，但不能替代停止确认。停止监视不依附页面，底层确认后才能释放；不能确认时隔离受影响的执行，不重启任务、不凭计时器回收许可。具体时长按平台适配器实测，发布 profile 必须显式提供有效值。

停止与结果诊断必须分别记录 `stopRequested`、`stopWaitTimedOut`、模块实际执行结束、必要清理结束、各资源实际释放及最终 `TaskOutcome`。每个事实由真正掌握它的模块或资源 owner 报告，日志不是状态源，缺日志不等于事件未发生。

### 3.5 Replace 不能替代提交令牌

取消旧任务不能撤销已经发生的 DB 写。latest-wins 必须同时具有：

- 排队/执行阶段的 Replace 语义；
- 写入阶段的 generation、CAS 或 commit token。

例如 Details 已验证的 `LatestSelectionWriter` 继续使用自己的 mutex + generation。协调层不得宣称“取消旧协程就保证最后一次选择落库”。

### 3.6 后续开发者如何发现、使用与扩展

- **现实痛点与设计方向**：若调度契约只停留在设计文档里且没有固定扩展顺序，后续开发者在多仓协作中为图快仍会随手新建全局 `Semaphore` 或先做泛化 lane，造成“账面调度”回潮。因此必须以实现仓 `docs/agents/scheduling.md` 作唯一代码入口向导，并强制按“先业务身份与真实资源阶段、再接入口与测试”的顺序扩展。

调度语义不能只存在这份设计稿里。实现 PR 必须同时提供 `docs/agents/scheduling.md`，并从根 `AGENTS.md`、`docs/agents/architecture.md`、相关 feature notes 链接到它。文档至少包含：

```text
什么时候必须使用具名操作
什么时候应使用 Coil/Room/WorkManager 原生机制
如何定义 operation key、结果和重复策略
如何声明 readiness、资源阶段与真实 egress
如何实现平台取消并等待真实停止
如何补 Join、取消、lease、gate 和并发上限测试
未接入任务的清单与迁移状态
```

新增操作按固定步骤扩展：

1. 先写 operation 的 typed result 和 canonical key，不从新建全局 lane 开始。
2. 定义同 key 的 Join/Replace/并行规则，以及 Join 的寿命与优先级提升。
3. 列出真实资源阶段，不把整个过程笼统标成 Metadata。
4. 接入已有 readiness，不伪造不存在的 late-init gate。
5. 定义平台取消与清理，证明 lease 在真实停止后才释放。
6. 加确定性测试、指标和 feature 文档，再开放给其他页面。

### 3.7 未接入调度器的任务是什么语义

- **现实痛点与设计方向**：存量代码无法在单 PR 内全量迁移，若不显式划定边界，评审者要么用新调度不变式错误阻塞旧模块，要么旧代码悄悄逃逸网络硬限或被误记为已迁移。不可违背的方向是承认增量现实：本地调度断言只约束已迁移路径、出网流量率先收口进 Gateway、严禁无 owner 后台泄漏，并用下表诚实维护未接入台账。

未接入任务标记为 `unmanaged`：

- 继续按原有 scope、Semaphore/Mutex 或 Coil/Room/WorkManager 的原生机制执行。
- 不被新协调层隐式拦截，也不享受其统一背压、优先级、去重和指标。
- 不计入“已迁移任务”的本地调度断言，必须在迁移清单中显式列出。已经接入 Gateway 的请求仍计入它的网络预算。

按客户端跟踪网络接入，按模块跟踪业务调度，两者分别验收。应用自己发起的出网最终统一经 Gateway；迁移中尚未接入的客户端单列，不宣称已全量统一。移交外部浏览器的请求不属于应用出网。已接入的旧入口若来源已知，用显式适配保留原有用户行为，不凭旧入口自动提档；来源未知且缺少上下文才按决策 D6 使用保守的 Gateway 降级。两者都不得绕过网络硬限制。

对新代码和改动代码，按以下顺序选择：

1. 已有具名操作能表达时，必须复用，不再写第二套 scope/queue。
2. 属于 Coil/Room/WorkManager 原生职责时，使用原生机制，只做必要适配和观测，不重复调度。
3. 没有对应操作但会共享网络、CPU、文件或安装资源时，在同一 PR 增加具名操作与测试，不把新的全局 Semaphore 当默认快捷方案。
4. 真正页面局部、无共享资源的工作可继续使用 `viewModelScope.launch` / `LaunchedEffect`，但必须有 owner、取消和明确的无共享资源理由。

`GlobalScope`、无 owner 的新 CoroutineScope、无界 Channel、Main 上的 runBlocking 不允许作为 unmanaged 的借口。后续可针对已迁移区域加 konsist/静态检查，但不用一条禁止所有 launch 的规则误伤合法的 UI 局部工作。

### 3.7.1 首版 unmanaged 清单

| 组件 | 为何暂不接入 | 现有 owner |
|---|---|---|
| `checkForUpdatesWithReleases` | 输入是调用方 release 列表，不是普通窗口证据 | Details 调用链 |
| `recordRefreshedRelease` forced selection | 与普通检查不同证据来源，且有 latest-wins 写入 | `LatestSelectionWriter` + UpdateStore |
| `UpdateCheckWorker` / `AutoUpdateWorker` | 后台恢复和共享仲裁仍由独立迁移项处理 | WorkManager |
| `AutoUpdateWorker` canonical 身份与 digest | 独立修复已有复现、回归和推送证据，但共享 `DownloadTasks` 仲裁尚未迁移；不得把独立修复等同于调度迁移完成 | WorkManager / downloader |
| PR-A AvatarFetch | `core/presentation` 不能依赖 data coordinator，头像另有高扇出预算 | PR-A 内有界 fan-out |
| Coil memory cache / decode | 内存 Bitmap 和目标尺寸 decode 属库职责；网络经 NetworkGateway，磁盘经 BrowsingCache | Coil |
| Room writer / system serializer | 领域正确性机制，不由调度器替代 | Room / serializer |
| `DownloadForegroundService` | 平台 FGS 适配器；通知和 host 生命周期由 `DownloadExecutionHost` 拥有，不由 kernel 替代 | Android service |
| `DownloadNotificationObserver` / `DownloadForegroundController` | PR-B0 收口进 `DownloadExecutionHost`，不是长期保留的 unmanaged 桥接 | 下载模块 |

这张表必须随实现 PR 更新，不能把“未登记 unmanaged”当成已接入。

## 4. 内部 ResourceController

- **现实痛点与设计方向**：若把 `ResourceController` 暴露给 ViewModel，或允许未声明的嵌套持锁（如持网络许可跑本地 hash，或用一把大锁包住全流程），必然引发跨模块加锁顺序死锁并白白占死远程限流配额。因此控制器严格私有内聚，各资源阶段各自持锁、用完即还。

ResourceController 只存在于具名操作的 implementation 内，不暴露给 ViewModel 或任意调用方。

内部能力：

```text
readiness 管理
有界 lane 队列
本地执行 lease 与网络候选排序（网络准入由 NetworkGateway 单独持有）
公平与优先级
lease 生命周期
取消与停止等待
指标记录
```

实现可拒绝未声明的嵌套 lease，防止 Metadata -> Compute 变成持锁重入。只有契约明确允许的真实资源重叠才可并存，例如流式下载同时持有网络 permit 与文件写入 lease；响应流实际关闭后必须先退网络 permit，纯文件 flush/close、hash、DB 或安装阶段不得继续持网络许可。不得为了实现方便把整个执行再包进一把“大本地锁”。

### 4.1 准入顺序

- **现实痛点与设计方向**：若先占网络许可再等本地槽或 DB readiness，等待期间会白白浪费上游名额；若占着本地槽死等网络冷却，本地计算与磁盘任务会全盘饿死；若多桶扣减非原子，任一桶拒绝都会漏还前面已占的槽。不可违背的方向是：readiness 等候零占槽、本地与网络复合准入原子化、网关拒绝即退本地槽由单入口 `pump` 遇阻跳过重放（`2s` 非空慢心跳与 `0~50ms` 抖动为可调初版阈值）。

```text
1. 校验业务 owner、输入和去重策略
2. 等待 readiness（不占 lane 队列、不占执行 lease）
3. ready 后进入有界 lane 队列
4. 需要本地槽时先取得本地 lease；需要出网时立即向 Gateway 尝试准入
5. 条件全部满足才执行；Gateway 不准入则立即归还本地槽，按等待原因重新调度
6. 确认某项资源不再使用就归还该项许可，不必等其他资源一起释放
7. 进入下一阶段或领域提交
8. 清理完成后发布 Terminal 与指标
```

同一执行只登记一次；ResourceController 管本地执行名额，NetworkGateway 管网络许可，但同一复合准入必须在一个逻辑一致性边界内完成。所有适用桶的检查与登记原子生效，部分登记失败必须全部回滚。Gateway 在本地槽已取得后立即按[窄门二优先级](scheduling-mechanical-contracts.md#12-窄门二networkgateway--调度协调器准入裁决指令)返回 5 条机械动作指令之一（`Grant` / `FailFast` / `SwitchHop` / `DeferUntil` / `WaitSignal`），不在该调用内等待额度或冷却；未准入就立即撤回本地槽，由协调器内部的**单入口顺序派单器 `pump`** 在许可释放或单调时钟闹钟到点时按档位试探、遇阻跨通道跳过（配 `2s` 非空慢心跳防漏唤醒兜底），严禁固定间隔轮询重试。路单按单向指针 `hopIndex` 向前推进防乒乓；正常跨域名 `302` 重定向先退旧 host 许可再申目标许可，但不扣减错误重试配额。每张发放的许可硬绑持有协程 `Job.invokeOnCompletion` 自动归还，防漏释放 Bug。本地与网络/计算阶段严格采用**两段式交接（退旧槽 → 申新槽，绝不持 A 等 B）**。

readiness 未满足的任务只在轻量等待集合中，不占执行队列或 lease，但仍计入待处理预算。

#### 过载与背压

- 先按具名操作去重，再为唯一待处理工作计数；readiness 等待、执行排队、网络冷却和重试等待都必须有界。批量操作按可用容量分批展开，不为全量输入一次性创建子任务。场景 demand 提交最新视口快照，合并中间变化；过时需求不能在资源恢复后重新启动。
- 满载时先回收已失效工作，再由有效可见需求替换尚未运行的预取；仍无法受理时返回可识别的过载结果，不无限等待。已受理的用户下载保留持久状态，不能作为淘汰项；未受理必须明确反馈，不能显示为已加入队列。
- Gateway 唯一负责网络冷却和请求准入；具名操作负责是否重试及次数，若由 WorkManager 驱动则明确由哪一层负责，避免层层重试。冷却/退避不持执行 lease；再次调度时重查 owner、最新 demand 和预算。被单一 host 阻挡的候选不能阻塞其他合格候选。

### 4.2 复用现有 DatabaseGateState

- **现实痛点与设计方向**：冷启动 DB 尚未就绪时若强行扫描，要么丢弃结果要么让 UI 闪现“0 个已安装应用”的假空态；而为尚不存在的组件虚构 `NetworkClientReady` 等状态机只会平白增加死锁点；当 DB 已进入 `Recoverable/Blocked` 时继续联网更是白烧配额。不可违背的方向是只复用真实存在的状态机、准备期 UI 稳态过渡、坏库零联网快败（`15s` 等待上限为可调初版阈值）。

首版 readiness 只接已有 `Preparing / Ready / Recoverable / Blocked`：

- Preparing：门口轻量等待，不占 lane、不占网络槽；绑 `15s` 硬等待上限，超时先写 `ERROR` 兜底日志再返回 `Failed(ResourceStuck)`。等待期间 UI 显示准备态，严禁提前渲染“0 个已安装应用”假空态。
- Ready：允许进入 lane。
- Recoverable / Blocked：先写 `ERROR` 诊断日志，所有需落库操作 0 发包直接 `FailFast(ResourceStuck)`，不无限等待也不白烧网络配额。
- owner 取消：从等待集合移除。

不创建没有真实 late-init 状态的 `NetworkClientReady` / `InstallerReady` 抽象。将来出现真实状态后再增加。

## 数据与更新操作

### 4.4 Room 与系统安装不另起一套锁

- **现实痛点与设计方向**：Room 单写锁与 Android 系统安装序列化器本身就是底层真实锁，调度层若在外部再套一层同步锁，必然制造双锁顺序死锁，且无法替代安装后的异步证明结算语义。因此调度层尊重既有领域正确性主权，只负责拆短事务与可观测，绝不重复造锁。

- Room 单 writer 保持，DatabaseWrite 初期只观测，不增加第二个 writer lane。
- sync 长事务先拆短，再谈调度优化。
- 系统安装继续由现有 serializer 决定 handoff 和超时。
- 15s/timeout=0 强抢及 DELEGATED 后的 PackageEventReceiver 异步结算是独立正确性问题，不在性能 PR 中宣称已解决。
- 不在 ResourceController 内复制安装锁，也不把异步 proven settlement 包在安装 lease 内。

### 6.1 更新检查不是纯 Metadata 任务

`checkForUpdates` 入口可能先经 ParkedInstallSettler 读取并 hash APK，然后才拉网络。实现必须按真实阶段拆分：

```text
local settle / optional hash
-> metadata fetch
-> optional binding hash
-> UpdateStore commit
```

不能把整个 `checkForUpdates` 包在一个 Metadata lease 中，否则“网络 permit 不覆盖 hash”只是文档口号。

`checkAll` 是对一组 `checkWindow` 的 fan-out 聚合，不是第三个证据来源。

- **现实痛点、方向与初版参数**：`checkAll` 若另建套路会成为与 `checkWindow` 冲突的第三套证据源；若串行或静态 `chunked(4)` 会被单个慢仓库队头堵死整批，而完全无界并发又会把数十份大 JSON 留在内存触发 OOM。不可违背的方向是以 `checkAll` 作为 `checkWindow` 的跨通道交错有界扇出，冷却严格始于 `Terminal` 且不改写单 app 正确性语义；其中的 `inFlightCap = 6~8`、`45s` 零进展看门狗、`3~5s` 手动冷却与 `3m` 自动退避均为可按实测调优的初版参数。

具体机械规则：废除静态 `chunked` 批处理，改为读取 `(packageName, sourceHost)` 跨通道交错轮转喂入有界活跃窗口（`inFlightCap = 6~8`，防止大量 JSON 积压内存，整体以连续 `45s` 零进展看门狗替代固定总耗时上限），并严格遵守[聚合扫描 4 条机械边界](scheduling-mechanical-contracts.md#41-checkall-聚合扫描-4-条死规则)（在途或队列已有扫描绝不叠第 2 轮；所有手动 `3~5s` 短冷却与自动 `3m` 失败退避一律在整轮扫描 `Terminal` 结束后起算；取消时对正被详情页共享的单包执行 `detachWait` 立即解绑不干等；中途新导入包自动补齐差集；WorkManager 仅在断网全军覆没 0 成功时才 `Result.retry()`）。并行只改变不同 app 的调度，不改变：

- 单 app 的阶段顺序；
- UpdateStore snapshot/CAS；
- pending settle 的证明；
- 同包 Join 的结果内容。

`checkForUpdatesWithReleases` 和 `recordRefreshedRelease` 首版保持 unmanaged，禁止加入 `update-window` 的 Join。forced selection 仍由 `LatestSelectionWriter` 与 UpdateStore 的提交语义保护。

### 6.4 DB 事务

- **现实痛点与设计方向**：SQLite/Room 是单 writer 模型，若在一个事务内夹带网络请求、PackageManager 查询、APK 哈希或批量全库循环，会把独占写锁拉长至数秒乃至超时，导致前台收藏与状态写入卡死或 ANR。不可违背的方向是事务内只保留必须原子的纯列状态提交，一切外部交互与重 I/O 外移并按单应用拆短事务。

- 不在一个 immediateTransaction 中处理整个应用列表。
- per-app pending/migrate/version 使用独立短事务。
- 网络、PackageManager、APK、文件删除、注册表操作移到事务外。
- 必须原子的列仍在同一事务提交。

