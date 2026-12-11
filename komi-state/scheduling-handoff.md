# Komi Store 调度工作交接

更新时间：2026-12-10（Asia/Shanghai）  
状态：内部工作交接，不代表设计评审通过，不代表调度实现已经交付。  
适用范围：调度设计、后续按模块迁移、验收和独立正确性修复。  
上传状态：代码分支 `feat/sched-gk-update-tasks`（3 个正交原子 Commit，`9d2f6437b`）已托管于公开个人 `fork`；文档归档通过脱敏孤儿分支 `komi-state-docs` 双轨管理（详见[叠栈管理规程](stack-management.md)与[栈锚点清单](stack-manifest.json)），严禁向 `origin` 推送或自行开 PR。

> 本文用于快速恢复上下文，不另建一套规范。规则以[设计索引](2026-12-01-parallel-scheduling-design.md)链接的子规范为准，进度以[PR 台账](scheduling-pr-tracker.md)为准。当前工作区和任务现场分别先读 [WORKSPACE.md](../WORKSPACE.md) 与 [TASK-HANDOFF.md](../TASK-HANDOFF.md)。本文与它们冲突时，先核对并修正文档，不在代码里选择自己喜欢的版本。

## 0. 接手后先做什么

### 0.1 十分钟阅读顺序

1. 读本文的「当前状态一句话」「工作范围与不可变约束」「推荐的下一步」，再读 [WORKSPACE.md](../WORKSPACE.md) 和 [TASK-HANDOFF.md](../TASK-HANDOFF.md)。
2. 打开[设计索引](2026-12-01-parallel-scheduling-design.md)，确认五项评审问题都有现行规则和验收入口。
3. 打开[PR 台账](scheduling-pr-tracker.md)，只看自己要认领的编号及其依赖，不另建进度表。
4. 只读该任务涉及的子规范。例如做下载就读[调度内核](scheduling-kernel.md)、[下载执行](scheduling-download.md)和[验证与验收](scheduling-verification.md)，不用重读全部历史评审。
5. 改代码前读仓库的 [AGENTS](../worktrees/komi-main-pr/AGENTS.md)、[NAMING](../worktrees/komi-main-pr/NAMING.md)；涉及 Room 再读 [DB-NAMING](../worktrees/komi-main-pr/DB-NAMING.md)，涉及本轮诊断设计先读本地 [DIAGNOSTICS](contracts/DIAGNOSTICS.md)，实现前再核对目标分支契约是否已同步。

### 0.2 当前状态一句话

**本轮完成了 `SCHED-GK-PR1@v2.1` 全部机械契约落地、DI 热点抽离（`SchedulingModule.kt` 压薄 `SharedModule.kt` 至 `+1/-17`）、`UpdateTasksImpl.kt` 完成顺序竞态修复与全套新鲜质量门/系统契约独立验收，并已将代码切分为 3 个正交原子 Commit（`8d78ce85a` / `b9e6c4aef` / `9d2f6437b`）推送至 `fork/feat/sched-gk-update-tasks`（`origin` 零写操作，未开上游 PR）；同时落地了共享仓 `rebase.updateRefs`/`rerere` 配置、[叠栈管理规程](stack-management.md)、[栈锚点清单](stack-manifest.json) 与 PowerShell 5.1 栈同步脚本 [stack-sync.ps1](../tools/stack-sync.ps1)，以及已通过独立只读安全扫描（0 Secret / 0 隐私泄漏 / 0 二进制 / 与 `main` 0 共同祖先）并托管于 `fork/komi-state-docs` 的 193 文件脱敏文档孤儿分支。**

### 0.3 不要混淆三个「完成」

| 问题 | 当前结论 |
|---|---|
| 五个设计疑问是否已有答案 | 有，已写入现行规范 |
| 评审者是否已正式接受这些答复 | 尚无此证据，不能写成 approved |
| 设计是否已经变成产品能力 | 尚无已合入上游的产品能力；PR1 已完成本地质量门、系统契约独立复核、3 层原子 Commit 并推送至 `fork/feat/sched-gk-update-tasks`，尚未向上游开 PR/合入 |
| AutoUpdate correctness 是否已有独立修复证据 | 有；#1288 的 `89dda8249e2babdbe9d894ecee51c8ff03ee2392` 已推送，改前红/改后绿及相关检查通过，不等于已合入或调度迁移完成 |

## 1. 工作范围与不可变约束

调度层要解决的是：启动、DB、网络元数据、下载、图片和快速滚动在共享资源有限时，如何保持正确、让当前用户工作不被饿死，并在约束内提高并行度。

必须保留的边界：

- 按**场景意图和资源归属**组织调度，不按文件类型或业务模块各建一套全局队列。
- 只提供具名操作，例如 `UpdateTasks`、`DownloadTasks`；不提供任意 `submit(spec, suspend lambda)`。
- 应用自己发起的网络最终统一经过 `NetworkGateway`；Gateway 管网络硬限制、额度和冷却，协调层管候选顺序与生命周期。
- `DownloadExecutionHost` 拥有下载器、通知、FGS、进度和停止；FGS 是 best-effort，不是允许传字节的开关。
- Coil 保留内存 Bitmap 和 decode；Room 保留 writer；WorkManager 保留后台恢复；系统安装 serializer 保留安装交接。调度层不复制这些机制。
- 页面退出保留已提交缓存；撤掉不再需要的页面工作；已受理的用户下载继续，除非用户显式暂停或取消。
- 不为了统一接口制造第二套状态机、第二套限流账本或第二条安装路径。

详细非目标与负面清单见[交付范围与负面清单](scheduling-rollout.md#12-明确负面清单)。

## 2. 文档地图：现在该读哪一份

| 文档 | 用途 | 不要拿它做什么 |
|---|---|---|
| [设计索引](2026-12-01-parallel-scheduling-design.md) | 现行规范总入口、五项评审追溯 | 不在这里重复展开所有规则 |
| [机械指令与非理想下沉契约](scheduling-mechanical-contracts.md) | 三道窄门指令集、控制面隔离、三态通道闸门与捎带探活、粘性选路、时钟校准双钳制、四大平台适配、自愈保险丝、自定义下载路径（#881）预留 | 不允许绕过这些窄门私传页面特例或静默吃掉兜底日志 |
| [调度内核](scheduling-kernel.md) | 具名操作、TaskHandle、Join、准入、取消、更新与 DB | 不是已完成接口的代码文档 |
| [页面需求](scheduling-scene.md) | 三档准入、可见保留、公平、页面降级/停放/关闭 | 不用它替代真实导航调查 |
| [网络出口](scheduling-network.md) | egress、额度桶、冷却、重定向、配置上限 | 不用 repo host 猜实际出口 |
| [下载执行](scheduling-download.md) | canonical key、下载阶段、宿主、FGS、恢复 | 不把 FGS 状态当下载状态 |
| [浏览缓存](2026-12-03-browsing-cache.md) | 缓存身份、保留、刷新、淘汰、清理、完成/离页竞态 | 不把页面 demand 当缓存续期 |
| [资源目录 schema](2026-12-01-resource-catalog-schema-v1.md) | JSON 声明、profile 引用、生成约束 | 仍是字段草案，不是已实现 catalog |
| [图片、快滚与启动](scheduling-ui-startup.md) | Coil、图标、Markdown、Lazy、首帧约束 | 不凭旧版本 Coil 分析宣称现状 |
| [验证与验收](scheduling-verification.md) | 诊断事实、硬不变量、确定性测试、性能对照 | 不把「加了调度器」当性能证据 |
| [迁移参考](scheduling-rollout.md) | 原观察基线、交付切分、待实测项 | 不是第二份进度台账 |
| [决策记录](2026-12-04-scheduling-decisions.md) | D1–D31 的理由、拒绝方案、后果 | 不用它覆盖现行规范 |
| [评审回复](scheduling-review-response.md) | 本轮英文答复留档 | 不是实施规范，也未证明评审通过 |
| [中文原评审](2026-12-06-scheduling-architecture-review.md) / [English](2026-12-06-scheduling-architecture-review.en.md) | 保留 C1–C30、R1–R8 历史编号 | 其中旧段落可能已被现行规范取代 |
| [PR 台账](scheduling-pr-tracker.md) | 唯一交付状态、负责人、依赖和证据入口 | 不在别的文档重新维护状态 |
| [叠栈管理规程](stack-management.md) / [栈锚点清单](stack-manifest.json) | 叠栈三原则、前改后跟四步法、回滚规程、公开 fork 脱敏红线与精确 40 位 SHA 锚点 | 不把预览分支合回单 PR 分支，不向 `origin` 推送 |

### 已完成的文档核对

- 主稿已由长文改成索引，规则拆到各自归属文档。
- 决策记录已加入 D22–D31；待实测数值没有伪装成全局定值。
- 中英文评审保留原编号；上次核对 C1–C30、R1–R8 一致。
- 上次核对 92 个本地 Markdown 链接可解析；改文档后仍要重新检查。
- `komi-state` 本身不是 Git 仓库，不能用根目录 `git diff` 判断这些文档是否完整。

## 3. 五项评审问题的最终答复

### 3.1 许可归属：一个执行、分资源 owner、一个原子一致性边界

- 同一执行只登记一次，复合准入的检查与登记原子生效，部分登记失败全部回滚。
- `ResourceController` 管本地执行名额；`NetworkGateway` 管网络许可。
- 需要本地槽时先拿本地槽，再立即尝试 Gateway 准入；Gateway 不在调用里等待额度或冷却。
- Gateway 拒绝时立即归还本地槽，任务按原因等待；不能占着本地槽等冷却，也不能先拿网络名额再等本地槽。
- 各资源在确认不再使用时分别归还。网络响应流关闭后可以先退网络许可，即使模块还在写文件或清理。
- 重定向或镜像是新的出网尝试：结束上一跳，释放旧许可，按新目标重新准入。

规范：[准入顺序](scheduling-kernel.md#41-准入顺序)。测试：Gateway 拒绝回滚本地槽、其他合格候选可继续、断流与文件清理分离。

### 3.2 可见等待与 C30：留名额，不是留空队列

- 可见等待是验收约束，不能用吞吐改善抵销可见等待退化。
- 在真正共享的 host、credential、trafficClass、本地槽或下载槽上保留容量，不能用无关资源的空额补另一个瓶颈。
- 后台只有能证明在可见等待预算内归还，才可借用保留位。「下一次不再借」不等于已占名额会及时归还。
- `cap=1` 不能只靠排序证明等待上限；要么证明低档能及时让路，要么调整阶段或隔离资源。
- 已在执行的普通工作默认不抢占；需要让路时必须在模块契约里证明安全停止和实际释放时间。

规范：[可见保留](scheduling-scene.md#52-可见保留)。具体等待预算、借用条件仍待模块实测。

### 3.3 用户动作与迁移：按模块改，按场景验收

最终按三档描述资源需求，不按「是不是下载文件」分档：

| 档位 | 判断问题 | 例子与承诺 |
|---|---|---|
| `ForegroundNeeded` 前台急需 | 这一步不回来，当前用户是否就看不到内容或不能继续操作？ | 当前页真正依赖的内容；独立工作有额度时有界并行 |
| `NormalProgress` 正常推进 | 是否已承诺要做，有合适名额就该做？ | 已受理的 APK 下载；不必等系统完全空闲 |
| `SpareCapacityOnly` 有余量才做 | 现在不做是否完全不影响页面可用和已承诺工作？ | 邻屏预取；需求失效即撤销 |

注意：

- 用户点击、页面可见都不自动等于前台急需；必须指出被阻挡的具体结果或操作。
- 按可调度阶段分档，不给整个页面或模块统一提档。
- 迁移时先读实际调用链，再同提交改真实行为、网络接入、取消和测试。不先全仓贴标签，再读第二遍改行为。
- 已知来源的旧用户入口用显式适配保留原有行为；只有来源未知且缺上下文时才保守降级。两条路径都不能绕过 Gateway 硬限制。

规范：[三档准入](scheduling-scene.md#53-网络取数与下载的三档准入)、[未迁移语义](scheduling-kernel.md#37-未接入调度器的任务是什么语义)。

### 3.4 页面离开：可见性和页面是否存在是两个信号

- 布局判断页面是否仍可见；导航判断本次页面实例是否仍存在。
- 焦点不参与调度；分栏或弹窗后仍可观察的内容不能仅因失去焦点就降级。
- 不可见但仍可返回：撤回可见提权和未开始的页面专属待办，不再启动新的页面专属工作。
- 停放：撤掉剩余页面需求，不保存或回放旧队列；导航记录、界面保存状态和缓存各自保留。
- 导航移除本次页面实例：立即关闭。即使保存了滚动位置，也不代表旧工单继续有效。
- 配置重建不是关闭；`onCleared()` 不作为主要关闭信号。
- 可见、不可见可返回、停放是三个阶段，关闭是终止事件。可见恢复立即处理；可逆重动作合并或短暂稳定，重复注册/撤销幂等，避免快速往返制造取消与重启。
- 恢复可见时按当前缺项重新登记；升到「不可见」不补发请求。
- 共享工作按剩余需求决定，用户下载不归页面生命周期。

「盖一层降级、盖两层停放」只是候选策略，必须调查真实导航和布局后才能采用，不是已冻结的全局阈值。

规范与 A→B→C→B→A 验收：[页面三阶段与关闭事件](scheduling-scene.md#76-页面三阶段与关闭事件sched-scene)。

### 3.5 停止超时：双向适配，实际结束才算停止

- 协调层发停止请求；模块禁止新阶段、新请求和重试，停止底层执行并完成收尾。
- 协调层等待模块执行实际结束，不要求模块另发一条容易丢失的「我停了」消息。
- 下载模块负责断流、在途写入、文件关闭、续传状态和错误反馈。
- 正常完成返回 `Completed`；按要求停完返回 `Cancelled`；超时或执行错误在收尾后返回带原因的 `Failed`。
- 公开 `cancel` 只幂等登记停止意图；`StopTimedOut` 只是内部停止监督/诊断信号，不是公开取消结果或任务终态。真实 `Completed / Failed / Cancelled` 由 `await()` 提供。仍可能占用的资源和冲突 key 不能交给新执行；已确认释放的资源照常归还，无冲突工作继续。
- 不用计时器把未停止任务伪装成已停止，也不能永久堵住无关工作。

规范：[任务结果](scheduling-kernel.md#32-共用-taskhandle-与结果契约)、[停止与超时](scheduling-kernel.md#取消停止与超时sched-k)。

## 4. 其他必须保留的设计边界

### 4.1 Join、Replace 与提交

- `WorkKey` 由操作内部定义，调用方不能任意选 Join/Replace/并行。
- 同包更新检查可 Join，不同包独立并行；`checkAll` 是对真实 `checkWindow` 的聚合，不创造第三个证据来源。
- `checkForUpdatesWithReleases` 与 forced selection 证据不同，不能错误 Join 普通 window key。
- 调用方取消 `await()` 只 detach 自己，不自动取消仍被别人使用的共享工作。
- Replace 不能撤销已发生 DB 写；latest-wins 仍需 generation、CAS 或 commit token。

### 4.2 网络与预算

- 预算按实际出口记录：backend、源站、mirror、重定向后的 CDN。
- 一次准入原子检查全局、host、credential/quota group、trafficClass、source 等所有适用桶。
- 冷却状态仍由 `RateLimitRepository` 拥有，不另建 owner。
- 并发许可释放不退回请求窗口用量。
- 配置热更新只影响新准入，不打断在途工作；配置不能取消上游硬限制。
- 某 host 冷却中的候选跳过，不堵住其他可准入候选。

### 4.3 下载与恢复

- canonical key 包含 `source + releaseKey + assetKey + expectedDigest`，同名文件不等于同一资产。
- 字节传输、hash、DB park、安装分开占用资源；网络许可不覆盖 hash 或安装。
- 进程死亡进入 `Interrupted`，持久化 offset、`.part`、ETag、Last-Modified、总大小和 digest；启动时 reconcile。
- 支持 Range 才续传；不支持则 `RestartRequired`；完成后仍校验 digest。
- FGS `Degraded` 不等于下载 `Failed`，不取消下载、不删 `.part`。
- `AutoUpdateWorker` 的 canonical 身份与 digest 门控已有独立修复证据，但共享 `BulkTransfer` 仲裁和恢复迁移仍未完成；接入 `DownloadTasks` 前必须按 `SCHED-AU` 另行验收。

### 4.4 缓存与清理

- retention、freshness、eviction、refresh 分开，不能共用一个 TTL。
- 只有实际读取或成功写入才刷新 `lastAccessedAt`；登记 demand 不续期。
- 完整响应通过校验即提交缓存，页面退出不撤销已完成提交；未完成内容不写成可命中缓存。
- 默认「清浏览缓存」只清 `cache/browsing`，不碰 APK、`.part` 和下载工单。
- 「重置下载」删除 `.part` 时必须同步取消/重置工单；「清空数据」先停在途，再删文件和工单，最后释放槽位。
- 永远不允许工单继续引用已经删除的必需文件。

### 4.5 诊断

- 一个独立日志模块；业务只通过 `DiagnosticReporter` 上报类型化事实。
- 正式版默认记录 `WARN`/`ERROR`，临时开启 `INFO` 或 `DEBUG`；有界轮转、脱敏、用户主动导出，不自动上传。
- 用 `operationId`、`parentOperationId`、`attemptId`、`processSessionId` 关联，不用时间相近猜因果。
- 必须能还原等待原因、资源占用和最终结果；没有证据时不猜进程退出原因。
- 日志缺失不等于事件未发生。

## 5. 按模块迁移的标准作业流程

### 第一步：认领范围

- 在[台账](scheduling-pr-tracker.md)选一个 `SCHED-*` 项，核对依赖、现有分支和实际负责人。
- 一次只改一个业务模块；公共 seam 确需新增时单独小提交。
- 开工前核实远端 PR/分支现状，不能只信本交接里的历史状态。
- 不把三个独立 bug 混进调度迁移 PR。

### 第二步：调查真实行为

至少记录：

1. 用户入口、ViewModel/repository/client、结果消费点。
2. 用户什么时候可看、可操作；冷/热缓存下分别等什么。
3. 哪些阶段有真实依赖，哪些只是旧实现碰巧串行。
4. 谁拥有工作、何时不再需要、取消后如何断流和清理。
5. 实际 egress、额度组、本地槽和共享文件。
6. 当前基线：首屏可用、可见等待、吞吐、失败/取消、资源峰值。
7. 未接入的客户端和旧入口清单，不宣称已经全量统一。

### 第三步：同提交改完整

一个模块迁移至少包含：

- 实际加载/下载行为，不只添加 metadata。
- 必要的 Gateway 与具名操作接入。
- 分档、Join/去重、取消、停止确认与资源释放。
- 确定性测试、结构化诊断、模块/feature 文档。
- 删除该模块被替代的旧绕过路径，或明确保留理由与后续归属。

如果只为旧模块填一份声明，但行为不变，不算迁移完成。

### 第四步：验收

至少证明：

- 独立前台工作可并行，真实依赖和硬上限不会被错误突破。
- 普通下载有合适名额就能推进，不被无关前台等待拖住。
- 预取不抢同瓶颈容量；借用保留位能在预算内归还。
- 排队取消执行次数为 0；在途取消后不再发新请求或重试。
- 返回终态后不再写文件；失败原因不会变成取消或无限等待。
- 页面撤销后不启动旧预取，不误停共享工作或用户下载。
- 同负载比较前后数据，不删除超时/取消样本，不用吞吐掩盖可见等待退化。

### 第五步：交付记录

PR 描述和台账应能回答：

```text
改了哪个模块、哪个用户场景？
改前用户卡在哪里，证据是什么？
哪些阶段并行，哪些仍必须串行，为什么？
各类资源由谁持有，何时释放？
取消、失败、进程死亡分别怎么收尾？
新增哪些确定性测试和诊断事件？
同负载前后数据是什么？
哪些旧入口仍未迁移，归属哪一项？
```

代码合入目标分支且有验收证据后，才可把台账标为「已交付」。

## 6. 验证命令与证据要求

以下是仓库约定，不代表本轮已经运行；本轮只有文档工作，没有跑产品构建：

```bash
./gradlew spotlessApply
./gradlew compileKotlinJvm compileAndroidMain :androidApp:compileDebugKotlin jvmTest detekt :konsist-test:test
./gradlew lintDebug lintAndroidMain
./gradlew stabilityCheck
```

`stabilityCheck` 在前述编译之后单独执行。具体模块还应运行对应 feature/data 测试和确定性调度测试。

性能证据至少记录：设备、刷新率、冷/热缓存、构建 SHA、负载、硬上限、基线、改后结果。需要正式版诊断包时，不加临时日志也应能定位等待和失败原因。

## 7. 尚未完成的工作

### 7.1 三个独立正确性 bug

来源是评审报告。`SCHED-BUG-AU-UNVALIDATED` 已在 #1288 基线复现并修复，另两项**尚未在本工作区复现**，不能宣称已确认或已修复。

| 台账编号 | 报告的问题 | 独立修复必须验证 |
|---|---|---|
| `SCHED-BUG-CACHE-CLEAR` | 清缓存可能删除进行中的下载（已定位根因：`CacheRepositoryImpl.clearCache()` 调用 `FileLocationsProvider.clearCacheFiles()` 整目录递归删除 `appDownloadsDir`/`userDownloadsDir`） | 浏览缓存只清 `cache/browsing`，永远禁止整目录清空下载路径（兼容 [#881](https://github.com/komi-store/komi-store/issues/881) 自定义路径）；若重置下载，按受管文件清单与工单同步对账，不留僵尸续传 |
| `SCHED-BUG-DL-CAP-RACE` | 下载上限存在竞态（开工前核对本地探索树 `komi-store-pr1`） | 并发登记/状态变更原子性，压测不超 cap，不重复占用或泄漏槽位 |
| `SCHED-BUG-AU-UNVALIDATED` | AutoUpdate 可能安装未验证 APK | 已复现并修复，#1288 提交 `89dda8249e2babdbe9d894ecee51c8ff03ee2392`；改前红/改后绿及相关检查通过，未标已交付 |

每个问题单独复现、单独修复、单独验收。不要把「设计里已经禁止」当作现存实现已修复。

### 7.2 仍需模块实测的设计参数

- 可见等待预算和超预算门槛。
- 各资源 effective cap、队列容量、保留位数量及借用条件。
- 低档工作能否在预算内归还共享槽。
- 停止确认时限与各平台收尾行为。
- 页面降级/停放阈值和在途收尾宽限。
- Coil 3.6.3 回调线程、缓存和 dispose 行为。
- 图标、Apps 派生、decode、GC 等快滚主因。
- DB 长事务拆分后的 writer wait 与一致性。

完整清单见[待实测项](scheduling-rollout.md#13-仍需实测才能定稿的参数)。

### 7.3 刷新新鲜度仍未关闭

[Refresh freshness contract](2026-12-05-refresh-freshness-contract.md)已确认设计方向，编号 `SCHED-REFRESH-FRESHNESS`，但实施与数值未冻结。核心是手动源站结果与自动 cache/backend 结果统一携带 `source`/`fetchedAt`，所有来源共用单调防回退门控；direct 旧结果也不能覆盖较新状态。重复 Refresh 采用在途 Join、短窗合并和额度约束，不能悄悄并入普通元数据迁移。

### 7.4 后续实现入口

台账仍是唯一顺序依据。一般首个调度实现由 `SCHED-G` 与 `SCHED-K` 用一个真实 `UpdateTasks` 消费者验证；`SCHED-B0` 可按实际崩溃风险独立推进。开工前重新核实依赖与远端状态，不凭这里的概括批量启动多个 PR。

## 8. 本地 Git、分支和 PR 边界

### 8.1 当前本地工作树

路径：`<workspace-root>/worktrees\komi-main-pr`

上次本地核对：

```text
branch: pr/main-update
HEAD:   3a39e2e8d docs: define unified diagnostic logging contract
```

存在未提交改动：

```text
 M AGENTS.md
 M docs/code-style.md
?? NAMING.md
```

这些是命名契约相关工作，**不要丢弃、不要顺手格式化覆盖，也不要未经决定混入调度文档提交**。本轮调度文档位于 `komi-state`，不在该工作树中。

远端名称：

```text
origin   -> kurikomi-labs/komi-store
fork     -> illumiat/komi-store
cellrishi -> cellrishi-code/komi-store
```

### 8.2 已知 PR 关系的处理规则

- `pr/main-update` 对应 PR #1295；本轮调度文档不要直接塞进去。
- PR #1308 是 Details 页面级先行草稿，栈在 #1218 的 `feat/detail-deferred-sections` 上，不是调度实现证据。
- #1308 若先合并，`SCHED-SCENE` 必须接管 gate/token/generation，不能叠第二套页面调度。
- #1287 DB、#1288 Main、#1295 UI 的诊断补齐只按台账跟踪，不等于调度迁移完成；[#1305](https://github.com/komi-store/komi-store/pull/1305) 已实现四级诊断历史管理器（对应 `SCHED-OBS`），一切兜底触发的 `WARN/ERROR` 日志均走同一 `DiagnosticReporter`。
- 其余高度关联开放 PR 开工前必须避让或对接：[#1309](https://github.com/komi-store/komi-store/pull/1309)（Details 刷新同步，关联 `SCHED-REFRESH-FRESHNESS`）、[#1284](https://github.com/komi-store/komi-store/pull/1284)（Forgejo 按站点 PAT 下载，关联 `SCHED-B`）、[#1216](https://github.com/komi-store/komi-store/pull/1216)（登录轮询节流，关联 `ControlPool(Auth)`）、[#1226](https://github.com/komi-store/komi-store/pull/1226)（Library 行改造，改 `AppsViewModel` 保持极小改动面）、[#1311](https://github.com/komi-store/komi-store/pull/1311)（图标按显示尺寸光栅化，关联 `SCHED-U1`）。本地探索 worktree（`komi-store-pr1/pr2`、`komi-perf-icon/coil/throttle`）含有未推送历史参考，禁止误删，对应项开工前先核对复用。
- 上述 PR 状态是历史记录；真正修改或评论前必须重新核实仓库、base/head、draft/mergeable 和 checks。

### 8.3 将来若用户明确要求上传文档

不要默认从当前 `pr/main-update` 分支提交。先确认目标仓库和默认分支：

```bash
gh repo view <owner>/<repo> --json nameWithOwner,defaultBranchRef
```

再从核实的默认分支创建独立文档分支，只包含索引、子规范、决策和必要链接。保留相对路径，避免链接失效。上传前让用户确认文件清单和目标分支；本轮没有执行这些远端操作。

## 9. 推荐的下一步

若用户没有另行指定优先级：

1. 当前主线是 `SCHED-GK-PR1`：先修规范轴发现的问题，再补完整规格审查和新鲜测试；细况只看 [TASK-HANDOFF.md](../TASK-HANDOFF.md)。
2. AutoUpdate 修复已推送 #1288，远端 7 项 checks 当前全部 SUCCESS；不重复复现或另开同类修复。
3. 若继续处理正确性问题，从 `SCHED-BUG-CACHE-CLEAR` 或 `SCHED-BUG-DL-CAP-RACE` 中认领一个，先复现，再写最小独立修复和测试；三个 bug 不合并成「调度前置大 PR」。
4. 每个实现 PR 同步更新诊断、测试、模块文档和台账；缺证据就不标已交付。
5. 文档是否上传、何时上传由用户另行决定，不因为实现开工就自动推送本批内部文档。

## 10. 白话术语表

| 术语 | 在本文里的意思 |
|---|---|
| 工单 / operation | 一件有 owner、有结果、有取消规则的工作，不是缓存条目 |
| 本地槽 | 真正干活所需的线程、执行或下载名额 |
| 网络许可 | Gateway 对某个实际出口、账号和流量类别的一次放行 |
| 准入 | 检查当前能不能开始；不等于谁排第一 |
| Join | 多个调用方共享同一个真实执行和结果 |
| detach | 某个调用方不再等结果，不等于取消共享工作 |
| 保留位 | 给可见工作预留的真实资源，不是一条空队列 |
| 停放 | 页面还能返回，但它的工作需求已撤掉，旧队列不保存 |
| 停止确认 | 模块执行和清理确实结束，不是发出过 cancel |
| 未迁移 / unmanaged | 尚未接入新调度语义；已接 Gateway 的请求仍受网络预算约束 |

## 11. 交接维护规则

- 新结论写入对应规范，并在决策记录解释原因；本文只更新导航和状态摘要。
- 新任务只更新台账，不把本文变成第二张任务表。
- 文档结构变化后重新检查本地链接和锚点；中英文评审编号继续保持一致。
- 任何「已修复」「已迁移」「已交付」「评审通过」都必须有对应证据，不从设计结论推断实现状态。
