# BrowsingCache：UI 浏览资源独立缓存

状态：设计决策，未修改产品代码。
关联：[并行调度设计稿](2026-12-01-parallel-scheduling-design.md)、[资源目录 schema v1](2026-12-01-resource-catalog-schema-v1.md)。

## 1. 设计意图

UI 层看到的图片、文本和元数据需要一个独立缓存，原因不是“图片都需要自己缓存”，而是：

```text
浏览资源需要场景优先级、尺寸变化、页面刷新和可淘汰
APK 下载需要持久文件、断点续传、digest 和安装
两者生命周期和正确性要求不同
```

目标：

```text
减少重复网络请求
按显示尺寸解码
页面刷新后不把旧内容当作新内容
容量不足时优先保留可见内容
清理缓存不影响 APK、.part 和安装文件
```

非目标：

```text
不缓存 APK / 大文件下载
不把解码后的 Bitmap 写磁盘
不用缓存替代 NetworkGateway 限流
不用时间 TTL 代替页面刷新判断
```

> **方向红线 vs 可调初版参数**：上述“三类存储域物理隔离、原子提交、四语义正交分离”为不可违背的架构方向；具体的默认总容量、`idleTtlMs` 及 `soft/hard stale` 时长均属按设备 profile 实测可调的初版参数。

## 2. 范围与隔离

### 纳入 BrowsingCache

```text
头像、封面、卡片图
README / Markdown 图片
仓库摘要、release notes、README 文本
图片尺寸和 validator 元数据
```

### 不纳入 BrowsingCache

- **为何物理隔离**：浏览缓存允许在容量紧张时随时 LRU 淘汰；一旦把 APK、`.part`、安装 staging 或 UpdateDB 混入同一淘汰域，容量回收会直接导致用户下载丢失或版本账本断裂。

```text
APK / zip / 安装包
下载中的 .part
安装 staging
用户主动导出的文件
更新数据库中的权威状态
```

### 缓存目录

```text
cache/browsing/       BrowsingCache
downloads/            APK 和用户文件
staging/              安装过渡文件
```

清理 BrowsingCache 不得触碰 downloads / staging。下载模块缺空间时同样**严禁跨界调用或清理 `BrowsingCache`**（Android 交由系统 `StorageManager.allocateBytes` 统一管理，桌面端按分区 `usableSpace` 前置校验）；且为兼容自定义下载路径（[#881](https://github.com/komi-store/komi-store/issues/881)，见[预留契约](scheduling-mechanical-contracts.md#6-自定义下载路径issue-881预留契约与目录安全红线)），**永远禁止对任何下载输出目录执行 `deleteDirectoryContents` 整目录清空**。

### Coil 的职责

BrowsingCache 接管磁盘字节，Coil 保留：

```text
内存缓存中的已解码 Bitmap
按目标尺寸采样解码
EXIF/orientation
动画/SVG/平台格式解码
Compose 请求生命周期和取消
```

不保留：

```text
Coil 的图片磁盘缓存
```

设置 Coil disk cache 为禁用或旁路，避免同一张图存两份。  
Coil 内存缓存不是第二套磁盘管理系统，它是解码后的内存层；磁盘容量设置只作用于 BrowsingCache。

当 BrowsingCache 条目被替换或清除时，要同步失效对应 Coil 内存条目（若磁盘已更新或清除而内存未联动失效，UI 会长期滞留旧 Bitmap，表现为“明明刷新或清了缓存，图片却不变”；内存解码层必须严格作为磁盘版本的投影）：

```text
CacheKey + 内容版本/validator 变化 -> 新的内存 key
或按 key 主动移除 Coil 内存缓存
```

## 3. 缓存种类与预算

- **现实痛点与设计方向**：为图片、文本、元数据写死固定配额比例，在“纯文本 README 浏览”或“纯图标墙”下必然造成一侧空置一侧饥饿；用户拖动容量滑块时若同步清盘会卡死 UI，若调大就立刻预填又会制造无意义网络洪峰。不可违背的方向是默认单池共享弹性分配（仅在实测确认饥饿时再引入可调保底），且容量调整异步平稳收敛。

```kotlin
enum class CacheKind {
    Image,
    Text,
    Metadata,
}
```

用户设置一个总浏览缓存预算；Image / Text / Metadata 共用一个容量池和统一淘汰顺序。首版不设强制分类最低份额；如果实测发现图片长期挤空文本，再增加一个小保留额度。

总预算规则：

```text
用户可在设置中调整总容量
运行时立即生效
降低容量时后台执行有界淘汰
提高容量不立即预填
磁盘淘汰不得主动清掉正在显示的内容；当前使用的读取句柄在关闭前保护底层文件
```

容量数值来自 cache profile，不写死在页面或缓存实现里。

## 4. CacheKey 与 CacheEntry

### CacheKey

```text
磁盘 CacheKey = 规范化资源身份
              + 会改变字节的表示变体
              + 缓存 schema 版本
              + 访问作用域（需要时）
```

不得包含（若将 `sceneId`、列表位置或刷新次数混入磁盘键，同一张图在不同页面会被重复存多份白耗磁盘与流量）：

```text
sceneId
页面位置
demandLevel
目标显示尺寸（默认情况下）
页面刷新次数
临时优先级
```

图片的字节表示变体至少考虑：

```text
规范化 URL（去掉不影响内容的跟踪参数，保留 size/format 等参数）
来源请求头或格式（会改变响应字节时）
访问作用域（私有图片不能跨账号复用）
```

**目标显示尺寸属于解码层，不属于磁盘字节 key。** 同一张原图可以在不同位置按不同尺寸解码；磁盘只存一份 encoded bytes，内存再按目标尺寸分别缓存 Bitmap。只有当来源本身会因尺寸/格式请求返回不同字节时，那个来源参数才算表示变体。

同一张图的复用规则：

```text
同一规范化 URL + 同一字节变体：
  不同页面、不同位置共用一条磁盘缓存
  不同显示尺寸只影响解码和内存缓存，不重复下载

URL 自带尺寸/格式且响应字节不同：
  按来源变体分开；不能把 64px 的响应冒充 128px 的响应

不同 URL 但字节相同：
  fetch 前无法仅凭 URL 确定；有稳定 sourceId/digest 时才可预去重
  否则只在下载后按内容 hash 做可选的 blob 去重，不能靠位置或视觉相似猜测
```

文本和元数据的 key 使用来源身份：

```text
repo + ref/revision + resource type
```

位置、页面和场景只决定“现在要不要加载、以什么优先级加载”，不决定缓存身份。

### CacheEntry

- **现实痛点与设计方向**：若原地覆写旧缓存文件，或先改索引再写 blob，进程在写入中途被杀或并发读写时必然出现半截花图与悬空坏索引。不可违背的方向是落盘严格采用“同分区写临时文件 → 校验并同步 → 原子改名到不可变新路径 → 校验写入令牌切索引 → 崩溃孤儿清理”。

```kotlin
data class CacheEntryMeta(
    val key: CacheKey,
    val kind: CacheKind,
    val blobPath: String,
    val sizeBytes: Long,

    val createdAt: Long,
    val lastAccessedAt: Long,
    val lastValidatedAt: Long,
    val retentionExpiresAt: Long?,

    val etag: String?,
    val lastModified: String?,
    val sourceRevision: String?,
    val schemaVersion: Int,
)
```

索引事务只引用已经就位的 blob：

```text
在同一文件系统写临时 blob，完成校验并关闭
-> 按平台耐久性要求同步数据，原子改名到新的、不可变的 blob 路径
-> 索引事务校验写入令牌并切换引用
-> 读者释放句柄后回收不再被引用的旧 blob
```

索引提交前崩溃应保留旧索引及旧 blob；提交后可留下待回收的旧 blob。恢复时清理无引用的临时文件及孤儿 blob，修复指向缺失或损坏 blob 的索引项并按 miss 处理。清理与发布须协调，不能回收正在提交的 blob。

## 5. 淘汰机制

淘汰只回答“空间不够时删谁”，不回答“内容是否新鲜”。

### 淘汰顺序

- **现实痛点与设计方向**：直接淘汰正在屏幕上显示的条目会导致回退闪烁并立刻重下，但把可见页永久钉死在磁盘又会在长列表下彻底锁死容量预算；满盘时若把写盘失败直接弹给用户，会把无害的缓存落盘降级放大成阻塞浏览的假报错。不可违背的方向是：仅保护活跃读句柄的前提下优先淘汰非可见旧项，满盘先写 `WARN` 兜底日志再静默降级为纯内存渲染保可用性。

图片、文本、元数据共用一个池，无分类配额。排除正在读取或发布的条目后，先淘汰非可见条目（保留期已过的优先，其余按 LRU）；再按同样顺序淘汰可见但没有读取保护的磁盘条目。可见性是保留偏好，不是页面级 pin；LRU 按实际访问而不是验证时间排序。

### 总预算不足

- 运行中降低容量时后台收敛，读取句柄释放前不回收底层数据，也不为淘汰阻塞 UI。
- 写入采用有界暂存和空间预留；单条超过容量、释放后仍无法容纳，或底层磁盘已满（`ENOSPC`）时，**先上报一条正式版可见的 `WARN` 兜底诊断事件**，跳过磁盘落盘并将内存中已获取的结果正常交给当前页面展示（绝不给正在浏览页面的用户弹大红叉报错）。不能只靠写完后淘汰来限制磁盘占用。
- 普通磁盘淘汰不是内容失效，不清空已显示的内容，也不触发页面刷新；显式清理或内容替换仍按内存层失效规则处理。

## 6. Freshness 与 Retention 分离

```text
Retention 决定还能留多久
Freshness 决定内容还可不可信
Eviction 决定空间不够时删谁
Refresh 决定是否重新验证
```

四个概念不能共用同一个 TTL。

### 访问续期与页面退出

- `lastAccessedAt` 只在**实际命中并读取**或**成功写入**时更新；`retentionExpiresAt = lastAccessedAt + idleTtlMs`。仅登记 SceneDemand、页面打开但没有读取，不刷新保留期。
- 命中后重新验证：实际读取动作刷新保留期；有效 `304` 不产生新字节，但可更新该代次的 `lastValidatedAt` 和 freshness，不单独延长 LRU；`200` 在校验并原子提交新内容后更新内容、`lastAccessedAt` 和 `lastValidatedAt`。页面退出不延长、不删除；没有后续访问就按空闲期淘汰。
- 容量淘汰独立于保留期。刚访问过的条目在容量压力下仍可能被淘汰；保留期不是“不会被清”的承诺。
- 关闭页面只撤销该 `SceneSession` 的 demand，不注销资源本身，也不删除缓存。正在读取的句柄受保护，释放后才回收；下载按 `continueWhenUnobserved` 继续。
- 资源注册时声明 retention 策略并引用 profile，不在页面代码里算过期时间。

```text
读/写命中 -> lastAccessedAt 刷新，滑动保留期延长
页面登记 -> 不刷新缓存保留期
304 -> 不产生新字节，只刷新该代次 lastValidatedAt/freshness；没有实际读取时不刷新 LRU
页面退出 -> 只撤销 demand；缓存按空闲期自然淘汰
容量不足 -> 可淘汰近期条目
```

`retention` 只回答“还能留多久”，不能因访问就把 `softStaleAfterMs` / `hardStaleAfterMs` 也重置。否则常用内容会永远不验证。

### 完成与离页竞态

- **现实痛点与设计方向**：用户刚离开页面时，若把已经 100% 收完且校验通过的响应随手丢弃，下次点开又白白重花配额；反过来若把只收了一半的中止响应写入缓存，又会永久污染磁盘条目。因此完整校验即由缓存 owner 原子提交、半截响应绝不落盘，并把“缓存提交”与“旧页面 UI 发布”彻底解耦。

- **完成即提交缓存**，不要等页面退出才写。完整响应体到达并通过长度/格式校验后，先登记缓存提交，再向页面发布；页面退出不撤销已经完成的提交。
- **未完成不缓存。** 页面退出时尚未完整接收、校验失败或被中止的响应，只撤销 demand/等待，不把半截字节写成可用条目。
- 页面关闭与完成必须分别判断缓存提交和 UI 发布：关闭只撤销该实例的需求、等待和旧 UI 发布资格；完整且校验通过的响应，只要缓存条目版本、写入令牌和清理代次仍有效，就可由缓存 owner 提交，页面关闭不回滚已提交或允许提交的完整内容。尚不完整、校验失败或被中止的响应不得成为可命中缓存。不得用“关闭先发生”作为删除完整响应或让旧结果发布的理由。
- 缓存提交本身是缓存 owner 的短任务，不依附页面生命周期；容量不足或写失败时按 miss 处理，不阻塞页面退出，也不发布部分内容。
- 如果另一个可见场景仍需要同一 `WorkKey`，不因当前页面退出取消；页面退出只撤销当前 session 的 demand。
- 用户主动受理的 APK / 大文件下载不属于本节，继续由下载操作持有，离页不取消。

### FreshnessPolicy

- **现实痛点与设计方向**：单一超时 TTL 无法区分“先秒开旧缓存再后台条件核验（`softStale`）”、“过期太久不得当作确认内容（`hardStale`）”以及“按 digest 永久不变（`Immutable`）”；手动刷新若先删旧缓存再联网，一旦遇 429 或断网用户连旧内容也看不到。不可违背的方向是四类新鲜度策略分层，且 `ManualRefresh` 始终保留旧内容待新包原子替换（具体 `softStaleAfterMs` / `hardStaleAfterMs` 为可调初版 profile 参数）。

```kotlin
sealed interface FreshnessPolicy {
    data object Immutable : FreshnessPolicy
    data class Validated(
        val validators: Set<Validator>,
        val softStaleAfterMs: Long,
        val hardStaleAfterMs: Long,
    ) : FreshnessPolicy
    data class TimeBounded(
        val softStaleAfterMs: Long,
        val hardStaleAfterMs: Long,
    ) : FreshnessPolicy
    data object None : FreshnessPolicy
}
```

Validator 来源：

```text
ETag
Last-Modified
sourceRevision（commit SHA、release id 等）
digest（不可变资源）
```

### 页面刷新的判定

页面刷新不是靠“距离上次请求过了多久”猜测，而是显式事件：

```kotlin
enum class RefreshReason {
    FirstOpen,
    ReEnter,
    ManualRefresh,
    SourceChanged,
}

data class RefreshIntent(
    val keys: Set<WorkKey>,
    val reason: RefreshReason,
    val generation: Long,
)
```

规则：

```text
FirstOpen：
  无缓存 -> 加载
  有缓存 -> 先显示，按 freshness 决定是否后台验证

ReEnter：
  有缓存先显示
  超过 soft stale 则条件验证
  超过 hard stale 则不得无验证当作确认内容

ManualRefresh：
  不删除缓存
  标记 Refreshing
  强制条件验证或重新获取
  旧内容继续显示，直到新结果提交

SourceChanged：
  只失效来源范围
  不清空整个 BrowsingCache
```

### 304 / 200 / 失败

```text
304：
  更新 lastValidatedAt
  保留旧 blob
  不产生新的字节

200：
  原子替换 blob 和索引
  旧请求按 generation 丢弃

网络失败：
  未超过 hard stale 可显示旧缓存并标记 stale
  不得用空结果覆盖有效缓存
  页面必须知道刷新失败
```

### 页面刷新不清空图片缓存

页面刷新主要针对页面数据：

```text
README / release notes / repo summary
-> 重新验证文本

图片：
  只有 URL 变化、validator 失效或超过 hard stale 才重新验证
  不因页面刷新把所有头像和 Markdown 图片重新下载
```

否则一次刷新会制造大量无意义请求，正好消耗掉 host 额度。

## 7. 页面打开与刷新流程

```text
页面进入
-> 查询 BrowsingCache
   -> miss:
        加载，Critical/Visible
   -> hit + fresh:
        直接显示
   -> hit + soft stale:
        立即显示
        后台条件验证
   -> hit + hard stale:
        保留字节
        强制验证，不宣称已刷新
-> 页面关闭
   -> 撤销 demand
   -> 未开始请求取消
   -> 已加载缓存保留
```

手动刷新：

```text
ManualRefresh
-> refreshGeneration++
-> 标记相关 key 为 Refreshing
-> 旧内容继续显示
-> 条件请求
-> 304 更新 validatedAt
-> 200 原子替换
-> 失败保留旧内容并标记 Failed
```

三类版本分开校验（若只用单一版本号，“清除缓存”前发出的慢 `304` 晚到会把刚删掉的条目重新续活，或旧页面的刷新失败标签错贴到重新打开的新页面上；若缓存身份不含脱敏授权域，私有仓库敏感图标或 README 会泄漏给未登录或切换后的另一账号）：页面刷新代次只决定结果能否发布给该页面；缓存条目版本决定是否可提交本次验证；清理代次决定清理前出发的请求能否写回。收到 `304` 时，仅当发出条件请求时绑定的条目版本仍存在且匹配、清理代次未变，才更新 `lastValidatedAt`；否则不得给新条目续期，仍有有效需求时重新按当前缓存状态决策。`200` 的发布也必须校验同 key 写入令牌和清理代次。旧 generation 的失败同样不得给新条目或新页面标记刷新失败、延长旧验证状态或覆盖较新结果；失败只能归属于其原始 operation/代次。不同页面不共用页面刷新代次。

缓存身份要包含内容所需的来源与授权范围（用不透明作用域标识，不用原始凭据）；账号或访问范围切换不读取旧作用域条目。只有可确认公开、且表示变体匹配的内容才能跨授权范围复用。

## 8. 与 NetworkGateway 的关系

- **为何职责严格正交**：若把缓存过期当作限流，缓存 miss 时仍会击穿上游配额；反之若把页面刷新语义塞进 `NetworkGateway`，会让底层网络准入耦合 UI 状态。缓存负责“能不发就不发”，网关负责“必须发时准不准发、走哪条路”。

```text
cache lookup 先于 NetworkGateway
hit + fresh：不发网络
hit + revalidate：经 NetworkGateway 条件请求
miss：经 NetworkGateway 正常请求
```

缓存容量和网络额度是两件事：

```text
缓存减少重复请求
NetworkGateway 决定当前请求能不能发、走哪条 route
```

## 9. 用户设置

- **现实痛点与设计方向**：若给用户提供一个含糊的“清空全部”按钮，用户只想省空间却可能误删正在续传的 `.part`，留下继续尝试续传不存在文件的僵尸工单；若把 `ETag`、淘汰算法或 `soft/hard stale` 暴露在设置页，只会让普通用户无所适从。不可违背的方向是隐藏底层策略细节、按安全边界硬拆三档清理，并在删除下载文件时同步撤销依赖工单。

设置页：

```text
浏览缓存容量（MB/GB）
当前使用量
清理浏览缓存
```

不暴露给普通用户的实现细节：

```text
淘汰算法
ETag/validator 策略
soft/hard stale 数值
```

清理行为按范围分，不允许一个模糊的“清全部”：

| 范围 | 删除 | 工单/队列 | 说明 |
|---|---|---|---|
| 清浏览缓存 | `cache/browsing` 中可回收条目 | 不取消下载，不删下载工单 | 默认的一键清理 |
| 重置下载 | `.part`、未完成下载及其记录 | 取消或移除对应工单，释放槽位 | 明确告知会丢失进度 |
| 清空数据/重置 | 浏览缓存、下载、部分应用状态 | 先停止在途任务，再清工单 | 需要明确警告 |

```text
只清理 cache/browsing 的默认按钮不碰 APK、.part、下载记录
清理事件递增 cache generation，晚到写入被丢弃
清理在后台执行，不阻塞 UI
```

不变量：

```text
工单不得引用已删除的必需文件
文件被删除时，依赖它的工单必须同时取消、重置或重新排队
不能出现“文件已清、工单还在续传”的僵尸任务
```

## 10. 测试

- **测试策略目的**：普通冷/热命中用例测不出“写一半进程被杀”、“刚点清缓存时旧 `304` 晚到续活”或“跨显示尺寸重复写盘”等隐蔽损坏，因此必须显式构造崩溃临界窗、三轴代次交错与离页边界，独立验证四语义不串扰。

必须覆盖：

```text
容量降低后淘汰，不删除 APK
同等压力下先淘汰非可见条目；仅在无读取保护时可淘汰可见磁盘条目，当前内容不消失
临时写入超过可用空间时绕过磁盘缓存；验证 blob 就位前后、索引提交前后的崩溃恢复
冷缓存 -> 热缓存命中
soft stale -> 显示旧内容并后台验证
hard stale -> 不把旧内容当作已确认
304 保持 blob，只更新 validatedAt；无实际读取的后台 304 不刷新 LRU，晚到 304 不改变新代次验证状态
200 原子替换，旧结果晚到被丢弃
旧 generation 失败晚到只归属于原 operation，不给新条目/新页面标记失败或覆盖新结果
页面关闭后完整且校验通过的响应仍可提交缓存，旧 UI 不发布；关闭后的部分响应不可命中
ManualRefresh 不清空图片缓存
页面关闭保留已加载缓存，取消未开始请求
索引和 blob 崩溃恢复
清理缓存不影响 downloads/staging
清理下载时同步取消/重置对应工单，不留下指向已删 .part 的续传任务
清空数据先停止在途任务，再删文件和工单，最后释放槽位
同一 URL 不同尺寸使用正确 cache key
```

## 11. 验收语义

```text
淘汰：空间不够时删谁
刷新：页面要求重新验证什么
新鲜度：内容还能不能当作已确认
容量：用户设置的上限
```

四者必须分别可观测、分别可测试，不能合并成一个 TTL。
