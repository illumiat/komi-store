# 图片加载为什么阻塞滑动 —— Coil 3.3.0 主线程管线（字节码级证据）

> 起因：用户质疑「9400+ / 16+512 的平板不该被图片加载堵住，说明优化很有问题」。
> 该质疑成立——**阻塞点不是解码吞吐，而是 Coil 3 把整条管线放在主线程上跑**。
> 方法：全部结论由 `javap -p -c` 反编译 **项目实际解析到的 Coil 3.3.0 产物** 得出，非文档或记忆。

---

## 一、结论

**Coil 3.3.0 的图片请求，其 `interceptorCoroutineContext` 默认是 `EmptyCoroutineContext`（空上下文 = 不切换 dispatcher，继承调用者）。而 Compose 的 `AsyncImagePainter` 是在组合作用域里发起请求的。两者相乘的结果是：图片加载的编排工作全部跑在主线程。**

关键点：**这不是"解码慢"，而是"调度的位置错了"**。解码确实在 `Dispatchers.IO`，但管线的其余部分（尺寸解析、缓存查找与写入、状态分发、目标回调）都在主线程。所以设备再强也帮不上忙——瓶颈在主线程，不在算力。

---

## 二、证据链（逐环字节码）

### 环 1：三个协程上下文的默认值 —— `coil-core` 的 `ImageRequest$Defaults`

`coil3.request.ImageRequest$Defaults` 的合成默认构造器（`javap -p -c`，参数为 `this, fileSystem, interceptorCtx, fetcherCtx, decoderCtx, …`）：

```
 11: iload 15 ; iconst_2 ; iand ; ifeq 25      ← 第 2 个 context 参数（interceptor）
 18: getstatic  kotlin/coroutines/EmptyCoroutineContext.INSTANCE
 21: checkcast  kotlin/coroutines/CoroutineContext
 24: astore_2
 25: iload 15 ; iconst_4 ; iand ; ifeq 39      ← 第 3 个 context 参数（fetcher）
 32: invokestatic coil3/util/Coroutines_nonJsCommonKt.ioCoroutineDispatcher()
 38: astore_3
 39: iload 15 ; bipush 8 ; iand ; ifeq 55      ← 第 4 个 context 参数（decoder）
 47: invokestatic coil3/util/Coroutines_nonJsCommonKt.ioCoroutineDispatcher()
 53: astore 4
```

| 字段 | 默认值 |
|---|---|
| `interceptorCoroutineContext` | **`EmptyCoroutineContext`** |
| `fetcherCoroutineContext` | `Dispatchers.IO`（`ioCoroutineDispatcher()`） |
| `decoderCoroutineContext` | `Dispatchers.IO` |

而 `coil3.util.Coroutines_nonJsCommonKt.ioCoroutineDispatcher()` 体内是 `kotlinx/coroutines/Dispatchers.getIO()`，且**全 jar 仅此一处引用 `Dispatchers.IO`**。

⚠️ 且 `Defaults.DEFAULT` 用全 `null` + 掩码 `16383`（0x3FFF）调用该构造器 → 上述默认值**对 Android 同样生效**（Android AAR `coil-core-android` 内**不含** `ImageRequest$Defaults`，走的就是这份 common 实现）。

### 环 2：整条 interceptor 链被包进这个上下文 —— `RealImageLoader.execute`

`coil3.RealImageLoader.execute(...)`：

```
611: aload 5
613: invokevirtual  coil3/request/ImageRequest.getInterceptorCoroutineContext():CoroutineContext
616: new            coil3/RealImageLoader$execute$result$1
...
     invokestatic  kotlinx/coroutines/BuildersKt.withContext(CoroutineContext, Function2, Continuation)
```

⇒ 从 `resolveSize` 起，整条 interceptor 链（缓存查找、内存缓存读写、`EngineInterceptor`）都跑在 `request.interceptorCoroutineContext` 上。

### 环 3：Compose 侧没有把它换成主线程 —— `AsyncImagePainter`

`coil3.compose.AsyncImagePainter.updateRequest`（私有实现，偏移 40-52）把 painter 自己包成一个请求目标：

```
40: new  coil3/compose/AsyncImagePainter$updateRequest$$inlined$target$default$1
52: invokevirtual  coil3/request/ImageRequest$Builder.target(Target)
```

而该内联类声明为：`implements coil3.target.Target`（**不是** `ViewTarget`）。

尺寸解析器为 `ConstraintsSizeResolver`：`implements coil3.size.SizeResolver, androidx.compose.ui.layout.LayoutModifier`（**不是** `ViewSizeResolver`）。

### 环 4：Android 的"必须在主线程"判据判定为 false —— `RealImageLoader_androidKt`

```
public static final boolean needsExecuteOnMainDispatcher(ImageRequest):
   0: getTarget() ; instanceof ViewTarget          → 否则继续
  10: getSizeResolver() ; instanceof ViewSizeResolver → 否则继续
  20: ImageRequests_androidKt.getLifecycle(request) ; ifnull → 返回 false
```

对照环 3：**Target 不是 `ViewTarget`、SizeResolver 不是 `ViewSizeResolver`、`rememberAsyncImagePainter` 路径也不绑定 Lifecycle** → `needsExecuteOnMainDispatcher` 返回 **false**。

### 环 5：作用域来自组合，即主线程 —— `AsyncImagePainterKt`

```
188: ldc  "CC(rememberCoroutineScope)558@25470L68:Effects.kt#9igjgp"
258: invokestatic  androidx/compose/runtime/EffectsKt.createCompositionCoroutineScope(...)
303: invokevirtual coil3/compose/AsyncImagePainter.setScope$coil_compose_core_release(CoroutineScope)
```

⇒ painter 的执行作用域 = 组合的 effect 作用域 = 主线程。

### 环 6：请求就是在这个作用域里发起的

`coil3.compose.AsyncImagePainter$launchJob$1`（`SuspendLambda`）：
```
211: invokeinterface coil3/ImageLoader.execute(ImageRequest, Continuation)
```

---

## 三、合成机制：滑动时主线程上发生了什么

```
Compose 滚动一帧
   │
   ├─ 新的卡片进入视口 → GitHubStoreImage 组合 → rememberAsyncImagePainter
   │     └─ painter 在【主线程】launchJob → imageLoader.execute(request)
   │           └─ RealImageLoader.execute → withContext(EmptyCoroutineContext)
   │                 ⇒ 仍在主线程（空上下文 = 不切换，继承调用者）
   │                 ├─ resolveSize（等待 ConstraintsSizeResolver 的布局约束）
   │                 ├─ 缓存查找 / 内存缓存命中判断
   │                 ├─ interceptor 链的逐步推进与 EventListener 回调
   │                 ├─ fetcher 段 → withContext(Dispatchers.IO)   ← 只有这段在 IO
   │                 ├─ decoder 段 → withContext(Dispatchers.IO)   ← 只有这段在 IO
   │                 ├─ 内存缓存写入（主线程）
   │                 └─ Target.onSuccess → painter.state 更新（主线程）
   │                       └─ 触发 Image 的（重）组合（主线程）
   │
   └─ 该帧预算：120Hz 下 8.33ms
```

**每个新进入视口的卡片都贡献一次这样的主线程链条**。滚得越快、进入视口的卡片越多，主线程上堆积的编排工作越多 —— 这就是"尖刺"的来源，也是为什么平均帧尚可而帧率会掉到 70 档。

**为什么"只有 fetcher/decoder 在 IO"不够**：解码确实是重活，但它在 IO；留在主线程的是**围绕它的全部调度开销**。单次是微秒级，但在快速滑动时每帧要处理多个新卡片，于是从"可忽略"变成"超预算"。

**为什么 120Hz 更糟**：每帧预算从 60Hz 的 16.67ms 降到 8.33ms，同样量的主线程编排从"塞得下"变成"塞不下"。**高刷屏把同一份开销从"够用"推到"掉帧"** —— 正好解释用户为什么在高刷平板上察觉明显。

---

## 四、与项目代码的关系

项目的图片封装 `core/presentation/.../components/GitHubStoreImage.kt`：

```kotlin
44: val request = remember(model, sizeResolver) {          // ← 请求本身被正确记忆化
45:     ImageRequest.Builder(platformContext)
48:         .data(model)
49:         .size(sizeResolver)
50:         .build()
51: }
52: val painter = rememberAsyncImagePainter(model = request)
53: val state by painter.state.collectAsState()
```

**正确的部分**：`remember(model, sizeResolver)` 包住了请求（不会每帧重建请求）；`.size(sizeResolver)` 给了尺寸约束；`imageModel: () -> Any?` 虽然是 lambda 但返回 String，不产生新实例。

**缺失的部分**：`ImageRequest.Builder` 提供了三个显式开关，项目**一个都没用**：

| 可用 API（已由字节码确认存在） | 默认 | 项目是否设置 |
|---|---|---|
| `ImageRequest.Builder.coroutineContext(CoroutineContext)` | 空 | ❌ |
| `ImageRequest.Builder.interceptorCoroutineContext(CoroutineContext)` | 空 | ❌ |
| `ImageRequest.Builder.fetcherCoroutineContext(CoroutineContext)` | `Dispatchers.IO` | ❌（默认已OK） |
| `ImageRequest.Builder.decoderCoroutineContext(CoroutineContext)` | `Dispatchers.IO` | ❌（默认已OK） |

`Main.kt:62-67` 的 `setSingletonImageLoaderFactory` 也只加了 `SvgDecoder`，**没有通过 `ImageLoader.Builder.mainCoroutineContext(...)` 统一改默认**（该 API 存在，其 `build$lambda$25` 默认值为 `Dispatchers.getMain().getImmediate()`）。

---

## 五、诚实标注

**已确证（字节码级）**：四个 `*CoroutineContext` 字段的默认值；`RealImageLoader.execute` 用 `withContext(request.interceptorCoroutineContext)` 包裹 interceptor 链；Compose 侧 target 是普通 `Target`、sizeResolver 是 `ConstraintsSizeResolver`；`needsExecuteOnMainDispatcher` 的三条判据；`AsyncImagePainterKt` 用 `createCompositionCoroutineScope` 建作用域。

**UNCERTAIN**：
1. **`createCompositionCoroutineScope` 的具体 dispatcher** 未反编译确认（在 `androidx.compose.runtime` 内）。它是 `rememberCoroutineScope` 的实现（字节码里有 `CC(rememberCoroutineScope)` 标注），按 Compose 语义取组合的 `effectCoroutineContext`。在 Android + 默认 Recomposer 设置下即主线程 —— 但**这一步是推断，不是字节码证据**。
2. **单帧内实际有多少个新卡片进入视口**、以及每个请求残留多少主线程时间 —— 需要真机 Perfetto 或 `ImageLoader` 的 `EventListener` 打点。
3. 因此「图片管线是 P2 的主因还是显著放大器」这一**定量**问题未闭环；方向上它是真实且与设备性能无关的主线程成本。

**可执行的最小验证**（需设备）：给 `ImageLoader` 加一个 `EventListener`（`onStart`/`onSuccess`/`onError`）记录线程名与时间戳，滚动一次即可看到这些回调是否落在 `main`。若落在 `main`，环 5 的推断即被实测确认。
