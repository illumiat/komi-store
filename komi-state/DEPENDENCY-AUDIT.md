# 依赖升级审计

审计时间：2026-10-18 · 基线分支 `spike/compose-1.13`（已含 Kotlin 2.4.21 / AGP 9.1.1 / Gradle 9.3.1 / Compose 1.13.0-alpha02）

## 一、分三组，按"是否依赖被卡的 Compose 升级"划分

### A 组 · 性能相关，**当前工具链即可做**

| 依赖 | 当前 | 最新 | 与性能的关系 |
|---|---|---|---|
| **coil3** | 3.3.0 | **3.6.3** | 图片加载，**代码里 19 处引用**；直接关系 PR-A 与"图片加载不出来" |
| **kotlinx-coroutines** | 1.10.2 | **1.11.0** | 调度器行为，主线程任务分发 |
| **ktor** | 3.4.0 | **3.6.0** | 网络层，feed 分页加载 |
| **koin** | 4.1.1 | **4.2.2** | DI 图构建，影响启动 |

### B 组 · 常规维护，低风险

| 依赖 | 当前 | 最新 | 能否在 compileSdk 36 / AGP 8.13 上用 |
|---|---|---|---|
| room | 2.8.4 | 2.8.5 | ✅ |
| work-runtime | 2.11.1 | 2.12.0 | ✅ 实测要求 35 / AGP 8.6 |
| datastore | 1.2.0 | 1.2.1 | ✅ 无约束 |
| core-ktx | 1.16.0 | 1.19.1 | ❌ **1.19.1 要 compileSdk 37**；**最高可升到 1.18.0**（实测要求 36 / AGP 8.9.1）|
| activity-compose | 1.12.4 | 1.13.0 | ✅ 实测要求 36 / AGP 8.9.1 |
| material-icons-core | 1.7.3 | 1.7.8 | ✅ 无约束 |
| kotlinx-collections-immutable | 0.4.0 | 0.5.2 | ✅ |
| kotlinx-serialization | 1.10.0 | 1.11.0 | ✅ |
| kermit | 2.0.8 | 2.2.0 | ✅ |
| ksp | 2.3.5 | 2.3.12 | ✅ |

> **实测结论：androidx 正在陆续把门槛抬到 compileSdk 37**。`core-ktx` 已经越过（1.19.1 需要 37 + AGP 9.1），`activity-compose` 还停在 36。这意味着**停在 compileSdk 36 会越来越难跟进 androidx 更新** —— AGP 9 迁移不是"要不要做"，而是"什么时候被逼到"。决定时机的唯一变量是 `composeApp` 的应用模块重构。

> KSP 已从"Kotlin 绑定版本号"（`2.2.21-2.0.5`）切换到独立版本（`2.3.x`），所以它**不再强制和 Kotlin 版本同步** —— 这是升 Kotlin 2.4 的一个有利条件。

### C 组 · 工具链，**只有决定升 Compose 1.12+ 才需要**

| 项 | 当前 | 目标 | 状态 |
|---|---|---|---|
| Kotlin | 2.3.10 | 2.4.21 | 已验证不够（KGP 不支持 AGP 9 新 DSL）|
| Gradle | 8.14.3 | 9.3.1 | ✅ 已验证可跑 |
| AGP | 8.13.2 | 9.1.1 | ✅ 已验证可应用 |
| compileSdk | 36 | 37 | ✅ SDK 37.0 已装 |
| Compose | 1.10.3 | 1.13.0-alpha02 | ✅ 模块级零改动编译通过 |
| **composeApp 应用模块** | KMP + `com.android.application` | **AGP 9 无此组合的受支持路径** | ❌ **阻塞点** |

### 不要动

| 依赖 | 原因 |
|---|---|
| `composeBom` 2025.07.00 | 与 Compose 版本绑定，跟着 C 组一起动 |
| `compose-jetbrains` / `material-you` | 同上 |
| `kotlinx-datetime` 0.7.1 | Maven 上的 `0.8.0-0.6.x-compat` 是兼容专用构件，不是常规升级 |
| `core-splashscreen` 1.2.0 | 已是最新 |

### 顺带发现

| 项 | 说明 |
|---|---|
| `material-icons-extended` | **版本目录里声明了，但没有任何模块引用** —— 可删声明（无收益，纯清理）。因此 APK 未受 `material-icons` 膨胀影响 |
| 770 处 `Icons.*` | 全部走 core 图标集，正常 |

## 二、建议执行方式

**A/B 组与 C 组完全解耦** —— A/B 不需要 AGP 9、不需要 compileSdk 37、不需要重构应用模块。

### 分支 1：`chore/deps-refresh`（现在就能做）

只升 A + B 组，保持在 Kotlin 2.3.10 / AGP 8.13.2 / Compose 1.10.3 上。

验收：
1. `assembleDebug` 通过
2. 用切换工作量计数对比：每帧重组次数 **不得高于 1.96**
3. 图片相关场景（PR-A 的 24 次预热、主线程 0 次解析）不得退化

风险点：
- **coil3 3.3 → 3.6 跨 3 个小版本**，`ImageLoader` 配置 API 可能变动（19 处引用）
- **ktor 3.4 → 3.6**，client 配置可能变动
- core-ktx 1.16 → 1.19 可能抬高 minCompileSdk 要求 —— **需要先查**，否则会重现 compileSdk 37 的坑

### 分支 2：`spike/compose-1.13`（保留作证据）

不继续推进，除非决定重构 `composeApp`。它已经证明：Compose 1.13 的代码改动量为零，阻塞全在应用模块形态。

## 三、升级收益的边界（避免再犯"升级=变快"的假设）

1.13 相对 1.10 的 445 个新增类里：

| 类别 | 数量 | 对流畅性 |
|---|---|---|
| Style（`Modifier.style{}` 新 DSL）| 203 | ❌ 新 API |
| Text | 112 | ❌ **文本测量无改进** |
| Scroll | 45 | 部分 |
| Lazy（缓存窗口/预取）| 24 | ✅ 唯一相关 |
| Semantics（a11y）| 3 | ❌ **语义无改进** |
| Recompose / Image / Focus | 0 | ❌ |

**我们测出来最贵的两项（文本测量 16ms 帧、a11y 语义 13ms 帧），Compose 1.13 都没有改进。**

## 四、待确认

| 项 | 为什么重要 |
|---|---|
| core-ktx 1.16 → 1.19 的 `minCompileSdk` | 若要求 37，则 A/B 组也会被拖进 AGP 9 迁移 |
| coil3 3.6 的 `ImageLoader` API 变更 | 图片是已完成优化的部分，不能退化 |
| activity-compose 1.13 的 `minCompileSdk` | 同上 |
