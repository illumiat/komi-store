# Komi Store 并行调度设计索引

状态：内部设计提案。本次由 v5 拆分，不改变产品代码或已确认设计，不代表评审批准或实施完成。  
新接手先读：[调度工作交接](scheduling-handoff.md)。

## 总体约束

- **为什么改造（现实痛点与矛盾）**：旧实现中“全局串行/静态分批 + 各自为战的 `Semaphore`/协程”同时制造了两端失控——一端是库更新检查、详情加载、图片和下载互相阻塞甚至拖慢主线程，另一端是盲目放开并发后立刻打爆 GitHub 60 次/小时与二级限流、页面退出后后台继续空转请求，甚至破坏 Room 单写与安装包落盘的原子性。
- **不可违背的总体方向**：不重造第二套持久化队列或替代 Coil/Room/WorkManager 底座，而是围绕“用户当前可见目标 + 业务承诺 + 真实资源归属”组织有界并行；文中各项具体预算、冷却和窗口阈值均属按模块实测可调的初版参数，不设全仓死数值。
- 用具名操作协调任务，按用户当前目标、业务承诺和实际资源归属调度，不设全局 FIFO 或通用 lambda 提交器。焦点不参与调度；页面使用可见、不可见可返回、停放三个阶段，关闭是终止事件。保留 Coil、Room、WorkManager 与系统安装器各自的职责。
- 设计取舍依次保护正确性与可恢复性、用户明确动作、可见等待，再优化吞吐、同级公平与后台/预取。这不是请求排队顺序；请求按[三档准入](scheduling-scene.md#53-网络取数与下载的三档准入)执行，不能突破网络硬限制。
- 主线程只负责 UI 状态与渲染，独立任务能并行，同包安装链和领域提交保持必要顺序。用确定性测试、运行诊断和实测验证，不在没有基线时承诺固定并发或流畅度提升。
- 改造按模块切小提交，按真实用户场景验收；先查调用链与实际依赖，再同批改行为、接入、取消和测试。不先全仓贴标签。客户端出网接入进度与模块调度迁移分开跟踪。

不新增持久化调度队列或通用重试框架；DB 与 WorkManager 仍是恢复事实源。首版不为无消费者的资源建抽象，也不改变 `UpdateVerdict`、UpdateStore CAS 或 pending install 的证明语义。

## 现行规范

| 要解决什么 | 到哪里看 |
|---|---|
| 非理想环境下沉、三道窄门机械指令、跨平台适配、自愈兜底与自定义下载路径预留 | [非理想环境下沉与机械指令契约](scheduling-mechanical-contracts.md) |
| 具名操作、任务结果、去重、准入顺序、双向取消、更新与 DB | [调度内核](scheduling-kernel.md) |
| 可见优先级、公平、三档准入、页面降级/停放/关闭 | [页面需求与可见保护](scheduling-scene.md) |
| 应用出网、额度组、冷却、跳转与配置上限 | [网络出口与预算](scheduling-network.md) |
| 下载阶段、续传和校验、下载宿主、FGS 与通知 | [下载执行与恢复](scheduling-download.md) |
| 浏览缓存、留存和新鲜度、清理和离页竞态 | [浏览缓存](2026-12-03-browsing-cache.md) · [资源目录 schema](2026-12-01-resource-catalog-schema-v1.md) |
| 图片、快滚、启动首帧 | [图片、快滚与启动](scheduling-ui-startup.md) · [UI 专项计划](2026-12-03-ui-responsiveness-plan.md) |
| 诊断、硬不变量、测试和性能对照 | [验证与验收](scheduling-verification.md) · [诊断事件契约](diagnostics-contract.md) · [诊断管理](2026-12-04-diagnostics-management-plan.md) |
| Refresh 与单调新鲜度 | [刷新新鲜度契约](2026-12-05-refresh-freshness-contract.md) |
| JS 调度声明与宿主边界 | [JS 交接契约](js-handoff-contract.md) · [资源目录 schema](2026-12-01-resource-catalog-schema-v1.md) |

## 五项评审追溯

| 评审问题 | 现行规则 | 验收证据 |
|---|---|---|
| 许可归属 | [准入顺序](scheduling-kernel.md#41-准入顺序) | [确定性测试](scheduling-verification.md#101-resourcecontroller-与具名操作)：拒绝回滚本地槽，资源确认释放后单独归还 |
| 可见等待 vs. 吞吐（C30） | [可见保留](scheduling-scene.md#52-可见保留) | [模块分档验收](scheduling-scene.md#模块验收怎么证明分档有效)：验证借用归还时间及同负载等待 |
| 用户动作与优先级迁移 | [三档准入](scheduling-scene.md#53-网络取数与下载的三档准入) · [未迁移语义](scheduling-kernel.md#37-未接入调度器的任务是什么语义) | [模块分档验收](scheduling-scene.md#模块验收怎么证明分档有效)：独立前台工作并行，普通下载不无故等待，旧入口不被误降级 |
| 何时算离开页面 | [页面三阶段与关闭事件](scheduling-scene.md#76-页面三阶段与关闭事件sched-scene) | 同节导航往返、分栏、配置重建、共享工作与下载用例 |
| 停止迟迟未确认 | [停止与超时](scheduling-kernel.md#取消停止与超时sched-k) | [确定性测试](scheduling-verification.md#101-resourcecontroller-与具名操作)：未确认不报终态，未释放的资源不被接手 |

## 迁移与历史

- 进度只看[调度改造 PR 台账](scheduling-pr-tracker.md)。按实际依赖切分，不强制堆成一条长栈；[基线、交付范围与待实测项](scheduling-rollout.md)保留技术说明。可见等待预算、保留位借用条件与页面停放阈值由各模块实测，不设全仓固定值。
- [设计决策记录](2026-12-04-scheduling-decisions.md)解释为什么；[中文原评审](2026-12-06-scheduling-architecture-review.md)与 [English review draft](2026-12-06-scheduling-architecture-review.en.md)保留原编号与历史，不作为现行实施依据。
- [评审回复](scheduling-review-response.md)汇总本轮答复与证据入口。AutoUpdate 未验证 APK 已有独立修复证据，另两个产品问题仍待独立复现与修复；交付状态只以台账为准。

## 修订沿革

- v1 → v2：取消通用提交器与虚构 readiness，收窄为具名操作。
- v2 → v3：明确 Join、窗口检查与用户选定结果的边界，删除无法证明的安装不变量。
- v3 → v4：补下载宿主、FGS 降级与平台适配。
- v4 → v5：FGS 改为 best-effort，明确断点续传与下载模块归属。
- v5 内部整理：保留旧章节号便于对照，现行规则分散到上表各自归属的规范中。
- v6 非理想下沉与机械指令细化（2026-12-10）：新增[机械指令契约](scheduling-mechanical-contracts.md)，落地三道窄门指令集、控制面 `ControlPool(Auth)` 隔离、零加权三态通道闸门与捎带恢复、粘性选路、外部时间校准双钳制、四大平台（Android/Windows/Linux/macOS）底层适配、带日志自愈兜底及自定义下载路径（#881）预留边界。
