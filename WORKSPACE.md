# Komi Store 工作区总览

状态：工作区事实快照，不是设计规范、PR 交付声明或验收结论。  
快照采样：2026-12-11 22:05（Asia/Shanghai）。  
用途：让新会话或新接手人快速理解这台机器上的 Komi Store 工作区、当前分支、关键 worktree、PR 拓扑和安全边界。任务级恢复请读 [TASK-HANDOFF.md](TASK-HANDOFF.md)，叠栈与公开 fork 托管规程请读 [stack-management.md](komi-state/stack-management.md)。

## 0. 事实优先级

发生冲突时按以下顺序核对，不能只信聊天摘要：

1. 当前 Git worktree、`git status`、实际 diff、远端 SHA 和实际测试报告；
2. [调度 PR 台账](komi-state/scheduling-pr-tracker.md)；
3. [当前 PR1 工单](komi-state/scheduling-gk-pr1-work-order.md) 和 [任务继承文档](TASK-HANDOFF.md)；
4. [原有调度工作交接](komi-state/scheduling-handoff.md) 与设计索引；
5. 历史聊天、旧 review 和历史 worktree 中的文件。

`komi-state` 不是 Git 仓库，部署前不得把其中的本地文档当成已上传文档。  
根目录 `<workspace-root>`（已从 `<workspace-root>` 无损迁移并全量双向修复全部 Git worktree）不是当前项目的唯一仓库；真正的 Git 工作树由 `komi-store` 共享 Git 目录管理。

## 1. 顶层目录

| 路径 | 作用 | 当前注意 |
|---|---|---|
| `<workspace-root>` | 工作区根目录，含 worktree、工具、备份、截图和 `komi-state` | 大量历史资料和未跟踪文件，禁止整目录清理 |
| `<workspace-root>/komi-store` | 共享 Git 主工作树，分支 `testbuild/all-prs-20261025`，HEAD `8b8745cf3` | 有未跟踪 `.ignore`、`graft/`；不是当前调度实现树 |
| `<workspace-root>/komi-state` | 调度设计、工单、决策、验证、栈清单和交接文档 | 非 Git；已按严格白名单重建并托管于个人 `fork/komi-state-docs`（195 文件脱敏孤儿分支，0 共同祖先，经独立全量安全终扫 0 泄漏） |
| `<workspace-root>/worktrees` | 111 个已注册 worktree（含主树共 111 条） | 历史 worktree 极多，按路径和任务核对，不能凭目录名猜状态 |
| `<workspace-root>/.robolectric-deps` | Robolectric 运行时依赖缓存 | 约 231 MB 的 `android-all` jar 已校验；不是项目源码 |
| `<workspace-root>/tools`、`backend-src`、`komi-src` 等 | 辅助源码/工具/历史资料 | 与当前 PR worktree 分开，不混入提交 |

## 2. Worktree 拓扑

当前注册 worktree 总数：**111**（已全部修复指向 `<workspace-root>`，`0` 条旧路径，`0` 条 `prunable`）。其中按路径前缀统计的部分为：

| 前缀 | 数量 | 典型用途 |
|---|---:|---|
| `komi-sched` | 1 | 当前 5 层完整调度栈实现（`stack/sched-01..05`） |
| `komi-au` | 2 | AutoUpdate 验证和修复 |
| `komi-main` | 3 | 主栈、主基线、测量基线 |
| `komi-diag` | 4 | 诊断栈、诊断 UI 和会话 |
| `komi-db` | 4 | DB 分支和兼容性工作（含 `komi-db-pr` `#1287` revert `01ee528a7`） |
| `komi-perf` | 10 | 性能、Coil、图标、搜索等专项 |
| `komi-fix` | 22 | 历史修复 PR + `Flat-1`（`komi-fix-sched-cache-clear`）+ `Flat-2`（`komi-fix-dl-cap-race`） |
| `komi-verify` | 7 | 历史验收快照 |
| `komi-wt` | 17 | 详情页、更新、版本等专项 |

剩余 worktree 包括 `combined-test-*`、`build-latest-all`、PR 审阅树和 detached 快照。它们可能有未提交内容或测试产物，**不能当成干净基线，也不能批量删除**。

### 2.1 当前关键 worktree

| 路径 | 分支 / HEAD | 状态 | 用途 |
|---|---|---|---|
| `worktrees\komi-sched-gk-update-tasks` | `stack/sched-06-details-1308-complete` / `9c4027c3a`（完整 6 层叠栈 `sched-01 (9d2f6437b) -> sched-02 (d1185162a) -> sched-03 (12df48232) -> sched-04 (fbcd76129) -> sched-05 (f05423fd7) -> sched-06 (9c4027c3a)`） | **干净**；全部 6 层共 18 个正交原子 Commit 均已推送 `fork` 并分别开立互链 Fork PR [#7](https://github.com/illumiat/komi-store/pull/7) / [#8](https://github.com/illumiat/komi-store/pull/8) / [#9](https://github.com/illumiat/komi-store/pull/9) / [#10](https://github.com/illumiat/komi-store/pull/10) / [#12](https://github.com/illumiat/komi-store/pull/12) / [#13](https://github.com/illumiat/komi-store/pull/13)（未推 `origin`，未开上游 PR） | 调度栈全 6 层（含 `#1308` 正式完成态）实现与验收树 |
| `worktrees\combined-test-20261211` | `testbuild/all-unmerged-prs-20261211` / `76cea773a` | **干净**；全量 18 个未合并 PR（含 `#1308` 完成态 PR `#13`）合流 + 调度内部细调 + Koin DI 循环依赖根治，已推 `fork/testbuild/all-unmerged-prs-20261211` | 全量组合构建、调度内部细调与 Windows/Android 双端测试包树 |
| `worktrees\komi-fix-sched-cache-clear` | `fix/sched-cache-clear-preserve-downloads` / `4d1e02f81` | **干净**；基于 `origin/main`（`19eb74474`）1 个独立 Commit，已开 Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)（0 文件冲突） | `Flat-1`（`SCHED-BUG-CACHE-CLEAR`）：清理缓存保留已完成安装包与在途 `.part`/`.meta` |
| `worktrees\komi-fix-dl-cap-race` | `fix/sched-bug-dl-cap-race` / `8fa54d9fa` | **干净**；基于 `origin/main`（`19eb74474`）1 个独立 Commit，已开 Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)（与 `Stack [1..4]` 0 文件重叠） | `Flat-2`（`SCHED-BUG-DL-CAP-RACE`）：原子 `Semaphore(3)` 并发槽位门控、`LAZY` 先登记与 `onlyId` 隔离 |
| `worktrees\komi-db-pr` | `db/pr` / `01ee528a7` | **干净**；已按授权严格 Fast-Forward 推至 `origin/stack/update-evidence-db`（`#1287` `README_IN_PR_FILES=0`） | 上游 `#1287` DB27 栈根分支 |
| `worktrees\komi-au-fix-1288` | `fix/sched-bug-au-unvalidated` / `89dda8249` | 干净 | AutoUpdate digest 修复的干净验证树 |
| `worktrees\komi-main-pr` | `pr/main-update` / `3a39e2e8d` | `AGENTS.md`、`docs/code-style.md` 修改，`NAMING.md` 未跟踪 | 旧主栈和命名契约，不要丢弃或混入调度提交 |
| `worktrees\komi-diag-main` | `stack/update-evidence-main` / `fc76ecb6a` | 干净，但相对远端 ahead 39 / behind 22 | 本地旧栈，**不是 #1288 当前 head** |
| `worktrees\komi-au-verify` | detached / `3a39e2e8d` | 有复现测试夹具和测试配置 | AutoUpdate 历史复现树，不用于新 PR |
| `<workspace-root>/komi-store` | `testbuild/all-prs-20261025` / `8b8745cf3` | ahead 54 / behind 2，未跟踪 `.ignore`、`graft/` | 共享 Git 主树，不当作当前实现树 |

### 2.2 不要误用的旧引用

- 本地 `stack/update-evidence-main` 分支仍停在 `fc76ecb6a`，比 #1288 远端 head 旧；开工必须按远端 SHA `89dda8249` 建树或重新 fetch。
- `#1288` 不是“单条 AutoUpdate 修复”。相对其 base 它是 28 commits、54 个变更文件的整条更新栈；最后一条提交才是 digest 修复。
- `#1295` 的 head 是 `stack/update-evidence-ui` / `89ea79003`，不是本地 `pr/main-update`，不能按本地分支名推断 PR head。
- `#1308` 是 Details 页面级草稿，不是调度实现证据，也不是当前 PR1 的一部分。

## 3. 远端 PR 拓扑

以下状态来自 2026-12-10 只读 `gh` 查询：

| PR | 当前 head | base | 状态 |
|---|---|---|---|
| [#1287](https://github.com/komi-store/komi-store/pull/1287) | `stack/update-evidence-db` / `01ee528a7` | `main` | OPEN，已追加纯净单 commit revert 清除 README 横幅（`README_IN_PR_FILES=0`） |
| [#1288](https://github.com/komi-store/komi-store/pull/1288) | `stack/update-evidence-main` / `89dda8249` | `stack/update-evidence-db` | OPEN，非草稿，MERGEABLE / CLEAN，7 项 checks 全部 SUCCESS |
| [#1295](https://github.com/komi-store/komi-store/pull/1295) | `stack/update-evidence-ui` / `89ea79003` | `stack/update-evidence-main` | OPEN，非草稿，merge 状态 UNKNOWN，已有 checks SUCCESS |
| [#1218](https://github.com/komi-store/komi-store/pull/1218) | `feat/detail-deferred-sections` / `8d0a3551c` | `main` | OPEN，非草稿，MERGEABLE / BLOCKED，checks 全部 SUCCESS |
| [#1308](https://github.com/komi-store/komi-store/pull/1308) | `perf/detail-header-first` / `f55821de6` | `feat/detail-deferred-sections` | OPEN，**DRAFT**，MERGEABLE / CLEAN，checks 全部 SUCCESS |
| [#1305](https://github.com/komi-store/komi-store/pull/1305) | `feat/diagnostics-management` | `stack/update-evidence-db` | OPEN，四级诊断历史管理器（对应 `SCHED-OBS`） |
| [#1309](https://github.com/komi-store/komi-store/pull/1309) | `review/detail-refresh-sync` | `stack/update-evidence-ui` | OPEN，Details 刷新同步（关联 `SCHED-REFRESH-FRESHNESS`） |
| [#1284](https://github.com/komi-store/komi-store/pull/1284) | `fix/forgejo-host-token-downloads` | `main` | OPEN，Forgejo/Gitea 下载附带站点 PAT（关联 `SCHED-B`） |
| [#1216](https://github.com/komi-store/komi-store/pull/1216) | `fix/device-flow-polling-stacked` | `stack/auth-error-mapping` | OPEN，Device Flow 登录轮询节流与 429 冷却（关联 `ControlPool(Auth)`） |
| [#1226](https://github.com/komi-store/komi-store/pull/1226) | `feat/library-rows` | `stack/update-evidence-ui` | OPEN，Library 行增强（改 `AppsViewModel` 时需避让大面积冲突） |
| [#1311](https://github.com/komi-store/komi-store/pull/1311) | `fix/installed-icon-size` | `main` | OPEN，已装应用图标按显示尺寸光栅化（关联 `SCHED-U1`） |

关联开放需求：[#881](https://github.com/komi-store/komi-store/issues/881) `feature: Download Path Customization`（已在机械契约预留目录三分离与 `targetDirSnapshot` 边界；同时已定位 `CacheRepositoryImpl` 调 `FileLocationsProvider.clearCacheFiles()` 整目录删除下载文件夹为 `SCHED-BUG-CACHE-CLEAR` 根因）。  
本地相关未开 PR 探索树：`komi-store-pr1`（`fix/download-slot-gate`）、`komi-store-pr2`（`pr-2-download-fgs`）、`komi-perf-icon`、`komi-perf-coil`、`komi-perf-throttle`，对应模块开工前先核对参考。

上游既有 11 个开放 PR（`#1223/#1215/#1216/#1218/#1308/#1267/#1287/#1288/#1295/#1309/#1305`）已完成规范化标题与正文（纯 `gh pr edit --title --body-file`），且 `#1287` 已按用户批准追加纯净还原提交 `01ee528a7fa78399395a3f74814887fbfca8976f`（严格 Fast-Forward 推至 `origin/stack/update-evidence-db`，`README.md` 与 `main` 0 差异，`README_IN_PR_FILES=0`），详见 [pr-naming-and-body-plan.md](komi-state/pr-naming-and-body-plan.md)。

个人 `fork`（`illumiat/komi-store`）已推送全套 9 个代码/基底/预览分支并创建 7 个互链规范化 PR（除上述 `#1287` 窄授权 Fast-Forward 外，其余全部零写 `origin`/`cellrishi`，未开任何上游新 PR）：

- **Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)**（`Flat-1`）：`main` <- `fix/sched-cache-clear-preserve-downloads`（`4d1e02f81dd959555247404e84b8fa11ac7fd319`）
- **Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)**（`Flat-2`）：`main` <- `fix/sched-bug-dl-cap-race`（`8fa54d9fa8de2e9e79255bb53a53871fd05a4228`）
- **Fork PR [#7](https://github.com/illumiat/komi-store/pull/7)**（`Stack [1/5]`）：`stack/base-1288-update-evidence`（`89dda8249e2babdbe9d894ecee51c8ff03ee2392`）<- `stack/sched-01-gateway-update-tasks`（`9d2f6437bd4f5996a2883e96dc68da703711381d`）
- **Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)**（`Stack [2/5]`）：`stack/sched-01-gateway-update-tasks`（`9d2f6437bd4f5996a2883e96dc68da703711381d`）<- `stack/sched-02-clients-auth-js-hooks`（`d1185162aba40a18bc77cba31a991f2ebdb12f81`）
- **Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)**（`Stack [3/5]`）：`stack/sched-02-clients-auth-js-hooks`（`d1185162aba40a18bc77cba31a991f2ebdb12f81`）<- `stack/sched-03-browse-details-buffering`（`12df4823295fa9e6c895786f2640397ee4050663`）
- **Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)**（`Stack [4/5]`）：`stack/sched-03-browse-details-buffering`（`12df4823295fa9e6c895786f2640397ee4050663`）<- `stack/sched-04-scene-lifecycle-media`（`fbcd76129d673203e5319cdc350cb92768a2defe`）
- **Fork PR [#12](https://github.com/illumiat/komi-store/pull/12)**（`Stack [5/5]`）：`stack/sched-04-scene-lifecycle-media`（`fbcd76129d673203e5319cdc350cb92768a2defe`）<- `stack/sched-05-download-host-autoupdate`（`f05423fd7552354b8d160e9492bc01abc746500e`）
- **Fork PR [#13](https://github.com/illumiat/komi-store/pull/13)**（`Stack [6/6]`，完成态 `#1308` + `#1218`）：`stack/sched-05-download-host-autoupdate`（`f05423fd7552354b8d160e9492bc01abc746500e`）<- `stack/sched-06-details-1308-complete`（`9c4027c3a28264d8bc2fc46359512105e8581cdd`）
- **一次性合流预览分支**：`fork/testbuild/sched-preview`（`72a7f75438cd43415d9fc173afe8db5bd10570cf`）与 **全量 18 PR 细调组合测试分支**：`fork/testbuild/all-unmerged-prs-20261211`（`76cea773a4d31588c7c951b45785c64141bbe54f`，含 Windows 便携包与 Android Debug APK 实测实证）

## 4. 当前调度栈（Batch 1 + Batch 2 + Batch 3 收官）worktree 的事实

路径：`<worktrees-root>/komi-sched-gk-update-tasks`  
当前检出分支：`stack/sched-05-download-host-autoupdate`（跟踪 `fork/stack/sched-05-download-host-autoupdate`），完整 5 层叠栈 `sched-01 (9d2f6437b) -> sched-02 (d1185162a) -> sched-03 (12df48232) -> sched-04 (fbcd76129) -> sched-05 (f05423fd7)`  
HEAD：`f05423fd7552354b8d160e9492bc01abc746500e`  
总基线：`89dda8249e2babdbe9d894ecee51c8ff03ee2392`（#1288 当前 head，镜像于 `fork/stack/base-1288-update-evidence`；注意 `fork/stack/update-evidence-main` 的 `fee0a2f77` 是旧分叉，严禁误用）  
状态：**100% 干净（Stack `[1/5]`..`[5/5]` 共 15 个正交原子 Commit 均已推送 `fork` 并分别开立互链 Fork PR [#7](https://github.com/illumiat/komi-store/pull/7) / [#8](https://github.com/illumiat/komi-store/pull/8) / [#9](https://github.com/illumiat/komi-store/pull/9) / [#10](https://github.com/illumiat/komi-store/pull/10) / [#12](https://github.com/illumiat/komi-store/pull/12)，未推 `origin`，未开上游 PR）**。

另两棵独立平铺工作树：
- `<worktrees-root>/komi-fix-sched-cache-clear`，分支 `fix/sched-cache-clear-preserve-downloads`，HEAD `4d1e02f81dd959555247404e84b8fa11ac7fd319`（基于 `origin/main` `19eb74474`），状态 **100% 干净**，对应 Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)。
- `<worktrees-root>/komi-fix-dl-cap-race`，分支 `fix/sched-bug-dl-cap-race`，HEAD `8fa54d9fa8de2e9e79255bb53a53871fd05a4228`（基于 `origin/main` `19eb74474`），状态 **100% 干净**，对应 Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)。

### 4.1 正交原子提交分层

**Stack `[1/5]`（`89dda8249..9d2f6437b`，Fork PR [#7](https://github.com/illumiat/komi-store/pull/7)）**：

1. `8d78ce85a6944e0f498edb5d2271202c068f54a4` — `feat(scheduling): add narrow-gate network gateway, channel gate and update tasks core`（59 files；含 `SchedulingModule.kt` gateway 扩展及 `UpdateTasksImpl.kt` 三处 happens-before 竞态修复）
2. `b9e6c4aef2479c33b00fedef100952ac776bf139` — `refactor(apps): split InstalledAppsRepositoryImpl and route updates through UpdateTasks`（6 files；`InstalledAppsRepositoryImpl.kt` 压至 556 行并补全 `SchedulingModule.registerScheduling()`）
3. `9d2f6437bd4f5996a2883e96dc68da703711381d` — `feat(apps): wire scheduling module, Library cooldown policy, background checks and docs`（12 files；`SharedModule.kt` 相对基线仅 `+1 / -17` 行单行委托 `registerScheduling()`，`AppsViewModel.kt` 保持极小改动面避让 `#1226`）

**Stack `[2/5]`（`9d2f6437b..d1185162a`，Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)）**：

1. `8139c3c83450330739afa09c595fc0ec2584b5b3` — `feat(scheduling): add pooled elastic ledger, fair backfill, bounded queue and JS dynamic source hooks`（33 files；含分池弹性预算、`@Volatile` 无锁快照与上游冷却合并、生产 `smartOverflowEnabled = true`、有界队列高水位丢弃、`DynamicSourceSessionRunner` 宿主 `stepTimeoutMs`）
2. `8dbe218161bb7f015d10477f1371c111d0e5876e` — `refactor(network): unify client adapters, isolate SOCKS5 auth and parallelize markdown image probes`（22 files；清零生产 `Authenticator.setDefault` 改为逐客户端 `Socks5AuthSocketFactory` 含 IPv4/IPv6 `ATYP_IPV6` 与全 `Throwable` 关 Socket、4 处 OkHttp 407 防死循环守卫、`HostTokenRepositoryImpl` `LAZY` 代次锁防竞态、并行 Markdown 图像探测与单飞 `MirrorPickerViewModel`）
3. `d1185162aba40a18bc77cba31a991f2ebdb12f81` — `feat(auth,tweaks): wire auth freeze fence, proxy soft-reset hooks and deterministic scheduling tests`（26 files；`AuthFreezeController` / `AuthFreezeCoordinator`、代理软重置钩子与 A..G 确定性单测）

**Stack `[3/5]`（`d1185162a..12df48232`，Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)）**：

1. `7718863e52523de4beacdf949a44c45274fc9347` — `feat(scheduling): route browse, details and auxiliary repositories through NetworkGateway pools`（15 仓库经 `GatewayNetworkRunner` 接入四池账本、准确 6 信号、`Home` `forceRefresh`、零吞 `CancellationException`）
2. `bbf859a71ddc76760d36b877047b989135839e7b` — `feat(ui): enforce Replace cancel vs Join single-flight and surface AuthRequired/Cooldown notices`（`Replace` 真 `cancel()`、`Join` 单飞、登录恢复与自然到期自动清横幅、14 locale 本地化）
3. `12df4823295fa9e6c895786f2640397ee4050663` — `feat(apps,ui): add UI arrival buffering, offload AppsViewModel derivation and add deterministic tests`（同步锁 `UiLoadBufferController` + `CoalescedProgressFlow` + `AppsListDeriver` `mapLatest` 后台派生与 52 条确定性测试；四段新鲜门禁 869/869 tests + `S3-1..S3-7` 通过）

**Stack `[4/5]`（`12df48232..fbcd76129`，Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)）**：

1. `6ac9af08be99b3bfb0d4fbd490d5e944c9826c8d` — `feat(scheduling): add SceneRegistry lifecycle tickets, dual-pane teardown and background tab dirty deferral`（`SceneRegistry` 四态票据、`AdaptiveDetailPane` 精准断流与 `packageName` 双修、保活 Tab `dirty` 禁偷跑与中断初始搜索恢复）
2. `eb32dfd71aee42682a137052221ab405ba293bce` — `feat(media,ui): separate dialog probe vs write cancellation, offload Android icon decoding LRU and route Coil via MediaProbePool`（探测读关即断流 vs `WriteSubmissionRunner` 15s/0重试/保草稿、`AppIconLruCache` 128/16MB 后台缩略解码、Coil `MediaProbePool` 尾流/视口释槽与 3 路解码限流）
3. `fbcd76129d673203e5319cdc350cb92768a2defe` — `test(konsist,scheduling): lock NetworkClientRulesTest boundary and add Stack 4 deterministic tests`（`NetworkClientRulesTest` 词法去注释与跨行链式封口 + 31 条确定性测试；四段新鲜门禁 886/886 tests + `S4-1..S4-5` 通过）

**Stack `[5/5]`（`fbcd76129..f05423fd7`，Fork PR [#12](https://github.com/illumiat/komi-store/pull/12)）**：

1. `8056b974857b56bcfe21f63b129ddb6a86667464` — `feat(download): unify download host, BulkTransfer gateway with 302 CDN isolation, stall watchdog and zombie file lock`（拔除 `DetailsViewModel` 直连 `Downloader` 改走 `appScope` 托管宿主、双端 `BulkTransfer` 网关与 302/307 CDN 换桶隔离/跨 host 去 Auth/流关立还租约、三档停滞看门狗 `10s/1.5s/0s`、僵尸 L1/L2 文件锁、桌面 `<=500ms` 刷盘钩子、`DefaultAssetSourceRefetcher` 接入网关）
2. `5479a80a63094edf4fdc387ffeae9d40d22e16e8` — `feat(storage): add DownloadTargetResolver snapshots, 4-platform space preflight and Windows lock rename backoff`（`#881` `targetDirSnapshot` 受理锁定与不可写 `FailFast` 不偷回默认盘、四平台剩余差额空间预检、Windows `100/300/800ms` 占锁改名退避保 `.part`、双端非下载缓存目录隔离）
3. `f05423fd7552354b8d160e9492bc01abc746500e` — `feat(autoupdate): wire AutoUpdateWorker into gateway with foreground yield and add deterministic Stack 5 tests`（`DefaultNetworkGateway.kt` 780 行 `+2L` 暴露无锁前台活跃判断、`AutoUpdateWorker` 接入 `SpareCapacityOnly` 网关与不腰斩当前 asset 的下一 asset 前让路 + `#1288` digest 失败删坏文件加固 + 7 组 25 条确定性离线单测；四段新鲜门禁 895/895 + 终验 457/457 0 新增 Lint issue + `S5-1..S5-6` 通过）

### 4.2 栈管理基础设施与文档状态

- 共享仓库已开启 `rebase.updateRefs=true`、`rerere.enabled=true`、`rerere.autoupdate=true`（不改动 `user.name`/`user.email`/换行配置）。
- 机器可读栈锚点清单：[stack-manifest.json](komi-state/stack-manifest.json)；叠栈操作规程：[stack-management.md](komi-state/stack-management.md)；PowerShell 5.1 栈同步脚本：[stack-sync.ps1](tools/stack-sync.ps1)。
- `komi-state/` 11 份设计文档已同步补齐「现实痛点/矛盾 → 不可违背的设计目的与取舍方向 → 具体机械设计与可调初版阈值」，脱敏文档孤儿分支 `komi-state-docs` 已通过独立只读安全扫描（0 Secret / 0 隐私泄漏 / 0 二进制 / 与 `main` 0 共同祖先）并托管于 `fork/komi-state-docs`（193 文件脱敏白名单）。

### 4.3 当前实现边界

已落地并通过验收的 PR1 v2 能力包括：

- 三道窄门机械协议（6 信号含 404 三分类与假 200 HTML 劫持检测、1→5 准入裁决指令、3 档 `TaskDemand` / 4 态 `TaskStage` / 固定 8 码 `FailureCode` / `userInitiated` 单次破冰 / `resetSoftState()`）；
- `ControlPool(AuthControl)` 与 `DataPool` 分池隔离 + `AuthFreezeLease` 栅栏 + 匿名直连 `api.github.com` 仅保应用库扫描 + 共享 `Global` 桶前台保留位；
- 线程安全只读 `EgressCooldownSource`（汇总 `RateLimitRepository` + `BackendRateLimitTracker`）+ `anon/auth#<gen>` 代次隔离 + 含休眠 `MonotonicClock`（Android `elapsedRealtime` / Desktop 睡眠正跳变补偿）+ 429 HTTP `Date` 校准与 `[60s, 15m/65m]` 双钳制 + 零加权三态 `ChannelGate` 与单飞捎带探活 + 连通性断网平反；
- 单入口顺序 `pump` + 单向路单 `hopIndex` + 跨 `sourceHost` 有界活跃窗（`inFlightCap = 6`，废除 `chunked(4)`）+ 僵尸 L1(2s)/L2(6s) 复查 + `checkAll` 4 条规则 + 4 根先报 `WARN`/`ERROR` 诊断的自愈保险丝 + 全链路 `parentOperationId` + `BackgroundRequest` 透传；
- `UpdateCheckWorker` 接入 `UpdateTasks` 仅 0 成功全断网才 `Result.retry()`；`AppsViewModel` 全失败不刷时间戳且冷却始于 `Terminal`。

尚未交付（归属后续阶段）：

- `SCHED-G PR2`（多镜像 `smart` 粘性选路与 `15~20m` 低频重评、桌面网卡+代理指纹监听、全局窄水管字节流速压并发）；
- `SCHED-B0` / `SCHED-B`（下载执行宿主、分盘空间预检、Windows 占锁改名退避、#881 自定义下载路径 UI）；
- `SCHED-SCENE` / `SCHED-M` / `SCHED-C`（视口差集注销、Home/Search/Starred 迁移、浏览缓存旁路）。

## 5. 当前审阅结果

- **规范与质量门**：原 v1 审阅发现的全部 5 类问题与调度层质询 Q1..Q7 已全部修复，`:konsist-test:test`（20/20 含 `FileSizeTest <= 800`、`LayerRulesTest`、`DocsRulesTest`）、`spotlessCheck`、`detekt`、`lintDebug`、`lintAndroidMain`、`stabilityCheck` 全绿通过。
- **系统契约独立复核**：只读专家 `@carbon-sys-review`（Gemini 4 Carbon High）逐项核验 `AC1..AC10` 与 `scheduling-mechanical-contracts@v6`，全部给出**通过**结论（仅 1 条非阻塞历史文档观察：`scheduling-kernel.md:207` 的首版 unmanaged 历史表仍保留 `UpdateCheckWorker / AutoUpdateWorker` 合写行）。

## 6. 环境

- 平台：Windows；当前 DSH 文件策略为 `danger-full-access`。
- 构建：项目要求 JDK 21+、Android SDK；worktree 已复制 `local.properties`，内容未读取、未输出。
- Gradle：本机已有 Gradle 9.8.1 缓存区，位于用户目录 `.gradle`。
- Robolectric：`<workspace-root>/.robolectric-deps` 已有校验过的 `android-all` jar，但测试仍可能需要正确的 JVM 属性；不要把本机缓存路径写入版本控制。
- 基线测试：`:core:data:jvmTest` 与 `:feature:apps:presentation:jvmTest` 曾返回 `BUILD SUCCESSFUL`，但均为 `FROM-CACHE`，不代表本次实现新鲜执行。

## 7. 验证状态

| 项目 | 状态 |
|---|---|
| PR1 核心编译（`--rerun-tasks`） | **通过（FRESH）**（`:core:domain`/`:core:data`/`:feature:apps:presentation` + `:androidApp:compileDebugKotlin`，61/61 新鲜绿灯） |
| PR1 核心与全仓 JVM 测试 | **通过（FRESH）**（`:core:data:jvmTest` 329/329、`:feature:apps:presentation:jvmTest` 26/26 `--rerun-tasks` 新鲜通过；全仓 10 模块 85 suites / 793 tests 0 败） |
| PR1 Spotless / detekt / konsist / lint / stability | **全部通过（FRESH）**（`spotlessCheck` & 核心 `detekt` `--rerun-tasks` 新鲜绿；`:konsist-test:test` 20/20；`lintDebug` + `lintAndroidMain` 40 任务 PR1 文件 0 警告；`stabilityCheck` 16/16） |
| PR1 AC8 同负载性能对照 | **已采样（FRESH `--rerun-tasks`）**（12 包/3 hosts：`serial` 1065ms → `static_chunked(4)` 462ms → `interleaved_window(6)` 438ms，2.43x；`cancel=9ms`） |
| 文档目的补齐与本地链接/锚点 | **通过**（186 份 Komi 文档 289 条本地链接 0 断链，27/27 受保护 `#anchor` 原貌无损） |
| #1288 远端 checks | 7 项 SUCCESS |
| `Flat-1` (`4d1e02f81`, Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)) | **全部通过（FRESH）**（`:core:data:jvmTest` 25 suites / 142 tests 含 `CacheClearPreservesDownloadsTest` 3/3、`:konsist-test:test` 20/20、`spotlessCheck`/`detekt`/`lintAndroidMain`/`stabilityCheck` 全绿，与上游 11 PR 0 文件冲突） |
| `Stack [2/5]` (`d1185162a`, Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)) 四段 100% 新鲜质量门 | **全部通过（FRESH，`FROM-CACHE=0`）**（Gate 1A 13 模块 JVM/Android 编译 505 executed；Gate 1B 68 suites / **442 tests** / 0 failed / 0 error / 0 skipped；Gate 1C 11 模块 `detekt` + `:core:data:lintAndroidMain` + `:androidApp:lintDebug` 1096 executed；Gate 2 独立 `stabilityCheck` 16/16；独立复核 `@carbon-sys-review-2` **`R1..R8 全部通过`**，0 残余阻断） |
| `Stack [3/5]` (`12df48232`, Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)) 四段 100% 新鲜质量门 | **全部通过（FRESH，`FROM-CACHE=0`）**（19 模块 111 XML **869/869 tests**、21 模块 `detekt`、0 new Lint、16/16 `stabilityCheck`；`@carbon-sys-review-3` **`S3-1..S3-7` 全部通过**） |
| `Stack [4/5]` (`fbcd76129`, Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)) 四段 100% 新鲜质量门 | **全部通过（FRESH，`FROM-CACHE=0`）**（113 XML **886/886 tests**、`NetworkClientRulesTest` 4/4、13 模块 `detekt`、0 new Lint、16/16 `stabilityCheck`；`@carbon-sys-review-3` **`S4-1..S4-5` 全部通过**） |
| `Flat-2` (`8fa54d9fa`, Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)) 四段 100% 新鲜质量门 | **全部通过（FRESH，`FROM-CACHE=0`）**（30 suites / **163/163 tests** 含 20x12 并发压测与撤回必红 20/20 反证、0 new Lint、16/16 `stabilityCheck`；`@carbon-sys-review-4` **`F2-1..F2-4` 全部通过**） |
| `Stack [5/5]` (`f05423fd7`, Fork PR [#12](https://github.com/illumiat/komi-store/pull/12)) 四段 100% 新鲜质量门 | **全部通过（FRESH，`FROM-CACHE=0`）**（全量 6 模块 110 suites / **895/895 tests** + 终验复跑 73 suites / **457/457 tests**、**0 new Lint warning**、16/16 `stabilityCheck`、`DefaultNetworkGateway.kt`=780L；`@carbon-sys-review-4` **`S5-1..S5-6` FINAL PASS**） |
| 全栈合流预览 `fork/testbuild/sched-preview` (`72a7f7543`) | 已通过 `tools/stack-sync.ps1 preview` 基于 `89dda8249` 零冲突合流 `sched-01..05`（与 `Stack [5/5]` 字节级同树），推至 `fork` 并经核心编译/测试新鲜联验 |
| 当前全栈远端托管 | 个人 `fork`（`illumiat/komi-store`）已开齐 7 个互链规范化 PR（[#6](https://github.com/illumiat/komi-store/pull/6)/[#11](https://github.com/illumiat/komi-store/pull/11) + [#7](https://github.com/illumiat/komi-store/pull/7)..[#10](https://github.com/illumiat/komi-store/pull/10)/[#12](https://github.com/illumiat/komi-store/pull/12)）；上游既有 11 PR 规范化 + `#1287` revert `01ee528a7` 均已完成；`origin`/`cellrishi` 0 新增分支/PR |

## 8. 安全边界与不可触碰项

- 不修改 `worktrees\komi-main-pr` 的 `AGENTS.md`、`docs/code-style.md`、`NAMING.md`。
- 不修改 `worktrees\komi-au-fix-1288` 的已提交修复或其干净工作树。
- 不修改 `#1308` 的 6 个 Details 文件。
- 不修改 `UpdateStore`、`UpdateGateway`、CAS/revision fence、Room schema、AutoUpdateWorker、WorkManager、安装 serializer、Coil 和下载器。
- 不在 PR1 中交付 PR2 的镜像健康、`single` / `smart`、`networkGeneration`，也不把 SCHED-G 标为已交付。
- 不 commit/push、不开 PR、不修改远端，除非用户明确确认。
- 不读取或输出 `local.properties`、令牌、Cookie、完整 URL、响应体和本地敏感路径。
- 不执行全目录清理、批量 worktree 删除或对未知目录的 move/delete。

## 9. 常用只读核对命令

```powershell
# 当前调度栈 5/5 现场
git -C <worktrees-root>/komi-sched-gk-update-tasks status --short --branch
git -C <worktrees-root>/komi-sched-gk-update-tasks log --oneline -n 15
git -C <worktrees-root>/komi-fix-dl-cap-race status --short --branch

# 关键 worktree
git -C <worktrees-root>/komi-au-fix-1288 status --short --branch
git -C <worktrees-root>/komi-main-pr status --short --branch

# PR 现场
gh pr view 1288 --repo komi-store/komi-store --json number,state,isDraft,headRefOid,baseRefName,mergeable,mergeStateStatus,statusCheckRollup,url
gh pr list --repo komi-store/komi-store --state all --search SCHED- --limit 50
```

测试命令必须在稳定快照上运行，并区分新鲜执行和 Gradle 缓存：

```powershell
.\gradlew.bat :core:data:jvmTest :feature:apps:presentation:jvmTest --console=plain --no-daemon --rerun-tasks
.\gradlew.bat spotlessCheck compileKotlinJvm compileAndroidMain :androidApp:compileDebugKotlin jvmTest detekt :konsist-test:test --console=plain --no-daemon
.\gradlew.bat lintDebug lintAndroidMain --console=plain --no-daemon
.\gradlew.bat stabilityCheck --console=plain --no-daemon
```

具体执行必须由支援线程或明确的实现验收任务完成，主线程不把命令写在文档里就当作已运行。

## 10. 文档地图

- 任务恢复：[TASK-HANDOFF.md](TASK-HANDOFF.md)
- 当前工单（v2）：[scheduling-gk-pr1-work-order.md](komi-state/scheduling-gk-pr1-work-order.md)
- 调度总交接：[scheduling-handoff.md](komi-state/scheduling-handoff.md)
- 设计索引：[2026-12-01-parallel-scheduling-design.md](komi-state/2026-12-01-parallel-scheduling-design.md)
- 机械指令与非理想下沉契约（v7）：[scheduling-mechanical-contracts.md](komi-state/scheduling-mechanical-contracts.md)
- 全仓模块场景事实摸底：[scheduling-module-scene-fact-survey.md](komi-state/scheduling-module-scene-fact-survey.md)
- 上游 11 PR 与 Fork 栈命名/正文方案：[pr-naming-and-body-plan.md](komi-state/pr-naming-and-body-plan.md)
- 调度内核：[scheduling-kernel.md](komi-state/scheduling-kernel.md)
- 网络与镜像：[scheduling-network.md](komi-state/scheduling-network.md)
- 验证与测试：[scheduling-verification.md](komi-state/scheduling-verification.md)
- 决策记录：[2026-12-04-scheduling-decisions.md](komi-state/2026-12-04-scheduling-decisions.md)
- 诊断契约：[diagnostics-contract.md](komi-state/diagnostics-contract.md)
- PR 台账：[scheduling-pr-tracker.md](komi-state/scheduling-pr-tracker.md)
- 叠栈管理规程：[stack-management.md](komi-state/stack-management.md)
- 栈锚点清单：[stack-manifest.json](komi-state/stack-manifest.json)
- 栈同步脚本：[stack-sync.ps1](tools/stack-sync.ps1)

## 11. 更新规则

本文件只记录工作区结构和现场事实。任务状态变化时先更新 [TASK-HANDOFF.md](TASK-HANDOFF.md) 和台账，不在此复制维护另一份进度表。每次工作区大变动后重新采样 worktree、HEAD、PR 和测试状态，旧结论不能直接沿用。
