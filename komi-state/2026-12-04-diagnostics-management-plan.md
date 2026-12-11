# Komi Store 诊断管理 PR 设计稿

状态：规划，未实现，未进入 #1287 / #1288 / #1295。
基线：最终确认的 #1287 head `3400e55e4`，该 head 已含 recorder、双平台 sink 与 `DIAGNOSTICS.md`。
独立分支：`feat/diagnostics-management`。
依赖：不依赖 #1288 / #1295；完整更新链验收使用合并后的三个 PR 加本 PR。

## 1. 边界

本 PR 接管“如何查看、筛选、清除和导出已经记录的日志”，以及统一的总容量预算、轮转和证据完整性：

- 统一逻辑历史、分页查询、按级别 / 组件 / 事件名 / 时间 / `operationId` 过滤
- 四个显示级按钮，只控制 viewer 显示，不控制录制
- 在 viewer 的显示选项里调整总缓存容量，默认 4 MB；单位和合法边界由设置实现明确
- 不设固定档位，不做二次确认或裁剪提示
- 一键清除全部日志
- 容量、轮转、缺口和损失计数
- 主动导出
- 双平台 viewer 入口

不接管：

- 把 recorder 从 #1287 搬走
- 生产者埋点、业务判定
- 新增 DB 表或迁移
- 自动上传、云同步、跨设备同步
- 旧 `app.log` / `session.log` / raw crash 文件导入
- 调度、FGS、下载行为修复

原因：生产者只依赖 `DiagnosticReporter`；管理页、显示偏好和导出不应进入 DB / Main / UI 的依赖图。现有 recorder 已经在 #1287 提供跨平台录制基础，搬迁只会扩大重叠范围。

## 2. 录制与显示解耦

这是本期最重要的语义：

```text
默认只持久化 WARN / ERROR
INFO / DEBUG 只在临时诊断期间录制，到期自动恢复 WARN
四个显示级按钮只决定 viewer 是否显示该级
```

默认显示 `WARN`、`ERROR`；`DEBUG`、`INFO` 默认隐藏。显示偏好持久化，重启恢复上次选择，首次使用或偏好无效时回到默认值。隐藏只影响查询和展示，不改变录制门槛，也不删除已写入记录。

临时采集有明确有效期和到期时间，只能影响新事件，不能找回开启前被过滤的事件。被当前门槛过滤的事件不得执行昂贵的快照生成、格式化或字符串构造；高频事件先聚合计数，再输出有界摘要。正式版的 `WARN` / `ERROR` 必须能独立诊断，不依赖此前的 `INFO` 链路。

## 3. 存储：统一预算、逐行记录与淘汰

保留一个应用级 `DiagnosticReporter` 和一个后台 writer，不再按严重级别固定比例隔离预算：

- 事件先按目录确定级别，再做字段校验、脱敏和大小检查；被采集门槛拒绝的事件不构造昂贵内容。
- 高频事件先聚合计数；队列快照只在阈值触发或明确诊断需要时复制不可变状态，并由后台异步写出。
- 磁盘为版本化的逐行结构化记录。legacy JSONL 是兼容编码之一，新格式可使用紧凑分隔符编码；viewer 与导出必须通过同一目录和解码器处理，不建立第二份历史。
- 每个独立事件、队列候选、快照头和快照尾各占一行。字段列顺序随 schema/catalog 固定，动态字符串限制字符集或使用可逆转义；未知版本和编码不得猜解。
- 快照尾记录实际候选条目数、截断数和已知丢弃数；缺尾、重复尾、错列或计数不符按不完整证据处理。

总容量由用户自定义，默认 4 MB；这是默认值，不是最低值或不可变上限，MB/MiB 的单位和输入边界在设置实现中显式定义，不能暗中互换。存储同时受单文件预算和总预算约束，所有活动文件与归档文件合计计入总预算，不能只限制归档数量或只计算封存段。

超总预算时优先淘汰最旧普通记录，并为关键 `WARN` / `ERROR` 保留空间。单文件轮转与总预算淘汰是两个动作，已轮转不代表总容量合规。

淘汰严格按最旧 `DEBUG` → `INFO` → `WARN` → `ERROR` 的顺序执行；`ERROR` 最后淘汰，但仍不得突破总硬上限。活动文件不得直接删除，必须先由单写者轮转，再串行处理淘汰。追加会使活动文件超过单文件预算时先轮转；单条记录不拆行、不跨文件，超过单文件预算的记录直接丢弃并计数。writer 维护活动/归档文件与字节 manifest，启动时与真实文件对账，删除失败不得宣称容量合规。

降低总预算立即启动有界、异步淘汰，直到重新合规；提高总预算只提高后续留存上限，不恢复已淘汰记录。降低单文件预算不重写历史文件，活动文件已超新值时在下一次追加前轮转。容量变化不改写既有记录内容、采集门槛或证据缺口。

输入合法值后立即应用，无需重启，配置持久化。非法输入保留旧值并在输入框内提示，不弹确认框。实际写盘失败按类别计数，不因为预算调高就保证写入成功；容量是逻辑上限，不预分配磁盘。

查询固定已确认上界；断尾、损坏记录、不支持版本保留可验证部分并标注限制。旧混合 `events.jsonl` 若属于结构化历史，启动时按原顺序校验并迁移，分配持久 `recordOrder`；中断重试不能重复导入。旧 raw 日志不导入。

统一契约已明确：默认 `WARN` / `ERROR`，临时 `INFO` / `DEBUG` 到期恢复；总容量用户可调且默认 4 MB，活动文件与归档文件共同计入。管理 PR 必须保持查询、viewer、导出和状态展示与该契约一致，不再恢复“四级持续录制”或固定分级预算。

机制参考只用于对照：Logback/NLog/Java FileHandler 用于单文件轮转与总预算，Kermit 用于等级过滤和惰性求值，OpenTelemetry 用于逻辑记录、时间、严重度、关联和结构化属性。任何库的默认容量、归档范围、文件名、淘汰方式或 SDK 都不冒充 Komi 现状。

## 4. 管理接口

放在 `core/domain/.../diagnostics/`，与现有 `DiagnosticReporter`、`DiagnosticRecorder` 同层。

```text
DiagnosticManagement
  observeStatus(): Flow<DiagnosticStatus>
  query(filter: DiagnosticFilter, cursor: String?, limit: Int): DiagnosticPage
  clearHistory(): ClearResult
  prepareExport(scope: DiagnosticExportScope): DiagnosticExport
```

模型：

- `DiagnosticRecord`：脱敏后的只读记录，包含版本化信封、级别、组件、事件、outcome、reason、operationId、stage、attemptId、`timestampUtc`、`observedTimestampUtc`、同进程 `monotonicMs`、持久 `recordOrder` 和允许的 data。
- `DiagnosticFilter`：级别集合、组件 / 事件名、时间区间、精确 `operationId`；没有全文搜索。
- `DiagnosticPage`：记录、不透明 `nextCursor`、已知覆盖范围；游标绑定快照、查询条件、各路读取上界和留存代次。
- `DiagnosticStatus`：总容量、单文件预算、活动/归档文件字节数、丢弃与截断数、写失败、损坏、清除代次、当前采集门槛及临时采集到期时间；另保留可用时间范围。
- `DiagnosticExport`：记录、build/schema/catalog 版本、容量范围、级别范围、采集门槛及到期时间、可用时间范围、已知损失和未知区间。

显示偏好属于设置层，作为查询条件传入，不进入 recorder。管理接口和 reporter 由同一个 `DiagnosticRecorder` 实例实现或组合，避免第二份历史。

## 5. 查询、导出与清除

### 查询

首版不引入索引数据库。后台读取全部已提交范围，解析校验后形成有界快照。所有级别共用 writer 分配的持久 `recordOrder`，逆序排列；时间戳用于展示和筛选，单调时钟用于耗时，不用时间戳代替排序分页。`recordOrder` 只代表存储顺序，关联仍用 `operationId` / `attemptId`。

- 游标不需要“上一条属于哪个级别”；快照内部保存所选各路的读取上界和留存代次
- 新增记录不插入已有分页，刷新后才进入
- 改显示级别或筛选条件从第一页查
- 空路正常返回零条；坏行 / 断尾 / 不支持版本跳过并标明哪一级不完整
- 所选级别被轮转移除时返回“历史已更新，请刷新”；未选级别轮转不能让游标失效
- 清除让所有游标统一失效

### 导出

- “导出当前结果”：遵守 viewer 的显示级别、操作 ID 等筛选
- “导出全部保留日志（含隐藏级别）”：显式选择才包含隐藏级别
- 导出注明实际级别范围、总容量与文件预算、采集门槛及到期时间、留存和缺口；隐藏只是显示选择，不证明对应事件曾被录制，也不是隐私保护
- 使用现有 `ShareManager`；不上传。

### 一键清除

- 一次确认后清除全部日志、历史元数据和待分享内部产物
- 保留显示偏好和容量设置，不能撤回外部副本
- 清除使用代次：旧排队项不能补写，新事件继续按统一总预算缓冲
- 全部存储位置清理成功才报成功，不另写清除事件
- 显示筛选、全不选或操作 ID 过滤都不影响清除范围

## 6. Viewer

放在 `feature/tweaks/presentation/.../diagnostics/`：

```text
DiagnosticsRoot
DiagnosticsScreen
DiagnosticsViewModel
DiagnosticsState / DiagnosticsAction / DiagnosticsEvent
```

页面结构：

- 顶部：四个显示级别按钮、总缓存容量输入框（默认 4 MB，单位和合法边界明确）、活动/归档占用与缺口提示
- 主区：可分页日志列表
- 筛选：四个级别按钮、组件、事件名、精确 `operationId`
- 详情：只展示允许字段；复制 `operationId`，一键按该 ID 过滤
- 顶栏：一键清除、导出（当前结果 / 全部保留）
- 空状态区分：没有录到、筛选无匹配、读取失败、部分历史缺失
- 全不选级别时显示“未选择要显示的级别”；不清禁清除和全量导出

四个按钮用 `KomiChip` 做独立多选项，标题为“显示级别”，提示“隐藏只影响显示，录制由采集门槛决定”。同一“显示选项”区域放“总缓存容量”输入框，默认 4 MB，单位和合法边界明确；输入完成（IME 完成或失焦）即应用，非法输入只做框内提示，不弹确认框。下方显示总预算、单文件预算、活动/归档占用和已知丢弃。临时 `INFO` / `DEBUG` 采集显示当前门槛和到期时间，不提供永久保持低级记录的选项。Android 窄屏换行；Desktop 优先单行并保留键盘操作。

导航：

- Android：Tweaks 的 Developer & diagnostics 进入
- Desktop：Tweaks 的 App 区加入口；不加一级导航
- `GithubStoreGraph`、`AppNavigation`、`ViewModelsModule` 接线

## 7. 旧入口收口

- Desktop `CrashReporter.install` 的 stdout/stderr tee 最迟随本 PR 撤掉
- 保留非持久平台调试输出
- 不把 raw crash 文件接入管理页
- Android `CrashLogs` 保持系统异常记录，但不作为第二份用户历史
- 现有分享入口改为管理接口的 `prepareExport`

## 8. 四级严重度

契约定义已经明确：

| 级别 | 含义 |
|---|---|
| `DEBUG` | 定向调查的实现细节 |
| `INFO` | 预期生命周期转换和正常结果 |
| `WARN` | 值得注意的异常或降级；操作可能继续或恢复 |
| `ERROR` | 操作失败或不变量破坏，需要调查 |

事件级映射：

| 事件 | outcome -> level |
|---|---|
| `db.migrationOutcome` | `upgraded` -> INFO；`salvaged` / `recreated` -> WARN；`blocked` / `failed` -> ERROR |
| `db.writeOutcome` | `committed` / 预期 `noWrite` / `casMiss` / 正常取消回滚 -> INFO；失败或已证实不变量破坏 -> ERROR |
| `update.decision` | `updateAvailable` / `noUpdate` / `insufficientEvidence` -> INFO |
| `update.applyOutcome` | `applied` / 预期 `notApplied` / `superseded` / 正常取消 -> INFO；`failed` -> ERROR |
| `ui.updateIndicator` | `visible` / `hidden` / `unknown` -> INFO |

当前实现的缺口：事件构造函数仍接收 `severity` 参数，`UpdateStore` 甚至根据 `severity == ERROR` 反推 `failed`。级别定义是清楚的，但决定权还没有完全收回事件目录。管理 viewer 上线前应在生产者 PR 里做一个小修：

- 为迁移、DB 写入、应用结果引入显式 wire name 的 outcome / 状态枚举
- 事件定义用穷尽 `when` 派生 `severity`，去掉 constructor 的 severity 参数
- 先确认事实，再派生级别；DB 与 Main 分别映射
- 增加 `DiagnosticEventSeverityTest`，锁定 wire name 和 level 映射

## 9. 提交拆分

1. `feat(diagnostics): add management query model`
   统一逻辑记录模型、opaque 游标、持久 `recordOrder`、过滤和内存测试。
2. `feat(diagnostics): retain line-oriented diagnostic history`
   统一总预算、单文件轮转、分级淘汰、损坏/截断/损失计数和同源解码；迁移首个结构化段。
3. `feat(diagnostics): clear and export diagnostic history`
   清除全部日志、显示偏好、当前结果 / 全量导出、覆盖范围与损失摘要。
4. `feat(tweaks): add diagnostic history viewer`
   四级显示按钮、清除、viewer、导航、双平台入口、旧 tee / share 收口。

## 10. 验收

- 默认只持久化 WARN/ERROR；临时 INFO/DEBUG 到期自动恢复 WARN；显示组合只改变 viewer，不改变录制结果
- 被过滤事件的昂贵格式化、快照和字符串构造不执行；WARN/ERROR 在没有 INFO 前缀链路时仍可独立诊断
- 活动文件与归档文件合计不超过用户总预算；默认 4 MB 且可调，合法边界和 MB/MiB 单位明确
- 追加使活动文件超过单文件预算时先轮转；单条记录不拆行、不跨文件，超限单条记录明确丢弃并计数
- 淘汰严格按最旧 DEBUG → INFO → WARN → ERROR 的顺序；ERROR 最后淘汰但不得突破总硬上限
- 活动文件不直接删除，必须先轮转；writer 串行追加、轮转和淘汰，删除失败不得报容量合规
- 降低总预算立即启动有界异步淘汰；提高预算不恢复旧记录；降低单文件预算不重写历史文件
- 同毫秒、时钟回拨、并发追加下由 `processSessionId + recordOrder` 保证排序，单调时钟只用于同进程耗时
- 快照缺尾、重复尾、错列、计数不符、未知版本和转义损坏均标为不完整证据；截断/丢弃计数准确
- 旧混合 JSONL 与紧凑记录经同一 viewer/export 解码；迁移中断重试不重复导入，容量或格式变化不改写历史
- 清除后旧队列和旧导出不复活；删除失败不报成功；容量和显示偏好按契约保留
- 仅凭导出按 operation ID 还原未变 rolling build 的 `decision -> db.writeOutcome -> applyOutcome -> ui.updateIndicator(hidden)`
- 对照同负载启动、滚动、下载，验证诊断 I/O、编解码和淘汰不进入热路径

## 11. 第一版不做

- 全文搜索 / 索引数据库
- 每级单独自定义容量；总容量统一配置，INFO/DEBUG 仅提供有期限的临时采集
- 跨设备、云同步、自动上传
- 旧 raw 日志导入
- 跨重启猜测因果链
- 崩溃强制刷盘
- 时间保留（容量已足够；将来如加也只能是可选次级上限）
- 调度 / FGS 修复
