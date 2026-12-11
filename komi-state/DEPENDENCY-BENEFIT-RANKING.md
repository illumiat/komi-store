# 依赖升级收益排行与升级路径

> 交叉验证：4 轮独立取证 + 1 次编译实测。证据按权威级加权，矛盾单列。

## 一、落定答案：按收益排行

### 第 1 名 · Coil 3.3.0 → 3.6.3

**唯一直接命中用户报过的症状的升级。**

| 版本 | 变更（一手 changelog） |
|---|---|
| 3.4.0 | 按默认缓存可缓存的非 2xx 响应（如 `404`），不再缓存 `500` |
| **3.5.0** | **修复 `CacheStrategy` 无法刷新已缓存的失败响应**（如过期的 `404` 缓存） |
| 3.6.0 | `allowPartialImage`：`StaticImageDecoder` 是否接受部分图片 |
| 3.6.0 | 用 `Runtime.maxMemory()` 决定内存缓存大小（原为假定 512 MB） |

我们排查"图片加载不出来"时，发现应用连接被关闭、且失败后没有廉价恢复路径。**"过期的失败缓存无法刷新"正是这个形态，3.5.0 修的就是它。**

代价：**要求 Kotlin ≥ 2.4.10**（POM 实测）。这是全部升级里最高的 Kotlin 门槛。

### 第 2 名 · Ktor 3.4.0 → 3.6.0

我们的 HTTP 引擎是 OkHttp，API 与图片抓取都走它：

| Issue | 变更 |
|---|---|
| KTOR-9870 | **OkHttp：读取响应体时减少协程调度与分配** |
| KTOR-9778 | `ktor-http` 热路径：去掉装箱 `Set<Char>` 查表与逐符号编码器分配 |
| KTOR-9488 | nonce / hex 函数优化 |

代价：Kotlin ≥ 2.3.21

### 第 3 名 · Koin 4.1.1 → **4.2.2**

| 版本 | 变更 |
|---|---|
| 4.2.0 | **Lazy Modules —— 启动时并行加载，附基准数据** |
| 4.2.0-beta2 | **性能优化：scope 解析与线程安全** |
| 4.2.0 | `CoreResolverV2` 解析器重写 |
| 4.2.1 / 4.2.2 | 修 4.2.0/4.2.1 的解析器回归、ABI 断裂、scope 问题 |

**必须直接到 4.2.2，不能停在 4.2.0/4.2.1** —— 官方原文："Anyone hitting resolver issues on 4.2.0/4.2.1 should upgrade to 4.2.2."

代价：Kotlin ≥ 2.3.20

### 第 4 名 · Compose Multiplatform 1.10.3 → 1.13.0-alpha02

| 变更 | 价值 |
|---|---|
| Lazy 缓存窗口 / 预取（含瀑布流专用 `LazyStaggeredGridCacheWindowLogic`）| 唯一针对我们测量区域的改进，但只惠及"回看"场景 |
| 热路径取消协程不再分配栈帧 | 小 |
| 返回手势掉帧修复 | 小 |

**明确无改进**：文本测量（445 个新增类里 112 个是 text，但无一涉及测量）、a11y 语义（3 个类）。

代价：**compileSdk 37 + AGP 9.1**，且被应用模块形态阻塞（见 §四）。

### 第 5 名 · kotlinx-coroutines 1.10.2 → 1.11.0

**无性能条目。** 只有：

- `CoroutineDispatcher` 作为 context key 被弃用（改用 `ContinuationInterceptor`）—— **可能影响现有代码**
- R8 下 `shareIn`/`stateIn` 协程被 GC 的修复
- RxJava 集成内存泄漏修复

代价：Kotlin ≥ 2.2.20（最低）

### 第 6 名 · androidx 系列 —— 维护性质，量不出收益

| 库 | 版本 | 构件级证据 |
|---|---|---|
| activity-compose | 1.12.4 → 1.13.0 | **新增类 0 个** |
| core-ktx | 1.16.0 → 1.18.0 | 新增 6 个类（`ContinuationBroadcastReceiver`、`ParcelKt` 等工具类）|
| work-runtime | 2.11.1 → 2.12.0 | 新增 39 / 移除 13；新增事件监听 API、网络约束控制器按 SDK 拆分。**无性能主张可验证** |
| room | 2.8.4 → 2.8.5 | 构件 diff 未完成（**残余缺口**）|
| datastore | 1.2.0 → 1.2.1 | 无 AAR 元数据约束 |

**注**：`core-ktx 1.19.1` 需要 compileSdk 37 + AGP 9.1，在 compileSdk 36 上最高只能到 **1.18.0**。

---

## 二、Kotlin 下限矩阵（决定升级顺序的关键约束）

| 库 | 3.3.0 | 3.4.0 | 3.5.0 | 3.6.x |
|---|---|---|---|---|
| **coil** | 2.2.0 | **2.3.10** | 2.4.0 | **2.4.10** |

| 库 | 旧版 | 新版 | Kotlin 下限 |
|---|---|---|---|
| ktor | 3.4.0 (2.3.0) | 3.6.0 | 2.3.21 |
| koin | 4.1.1 (2.1.21) | 4.2.2 | 2.3.20 |
| kermit | 2.0.8 | 2.2.0 | 2.3.21 |
| serialization | 1.10.0 | 1.11.0 | 2.3.20 |
| coroutines | 1.10.2 (2.1.0) | 1.11.0 | 2.2.20 |
| immutable | 0.4.0 | 0.5.2 | 2.3.0 |
| Compose MP | 1.10.3 | 1.13.0-alpha02 | 2.2.20 |

**我们当前 Kotlin = 2.3.10。**

结论：**Coil 是全部升级里最"贵"的一个 —— 它单独把 Kotlin 下限推到 2.4.10。**

---

## 三、编译实测（不是推断）

在 `spike/kotlin-first` 分支上实测：

| 组合 | 结果 |
|---|---|
| Kotlin 2.4.21 + AGP 8.13.2 + CMP 1.10.3 + compileSdk 36 | **BUILD SUCCESSFUL** |
| 同上但未修 `_root_ide_package_` | 编译失败（Kotlin 2.4 拒绝该 IDE 占位符）|

**附带发现一个仓库真 bug**：

```kotlin
// core/data/src/androidMain/.../createDataStore.kt:10
context.filesDir.resolve(
    _root_ide_package_.zed.rainxch.core.data.local.data_store.dataStoreFileName
).absolutePath
```

`_root_ide_package_` 是 IDE 漏进源码的占位符，不是合法 Kotlin。Kotlin 2.3 宽容放过了，2.4 拒绝。全仓仅此 1 处，同包常量裸引用即可（jvmMain 的兄弟文件本来就是这么写的）。

### 但有一个必须正视的警告

```
WARNING: D8: An error occurred when parsing kotlin metadata. This normally happens
when using a newer version of kotlin than the kotlin version released when this
version of R8 was created.
```

**AGP 8.13.2 内置的 R8 读不懂 Kotlin 2.4 的元数据。** debug 不压缩所以无碍；**release 构建（开 R8）存在风险，尚未实测**。

---

## 四、矛盾的审计

| 矛盾 | 各方 | 裁定 |
|---|---|---|
| "升级只有缓存窗口有用" vs "Ktor/Coil/Koin 有实打实优化" | 我按类名扫描的推断 vs 一手 changelog | **changelog 胜**（tier-1）。类名扫描是低阶代理指标，看不见"内部变快"这类改动 |
| "Coil 升不升和 Kotlin 无关" vs "Coil 3.6.3 要 Kotlin 2.4.10" | 直觉 vs POM 实测 | **POM 胜**。模块升级与 Kotlin 版本强耦合 |
| "Koin 升到 4.2 即可" vs "必须到 4.2.2" | 版本号连续性的直觉 vs 官方 release 说明 | **官方说明胜**：4.2.0/4.2.1 有解析器回归 |

## 五、残余不确定性

| 项 | 状态 |
|---|---|
| R8（AGP 8.13.2）处理 Kotlin 2.4 元数据的实际后果 | 只有警告，未跑 release 构建验证 |
| `room` 2.8.5 收益 | 构件 diff 未完成 |
| androidx 各库的 release notes | `developer.android.com` 不可达，只能靠构件 diff |
| "POM 的 stdlib 下限" 是否等价于"编译器元数据要求" | 未逐一实测；Coil 3.4.0 恰好等于 2.3.10，是唯一贴边的 |

---

## 六、怎么升：三阶段

### 阶段 0 · 不动 Kotlin（今天就能做）

| 升级 | 理由 |
|---|---|
| **coil 3.3.0 → 3.4.0** | 恰好等于 Kotlin 下限 2.3.10；拿到 `404` 缓存语义修正 |
| **coroutines 1.10.2 → 1.11.0** | 下限 2.2.20；顺带修 R8 下 `shareIn` 被 GC |
| immutable 0.4.0 → 0.5.2 | 下限 2.3.0 |
| room 2.8.5 / datastore 1.2.1 / work 2.12.0 | 维护 |
| activity-compose 1.13.0 | 维护（0 新增类）|
| **core-ktx 1.16.0 → 1.18.0** | 上限，1.19.1 要 compileSdk 37 |
| material-icons-core 1.7.8 | 维护 |

验收：`assembleDebug` + 切换工作量计数（每帧重组次数不高于 1.96）+ 图片路径不退化。

### 阶段 1 · Kotlin → 2.4.21（已实测可编过）

拿到：**coil 3.6.3（失败缓存修复 + 内存缓存按 `maxMemory` 定尺）**、ktor 3.6.0、koin 4.2.2、kermit 2.2.0、serialization 1.11.0。

必须先解决：
1. 修 `_root_ide_package_`（已定位）
2. **跑一次 release 构建**，确认 R8 对 Kotlin 2.4 元数据的处理不产生运行时问题
3. coroutines 1.11 的 `CoroutineDispatcher` 弃用要核对现有代码

### 阶段 2 · AGP 9 / compileSdk 37

被 `composeApp`（KMP + application）阻塞，需先决定应用模块结构。**只有到这一步才能拿 Compose 1.13 的缓存窗口，以及 core-ktx 1.19.1。**

---

## 七、一句话总结

**按收益排：Coil > Ktor > Koin > Compose > coroutines > androidx。
按约束排：Coil 是最贵的那一个（Kotlin 2.4.10），所以它决定了阶段 1 的时间点；而阶段 1 又因为 R8 的元数据警告，实际上把 AGP 9 也拖进了同一批工作。**

**这正是"要做不如一起做"的量化依据。**
