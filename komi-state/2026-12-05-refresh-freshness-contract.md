# 刷新新鲜度契约：Details Refresh 与 Library 扫描

状态：设计方向已确认，实施、字段和数值未冻结  
关联：#1309、#1295、#1288、#1287  
台帐建议编号：`SCHED-REFRESH-FRESHNESS`

## 为什么单独提出来

Details 页的 Refresh 和应用库的强制扫描，最终都会写同一份 `installed_apps` 更新状态，但两边读到的 release 数据新鲜度不是同一套契约：

- Details 读本地 `CacheManager` 的 release 缓存；`cachedAt` / `expiresAt` 可查，release TTL 是 6 小时。
- Library 的 `checkForUpdates` 走 backend `getReleases`，不读本地 release 缓存；backend 副本可能旧到约 1 小时，且客户端拿不到它的时间戳。
- 两边都不记录“这次扫描来自源站还是旧副本”的统一字段。

结果：同一个 Library 行可能被“6 小时本地缓存”和“1 小时 backend 副本”轮流写入；后写的不一定更新。

## 必须先统一的语义

- **现实痛点与设计方向**：用户主动点击刷新期待的是“此刻源站的真实状态”，若悄悄用 1 小时的 backend 副本敷衍，或把请求失败返回成空列表覆盖掉原有更新提示，会直接摧毁用户对刷新按钮的信任。不可违背的方向是区分“手动只读源站拿真值”与“所有来源共用同一单调防回退门控写回”，且任何失败绝不覆盖既有有效快照。

不是线程优先级，也不是“哪个按钮更高级”，而是：

```text
谁的数据更新
谁的数据更旧
```

手动强制扫描必须满足：

1. 只读源站（GitHub / Forgejo），不读本地 cache。
2. 不把 backend 旧副本作为成功结果。
3. 返回 `releases + fetchedAt + source`，而不是只返回列表。
4. 源站失败要区分于“成功返回空列表”；失败不能覆盖 Library 快照。
5. 每个 tracked package 走普通 `checkForUpdatesWithReleases`。
6. 写入仍用 revision CAS + release publishedAt 防回退。
7. 成功扫描后写回 release 缓存，记录 `cachedAt` / `expiresAt`，供自动浏览使用。

自动检查可以继续使用缓存/backend 副本，但必须和手动扫描使用同一个结果结构，明确 `source` 和 `fetchedAt`。

### 所有来源共用的单调写入门控

源站、cache、backend 都不能让 Library 的已知状态倒退。来源只能解释读取策略，不能获得覆盖权：

- 内容新旧优先使用可获得的原始 release/asset `publishedAt`、`updatedAt`、版本和 digest 等证据；`fetchedAt` 只表示本次观测时间，不能证明内容本身更新。
- `revision CAS` 防止旧扫描晚到后覆盖新扫描；`publishedAt` 及现有 UpdateVerdict 规则防止旧 release 覆盖新 release。两者不能互相替代。
- 证据缺失或不可比较时标为未知，不能用本地文件 mtime 或本次扫描时间冒充源站时间，也不能据此覆盖较新状态。
- 源站返回旧内容时同样不得回写；cache/backend 的新鲜结果也不得被 direct 旧结果覆盖。失败、成功空结果、没有适用资产和提交失败必须区分。

每次扫描统一携带 `releases + source + fetchedAt + observedRevision`，只有通过同一门控的候选才能提交。

## 调度层需要记住的约束

- **现实痛点、方向与初版参数**：第一，后台自动 metadata 冷却若顺带禁用详情页手动刷新按钮，用户明知上游刚发包却按不动刷新；第二，浏览历史旧版本 tag 若顺手写进 `Library latest`，会让应用库误报版本倒退；第三，扫描开始前记冷却会导致慢网扫完时冷却早已失效；第四，不区分“存在 release 但无兼容 APK”与“无更新/失败”，用户会误以为刷新坏了反复猛戳消耗配额。不可违背的方向是：手动入口只受短期防连击与硬限约束而不受后台静默冷却禁用、浏览选择与库真值严格隔离、所有冷却统一始于 `Terminal`。下文出现的 `3~5s` 手动防连击、`3 分钟` 自动退避以及 6h 缓存 TTL 均属可按实测调优的初版参数。

- 手动 Refresh 的入口不能被 metadata re-poll 的 cooldown 禁用；cooldown 只限制 repo metadata 重拉。
- Refresh 不能因为页面当前没有 `installedApp` 就跳过同步；同步范围按发起时的 `repo.id` 决定。
- 每个包的失败隔离；`CancellationException` 必须向上传播。
- 浏览版本选择、切分类、切 package 只改 UI，不能写 Library latest。
- 显式资产偏好可以持久化 variant，但不能顺带把正在浏览的旧 tag/asset 写成 latest。
- `recordRefreshedRelease` 是显式偏好写入，不是 Refresh 扫描结果写入；生产调用清理后由 #1288 收敛。
- `hasUserPickedRelease` 只控制刷新后页面是否跳版本，不是写入门控。
- 用户重复 Refresh / 全库扫描时，在途或队列中已有同类扫描绝不追加第 2 轮（一律共享观察当前在途执行，有前台需求时提权）；**所有防连击手动短冷却（`3~5s`）与自动失败退避长冷却（`3 分钟`）必须严格在整轮扫描彻底结束（`Terminal`）那一刻才起算**，禁止在开始前记时间戳导致慢网扫完冷却早已过期。刚完成时显示实际检查时间和结果，并在短窗口内合并重复动作；未登录状态下若需落入匿名直连 `api.github.com` 强制刷新，直接按[未登录直连降级契约](scheduling-mechanical-contracts.md#22-冷却只读汇总凭据代次与未登录直连硬降级)返回 `AuthRequired` 明示未登录状态。用户已登录且明确坚持时可按 `userInitiated = true` 发起新的 direct attempt，但仍受 Gateway 额度和冷却约束。短窗口只合并重复用户动作，不能变成静默禁用 Refresh 的 metadata cooldown。
- 手动 Refresh 的成功不能只是拿到 release 列表，还要明确区分“有适用更新、源站无更新、存在 release 但无适用资产、源站失败、提交或 UI 发布失败”，避免用户知道有更新却反复刷新也看不到原因。

## 测试要求

- warm / stale cache + 手动刷新：必须发源站请求，返回源站值。
- 源站失败：不返回 cache / backend 副本，不写 Library。
- 成功空列表与失败可区分。
- Library 扫描与 Refresh 扫描交错：旧数据不能覆盖新数据，CAS 和 publishedAt 护栏都生效；direct 源站返回旧内容同样被门控拒绝。
- 重复 Refresh：同类 direct 在途 Join；刚完成时显示检查时间并在短窗口合并；明确强制的新 attempt 仍受额度限制，不能吞掉用户意图或耗尽配额。
- 结果存在 release 但不兼容、成功空列表、源站失败、DB 拒绝和 UI 未发布分别可诊断。
- 单包失败不阻断其他包。
- 页面浏览旧版后 Refresh：页面保留旧版，Library 独立到正确的最新版。

## 相关实现位置

- `core/data/.../cache/CacheManager.kt`：`cachedAt = now()`，`expiresAt = now() + ttl`，release TTL 6h
- `feature/details/data/.../DetailsRepositoryImpl.kt`：`getAllReleases` 的 cache / backend / direct 顺序
- `core/data/.../InstalledAppsRepositoryImpl.kt`：`checkForUpdates*`、`fetchReleaseWindow`、`recordRefreshedRelease`
- `feature/details/presentation/.../DetailsViewModel.kt`：`refresh()`、`syncLibraryUpdateState()`
- `feature/details/presentation/.../DetailsRoot.kt`：菜单 Refresh 的 cooldown 禁用

## 结论

在调度层设计里，手动刷新和自动检查不能只共用“同一个写入表”，还必须共用：

```text
同一份 release 扫描结果契约
同一个新鲜度标记
同一套 CAS + 防回退规则
```

否则同一个 Library 行会被不同年龄的数据源覆盖。
