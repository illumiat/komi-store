# Komi Store 调度改造 PR 台账

新接手先读[调度工作交接](scheduling-handoff.md)；本文件仍是唯一进度入口。

**这是调度改造唯一的进度入口。** [调度设计](2026-12-01-parallel-scheduling-design.md)、[UI 响应性计划](2026-12-03-ui-responsiveness-plan.md)、[资源目录规范](2026-12-01-resource-catalog-schema-v1.md)和[浏览缓存设计](2026-12-03-browsing-cache.md)解释怎么做，不另维护进度。台账覆盖调度改造及直接前置项，不把已有的其他 PR 视为本计划的交付。

## 维护规则

- 每项使用稳定的 `SCHED-*` 编号，只有一行归属；开工时填实际负责人（GitHub 账号）与分支/Issue，开 PR 后填链接。PR 标题或正文带同一个编号。已有 PR 若确实覆盖某项，核对范围和证据后绑定，不凭标题判断。
- 状态统一：**待开工 → 进行中 → 待合并 → 已交付**。受阻时写阻塞项和下一步；合并但仍缺验收证据的，标**已合并待验收**；取消或并入别项时保留原记录和去向。设计确认、有分支、开过 PR 都不代表交付。
- 开工、开 PR、范围变更、合并和验收时，在同次工作中更新台账。**已交付必须有合入目标分支的 PR/commit 和验收证据**；只覆盖部分范围，应拆出剩余项并保留原编号，不用一个勾把剩余工作掩掉。
- 涉及运行行为的 PR 同批交付其模块的诊断事件和测试，不把日志统一甩给后续 PR：[可诊断性验收](scheduling-verification.md#90-可诊断性是迁移验收条件)。

## 交付清单

初始登记仅据设计稿，未核查远端 PR 状态；“待认领”不表示有人已经开工，“未核实”不等于未做。下表的前置指交付依赖，不限制可并行准备。

| 编号 | 归属模块 / 交付范围 | 前置 | 交付证据 | 状态 / 负责人 / 链接 |
|---|---|---|---|---|
| SCHED-D | 设计：主索引与子规范拆分，非理想下沉与机械指令契约（v7），决策和台账可回溯 | — | 合入索引及全部必需规范（含[机械指令契约](scheduling-mechanical-contracts.md)、[模块场景事实摸底](scheduling-module-scene-fact-survey.md)、[PR 命名与正文方案](pr-naming-and-body-plan.md)），不重复维护规则 | 评审中（2026-12-11 完成 v7 机械契约升级、全仓模块场景事实摸底与上游 11 PR + Fork 3 PR 命名/评审顺序整理；托管于脱敏孤儿分支 `komi-state-docs`，0 共同祖先，未推 `origin`） / @illumiat / [中文稿](2026-12-06-scheduling-architecture-review.md) / [English](2026-12-06-scheduling-architecture-review.en.md) |
| SCHED-G | 网络：Gateway 多桶准入、分池弹性预算（含 `ControlPool(Auth)` + `DataPool` 四子池）、汇总冷却源、无锁快照、凭据代次与未登录直连降级、三态通道闸门与封禁捎带恢复、生产 `smart` 溢出分流、单调钟与外部时间校准双钳制、粘性选路 | — | 三道窄门指令、原子准入回滚、跨 host 上限、无锁快照零竞态、429 外部时间校准双钳制、封禁捎带恢复与重启清空、连通性平反重置、粘性选路/低频懒重评测试 | 进行中（`Stack [1/5]` 已建 Fork PR [#7](https://github.com/illumiat/komi-store/pull/7) @ `9d2f6437bd4f5996a2883e96dc68da703711381d`；`Stack [2/5]` 已落地分池弹性预算、无锁快照、生产 `smart` 溢出分流、客户端统一适配、SOCKS5 IPv4/IPv6 鉴权隔离与 Auth 冻结栅栏，经 4 段 100% 新鲜 Gradle 全绿（442/442 tests、`FROM-CACHE=0`）与独立 R1..R8 复核 0 阻断通过，已建 Fork PR [#8](https://github.com/illumiat/komi-store/pull/8) @ `d1185162aba40a18bc77cba31a991f2ebdb12f81`；未推 `origin`/未开上游 PR；PR3 多镜像粘性选路与桌面网络指纹未交付，故本项继续保持进行中）/ @illumiat / Fork [#7](https://github.com/illumiat/komi-store/pull/7), [#8](https://github.com/illumiat/komi-store/pull/8)（[栈清单](stack-manifest.json)） |
| SCHED-K | 调度内核 + UpdateTasks：首个具名操作迁移，单入口顺序 `pump`、单向路单、有界流水线跨 `sourceHost` 公平补位与有界队列、Join、提权、取消、僵尸 L1/L2 隔离、4 根自愈保险丝、JS 动态源单步宿主超时与沙盒零占槽 | SCHED-G（联合交付亦可） | 真实 UpdateTasks 消费者（注意避让 [#1226](https://github.com/komi-store/komi-store/pull/1226)）；同负载前后读数、Join 单次计数、扫描完起算冷却、差集补齐、有界队列高水位丢弃、租约绑协程与 2s 慢心跳兜底日志 | 进行中（`Stack [1/5]`（`8d78ce85a` / `b9e6c4aef` / `9d2f6437b`，AC8 1065ms→438ms）已建 Fork PR [#7](https://github.com/illumiat/komi-store/pull/7)；`Stack [2/5]`（`8139c3c83` / `8dbe21816` / `d1185162a`）补齐跨源公平补位、有界队列与 JS 动态源单步超时/零占槽挂钩并通过 442/442 新鲜单测与 R1..R8 独立复核，已建 Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)；均仅托管个人 Fork，未开上游 PR）/ @illumiat / Fork [#7](https://github.com/illumiat/komi-store/pull/7), [#8](https://github.com/illumiat/komi-store/pull/8)（[叠栈规程](stack-management.md)） |
| SCHED-M | 浏览元数据：Home/Search/Starred 等迁入 Gateway | SCHED-G | 入口清单与统一准入证据 | 进行中（`Stack [3/5]` Fork PR [#9](https://github.com/illumiat/komi-store/pull/9) @ `12df48232` 已完成全部 15 个浏览/详情/辅助仓库经 `GatewayNetworkRunner` 接入四池、准确 6 信号、`Replace` 真取消 vs `Join` 单飞与 `AuthRequired`/`CooldownActive` 反向状态通知，869/869 新鲜单测 + `S3-1..S3-7` 通过；仅托管 Fork 未开上游 PR） / @illumiat / Fork [#9](https://github.com/illumiat/komi-store/pull/9) |
| SCHED-SCENE | 调度 / 页面接线：三阶段 demand、同档公平、焦点不参与、可逆动作合并与失效撤销 | SCHED-K | 双场景快滚、Join 提权、A→B→C→B→A、分栏/弹窗、旋转、快速往返不重复取消重启、共享工作不误停 | 进行中（`Stack [4/5]` Fork PR [#10](https://github.com/illumiat/komi-store/pull/10) @ `fbcd76129` 已落地 `SceneRegistry` 四态票据、`AdaptiveDetailPane` 精准断流与 `packageName` 保真、保活 Tab `dirty` 禁偷跑、弹窗探测取消 vs `WriteSubmissionRunner` 写保护，886/886 新鲜单测 + `S4-1..S4-5` 通过；仅托管 Fork 未开上游 PR） / @illumiat / Fork [#10](https://github.com/illumiat/komi-store/pull/10) |
| SCHED-DETAILS-PRE | Details 首屏体验补丁：header / release window 先发布；**与 `SCHED-SCENE` 收敛后以完成态交付** | 独立；栈在 #1218 / 调度栈之上 | 设备/夹具上的重叠、取消与旧结果测试；与 `SceneRegistry` 单一收敛、`/releases/latest` 接网关 `SoftGlitch` 线级单测与分字段就绪 | 进行中（阶段 0 已在 5 层调度栈之上完成 `#1308` 正式完成态 + `#1218` 延迟开关，开立 Fork PR [#13](https://github.com/illumiat/komi-store/pull/13) @ `9c4027c3a`，473/473 新鲜单测 + 0 new Lint + 16/16 stability + `P0-1..P0-5` FINAL PASS；上游 Draft [#1308](https://github.com/komi-store/komi-store/pull/1308) 暂未推送） / @illumiat / Fork [#13](https://github.com/illumiat/komi-store/pull/13)（关联上游 [#1308](https://github.com/komi-store/komi-store/pull/1308)） |
| SCHED-R | 资源目录：schema/profile 校验、生成 Kotlin 常量和文档 | — | CI 校验、生成物一致性、场景登记示例 | 未核实 / 待认领 / — |
| SCHED-S | 启动 / DB：按用户结果初始化、定向恢复、重复扫描单飞、真实依赖、短事务 | — | 冷启动重复扫描基线、下载/安装工单先恢复、默认扫描提档、DB 未就绪不伪空、独立请求不受阻 | 未核实 / 待认领 / — |
| SCHED-B0 | 下载宿主：FGS 与通知归属、单飞和降级（开工前对照本地探索树 `komi-store-pr2`） | — | 启动超时及关闭通知权限时的正式版事件与验证 | 进行中（应用级下载宿主统一归属含 `Details` 外部安装器/AppManager 脱钩 `SceneTicket`、同文件 key L1/L2 僵尸锁与取消双向断流已落地于 `Stack [5/5]` Fork PR [#12](https://github.com/illumiat/komi-store/pull/12) @ `f05423fd7`；仅托管 Fork 未开上游 PR） / @illumiat / Fork [#12](https://github.com/illumiat/komi-store/pull/12) |
| SCHED-B | 用户下载：Gateway 接线、字节/hash/安装阶段、持久化与续传、存储空间预检（Android `StorageManager` / Desktop `FileStore`）、Windows 文件锁退避、预留自定义下载路径（[#881](https://github.com/komi-store/komi-store/issues/881)） | SCHED-B0、SCHED-G；开工前核对 [#1284](https://github.com/komi-store/komi-store/pull/1284) 与本地 `komi-perf-throttle` | 中断续传（桌面关窗刷盘）、取消后释放、Windows 占锁退避、空间差额预检、路径快照 `targetDirSnapshot` 隔离、digest 校验及恢复日志 | 进行中（`Stack [5/5]` Fork PR [#12](https://github.com/illumiat/komi-store/pull/12) @ `f05423fd7` 已完整落地双端 `BulkTransfer` 网关接入与 302 CDN 换桶隔离、流关立还租约、三档停滞看门狗 `10s/1.5s/0s`、桌面 `<=500ms` 关窗刷盘、`#881` `DownloadTargetResolver` & `targetDirSnapshot`、四平台剩余差额空间预检与 Windows `100/300/800ms` 占锁改名退避，经 895/895 + 终验 457/457 新鲜单测、0 new Lint 与 `S5-1..S5-6` 独立复核通过；仅托管 Fork 未开上游 PR） / @illumiat / Fork [#12](https://github.com/illumiat/komi-store/pull/12) |
| SCHED-AU | 自动更新：接入共享 BulkTransfer 仲裁并保留 WorkManager 前台机制；canonical key/digest 独立修复作为已有前置证据，不重复交付 | 独立修复已完成；共享仲裁依赖 SCHED-B | 观察中的自动/手动按相同场景规则分档，未观察自动更新下一 asset 让路，当前 asset 不强停，恢复与 digest 校验 | 进行中（`Stack [5/5]` Fork PR [#12](https://github.com/illumiat/komi-store/pull/12) @ `f05423fd7` 已落地 `AutoUpdateWorker` 接入 `SpareCapacityOnly`/`BulkTransfer` 共享网关、不腰斩当前 asset 的下一 asset 前让路 `AutoUpdateForegroundYieldPolicy` 与 `#1288` digest 失败删坏文件加固，43/43 Robolectric `testAndroidHostTest` + `AutoUpdateForegroundYieldTest` 全绿；仅托管 Fork 未开上游 PR） / @illumiat / Fork [#12](https://github.com/illumiat/komi-store/pull/12) |
| SCHED-C | 浏览缓存：统一磁盘池、用户容量与 LRU、刷新与 freshness 分离、Coil 磁盘层切换 | 网络集成依赖 SCHED-G | 上限、后台 304 不续 LRU、关闭后完整提交/部分不命中、崩溃恢复和清理不碰下载 | 未核实 / 待认领 / — |
| SCHED-U0 | UI：最终 APK 测量与插桩基线 | — | 可复测的 Perfetto/帧分布及设备、构建信息 | 未核实 / 待认领 / — |
| SCHED-U1 | UI：应用图标异步读取与 Apps 增量派生（原 PR-I0 / PR-U1；开工前核对 [#1311](https://github.com/komi-store/komi-store/pull/1311) 与本地 `komi-perf-icon`） | SCHED-U0（效果验收） | 同场景 A/B、主线程读取与重算次数对比 | 进行中（`AppsListDeriver` 后台派生与 `CoalescedProgressFlow` 合批已落地于 Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)；Android 图标后台 `targetPx` 解码 + `AppIconLruCache` 128/16MB 已落地于 Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)；待真机 Perfetto 实测） / @illumiat / Fork [#9](https://github.com/illumiat/komi-store/pull/9), [#10](https://github.com/illumiat/komi-store/pull/10) |
| SCHED-U2 | 图像：贡献者头像与 Markdown 管线（原 PR-A / PR-U2） | SCHED-U0；网络接线依赖 SCHED-G，不等完整内核 | 同 URL 去重、100+ 头像并发与首屏数据 | 进行中（Markdown 图片并发探测已落地于 Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)；Coil `SingletonImageLoader` 接入 `CoilHttpClientProvider` (`MediaProbePool` 尾流/视口释槽) + 3 路解码限流 + `Main.kt` 头像 `dispose()` 已落地于 Fork PR [#10](https://github.com/illumiat/komi-store/pull/10)） / @illumiat / Fork [#8](https://github.com/illumiat/komi-store/pull/8), [#10](https://github.com/illumiat/komi-store/pull/10) |
| SCHED-U3 | UI：按测量结果决定 Coil / Lazy 调优（原 PR-I1 / PR-U3） | SCHED-U0、SCHED-U2 | 同负载有收益才实施；否则记下证据并关闭 | 未核实 / 待认领 / — |
| SCHED-U4 | UI：固化可重复的帧性能回归闸门 | SCHED-U0 | 基准运行入口和可比较的结果 | 未核实 / 待认领 / — |
| SCHED-SETTINGS | 设置导航：只改「我的 → 调整」下属页面，入口及页面改名为「设置」；见 [设置导航方案](settings-navigation-plan.md) | 盘点现有「调整」选项 | 分类与索引可达，偏好值及默认行为不变，「我的」除入口改名外不动 | 待开工 / 待认领 / — |
| SCHED-EGRESS | 网络：核对剩余出网入口，迁移 JS 源、镜像等未覆盖路径，收敛兼容降级入口 | SCHED-G；涉及已分配入口时核对对应交付项 | 全出口清单、无裸网络入口的 CI 检查及兼容路径记录 | 进行中（`Stack [2/5..5/5]` Fork PR [#8](https://github.com/illumiat/komi-store/pull/8)/[#9](https://github.com/illumiat/komi-store/pull/9)/[#10](https://github.com/illumiat/komi-store/pull/10)/[#12](https://github.com/illumiat/komi-store/pull/12) 已完成全部浏览/详情/辅助仓库、Coil、双平台下载器、外部安装器/AppManager 与 `DefaultAssetSourceRefetcher` 入口全量接入网关，并由 `:konsist-test` `NetworkClientRulesTest`（4/4 PASS）永久封口） / @illumiat / Fork [#8](https://github.com/illumiat/komi-store/pull/8), [#9](https://github.com/illumiat/komi-store/pull/9), [#10](https://github.com/illumiat/komi-store/pull/10), [#12](https://github.com/illumiat/komi-store/pull/12) |
| SCHED-REFRESH-FRESHNESS | Details Refresh / Library 扫描：统一 source+fetchedAt、单调防回退、重复 Refresh 合并与扫描结束后起算冷却、未登录直连明示 `AuthRequired` | SCHED-G；核对 [#1288](https://github.com/komi-store/komi-store/pull/1288) 与 [#1309](https://github.com/komi-store/komi-store/pull/1309) | direct 旧结果不覆盖、direct Join/结束后短窗冷却、强制刷新额度限制、成功/空/不兼容/失败/未登录可区分 | 进行中（`Details` 手动 `refresh()` `userInitiated=true` + 4s 终态后冷却与 `AuthRequired`/`CooldownActive` 反向横幅已落地于 Fork PR [#9](https://github.com/illumiat/komi-store/pull/9)） / @illumiat / Fork [#9](https://github.com/illumiat/komi-store/pull/9)（关联 [#1309](https://github.com/komi-store/komi-store/pull/1309)） |

## 既有 PR 的诊断补齐

来源编号对应 [既有三层提交记录](2026-12-01-update-label-after-install.md#最终上游状态)。来源 PR 不等于补齐 PR；这些行只跟踪补齐工作，不改原 PR 状态。补齐走原分支还是跟进 PR，在核实当前状态后决定。具体事件与验收见 [诊断事件契约](diagnostics-contract.md)。

| 编号 | 归属 / 交付范围 | 前置 | 交付证据 | 状态 / 负责人 / 补齐 PR |
|---|---|---|---|---|
| SCHED-OBS | 独立日志模块：统一上报、等级策略、脱敏、容量与轮转、逐行编码、同源查看/导出；接管旧日志入口（承接一切兜底必先写 `WARN/ERROR` 事件，满盘内存隔离防反炸） | — | 默认 WARN/ERROR、临时采集到期；总容量默认 4 MB 且可调，活动+归档共同计量；单文件轮转、分级淘汰、快照头/条目/尾、legacy 与紧凑记录同源解码、故障隔离 | 进行中（已开远端 PR，待与契约逐项核对验收） / @illumiat / [#1305](https://github.com/komi-store/komi-store/pull/1305) |
| SCHED-OBS-DB | DB（来源 #1287）：事务结果及实际涉及的迁移边界 | SCHED-OBS | 提交、未写入、回滚可区分 | 待开工 / 待认领 / — |
| SCHED-OBS-MAIN | Main（来源 #1288）：判定理由及应用结果 | SCHED-OBS | 同 tag 同摘要与摘要变化的事件链 | 待开工 / 待认领 / — |
| SCHED-OBS-UI | UI（来源 #1295）：状态发布及跨层关联 | SCHED-OBS；联验依赖 DB/Main 补点 | 正式版诊断包能追到发布结果，旧结果不冒充新状态 | 待开工 / 待认领 / — |

同一个 PR 若确实交付多个编号，可在相关行引用同一链接，但每行独立核对验收。上述三层补齐完成不等于调度迁移完成。

`#1308` 是 Details 页面级先行补丁，栈在 `#1218` 的 `feat/detail-deferred-sections` 之上，仍是草稿，不能作为调度层已接入的证据。若它先合并，后续 `SCHED-SCENE` 必须把 `ReleaseWindowGate`、页面 generation 和 token 的职责迁入具名操作 / SceneSession，不能在新层再叠一套页面 gate。合并前先验证：header 已发布但 README/stats 尚未完成时，Refresh、收藏和星标不能被静默吞掉；取消只代表请求撤销，不能当作底层已经停止。

## 评审发现的现存正确性 bug

这些不是调度设计交付，先独立复现和修复，不混入调度迁移 PR。AutoUpdate 已有独立复现与修复证据；另两项来源为评审口述，尚未在本工作区复现。

| 编号 | 问题 | 影响 | 状态 |
|---|---|---|---|
| SCHED-BUG-CACHE-CLEAR | 清除缓存会删除正在进行的下载（已定位代码根因：`CacheRepositoryImpl.clearCache()` 调用 `FileLocationsProvider.clearCacheFiles()` 对 `appDownloadsDir`/`userDownloadsDir` 执行 `deleteDirectoryContents` 整目录删除；接入 [#881](https://github.com/komi-store/komi-store/issues/881) 自定义路径前后均严禁整目录清空下载路径） | 下载文件/进度丢失，工单可能指向已删 `.part`；自定义路径下甚至会误删用户私人目录 | 已复现并独立修复（`Flat-1` `fix/sched-cache-clear-preserve-downloads` @ `4d1e02f81dd959555247404e84b8fa11ac7fd319`，`CacheClearPreservesDownloadsTest` 3/3 + `:core:data:jvmTest` 142/142 + `:konsist-test:test` 20/20 新鲜通过，已开个人 Fork PR [#6](https://github.com/illumiat/komi-store/pull/6)，0 文件冲突；未推 `origin`/未标已交付） / @illumiat |
| SCHED-BUG-DL-CAP-RACE | 下载上限竞态（开工前核对本地探索树 `komi-store-pr1` `fix/download-slot-gate`） | 可能超并发、槽位/许可计数不一致 | 已复现并独立修复（`Flat-2` `fix/sched-bug-dl-cap-race` @ `8fa54d9fa8de2e9e79255bb53a53871fd05a4228`，原子 `Semaphore(3)` 仅包下载校验段 + `LAZY` 先登记 + `onlyId` 隔离，撤回必红 20/20 反证 + 163/163 新鲜单测 + `F2-1..F2-4` 0 阻断，已开个人 Fork PR [#11](https://github.com/illumiat/komi-store/pull/11)；未推 `origin`/未标已交付） / @illumiat |
| SCHED-BUG-AU-UNVALIDATED | 自动更新安装未验证的 APK | 安装错误/损坏构建，绕过 digest 校验 | 已复现并修复，已推送 #1288 的 `89dda8249e2babdbe9d894ecee51c8ff03ee2392`；改前红/改后绿及相关检查通过，未标已交付 |

修复时必须同时验证：清缓存与下载工单对账、并发上限原子性、安装前 digest/身份校验。

## 刷新新鲜度契约（设计方向已确认，实施未交付）

Details Refresh 与 Library 强制扫描写入同一份 update state。唯一交付归属见上方 `SCHED-REFRESH-FRESHNESS` 行，本节只保留契约摘要，不另建任务。设计方向已统一为所有来源共用的单调防回退门控：direct 源站也不能覆盖较新状态；内容新旧看原始时间、版本或 digest，`fetchedAt` 只表示观测时间。实施与数值仍未冻结：

```text
手动扫描 = direct-only + fetchedAt；在途 Join、短窗合并，强制刷新仍受额度约束
自动扫描 = 允许 cache/backend，但必须同结构标记来源
写入 = 所有来源统一单调门控 + revision CAS + publishedAt 防回退
```

详见 [刷新新鲜度契约](2026-12-05-refresh-freshness-contract.md)。交付编号为 `SCHED-REFRESH-FRESHNESS`，唯一归属见交付清单。
