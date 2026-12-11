# UI 图片加载与滑动掉帧切入点

状态：设计切入点，未修改产品代码。
关联：[并行调度设计索引](2026-12-01-parallel-scheduling-design.md)、[图片、快滚与启动规范](scheduling-ui-startup.md)。
已有证据：[frame-cost-breakdown.md](frame-cost-breakdown.md)、[image-pipeline-main-thread.md](image-pipeline-main-thread.md)。

## 0. 定位

图片加载导致的滑动掉帧属于调度层的 **UI 响应性工作流**，但不属于调度 kernel：

```text
SceneDemand
  决定可见图片、相邻视口图片的优先级

NetworkGateway
  统一图片网络出口、缓存验证、host 并发和冷却

Image pipeline
  Coil / 自建 loader 负责抓取、缓存、解码、取消

UI Main
  只负责组合、布局、绘制和轻量状态，不执行阻塞 I/O
```

调度层不能通过“再加一个 lane”修复主线程阻塞。  
它提供的是：

```text
可见性优先级
资源隔离
有界并发
取消语义
统一指标
```

实际掉帧必须由 UI/图片专项 PR 修复并用帧数据证明。

## 1. 当前代码级候选与证据边界

### 已有强证据

`frame-cost-breakdown.md`：

- 每次进入应用库，出现约 21 次 `decodeFileDescriptor`；
- 每组约 47ms；
- 位于 `Compose:recompose` 内；
- 代码候选是 `InstalledAppIcon.android.kt` 的组合期 PackageManager/APK icon 读取；
- 但 `remember` 为什么每次失效尚未定位。

### 高概率候选

`InstalledAppIcon.android`：

```text
getApplicationIcon().toBitmap()
getPackageArchiveInfo(apkFilePath) + loadIcon().toBitmap()
```

在组合期同步读取系统/APK 数据，且缓存作用域可能随 item 组合重建。

`AppsViewModel`：

```text
Main.immediate 上 withDerived()
全量 filter / sort / groupBy
下载进度每次更新重写 apps + filteredApps
```

这是一条独立的 UI 主线程计算链，不能全部归因给图片。

`MarkdownImageTransformer`：

```text
每个图片 URL 一个 LaunchedEffect
全局 probeMutex 包住 HEAD 网络调用
不同 URL 被串行
probeCache 是普通 mutableMap，跨线程读写
```

这影响贡献者头像等高扇出场景，但网络等待不直接等于主线程掉帧。

### 仍待验证

- Coil 3.6.3 的 interceptor 是否仍在 Main 执行；
- Coil 请求在 Lazy item dispose 后是否确实取消；
- 主列表图片的 decode 是否在 IO；
- 快滚时主要耗时来自图标、列表派生、Coil 编排、decode、动画还是 GC；
- 当前 Compose Multiplatform 1.12.2 可用的 prefetch/cache window API。

3.3.0 的字节码证据只作为机制假设，不能直接写成 3.6.3 的既成事实。

## 2. UI 主线程硬契约

已迁移的图片/图标路径必须满足：

```text
不在组合期读 PackageManager / APK / 文件
不在 Main 解码 Bitmap
不在 Main 等待网络
不在 Main 等待 DB
不在 Main 做全量列表排序/分组
图片请求由稳定 key 和稳定 request 对象描述
缓存命中先于网络请求
item 离开视口后请求可取消
旧 item 的晚到结果不得写入新 item
```

这不是“尽量”，是 PR 的验收条件。

## 3. 图片来源分类

| 来源 | 执行方式 | 声明期场景输入 | 备注 |
|---|---|---|---|
| 系统已安装 app 图标 | PackageManager / APK 读取，LocalIo | Visible | 必须有进程级缓存，不能每次组合重读 |
| 仓库头像/封面 | Coil + NetworkGateway | Visible/Prefetch | 按显示尺寸请求 |
| README 图片 | Coil + NetworkGateway | Visible/Prefetch | 不能固定 2048px |
| 贡献者头像 | 有界 fan-out + Coil | Visible/Prefetch | 同 URL single-flight，不同 URL 并行 |
| 装饰/徽章 | Coil 或静态资源 | Visible/Background | 不应抢占首屏关键请求 |
| 下载进度动画 | Compose UI | 当前可见 | 不应为不可见 item 持续动画 |

### 3.1 尺寸与布局契约

UI 通常不知道图片的原始分辨率，也不应该为了布局同步读取它。需要区分两种尺寸：

```text
layoutTarget：父布局给的目标框、固定比例或最大宽高
intrinsicSize：图片完成元数据/解码后的真实宽高
```

`ImageSpec.targetSizePx` 是**解码目标**，不是原始分辨率。  
Compose 通过 constraints 决定目标框，图片管线按目标尺寸采样解码，避免按原图解码。

规则：

- 头像、图标、封面、卡片等固定比例资源，先按设计比例占位，不等待图片尺寸。
- README/未知比例图片，先用稳定的默认占位比例；得到 intrinsic size 后可以更新布局，但不能阻塞首帧。
- 图片尺寸元数据在首次成功后写入 cache metadata；下次进入可以直接预留宽高比。
- 如果必须提前知道未知图片尺寸，使用后台元数据/头部探测，不在 Composition 里同步 decode。
- 当前 `GitHubStoreImage` 使用 `ConstraintsSizeResolver` 的方向是正确的；保留“按约束解码”，只修复图标同步读取和未知比例占位。
- Markdown 固定 2048px 是解码尺寸问题，不等于布局尺寸问题；应改成受目标宽度/最大高度约束的请求。
- 同 URL 不同显示尺寸使用不同 cache key，或在已缓存大图基础上降采样；不能混用同一缓存结果。

`ImageState` 至少提供：

```text
Loading(placeholder)
Success(bitmap, intrinsicSize)
Error(reason)
```

UI 用 `intrinsicSize` 修正未知比例，用 `layoutTarget` 固定网格位置。调度器不决定布局，只接收目标尺寸用于缓存 key 和资源预算。

### 3.2 调度器接入布局尺寸

图片任务要把布局信息作为一等输入：

```kotlin
sealed interface ImageLayoutHint {
    data class FixedAspect(val ratio: Float) : ImageLayoutHint
    data class CachedIntrinsic(val widthPx: Int, val heightPx: Int) : ImageLayoutHint
    data class Unknown(
        val fallbackAspectRatio: Float,
        val maxHeightPx: Int,
    ) : ImageLayoutHint
}

data class ImageSpec(
    val workKey: WorkKey,
    val source: ImageSource,
    val target: ImageTarget,
    val layoutHint: ImageLayoutHint,
)

data class ImageDemand(
    val spec: ImageSpec,
    val level: DemandLevel,
)
```

规则：

- `layoutHint` 只影响布局、预取和缓存查找，不进入 URL，也不把 priority 写进 cache key。
- `ImageSpec` 的 `target` 仍决定解码尺寸；原始分辨率不进入缓存身份。
- 已知固定比例的图片不需要尺寸探测。
- `CachedIntrinsic` 来自 cache metadata，进入页面时直接可布局。
- `Unknown` 使用 fallback 比例先占位，不能阻塞首帧。
- 可选 `ImageMetadata` 阶段可在后台解析宽高；它与字节加载分开计费，可并行，也可在视口预取时提前完成。
- 调度器可以优先为 `Visible` 图片解析尺寸，但不能把尺寸结果当作“图片已加载”。
- `ImageState` 可以增加 `Sized(intrinsicSize)`，让 UI 在 Bitmap 完成前先修正布局；是否实现取决于测量结果。
- UI 仍负责 Compose measure；调度器只提供 `layoutHint`、`target` 和 `intrinsicSize`，不执行布局。

这意味着“知道上一张图的尺寸”由布局 hint 和尺寸缓存解决，而不是靠串行下载字节。

## 4. 分阶段交付范围

本节保留技术范围，不维护进度。原 `PR-U0` 至 `PR-U4` 对应 [调度改造 PR 台账](scheduling-pr-tracker.md) 的 `SCHED-U0` 至 `SCHED-U4`；开工、PR、负责人和完成证据统一登记在那里。

### PR-U0：测量基线

- 在最终 APK 上抓 Perfetto/FrameTimeline；
- 记录应用库、搜索、详情、README 四类滚动；
- 记录冷缓存、热缓存、无下载、持续下载；
- 给 `InstalledAppIcon` 插桩：packageName、apkFilePath、PackageManager identity、线程；
- 给 Coil 加 EventListener：请求开始/成功/取消、线程、缓存命中；
- 不先改行为。

### PR-U1：应用图标与 Apps 派生

- 图标读取移到 LocalIo，建立进程级缓存；
- 缓存键包含 packageName + lastUpdateTime 或 APK path + mtime + size；
- 组合期只读取已缓存状态，miss 时显示稳定 placeholder；
- Apps 下载进度改为单 item 增量更新；
- 过滤/排序/分组仅在输入变化时重算；
- 用 PR-U0 同场景 A/B 复测。

### PR-U2：贡献者头像与 Markdown

- 不同 URL 有界并行，同 URL single-flight；
- 移除覆盖网络调用的全局 probeMutex；
- probeCache 改为有界、线程安全 cache；
- Markdown 图片按实际显示尺寸请求；
- 头像 fetch 并发与 decode 并发分开；
- 100+ 头像场景验收首屏、总完成时间和并发峰值。

### PR-U3：Coil 与 Lazy 调优

- 在 U0/U2 数据基础上决定是否调整 interceptor/fetcher/decoder coroutine context；
- 只在证据表明主线程编排仍是瓶颈时修改；
- 核对 Compose Multiplatform 1.12.2 的 prefetch/cache window API；
- 不重复实现 U1/U2 的图标或 probe 缓存。

### PR-U4：回归闸门

- 把滚动场景加入可重复的基准；
- 每次图片/列表改动比较 p50/p95/p99、长帧数量、首屏图片时间；
- 禁止用平均值代替帧分布；
- 没有帧数据不得宣称优化完成。

## 5. 验收指标

至少记录：

```text
帧耗时 p50/p95/p99
超过 16.67ms / 8.33ms 的帧比例
最长帧
Compose recompose 次数与自耗时
decode 次数与耗时
图片请求数、缓存命中率、取消数
首屏第一个图片时间
首屏全部图片时间
连续滚动 10 秒内的请求数
```

对照场景：

```text
应用库冷缓存空列表
应用库热缓存
应用库持续下载进度
详情页 README 冷/热
贡献者头像 100+
桌面宽窗口
```

设备至少包含当前平板和一台低端/中端 Android 设备；记录刷新率。

## 6. 与 SceneDemand 的接线

```text
可见图片 -> 场景输入 Visible；只有实际阻挡当前可见结果时才计算为 ForegroundNeeded
前后一屏 -> 场景输入 Prefetch，通常为 SpareCapacityOnly
不可见但仍有承诺 -> 由 owner 和当前结果依赖决定 NormalProgress 或 SpareCapacityOnly
用户点按 -> 不设 UserInitiated 第四档；只有当前操作被结果阻挡才提升为 ForegroundNeeded
页面关闭 -> 撤销 demand 和旧 UI 发布；完整校验内容仍可提交缓存，部分内容不得命中
```

窗口滚动时只更新 `visible-grid` / `prefetch-window` demand group，不重建 ImageLoader，不修改全局设置。

## 7. 不做什么

- 不为图片再建一套应用内串行队列；
- 不把所有图片请求塞进 TaskScheduler 的通用 submit；
- 不在没有帧数据时调整 Coil 并发；
- 不把网络慢直接等同于主线程阻塞；
- 不把图标主线程读取和 Coil decode 混成一个问题；
- 不用独立进程或 FGS 修复来掩盖 UI 主线程阻塞；
- 不为了“优化”一次性重写全部图片组件。

## 8. 完成判据

```text
应用库快速滚动时主线程不再执行 PackageManager/APK 读取
图片请求按显示尺寸发出
可见/预取优先级按场景生效
冷/热缓存请求数和命中率可解释
100+ 头像不再因全局锁串行
旧 item 的晚到结果不写入新 item
同场景 A/B 的 p95/p99 帧耗时无回归，且有可测改善
```
