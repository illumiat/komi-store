# Komi Store 调度层架构契约（评审稿）

状态：评审稿，未批准，不修改产品代码。  
用途：把已确认的边界、状态、失败语义和验收集中到一份可逐条点评的文档。  
现行规范见[设计索引](2026-12-01-parallel-scheduling-design.md)，本稿保留历史；本轮答复另见[评审回复](scheduling-review-response.md)。  
English: [Scheduling Architecture Contract (Review Draft)](2026-12-06-scheduling-architecture-review.en.md).

## 本轮核对说明

下方保留原评审条款与提问编号，供追溯，不代表最新规则。涉及本轮五项答复时，以现行规范中的 [任务结果与停止](scheduling-kernel.md#32-共用-taskhandle-与结果契约)、[准入顺序](scheduling-kernel.md#41-准入顺序)、[可见保留及三档准入](scheduling-scene.md#52-可见保留)与[页面三阶段与关闭事件](scheduling-scene.md#76-页面三阶段与关闭事件sched-scene)为准。下文关于空闲一律可借、正式版缺上下文一律最低、停止超时保留全部许可的表述均已被这些规则取代。

本轮补充修订另见[现行设计决策 D22–D31](2026-12-04-scheduling-decisions.md#d22d31现行设计决策)：公开 cancel 只登记停止意图、焦点不参与、页面三阶段与关闭事件、镜像独立测量与 networkGeneration、全来源单调防回退、启动定向恢复、UI 结果投影及逐行紧凑诊断。C1–C30 与 R1–R8 的原编号保持不变；这些修订不表示原评审已同意。AutoUpdate 未验证 APK 的独立修复证据见 #1288 提交 `89dda8249e2babdbe9d894ecee51c8ff03ee2392`，另两项仍待复现。

## 0. 评审说明

请按 `C` 编号批注契约，按 `R` 编号回答开放问题。重点看：

```text
边界是否重叠
状态机是否有洞
失败/取消是否可恢复
是否可测试
迁移顺序是否会造成两套调度器
```

本稿不重新讨论已确认的目标，只检查它们是否被准确表达。具体并发数、超时值和保留容量不在本稿冻结，属于实测参数。

## 1. 一句话目标

调度层不是把所有任务塞进一个全局队列，而是让页面意图、执行资源和生命周期各自有明确 owner，在资源有限时同时保住正确性、用户明确动作和可见内容。

```text
页面说“我现在需要什么”
调度器决定“此刻能不能做、先做谁”
执行者负责“真的做，并在停止时真正停下”
```

```text
SceneSession
  demand(WorkKey, level)
        |
        v
Coordinator: 需求 / 公平 / 准入 / 取消
        |
        +--> NamedOperation
        |       |
        |       v
        |   NetworkGateway --> host / mirror
        |
        +--> DownloadExecutionHost --> FGS / notification
        |
        +--> BrowsingCache --> disk
```

## 2. 设计理念与冲突优先级

### 2.1 原则

```text
P1 正确性高于连续性
P2 执行者拥有生命周期
P3 统一网络出口，不统一全局队列
P4 吞吐优先，但不饿死可见内容
P5 缓存淘汰、内容新鲜度、页面刷新分开
P6 生命周期动作分开，不做统一“注销”
```

### 2.2 冲突时

```text
正确性与可恢复性
-> 用户明确动作
-> 吞吐
-> 可见内容不饿死
-> 场景公平
-> 后台/预取
```

## 3. 领域模型

| 概念 | 含义 | 不是什么 |
|---|---|---|
| `SceneSession` | 一次页面访问的生命周期 | 不是资源身份，不是缓存 key |
| `SceneDemand` | 页面登记“我需要某个资源，优先级是多少” | 不是启动命令，不携带任意 lambda |
| `WorkKey` | 稳定资源身份，用于去重和 Join | 不是页面 URL、文件路径或界面实例 |
| `NamedOperation` | `UpdateTasks` / `DownloadTasks` 等具名操作 | 不是通用 `submit(spec, lambda)` |
| `WorkContext` | 谁发起、属于哪个操作、优先级和因果关联 | 不是可选调试字段 |
| `TrafficClass` | `BrowsingText` / `BrowsingImage` / `BulkTransfer` | 不是 repo host |
| `ResourceLease` | 对某个执行预算的持有许可 | 不是协程本身，不随 await 取消自动释放 |
| `BrowsingCache` | UI 可见浏览资源的独立磁盘缓存 | 不是 APK/用户文件存储 |

### C1：只提供具名操作

所有会产生共享资源、跨页面生命周期或可取消工作的入口必须是具名操作。禁止调用方提交任意 suspend lambda 让调度器执行。

```text
允许：UpdateTasks.checkWindow(packageName)
允许：DownloadTasks.enqueue(request)
禁止：Schedule.submit(spec, scope) { ... }
```

**失败语义**：无法证明资源、host、取消方式和 owner 的入口，不能进入调度层。

### C2：SceneDemand 只表达优先级

页面登记 `WorkKey` 和需求等级，不直接启动工作。真正加载由具名操作提交。

```text
Critical / Visible / Prefetch / Background
```

`focused` 不是资源的默认等级。焦点只提升用户直接动作，不提升该页面所有资源。

**失败语义**：页面只能撤销自己的 demand，不能直接取消别的页面仍需要的共享操作。

## 4. 页面生命周期契约

### C3：WorkKey 是资源身份，SceneSession 是访问身份

同一个 `WorkKey` 可以被多个页面登记；缓存和网络去重按 `WorkKey`，页面状态和 generation 按 `SceneSession`。

```text
页面 A 退出，不等于资源取消
页面 A 重进，是新 SceneSession，不是旧页面复活
```

### C4：关闭页面只撤销 demand

`SceneSession.close()` 必须幂等，撤销该 session 的 demand 和等待，不删除缓存，不取消仍有其他有效 demand 的操作。

```text
close()
-> 撤销本 session 的 demand
-> detach 本 session 的等待
-> 协调器重算剩余需求
-> 不阻塞 UI，清理在后台完成
```

### C5：完成、未完成和离页的竞态

| 时点 | 结果 |
|---|---|
| 内容完整并校验通过，且资源有 `cacheProfile` | 立即登记缓存提交；页面退出不撤销提交 |
| 内容完整但资源无 `cacheProfile` | 只发布给页面；离页后不再持有 |
| 未完整接收 / 校验失败 / 被中止 | 撤销 demand；无人需要时取消；不写部分缓存 |
| 页面关闭先于完成 | 取消未完成工作，旧结果不得发布 |
| 完成先于页面关闭 | 缓存提交继续，页面只 detach |
| 另一个页面仍需要同一个 WorkKey | 不因当前页面退出而取消 |

完成和关闭只能有一个线性化结果。不能出现“字节已完成但被页面退出丢掉”，也不能出现“请求已取消却留下可命中的半截条目”。

### C6：用户下载不属于页面生命周期

用户明确受理的 APK/大文件下载由下载操作持有：

```text
页面退出 -> 下载继续
进程被杀 -> Interrupted，保留进度
下次启动 -> 按 Range / digest 恢复
```

页面关闭、切后台、通知权限关闭都不取消下载。只有用户显式 `cancel` 才取消。

## 5. 调度、准入与公平

### C7：一次准入检查所有适用预算

```text
effective cap = min(global, host, credential, trafficClass, source)
```

一次准入必须原子检查并登记所有适用桶，不能只取一条路径的 `min`。例如全局 4、两个 host 各 3，合计仍不得超过 4。

- 并发许可在请求体结束、关闭或确认取消后释放。
- 请求窗口用量按时间推进，不因并发许可释放而退回。
- 配置只能收紧或声明上限，不能绕过上游冷却。

### C8：公平按准入机会，不按字节平分

同一有效需求级别下：

```text
可见场景之间等权轮转
每次成功准入记一份
场景内按提交顺序选可准入候选
共享工作只执行一次，记给本轮选中它的场景
冷却/不可准入跳过，不扣份，也不积攒补偿额度
```

首版保证的是准入机会，不保证不同大小的任务得到完全相同的执行时间。焦点只提升直接用户动作，不提升普通可见资源。

可见保留按瓶颈配置 `reserveForVisible`，保留执行/网络名额而不是空队列。没有可见需求时后台可以借用；可见需求出现后只在下一轮准入收回。`cap=1` 时没有可保留的并行名额，有可见需求就不启动后台；不能用一个全局固定值覆盖所有 host 和本地槽。

### C9：过载必须有界

- 先去重，再限制唯一待处理工作数。
- readiness 等待、执行排队、重试等待和网络冷却都不得无界。
- 批量操作按可用容量分批展开，不能为全量输入一次性创建子任务。
- 页面提交最新视口快照，合并中间变化；过时预取不能在资源恢复后复活。
- 满载时先撤销失效预取；仍无法受理时返回可识别的过载结果。
- 已受理的用户下载保留持久状态，不能作为淘汰项。

### C10：取消、停止和超时

| 事件 | 结果 |
|---|---|
| 等待者离开，仍有其他 demand/owner | 只 detach，按剩余需求重排 |
| 排队取消先于准入 | 原子移出，不启动，不占许可 |
| 准入先于取消 | 进入 `Stopping`，撤销普通结果提交资格，向底层发一次停止请求 |
| `Stopping` 收到同 key 请求 | 不 Join 正在停止的执行；合并为有界候选，停完后重新准入 |
| 底层确认停止并清理完成 | 归还许可，发布终态 |
| 停止确认超时 | 返回 `StopTimedOut`；任务仍是 `Stopping`，保留许可和 key，记录 `WARN`，不得伪装成已取消完成或另起同 key 执行 |

`stopConfirmTimeoutMs` 从登记停止请求起计时，重复取消不重置。UI 等待期限、任务运行超时、停止确认超时是三件事，不共用一个值。具体毫秒数按平台适配器实测。

### C11：重试和冷却只有一个 owner

```text
Gateway：网络冷却、请求窗口、是否允许再次出网
NamedOperation：是否重试、重试几次、业务上是否可重试
WorkManager：后台恢复和系统重试
```

不能层层重试。冷却或退避期间不持有执行许可；再次调度时重新检查 owner、最新 demand 和预算。被单一 host 阻塞的候选不能阻塞其他合格候选。

## 6. NetworkGateway 契约

### C12：所有网络出口统一

Ktor API、Coil Fetcher、下载器、JS source、镜像和重定向后的实际请求都必须经过 `NetworkGateway`。

- Coil 保留内存 Bitmap、decode 和请求生命周期；关闭或旁路 Coil 磁盘缓存。
- 下载器不自行建立第二套 host 冷却。
- `unmanaged` 只是 Gateway 内的保守降级路径，不是绕过 Gateway 的出口。

### C13：多桶分离

```text
BrowsingText
BrowsingImage
BulkTransfer
```

图片预取不能占用 Core API 的保留额度；BulkTransfer 不能挤掉可见元数据；CDN 和 API 不混账。

### C14：缺少 WorkContext

| 构建 | 行为 |
|---|---|
| Debug | 直接失败，报告 host、method、脱敏 URL、调用方、缺失字段和修复入口 |
| Release | 归入 `unmanaged`，最低优先级，不占可见/CoreApi 保留额度，记录诊断，不崩溃 |

类型上不提供无 context 的重载，CI 阻止新的裸网络入口。

### C15：重定向、镜像和 429

- 重定向/镜像切换是新的出网尝试：结束上一跳并释放其并发许可，按实际目标重新准入。
- 不转带旧 host 的许可或请求计数资格。
- 429 按实际额度组暂停新请求，冷却结束才受控恢复；本地退避不能截短上游冷却。

## 7. 下载与前台服务

### C16：下载模块拥有下载器、通知和 FGS

```text
DownloadTasks
  对外提供 enqueue / cancel / state

DownloadExecutionHost
  下载模块内部 owner
  拥有下载队列、通知、前台服务、进度、停止

DownloadForegroundService
  Android 平台适配器
  立即 startForeground()
```

禁止回到 `notification-only guard` 或“执行在下层、通知在上层”的双状态结构。

### C17：FGS 是 best-effort

- 用户发起的下载不因切后台暂停。
- FGS 启动失败/超时不取消下载，不删除 `.part`；进入 `RunningBestEffort` 或 `Interrupted`。
- 进程被杀进入 `Interrupted`，依靠分片、Range、ETag/Last-Modified、digest 和启动 reconcile 恢复。
- 同一 session 只允许一次有效 start；超时/失败不连续重试形成三次启动。
- 通知权限关闭时仍尝试启动 FGS，UI 提示通知不可见；不能把权限拒绝当作下载失败。
- 不无限保活、不自动复活、不忽略 `onTimeout`。用户强停后下次启动恢复。

### C18：自动更新与用户下载

- `AutoUpdateWorker` 保留 WorkManager foreground，不重写其重试/恢复语义。
- 用户下载活跃时，新自动更新让路；已开始的自动更新不强行中断。
- 两者共享 `BulkTransfer` 额度，但不共享自建 FGS session。
- AutoUpdate 的 canonical key/digest 修复独立进行，修正后才接入共享仲裁。

## 8. 浏览缓存契约

### C19：BrowsingCache 独占磁盘

```text
BrowsingCache：编码字节、磁盘、容量、retention、freshness 元数据
Coil：内存 Bitmap、目标尺寸 decode、EXIF/动画、请求生命周期
Coil disk cache：关闭或旁路
```

一个总容量，Image/Text/Metadata 共用一个池，首版不设强制分类比例。清理 BrowsingCache 不触碰 APK、`.part`、安装文件。

### C20：retention 与 freshness 分离

```text
retention：还能留多久
freshness：内容还可不可信
eviction：空间不够时删谁
refresh：页面要求重新验证什么
```

- 实际命中读取或成功写入才刷新 `lastAccessedAt`；仅登记 demand 不续期。
- `304` 只更新 `lastValidatedAt`；`200` 更新内容和两个时间。
- 页面退出不延长、不删除；缓存按空闲期和容量自然淘汰。
- 容量淘汰独立于保留期；刚访问过的条目仍可能因容量被淘汰。
- 页面刷新不清空整个缓存；手动刷新只影响相关 key。

### C21：缓存身份和授权范围

`CacheKey` 包含规范化资源身份、表示变体和 schema 版本，不包含 sceneId/priority/刷新次数。账号或授权范围切换不读取旧作用域条目；只有可确认公开且表示变体匹配的内容才能跨范围复用。

## 9. 资源目录与配置

### C22：JSON catalog 是资源声明事实源

资源声明包含稳定 id、template、`networkProfile`、`cacheProfile`、freshness、cancellation、demand、owner、executor、storageClass，并生成 Kotlin 常量和文档。

命名规则：

```text
JSON lowerCamelCase
资源 id 点分隔 lowerCamelCase
section 复数
profile id 命名空间
美国英语，一个概念一个词
单位使用 Ms / Bytes / Count
```

### C23：配置只提供上限和初始值

```text
builtin defaults
-> provider profile
-> source/user override
-> runtime adaptive target
```

- 普通默认值可覆盖；硬限制只能收紧，同一维度多条限制全部生效。
- 同一层默认值冲突时拒绝该配置，不按文件顺序裁决。
- 候选配置整体校验后原子切换；失败保留上一份有效配置。
- 热更新只影响新 admission，不打断在途任务；到新上限以下前不再准入。
- 诊断显示配置版本、生效规则来源、cap、target 和降级原因。

### C24：资源声明不能执行任意代码

JS source 只能引用宿主模板和 profile，不能修改 traffic 语义、把 bulk 声明成 browsing、读取其他 source 的 credential 或注入任意 executor。

## 10. 诊断契约

### C25：独立日志模块，业务只上报

```text
业务模块 -> report(typedEvent)
-> DiagnosticReporter
-> 校验、脱敏、有界队列
-> 后台单写者追加轮转 JSONL
-> 用户查看/主动导出
```

日志模块拥有过滤、脱敏、缓存、记录、保留、查询和导出；业务模块不自行开文件、发网络或弹 UI。日志模块在 Room、调度、网络就绪前可用。

### C26：四级日志与默认门槛

```text
DEBUG：实现细节，定向排查
INFO：正常生命周期
WARN：可处理异常/降级
ERROR：终止失败/违反不变量
```

正式版默认只落盘 `WARN` / `ERROR`。用户可临时开启 `INFO` 或 `DEBUG`，到期恢复；不能追回已过滤事件。导出带采集等级和时间范围，避免把“低于门槛”误判为“没发生”。

### C27：事件可关联、可还原

每个事件带 `schemaVersion`、`event`、`severity`、`component`、`outcome`、`reasonCode`、`operationId`、必要的 `parentOperationId` / `attemptId`、`processSessionId`、时间/耗时和类型化 `data`。日志必须能回答：

```text
谁发起
卡在哪个阶段
为什么没继续
许可何时释放
最终结果
```

不记录账号、令牌、Cookie、完整 URL、请求/响应正文、SQL/绑定值、本地路径或未清洗异常文本。日志不得阻塞 UI/下载、延长事务或改变业务结果；丢失要记录计数和证据边界。

## 11. 验收与完成判据

### C28：硬不变量

```text
无无界队列、无无 owner 后台任务
排队取消的任务执行次数为 0
取消未确认停止前不释放许可
运行时 target 不超过 effective cap
所有网络出口有 WorkContext 或显式 unmanaged
页面退出不删除已加载缓存
未完成内容不写部分缓存
完成内容不因离页被丢弃
FGS 失败不判下载 Failed
同一 FGS session 不重复 start
```

### C29：必须覆盖的对抗场景

1. 双场景快滚并持续下载。
2. 冷启动 DB 未就绪，独立可见请求仍可运行。
3. 429 后切镜像并重新准入。
4. 任务运行中调低配置上限。
5. 页面关闭先于完成 / 完成先于关闭。
6. 取消后底层迟迟不确认停止。
7. 同 key 两个页面 Join，提权方先离开。
8. 旧 generation 的 304/200/失败晚到。
9. FGS 启动超时/通知权限关闭/进程被杀。
10. 日志拥塞、轮转、写失败和重启。

### C30：性能验收

用同一负载、同一设备、同一构建对比固定策略和自适应策略，报告：

```text
可见任务排队 p95
首帧/超帧/最长帧
无效请求与重复字节
429 次数
用户下载吞吐
```

超时或取消的可见请求单独计数，不能从样本剔除来缩短 p95。吞吐提升但可见等待变差，不算整体改善。

## 12. 迁移顺序与归属

| 编号 | 范围 | 依赖 | 备注 |
|---|---|---|---|
| `SCHED-D` | 文档索引与子规范拆分 | 本稿通过 | 主文档只留索引 |
| `SCHED-G` | NetworkGateway 多桶准入、冷却、配置、诊断 | 无 | 首个真实出网调用验证 |
| `SCHED-K` | 调度内核 + UpdateTasks 首个具名操作 | G（可联合） | Join、取消、门控、有界批量 |
| `SCHED-M` | Home/Search/Starred 元数据入口 | G | 不重复实现 UpdateTasks |
| `SCHED-SCENE` | 多场景 demand、轮转、视口升降级、离页 | K | 接管页面局部 gate |
| `SCHED-R` | 资源目录校验、生成常量和文档 | 无 | 先定 schema，不填死数值 |
| `SCHED-S` | 启动/DB 非阻塞与短事务 | 无 | 真实依赖，不做全局阶段屏障 |
| `SCHED-B0` | DownloadExecutionHost、FGS/通知收口 | 无 | 独立 correctness PR |
| `SCHED-B` | 用户下载 Gateway、阶段、断点续传 | B0、G | 不重写 AutoUpdate |
| `SCHED-AU` | AutoUpdate canonical/digest 修复，再接入仲裁 | 复用修复可独立 | 保留 WorkManager |
| `SCHED-C` | BrowsingCache 独立磁盘、容量、刷新/淘汰 | 网络集成依赖 G | Coil 只保留内存/decode |
| `SCHED-OBS` | 独立日志模块、查看/导出、旧入口迁移 | 无 | 与功能 PR 同批交付 |
| `SCHED-SETTINGS` | 设置子页面导航与「设置」改名 | 盘点现有选项 | 「我的」不动 |
| `SCHED-DETAILS-PRE` | Details 首屏体验补丁 #1308 | 独立 | 非阻塞，合并后迁入 SCENE |

`SCHED-DETAILS-PRE` 是页面局部先行补丁，不是第二套调度器。它先合并时必须由 `SCHED-SCENE` 接管 gate/token/generation，不能在新层继续叠加。

## 13. 开放评审问题

请按编号回答或批注。以下不是重新讨论目标，而是确认表达和迁移边界。

**R1. SceneSession API 形状**  
是否接受“页面持有 session，`close()` 只撤销 demand、不等待底层停止”的模型？是否需要显式 `visitId` 以便测试旧结果？

**R2. 取消超时**  
`StopTimedOut` 保留许可和 key、不另起同 key 执行的规则是否足够？超时后是否允许用户再次点击取消，还是只允许查看诊断？

**R3. 场景公平**  
首版按“成功准入次数”计份，是否可接受？是否需要按场景队列长度或等待时间加权？本稿不建议首版引入加权。

**R4. 缓存续期**  
实际读/写命中才滑动保留期、仅登记 demand 不续期，是否符合预期？是否需要“至少保留一段时间”的绝对期限？

**R5. 完成/离页竞态**  
“完成即提交缓存，离页只 detach；未完成取消且不写部分缓存”的线性化是否清楚？是否还有“刚好完成”的第三种结果？

**R6. AutoUpdate 让路**  
用户下载活跃时只阻止新自动更新批次，已开始的自动更新完成当前工作，是否足够？还是需要在用户下载开始时暂停自动更新的下一个 asset？

**R7. 缺 WorkContext**  
Debug 失败、Release 保守 unmanaged 的分界是否可接受？是否需要提供显式的开发开关来模拟 release 行为？

**R8. 文档拆分**  
是否接受主文档只做索引、`kernel` / `scene-demand` / `network-gateway` / `download-foreground` / `cache-freshness` 各自成文？本稿通过后拆文档；英文版保持 `C` / `R` 编号对照。

## 14. 本稿明确不做

```text
不实现通用 suspend lambda 提交器
不做全局 FIFO 或全局 Semaphore
不把网络、下载、缓存塞进同一个状态机
不把页面 gate 当成调度层
不用无限保活对抗 Android
不承诺所有参数在文档阶段定稿
不把设计文档、实现和旧 PR 混成一个提交
```

## 15. 审阅后的下一步

1. 逐条处理 `C` 批注和 `R` 回答。
2. 把确认结果回写决策记录，冻结本稿为索引版。
3. 拆出子规范，保留本文作为架构总览。
4. 维护英文版，并保持 `C` / `R` 编号与中文版一致，便于对照评审。
