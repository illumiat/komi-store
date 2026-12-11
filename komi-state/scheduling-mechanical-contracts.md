# 非理想环境下沉、跨平台机制与模块间机械指令契约

[返回调度设计索引](2026-12-01-parallel-scheduling-design.md) · 版本：**v7** · 状态：现行核心契约（2026-12-10 细化落盘，补全全仓双向适配 8 条规则、各池最低保底 + 公共弹性共享区模型、高并发单源解耦补位、队列防塞爆铁律与拆分蓝图）。  
关联：[调度内核](scheduling-kernel.md) · [网络出口与预算](scheduling-network.md) · [页面需求](scheduling-scene.md) · [下载执行](scheduling-download.md) · [浏览缓存](2026-12-03-browsing-cache.md) · [诊断事件契约](diagnostics-contract.md) · [决策记录](2026-12-04-scheduling-decisions.md)。

## 0. 核心准则

> **总序与阅读分层（方向红线 vs 可调初版参数）**：Komi Store 运行在跨区弱网、频繁切换代理/VPN、匿名 60 次/小时配额极脆、桌面多盘与杀毒占锁、Android Doze 休眠等非理想环境中。只按理想路径设计的调度必然演变为死锁、误封或静默丢状态；而兜底若默默抹平现场，则会把上游 Bug 永远掩盖到生产环境。因此本文所有条款按两层阅读：**不可违背的设计目的与取舍方向**（确定性失败下沉、跨层有穷机械枚举、兜底必先留正式版可见日志）必须长期守住；文中标注的**具体秒数、次数与容量数字**（如 `15s/60s/180s`、`45s`、`L1=2s/L2=6s`、`3~5s / 3m`、`inFlightCap = 6~8`、`100/300/800ms`）均属服务该方向的**初版经验阈值**，允许后续凭遥测与真机实测调优，不得反客为主当作教条，更不得借调参改反架构方向。

1. **拒绝只考虑理想环境**：一切准入、重试、切路、停止、排队和落盘规则，必须同时定义断网、假 Wi-Fi、慢速窄水管、频繁切换 VPN/代理、上游 429、镜像延迟同步、底层 I/O 死锁、时钟失准、合盖休眠、文件独占锁与磁盘满时的确定性下沉路径。
2. **模块内部交流只传有穷机械指令**：底层模块完全不感知外部是主页、搜索、详情还是应用库；跨层通信收敛为固定枚举与单调时钟整数，由编译器穷尽 `when` 检查，禁止散落隐式 `if` 特例或靠字符串文本猜状态。
3. **不假设调度器自身零 Bug**：所有租约、事件唤醒、封禁状态机和队列清理都必须配备自愈兜底与真人手动破冰通道。
4. **凡触发兜底必先写正式版可见日志**：任何兜底分支被触发，第一步必须通过 `DiagnosticReporter` 上报至少 `WARN`（疑似状态泄漏或死锁直接报 `ERROR`）级别的结构化事件，严禁静默擦除现场掩盖上游 Bug；唯一防反炸保护是磁盘已满时日志层吞掉写盘异常暂存内存缓冲，不得反过来炸崩业务兜底。

---

## 1. 三道窄门机械指令协议

### 1.1 窄门一：执行适配器 → 通道闸门（单次尝试回报信号）

- **现实痛点与矛盾**：同一个 HTTP `404` 在不同语境下语义截然相反（已登录走 Backend 遇到私有库、镜像延迟未同步、权威源站真删库、旧资产直链过期），若由网关凭裸状态码臆断，必然把健康镜像/Backend 误杀进封禁池或截断合法回退；同时，弱网偶发抖动若累加硬故障会在窄水管下把唯一活路封死，全不降档又无法识别真实瘫痪通道。
- **不可违背的设计方向**：由贴近业务语境的适配器负责把网络/协议结果翻译为有限机械信号；轻度抖动只降档限流、绝不累加 `hardFailures`；非通道自身故障（如仓库真 404、鉴权失效、正常取消）对通道零惩罚。
- **具体机械设计与初版参数**：以下 6 种信号由适配器单次汇报（初版升档阈值 `2` 次清白成功、跳闸阈值 `3` 次连续 `HardFail`，可按实测微调）：

适配器（如 Ktor/OkHttp 请求封装）负责结合业务语境翻译底层 HTTP/IO 结果，向通道闸门只汇报以下 6 种机械信号之一，禁止让 `NetworkGateway` 凭裸 HTTP 状态码瞎猜业务含义：

| 机械信号 | 触发条件（含 404 三分类） | 通道闸门机械动作 |
|---|---|---|
| `Ok` | 200 / 304 等有效响应且内容格式合法 | `cleanSuccesses + 1`（满 2 次且无活跃僵尸时升回 `Normal` 并清零 `probeFailures`）；若封禁池非空且满足单飞条件，异步触发一次捎带探活 |
| `SoftGlitch` | 单次慢响应；重试后最终消化成功的轻度抖动；**`HopMissFallbackable`**（已登录时 Backend 404 可能为私有库，或下载镜像 404 未同步/路径不支持） | 仅将通道切入 `Cautious(target = 1, 禁预取)` 并重置 `cleanSuccesses = 0`；**绝不累加 `hardFailures`**（轻病绝不判死刑跳闸） |
| `HardFail` | 建连失败、DNS 失败、代理不通、三段硬超时、5xx、假 200 劫持（期望 JSON/二进制却返回 HTML 错误页）或字节校验损坏 | 切入 `Cautious` 且 `hardFailures + 1`；满 `3` 次跳闸进入封禁池；同时计入“连续连接异常检测窗口” |
| `RateLimited(durationMs)` | HTTP 429，或 GitHub `403` 且 `X-RateLimit-Remaining == 0` / 携带限流头 | 按 §3.4 时钟校准与上下双钳制锁定通道冷却到期时刻；冷却结束后自动落在 `Cautious(target = 1)` 慢起跑 |
| `TargetTerminal(kind)` | **`TargetNotFound`**（权威源站查仓库 404，或未登录时 Backend 404）、**`AssetLinkExpired`**（权威源站旧资产直链 404，交上层重解析最新 release）、`401` 鉴权失效、常规权限 `403`、调用方按时干净取消 | **通道零惩罚（不降档、不加计数）**；操作按具体 `kind` 结算 |
| `ZombieChanged(delta)` | 停止监督超时未退出 `+1`；底层最终退出确认 `-1`（异常崩退额外计 1 次 `HardFail`，慢收尾干净退出仅保持 `Cautious`） | 实时维护 `activeZombies`；`activeZombies > 0` 时通道最高只能处于 `Cautious`，达到 `hostCap` 时通道不可准入 |

### 1.2 窄门二：`NetworkGateway` → 调度协调器（准入裁决指令）

- **现实痛点与矛盾**：若先排队占槽再校验离线/鉴权，必败请求会白占队列与本地槽；若持本地槽死等网络冷却，本地任务会全盘饿死；若用 `250ms` 固定轮询重试，既会错失短冷却精准唤醒又持续空耗 CPU；若为排队者发短命预约券，取消回收与过期状态机会成倍膨胀。
- **不可违背的设计方向**：单一原子边界内先硬后软校验、多桶扣减部分失败必须全回滚、网关永不阻塞等待冷却或槽位、协调器靠无锁单入口 `pump` 遇阻跨通道跳过。
- **具体机械设计与初版参数**：以下 1 → 5 裁决优先级固定不变；唤醒随机抖动 `0~50ms` 为可调初版参数。

一次准入在单一原子边界内同时检查控制面/数据面池、冻结栅栏、单通道状态、上游冷却、请求滑窗与 5 个适用并发桶（全局、真实 `host`、`credentialGroup`、`trafficClass`、`source`）。多个拒绝条件同时存在时，严格按 **1 → 5** 的优先级只返回最硬的一条机械指令，部分登记失败必须全部回滚：

1. **`Grant(leaseId)`**：放行。租约在发放时硬件级绑定持有协程 `Job.invokeOnCompletion` 兜底自动归还。
2. **`FailFast(failureCode)`**：不可通过等待自愈的拒绝（缺 `WorkContext`、本机明确离线、`AuthRequired` 未登录直连受限、物理池被真僵尸占满 `ResourceStuck`）。协调器 **0 次重试**，立即结算。
3. **`SwitchHop(failureCode, retryAfterMs?)`**：当前通道处于封禁池或长冷却。协调器将单向路单指针 `hopIndex + 1` **立即切下一跳**；若已无下一跳，前台长冷却直接转 `FailFast(CooldownActive)`，短冷却转 `DeferUntil`。
4. **`DeferUntil(monotonicAtMs)`**：请求滑窗已满（按最早一条记录滑出窗口的精确单调时刻计算）或短冷却。协调器立即归还本地槽，按单调时钟定闹钟（加 `0~50ms` 抖动防同时唤醒），严禁固定间隔轮询。
5. **`WaitSignal(bucketId)`**：仅并发名额暂时满员。协调器立即归还本地槽，挂入**单入口顺序派单器 `pump`**；任一相关许可释放或闹钟到点时，由 `pump` 按 `ForegroundNeeded > NormalProgress > SpareCapacityOnly` 顺序逐个试探，遇到某通道满员/冷却直接跳过看下一个其他通道候选，不做复杂短命预约券，彻底消除惊群空转。

### 1.3 窄门三：调用方（UI / Worker）↔ 具名操作（`TaskHandle`）

- **现实痛点与矛盾**：若把页面名、镜像提示或自定义重试策略向下传入调度层，会让底层塞满页面特例且难以复用；反过来，若把未登录受限、限流冷却、磁盘满、资源卡死与普通断网混成同一泛化网络错误，UI 只能弹假“网络异常”或白屏，用户无从行动。
- **不可违背的设计方向**：调用方入参只表达当前需求紧迫度与真人手动意愿，不向底层泄漏页面身份；底层出参只收敛为有限可行动的用户语义，由各页面自行决定展示形态。
- **具体机械设计与初版参数**：入参收敛为 `demand` + `userInitiated` 两个机械字段，终态失败码收敛为以下固定 8 码。

**输入仅 2 个机械字段**（另配全局无参命令 `resetSoftState()` 供异常条或设置页一键软重置内存封禁与软计数）：

- `demand`: `ForegroundNeeded` | `NormalProgress` | `SpareCapacityOnly`
- `userInitiated: Boolean`：仅真人显式点击刷新/重试/下载时为 `true`（赋予单次破冰权，见 §4.3）；自动触发恒为 `false`。

**输出仅 1 个运行态快照与 8 个统一失败码**（各页面自行投影为缓存顶栏、跳动进度 `12/50`、状态文字或登录引导，底层零页面特例）：

- **运行态 `TaskStage`**：
  - `Queued(waitReason: WaitingSlot | WaitingCooldown | RetryingHop | WaitingDb)`
  - `Running(completedCount: Int, totalCount: Int)`
  - `Stopping`
  - `Terminal`
- **终态 `FailureCode`（全局固定 8 码）**：
  1. `AuthRequired`：未登录直连受限，或 `401` 凭据失效。
  2. `CooldownActive`：上游限流冷却中（附带剩余毫秒数）。
  3. `TargetNotFound`：权威源站仓库消失/无权访问，或 `single` 锁定镜像未同步（`MirrorNotFoundOrDelayed`）。
  4. `AssetExpired`：旧缓存资产直链失效，触发重新解析最新 release。
  5. `NetworkUnreachable`：本机离线，或路单上所有候选通道均跳闸不可达。
  6. `ResourceStuck`：同 key 旧僵尸经 L1+L2 等待仍未退出，或当前池物理槽位被僵尸占满，或 DB 准备超时/受阻。
  7. `InsufficientStorage`：目标分区空间不足，或自定义下载目标目录不可写（`TargetDirectoryUnavailable`）。
  8. `Unexpected`：其他未分类内部错误。

---

## 2. 控制面隔离、未登录降级、三态通道闸门与封禁恢复

### 2.1 三池物理隔离与登录期精准冻结契约

- **现实痛点与矛盾**：OAuth 登录与 Token 刷新恰恰是用户从“匿名 60 次/小时耗尽”或“业务僵尸占满池子”中脱困的唯一救命通道，一旦与业务共享 `globalMaxConcurrent`，就会陷入“因限流/满槽而无法登录解除限流”的死锁；但登录期间若为了省配额而一刀切冻结全应用 I/O，又会腰斩用户在途 APK 下载或破坏本地 DB 写。
- **不可违背的设计方向**：控制面（鉴权）与数据面物理分池隔离，严禁普通业务冒用控制面，也严禁用散落暗门绕过网关；登录期只精准冻结尚未开始的 GitHub API 新准入，绝不波及下载与本地持久写入。
- **具体机械设计与初版参数**：`ControlPool` 初版默认上限 `2`、`DataPool` 内 `Metadata`/`BulkTransfer` 各自设限与前台保留位均为可调初版参数。

拒绝在业务代码中散落绕过 `globalCap` 的暗门，直接在 `NetworkTrafficClass` 与 `NetworkGatewayConfig` 顶层拆分为独立容量池：

- **`ControlPool`（仅限 `AuthControl`：OAuth 登录、Device Flow、Token 刷新）**：独立小上限（默认 `2`），同样经过 `NetworkGateway` 校验、超时与诊断，但**绝不与业务 `DataPool` 共用 `globalMaxConcurrent`，也不受业务僵尸槽阻塞**，确保任何故障下用户永远能登录脱困。严禁普通业务请求冒用 `AuthControl`。
- **`DataPool`（业务数据面）**：内部对 `Metadata`（更新检查/浏览）与 `BulkTransfer`（大文件下载）各自设置独立并发上限与保底，防止一侧卡死把另一侧全盘拖死；并在共享桶上为 `ForegroundNeeded` 保留可见名额。
- **`AdmissionFence`（一等准入栅栏）**：用户进入显式登录/换号流程时，登录模块持有带超时兜底的 `AuthFreezeLease(scope = GitHubApi)`，机械挂起**尚未开始的 GitHub API 业务新准入**（省下旧匿名配额并防 429 弹窗干扰登录），**绝不冻结已在途的用户 APK 下载、本地 DB 写入与系统安装**；登录成功切入新凭据代次、取消或超时后自动释放栅栏并输出起止诊断事件。

### 2.2 冷却只读汇总、凭据代次与未登录直连硬降级

- **现实痛点与矛盾**：第一，若 Gateway 与 `RateLimitRepository` / `BackendRateLimitTracker` 各记一套冷却账本，状态必然脑裂并导致 Backend 429 对调度隐身；第二，未登录 IP 共享 60 次/小时配额而登录后拥有独立 5000 次/小时 Token，不按凭据代次隔离会导致用户辛苦登录后仍被旧匿名冷却白白拦住；第三，匿名直连 `api.github.com` 时若放任主页、搜索与详情刷请求，数秒内就会榨干 60 次/小时额度，把核心的已安装应用安全更新扫描彻底打瘫。
- **不可违背的设计方向**：单一只读冷却聚合源（不造第二套写账本）、凭据代次自动隔离旧冷却、匿名直连优先保底应用库核心扫描且对其余入口明示 `AuthRequired` 引导登录。

- **单一只读汇总源 `EgressCooldownSource`**：`NetworkGateway` 不新建第二套冷却状态账本，通过只读汇总接口统一读取 `RateLimitRepository`（GitHub）与 `BackendRateLimitTracker`（Backend）及未来站点限流头，堵住 Backend 429 对 Gateway 隐身的裂口。
- **凭据代次隔离**：`credentialGroup` 编码为不含敏感信息的身份代次，如 `github-core:anon` vs `github-core:auth#<sessionGen>`、`forgejo:<host>:anon` vs `forgejo:<host>:auth#<tokenGen>`（对接 [#1284](https://github.com/komi-store/komi-store/pull/1284)）。登录或换 Token 后代次自增，旧匿名冷却与滑窗立即隔离。
- **未登录直连硬降级 + 状态透明**：
  - `backend` 正常可用时，未登录请求正常走 `backend` 缓存（不消耗本机 IP 的 60 次/小时 GitHub 匿名配额）。
  - 一旦请求落到匿名直连 `api.github.com`（`github-core:anon`）：**仅放行最基础的应用库更新检查**；主页浏览、搜索、详情页直连、详情页强制刷新、预取**一律直接拦截并返回 `FailFast(AuthRequired)`**（注：在应用库直接点更新下载 APK 走 `github.com` / 镜像，不花 `api.github.com` 配额，不受影响）。
  - 主页与详情页收到 `AuthRequired` 必须明确向用户展示“当前未登录，直连受限，登录 GitHub 可解锁完整浏览与刷新”，绝不伪装成普通网络错误或白屏。

### 2.3 零加权三态通道闸门与捎带探活恢复

- **现实痛点与矛盾**：积分加权滑动窗口在低流量、单槽慢超时与跨时钟边界下极易失真或把偶发抖动累加致死；后台定时探针会在 App 闲置时持续耗电并空烧上游配额；永久死冷宫会让用户切换好 VPN/节点后主路再也起不来；若把封禁持久化到磁盘，则直接违背用户“修好网络后重启 App 即刻恢复”的直觉。
- **不可违背的设计方向**：单通道独立零加权三态机（不连坐）、闲时零主动探针、仅借真实流量单飞旁路探活、探通必须回 `Cautious` 经真实业务验证才转正、进程重启全清内存封禁记忆。
- **具体机械设计与初版参数**：`15s / 60s / 180s` 三档冷却、`2~3s` 探针超时、连续 `2` 次真业务成功升 `Normal`、`20 分钟` 静置自动解封均为可按实测微调的初版参数。

砍掉复杂的积分加权表与多状态滞回魔数，单通道（egress）严格独立维护以下 **3 态闸门**（通道间绝不共享状态，绝不连坐）：

```text
[Normal 正常全开 (按配置 cap 并发，允许预取)]
   │ (冷启动初始态 / 切网重置 / 遇 SoftGlitch / 遇第 1~2 次 HardFail)
   ▼
[Cautious 谨慎单槽 (target = 1，禁预取；未开始余量任务直接清退)] ──(无僵尸且真业务连胜 2 次)──► 回 [Normal]
   │ (连续 HardFail >= 3 / 通道僵尸满 hostCap / 上游 429)
   ▼
[封禁池 Tripped/Suspended：每个通道仅记 (probeFailures, lastTriedAtMs)]
```

封禁池恢复与防饿死机械规则：

1. **三档通道自身冷却**：`probeFailures == 0`（刚跳闸）冷却 **`15s`**；`probeFailures == 1` 冷却 **`60s`**；`probeFailures >= 2` 冷却 **`180s`**（保留低频重试，绝不设死冷宫永久弃疗）。
2. **唯一确定挑选序**：多个封禁通道均已过自身冷却时，按 **`(probeFailures 升序, lastTriedAtMs 升序)`** 挑选第 1 名——败得少的新挂通道优先救；同次数下谁先来、等得最久谁先试；试败后 `probeFailures + 1` 并刷新 `lastTriedAtMs`，自动退后，绝不在同一死通道上高频死磕。
3. **旁路捎带探活（无视抽屉级冷却，只认通道自身冷却 + 全局单飞）**：
   - 闲置不用 App 时 **0 后台定时探针**。
   - 只要封禁池非空，每当其他通道跑真实业务或发生重试时，若全局单飞探针锁空闲，旁路异步对已过自身冷却的首位封禁通道发 `1` 个 `2~3s` 短探针（不阻塞当前活路请求；单通道无备用路时不发双倍空探针）。
   - **防“假复活”霸占低级插队**：探针测通后通道仅回到 `Cautious(target = 1)` 试接真业务，**此时不清零 `probeFailures`**；若真业务紧接着又挂，直接携带原 `probeFailures + 1` 掉入更深档（60s/180s）；只有真业务连胜 `2` 次升回 `Normal` 才清零 `probeFailures`。
4. **三个硬复位快门**：
   - **应用进程重启**：**必定全部清空**所有通道封禁、跳闸与本地冷却记忆（纯内存状态，不跨重启持久化锁死），统一从 `Cautious(target = 1)` 重新给试水机会；
   - **网络/代理切换（`networkGeneration + 1`）**：所有因连接/超时封禁的通道立即拉回 `Cautious(target = 1)`（仅已登录账号级 `remaining == 0` 的上游 429 除外）；
   - **默认最长恢复保底**：封禁静置超过 `20 分钟` 自动过期退回 `Cautious(target = 1)`。

---

## 3. 路单、连接性与网速分离、多通道粘性选路与时钟校准

### 3.1 单向路单与两层等待计时

- **现实痛点与矛盾**：双向切换候选通道会在双边抖动时陷入 A↔B 乒乓死循环；GitHub 资产天然经 `302` 跳往 CDN，算作错误重试会耗光合法配额；50 个应用里只有 1 个仓库上游删库 `404` 若触发 WorkManager `Result.retry()`，会导致后台周期反复重扫全部 50 个应用；静态 `chunked(4)` 只要碰上 1 个慢包就会拖死整批，而固定整轮总超时在慢网下又会误杀 200 个应用的后半段。
- **不可违背的设计方向**：单次任务路单严格单向推进、正常重定向不扣错误配额、WorkManager 仅在全军覆没 0 成功时重试、批量扫描采用跨通道交错有界活跃窗与两段式释槽并改用进展看门狗。
- **具体机械设计与初版参数**：最大重定向 `3` 跳、`inFlightCap = 6~8`、连续 `45s` 零进展看门狗为可调初版参数。

- **路单单向推进**：每个任务生成有序候选路单（如 `[backend, github]`）与指针 `hopIndex`。遇 `SwitchHop` 或硬失败 `hopIndex + 1` 切下一跳，单次任务内绝不往回跳（防 A↔B 乒乓死循环）；遇 `WaitSignal` / `DeferUntil` 保持 `hopIndex` 原地续试。
- **跨域名 302 重定向**：如 GitHub 下载 `github.com → objects.githubusercontent.com`，必须先退原 host 许可、再申目标 CDN 许可，但**正常 302 跳转绝不扣减错误重试配额**（仅限制最大重定向跳数如 `3` 次防循环）。
- **外层 WorkManager 重试边界**：`UpdateCheckWorker` 只要本轮有应用成功查完（或仅个别仓库 404 / 未登录受限）即返回 `Result.success()`，绝不因个别坏包整轮重跑 50 个应用；仅当因断网/全通道不可达导致 **0 个应用查成（全军覆没）** 或 Worker 自身异常时才 `Result.retry()`。
- **有界流水线跨通道喂单**：废除静态 `chunked(4)`，`checkAll` 读取 `(packageName, sourceHost)` 按不同通道交错轮转喂入活跃窗口，外层限制在途未完结总包数 `inFlightCap = 6~8`（防 50 份大 JSON 积压内存 OOM），内部物理槽严格执行**两段式释放（退旧槽 → 申新槽，绝不持 A 等 B）**；整轮 `checkAll` 用“连续 `45s` 零进展看门狗”替代固定总时长，防止误杀 200 个应用的后半段。

### 3.2 连接性与网速彻底分离 + 连通性检测的“断网平反重置资格”

- **现实痛点与矛盾**：进电梯/断网会在几秒内同时打爆所有通道的失败计数，若不平反重置，走出电梯恢复信号后所有健康通道全被锁在封禁池里干等；但若只清零计数而不挂 `Offline` 总闸，又会立刻高频空转再撞死循环；而在地铁弱网这种“连得上但带宽极窄”的场景下，多请求并发互抢带宽会造成全员读超时，进而把无辜服务器误判成故障封禁。
- **不可违背的设计方向**：单通道故障不连坐；本机真离线时的“清零平反”与“挂起 `Offline` 总闸”必须成对生效；有字节流入的极弱窄水管只压并发保活、绝不封禁通道。
- **具体机械设计与初版参数**：短窗 `3` 次连接异常触发、`2s` 连通性探针、`30~60s` 探针冷却、`>= 1~2 KB/s` 最低存活流速为可调初版参数。

1. **单通道连接性不连坐**：1 个通道服务器故障 + 1 个通道被墙连续炸两个在中国区属常态，只各自记在该通道自己头上，绝不推定“全网断了”而连坐第 3 条可用通道；同路单剩余待办包在安检门内存里 0ms 秒拒结算。
2. **本机连通性裁判与平反重置权**：
   - 当极短窗口内连续发生 `3` 次连接异常时，触发单飞本机连通性检测（只认系统底层 `VALIDATED` 网络状态或本土/全球高可达基础连通端点，`2s` 超时，**严禁拿可能被墙的海外业务源站自证**）：
     - **确认本机确实无外网** → **行使重置权**：平反清零本次断网窗口内无辜受牵连通道的失败/封禁计数，**同步将总闸挂起为 `Offline` 快速结算当前排队任务为 `NetworkUnreachable`**（防原地清零立刻再撞死循环）；待网络恢复或用户手动刷新时总闸打开，所有通道清白起跑。
     - **确认本机外网畅通** → **不重置**：坐实为对应通道自身故障，保留其计数，并给连通性检测自身加 `30~60s` 冷却防重复探测（已收到服务器 HTTP `429` 响应的通道说明当时网通，不在平反范围内）。
3. **网速窄水管校准（独立于连接性）**：
   - 若请求已建连成功且有字节流入（或各通道建连正常但均在读响应体时慢超时），统计全局在途总吞吐率 `globalBytesPerSec` 识别为极弱网窄水管：
   - **绝不封禁通道**；机械将**全局总并发临时收紧到 `1` + 暂停预取与后台批量**（窄水管一次只喂饱 1 个前台请求，防 4 个互抢同归于尽），且只要该请求维持最低存活字节流速（如 `>= 1~2 KB/s`）即保活不误掐；吞吐回升后恢复并发。

### 3.3 多通道选路：够用即粘性锁死 + 低频懒重评

- **现实痛点与矛盾**：冷启动前发主动测速会阻塞首屏渲染并额外消耗限流配额；而依赖易抖动的历史吞吐排行频繁重排通道，不仅破坏 TLS/HTTP 连接池复用，还会在弱网下制造持续断流横跳。
- **不可违背的设计方向**：业务永不阻塞等待测速、单通道/配额保护主备路禁做延迟竞速、多镜像只要满足可用底线即粘性锁死且永不打断在途连接。
- **具体机械设计与初版参数**：首字节 `<= 1.5~2s`、大下载 `>= 300~500 KB/s`、`60s` 软切防抖冷却、`15~20 分钟` 低频重评、`50%+` 胜出迟滞均为可调初版参数。

1. **所有业务 0ms 等测速，单通道彻底禁主动测速**：路单候选 `<= 1`（或 `single` 固定镜像）时严禁发任何主动测速探针；配额保护型主备路（`backend -> github`）只要 `backend` 健康固定走 `backend` 省配额，不比几毫秒延迟。
2. **多镜像竞速型（`smart` 模式）放弃不可靠的高频吞吐排行**：
   - **够用即粘性锁死（`stickyChannel`）**：只要当前锁定通道未报错且高于满意底线（小请求首字节 `<= 1.5~2s`，大下载稳定速率 `>= 300~500 KB/s`），**100% 锁死复用，0 探测、0 双发、0 切换**（即使刚切 VPN，第 1 下仍直接试当前粘性通道，够快就继续用）。
   - **跌破底线才换 + 60s 软切换防抖锁**：硬故障允许立即换下一个未封禁通道；因变慢触发的软切换强制带 **`60 秒` 最小驻留冷却**，防在地铁弱网里所有通道都慢时每几秒来回断流横跳。
   - **15~20 分钟低频懒重评**：仅当距上次选路满 `15~20 分钟` 且正好有新任务发起时（闲时 0 请求），顺手做 1 次低频探测（可借 `500ms` 错峰或空闲短探）；仅当备选比当前通道**显著快出 `50%` 以上**才更新粘性首选，绝不打断在途连接。

### 3.4 统一停滞看门狗（切网与改代理合并）与时钟双钳制

- **现实痛点与矛盾**：系统切网或切换 VPN 后，旧 TCP 连接往往进入无 FIN/RST 的半开黑洞，死等常规读超时会长时间卡死界面；但若把切网断流算作通道故障又会冤枉封禁源站。此外，设备本地墙钟偏快会让 `reset - now <= 0` 触发 429 无限死循环，本地墙钟偏慢或反代返回脏 `Date` 头又会把用户锁死数小时。
- **不可违背的设计方向**：用同一单调时钟停滞看门狗统一覆盖常态、切网与改代理三类场景（切网短容忍且限次免责）；上游限流冷却坚持外部时间优先校准与硬区间双钳制，彻底杜绝 0 秒死循环与数小时久锁。
- **具体机械设计与初版参数**：三档停滞容忍 `10s / 1.5s(限 2 次) / 0s` 与冷却钳制区间 `[60s, 15m/65m]` 均为可调初版参数。

- **同一个字节停滞看门狗（Stall Watchdog）分 3 档容忍阈值**（不另写第二套切网巡检器）：
  - 平时没切网：零字节停滞满 **`10s`** 断流，记通道 1 次超时故障；
  - 系统刚切网（`networkGeneration + 1`）：旧代次连接容忍窗立即收紧到 **`1.5s`**（有字节在流的继续跑，半开死连接 1.5s 速断），标为**切网免责重连**（不记通道故障、不扣错误重试配额，单任务最多免责重连 `2` 次防边缘闪断死循环）；
  - 用户手动改 App 内代理或指定镜像：容忍窗变 **`0s` 立即断旧流**，元数据按新配置重发，大文件下载按新配置直接走 `Range` 续传。
- **单调时钟与外部时间校准双钳制**：
  - 内部所有滑窗、超时、冷却、看门狗一律使用含休眠推进的 `MonotonicClock`；
  - 解析上游 429 冷却时长优先级：**相对 `Retry-After` 秒数 > `X-RateLimit-Reset` 减去同响应合法 HTTP `Date` 服务器时间头 > 本机墙钟差值**；
  - **统一硬钳制始终生效**（防不标准 HTTP 缺 `Date` 头、反代缓存旧 `Date` 头或手机时间快慢）：凡明确限流响应，换算结果一律钳制在 **`[60 秒下限保底, 上限封顶]`**（GitHub API 封顶 `65 分钟`，Backend / 镜像 / 其他站点封顶 `15 分钟`；触发钳制必记 `WARN` 日志）。

---

## 4. 聚合扫描、注册注销、僵尸隔离与防自身 Bug 保险丝

### 4.1 `checkAll` 聚合扫描 4 条死规则

- **现实痛点与矛盾**：若在途扫描期间再追加第 2 轮会双倍消耗配额并拉长尾部等待；若在扫描开始前记录冷却时间戳，慢网扫 4 分钟完成时 `3m` 冷却早已过期导致立刻重触发；若全失败仍更新 `lastSuccessfulCheckAt`，会向用户谎报“刚刚检查过且无更新”；若 `checkAll` 取消时死等被详情页共享的单包会卡死应用库取消，粗暴强停又会误杀详情页。
- **不可违背的设计方向**：在途仅共享不叠轮、所有冷却严格自整轮 `Terminal` 起算、只有至少产生有效成功结果（或空列表）才刷新上次检查时间、取消只解绑自身等待并允许中途新包差集补齐。
- **具体机械设计与初版参数**：手动按钮 `3~5s` 防连击短冷却与自动静默触发 `3 分钟` 失败退避为可调初版参数。

1. **队列或运行中已有扫描时绝不追加第 2 轮**：后续触发一律只共享观察当前在途这唯一一轮（有前台需求则提权），绝不在队尾再排第 2 轮。
2. **冷却一律在“整轮扫描彻底结束（`Terminal`）”后才起算**：彻底修掉“扫描开始前记时间戳导致慢网扫完冷却早已过期”的漏洞；结束后用户手动按钮带 **`3~5s` 短防连击冷却**，页面自动静默触发带 **`3 分钟` 长退避冷却**；UI 展示的 `lastSuccessfulCheckAt` 仅在本轮 `total == 0 || completed > 0` 时更新。
3. **取消解绑不干等**：`checkAll` 被取消时，无其他等待方的子包立即撤队/停止；正被详情页共享 Join 的单包仅执行 `detachWait()`（绝不取消详情页任务），且 `checkAll` 解除自身关联后立即返回 `Cancelled`，不被详情页子包拖住。
4. **中途新包差集补齐**：新 `checkAll` Join 在途扫描时核对待检包集合，复用在途单包结果并自动补齐新增差集包，0 重复发包、0 漏检。

### 4.2 需求注册与注销主机制 + 两道带日志兜底

- **现实痛点与矛盾**：Compose 重组与多页导航极易漏写对称注销，导致已滑出屏幕的页面需求持续偷跑网络与内存；但如果页面一瞬间滑出或被子页短暂遮挡就立即硬杀在途请求，用户快速返回时又会引发重复下载；而若指望队列满溢淘汰替代主清理，则会把 UI 泄漏 Bug 长期隐藏到线上溢满才爆发。
- **不可违背的设计方向**：以“逻辑实例 `sceneId` + 当前视口快照自动差集注销”为唯一主清理机制，未开跑秒撤而短遮挡留缓冲、用户已受理下载与页面脱钩；任何兜底清理必须先记 `WARN` 日志暴露漏注销点。
- **具体机械设计与初版参数**：未开始排队项 `0ms` 秒撤、在途短遮挡 `300~500ms` 宽限窗为可调初版参数。

- **主机制（日常 99% 靠它清空无效工作）**：
  - 按页面逻辑实例 `sceneId`（横竖屏旋转不换号）幂等登记 `(sceneId, workKey)`；滚动列表直接提交**当前视口需求集合快照**，不在新集合内的旧项**自动差集注销**，从根源杜绝漏写注销。
  - **未开始排队项 `0ms` 秒撤**；已在途且无共享的短请求在“页面真关闭”时立即停，在“页面暂被子页盖住或微滑出界”时给 `300~500ms` 短宽限防快速往返重下；多处共享时只撕自己的票，票数归 `0` 才真取消（**用户已受理的 APK 下载归下载宿主所有，与页面 `sceneId` 完全脱钩**）。
  - 通道处于 `Cautious`/封禁（禁预取）时，未开始的 `SpareCapacityOnly` 任务立即清退，不挂在内存里傻等。
- **两道兜底（触发必先写 `WARN/ERROR` 诊断日志）**：
  1. 页面从导航栈销毁时统一调用 `closeScene(sceneId)` 连根清除残留票据（若发现非空残留漏票，记 `WARN` 抓漏注销代码）；
  2. 队列按**唯一 `WorkKey`**（非 waiter）计数，真顶到硬上限时：已受理下载绝不静默踢除（新请求返队满），浏览类先记 `WARN` 再踢最老的 `SpareCapacityOnly`。

### 4.3 僵尸槽三阶梯与防自身 Bug 的 4 根自愈保险丝

- **现实痛点与矛盾**：底层阻塞调用尚未退出时，若凭计时器提前宣称终态并开“破上限逃生槽”，旧僵尸苏醒后会突破硬并发上限或与新任务并发写坏同一 `.part` 文件；但无止境死等又会把整条队列锁死，且一旦调度器自身出现漏释放/漏唤醒/误封 Bug 而没有真人破冰出口，用户会被彻底卡死。
- **不可违背的设计方向**：能证明网络流已断即先还网络槽、同文件写锁严格互斥超时返 `ResourceStuck`、严守物理并发硬上限不叠死线程，同时为调度器自身 Bug 留好带日志自愈与真人单次破冰/一键软重置逃生通道。
- **具体机械设计与初版参数**：同 key 复查 `L1 = 2s` / `L2 = 6s`、`2~3s` 非空慢心跳与 `stopConfirmTimeoutMs` 均为可调初版参数。

- **真僵尸（发出 `cancel` 后超 `stopConfirmTimeoutMs` 仍未退出）**：
  - 响应流已确认关闭、仅本地文件收尾卡住时：**立即归还网络许可**，只继续锁冲突文件 key；
  - 同 key 新请求遇旧僵尸按 **L1(`2s`) → L2(`6s`)** 两段等待复查（期间不占通道，若旧僵尸退完立即正常接上）；满 8 秒仍不退则安全返回 `Failed(ResourceStuck)`，绝不并行写同一 `.part` 文件；
  - 池级严守物理硬上限（做法 A）：单通道僵尸满 `hostCap` 标封禁切备路，单池物理槽全被真僵尸占满时返 `Failed(ResourceStuck)`，绝不开破上限逃生槽叠加死线程。
- **防调度器自身 Bug 的 4 根保险丝**：
  1. **防漏还槽 Bug**：每张 `Lease` 硬绑 `Job.invokeOnCompletion` 自动归还 + 超长寿命协程已死对账强制回收（记 `ERROR("LeaseLeakRecovered")`）；
  2. **防漏唤醒 Bug**：等待队列非空时每 `2~3s` 慢心跳自检，若池有空位且无冷却却无人运行，强制踹醒 `pump`（记 `WARN("MissedWakeupRecovered")`）；
  3. **真人手动破冰权**：`userInitiated == true` 时，除“同文件物理写锁”外，允许穿透本地软封禁/软冷却放行 `1` 次短超时真实试探，不让状态机误判把真人锁死；
  4. **一键软重置**：`resetSoftState()` 清空内存封禁与非在途软计数并重触发 `pump`。

---

## 5. 四大平台（Android / Windows / Linux / macOS）底层差异与机械适配

- **现实痛点与矛盾**：Android 专属 API（`elapsedRealtime`、`StorageManager`）在桌面不可用，而 Linux `CLOCK_MONOTONIC` 睡眠停表、`ext4` 5% root 保留区、Windows 多盘符以及 Windows Defender 实时扫毒对 `.exe/.msi` 的短暂独占锁，如果直接漏进核心调度层，会表现为“合盖醒来假超时、下完 200MB 安装包改名失败被误删、或下载器越界清空 `BrowsingCache`”。
- **不可违背的设计方向**：把 OS 底层怪癖下沉封死在平台适配层；绝不因杀毒短暂占锁作废已下完文件；绝不让下载器跨界清理浏览缓存；DB 准备期不渲染假空态，坏库 0 发包。
- **具体机械设计与初版参数**：下表 `5_000ms` 睡眠跳变阈值、`100ms → 300ms → 800ms` 占锁退避、`+50MB/+10MB/20MB` 分区安全余量、`<= 500ms` 退出刷盘与 `15s` DB 准备上限均为可调初版参数。

| 机制维度 | Android（`minSdk = 26`） | Windows / Linux / macOS（Desktop JVM） |
|---|---|---|
| **单调时钟与睡眠唤醒** | 强制使用 `SystemClock.elapsedRealtime()`（改系统时间不跳变，Doze 深度休眠照常走表）。 | `System.nanoTime()` 在 **Linux Suspend（`CLOCK_MONOTONIC`）** 与 **Windows 休眠** 时会停表。桌面时钟每次比对墙钟与 `nanoTime` 增量：若 `wallDelta - nanoDelta > 5_000ms`（确认睡眠唤醒），将睡眠时长补算给冷却/封禁解锁时间，并同步触发 `networkGeneration + 1`（绝不误判在途计时为负）。 |
| **断网、TUN 与代理切换感知** | `ConnectivityManager` 网络回调与 `NET_CAPABILITY_VALIDATED`。 | 无统一系统推送。基于纯 JVM **活跃非回环 `NetworkInterface` IP 集合 + 当前生效代理配置（含 Windows 系统代理/Wintun、Linux `HTTPS_PROXY`/`ALL_PROXY`/`tun0`）** 生成轻量指纹，在新请求间隔或连接报错时懒比对：空网卡即离线 `Offline`，指纹变化即 `networkGeneration + 1`。 |
| **文件独占锁与杀毒软件抢锁** | POSIX 语义，流关闭后原子 `rename` 直接完成。 | **Windows NTFS 强制共享锁 + Windows Defender 实时扫毒**：`.exe / .msi` 刚写完关闭流时，杀毒软件常占锁 0.5~2s 导致 `.part` 改名抛 `AccessDeniedException`。必须严格先 `close()` 流再改名，遇占用锁走 **`100ms → 300ms → 800ms` 短退避重试**（绝不直接作废已下完的 200MB 文件），仍被锁记 `WARN` 保留文件；僵尸未松句柄前延后异步清孤儿 `.part`。 |
| **存储空间检查与磁盘分盘** | 使用系统原生 **`StorageManager.getAllocatableBytes` + `allocateBytes(fd, remainingBytes)`** 预占磁盘块（系统已扣保命水位并由系统统一回收全机系统缓存，**严禁下载器跨界清理自家 `BrowsingCache`**；不做中途 4~8MB 轮询）；不足时可拉起 `ACTION_MANAGE_STORAGE`。 | 无 `StorageManager`，且存在 **Windows 多盘符（C:/D:）** 与 **Linux 多挂载点 + `ext4` 5% root 保留区**。对目标目录调 `Files.getFileStore(targetDir).usableSpace`（按断点续传**剩余未下差额**算）：与 DB 同分区要求 `>= 差额 + 50MB`，异盘要求目标盘 `>= 差额 + 10MB` 且 DB 盘 `>= 20MB`；**禁止在桌面端同步写零预占大文件卡死磁盘**。 |
| **运行内存（RAM）与窗口生命周期** | Android 14+ 已废弃运行期 `TRIM_MEMORY_RUNNING_*`；前台靠流式小缓冲 + 固定 `inFlightCap` 静态锁死内存峰值，后台靠 `TRIM_MEMORY_UI_HIDDEN / BACKGROUND` 由 Coil 释放内存 Bitmap 并按 §4.2 撤预取。 | 窗口最小化/失焦绝不降级下载与扫描；点击窗口 `×` 关闭进程（或 Linux `SIGTERM`）时，给在途下载 `<= 500ms` 刷盘并持久化断点 `offset`；Windows UAC / Linux `pkexec` 外部安装弹窗在调度器外运行，0 槽位占用。 |

*(注：桌面与移动端逛页面写 `BrowsingCache` 遇磁盘已满时，一律记 `WARN` 兜底日志并静默跳过落盘，内存已拉到的数据照常给页面渲染展示，绝不向浏览用户报错。DB `Preparing` 期间不闪“0 个应用”假空态、排队不占网络槽、超 `15s` 记 `ERROR` 报超时；`Recoverable/Blocked` 时需落库任务 0 发包停手；DB 事务内严禁夹带网络/哈希/文件慢活。)*

---

## 6. 自定义下载路径（Issue #881）预留契约与目录安全红线

- **现实痛点与矛盾**：除下述整目录清缓存误删用户文件的致命风险外，还存在两个典型边界矛盾：其一，下载中途或暂停期间若用户更改默认下载路径，动态切换目标目录会导致 `.part` 路径丢失或跨分区无法原子改名；其二，用户指定外置移动盘/非系统盘通常是为了规避系统盘空间不足或隔离文件，一旦拔盘或无权限时静默回退到默认 C 盘，既违背用户意图又可能直接撑爆系统盘。
- **不可违背的设计方向**：三目录职责物理隔离并只按登记路径精确删包、任务受理即锁定目录快照、`.part` 与成品质检同分区零拷贝原子改名、目录不可写即显式失败绝不偷降级。

> [!CAUTION]
> 现存代码中 `CacheRepositoryImpl.clearCache()` 调用 `FileLocationsProvider.clearCacheFiles()` 对下载目录执行整目录递归删除（`SCHED-BUG-CACHE-CLEAR` 根因）。在接入自定义下载路径（[#881](https://github.com/komi-store/komi-store/issues/881)）前后，**永远禁止对任何下载输出目录执行 `deleteDirectoryContents` 整目录清空**，否则用户一旦将下载路径设为 `D:\Downloads` 或桌面，点“清除缓存”将导致用户私人文件全部被删！

在存储与下载调度接口中提前预留 `DownloadTargetResolver` 位置并锁定 4 条机械边界：

1. **三目录职责硬分离**：
   - `browsingCacheDir`：应用私有网页/图片/文本缓存（“清浏览缓存”**唯一**允许清理的目录）；
   - `downloadOutputDir`：默认下载目录或用户自定义目录（桌面自定义文件夹路径 / Android 受控目录或 SAF 目标）；
   - 若需清理已下载安装包，**只能按数据库/下载工单明确登记的受管文件绝对路径逐个精确删除**。
2. **任务受理锁定目标快照（`targetDirSnapshot`）**：
   - 每个下载工单在受理/创建时持久化锁定自己的目标目录快照；下载中途或暂停期间用户在设置页修改默认下载路径，**仅对新发起的下载生效**，在途/续传工单继续使用原锁定目录，杜绝半路换盘找不到 `.part` 或跨分区无法原子改名。
3. **同分区 `.part` 与拔盘显式报错**：
   - `.part` 建在 `targetDirSnapshot` 同一分区/目录下，确保空间检查命中真实目标盘且完结改名为零拷贝原子操作；
   - 若自定义目录所在移动硬盘 / U 盘 / SD 卡被拔除、目录不存在且无法创建或无写权限，准入前直接返回 `FailFast(InsufficientStorage / TargetDirectoryUnavailable)` 提示用户重选或确认回退，**严禁静默偷存回默认 C 盘**。
4. **设置页唯一归属预留**：对齐 [设置子页面导航改造](settings-navigation-plan.md)（`SCHED-SETTINGS`），上线时唯一归入「存储与缓存」分类，不在未实现前预建空 UI 分支，也不在多个分类重复放置控件。

---

## 7. 全仓模块与底层客户端双向适配的 8 条第一性规则与缓冲契约（v7）

- **现实痛点与矛盾**：若仅把应用库 `UpdateTasks` 接入调度网关，全仓其余 13 个 `feature/` 模块与 13 类底层网络客户端仍会通过裸 `HttpClient`、全局常驻 `appScope` 泄漏、无 `Job` 连点叠加、静态单锁串行探图、`Authenticator.setDefault` 进程级污染、以及无防抖/无缓冲的 UI 直刷持续穿透网关，造成切 Tab 后台偷跑、双栏切换旧详情永不释放、关闭探测弹窗仍占网、点清除缓存删光在途下载、以及快滑页面闪烁红框和主线程卡顿。
- **不可违背的设计方向**：所有出网与跨生命周期任务必须与调度层建立**双向适配闭环**——上层页面/弹窗/导航按票据精确声明与注销需求，底层客户端统一收编去黑盒长重试与全局静态污染，JS 动态源在调度控制头与用户展示载荷之间硬隔离，UI 与图片链路用机械缓冲与有界并行消解抖动与堵塞。
- **具体机械设计与初版阈值**：以下 8 条第一性规则为全仓改造的硬性验收基准，其中毫秒窗、并发数、缓存条数与字符上限为可按实测微调的初版阈值。

### 7.1 规则一：位置 + 内容 ID 票据注销与不可见 Tab `dirty` 禁偷跑

- **现实痛点与矛盾**：`BottomNavigation` / 桌面侧栏采用 `saveState = true` 保活、`AdaptiveDetailPaneContent` 与列表页共享 `ViewModelStore` 按 key 累积旧 `DetailsViewModel`，仅依赖 `ViewModel.onCleared()` 无法在切 Tab、切双栏选中项或压栈遮挡时释放已不可见的网络需求；且后台存活的 `Home`/`Feed`/`Search` 在用户修改 `BrowseFilterStore.platform` 时会在不可见态直接偷跑出网。
- **不可违背的设计方向**：需求归属脱离 `ViewModel` 粗粒度销毁，收敛为按「界面槽位 + 内容标识」签发的逻辑票据；不可见页面只标脏、绝不偷跑网络。
- **具体机械设计与初版阈值**：
  - 引入 **`SceneTicket(slot, contentKey)`**：例如 `slot = "detail-pane"` 时，双栏切换选中项从 `A` 变为 `B` 或收起右栏，新签发 `(slot, B)` 自动对旧 `(slot, A)` 触发注销，不再依赖寄生 `ViewModel.onCleared()`；横竖屏旋转保持相同 `(slot, contentKey)` 幂等续票不打断。
  - 不可见保活 Tab（或被全屏子页压栈遮挡的下层页）收到全局筛选/平台/登录态变更时，仅置本地 **`dirty = true`**，**严禁在不可见态发起出网请求**；待下次恢复可见（`ON_RESUME` / 回到活跃 Tab）时再一次性触发刷新并清除 `dirty`。
  - 未开始排队的票据 `0ms` 秒撤；短暂被子页盖住或双栏瞬时切换的在途短请求保留 `300~500ms` 宽限窗后真断流，多票共享时仅归零才取消。

### 7.2 规则二：同槽位 `Replace` 真断流 vs 同键 `Join` 去重

- **现实痛点与矛盾**：`Issues`/`Pulls`/`Reviews`/`Moderation` 切筛选仅递增 `requestGeneration` 丢弃旧回调而不取消旧 HTTP 请求，导致废弃流继续占用通道槽位与配额；反过来，`MirrorPickerViewModel.Pick fastest`、`Starred`、`About`/`WhatsNew`/`MarkdownViewer`、`CategoryListViewModel` 与 `AuthenticationViewModel.startLogin`/`pollOnce` 缺少单飞控制，连点刷新会并发叠加多轮重复请求。
- **不可违背的设计方向**：语义已过时的参数替换必须物理取消旧流（`Replace`）；同一目标的重复触发必须复用在途执行（`Join`），严禁仅靠版本号丢回调或放任连点叠跑。
- **具体机械设计与初版阈值**：
  - **参数替换型操作（搜索词变更、筛选/排序切换、分页重置、切换翻译目标语）**：实行 **`Replace`**，必须持有并立即取消旧 `Job` / `TaskHandle` 实现真断流，禁止仅靠 `requestGeneration` 丢结果而放任旧网络流跑完。
  - **同目标幂等操作（下拉刷新、重试、`Pick fastest`、登录轮询 `pollOnce`、详情同包刷新）**：实行 **`Join`** 单飞去重，后到调用者复用在途任务结果（若前台手动触发可提升 `demand`），禁止叠加第二轮并发请求。

### 7.3 规则三：探测弹窗关即断流 vs 已发送写操作 0 自动重试、短硬超时与保草稿

- **现实痛点与矛盾**：关闭 `PasteProxyUrlSheet`、`LinkAppBottomSheet`、`ApkInspectSheet`、`VariantPickerDialog` 或折叠代理区时，旧的纯读探测协程继续在后台白跑；另一方面，评论提交、举报、发 Issue、投票等非幂等写操作一旦粗暴取消或自动重试，极易造成重复发帖、状态撕裂或清空用户辛苦输入的草稿。
- **不可违背的设计方向**：纯读探测弹窗遵循“关即断流”；非幂等写请求一经发出遵循“0 自动重试 + 短硬超时 + 保留草稿”。
- **具体机械设计与初版阈值**：
  - **探测/预览类弹窗与面板**（代理测试、链接仓库校验、APK 校验、变体预览、镜像测速）：弹窗关闭、面板折叠或切分组时**立即取消对应在途 `Job`**，0 后台残留。
  - **已发送的非幂等写操作**（发布 Issue/评论/回复/举报/反馈）：网关层强制 **`0` 次自动重试**（绝不因读超时自动重发造成双帖），绑定短硬超时（初版 `10~15s`），关闭弹窗不中断已发出的收尾回报或明确给出提交态提示；失败/超时后**必须完整保留用户草稿**允许人工确认后显式重试。

### 7.4 规则四：跨页承诺任务应用级归属与全仓零吞 `CancellationException`

- **现实痛点与矛盾**：用户点下“下载更新”或“安装”属于跨页承诺，切出详情页不能腰斩下载；当前外部安装器/AppManager 直连下载仍绑定 `viewModelScope`；同时 `AuthenticationViewModel` 在全局 `appScope` 永久泄漏 `accessTokenFlow.collect`，且 `GitHubAuthApi.pollDeviceToken*`、`ExternalImport`、`About`/`WhatsNew`/`MarkdownViewer`、`Search.verifyBatch` 与 `MarkdownImageTransformer` 多处存在 `runCatching` / `catch(Exception)` 吞掉 `CancellationException` 导致取消失效甚至写入脏缓存。
- **不可违背的设计方向**：跨页用户承诺任务统一归属应用级托管宿主（与页面生命周期解耦）；页面绑定任务严格随页/票据回收；全仓任意 `suspend` 路径严禁吞掉 `CancellationException`。
- **具体机械设计与初版阈值**：
  - 用户已受理的下载（含主下载器、外部安装器直连下载、应用自更新）统一归属应用级 `DownloadOrchestrator` / 下载宿主管理，与页面 `SceneTicket` 脱钩，退出页面不中断，仅响应用户显式取消、切网停滞规则或应用退出 `<= 500ms` 断点刷盘。
  - 页面级收集器严禁挂载到全局常驻 `appScope`（如 `AuthenticationViewModel` 必须改绑 `viewModelScope` 并在登录完成/取消/`onCleared()` 立即取消轮询与释放 `AuthFreezeLease`）。
  - 全仓 Kotlin 规范强制执行 **0 `suspend` 外包 `runCatching`**，所有捕获块必须显式 `if (e is CancellationException) throw e`（或单列 `catch (e: CancellationException) { throw e }`）。

### 7.5 规则五：改代理、换号、删私服与清缓存对队列的机械处置

- **现实痛点与矛盾**：修改代理后 `ProxyRepositoryImpl` 未通知网关推进 `networkGeneration`，旧代次半开流继续死等；删除私服 Host 后 `HostTokenRepositoryImpl` 的在途校验仍可能延迟回写；切账号/登出未隔离旧代次；点击“清除缓存”会整目录清空下载目录，直接毁掉已完成安装包和正在写入的 `.part` / `.part.meta`（`SCHED-BUG-CACHE-CLEAR`）。
- **不可违背的设计方向**：四类全局配置/存储变更必须对调度队列与受管资源触发确定性机械联动，不得留下跨代次幽灵任务或越界毁坏下载文件。
- **具体机械设计与初版阈值**：
  - **改代理 / 切代理模式**：`ProxyRepositoryImpl` 正向调用 `gateway.notifyNetworkChanged("proxyChanged")` 推进 `networkGeneration + 1`；旧代次在途连接停滞看门狗立即收紧为 `0s` 断旧流，新代理下重新建连（大文件走 `Range` 续传），因连接故障封禁的通道拉回 `Cautious(target = 1)`；设置页提供 `resetSoftState()` 一键破冰入口。
  - **登录 / 换号 / 登出**：凭据代次（`sessionGen` / `tokenGen`）自增立即隔离旧匿名或旧账号冷却；登录流程双向持有 `AuthFreezeLease`（仅冻结未开始的 GitHub API 业务新准入，不中断在途下载与本地写库），登出时撤销仅依赖旧私人凭据的私有查询。
  - **删除私服 / 删除 Host Token**：`HostTokenRepository.delete(host)` 必须**立即定向取消**该 `host` 任何在途 `validate` 协程并清理对应凭证槽，防止旧校验回调覆写已删状态。
  - **清除应用缓存**：`CacheRepositoryImpl.clearCache()` 与 `FileLocationsProvider.clearCacheFiles()` / `getCacheSizeBytes()` 仅允许清理和统计独立的非下载临时缓存目录与 `CacheManager` 浏览缓存，**绝对禁止对 `appDownloadsDir()` / `userDownloadsDir()` 执行整目录清空**，100% 保留已完成安装包与在途 `.part` / `.part.meta`。

### 7.6 规则六：13 类客户端统一注册、剥离黑盒双重长重试与实例级隔离取代全局 `Authenticator`

- **现实痛点与矛盾**：全仓存在 13 类网络客户端，其中 `fallbackHttpClient`、`offlineClient`、`named("test")` 与 Coil 脱离 `ProxyManager` 与网关暗走直连；`GitHubClientProvider`、`ForgejoApiClient`、`GitHubAuthApi` 与双平台下载器内置 2~3 层黑盒长重试，与外层调度切跳叠乘放大延迟与限流消耗；`HttpClientFactory` 与双平台下载器 4 处调用 `Authenticator.setDefault(...)` 覆写 JVM 进程全局静态认证器，导致一个通道的代理凭据污染并覆盖另一个通道。
- **不可违背的设计方向**：全仓 13 类客户端全部纳入受控代理与网关契约管理；剥离客户端内部黑盒多层长重试，将“1 次 HTTP 尝试 = 1 张网关租约 = 响应流关闭立退租约 = 1 次窄门一信号回报”收敛为唯一事实路径；彻底根除进程级静态认证器污染。
- **具体机械设计与初版阈值**：
  - **13 类客户端清册与收编口径**：`HttpClientFactory`（Android/JVM）、`GitHubClientProvider`、`BackendApiClient`、`ForgejoClientRegistry`/`ForgejoApiClient`、`GitHubAuthApi`/`WebAuthApi`、`TranslationClientProvider`、`named("test")`（按职责拆分为跟随 `ProxyManager(DISCOVERY)` 的鉴权/探测/媒体受控客户端）、`CachedRepositoriesDataSourceImpl.fallbackHttpClient`、`FeedRepositoryImpl.offlineClient`、`ProxyTesterImpl`、`AndroidDownloader`、`DesktopDownloader`、以及 Coil `SingletonImageLoader` 内部网络层——全部消除裸 `HttpClient{}` 与静态脱离代理的暗门，并在最终由 Konsist 规则锁死禁止新增裸出网客户端。
  - **剥离双重黑盒重试**：鉴权（`GitHubAuthApi`）、翻译、探测与数据请求移除外层多层长重试，单次网络尝试统一经受控网关执行器（`GatewayHttpExecutor`）持租约执行并按窄门一回报信号，由调度层统一决策切跳、退避或破冰；`GitHubAuthApi` 代理切换重建加 `Mutex` 锁防竞态关闭在途客户端。
  - **彻底拔除 `Authenticator.setDefault(...)`**：Android/JVM `HttpClientFactory` 与 `AndroidDownloader`/`DesktopDownloader` 全部 4 处移除 `Authenticator.setDefault`，HTTP 代理认证改用 OkHttp 实例级 `proxyAuthenticator`，SOCKS5 认证改用纯标准库实例级 `Socks5AuthSocketFactory`（RFC 1928/1929），实现连接实例级 100% 隔离。

### 7.7 规则七：JS 动态源预留契约、多步拆租约、零占槽验证挂起与透明展示载荷分离

- **现实痛点与矛盾**：未来接入 JS 动态源（`js:<sourceId>`）时，单个脚本可能包含多步跳转、页面解析、甚至需要真人完成人机验证/登录挑战；若让脚本整段会话长期霸占网络租约，会把通道彻底卡死；若把 JS 源自定义返回的丰富错误/提示信息硬塞进调度层固定 8 码模板，会丢失站点原文上下文；而若允许脚本不受限地返回恶意控制字符或超大文本，又会造成 UI 渲染崩溃或内存暴涨。
- **不可违背的设计方向**：调度层为动态源提供受闭区间边界约束的运行时注册口；网络租约只覆盖单次真实 HTTP I/O、沙盒解析与用户挑战阶段严格零占槽；**调度控制头（有限机械指令）与用户展示载荷（不套死固定模板的透明纯文本）彻底分离**。
- **具体机械设计与初版阈值**：
  - **动态源注册与硬边界校验**：新增 `DynamicSourceProfile` 与 `NetworkGateway.registerDynamicSource(profile)` / `unregisterDynamicSource(sourceId)`，源标识固定前缀 `js:<sourceId>`；对脚本声明的并发上限、请求窗口与超时配置实施宿主闭区间硬上限校验——**越界整份拒绝注册并上报 `WARN` 诊断事件，绝不静默截断偷跑**。
  - **多步拆租约与零占槽挂起**：`DynamicSourceSessionRunner` 将 JS 会话按步骤拆分执行：
    1. HTTP 阶段：按步申请 `1` 张网关租约 -> 响应结束立即归还网络租约并回报窄门一信号；
    2. 沙盒解析阶段：**`0` 网络占槽**；
    3. 控制指令 **`DynamicStepDirective`**：`RequestNextHop`（发起下一步 HTTP）、`SuspendForUserChallenge`（**`0` 网络占槽、`0` 队列驻留**挂起等待真人完成挑战）、`Complete`、`Fail(penalizeChannel: Boolean)`（显式区分站点业务失败不连坐通道 vs 网络/结构故障）；
    4. 取消会话时双向断流并立即注销。
  - **控制头与透明 `SourceDisplayPayload` 分离**：调度机只读 `DynamicStepDirective` 控制头做状态推进，**绝不强迫 JS 源展示内容套入固定 8 码报错文案模板**；脚本提取给用户看的内容通过独立透明对象 **`SourceDisplayPayload`**（可选 `title`、`extractedText`、`attributes: List<Pair<String, String>>`）原样透传给上层展示，同时在构造入口强制执行纯文本控制符清洗与有界截断保护（初版阈值：单段文本 `<= 8192` 字符、单属性值 `<= 512` 字符、属性条数 `<= 64` 条，防止控制字符注入与超大载荷撑爆内存）。

### 7.8 规则八：UI 防闪屏、骨架驻留、进度合批、主线程解图标与图片外链 4 处物理堵塞缓冲契约

- **现实痛点与矛盾**：调度高频回调直推 Compose 会导致毫秒级加载圈闪烁、骨架与正文瞬时互跳、多跳切路中途闪现红框再变绿、以及每下几 KB 就重组整页；此外，图标同步解码会卡死 UI 主线程，`MarkdownImageTransformer` 用全局静态 `probeMutex` 包住网络 `HEAD` 会把几十张外链图全部串行阻塞且 `runCatching` 会把取消误缓存为 `Allowed`，Coil 默认未接代理、无解码并发限流且未锁图片宽高比会导致版面剧烈跳动。
- **不可违背的设计方向**：状态机高频推进必须经由时序缓冲层投影到 UI，不把中间瞬态和噪声抖动暴露给肉眼；主线程零同步图像解码；所有外链图探测与图片加载必须去全局单锁、按有界并发隔离、显式传播取消并锁定占位尺寸。
- **具体机械设计与初版阈值**：
  1. **防闪屏与骨架平滑驻留**：请求耗时在 **`120~150ms`** 内返回（含缓存命中）时不显示加载圈/骨架，避免一闪而过；一旦展示骨架屏，至少保持 **`250~300ms`** 最小驻留并以平滑淡入切到正文，杜绝剧烈闪跳。
  2. **进度与列表状态合批**：下载字节进度、`checkAll` 完成计数等高频事件按 **`100~150ms`** 节流合批（终态/错误/阶段跃迁立推不延迟），避免主线程帧率雪崩。
  3. **中间跳不闪红框**：单向路单自动切跳（`RetryingHop` / `SwitchHop`）与短退避期间，UI 仅呈现加载/切路状态，绝不瞬时弹出红框错误条，仅当所有候选通道终态结算为 `Failed` 时才展示终态失败反馈。
  4. **主线程零同步解图标**：应用图标、SVG/Bitmap 字节提取与缩放严禁在主线程同步执行，统一迁往受限后台 IO/Default 调度器并缓存结果。
  5. **拔除 `MarkdownImageTransformer` 全局单锁物理堵塞**：移除包裹网络 `HEAD` 的全局静态 `probeMutex`；改为纳秒级内存状态锁保护在途表、同 URL 共享唯一 `Deferred`（`Join` 单飞去重）、不同 URL 通过独立有界 **`Semaphore(8)`** 并行探测（单次短超时 **`3s`**，纳入 `MediaProbePool` 预算）、`probeCache` 改为线程安全有界 LRU（初版上限 **`512`** 条），并**显式重抛 `CancellationException`（严禁把取消态误写入缓存为 `Allowed`）**。
  6. **Coil 代理接入、解码限流与锁宽高比**：`SingletonImageLoader` 接入跟随 `ProxyManager` 的受控网络客户端、受 `MediaProbePool` 并发约束并配置有界内存/磁盘缓存与解码并行度限流；列表与 Markdown 图片容器优先锁定宽高比/明确占位尺寸，离开视口随组合及时取消在途请求，消除版面回流跳动。

---

## 8. 自定义高并发与单源上限解耦、横向补位及队列防塞爆铁律（v7）

- **现实痛点与矛盾**：实际使用中同时存在三大容量矛盾——第一，如果整个数据面只共用一个 `DataPool`，仅靠排队优先级无法阻止慢图片、长流 APK 下载或后台全量扫描把物理槽位 100% 占满，导致决定页面首屏渲染的几 KB UI 结构化 JSON 拿不到槽位而预算吃紧卡壳；反过来，若把各池硬切死成互不流通的静态孤岛，UI 空闲时槽位白白浪费、UI 突发加载时又无法借用公共余量；第二，用户把自定义并发调高到 `16` 或 `32` 时，若单源上限跟着等比膨胀，会把 `api.github.com` 瞬间打爆触发 429/封 IP，而若外层流水线窗口死卡在 `6` 或遇到饱和源死等队头，又无法发挥多通道与多 JS 源的横向并行能力；第三，如果为了找后排空闲源而把成百上千待办一股脑灌进调度等待队列，或按通道数复制排单与排队塞探针，通道越多反而把调度队列自身塞爆。
- **不可违背的设计方向**：**控制面独立保底 + 数据面「各池最低保底 + 公共弹性共享区」无状态代数账本** + **全局高并发与单源健康天花板彻底解耦** + **横向跨饱和源拉起空闲通道与 JS 源补位** + **源头惰性背压与队列绝对有界防塞爆**。
- **具体机械设计与初版阈值**：以下各池 `(minGuaranteed, maxTotal)` 基线、`1..32` 全局并发闭区间、同源 `1` 槽 UI 保底、`maxQueueCapacity` 与高水位线均为可按实测调优的初版阈值，结构与方向红线不可违背。

### 8.1 各池最低保底 + 公共弹性共享区模型与同源 UI 保底（升级 §2.1 池模型）

在保持 §2.1 既有控制面隔离与 `AuthFreezeLease` 契约的前提下，v7 采用**「控制面独立池 + 数据面各池最低保底（`minGuaranteed`）+ 公共弹性共享区（`SharedElasticRegion`）」**的无状态代数账本，既杜绝慢媒体/长下载/批量扫描吃干 UI 预算，又避免静态死切造成槽位闲置浪费：

- **`ControlPool`（`AuthControl`，独立 `cap = 2`）**：仅限 OAuth / Device Flow 登录、Token 刷新、私服 PAT 校验；完全独立于数据面总容量 `totalDataCap`，不受任何数据面池满载或僵尸阻塞。
- **数据面总容量 `totalDataCap` 与 4 个数据面池 `(minGuaranteed, maxTotal)`**：
  - 数据面总容量 `totalDataCap` 支持用户自定义调高至如 `16` 或 `32`，配置校验强制 `totalDataCap >= Σ pool.minGuaranteed`（若用户将 `totalDataCap` 设得很小如 `4..7`，按比例缩减非核心池保底并优先保留 `InteractiveUi` 最低保底，确保不变量恒成立）：

| 数据面池 | 对应流量类别 | 初版 `minGuaranteed`（硬保底） | 初版 `maxTotal`（可借公共区上限） | 隔离与弹性语义 |
|---|---|---|---|---|
| **`InteractiveUi`** | 当前可见页面首屏列表、详情 Header/Release 概要、用户显式单点交互等轻量结构化元数据 | **`3`**（任何时候不被抢占） | **`8`** | 哪怕下载、图片、批量扫描把各自保底区和公共共享区 100% 塞满，`InteractiveUi` 在 `minGuaranteed` 内依然 `0` 等待直通；突发且公共区有空时可借至 `8` 加速。 |
| **`MediaProbe`** | Coil 头像/图标/截图拉取、`MarkdownImageTransformer` 外链图 `HEAD` 探测 | **`2`** | **`10`** | 高频碎图与慢第三方图床被锁在自身限额内，绝不会挤占 `InteractiveUi` 保底槽。 |
| **`BulkTransfer`** | APK / 安装包长流下载 | **`1`** | **`3`** | 保持大文件长流独立保底与合理上限，不把整池拖死。 |
| **`BatchScan`** | 应用库 `checkAll`、冷启动 `ExternalImport`、星标/开发者页后台批量扫 Release、低优预取 | **`1`** | **`totalDataCap`** | 用户把 `totalDataCap` 调到 `16` 或 `32` 时，扩容名额全部落入**公共弹性共享区**，供多通道与 `js:*` 源在单源天花板内横向补位共享。 |

*(初版基线说明：`Σ minGuaranteed = 3 + 2 + 1 + 1 = 7`；默认 `totalDataCap = 12` 时公共共享区 `sharedCapacity = 5`；调高至 `32` 时 `sharedCapacity = 25`。)*

- **零状态漂移的无状态代数准入公式**（无需给单张 `Lease` 贴“保底/公共”标签，释放任意 `Lease` 自动优先归还公共区、守住保底区，永不算错账）：
  - `sharedCapacity = totalDataCap - Σ pool.minGuaranteed`
  - `sharedUsed = Σ max(0, pool.active - pool.minGuaranteed)`
  - 对目标数据面池 `P` 的准入判定：
    1. 若 `P.active < P.minGuaranteed`：**直接通过池容量关**（走自家最低保底区，哪怕 `sharedUsed == sharedCapacity` 公共区已被塞到 100% 满，也 `0` 等待放行）；
    2. 若 `P.active >= P.minGuaranteed`：当且仅当 **`P.active < P.maxTotal && sharedUsed < sharedCapacity`** 时通过池容量关（借用 `1` 个公共区域名额）；否则返回 `WaitSignal`；
    3. 任意 `Lease` 释放时仅执行 `P.active--`，`sharedUsed` 自动回落，天然优先释放公共区名额。
- **同源（Same-Host）内部同构保底**：
  - 当某上游 `host`（如 `api.github.com`）处于健康态且 `effectiveHostCap >= 2` 时，同样采用「**`InteractiveUi` `1` 槽最低保底 + 其余 `effectiveHostCap - 1` 槽作为同源公共区**」：`BatchScan` / `MediaProbe` 最多使用 `effectiveHostCap - 1` 槽，`InteractiveUi` 突发时既可使用同源公共槽，公共槽满时仍有最后 `1` 个同源保底槽 `0` 等待兜底；
  - 若该单源降入 `Cautious(target = 1)` 单槽试水态，排队派单严格让 `InteractiveUi` 优先于 `BatchScan` 拿槽。

### 8.2 自定义高并发（`1..32`）与单源上限解耦及横向补位算法

1. **自定义全局上限与单源健康态有效上限彻底解耦**：
   - 允许配置将 `BatchScan` / 全局总并发上限 `userGlobalMaxConcurrent` 调高至闭区间 **`1..32`**（`MAX_GLOBAL_CONCURRENCY_CAP = 32`，越界整份拒收），`CheckAllRunner` 等聚合执行器的活跃窗口 `inFlightCap` 动态跟随 `max(defaultWindow, globalMaxConcurrent)` 放开，绝不死卡在硬编码的 `6`。
   - **单源上限绝不随全局并发等比膨胀**：每个真实出口 `host` 与逻辑源（`github-core`、`backend`、`forgejo:<host>`、各镜像、`js:<sourceId>` 动态源）受**独立单源硬天花板 `perSourceHardCap` × 实时访问健康态**双重钳制：
     - `Cautious`（冷启动、切网后、遇 `SoftGlitch` / 慢响应 / 单次 `HardFail`）：该源实时有效并发 **`effectiveCap = 1`**；
     - `Normal`（连续健康访问）：该源实时有效并发 **`effectiveCap = min(sourceDeclaredCap, hostHardCap)`**（例如官方 API 初版 `2..4`，JS 源不超过宿主允许闭区间上限），即使 `globalMaxConcurrent = 32` 也绝不突破单源天花板；
     - `Tripped / RateLimited`：**`effectiveCap = 0`**。
2. **横向拉起补位派单（Least-Active-Source Fair Backfill）**：
   - 协调器 `pump` 与 `WindowExecutionGate` 挑选可执行任务填满高并发槽位时：
     - 第一优先级严格遵循 `TaskDemand`（`ForegroundNeeded > NormalProgress > SpareCapacityOnly`）；
     - **同档位内按目标源当前在途活跃数 `activeCountOnSource` 升序排列**（`0` 在途的空闲通道、其他 Forgejo 私服、其他健康镜像、已注册的 `js:<sourceId>` 动态源排最前）轮转拉起补位；
     - 当某个热门源（如 `api.github.com`）已触达自身 `effectiveCap` 时，`pump` **0 阻塞立刻跳过该源剩余排队项**，拉起队列后方未满员的其他通道与 `js:*` 动态源并行跑满剩余全局槽位。
3. **`smart` 路由同任务多可用通道溢出分流补位**：
   - 当某任务路单拥有多个健康合格通道（非锁定 `single` 镜像）且首选通道当前并发已满（返回 `WaitSignal`）时，若路单上下一健康候选通道空闲未满且无权限或新鲜度冲突，允许直接溢出分流至该空闲通道并行推进，避免全部挤死在单一通道门口。

### 8.3 通道与高并发防塞爆 4 条硬约束（Bounded Queue & Backpressure）

通道数量与高并发配置绝不允许把调度等待队列塞爆，必须同时强制执行以下 4 条机械铁律：

1. **单任务单坑位（禁止按通道数复制排单）**：无论系统配置了多少镜像或动态源，1 个业务操作在调度队列中永远只占 **1 个排队节点**（在单节点内按路单挑选健康空闲通道），严禁向 N 个通道塞入 N 份影子排单或并发抢跑探针。
2. **源头按 `sourceKey` 分桶惰性拉取背压（Per-Source Lazy Pull Backpressure）**：
   - 批量喂单器（如 `CheckAllRunner`）在源头把纯数据待办按 `sourceKey` 分桶维护轻量游标（`0` 协程、`0` 队列占用）；
   - **当某个源在途数已达自身 `effectiveCap` 时，源头直接暂停从该桶往调度队列推新任务**，仅从仍有空余名额的其他通道 / `js:<sourceId>` 桶按需拉取下一个待办进场；全局在途协程总数严格有界 `<= min(globalMaxConcurrent, MAX_GLOBAL_CONCURRENCY_CAP = 32)`，确保即便有数百待办、数十通道，队列深度仍维持极小常数。
3. **全局等待队列硬上限与高水位背压（Bounded Queue + Watermark Shedding）**：
   - 各池等待队列设硬容量上限 **`maxQueueCapacity`**（初版默认如 `64`）与预取高水位 **`spareShedWatermark`**（初版如 `maxQueueCapacity / 2`）；
   - 达到高水位时，**直接拒绝新入队的 `SpareCapacityOnly` 预取任务**（不入队、不占内存）；
   - 若非预取请求触及 `maxQueueCapacity` 硬上限，第一步必须通过 `DiagnosticReporter` 上报正式版可见 **`WARN/ERROR` 队列饱和诊断事件**，随后按确定性背压/快败返回，严禁无界堆积。
4. **旁路探活单飞 `0` 排队与 JS 多步单活**：
   - 封禁池无论存在多少个通道，旁路捎带探活全局严格 **`maxInFlight = 1` 且 `0` 排队**（锁忙直接跳过，绝不按封禁通道数往队列塞 N 个探针）；
   - JS 多步会话同一时刻最多只挂 **`1` 步** 当前 HTTP 请求，进入 `SuspendForUserChallenge` 时严格 **`0` 队列驻留**。

---

## 9. 全仓改造拆分总蓝图（1 平铺单 + 5 层有序调度栈）

为便于人工逐单审查、把每次合并的变更面与爆炸半径压到最低，全仓调度双向适配与物理分池解堵改造统一拆分为 **1 个零冲突独立平铺单（`Flat-1`）+ 5 层严格自底向上的有序调度栈（`Stack [1/5]..[5/5]`）**，每单聚焦单一职责、薄插口接线与 2~3 个正交原子 Commit：

| 层级标识 | 目标分支名（`fork`） | 精确基线 | 核心职责与交付范围 | 与上游 Wave 1 / Wave 2 PR 的关系 |
|---|---|---|---|---|
| **`Flat-1`** | `fix/sched-cache-clear-preserve-downloads` | `origin/main` (`19eb74474`) | 修复 `SCHED-BUG-CACHE-CLEAR`：分离独立非下载临时缓存目录，`clearCacheFiles()`/`getCacheSizeBytes()` 绝不触碰 `appDownloadsDir`/`userDownloadsDir`，100% 保留已完成安装包与在途 `.part`/`.part.meta`。 | **Wave 1-1**（独立无冲突）：不触碰 `TweaksViewModel.kt` 与 `strings*.xml`，与全部 11 个上游开放 PR 零文件重叠，可随时独立先行合入 `main`。 |
| **`Stack [1/5]`** | `stack/sched-01-gateway-update-tasks` | `stack/base-1288-update-evidence` (`89dda8249`，即 `#1288` 最新头) | 调度内核与三道窄门、三态通道闸门、冷却只读汇总、单向路单、停滞看门狗、僵尸隔离、以及应用库 `UpdateTasks` 与 `CheckAllRunner`（已完成验收快照 `9d2f6437b`）。 | **Wave 2-C 起点**：严格位于上游 `update-stack` `#1287 -> #1288` 之后；与 `#1295` 存在 `AppsViewModel.kt` 软重叠、与 `#1305` 共享 `PlatformModule.*`、与 `#1267` 共享 `SharedModule.kt`。 |
| **`Stack [2/5]`** | `stack/sched-02-clients-auth-js-hooks` | `stack/sched-01-gateway-update-tasks` (`9d2f6437b`) | 落地 v7 核心底座：控制面独立池 + 数据面「各池最低保底 + 公共弹性共享区」无状态代数账本与同源 UI 保底槽；自定义高并发 `1..32` 解耦单源上限、横向补位与队列防塞爆；13 类客户端收口、实例级 `Socks5AuthSocketFactory` 拔除全部 `Authenticator.setDefault`；拔除 `MarkdownImageTransformer` 全局单锁改 `Join + Semaphore(8) + LRU`；登录 `ControlPool` + `AuthFreezeLease` 双向闭环；代理/设置破冰联动与反向 `statusFlow`；JS `DynamicSourceProfile` + 透明 `SourceDisplayPayload` + `DynamicSourceSessionRunner`。 | **Wave 2-C 第 2 层**：承接 `[1/5]`，不侵入页面大重构，仅做最小薄 DI/ViewModel 接线；若上游 `#1215/#1216`（auth-stack）或 `#1267`（translation）先合入，将在后续统一同步合并点。 |
| **`Stack [3/5]`** | `stack/sched-03-browse-details-buffering` | `stack/sched-02-clients-auth-js-hooks` | 浏览全模块（Home/Feed/Search/Starred/Favourites/DevProfile/RepoPages/Reviews/Profile）与 Details 接入 `InteractiveUiPool` / `BatchScan`；同槽位 `Replace` 真断流 vs `Join` 去重；未登录 `AuthRequired` 反向提示条；UI 防闪屏（`120~150ms`）、骨架驻留（`250~300ms`）、进度合批（`100~150ms`）与中间跳不闪红框缓冲。 | **Wave 2-C 第 3 层（下一批）**：依赖上游 `details-stack`（`#1218 -> #1308`）与 `update-stack`（`#1295 -> #1309`）在 Details/Apps 层的最终边界对齐。 |
| **`Stack [4/5]`** | `stack/sched-04-scene-lifecycle-media` | `stack/sched-03-browse-details-buffering` | 导航与双栏 `SceneTicket(slot, contentKey)` 精准注销、后台保活 Tab `dirty` 禁偷跑、弹窗探测关即断流 vs 写操作 0 重试保草稿、主线程零同步解图标、Coil 接代理/进 `MediaProbePool`/解码限流/锁宽高比，以及 Konsist 全仓零裸出网与零 `suspend runCatching` 规则封口。 | **Wave 2-C 第 4 层（下一批）**：收口导航容器与媒体链路，为全仓静态门禁封底。 |
| **`Stack [5/5]`** | `stack/sched-05-download-host-autoupdate` | `stack/sched-04-scene-lifecycle-media` | 双平台下载器与外部安装器直连下载统一归属下载宿主与 `BulkTransfer` 子舱、双向断流收尾、四平台存储空间预检与 Windows 杀毒占锁退避、`#881` `targetDirSnapshot`、以及 `AutoUpdateWorker` 竞争让路。 | **Wave 2-C 第 5 层（下一批）**：承接 `#1288` 自动更新摘要校验与下载安全边界，完成全栈闭环。 |
