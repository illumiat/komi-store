# 更新管线与数据库兼容层可扩展性设计指南

适用基线：
- A（DB PR）：`db/pr` @ `dc073b3894c`
- B（Main PR）：`pr/main-update` @ `73ffbeb3098`

本文档回答后续演进（UI PR、JS/多源 PR、新判据规则、DB27+ Schema 升级）应当沿哪条接缝扩展、哪些当前耦合点需要先松绑、以及哪些反模式严禁引入。

---

## 一、核心架构接缝现状诊断

双轴审查表明，当前 A+B 已经建立了两个稳固锚点，但也留下了三处会在未来扩展时引发散弹式修改（Shotgun Surgery）的硬耦合：

### 已稳固的锚点（保持不动）
1. **写栅栏与业务行物理隔离**：`update_fences(packageName, revision)` 独立成表，消除了整行覆盖回退 revision 的根源。
2. **纯函数判决核心**：`UpdateVerdict` 无平台与 IO 依赖，88 条用例可毫秒级回归。
3. **单一数据库转换入口**：`DatabaseConversion` 统一收口 `probe -> plan -> backup -> migrate/import/recreate`。

### 扩展前必须解开的硬耦合
1. **源模型硬绑 `GithubRelease` / `GithubAsset`（`Long` ID）**：
   `UpdateGateway`、`UpdateStore.ReleaseMatch`、`TrackedReleaseResolver` 直接消费 `GithubRelease` 并假设 `release.id: Long`、`asset.id: Long`。接入 QuickJS 自定义源或无数字 ID 的源（HTML 抓取、RSS、F-Droid repo）时，若不解耦，要么被迫用 hash 伪造 `Long`（碰撞风险），要么连改 5 个模块。
2. **判决结论与原因双轨分裂**：
   `UpdateVerdict.decide` 只返回布尔与标志位，`UpdateGateway` 事后调用 `UpdateEvidenceAssessment.gaps` 覆写 `Unknown`，再靠 `toOutcome` 反推 `UpdateReason`。每加一条新判据，必须在 `UpdateVerdict`、`UpdateEvidenceAssessment`、`UpdateGateway` 三处同步拼装条件，否则立刻产生枚举死代码或错误归因。
3. **持久化状态与 `updateMetadataJson` 非原子撕裂**：
   检查路径写 `updateMetadataJson`，但安装完成、外部安装、跳过版本、关闭检查、`Unmatched` 清标志时未同步更新或清空该列，且 UI 侧缺少响应式读取通道（只有单次 `suspend fun getUpdateOutcome`）。

---

## 二、五大必答架构问题与标准解法

### 1. 字符串 `releaseKey / assetKey` 如何进入证据与 DB 而不造假 `Long`？

- **原则**：绝不用 `String.hashCode().toLong()` 塞进 `installedReleaseId` / `latestReleaseId`。伪造数字 ID 会在跨源或脚本重算时静默碰撞，直接击穿 `releaseObjectChanged` 判据。
- **规范模型**：引入源无关的 `ObservedRelease` 与 `ObservedAsset`，标识采用不透明字符串：
  - GitHub / Forgejo 适配器在边界处格式化为 `"gh:123456"` 或保留 `key = id.toString()`；
  - JS / 自定义源直接使用发布页 URL、ETag 或复合键 `"tag:v1.2#apk"`。
- **DB 演进路径（DB27）**：
  - 新增 `TEXT` 列 `installedReleaseKey`、`installedAssetKey`、`latestReleaseKey`、`latestAssetKey`、`pendingInstallReleaseKey`、`pendingInstallAssetKey`；
  - 迁移时将已有非空 `Long` ID 平滑转为字符串回填，旧 `Long` 列在过渡期只读保留（供旧版降级导入 C3 兼容），新逻辑统一比较 `String?` key。

### 2. `UpdateReason` 与 `EvidenceGap` 由谁产出？

- **原则**：由 `UpdateVerdict.decide(evidence)` **单点直接产出** `UpdateDecision(availability, reason)`，废除 Gateway 事后猜原因和外置覆写 `Unknown`。
- **原因**：例如“无发布时间，但本地 APK SHA-256 与远端资产摘要已证实相等”，在业务上是确凿的 `UpToDate(INSTALLED_FILE_MATCH)`；外置的 `UpdateEvidenceAssessment` 因为看不见摘要匹配结论，会将其粗暴覆写成 `Unknown(RELEASE_TIMESTAMP)`。
- **扩展规则**：把证据缺失判定内聚进 `UpdateVerdict` 的各个决策分支——只有当某分支真正依赖某个缺失字段才能下结论时，该分支自己返回 `UpdateAvailability.Unknown(gaps)`。

### 3. 非检查写如何同步 `updateMetadataJson` 并以 `Flow` 供 UI 消费？

- **写入端不变量**：凡是调用 `UpdateStore` 改变 `isUpdateAvailable` 或 `installedVersion` 的操作，必须在同一事务内处置 `updateMetadataJson`：
  - 安装落地 / 外部安装对齐 / 关闭检查 / `Unmatched` 清零：同步将 `updateMetadataJson` 置 `NULL`（或写入对应 `UP_TO_DATE` 快照），严禁出现 `isUpdateAvailable == false` 但 `updateMetadataJson` 仍残留 `AVAILABLE` 的幽灵状态。
  - 跳过指定版本（`setSkippedReleaseTag`）：同步写入 `UpToDate(SKIPPED)`。
- **读取端契约**：
  - `InstalledApp` 领域模型**绝不暴露裸 `updateMetadataJson: String?`**（消除 Primitive Obsession，防止 UI 自行解析 JSON）；
  - 在 `data -> domain` 的 `toDomain()` 映射器内部直接解码为 `val lastCheckOutcome: UpdateCheckOutcome?`，随 `getAllInstalledApps(): Flow<List<InstalledApp>>` 和 `getAppByRepoIdAsFlow` 自然响应式推送给 UI，无需额外轮询接口。

### 4. DB27+ 发生列类型变更或语义破坏时，如何防止旧版错拷并保留恢复通知？

- **列类型契约化**：`SqliteSchemaInspector` 与 `TableContract` 不仅记录列名集合，还必须记录 SQLite 列亲和类型（`INTEGER / TEXT / REAL / BLOB`）。当新版某列类型改变时，旧版 `CompatibilityPlanner` 因类型不匹配拒绝按名盲拷，安全退入受控隔离或重建。
- **轻量级 Manifest 表**：在 DB27 引入单行表 `app_schema_manifest(id PRIMARY KEY CHECK (id = 1), schemaVersion INT, minReaderVersion INT)`：
  - 若升级仅做纯增列/新可选表（Additive），保持 `minReaderVersion = 26`，允许 v26 客户端通过 C3 `Import` 无损降级保留数据；
  - 若升级改变了现有列的单位或语义，提升 `minReaderVersion = 27`，旧客户端在 `probe` 阶段立即识别不兼容，走备份 + 重建，绝不静默读脏数据。
- **恢复事件持久化**：`DatabaseBootstrap` 必须由 Koin 单例持有（不能在 `initDatabase` 局部变量用完即弃），并将一次性 `DatabaseRecoveryNotice`（原版本、备份路径、丢弃表清单）暴露为域层接口 `DatabaseRecoverySource`，UI 消费确认后清除。

### 5. `SourceAdapter` 放在哪一层，才能让新增源免改仓库与 Gateway？

```text
core/domain/source/
  └── ReleaseSource (interface)
        suspend fun fetchWindow(target: SourceTarget, includePreReleases: Boolean): List<ObservedRelease>
        suspend fun resolveAsset(target: SourceTarget, assetKey: String): ObservedAsset?

core/data/source/
  ├── GithubReleaseSource      (GitHub REST + Backend 缓存降级)
  ├── ForgejoReleaseSource     (Codeberg / 自建 Forgejo)
  └── JsPluginReleaseSource    (后续 JS PR：QuickJS 沙箱执行脚本产出 ObservedRelease)
```

- **解耦效果**：
  - `InstalledAppsRepositoryImpl` 通过 `ReleaseSourceRegistry.forApp(app)` 获取对应源，拉取 `List<ObservedRelease>` 交给 `UpdateGateway`；
  - 404 资产重取与摘要不匹配重取同样调用 `ReleaseSource`，不再在 `InstalledAppsRepositoryImpl` 内写 `if (sourceHost != null) fetchForgejo... else fetchGithub...`。

### 6. JS 契约必须是双向的，不只是“脚本提供数据”

JS 很可能需要反向读取数据库状态，才能判断当前安装版本、更新结果和挂起安装。因此契约必须分成两个方向：

```text
JS -> host   SourceAdapter       脚本提供 ObservedRelease / ObservedAsset
host -> JS   ReadModel           脚本查询 InstalledApp / UpdateCheckResult / InstallState
```

#### host -> JS 只暴露读模型，不暴露 SQLite

```text
InstalledAppView
  packageName
  installedVersion
  installedVersionCode
  latestVersion
  latestVersionCode
  updateAvailability
  updateReason
  pendingInstallState
  installedAt
  boundAt

UpdateCheckResult
  availability
  reason
  missing

InstallState
  NotInstalled / Installed / AwaitingInstall / Settled / External
```

查询接口：

```text
listInstalledApps(): List<InstalledAppView>
getInstalledApp(packageName): InstalledAppView?
getUpdateCheckResult(packageName): UpdateCheckResult?
getInstallState(packageName): InstallState
subscribeInstalledApps(): Flow<List<InstalledAppView>>
```

规则：

- 只读，不能直接打开数据库文件，不能执行 SQL；
- 不暴露 `updateMetadataJson`、`update_fences`、`revision`、`pendingInstallStartedAt` 等存储字段；
- 不暴露 release/asset 的 `Long` 数据库主键，统一用不透明 `ReleaseKey` / `AssetKey`；
- 查询结果带 `snapshotRevision`，但该值只用于判断快照新旧，不能回写；
- 脚本侧写操作只能通过明确的 host action，不能借读接口修改状态；
- JS 运行在沙箱内，读接口和写接口都要按来源/权限隔离。

#### 双向契约的稳定性

```text
SourceAdapter 的输入模型   ObservedRelease / ObservedAsset
ReadModel 的输出模型       InstalledAppView / UpdateCheckResult / InstallState
```

这两组模型是 JS PR 的公开 API。内部 `UpdateStore`、`UpdateGateway`、DAO、fence 都不属于 JS 契约。以后 Kotlin 内部重构，只改映射层，不改脚本可见名字。

---

## 三、四大场景标准扩展手册（Playbooks）

### 场景 A：新增一个软件源（例如 GitLab 或 QuickJS 插件源）
1. 在 `core/data/source/` 实现 `ReleaseSource`，将外部 DTO 转换为 `ObservedRelease`（严禁把外部 DTO 漏进 `UpdateGateway`）。
2. 在 `ReleaseSourceRegistry` 注册新的 `sourceType` 路由。
3. **验证门槛**：`UpdateVerdict`、`UpdateGateway`、`UpdateStore` **零行修改**；补齐该源的 DTO -> `ObservedRelease` 契约单测。

### 场景 B：新增一条更新判据规则（例如新增渠道/签名/资产名规则）
1. 若需新输入字段，加在 `UpdateVerdict.Evidence`（纯值字段，带安全默认值）。
2. 在 `UpdateVerdict.decide` 内完成判断，并直接返回对应的 `UpdateReason` 或 `EvidenceGap`。
3. 在 `UpdateVerdictTest` 增加正向、反向及与 `skippedTag` / `detectAssetRebuilds` 正交组合的单测。
4. **验证门槛**：不在 `UpdateGateway` 外写二次 `if/else` 补丁覆写 Verdict 结果。

### 场景 C：升级数据库版本（DB26 -> DB27）
1. 优先采用**纯增量变更**（新增可空列或带 `DEFAULT` 列，新增独立表）。
2. 编写显式迁移 `MIGRATION_26_27` 与跨版本直达迁移（或保持迁移链完整），导出 `27.json`。
3. 更新 `DatabaseSchemaContract`：仅当缺少该列会导致现有 DAO 崩溃时才放入 `required`，否则一律放入 `optional` 以维持前向降级导入能力。
4. **严禁事项**：迁移 SQL 中严禁把新引入的业务时间戳回填为语义不同的旧列（例如严禁用 `installedAt` 冒充 `pendingInstallStartedAt`）。

### 场景 D：UI PR 接入 Unknown 状态与启动门控
1. **启动就绪门控**：根导航订阅单例 `DatabaseGate` 的 `StateFlow<DatabaseGateState>`：
   - `Preparing` -> 保持 Splash 或骨架屏（绝不渲染“已安装列表为空”）；
   - `Ready` -> 挂载依赖 DB 的页面，同时检查一次性 `DatabaseRecoveryNotice` 弹出提示条（含备份文件位置）；
   - `Recoverable / Blocked` -> 展示恢复引导页（重试打开 / 导出备份 / 确认重建），不在主线程调 `openBlocking()`。
2. **Unknown 状态展示**：直接读取 `InstalledApp.lastCheckOutcome`，当 `availability is Unknown` 时在详情页/更新列表展示低打扰的“版本证据不足（点击查看缺失项）”提示，不改变主更新计数徽章。

---

## 四、模块稳定边界与红线清单

| 层级 / 类型 | 可见性要求 | 允许依赖方 | 严禁行为 |
|---|---|---|---|
| `UpdateVerdict` / `UpdateCheckOutcome` | `public` (`core/domain`) | `core/data`, `feature/*` | 严禁引入协程、时钟、文件 IO、平台 API 或 `GithubRelease` |
| `InstalledApp` | `public` (`core/domain`) | UI / UseCase | 严禁携带 `updateMetadataJson` 等持久化序列化字符串 |
| `UpdateGateway` / `UpdateStore` | `internal` (`core/data`) | `InstalledAppsRepositoryImpl` | 严禁在 `judge` 证据收集阶段做无锁 DAO 落库；所有写必须在 CAS 事务内完成 |
| `UpdateFenceDao` | `internal` (`core/data`) | 仅 `UpdateStore` | 业务代码严禁直接调 `InstalledAppDao` 修改更新/挂起列而绕过 `UpdateStore` |
| `DatabaseBootstrap` / `DatabaseConversion` | `internal` (`core/data`)，经域接口暴露状态 | DI 组合根 | 严禁在 `Room.build()` 未实际建连前标 `Ready`；严禁局部创建后丢弃实例 |
