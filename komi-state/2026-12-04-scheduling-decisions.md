# 调度层设计决策记录

状态：已确认决策汇总，附带待定项。
用途：记录为什么这样设计、拒绝了什么替代方案、会产生什么后果。
关联：[并行调度设计索引](2026-12-01-parallel-scheduling-design.md)。

## 1. 设计理念

调度层不是为了“所有任务都走同一个队列”，而是为了在资源有限时同时保住三件事：

```text
正确性
用户明确动作
用户可见内容不被饿死
```

在此基础上尽量提高吞吐。不是平均主义，也不是优先级至上。

### 原则 P1：正确性高于连续性

```text
不丢状态
不重复下载
不写坏文件
不假装完成
```

FGS、后台保活、进程存活都只是提高连续性概率，不是正确性来源。进程被杀后依靠切片、断点续传和启动 reconcile 恢复。

### 原则 P2：执行者拥有生命周期

```text
谁执行长任务，谁持有前台服务
谁拥有网络出口，谁管理额度和冷却
谁消费缓存，谁声明内容新鲜度
```

避免出现“执行在下层、通知在上层”的 notification-only guard。

### 原则 P3：统一出口，不统一队列

```text
网络请求统一经 NetworkGateway
但不同 host / credential / trafficClass 有独立额度和冷却
```

统一的是准入和记账，不是所有请求排成一个全局 FIFO。

### 原则 P4：可见不饿死是硬约束，吞吐在约束内优化

```text
在可见等待预算内利用空余容量
有竞争时在每个瓶颈保留可见名额
后台/预取只有能在可见等待预算内归还时才可借用保留名额
不抢占已经在执行的普通工作
公平轮转只在竞争时启用
```

### 原则 P5：淘汰与刷新分离

```text
容量淘汰：空间不够时删谁
内容新鲜度：内容还可不可信
页面刷新：页面要求重新验证什么
网络冷却：现在能不能发请求
```

四者不能共用一个 TTL，也不能互相代替。

## 2. 冲突优先级

```text
1. 正确性与可恢复性
2. 用户明确动作
3. 用户可见不饿死
4. 吞吐
5. 场景间公平
6. 后台完整性与预取
```

说明：

- 用户可见不饿死是吞吐的硬约束，不是“所有可见请求都先于下载”。资源隔离后，两者通常不直接争抢。
- 保留的是执行/网络名额，不是空队列；只有验证能在可见等待预算内归还，才允许后台借用。单槽也不能只靠排序保证等待预算；多槽保留量由 profile 决定。
- 用户明确取消或暂停时立即受理、阻止后续工作；已在执行的部分等模块确认停止后才算完成。
- 后台任务可让路，但不能被静默删除状态。

## 3. 已确认决策

### D1：只提供具名操作，不提供任意 suspend lambda 提交器

**决策**

```text
UpdateTasks.checkWindow / checkAll
DownloadTasks.enqueue / cancel
```

不接受 `submit(spec, scope, suspend lambda)`。

**拒绝的替代方案**

```text
通用 submit lambda：
  无法证明真实资源
  无法证明内部嵌套 lease
  无法证明 host/线程
  取消语义不可控
```

**后果**

- 新工作必须有具名操作和资源声明。
- 资源目录和 executor 必须可审阅。
- 通用能力通过新具名操作扩展，不通过开放 lambda。

### D2：SceneDemand 只登记需求，不直接启动任务

**决策**

```text
页面登记、更新和撤销 WorkKey 的需求及生命周期状态
真正加载由 ViewModel 提交具名 operation
需求同时驱动 Join、提权、撤销和队列清理
所有网络仍经 NetworkGateway
```

**拒绝的替代方案**

```text
SceneDemand 带 loader 自动启动：
  重新引入任意执行
  资源无法证明
  页面容易绕过调度器

页面直接 launch 网络请求：
  出现多个隐藏出口
  无法统一优先级和额度
```

**后果**

- `SceneSession.load(typedRequest, level)` 这类原子入口是允许的，但它提交的仍是具名 operation，不是任意 lambda。
- Coil 等库原生请求必须通过适配器补齐 WorkContext。

### D3：多可见场景公平调度，焦点不参与

**决策**

```text
可见 / 不可见可返回 / 停放
关闭是终止事件，不是第四个运行阶段
焦点不作为调度输入
同有效需求级别按准入机会公平轮转
```

**拒绝的替代方案**

```text
按焦点降级：
  分栏和弹窗后的可观察内容会被错误撤销或降速

简单注册/注销二元切换：
  快速往返会反复取消、重启和重算队列

只允许一个 Foreground：
  桌面多 pane 会出现一个场景饿死另一个
```

**后果**

- 移动端通常只有一个可见场景，但模型不假设这一点。
- 可见恢复立即按当前缺项重评；可逆重动作合并或短暂稳定，重复注册/撤销幂等。
- 配置重建不换逻辑实例；导航移除才关闭旧实例并拒绝旧发布。
- 失效需求撤销是队列清理主机制，容量满时清理仅为兜底。
- 同一 WorkKey 在多个场景间 Join，不重复下载。

### D4：所有网络统一经 NetworkGateway

**决策**

```text
Ktor API
Coil Fetcher
Downloader
JS source fetch
全部经 NetworkGateway
```

**拒绝的替代方案**

```text
各模块保留自己的 HttpClient
Coil 直接出网
下载器直接出网
JS 直接 fetch
```

**后果**

- NetworkGateway 是唯一网络出口。
- Coil 保留 decode 和内存缓存，但关闭/旁路 Coil 磁盘缓存。
- 缺 WorkContext 的网络请求按 D6 处理；`unmanaged` 是 Gateway 内的降级路径，不是独立网络出口。

### D5：网络额度按 host、credential、trafficClass 分账

**决策**

```text
BrowsingText
BrowsingImage
BulkTransfer
```

分账，不共用一个无上限请求池。

**拒绝的替代方案**

```text
所有请求一个全局 Semaphore：
  图片预取会挤掉更新检查
  无法表达真实 host 限制

所有图片都算 API 额度：
  CDN 与 API 混账
  浪费 core quota
```

**后果**

- 图片预取只能用图片剩余额度。
- 低额度时冻结预取，不冻结可见图片。
- GitHub Core API 默认串行，其他 provider 由 profile 决定。
- 镜像和 Forgejo 的冷却独立，不假设与 GitHub 相同。

### D6：缺少 WorkContext 时，开发期失败，正式版保守降级

**决策**

```text
debug：直接失败
  报 host、method、脱敏 URL、调用方、缺失字段、修复入口

显式登记的迁移适配器：保留已知来源与既有用户行为，不凭旧入口自动提档
release 缺上下文且来源未知：归为 unmanaged
  按保守降级处理，不占可见或 CoreApi 保留额度
  用户无感但必须记录 ERROR，含已知模块/入口、fallback 和缺失原因
  两条路径均须遵守 Gateway 的所有硬限制
```

**拒绝的替代方案**

```text
全部拒绝：
  旧路径/第三方库会让应用不可用

全部正常放行：
  隐藏出口会偷额度
  永远无法收敛
```

**后果**

- NetworkGateway 不提供无 context 的重载。
- CI 和 Konsist 阻止新的裸网络入口。
- 正式版不会因为未迁移请求崩溃，但会留下可独立诊断的 `ERROR` 记录；同一来源可聚合次数，不能去重成无证据。
- debug/test 可注入 release fallback 策略验证降级和 ERROR 行为，正式版不暴露模拟开关，也不允许绕过 Gateway。

### D7：下载模块拥有 FGS 和通知

**决策**

```text
DownloadExecutionHost 内部拥有：
  前台服务
  通知
  下载器
  进度更新
```

**拒绝的替代方案**

```text
DownloadNotificationObserver 观察全局状态
-> DownloadForegroundController
-> notification-only service

问题：
  执行与通知分离
  两套状态
  通知可能落后于下载
  需要额外心跳
```

**后果**

- 取消 notification-only guard。
- UI 只调用 DownloadTasks，不管理系统通知。
- `DownloadForegroundService` 是下载模块内部平台适配器。

### D8：FGS 是 best-effort，不做后台暂停，不硬保

**决策**

```text
用户发起的下载一旦开始，不因切后台暂停
FGS 能启动就启动
FGS 失败不取消下载
标记 RunningBestEffort
进程被杀后进入 Interrupted
依靠切片/断点续传恢复
```

**拒绝的替代方案**

```text
切后台即暂停：
  不符合应用商店预期

FGS 失败即失败：
  用户下载被无故中断

无限保活/复活：
  对抗 Android 进程管理
  用户强停后仍尝试拉起
```

**后果**

- FGS 不是下载开关。
- `onTimeout` 正常停止前台服务并保留状态。
- 用户强停后不自动复活，下次启动恢复。
- 不下发“下载完成”直到校验通过。

### D9：下载恢复依赖持久化和 Range，不依赖进程存活

**决策**

```text
状态：Queued / Running / RunningBestEffort / Interrupted / Paused / Parked / Completed / Failed / Cancelled
持久化：offset、.part、ETag、Last-Modified、总大小、digest、canonical key
恢复：支持 Range 则续传，不支持则 RestartRequired
```

**拒绝的替代方案**

```text
被杀后从零重下：
  浪费流量
  用户进度丢失

把 FGS 当保证：
  系统仍可杀进程
```

**后果**

- `Interrupted` 不是 `Failed`。
- 清理 `.part` 只发生在用户取消或资源身份变化。
- 启动时 reconcile 下载状态。

### D10：下载按观察状态与承诺调度，不按自动/手动分高低

**决策**

```text
AutoUpdateWorker 继续使用 WorkManager foreground
用户下载使用 DownloadExecutionHost
共享 BulkTransfer 额度和活动状态
已被观察和期待的自动下载与手动下载平权
未观察的自动更新才在下一 asset 准入点让路
当前 asset 默认不强停
```

**拒绝的替代方案**

```text
手动下载天然优先：
  用户正在观察的旧下载会被新下载无故打断或饿死

自动更新改走自建 FGS：
  WorkManager 重试/恢复语义被替换

完全并发：
  两个前台通知、带宽和磁盘争抢
```

**后果**

- AutoUpdate 的 canonical identity/digest 独立修复已有复现、回归和推送证据，但不等于共享仲裁已迁移。
- 只有真正共享同一 egress、quotaGroup、下载槽或冲突 key 时才让路；独立镜像不需要全局暂停。
- 当前 asset 卡住时走实际停止和超时隔离契约，不为了提权伪造已停止。

### D11：BrowsingCache 独占磁盘缓存，Coil 保留内存和 decode

**决策**

```text
BrowsingCache：编码字节、磁盘、容量淘汰、freshness 元数据
Coil：内存 Bitmap、目标尺寸 decode、请求生命周期
Coil 磁盘缓存：关闭/旁路
```

**拒绝的替代方案**

```text
Coil 原生磁盘缓存：
  无法统一文本/图片容量
  运行时容量和分类控制不足

完全自建图片解码：
  重复实现平台解码、动画、EXIF、取消
```

**后果**

- 一个磁盘容量设置。
- Image/Text/Metadata 共用一个淘汰池，首版不设强制比例。
- 清理或替换磁盘条目时同步失效 Coil 内存条目。

### D12：BrowsingCache 的淘汰与页面刷新分离

**决策**

```text
淘汰：容量、LRU、可见保护、保留期
刷新：RefreshIntent + validators + soft/hard stale
```

**拒绝的替代方案**

```text
用一个 TTL 同时做淘汰和刷新：
  常用缓存可能永远不验证
  未超容量但长期不刷新的内容会一直显示为可信

页面刷新清空整个缓存：
  重复下载所有图片
  浪费 host 额度
```

**后果**

- 页面刷新不整包清 cache。
- 浏览缓存首版采用用户容量上限 + LRU，不设统一绝对最短保留期；实际读取/成功写入才更新 `lastAccessedAt`，freshness 独立判断。
- 有效 304 只更新该代次的 `lastValidatedAt` 和 freshness，不产生新字节；无实际读取的后台 304 不刷新 LRU，旧 304 不得改变新代次状态。
- 200 原子替换。
- 当前代次失败保留旧内容并仅标记该代次刷新失败；旧代次失败晚到不得污染新条目或新页面。
- 手动刷新只影响相关 key，不重下所有头像。

### D13：资源声明以 JSON 为事实源，生成 Kotlin 常量和文档

**决策**

```text
catalog.json：资源语义、section、模板约束
生成：ResourceId 常量、Markdown 文档
业务代码：不手拼字符串
```

**拒绝的替代方案**

```text
纯 Kotlin 大表：
  可类型安全，但难分段审阅

运行时字符串 key：
  拼写错误只在上线后暴露
```

**后果**

- 资源 id、模板、executor、profile 引用需要 schema 校验。
- 文档和常量由生成器保持同步。
- JS source 只引用模板和 profile，不修改全局 catalog。

### D14：调度层不控制 UI 和其他模块的进程

**决策**

```text
调度器进程无关
默认同进程
不为了“干净”拆 Android 进程
只有完整下载宿主迁移才评估独立进程
```

**拒绝的替代方案**

```text
notification-only 独立进程：
  只保通知，不保下载
  需要心跳和孤儿通知处理

整 app 进程隔离：
  代价大，不解决 UI 主线程阻塞
```

**后果**

- 下载模块通过模块边界和窄接口保持干净。
- FGS 和通知归 `DownloadExecutionHost`。
- 独立进程不是 PR-B0 的默认方案。

### D15：通知权限关闭仍启动 FGS

**决策**

```text
用户关闭 POST_NOTIFICATIONS：
  下载照常
  FGS 照常尝试启动
  UI 提示通知权限已关闭
  不把通知不可见等同于 FGS 不可用
```

**拒绝的替代方案**

```text
无通知权限就不启动 FGS：
  用户下载无故失去后台保护
  把 UI 权限误当成执行权限
```

**后果**

- 需要验证各 API / OEM 上 startForeground 的实际行为。
- 通知可能只在任务管理器可见，但服务仍进入前台状态。
- 通知权限提示属于 UI，不能阻塞 DownloadExecutionHost。

### D16：整体自适应调度，配置提供分类上限

**决策**

```text
调度器整体协调所有资源
每个 host / credential / trafficClass / source 有配置加载的最高值
运行时只能在最高值内智能分配
不能越界
```

配置层：

```text
builtin defaults
-> provider profile
-> source / user override
-> runtime adaptive target
```

Limit 至少包含：

```text
maxConcurrent
requestWindow
本地重试预算与本地退避上限（不得截短上游冷却）
可见保留策略和预取上限
```

运行时行为：

```text
每次准入同时检查所有适用桶，并原子登记；不能用一条路径的最小上限代替合计计数
没有竞争时使用可用容量；有竞争时在下一次准入优先保留可见额度
后台/预取只用剩余额度
429 按实际额度组暂停新请求，冷却结束后受控恢复
target 可以低于对应 cap，但不能高于 cap
```

**拒绝的替代方案**

```text
所有值硬编码：
  无法适配 JS 源、镜像、第三方仓库

完全运行时任意扩张：
  不可预测
  无法解释 429 和资源超额

每个模块自己维护 Semaphore：
  多套账本
  冷却被抢
```

**后果**

- profile 是上限事实源，运行时不回写配置。
- 每个镜像单独测量并声明 quotaGroup、共享关系、并发、延迟、超时和有效期；调度器不猜镜像是否独立或更快。
- 配额与延迟健康共同决定候选资格；`networkGeneration` 在 VPN/代理/路径变化时使旧测量失效并重测。
- `single` 尊重用户指定通道，`smart` 只在允许集合内选择；偏离默认偏好必须有可诊断原因。
- 诊断必须显示 effective cap 和当前 target。
- 配置热更新只影响新 admission：降低并发自然排水，提高并发补充合格候选；修改通道或额度归属不中途改写旧 attempt。
- 用户/源声明更高值时明确提示推荐值不保证。

### D17–D20：实现边界收口

| 编号 | 决策 | 原因 / 拒绝项 | 交付归属 |
|---|---|---|---|
| D17 | 公开 cancel 只幂等登记停止意图，真实终态由 await 提供；内部监督超时只记为 `StopTimedOut`，不凭计时器释放仍占用的许可或假装终态；已确认释放的资源单独归还 | 取消意图、监督等待和底层实际停止是不同事实；拒绝以计时器代替停止确认 | `SCHED-K` |
| D18 | 默认值按层覆盖，硬上限取交集；完整候选校验后原子切换 | 拒绝按文件顺序覆盖硬限制；坏配置不能部分生效 | `SCHED-G` / `SCHED-R` |
| D19 | 同级场景等权轮转，首版准入按次记账；阻塞不积攒份额 | 先验证公平和可解释性，不引入预计耗时/流量加权 | `SCHED-SCENE` |
| D20 | 分离页面代次、条目版本和清理代次；按授权范围隔离缓存 | 旧响应不能给新内容续期或复活清理前缓存；授权内容不误共享 | `SCHED-C` |

### D21：生命周期动作分开定义，不做统一“注销”

**决策**

| 动作 | 作用域 | 典型入口 | 会不会取消工作 | 缓存 / 持久化 |
|---|---|---|---|---|
| 关闭页面 | SceneSession | `close()` 撤销 demand | 仅在无剩余需求和 waiter 时，按 `cancellationPolicy` 取消 | 不删缓存；已完成的结果继续提交 |
| 取消操作 | 具名 operation | `cancel()` | 登记停止意图，由内部监督等待实际结束 | 不回滚已提交；未完成不写部分结果 |
| 淘汰缓存 | 缓存条目 | 容量 / 空闲期 / 清理 | 否 | 删除条目；不触发页面刷新 |
| 暂停下载 | 用户下载 | `pause()` | 暂停并保存进度 | 保留 `.part`，可恢复 |
| 取消下载 | 用户下载 | `cancel()` | 是，明确用户意图 | 按操作契约清理 `.part` |
| 退出账号 | 账号 / 凭证 | `signOut()` | 取消账号作用域的工作 | 清理该作用域的缓存与凭证 |
| 停止前台 | FGS host | `stop()` | 只停止前台宿主 | 不取消下载；下载可继续 best-effort |

**拒绝的替代方案**

```text
一个 cancel()/dispose() 处理所有情况：
  页面退出到底删不删缓存、等不等网络停、下载是否继续，无法同时表达
页面 dispose 顺手清缓存：
  丢失已加载内容，重进重复下载
停止 FGS 当作取消下载：
  把通知生命周期和字节传输混为一谈
```

**后果**

- 代码和文档使用具体动词：`close`、`cancel`、`evict`、`pause`、`signOut`、`stop`，不再用单独的“注销”指代所有动作。
- 这些动作可以共享诊断格式和幂等要求，但不共享状态机、缓存语义或等待规则。
- 每个动作单独测试：取消不等同于已停止，关闭页面不等同于删缓存，停止前台不等同于取消下载。

### D22–D31：现行设计决策

| 编号 | 决策 | 现行规范 |
|---|---|---|
| D22 | 一个执行只登记一次，复合准入原子生效。先拿本地槽，再立即尝试出网；网络拒绝就退本地槽，部分登记失败全部回滚。各资源确认不再使用即分别幂等归还。 | [准入顺序](scheduling-kernel.md#41-准入顺序) |
| D23 | 可见延迟是验收约束；只能借用能在预算内归还的保留位，不能用吞吐增益抵销可见等待退化。大小请求最低保障之和不得超过真实硬上限，空闲借用竞争时归还。 | [可见保留及三档准入](scheduling-scene.md#52-可见保留) |
| D24 | 从用户场景反推准入：当前结果受阻为 ForegroundNeeded，已承诺工作为 NormalProgress，推测工作为 SpareCapacityOnly。defaultDemand 只是场景输入，观察中的自动/手动下载平权。 | [三档准入](scheduling-scene.md#53-网络取数与下载的三档准入) |
| D25 | 页面分为可见、不可见可返回、停放三个阶段，关闭是终止事件。焦点不参与；可见恢复立即处理，可逆重动作合并，注册/撤销幂等。 | [页面三阶段与关闭事件](scheduling-scene.md#76-页面三阶段与关闭事件sched-scene) |
| D26 | 公开 cancel 只登记停止意图；真实终态由 await 提供。`StopTimedOut` 只用于内部监督和诊断，未确认释放的资源和冲突 key 继续隔离，其他工作继续。 | [停止契约](scheduling-kernel.md#取消停止与超时sched-k) |
| D27 | 镜像按独立实测和配置声明参与调度，配额与延迟健康共同决定候选资格；测量过期或 networkGeneration 变化后重测。single 尊重指定通道，smart 只在允许集合内选择。 | [镜像 profile、延迟健康与网络代次](scheduling-network.md#431-镜像-profile延迟健康与网络代次) |
| D28 | 所有来源统一走单调防回退门控；内容新旧看原始时间、版本或 digest，fetchedAt 只看观测时间。手动 Refresh 直连源站，重复请求 Join/短窗合并，强制刷新仍受额度约束。 | [刷新新鲜度契约](2026-12-05-refresh-freshness-contract.md) |
| D29 | 启动按用户结果和真实依赖初始化；已有下载/安装工单先定向 reconcile，恢复扫描为 NormalProgress，默认维护扫描随后由 SpareCapacityOnly 提升，不等全量扫描或下载完成。 | [启动扫描、恢复与用户结果](scheduling-ui-startup.md#81-启动扫描恢复与用户结果) |
| D30 | UI 只投影用户关心的结果和必要进度，Queued 显示等待中，不新增第二套领域状态机。小错误静默记录或就地显示，需用户决策才打断。 | [UI 结果投影、图片发布与通知](scheduling-ui-startup.md#82-ui-结果投影图片发布与通知) |
| D31 | 诊断逻辑模型与物理编码分离，支持逐行分隔符紧凑记录和版本化解码表。timestampUtc/observedTimestampUtc 用于展示筛选，recordOrder 负责排序，monotonicMs 用于同进程耗时。总容量用户可调、默认 4 MB，活动与归档共同计入；单文件按大小轮转，总预算按最旧 DEBUG→INFO→WARN→ERROR 淘汰。 | [诊断事件契约](diagnostics-contract.md) / [诊断管理](2026-12-04-diagnostics-management-plan.md) |

### D32–D41：非理想环境下沉、跨平台适配与机械指令细化（2026-12-10）

| 编号 | 决策 | 拒绝的替代方案与理由 | 现行规范 |
|---|---|---|---|
| D32 | 跨模块通信压成三道窄门（6 种适配器信号含 404 三分类、5 条准入裁决指令、8 个统一 `FailureCode` + 进度快照）；唤醒采用可见保留位 + 单入口顺序 `pump` 按档位试探遇阻跳过 | 拒绝向底层传递页面特例（防蜘蛛网耦合）；拒绝 250ms 固定轮询（白撞长冷却且误杀正常排队）与 50ms 短命预约券（取消回收状态机过重） | [机械指令契约 §1](scheduling-mechanical-contracts.md#1-三道窄门机械指令协议) |
| D33 | 顶层显式拆分 `ControlPool(AuthControl)` 与 `DataPool`（`Metadata`/`BulkTransfer` 独立保底），登录活跃期以一等 `AuthFreezeLease` 挂起未开始 GitHub API 业务；`EgressCooldownSource` 只读汇总 GitHub 与 Backend 冷却，`credentialGroup` 带 `anon/auth#<gen>` 代次；未登录直连 `api.github.com` 仅保应用库扫描，主页/详情直接返 `AuthRequired` 明示状态 | 拒绝在代码里写隐式 `if (isAuth)` 后门；拒绝登录时无差别冻结在途 APK 下载/DB/安装；拒绝匿名直连放任浏览/刷新把 60 次配额烧光 | [机械指令契约 §2](scheduling-mechanical-contracts.md#2-控制面隔离未登录降级三态通道闸门与封禁恢复) |
| D34 | 砍掉积分加权表，单通道独立采用零加权三态闸门 `Normal → Cautious(target=1) → 封禁池(probeFailures, lastTriedAtMs)`，按 `15s/60s/180s` 通道自身冷却与真实流量单飞旁路捎带探活，真业务连胜 2 次才清零次数，**应用重启必定全清空** | 拒绝多档魔法权重与滑窗积分（单槽慢超时会中途过期丢分，轻度毛刺易累加假红，无流量易伪恢复，魔数难维护）；拒绝死冷宫（Clash 内切节点后主路永不恢复）与跨重启持久化封禁（违背用户重启自救预期） | [机械指令契约 §2.3](scheduling-mechanical-contracts.md#23-零加权三态通道闸门与捎带探活恢复) |
| D35 | 单向路单 `hopIndex`（正常 302 换槽不扣错误配额）；WorkManager 仅全军覆没 0 成功才 `Result.retry()`；连接性与网速彻底分离：连败 3 次触发本机连通性裁判决定是否行使断网平反重置权并切 `Offline`，已建连低吞吐窄水管仅压全局并发到 `1` 而不封禁通道 | 拒绝“连炸两个通道即推定全网断联”（中国区 1 坏 + 1 被墙会误杀第 3 条好通道）；拒绝窄水管下 4 并发互抢全超时并冤枉服务器 | [机械指令契约 §3.1–3.2](scheduling-mechanical-contracts.md#31-单向路单与两层等待计时) |
| D36 | 所有业务（含启动应用库扫描）0ms 等测速，单通道禁主动测速，主备保配额路不比延迟；`smart` 多镜像采用“够用即粘性锁死 + 60s 软切冷却 + 15~20 分钟低频懒重评（快 50%+ 才换）” | 拒绝启动前阻塞等待全桶测速（冷启动卡死且优先级反转）；拒绝依赖不可靠的历史吞吐排行高频重测横跳（中国区频繁切 VPN 下拉低体验、废掉长连接池） | [机械指令契约 §3.3](scheduling-mechanical-contracts.md#33-多通道选路够用即粘性锁死--低频懒重评) |
| D37 | 切网（`networkGeneration + 1`）与改代理并入同套字节停滞看门狗（常态 `10s` / 切网 `1.5s` 免责重连限 2 次 / 改代理 `0s` 速断）；内部统一含休眠单调钟，429 冷却优先 `Retry-After` 与同响应 HTTP `Date` 外部校准，并始终过 `[60s, 15m/65m]` 双钳制 | 拒绝另写第二套切网巡检器；拒绝单靠本机墙钟算 `reset`（手机时间偏快会导致 `<=0` 引发 429 无限死循环，偏慢会久锁，非标准 HTTP 缺/脏 `Date` 头需硬钳制兜底） | [机械指令契约 §3.4](scheduling-mechanical-contracts.md#34-统一停滞看门狗切网与改代理合并与时钟双钳制) |
| D38 | `checkAll` 采用有界活跃窗口（`inFlightCap = 6~8`）跨 `sourceHost` 喂单与两段式退旧槽申新槽；队列已有扫描绝不叠第 2 轮，所有冷却严格在 `Terminal` 结束后起算（手动 `3~5s`、自动失败 `3m`）；取消时对共享单包 `detachWait` 立即解绑，中途新包补差集 | 拒绝静态 `chunked(4)`（单慢包堵死整批快通道）；拒绝扫描开始前记冷却时间戳（扫描耗时 > 冷却时长导致刚扫完立刻重扫） | [机械指令契约 §3.1, §4.1](scheduling-mechanical-contracts.md#41-checkall-聚合扫描-4-条死规则) |
| D39 | 列表提交当前视口集合快照自动差集注销，未开始排队项 0ms 秒撤、暂遮挡短请求 300~500ms 宽限；真僵尸同 key 按 L1(2s)/L2(6s) 复查后返 `ResourceStuck` 且严守物理硬上限（做法 A）；配齐租约绑协程、2s 慢心跳、真人破冰与软重置 4 根自愈保险丝，**一切兜底触发必先记正式版可见 `WARN`/`ERROR` 日志** | 拒绝把满溢踢人当日常主清理机制；拒绝破上限开逃生槽（旧僵尸苏醒会突破并发硬上限或在坏内核继续叠死线程）；拒绝兜底静默擦屁股掩盖上游 Bug | [机械指令契约 §0, §4.2–4.3](scheduling-mechanical-contracts.md#42-需求注册与注销主机制--两道带日志兜底) |
| D40 | 四大平台显式适配：Android 用 `elapsedRealtime` + `StorageManager.allocateBytes`（按续传剩余差额算，不侵入 `BrowsingCache`、不做中途轮询，不依赖 Android 14+ 已废弃的 `TRIM_MEMORY_RUNNING_*`）；Windows/Linux 用墙钟正跳变补偿睡眠停表、活跃网卡+代理指纹感知切网、Windows NTFS/Defender 扫毒 `100/300/800ms` 改名退避、`FileStore.usableSpace` 分盘保底与关窗刷盘存断点 | 拒绝把 Android 机制硬套到 Windows/Linux（Linux `CLOCK_MONOTONIC` 睡眠停表、Windows Defender 占锁会误废 200MB 安装包、Linux `ext4` 有 5% root 保留区）；拒绝下载缺空间去删热浏览缓存 | [机械指令契约 §5](scheduling-mechanical-contracts.md#5-四大平台android--windows--linux--macos底层差异与机械适配) |
| D41 | 为自定义下载路径（Issue #881）提前预留 `DownloadTargetResolver`：浏览缓存目录与下载输出目录硬分离，任务受理锁定 `targetDirSnapshot`，同分区 `.part` 原子改名，拔盘显式返 `TargetDirectoryUnavailable`，**永远禁止对下载输出目录执行整目录清空** | 拒绝沿用 `FileLocationsProvider.clearCacheFiles()` 整目录递归删除下载文件夹（自定义到用户 `Downloads`/桌面时会导致用户私人文件被全删） | [机械指令契约 §6](scheduling-mechanical-contracts.md#6-自定义下载路径issue-881预留契约与目录安全红线) |

## 4. 待实测

各模块的可见等待预算、保留位借用条件，以及各导航路径的降级、停放阈值和收尾宽限，由对应迁移 PR 调查和验证；不预设全仓统一数值。

## 5. 文档映射

| 决策 | 规范文档 |
|---|---|
| D1-D3 | [调度内核](scheduling-kernel.md) / [页面需求](scheduling-scene.md) |
| D4-D6 | [网络出口](scheduling-network.md) |
| D7-D10, D15 | [下载执行](scheduling-download.md) |
| D11-D12 | [BrowsingCache](2026-12-03-browsing-cache.md) |
| D13 | [资源目录 schema](2026-12-01-resource-catalog-schema-v1.md) |
| D14, D16 | [设计索引](2026-12-01-parallel-scheduling-design.md) / [网络出口](scheduling-network.md) |
| D17–D20 | [调度内核](scheduling-kernel.md) / [网络出口](scheduling-network.md) / [页面需求](scheduling-scene.md) / [浏览缓存](2026-12-03-browsing-cache.md) |
| D21 | [页面需求](scheduling-scene.md) / [下载执行](scheduling-download.md) / [浏览缓存](2026-12-03-browsing-cache.md) |
| D22–D26 | [调度内核](scheduling-kernel.md) / [页面需求](scheduling-scene.md) |
| D27 | [网络出口](scheduling-network.md) / [资源目录 schema](2026-12-01-resource-catalog-schema-v1.md) |
| D28 | [刷新新鲜度契约](2026-12-05-refresh-freshness-contract.md) / [浏览缓存](2026-12-03-browsing-cache.md) |
| D29 | [图片、快滚与启动](scheduling-ui-startup.md) / [下载执行](scheduling-download.md) |
| D30 | [图片、快滚与启动](scheduling-ui-startup.md) / [页面需求](scheduling-scene.md) |
| D31 | [诊断事件契约](diagnostics-contract.md) / [诊断管理](2026-12-04-diagnostics-management-plan.md) |
| D32–D41 | [非理想环境下沉与机械指令契约](scheduling-mechanical-contracts.md) / 各对应分册规范 |
