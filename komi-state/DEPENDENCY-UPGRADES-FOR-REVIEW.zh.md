# 依赖升级：每一项能带来什么，以及我们可以怎样分期推进

你好 —— 这是之前那份关于 `compileSdk 37` 的说明的后续。与其直接请求一次性全量升级，我们把每个候选升级都过了一遍，写清楚它到底能带来什么、代价是什么、以及我们还不确定的地方，发出来供你判断。

这里没有什么是紧急的。目的只是把取舍摆到明面上，让我们最终做的选择是一个有意的决定，而不是默认结果。

---

## 1. 简要版

| 升级 | 带来什么 | 代价 |
|---|---|---|
| **Coil** 3.3.0 → 3.6.3 | 修复已缓存的失败响应无法恢复的问题 —— 这是我们手上最接近某个用户报障的一个 | Kotlin ≥ 2.4.10（全套升级里最高的门槛）|
| **Ktor** 3.4.0 → 3.6.0 | 读取响应体时减少协程调度与内存分配（OkHttp 引擎）| Kotlin ≥ 2.3.21 |
| **Koin** 4.1.1 → 4.2.2 | 启动时并行加载模块，解析器性能改进 | Kotlin ≥ 2.3.20；且必须直接落到 4.2.2，不能停在 4.2.0 |
| **Compose MP** 1.10.3 → 1.13 | 惰性列表缓存窗口 / 预取，含瀑布流专用实现 | `compileSdk 37` + AGP 9.1 → 被应用模块形态阻塞 |
| **coroutines** 1.10.2 → 1.11.0 | R8 下的缺陷修复；一处弃用需要迁移 | Kotlin ≥ 2.2.20（最便宜）|
| **androidx 组**（room、work、datastore、core-ktx、activity-compose）| 常规维护；没有我们能验证的性能主张 | `core-ktx` 在 `compileSdk 36` 上封顶 1.18.0 |

一句话概括：**具体收益在 Coil 和 Ktor 上；Compose 带着我们无法自行回移的那一项，但它也最难落地；其余属于清洁维护。**

---

## 2. 每项升级的细节

### 2.1 Coil 3.3.0 → 3.6.3 —— 与一个实际症状直接对应的那一项

来源：[Coil CHANGELOG](https://github.com/coil-kt/coil/blob/main/CHANGELOG.md)

| 版本 | 变更 |
|---|---|
| 3.4.0 | 默认缓存可缓存的非 2xx 响应（如 `404`）；不再缓存不可缓存的响应（如 `500`）|
| **3.5.0** | **修复 `CacheStrategy` 无法刷新已缓存的失败响应**（例如已过期的 `404` 缓存）|
| 3.6.0 | `allowPartialImage` —— 控制 `StaticImageDecoder` 是否接受部分图片 |
| 3.6.0 | 用 `Runtime.maxMemory()` 决定内存缓存大小，而不再假定可用内存为 512 MB |

我们认为这项最重要的原因：在排查"图片加载不出来"的反馈时，我们发现应用的连接被关闭；另外也发现加载失败之后没有廉价的恢复路径。*"过期的失败响应被缓存住、无法刷新"* 正是这个形态的缺陷，而 3.5.0 在上游修的就是它。

**约束：** Coil 声明的 Kotlin 下限上升得很快。

| Coil | 声明的 `kotlin-stdlib` |
|---|---|
| 3.3.0（当前）| 2.2.0 |
| 3.4.0 | **2.3.10** ← 恰好等于我们当前的 Kotlin |
| 3.5.0 | 2.4.0 |
| 3.6.3 | **2.4.10** |

所以 Coil 3.4.0 今天就能拿；而缓存刷新的那个修复需要 Kotlin 2.4.x。**正是这一个依赖，让"要不要升 Kotlin"这件事变得值得讨论。**

### 2.2 Ktor 3.4.0 → 3.6.0 —— 热路径上的内存分配优化

来源：[Ktor 3.6.0 release notes](https://github.com/ktorio/ktor/releases/tag/3.6.0)

| Issue | 变更 |
|---|---|
| [KTOR-9870](https://youtrack.jetbrains.com/issue/KTOR-9870) | OkHttp：读取响应体时减少协程调度与分配 |
| [KTOR-9778](https://youtrack.jetbrains.com/issue/KTOR-9778) | `ktor-http` 热路径：去掉装箱的 `Set<Char>` 查表与逐符号编码器分配 |
| [KTOR-9488](https://youtrack.jetbrains.com/issue/KTOR-9488) | nonce 与 hex 函数性能优化 |

我们的 HTTP 引擎是 OkHttp，API 调用与图片抓取都走它，所以第一条正好落在我们实际会跑的路径上。

**约束：** Kotlin ≥ 2.3.21。

### 2.3 Koin 4.1.1 → 4.2.2 —— 启动与解析器

来源：[Koin 4.2.0 release](https://github.com/InsertKoinIO/koin/releases/tag/4.2.0)、[Koin 4.2.2 release](https://github.com/InsertKoinIO/koin/releases/tag/4.2.2)

| 版本 | 变更 |
|---|---|
| 4.2.0 | **Lazy Modules —— 启动时并行加载以提升性能**，附基准数据 |
| 4.2.0-beta2 | scope 解析与线程安全的性能优化 |
| 4.2.0 | `CoreResolverV2` 解析器重写 |
| 4.2.1 / 4.2.2 | 修复该次重写引入的解析器回归、一次 ABI 断裂以及 scope 相关问题 |

一个排期上的提醒：4.2.0 的解析器重写带来了回归，由 4.2.1 与 4.2.2 修复。4.2.2 的发布说明写得很直白：*"Anyone hitting resolver issues on 4.2.0/4.2.1 should upgrade to 4.2.2."*（在 4.2.0/4.2.1 上遇到解析器问题的人应当升级到 4.2.2。）所以如果要升，应当**直接落到 4.2.2**，不要停在中间版本。

**约束：** Kotlin ≥ 2.3.20。

### 2.4 Compose Multiplatform 1.10.3 → 1.13 —— 真实，但收益面窄

从 foundation 1.10 到 1.13 之间共新增 445 个类，按领域筛一遍：

| 领域 | 新增类数 | 对我们测到的瓶颈的作用 |
|---|---|---|
| `Modifier.style {}`（新样式 DSL）| 203 | 无 —— 属于新增 API 面 |
| Text | 112 | 无 —— **没有文本测量的改动** |
| Scroll | 45 | 部分相关 |
| Lazy（缓存窗口 / 预取）| 24 | **唯一相关的一项** |
| Semantics / 无障碍 | 3 | 无 —— **没有语义树的改动** |
| 重组 / 图片 / 焦点 | 0 | 无 |

另有两条较小的改进值得列出，均来自 [1.13 release notes](https://github.com/JetBrains/compose-multiplatform/releases)：内部协程在热路径被取消时不再分配栈帧；以及返回手势过程中的掉帧修复。

关于局限，我们想说实话：我们测到最贵的两件事，一是条目进入视口时的首次文本布局（约 16 ms 的帧），二是无障碍语义遍历（约 13 ms 的帧）。**这次升级对这两项都没有改善。** 缓存窗口帮的是另一个场景 —— 重新回看已经看过的内容 —— 它有价值，但比"滚动会变快"要窄。

**代价：** `compileSdk 37` + AGP 9.1，以及一个结构性问题（见第 4 节）。

### 2.5 kotlinx-coroutines 1.10.2 → 1.11.0 —— 维护性质

来源：[coroutines 1.11.0 release](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.11.0)

发布说明里**没有性能相关条目**。实际包含的是：

- `CoroutineDispatcher` 作为协程上下文 key 已被弃用，应改用 `ContinuationInterceptor`。需要我们快速自查一遍现有代码。
- 修复：`shareIn`/`stateIn` 创建的协程在 R8 下可能被垃圾回收。
- 修复：RxJava 集成中的一处内存泄漏。

**约束：** Kotlin ≥ 2.2.20 —— 这一组里最便宜的。

### 2.6 androidx 组 —— 清洁维护

这些库的发布说明发布在 `developer.android.com` 上，而我们在当前环境访问不到，所以下面的证据来自已发布的构件本身：

| 库 | 版本 | 构件显示的内容 |
|---|---|---|
| activity-compose | 1.12.4 → 1.13.0 | **新增类 0 个** —— 属于行为 / 缺陷修复版本 |
| core-ktx | 1.16.0 → 1.18.0 | 新增 6 个类（`ContinuationBroadcastReceiver`、`ParcelKt` 等）|
| work-runtime | 2.11.1 → 2.12.0 | 新增 39 / 移除 13 个类：事件监听 API、网络约束控制器按 SDK 级别拆分。没有我们能验证的性能主张 |
| room | 2.8.4 → 2.8.5 | 构件 diff 未完成 —— **已知缺口** |
| datastore | 1.2.0 → 1.2.1 | 无 AAR 元数据约束 |

**有一个上限值得注意：** `core-ktx 1.19.1` 要求 `compileSdk 37` + AGP 9.1。在 `compileSdk 36` 上，最高只能到 **1.18.0**。

---

## 3. 我们通过实际构建验证的部分（不是只读文档）

我们不想仅凭理论就提出升 Kotlin，所以实际试了一次。

| 组合 | 结果 |
|---|---|
| Kotlin 2.4.21 + AGP 8.13.2 + Compose MP 1.10.3 + `compileSdk 36` | **构建成功** |

由此得到两个发现。

**一处 IDE 占位符泄漏进了源码。** 这一处无论我们对版本作何决定，都值得看一眼：

```kotlin
// core/data/src/androidMain/.../createDataStore.kt
context.filesDir.resolve(
    _root_ide_package_.zed.rainxch.core.data.local.data_store.dataStoreFileName
).absolutePath
```

`_root_ide_package_` 是 IDE 的占位符，不是合法的 Kotlin。Kotlin 2.3 接受了它，2.4 拒绝。全仓只有这一处，而该常量就在同一个包里，同一模块的 `jvmMain` 兄弟文件本来就是用裸名引用的。我们本地改掉它以让构建通过。

**AGP 8.13.2 内置的 R8 无法解析 Kotlin 2.4 的元数据。** 构建时会输出：

```
D8: An error occurred when parsing kotlin metadata. This normally happens when using a
newer version of kotlin than the kotlin version released when this version of R8 was
created.
```

debug 构建不受影响（不做压缩）。**我们还没有验证 release 构建**，与其之后才发现，不如现在就标出来。如果这一点确实有影响，那么升 Kotlin 与升 AGP 就不再能拆开做 —— 这也是我们把两件事放在同一次讨论里的主要原因。

---

## 4. 我们无法单独决定的一件事

AGP 9.1 对 Kotlin Multiplatform 的支持**仅限于库模块**。查看 AGP 9.1.1 的构件可以确认：

```
KotlinMultiplatformAndroidLibraryTarget        存在
KotlinMultiplatformAndroidLibraryExtension     存在
KotlinMultiplatformAndroidApplicationTarget    不存在
```

`composeApp` 是 KMP 加 `com.android.application`，而在 AGP 9 上这个组合没有受支持的路径。用 Kotlin 2.4.21 时，失败是具体的：

```
ClassCastException: ApplicationExtensionImpl cannot be cast to
com.android.build.gradle.BaseExtension
```

迁移中其余部分在我们这边都已完成并验证（Gradle 9.3.1、AGP 9.1.1 可正常应用、SDK 37.0 已安装、Compose 1.13 编译我们的源码零代码改动）。**这是唯一未决的一项，而且它属于项目形态的问题，不是版本冲突。**

两种走向我们都能接受：

- **拆分 `composeApp`** 为一个纯 Android 应用模块加一个 KMP 模块。改动更大，但能解开全部阻塞。
- **推迟** Compose 的升级，先只做今天就能容纳的模块升级。我们会把 `core-ktx` 封顶在 1.18.0，并在构建文件里留一条注释，免得下一个人重新踩一遍。

---

## 5. 我们建议的推进顺序

### 阶段 0 —— 不动工具链

coil 3.4.0、coroutines 1.11.0、immutable 0.5.2、room 2.8.5、datastore 1.2.1、work 2.12.0、activity-compose 1.13.0、core-ktx 1.18.0、material-icons-core 1.7.8。

这些都不需要 `compileSdk 37`，也不需要新的 Kotlin。验证方式：构建，加上我们设备无关的工作量计数（每帧重组次数、`StaticLayout` 次数、每次切换的重组次数）确认没有回归，并检查图标 / 图片路径的各项数字维持现状。

### 阶段 1 —— Kotlin 2.4.21

解锁 coil 3.6.3、ktor 3.6.0、koin 4.2.2、kermit 2.2.0、serialization 1.11.0。

落地之前需要：修掉那处占位符、自查 `CoroutineDispatcher` 弃用、并**跑一次 release 构建**来把 R8 那个问题定下来。

### 阶段 2 —— AGP 9 / `compileSdk 37`

取决于上面关于应用模块形态的决定。这一步才会解锁 Compose 1.13 与 `core-ktx 1.19.1`。

---

## 6. 我们不太确定的地方

列出来，是为了让整体判断不至于比实际更笃定：

| 项目 | 状态 |
|---|---|
| AGP 8.13.2 的 R8 处理 Kotlin 2.4 元数据 | 已观察到警告；尚未跑 release 构建 |
| `room` 2.8.5 的收益 | 构件 diff 未完成 |
| androidx 的发布说明 | 此环境无法访问 `developer.android.com`，结论基于构件 diff |
| "声明的 `kotlin-stdlib` 下限"是否等同于硬性的编译器要求 | 未逐项验证；Coil 3.4.0 恰好等于 2.3.10 是唯一贴边的例子 |

---

## 7. 需要你协助的事项

1. 关于 `composeApp` 拆分（第 4 节）给一个方向 —— 这是唯一阻塞阶段 2 的事。
2. 对"是否在拆分之前先做阶段 1"的看法，还是说等两件事一起做更整齐。我们确实有些犹豫：先升 Kotlin 2.4 能让 Coil 的修复更早出去，但如果那个 R8 警告确实成立，两件事最终还是会合成一次改动。
3. 如果你觉得阶段 0 本身可以接受，我们很乐意先把它做成一笔小而独立的改动，同时等上面的讨论有结果。

无论走哪条路，我们都会在改前改后各测一次，而不是假定数字会变。审阅上怎么方便，我们就按什么方式拆分或重组。
