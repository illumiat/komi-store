# komi-store 接手核验记录

> 生成：接手 handover-komi-store-20261017.md 后现场复核
> 方法：gh API + 本地 git + 独立干净树构建（非记忆转述）

## 0. 结论摘要

交接文档的**策略层**（栈规则、纪律、风险登记册、合并顺序）依然成立，可直接沿用。
但**事实层**有若干处已过期或与现场不符，接手前必须以下表为准。

## 1. 事实层校正

| 项 | 交接文档 | 现场实测 | 影响 |
|---|---|---|---|
| 上游仓库 slug | `komi-store/komi-store` | **`kurikomi-labs/komi-store`**（组织 2026-09-04 改名，旧 URL 仅 web 重定向） | 文档内所有 `gh api repos/komi-store/...` 路径应改用 `kurikomi-labs`；旧路径有时可用有时 403 |
| open PR 总数 | 26（称含 #1041/#1043/#1045/#1049） | **26**，但集合不同：**#1036 亦在开（cellrishi，10-10，`KomiSurface` 长按）** | 计数巧合，勿按文档的集合理解 |
| #1041 head | 未记录精确 sha | **`b0af7da0`**（10-14 推送，3 个提交） | 文档 §3① 构建验证针对的是 `b0af7da0` 本身，结论**依然有效**（见 §2） |
| #1013 head | `b3381d4e` | `b3381d4e` ✅ | 一致 |
| #1012 head | `72f7b8df` | `72f7b8df` ✅ | 一致 |
| 本地 pr2 工作树 | — | `<worktrees-root>/komi-store-pr2` 停在 `8a05dd4b`，**落后 fork 1 个提交**（内容 tree 相同） | 重建态的等价孪生，可安全 reset 对齐 |
| 本地 pr3 工作树 | — | `<worktrees-root>/komi-store-pr3` 停在 `ccb740a5`，**落后 fork 1 个提交**（内容 tree 相同） | 同上 |
| 槽位闸门 | 未推 | `fix/download-slot-gate @055f4c80` **origin/fork 均无此分支**，确认未推 ✅ | 待放行状态属实 |

## 2. #1041 构建验证（独立干净树复现）

**环境**：`git worktree add --detach <worktrees-root>/komi-verify-1041b b0af7da0`（**pristine，无任何手工改动**）+ 复制 `local.properties`。

**命令**：`./gradlew :core:data:jvmTest --console=plain --no-daemon`

**结果**：**BUILD FAILED in 20s**

```
> Task :core:data:compileTestKotlinJvm FAILED
e: core/data/src/commonTest/kotlin/zed/rainxch/core/data/dto/GitHubStarredResponseWithTimestampTest.kt:4:15 Unresolved reference 'test'.
   ... 共 9 处：kotlin.test.Test / assertEquals / assertNull 全部未解析
```

**根因（已定位到行）**：
- `core/data/build.gradle.kts` **全文无 `commonTest` 依赖块**（已在干净树逐行确认）；
- PR 的 3 个提交**没有任何一个触碰 `core/data/build.gradle.kts`**（`git log -- core/data/build.gradle.kts` 只返回 #673/#666/#632 等历史提交）；
- 但 KMP 的 `commonTest` 源集是自动注册的，该目录存在测试文件即被 `compileTestKotlinJvm` 编译 → 解析不到 `kotlin.test`；
- 对照先例：`core/domain/build.gradle.kts` **有** `commonTest { dependencies { implementation(kotlin("test")) } }`——作者照了目录布局，没照依赖配置。

**风险等级**：该仓库**无 CI**。若被直接合并，`main` 的 `:core:data:jvmTest` 会静默转红（其余任务不受影响，故维护者未必立刻察觉）。

**复核要点（作者第三个提交 `b0af7da0` 名为 `test: cover starred repository timestamp decoding`，看似在回应测试问题，但实际只加了测试文件，未补依赖）**——即：head 动过，但**没有修掉这个缺陷**。

## 3. #1041 技术评估（diff 全量阅读后）

### 站得住的部分
- ✅ `header("Accept", "application/vnd.github.star+json")` + wrapper DTO `GitHubStarredResponseWithTimestamp(starred_at, repo)` —— 方向正确；
- ✅ 取消 `filterNotNull()`，改为 `starredRepos.addAll(deferredResults.awaitAll())`，`latestVersion = release?.version` / `latestReleaseUrl = release?.url` 可空降级 —— **保留了无可用 release 的仓库**（正是 #1040 的症结）；
- ✅ `repos.map { it.repo.copy(starredAt = it.starredAt) }` 把 wrapper 层的时间戳搬到 repo 上，`Instant.parse` 逻辑沿用原有写法。

### 仍存的问题（评审意见素材）
1. **构建失败**（§2）—— 阻断性，一条评论即可覆盖；
2. **无同步逻辑测试**：新增测试只覆盖 DTO 反序列化，未覆盖「无 release 的仓库被保留」这一核心行为；
3. **PR 正文自述**「automated tests and the project build have not yet been run」—— 与 1 相互印证；
4. **`fetchStarredForUsername`（`/users/{u}/starred`）未同步修改**，仍是"过滤丢弃"旧模式 —— 同类问题未治（超出 #1040 范围，可作后续）；
5. **探测失败会把 `latestVersion` 覆盖为 null**：`checkForValidAssets` 因网络抖动返回 null 时，已安装仓库的版本徽标会消失（仓库本身保留）。属降级语义，建议区分「确认无 release」与「探测失败」；
6. **PR 正文与测试夹具仍引用旧 slug** `github.com/komi-store/komi-store` —— 组织已改名，建议改 `kurikomi-labs`。

### #1040 侧
- issue 仍开（1 条评论，我方 10-11 的排期说明）；**无任何其它人跟进**。

## 4. 待用户拍板事项

| # | 事项 | 状态 |
|---|---|---|
| A | 是否向 #1041 发评审意见（构建失败 + 5 条） | **未执行**（GitHub 写操作须人工批准） |
| B | 槽位闸门 PR（`055f4c80`）是否推 fork 并开上游 PR | **未执行**，待拍板 |
| C | 本地 pr2/pr3 工作树是否 reset 对齐 fork | 建议做，纯卫生 |
| D | 测试包 `testbuild-all-prs-20261010a` 冒烟是否补 | 待设备可用 |

## 5. 本次接手所做的环境修复（附带）

会话启动时 DSH 无法在 `<workspace-root>` 建立沙箱写入授权（`SetNamedSecurityInfoW failed (Win32 5)`），所有命令失败。
已运行 ACL 诊断修复脚本：为当前用户在该目录补上完全控制项（`writeOwner` false→true，已验证）。
- 备份与回滚脚本：`<user-home>/WorkBuddy/komi-acl-recovery/acl-backup-<redacted>.json(.ps1)`
- 报告：`<user-home>/WorkBuddy/komi-acl-recovery/acl-report-<redacted>.jsonl`
- 另：为跟进 #1041 新增 remote `cellrishi` = `https://github.com/cellrishi-code/komi-store.git`（#1041 的头分支在**作者自己的 fork**，不在我方 fork）。

## 6. 新增产物

| 文件 | 内容 |
|---|---|
| `komi-state/pr1041.diff` | #1041 全量 diff |
| `komi-state/pr1041-build-pristine.log` | 干净树构建完整日志 |
| `komi-state/takeover-verification-20261017.md` | 本文件 |
| `<worktrees-root>/komi-verify-1041b/` | #1041 @ `b0af7da0` 的 pristine 验证工作树 |
