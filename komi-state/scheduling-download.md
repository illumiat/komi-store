# 下载执行、前台服务与恢复

[返回调度设计索引](2026-12-01-parallel-scheduling-design.md) · 保留原章节编号，方便与历史评审对照。

## 6. 下载执行契约

### 6.2 下载 canonical key 同时决定复用判定

- **现实痛点与设计方向**：不同架构（arm64/universal）、不同镜像重打包或同一 release 重新替换 tag 资产时，往往使用完全相同的 `app-release.apk` 文件名甚至 `versionName`；仅按文件名或版本号复用会导致断点续传把两份不同 APK 字节拼接损坏，或误装过期安装包。不可违背的方向是以不可伪造的内容来源身份四元组作为磁盘复用与并发合并的唯一权威键。

key 不能只统一文件名，还必须统一“什么字节可以复用”：

```text
source + releaseKey + assetKey + expectedDigest
```

同名不同 digest 不得复用；digest 缺失时按现有验证契约决定，不能凭 versionName 或裸 assetName 认为相同。

AutoUpdateWorker 的 canonical 身份传递与安装前 digest 门控已有独立复现、回归和推送证据，但这只证明独立 correctness 修复，不表示共享仲裁已迁移。`DownloadTasks` 首版仍不把 AutoUpdateWorker 直接接入；待下载宿主、恢复和共享 BulkTransfer 仲裁具备后，再由 `SCHED-AU` 迁移。

### 6.3 下载阶段

- **现实痛点、方向与初版参数**：一次下载同时跨越远程字节流、本地磁盘写/Windows Defender 扫毒占锁、CPU SHA-256 与系统安装序列化器；若把网络许可捆绑全过程，本地哈希或杀毒软件占锁 2 秒就会白白占死远程并发槽；反之若在流未真正关闭或文件未落盘改名前提前释放文件写隔离，又会引发 `.part` 并发写损坏。不可违背的方向是“一类资源一证、响应流关即先退网槽、文件独占锁覆盖到改名落盘完成”，绝不以牺牲已下完字节或越界清空 `BrowsingCache` 换取简单实现。下述 `+50MB / +10MB / 20MB` 空间余量、`100ms → 300ms → 800ms` 占锁退避与 `<= 500ms` 退出刷盘均为可按平台实测调优的初版参数。

```text
canonical key 去重
-> 网络 permit + 必要的文件写入 lease（边下边写）
-> 响应流实际关闭，先释放网络 permit
-> 文件 flush / close，释放文件写入 lease
-> Compute hash lease（不再持网络 permit）
-> 释放 hash lease
-> DB 短事务 park（Room writer）
-> 现有安装 serializer
-> 异步 proven settlement
```

网络 permit 跟随一次网络 attempt 和响应流，不跟随整个任务终态。纯文件、hash、DB 和安装阶段不得继续占用网络。只有确实存在共享瓶颈的资源才申请本地 lease，不能为形式统一再制造一层计数器。重定向或镜像切换必须先结束并释放旧 attempt，再重新准入。

取消必须调用平台下载取消并 join，确认实际停止和必要清理后才释放对应资源；已确认关闭的响应流可先退网络许可，仍可能被写入的文件 key 必须继续隔离。

**存储预检、跨平台文件锁与自定义下载路径预留**（详见[四大平台适配](scheduling-mechanical-contracts.md#5-四大平台android--windows--linux--macos底层差异与机械适配)与[自定义下载路径预留契约](scheduling-mechanical-contracts.md#6-自定义下载路径issue-881预留契约与目录安全红线)）：
- **按断点续传剩余差额预检空间**：准入前按 `remainingBytes = max(0, totalBytes - downloadedOffset)` 检查；Android 直接调用系统原生 `StorageManager.getAllocatableBytes / allocateBytes` 预占磁盘块（**严禁下载模块跨界清理自家 `BrowsingCache`，也不做中途每 4~8MB 磁盘轮询**）；Desktop（Windows/Linux/macOS）对目标目录 `Files.getFileStore(targetDir).usableSpace` 按同盘（`+50MB`）/异盘（目标盘 `+10MB` 且 DB 盘 `>=20MB`）前置检查，禁止同步写零预占大文件卡死磁盘。写入捕获 `IOException` 时先记 `WARN` 兜底日志，停写并保留 `.part`。
- **Windows NTFS 文件独占锁与桌面退出刷盘**：`.part` 完结改名必须先 `close()` 关闭写入流；Windows 上遇杀毒软件（如 Windows Defender）扫描占锁抛 `AccessDeniedException` 时，执行 `100ms → 300ms → 800ms` 短退避重试，绝不直接作废已下完文件；桌面窗口点击 `×` 关闭或收到 Linux `SIGTERM` 时，给在途下载 `<= 500ms` 刷盘并保存断点 `offset`；外部安装器（Windows UAC / Linux `pkexec`）在调度器外独立运行，0 槽位占用。
- **自定义下载路径（Issue #881）预留**：预留 `DownloadTargetResolver`，下载工单受理时锁定 `targetDirSnapshot`（中途改设置仅影响新下载），`.part` 建在同一目标分区下；拔盘或无写权限直接返回 `TargetDirectoryUnavailable` 绝不静默偷存回默认盘；**永远禁止对任何下载输出目录执行整目录清空**。

### 6.5 DownloadExecutionHost 拥有前台服务和通知

- **现实痛点与设计方向**：Android 12+/14+ 对后台拉起前台服务、`dataSync` 最长时限及通知权限不断收紧；如果把 FGS 当成允许传输字节的前置硬开关，任何系统限制或用户关闭通知权限都会把本可继续的下载强行取消并清掉进度；而如果在字节收完瞬间就停掉 FGS，进程极易在随后高耗时的 SHA-256 校验与 DB 入库阶段被后台杀死。不可违背的方向是把 FGS 定位为尽力而为（best-effort）的进程保护壳而非业务开关，其生命周期必须覆盖同批在途下载及其 hash/入库落盘，FGS 降级绝不等同于下载失败。

前台服务和系统通知属于下载模块，不属于 UI，也不做 notification-only guard。Android 前台崩溃属于 `DownloadTasks` 的宿主生命周期，不属于 `UpdateTasks`，也不由调度 kernel 直接调用 Android API。

职责边界：

```text
DownloadTasks
  对外提供 enqueue / cancel / state

DownloadExecutionHost
  下载模块内部 owner
  拥有下载队列、前台服务、通知、进度、停止语义

DownloadForegroundService
  Android 平台适配器
  构建通知，立即调用 startForeground()
  与 Room writer、system serializer 同类，不由 kernel 替代
```

禁止重新引入：

```text
DownloadNotificationObserver 观察全局状态
-> DownloadForegroundController
-> notification-only service
```

执行与通知分离会造成两套状态、通知落后、额外心跳和孤儿通知。

内部契约：

```kotlin
sealed interface ForegroundHostState {
    data object Stopped : ForegroundHostState
    data object Starting : ForegroundHostState
    data class Running(val sessionId: String) : ForegroundHostState
    data class Degraded(val reason: ForegroundFailure, val retryAt: Long?) : ForegroundHostState
    data object Stopping : ForegroundHostState
}

interface DownloadForegroundHost {
    val state: StateFlow<ForegroundHostState>
    suspend fun ensureStarted(sessionId: String): ForegroundHostState
    suspend fun ensureStopped(sessionId: String)
}
```

规则：

- 同一时间只允许一个 FGS session，start 调用必须单飞。
- `ensureStarted` 状态转移：Running 且同一 session 直接返回；Starting 加入在途启动；Degraded 返回当前状态；Stopped 才允许发起一次新启动。
- `ensureStopped` 等待 service 真实 stop 或明确超时，不能只发 stop 命令就认为宿主已结束。
- 同一 session 的重复 enqueue/progress 不得重复调用 `startForegroundService`。
- FGS 是 best-effort 保护层，不是字节传输的前置开关。
- `ensureStarted` 失败或超时进入 Degraded，不得连续重试形成三次 start。
- Degraded 不取消下载，不删除 `.part`，下载进入 `RunningBestEffort` 或 `Interrupted`，继续依靠断点续传恢复。
- 用户发起的下载不因切后台暂停；FGS 失败也不取消。
- 已被用户观察和期待的自动下载与手动下载平权，按同档公平规则竞争。未被观察的自动更新才可只在下一 asset 的准入点让路，当前 asset 默认不强停；独立镜像和独立资源不需要全局让路。
- FGS 生命周期覆盖本次活动 bulk 集合，直到全部进入 Parked / Failed / Cancelled。
- 字节完成后的 hash、DB park 仍属于同一 bulk 集，不因“字节结束”提前 stop。
- 系统安装 serializer 开始前可以停止 FGS；安装不是字节下载的前台宿主。
- 最后一个活动 bulk 结束后只 stop 一次，然后释放 FGS bulk session。它不是网络 permit、本地阶段 lease 或下载终态。
- FGS 的 dataSync 时间到达时，按 `onTimeout` 停止前台服务，保留下载状态，不靠重启服务硬顶。
- 用户关闭 POST_NOTIFICATIONS 时，下载照常，FGS 仍尝试启动，UI 提示通知不可见；通知权限不得阻塞 DownloadExecutionHost。

下载状态与 FGS 状态不是同一状态：

```text
FGS Running / Degraded / Stopped
下载 Queued / Running / RunningBestEffort / Interrupted / Paused / Parked / Completed / Failed / Cancelled
```

`Parked` 表示字节已就绪、等待安装或结算；`Completed` 表示整个任务完成。`Cancelled` 只表示按要求实际停完，停止意图或 `StopTimedOut` 不属于这个终态。

FGS Degraded 不等于下载 Failed。

### 6.6 FGS 适配器的主线程约束

- **现实痛点与设计方向**：Android 强制要求调用 `startForegroundService()` 后必须在约 5 秒内于主线程完成 `startForeground()` 挂出通知，否则系统直接抛出致命崩溃；在主线程查 DB、扫文件或等 controller 锁都会在高负载下撞穿 5 秒死线，而拆出只管通知的独立进程既保不住下载线程又平添 IPC 孤儿通知。不可违背的方向是 `onStartCommand` 无条件先以占位通知立即拉起前台，阻塞根因另案清理主线程，除非整体迁移整套下载宿主否则绝不做单通知独立进程。

`DownloadForegroundService.onStartCommand` 必须在任何 DB、网络、PackageManager、文件等待之前调用 `startForeground()`。启动通知可以使用占位内容，随后由进度更新替换。

禁止：

```text
startForeground 之前查 DB
startForeground 之前请求网络
startForeground 之前等待下载 controller
startForeground 之前扫描文件
在主线程同步等待 active download 集合
```

这说明：

- 网络慢不是 FGS 超时的直接解释；
- 主线程被阻塞才是同进程 FGS 无法及时执行的根因候选；
- `DownloadForegroundHost` 只能保证生命周期幂等和降级，不能修复别处对 Main 的阻塞。

默认同进程。  
不做 notification-only 独立进程，因为它只保通知、不保下载，还需要心跳和孤儿通知处理。  
只有完整下载执行宿主迁移到独立进程才评估进程隔离，且必须同时迁移下载器、状态持久化和通知，不作为 PR-B0 的默认方案。

### 6.7 中断、恢复与崩溃定位

- **现实痛点与设计方向**：进程被杀重启后，如果必须先等全库所有应用扫描完才准恢复断点，单个离线源站就会把用户已下完 70% 的 APK 阻塞死；但若不核对 `ETag` 与 `expectedDigest` 就盲目续传，上游发新版后会拼出损坏包；此外仅靠墙钟差无法准确区分短暂切后台与系统改时或杀进程。不可违背的方向是：持久化足够恢复证据并在启动时优先执行单工单定向对账，校验匹配即续传、不匹配即安全作废重下（`Superseded` / `RestartRequired`），并以 `processSessionId` + `networkGeneration` + 真实文件证据联合判定短切与长回。

```text
1. 用最终 APK 复现，抓主线程堆栈
2. 区分 startForeground 延迟与网络/DB/Compose 主线程阻塞
3. 修 DownloadExecutionHost 的单飞、立即 startForeground、Degraded
4. 再处理主线程阻塞根因
5. 不把独立进程当作根因修复
```

下载恢复语义：

```text
进程被杀 -> Interrupted
持久化 canonical 身份、offset、.part、ETag、Last-Modified、总大小、digest
启动时优先做该工单的定向 reconcile
目标仍有效且文件匹配 -> 支持 Range 则续传
目标失效 -> Superseded，不继续旧请求
不支持 Range -> RestartRequired
完成后重新校验 digest
```

复活前必须确认该工单的 owner、目标 release/asset、expectedDigest 和文件证据，不能以全量扫描作为统一前置闸门。已有下载/安装恢复扫描属于 `NormalProgress`，当前页面急需的扫描属于 `ForegroundNeeded`，默认维护扫描先为 `SpareCapacityOnly`；恢复扫描产生明确结果后，默认维护扫描提升为 `NormalProgress`，不等整个下载完成。某工单未确认时显示等待恢复确认，其他无依赖工作继续。

短时清后台与长时回归按 `processSessionId`、`networkGeneration`、页面逻辑实例及真实文件/DB 状态区分：短切且事实有效时直接接上，长回或事实变化时重新对账，不能仅按 wall-clock 或日志猜测。

不能把“独立进程”当成根因修复，也不能用无限保活对抗 Android。用户强停后不自动复活，下次启动恢复。

