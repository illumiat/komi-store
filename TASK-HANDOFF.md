# 任务继承：Komi Store 全栈调度改造收官（Flat-1/Flat-2 + Stack [1/5]..[5/5] + 工作区迁移）

状态：工作区项目资产已无损迁移至 **`<workspace-root>`**（111 worktree 双向全修、`0` 旧路径、`0` `prunable`）；Batch 1 + Batch 2 + Batch 3 **全部 2 平铺单 + 5 层调度栈（Fork PR [#6](https://github.com/illumiat/komi-store/pull/6) / [#11](https://github.com/illumiat/komi-store/pull/11) + [#7](https://github.com/illumiat/komi-store/pull/7) / [#8](https://github.com/illumiat/komi-store/pull/8) / [#9](https://github.com/illumiat/komi-store/pull/9) / [#10](https://github.com/illumiat/komi-store/pull/10) / [#12](https://github.com/illumiat/komi-store/pull/12)）与全栈合流预览分支 `fork/testbuild/sched-preview` (`72a7f7543`) 均已完成开发、100% 新鲜四段 Gradle 质量门（`FROM-CACHE=0`，0 新增 Lint issue）与独立系统契约复核（0 阻断）**；上游 `#1287` 已按授权追加纯净 revert `01ee528a7`（`README_IN_PR_FILES=0`），`origin`/`cellrishi` 0 新增分支/PR；脱敏孤儿文档分支 `fork/komi-state-docs` 同步就绪。  
更新时间：2026-12-11 22:05（Asia/Shanghai）。  
工作区快照：[WORKSPACE.md](WORKSPACE.md)。  
叠栈管理规程：[stack-management.md](komi-state/stack-management.md) | 栈锚点清单：[stack-manifest.json](komi-state/stack-manifest.json) | 栈同步工具：[stack-sync.ps1](tools/stack-sync.ps1)。  
核心机械契约（v7）：[scheduling-mechanical-contracts.md](komi-state/scheduling-mechanical-contracts.md) | 模块场景摸底：[scheduling-module-scene-fact-survey.md](komi-state/scheduling-module-scene-fact-survey.md) | PR 命名与顺序方案：[pr-naming-and-body-plan.md](komi-state/pr-naming-and-body-plan.md)。  
任务工单（v2）：[scheduling-gk-pr1-work-order.md](komi-state/scheduling-gk-pr1-work-order.md)。  
进度唯一入口：[scheduling-pr-tracker.md](komi-state/scheduling-pr-tracker.md)。

## 0. 十分钟恢复清单

1. 先读 [WORKSPACE.md](WORKSPACE.md) 的工作区、worktree 和安全边界。
2. 读本文件的“当前状态”“审阅结果”“下一步”三节。
3. 不要从零重写实现；先打开 `<worktrees-root>/komi-sched-gk-update-tasks` 核对实际分支与提交。
4. 不要使用旧的 `stack/update-evidence-main` 本地引用或 `komi-diag-main` 作为当前 head。
5. 不要直接把当前 diff 提交；先修 P0 问题和完成缺失的规格复核。
6. 不要新建同类线程；恢复可使用现有最高强度线程。

## 1. 任务目标

用 Library 的 Check all / Refresh 作为真实消费者，完成 `SCHED-G` + `SCHED-K` 的第一个纵向切片：

- `NetworkGateway` 多桶准入、冷却、配置上限、重定向/镜像重准入、原子回滚和诊断；
- `UpdateTasks.checkWindow/checkAll` 的 Join、提权、取消意图、实际停止、有界 fan-out 和真实结果；
- 删除旧 check-all 的“第二个调用等锁后空返回”和逐 app 串行；
- 保留 `UpdateStore`、CAS、pending install、WorkManager、安装 serializer、AutoUpdateWorker 和 #1308 的既有语义。

用户已确认：

- 首个消费者：Library Check all / Refresh；
- 基线：`#1288` 当前 head；
- PR1：核心 Gateway + UpdateTasks；
- PR2：镜像健康、`single` / `smart`、`networkGeneration`；
- `SCHED-G` 在 PR2 前保持进行中。

## 2. 当前基线

| 项 | 值 |
|---|---|
| Worktree（主调度栈 1..5） | `<worktrees-root>/komi-sched-gk-update-tasks`（**100% 干净**，`stack/sched-05-download-host-autoupdate` @ `f05423fd7`） |
| Worktree（Flat-1 缓存修复） | `<worktrees-root>/komi-fix-sched-cache-clear`（**100% 干净**，`4d1e02f81`） |
| Worktree（Flat-2 并发槽位修复） | `<worktrees-root>/komi-fix-dl-cap-race`（**100% 干净**，`8fa54d9fa`） |
| Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)（Flat-1） | `main` <- `fix/sched-cache-clear-preserve-downloads` @ `4d1e02f81dd959555247404e84b8fa11ac7fd319`（`:core:data` 142/142 含 `CacheClearPreservesDownloadsTest` 3/3、`:konsist-test` 20/20、0 文件冲突） |
| Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)（Flat-2） | `main` <- `fix/sched-bug-dl-cap-race` @ `8fa54d9fa8de2e9e79255bb53a53871fd05a4228`（163/163 新鲜单测含 20x12 压测与撤回必红反证、`F2-1..F2-4` 0 阻断、0 new Lint、16/16 stability） |
| Fork PR [#7](https://github.com/illumiat/komi-store/pull/7)（Stack `[1/5]`） | `stack/base-1288-update-evidence`（`89dda8249e2babdbe9d894ecee51c8ff03ee2392`）<- `stack/sched-01-gateway-update-tasks` @ `9d2f6437bd4f5996a2883e96dc68da703711381d`（C1 `8d78ce85a` / C2 `b9e6c4aef` / C3 `9d2f6437b`） |
| Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)（Stack `[2/5]`） | `stack/sched-01-gateway-update-tasks`（`9d2f6437b`）<- `stack/sched-02-clients-auth-js-hooks` @ `d1185162aba40a18bc77cba31a991f2ebdb12f81`（C1 `8139c3c83` / C2 `8dbe21816` / C3 `d1185162a`；442/442 新鲜单测、`R1..R8` 通过） |
| Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)（Stack `[3/5]`） | `stack/sched-02-clients-auth-js-hooks`（`d1185162a`）<- `stack/sched-03-browse-details-buffering` @ `12df4823295fa9e6c895786f2640397ee4050663`（C1 `7718863e5` / C2 `bbf859a71` / C3 `12df48232`；869/869 新鲜单测、`S3-1..S3-7` 通过） |
| Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)（Stack `[4/5]`） | `stack/sched-03-browse-details-buffering`（`12df48232`）<- `stack/sched-04-scene-lifecycle-media` @ `fbcd76129d673203e5319cdc350cb92768a2defe`（C1 `6ac9af08b` / C2 `eb32dfd71` / C3 `fbcd76129`；886/886 新鲜单测、`NetworkClientRulesTest` 4/4、`S4-1..S4-5` 通过） |
| Fork PR [#12](https://github.com/illumiat/komi-store/pull/12)（Stack `[5/5]`） | `stack/sched-04-scene-lifecycle-media`（`fbcd76129`）<- `stack/sched-05-download-host-autoupdate` @ `f05423fd7552354b8d160e9492bc01abc746500e`（C1 `8056b9748` / C2 `5479a80a6` / C3 `f05423fd7`；895/895 + 终验 457/457 新鲜单测、0 new Lint、16/16 stability、`S5-1..S5-6` FINAL PASS） |
| Fork PR [#13](https://github.com/illumiat/komi-store/pull/13)（Stack `[6/6]`，完成态 `#1308`） | `stack/sched-05-download-host-autoupdate`（`f05423fd7`）<- `stack/sched-06-details-1308-complete` @ `9c4027c3a28264d8bc2fc46359512105e8581cdd`（C1 `2d7b2211e` / C2 `16d8f3209` / C3 `9c4027c3a`；473/473 新鲜单测、0 new Lint、16/16 stability、`P0-1..P0-5` FINAL PASS） |
| 全量 18 PR 细调组合测试分支 | `fork/testbuild/all-unmerged-prs-20261211` @ `76cea773a4d31588c7c951b45785c64141bbe54f`（合流全 18 PR + 调度内部细调 `8a934c50f` + **Koin DI 循环依赖 P0 根治 `76cea773a` 待反哺 PR `#8`**；24 模块 1,057/1,057 JVM + 43/43 Android Host + Windows 便携包/隔离实启 15s + Android Debug APK 全过） |
| 预览合流分支 | `fork/testbuild/sched-preview` @ `72a7f75438cd43415d9fc173afe8db5bd10570cf`（基于 `89dda8249` 合流 `sched-01..05`，与 `Stack [5/5]` 字节级同树） |
| Stack `[2/5]` 四段新鲜门禁 | `--rerun-tasks --max-workers=2 --no-daemon`（`FROM-CACHE=0`）：Gate 1A 13 模块 JVM/Android 编译 505 executed；Gate 1B 68 suites / **442 tests**（0 failed/error/skipped）；Gate 1C 11 模块 `detekt` + `:core:data:lintAndroidMain` + `:androidApp:lintDebug` 1096 executed；Gate 2 独立 `stabilityCheck` 16/16；非白名单生产文件全 `<= 721` 行、生产 `Authenticator.setDefault` 实际调用 = 0 |
| Stack `[2/5]` 独立复核 | `@carbon-sys-review-2` 二轮独立只读复核：**`R1..R8 全部通过`（0 残余阻断）** |
| 上游 11 PR 整理状态 | `#1223/#1215/#1216/#1218/#1308/#1267/#1287/#1288/#1295/#1309/#1305` 已完成纯元数据规范化（`gh pr edit --title --body-file`），4 处 Git/Base 硬症结单列于 [pr-naming-and-body-plan.md](komi-state/pr-naming-and-body-plan.md) 待用户拍板 |
| 基线含义 | #1288 当前 head（`89dda8249`）；该 PR 本身有 28 commits / 54 files，不是单条 AU 修复（注意 `fork/stack/update-evidence-main` 的 `fee0a2f77` 是旧分叉，严禁误用） |
| 远端安全边界 | 4 个分支与 3 个 PR（`#6`/`#7`/`#8`）均仅托管个人 `fork`（`illumiat/komi-store`）；`origin` / `cellrishi` 零 push 零新 PR |
| 核心新鲜测试 | `:core:data:jvmTest`（329/329）与 `:feature:apps:presentation:jvmTest`（26/26）经 `--rerun-tasks` **100% 新鲜通过**；全仓 10 模块 `jvmTest` 793 tests 全绿；DI 抽离与竞态修复后重跑 7 项核心质量门 + 连续 2 次 `UpdateTasksTest --rerun`（16/16）全部 `exit=0` |
| 核心编译与静态门 | 受影响核心模块 `spotlessCheck` / `compileKotlinJvm` / `compileAndroidMain` / `detekt` 经 `--rerun-tasks` 61/61 **新鲜绿灯**；`:androidApp:compileDebugKotlin`、`:konsist-test:test`（20/20 含 `FileSizeTest`）、`lintDebug` + `lintAndroidMain`（40 任务，PR1 文件 0 警告）、`stabilityCheck`（16/16）全部**新鲜通过** |
| AC8 同负载基准 | 12 包/3 hosts：`serial(1)` 1065ms → `static_chunked(4)` 462ms → `interleaved_window(6)` **438ms**（2.43x），取消立即解绑 `9ms` |
| 系统契约独立复核 | `@carbon-sys-review`（Gemini 4 Carbon High）只读逐项复核 **AC1..AC10 全部通过** |
| 栈基础设施与文档双轨 | 已开启 `rebase.updateRefs`/`rerere.*`；落地 [stack-manifest.json](komi-state/stack-manifest.json)、[stack-management.md](komi-state/stack-management.md)、[stack-sync.ps1](tools/stack-sync.ps1)；脱敏孤儿分支 `komi-state-docs` 已通过独立只读安全扫描（0 泄漏 / 0 二进制 / 0 共同祖先）并托管于 `fork/komi-state-docs` |

## 3. 当前 diff 概览

### 3.1 已跟踪文件

`git diff --stat` 为 `8 files changed, 242 insertions(+), 80 deletions(-)`：

- `AGENTS.md`
- `core/data/.../di/SharedModule.kt`
- `core/data/.../repository/GithubReleaseWindow.kt`
- `core/data/.../repository/InstalledAppsRepositoryImpl.kt`
- `core/data/.../jvmTest/.../UpdateTestSupport.kt`
- `docs/agents/architecture.md`
- `feature/apps/CLAUDE.md`
- `feature/apps/presentation/.../AppsViewModel.kt`

### 3.2 新增文件

- `core/domain/.../scheduling/`：11 个文件，包含 `TaskStage`、`TaskDemand`、`TaskOutcome`、`TaskFailure`、`TaskHandle`、`UpdateTasks`、`UpdateSummary`、`PackageCheckResult`、`UpdateTaskOutcomeEvent`、`UpdateTaskStopEvent`、`NetworkAdmissionOutcome`。
- `core/data/.../scheduling/`：13 个文件，包含 `NetworkEgress`、`NetworkTrafficClass`、`NetworkSource`、`NetworkAttemptContext`、`NetworkGateway`、`NetworkGatewayConfig`、`DefaultNetworkGateway`、`UpdateEgress`、`UpdateWindowFetcher`、`UpdateWindowChecker`、`WindowExecutionGate`、`UpdateTasksImpl`、`GatewayWindowFetcher`。
- `core/data/src/jvmTest/.../scheduling/`：`NetworkGatewayTest.kt`、`UpdateTasksTest.kt`、`GatewayWindowFetcherTest.kt`。
- `core/data/src/jvmTest/.../repository/InstalledAppsCheckAllTest.kt`。
- `docs/agents/scheduling.md`。

另有 `komi-state/scheduling-pr-tracker.md` 在 worktree 外被更新为进行中，不属于该 Git diff。

### 3.3 已实现的行为

- Gateway 在一次 mutex 内检查 global/host/credential-group/trafficClass/source 五个并发桶和 credential-group 请求窗口；部分登记失败回滚；
- release 幂等，请求窗口按时间过期，冷却只查询 `RateLimitRepository`；
- 缺 WorkContext 保守拒绝并记录 `ERROR`；
- backend → GitHub 顺序 fallback 先释放旧 attempt 再重新准入；
- `UpdateTasks` 同包 key Join，同一执行共享 `TaskHandle`；有界 `WindowExecutionGate`；
- 父 `checkAll` 的前台需求可传递到子窗口；用户 Join 可影响未开始阶段的 gate 选择；
- 排队停止在 gate 内原子移除，在途停止取消检查协程，超时只记录内部 `stopWaitTimedOut`；
- Library `checkAll` / Refresh 消费真实 `UpdateSummary`，不再依赖旧 `checkAllMutex` 空返回；
- 新增诊断事件和 `docs/agents/scheduling.md`。

## 4. 审阅结果

### 4.1 Standards review

状态：`review-standards-gk` 已返回报告，未运行构建或测试。

**确定为高优先问题**

1. `InstalledAppsRepositoryImpl.kt` 实际 853 行，`FileSizeTest` 上限 800，且不在 allowlist。`konsist-test` 预计会红。不要通过把它加入 allowlist 解决；应拆分职责或移动协调器构造。
2. `NetworkGatewayTest.kt:243/265` 的 rate-limit/reporter fake 与 `UpdateTestSupport.kt:304`、`UpdateTasksTest.kt:385` 重复，违反共享 fake 每模块一处约定。
3. `InstalledAppsRepositoryImpl.kt:211` 把 `checkForUpdatesResult()` 固定为 `TaskDemand.Foreground`；但 Android `PackageEventReceiver.kt:284/350` 的后台 backstop 也走该路径，背景补检被错误提权。必须让调用上下文决定 demand，或拆出后台入口。
4. `docs/agents/scheduling.md:141` 仍把 `UpdateCheckWorker` 列为未迁移，而它实际已通过 `checkAllForUpdates()` 进入 Gateway；需要更新状态，避免实现文档与代码矛盾。

**判断建议**

- `UpdateTasksImpl.kt` 的 WindowHandle/AllTaskHandle 和 waiter 计数同形，可能值得抽取；
- `AppsViewModel`、Repository 和实现中的 outcome 日志有重复形状；
- `TaskStage.WaitingReadiness` 从不赋值，`Unexpected.detail` 不被读取，单值 `NetworkSource` / `NetworkTrafficClass` 和部分 override 配置可能超前或死代码；
- `UpdateTaskOutcomeEvent.parentOperationId` 恒为 null，checkAll 到 window 的因果链未记录；
- Repository 内构造 coordinator、SharedModule 绑定具体 impl，存在 Divergent Change/职责集中风险。

### 4.2 Spec review

`review-spec-gk` **启动后异常失败，未留下完整报告**。因此：

- 不能声称规格轴通过；
- 不能只凭 standards 报告判断 PR1 符合工单；
- 重新复核时应使用 `review-spec-gk` 既有线程，若运行时不可恢复，经主线程明确后再重建，不能静默新开同类线程。

### 4.3 接手源码复查新发现的 3 处隐患 + 本轮已落盘的 v6 方案决策

源码复查确认的 3 处真实隐患（已写入 v2 工单待返工）：
1. **`BackgroundRequest` 协程上下文丢失**：`UpdateTasksImpl` 在 `applicationScope` 中 `launch` 执行窗口检查，导致 `UpdateCheckWorker` / `PackageEventReceiver` 的 `BackgroundRequest()` 标记丢失，后台请求未触发 `BackgroundRequestMarker`。
2. **`CoroutineStart.LAZY` 与取消竞态**：`startWindow` / `startCheckAll` 在 `registryMutex` 外使用 `CoroutineStart.LAZY`，若在 `start()` 前收到取消，协程体与 `finally` 不运行会导致 `outcome` 永久挂起；且任务结束后未及时取消 `stopConfirmTimeoutMs` 监督协程。
3. **`AppsViewModel` 全失败误刷时间戳与开始前起算冷却**：`total > 0 && completed == 0` 时仍更新了 `lastCheckedTimestamp`，且第 339 行在扫描开始前即记录 `lastAutoCheckTimestamp`（慢网扫描结束时冷却早已过期）。

本轮用户已逐条拍板并落盘至 [机械指令契约](komi-state/scheduling-mechanical-contracts.md) 及决策 D32–D41 的关键结论（取代原第 10 节未决问题 1–4）：
- 采用三道窄门指令集 + 单入口顺序 `pump`（取代 250ms 固定轮询）+ 单向路单 `hopIndex`；
- 顶层拆分 `ControlPool(AuthControl)` 与 `DataPool` 并定义 `AuthFreezeLease`，`EgressCooldownSource` 只读汇总 `RateLimitRepository` 与 `BackendRateLimitTracker`，`credentialGroup` 带 `anon/auth#<gen>` 代次，未登录直连 `api.github.com` 仅保应用库扫描、其余返 `AuthRequired`；
- 单通道采用零加权三态闸门 `Normal → Cautious(target=1) → 封禁池(probeFailures, lastTriedAtMs)`，真实流量单飞旁路捎带探活，真业务连胜 2 次清零，**应用重启必定全清空**；
- 内部统一含休眠推进的 `MonotonicClock`（Android `elapsedRealtime`，Desktop `nanoTime` + 睡眠唤醒墙钟正跳变补偿），429 冷却优先 `Retry-After` / 同响应 HTTP `Date` 校准并始终过 `[60s, 15m/65m]` 硬钳制；
- `checkAll` 采用跨 `sourceHost` 有界活跃窗口（`inFlightCap = 6~8`）+ 扫描彻底结束 `Terminal` 后才起算手动 `3~5s` / 自动 `3m` 冷却 + 取消时对共享单包 `detachWait` 立即解绑 + 新包差集补齐 + WorkManager 仅 0 成功全军覆没才 `Result.retry()`；
- 公开幂等取消命令，同 key 僵尸经 L1(2s)/L2(6s) 复查后返 `ResourceStuck` 严守硬上限（做法 A），配齐租约绑协程与 2s 慢心跳等自愈保险丝，且**一切兜底触发必先上报正式版可见 `WARN`/`ERROR` 结构化诊断事件**；
- 同步落盘四大平台（Android/Windows/Linux/macOS）底层适配规则与自定义下载路径（[#881](https://github.com/komi-store/komi-store/issues/881)）预留安全红线。

## 5. 完成度判定

| 条目 | 状态 |
|---|---|
| 核心接口和实现 diff（v2 机械契约全部 4 大目标） | **完成并复核通过**（17 修改 + 54 新增，全在白名单内，零冻结项触碰） |
| 真实 Library 消费者接线（极小改动避让 #1226） | **完成并编译测试通过**（全失败不刷 `lastCheckedTimestamp`，冷却始于 `Terminal`） |
| Gateway 分池/冻结/双源冷却/代次/429 校准/三态闸门 | **完成并新鲜绿灯**（`NetworkGatewayTest` + `MonotonicClockAndCooldownTest` + `ChannelGateTest`） |
| UpdateTasks 单入口 `pump`/路单/Join/提权/取消/L1-L2 僵尸/4 保险丝 | **完成并新鲜绿灯**（`UpdateTasksTest` + `GatewayWindowFetcherTest` + `InstalledAppsCheckAllTest`） |
| 修复全部 5 项 v1 缺陷 + 调度层质询 Q1..Q7 | **全部修复并复核通过**（`InstalledAppsRepositoryImpl.kt` 压至 556 行、`BackgroundRequest` 透传、共享 fake 去重、`LAZY` 竞态根除、`UpdateCheckWorker` 0 成功全断网才重试） |
| 设计文档目的补齐与锚点门禁 | **完成并通过**（11 份 `komi-state` + 工作树 `docs/agents/scheduling.md`；186 份 Komi 文档 289 条本地链接 0 断链，27/27 受保护 `#anchor` 无损） |
| 新鲜编译/测试/Spotless/detekt/konsist/lint/stability | **全绿通过**（详见 `quality-gates-report.md` 与 `phase-c-final-verify.md`） |
| 系统契约独立只读复核 | **通过**（`@carbon-sys-review` AC1..AC10 全票通过） |
| 同负载性能前后对照读数 | **已产出**（`serial 1065ms` vs `static_chunked 462ms` vs `interleaved_window 438ms`，`cancel=9ms`） |
| commit/push/PR | **已分层提交并推送 `fork/feat/sched-gk-update-tasks`（`9d2f6437b`，3 commits）**；`origin` 零写操作，未开上游 PR |

结论：**SCHED-GK-PR1@v2.1 本地实现、DI 热点抽离（`SchedulingModule.kt`）、完成顺序竞态修复、全套新鲜质量门、独立系统契约验收、3 层原子 Commit 与 `fork/feat/sched-gk-update-tasks` 推送及栈管理工具链均已落地；上游 PR 创建及 `SCHED-G PR2` / `SCHED-B0/B` 另行推进。**

## 6. 下一步建议顺序

### P0：先修确定问题，不跑“掩盖式”测试

1. 拆分 `InstalledAppsRepositoryImpl`，使其回到 800 行以下，不通过 allowlist 规避 FileSizeTest。
2. 修正 `checkForUpdatesResult` 的固定 Foreground，区分 Library/用户入口与 `PackageEventReceiver` 后台补检；保持 `BackgroundRequest` 语义。
3. 合并重复 fake，使用 `UpdateTestSupport` 的共享 fake 或提取单一测试 fixture。
4. 更新 `docs/agents/scheduling.md` 的迁移状态，明确 `UpdateCheckWorker` 已经接入 check-all，但仍不表示 PR2 完成。

### P1：补规格与接口决策

5. 明确 `UpdateTasks` 是否需要公开的停止命令；若需要，补最小接口和测试，不把内部 `requestStop` 当成对外契约。
6. 对 `updateConfig` 增加并发一致性处理或明确它只由单一初始化线程调用，并用测试锁定。
7. 修正 `parentOperationId` 关联，给 checkAll → window 的事件链补可追踪父子关系。
8. 清理或无消费者抽象，再重新审定死代码和配置字段。

### P2：重新验收

9. 使用现有 `review-spec-gk` 或经确认的重建线程，重新做规格审查；必须逐项对应工单验收条目。
10. 由支援线程在稳定快照上运行：
    - `:core:data:jvmTest :feature:apps:presentation:jvmTest --rerun-tasks`
    - 编译、Spotless、detekt、konsist、lint、stability
    - 需要时再跑 Android host 测试
11. 记录实际命令、退出码、报告路径和是否 `FROM-CACHE`，不把缓存命中写成新鲜执行。
12. 完成同负载行为/并行读数后，再由主线程决定 commit、PR 和推送。

## 7. 线程继承

当前根线程由 DeepSeek Flash 接手；此前对话中的 Kimi 输出只能作为证据文本，不是当前模型状态。所有子线程均为 inactive。可复用线程：

| 线程 | 模型 / 强度 | 用途 |
|---|---|---|
| `flash-code-max` | DeepSeek Flash / max | PR1 返工、测试代码、获准配置和文档 |
| `flash-support-max` | DeepSeek Flash / max | 基线、测试运行、环境、证据采集 |
| `system-planner-max` | Kimi K3.1 Pro / high | 规格/系统契约复核 |
| `review-standards-gk` | one-off standards reviewer | 已给出规范报告，可复用或只作为证据 |
| `review-spec-gk` | one-off spec reviewer | 上次异常失败，未给完整报告，需恢复或经确认重建 |

旧线程 `flash-support`、`flash-support-r2`、`flash-code`、`system-planner` 已退役，不再派单，避免不同沙箱/旧上下文。  
不要自行新建同类线程；如需新 reviewer 或模型变更，先向主线程说明原因。

## 8. 工作区安全边界

- 只修改 `komi-sched-gk-update-tasks` 授权文件。
- 不触碰 `komi-main-pr` 的命名文档改动。
- 不触碰 `komi-au-fix-1288` 的干净已提交树。
- 不触碰 #1308 的 Details 文件。
- 不修改 `UpdateStore`、`UpdateGateway`、Room schema、AutoUpdateWorker、WorkManager、安装 serializer、Coil、下载器。
- 不把 PR2 的镜像健康、single/smart、networkGeneration 混进 PR1。
- 不 commit/push/开 PR，除非用户明确确认。
- 不把 `komi-state` 文档上传到远端，除非用户明确要求。

## 9. 防重复调查清单

已经完成，不要重复从零做：

- #1288 远端 head 和基线核对；
- Library、MainViewModel、UpdateCheckWorker、PackageEventReceiver 的调用链调查；
- `UpdateStore`/`UpdateGateway`/CAS/pending install 现有语义核对；
- 第一轮 PR1 实现和测试代码编写；
- 规范轴审阅；
- 基线 JVM 测试缓存检查；
- 工作区与 PR 拓扑快照。

下一步是**返工和验收**，不是重新做设计提案。

## 10. 当前未决问题

1. `UpdateTasks` 是否需要公开停止命令，还是只由 owner/detach 触发。
2. `NetworkGateway.updateConfig` 的并发边界。
3. `checkAll` 子窗口的 demand 传递需要哪种确定性测试。
4. 是否把 `WaitingReadiness`、单值 NetworkSource/TrafficClass 和未使用配置字段删除或留到后续。
5. PR1 的提交和 PR 创建时机；用户尚未确认推送。
6. PR2 的镜像健康/`networkGeneration` 何时开始。
7. `SCHED-BUG-CACHE-CLEAR`、`SCHED-BUG-DL-CAP-RACE` 仍待独立复现，不与 PR1 混合。

## 11. 关键证据路径

- 当前实现 worktree：`<worktrees-root>/komi-sched-gk-update-tasks`（5 层调度栈）与 `<worktrees-root>/komi-fix-dl-cap-race`（`Flat-2`）、`<worktrees-root>/komi-fix-sched-cache-clear`（`Flat-1`）
- 当前实现测试源码：`core/data/src/jvmTest/kotlin/zed/rainxch/core/data/scheduling/`
- 真实消费者测试：`core/data/src/jvmTest/kotlin/zed/rainxch/core/data/repository/InstalledAppsCheckAllTest.kt`
- 实现文档：`docs/agents/scheduling.md`
- 工单：[scheduling-gk-pr1-work-order.md](komi-state/scheduling-gk-pr1-work-order.md)
- 台账：[scheduling-pr-tracker.md](komi-state/scheduling-pr-tracker.md)
- 基线重放缓存报告：`core/data/build/test-results/jvmTest/`、`feature/apps/presentation/build/test-results/jvmTest/`
- 栈锚点清单：[stack-manifest.json](komi-state/stack-manifest.json)
- 叠栈管理规程：[stack-management.md](komi-state/stack-management.md)
- 栈同步脚本：[stack-sync.ps1](tools/stack-sync.ps1)
- Phase 3C 最终新鲜全量门禁报告：`<agent-scratch>/phase3c-final-gate.md`
- Phase 3C 独立只读二轮复核报告（R1..R8）：`<agent-scratch>/phase3c-rereview.md`
- 质量门采证报告：`<agent-scratch>/quality-gates-report.md`
- 链接/锚点终验与核心模块新鲜检查报告：`<agent-scratch>/phase-c-final-verify.md`
- 文档设计目的审计基线：`<agent-scratch>/docs-purpose-audit.md`
- 锁定调度工单：`<agent-scratch>/WORK-ORDER.md` 与 `<agent-scratch>/WORK-ORDER-STACK.md`
- 旧 AutoUpdate 修复树：`<worktrees-root>/komi-au-fix-1288`，HEAD `89dda8249`

## 12. 继承完成标准

新接手人只有满足以下条件，才可以继续向用户报告“PR1 已通过”：

- 实际 diff 与工单范围一致，未越界；
- 规范轴问题已修复或明确接受，FileSizeTest 通过；
- 规格轴有完整逐项报告；
- 新鲜编译、相关 JVM/Android host 测试、Spotless、detekt、konsist、lint、stability 有实际证据；
- 真实 Library 行为满足 Join、取消、停止、结果摘要和受控并行；
- 未把 `FROM-CACHE`、日志或设计文档当作验收；
- 用户明确确认 commit/PR 前，没有远端写操作。

**当前全套 3 批收官（工作区无损迁至 `<workspace-root>` + 上游 `#1287` README 还原 `01ee528a7` + 平铺单 `Flat-1` Fork PR [#6](https://github.com/illumiat/komi-store/pull/6) @ `4d1e02f81` & `Flat-2` Fork PR [#11](https://github.com/illumiat/komi-store/pull/11) @ `8fa54d9fa` + 5 层完整调度栈 Fork PR [#7](https://github.com/illumiat/komi-store/pull/7) @ `9d2f6437b` / [#8](https://github.com/illumiat/komi-store/pull/8) @ `d1185162a` / [#9](https://github.com/illumiat/komi-store/pull/9) @ `12df48232` / [#10](https://github.com/illumiat/komi-store/pull/10) @ `fbcd76129` / [#12](https://github.com/illumiat/komi-store/pull/12) @ `f05423fd7` + 预览分支 `fork/testbuild/sched-preview` @ `72a7f7543`）全部实现、四段 100% 新鲜质量门（`FROM-CACHE=0`、0 新增 Lint issue、16/16 stability）、独立系统契约复核（0 阻断通过）与上游 11 PR 元数据规范化均已圆满收官；脱敏孤儿分支 `fork/komi-state-docs` 同步经全量安全终扫放行；后续仅余用户择机推进上游 PR 审合及 3 处上游 Git/Base 变基（`#1305`、`#1295`、`#1216`）。**
