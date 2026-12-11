# SCHED-GK-PR1：核心 Gateway + UpdateTasks 开工工单

版本：2（2026-12-10，Asia/Shanghai，并入 [非理想环境下沉与机械指令契约](scheduling-mechanical-contracts.md)）
状态：已锁定基线、首个消费者与 v6 机械指令契约；worktree 现有 v1 diff 待按本 v2 工单返工并完成全套新鲜验收。

## 开工边界

- **为何选 `Library Check all / Refresh` 做首个纵向切片**：若先合入一套没有真实消费者调用的调度底座，上下文丢失（如 `BackgroundRequest`）与 ViewModel 冷却联动错位等集成死角会在验收时隐身；反过来若一次性改遍 Home/Search/Download 全仓，不仅 PR 体积失控无法评审，还会与在途 `#1226/#1308/#1309/#1284` 发生大面积冲突。因此选取边界独立且痛点最明确的 `Library Check all / Refresh` 做首个端到端垂直切片验证调度契约，并对高冲突 UI 文件保持最小改动面。

- 编号：`SCHED-G` + `SCHED-K`，首个纵向切片 `SCHED-GK-PR1`。
- 基线：`89dda8249e2babdbe9d894ecee51c8ff03ee2392`（#1288 当前 head）。
- worktree：`<workspace-root>/worktrees\komi-sched-gk-update-tasks`。
- 分支：`feat/sched-gk-update-tasks`。
- 首个真实消费者：Library 的 Check all / Refresh（`AppsViewModel`，注意保持极小改动面以避让在途 PR [#1226](https://github.com/komi-store/komi-store/pull/1226)）。
- 关联契约：[机械指令契约](scheduling-mechanical-contracts.md)、[调度内核](scheduling-kernel.md)、[网络出口与预算](scheduling-network.md)、[诊断事件契约](diagnostics-contract.md)（对齐 [#1305](https://github.com/komi-store/komi-store/pull/1305)）。

## 目标

- **立项矛盾、不可妥协的架构方向 vs 可调初版阈值**：v1 暴露的 5 类问题（仓储超 800 行、假并发与重复 fake、`BackgroundRequest` 丢上下文、`CoroutineStart.LAZY` 取消竞态挂起、`AppsViewModel` 全失败刷时间与错算冷却）叠加匿名 60/h 配额脆裂与假 200 HTML 劫持，证明零碎修补扛不住非理想环境。本工单将两层明确分开：**三道窄门、控制面物理隔离、零加权三态通道闸门、单向路单、单入口 `pump`、多桶原子回滚、兜底必先写 `WARN/ERROR` 与终态后起算冷却**为不可妥协的架构方向；下文中出现的 `ControlPool(cap=2)`、`inFlightCap = 6~8`、`15s/60s/180s`、`45s` 看门狗、`3~5s / 3m`、`L1=2s / L2=6s`、`2s` 慢心跳、`[60s, 15m/65m]` 均属 **v6 初版经验阈值**，允许后续凭真实遥测微调但严禁改反方向。

用一个真实 Library Check all / Refresh 消费者，交付经得起非理想环境考验的调度基座：

1. **三道窄门机械协议**：适配器 6 种回报信号（含 404 三分类）→ `NetworkGateway` 5 条准入裁决指令（`Grant / FailFast / SwitchHop / DeferUntil / WaitSignal`）→ `TaskHandle` 运行态进度快照与 8 个统一 `FailureCode`（支持 `userInitiated` 真人单次破冰权与 `resetSoftState()` 软复位）。
2. **`NetworkGateway` 硬红线与三态通道闸门**：
   - `ControlPool(AuthControl)` 与业务 `DataPool` 顶层分池隔离 + `AuthFreezeLease` 准入栅栏模型；
   - 单一只读冷却汇总源 `EgressCooldownSource`（同时打通 `RateLimitRepository` 与 `BackendRateLimitTracker`）+ `anon / auth#<sessionGen>` 凭据代次隔离 + 未登录直连 `api.github.com` 硬降级（仅保应用库扫描，其余返 `AuthRequired`）；
   - 含休眠推进的 `MonotonicClock`（Android `SystemClock.elapsedRealtime()`，Desktop `nanoTime` + 睡眠唤醒墙钟正跳变补偿）+ 429 冷却优先 `Retry-After` / 同响应 HTTP `Date` 头外部校准并始终过 `[60s, 15m/65m]` 硬钳制；
   - 单通道零加权三态闸门 `Normal → Cautious(target = 1) → 封禁池(probeFailures, lastTriedAtMs)`（`15s/60s/180s` 自身冷却 + 真实流量单飞旁路捎带探活 + 真业务连胜 2 次清零 + 应用重启必定全清空）；
   - 整份配置校验原子切换（非法或越界配置整份拒绝保留旧值，绝不静默截断）。
3. **`UpdateTasks` 协调器与自愈保险丝**：
   - 单入口顺序派单器 `pump`（取代固定 250ms 轮询）+ 单向路单 `hopIndex`（坏跳跳过不回头，拥挤原地续试）；
   - 废除静态 `chunked(4)`，按 `(packageName, sourceHost)` 跨通道交错喂入有界活跃窗口（`inFlightCap = 6~8`）+ 阶段物理槽两段式交接 + 整轮连续 `45s` 零进展看门狗；
   - 同包 Join、用户提权、公开幂等取消命令、僵尸同 key L1(2s)/L2(6s) 复查后返 `ResourceStuck` 严守硬上限；
   - `checkAll` 聚合 4 条边界：在途已有扫描绝不叠第 2 轮；所有手动短冷却（`3~5s`）与自动失败退避（`3 分钟`）严格在 `Terminal` 结束后起算；取消时对正被共享的单包 `detachWait` 立即解绑；中途新包差集补齐；`UpdateCheckWorker` 仅在断网 0 成功全军覆没时 `Result.retry()`；
   - 配齐租约硬绑 `Job.invokeOnCompletion`、非空队列 `2s` 慢心跳、`parentOperationId` 完整因果链，且**一切兜底触发必先上报正式版可见 `WARN` / `ERROR` 诊断事件**。
4. **解决 v1 审阅与源码核查全部已知问题**：
   - 拆分 `InstalledAppsRepositoryImpl.kt` 回到 800 行以内（不加 allowlist），消除 `SharedModule` 绑定具体实现类；
   - 修复 `PackageEventReceiver` 后台补检固定 `Foreground` 与 `UpdateTasksImpl` 丢失 `BackgroundRequest` 协程上下文的问题；
   - 修复 `CoroutineStart.LAZY` 取消竞态永久挂起隐患及已结束任务的停止监督协程残留；
   - 修复 `AppsViewModel` 全失败误更新 `lastCheckedTimestamp` 与扫描开始前记冷却时间戳的问题；
   - 合并测试重复 fake，修正 `docs/agents/scheduling.md` 中 `UpdateCheckWorker` 迁移状态说明。

## 后续阶段（不属于本 PR1 完成证据）

- **为何这样切刀**：把多镜像 `smart` 测速、下载宿主、自定义路径 `#881` 与页面三阶段全塞进 PR1 会摧毁可评审性并放大回滚风险；PR1 聚焦验证“调度内核 + 网关核心闸门 + 单真实消费者闭环”，用三道窄门接口与 `MonotonicClock` 为 PR2/B/SCENE 预留平滑扩展接缝。

- 多镜像 `smart` 下载粘性选路 + `15~20 分钟` 低频懒重评、桌面活跃网卡+代理指纹监听、全局窄水管字节流速压并发（`SCHED-G PR2`）；
- 下载执行宿主、Android `StorageManager.allocateBytes` / 桌面 `FileStore.usableSpace` 分盘预检、Windows NTFS/Defender 扫毒退避改名及自定义下载路径 [#881](https://github.com/komi-store/komi-store/issues/881) 落地（`SCHED-B0` / `SCHED-B`）；
- 页面视口名单差集自动注销与 A→B→C→B→A 生命周期（`SCHED-SCENE`）；
- Home/Search/Starred（`SCHED-M`，对接 [#1216](https://github.com/komi-store/komi-store/pull/1216) 登录冻结）与浏览缓存满盘静默旁路（`SCHED-C`）。

`SCHED-G` 在 PR2 交付前保持进行中。

## 保持不变项

- **为何冻结既有正确性底座**：改动 `UpdateStore` CAS、`AutoUpdateWorker` digest 或强制把 unmanaged 入口揉进普通 `update-window`，会混淆数据正确性证明边界与并行重构边界，因此明确锁定以下不变项：

- `UpdateStore`、`UpdateGateway`、CAS/revision fence、UpdateVerdict、pending install 证明语义及 Room schema。
- AutoUpdateWorker 的独立 digest 修复。
- `#1308` 的 Details 文件、`#1309` 的详情刷新同步文件、`#1284` 的下载器文件。
- Coil、Room writer、系统安装 serializer、下载器。
- `checkForUpdatesWithReleases` 与 `recordRefreshedRelease` 的 unmanaged 语义。
- 不提供任意 lambda 提交器、全局 FIFO、全局 Semaphore、第二个 cooldown 状态账本或第二套安装状态机。

## 候选可写路径（最终 diff 必须逐项复核）

- `core/domain/src/commonMain/kotlin/**/scheduling/`：窄门三结果模型、TaskHandle、UpdateTasks、诊断事件。
- `core/data/src/commonMain/kotlin/**/scheduling/`、`core/data/src/{androidMain,jvmMain}/kotlin/**/scheduling/`：MonotonicClock、EgressCooldownSource、三态通道闸门、NetworkGateway、单入口 `pump`、路单与 UpdateTasks 实现。
- `core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/`：拆分后的 `InstalledAppsRepositoryImpl.kt`（`< 800` 行）及更新窗口检查辅助类。
- `core/data/src/androidMain/kotlin/zed/rainxch/core/data/services/{PackageEventReceiver,UpdateCheckWorker}.kt`：仅后台 `BackgroundRequest` 标记与全灭才 `Result.retry()` 边界。
- `core/data/src/commonMain/kotlin/zed/rainxch/core/data/di/`、`PlatformModule.*.kt`：必要 DI 接线。
- `feature/apps/presentation/src/commonMain/kotlin/**/AppsViewModel.kt`：消费真实 `UpdateSummary`、进度与扫描结束后起算冷却。
- `core/data/src/jvmTest/kotlin/**`、`feature/apps/presentation/src/commonTest/kotlin/**`：确定性测试与消费者状态测试。
- `docs/agents/scheduling.md`、`AGENTS.md`、`docs/agents/architecture.md`、`feature/apps/CLAUDE.md`、`komi-state/scheduling-pr-tracker.md`。

## 验收条目

1. 同包两个调用方只有一次真实执行并共享同一结果；等待方取消不影响其他 Join；`checkAll` 取消时对被共享单包 `detachWait` 立即解绑不干等，中途新增包自动补齐差集。
2. 用户 Join 在途后台检查时未开始阶段提权且不重启，离开按剩余需求重算；后台路径完整保留 `BackgroundRequest` 标记，`PackageEventReceiver` 补检不误提为前台。
3. 多桶部分登记失败全部回滚；`ControlPool(AuthControl)` 不被业务 `DataPool` 或业务僵尸阻塞；`EgressCooldownSource` 同时反映 GitHub 与 Backend 冷却，`anon / auth#<gen>` 隔离旧冷却；429 冷却支持同响应 HTTP `Date` 校准与 `[60s, 15m/65m]` 双钳制。
4. 单向路单 `hopIndex` 先释放旧 attempt 再按新目标准入且不走回头路；三态通道闸门满足轻度毛刺只进 `Cautious` 绝不跳闸、单槽慢超时连败 3 次必跳闸、封禁池按 `(probeFailures, lastTriedAtMs)` 捎带探活且真业务连胜 2 次才清零、新实例（模拟重启）必为清空态。
5. 排队取消执行次数为 0；在途取消后不再发新请求或重试；停止超时先记 `WARN` `StopTimedOut` 且不伪造终态；同 key 新请求经 L1/L2 等待未退返 `ResourceStuck`。
6. 网络响应关闭后先释放网络许可，hash/DB/安装不继续占网络；租约绑协程结束自动补还并记 `ERROR` 兜底日志，2s 慢心跳补踹漏唤醒并记 `WARN` 兜底日志，一切兜底分支均先产出 `WARN`/`ERROR` 事件。
7. Library Check all / Refresh 废除空返回、逐 app 串行与静态 `chunked`，跨 `sourceHost` 有界并行；全失败不谎报刷新 `lastCheckedTimestamp`；队列已有扫描不叠第 2 轮，手动 `3~5s` 短冷却与自动 `3m` 退避严格在 `Terminal` 结束后起算。
8. 同负载记录改前/改后行为、可见等待、并行峰值、失败/取消样本；没有数据不得宣称性能改善。
9. 新鲜运行相关 JVM 测试（`--rerun-tasks`）、编译、Spotless、detekt、`konsist-test`（含 `FileSizeTest <= 800` 行）、lint 和 `stabilityCheck`；报告明确区分新鲜执行与缓存。
