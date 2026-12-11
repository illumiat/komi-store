# Komi Store 上游 11 个开放 PR 与 Fork 调度栈 PR 命名、审核顺序与正文整理方案

- **更新日期**：2026-12-11
- **原始备份路径**：`komi-state/archive/upstream-prs-backup-20261210.json`（仅留本地，不入脱敏 `komi-state-docs` 分支；已校验 `Count == 11`，100% 原始无损备份）
- **上游 11 PR 元数据整理执行状态**：已全部按 §2 映射表完成纯元数据更新（仅 `gh pr edit --title --body-file`，0 base 修改 / 0 force-push / 0 上游新开 PR）。
- **操作安全边界**：
  - 对上游 `komi-store/komi-store` 既有 11 个开放 PR 除获 `@coordinator` 单次窄授权为 `#1287`（`origin/stack/update-evidence-db`）追加 1 个 Fast-Forward revert 提交 `01ee528a7` 外，其余全部仅执行纯元数据更新（`gh pr edit --title --body-file`），**绝不修改 `base`、绝不 `git push --force`、绝不在上游新开 PR**；
  - 新拆分的 `Flat-1`（`#6`）、`Flat-2`（`#11`）与 `Stack [1/5]..[5/5]`（`#7`..`#10`、`#12`）及预览分支 `testbuild/sched-preview` 全部仅在个人 `fork`（`illumiat/komi-store`）上推送分支与创建 PR；
  - 文末单列的 4 处上游 Git/Base 硬症结中，§4.1（`#1287` README 污染）已按方案 A（单 commit revert `01ee528a7`）处置完结，其余 3 处保留原始提交与分支指向不动，待用户拍板后再执行对应变基或重指 `base` 操作。

---

## 1. 全局唯一 Review & Merge Order 总拓扑图

```text
origin/main (19eb74474)
 ├── [Wave 1-1] Fork Flat-1 (#6): fix/sched-cache-clear-preserve-downloads (@ 4d1e02f81)
 │     └─ 独立正确性修复（清理缓存保留已完成安装包与在途 .part/.meta），与上游 11 单 0 文件冲突
 ├── [Wave 1-1B] Fork Flat-2 (#11): fix/sched-bug-dl-cap-race (@ 8fa54d9fa)
 │     └─ 独立正确性修复（原子 Semaphore(3) 仅包下载校验段 + LAZY 先登记 + onlyId），与 Stack [1..4] 0 文件冲突
 ├── [Wave 1-2] Upstream #1223 (Standalone, 4 files, 零冲突 — 推荐上游首合)
 ├── [Wave 1-3] Auth Stack (2 PRs)
 │     └── #1215 [auth-stack 1/2] ──► #1216 [auth-stack 2/2]
 │           (合入 #1215 后需将 #1216 rebase 并 retarget 至 main，详见 §4.4)
 ├── [Wave 1-4] Details Stack (2 PRs)
 │     └── #1218 [details-stack 1/2] ──► #1308 [details-stack 2/2] (Draft)
 │           (与 #1267 / #1295 在 strings*.xml 有文本冲突；建议 Wave 1 内排在 #1267 之前或由后合方解冲突)
 ├── [Wave 1-5] Upstream #1267 (Standalone: Multi-provider Translation)
 │     └─ 与 #1218 冲突于 values/strings.xml 与 values-zh-rCN/strings-zh-rCN.xml；与 #1305 共享 TweaksRepository/stability
 └── [Wave 1-6] Update-Evidence Stack 根基
       └── #1287 [update-stack 1/4] (已追加单 commit revert 01ee528a7 清除 737d6f064 README 横幅，README diff vs origin/main = 0，详见 §4.1)
             ├── [Wave 2-A] #1305 [after #1287] (Diagnostics 4-level history)
             │     └─ 当前 base 落后 #1287 头 9 commits，合入 #1287 后需 rebase & retarget 至 main（详见 §4.2）
             └── [Wave 2-B] #1288 [update-stack 2/4] (Update evidence path, revision fence & DB25 parity)
                   ├── [Wave 2-B1] #1295 [update-stack 3/4] (UI recovery notice, Unknown & forced selection)
                   │     │  └─ 当前 base fc76ecb6a 落后 #1288 头 89dda8249 1 commit（详见 §4.3）
                   │     ├── #1309 [update-stack 4/4] (Details manual refresh sync)
                   │     └── (外部作者 PR #1226: library-rows)
                   └── [Wave 2-C / Fork] Scheduling Stack (基线: stack/base-1288-update-evidence @ 89dda8249)
                         └── Stack [1/5] (#7): stack/sched-01-gateway-update-tasks (@ 9d2f6437b)
                               └── Stack [2/5] (#8): stack/sched-02-clients-auth-js-hooks (@ d1185162a)
                                     └── Stack [3/5] (#9): stack/sched-03-browse-details-buffering (@ 12df48232)
                                           └── Stack [4/5] (#10): stack/sched-04-scene-lifecycle-media (@ fbcd76129)
                                                 └── Stack [5/5] (#12): stack/sched-05-download-host-autoupdate (@ f05423fd7)
                                                       └── [Preview] fork/testbuild/sched-preview (@ 72a7f7543, 合流 [1/5..5/5])
```

### 已知跨 PR 文件冲突与合并顺序说明

| 冲突组合 | 实测冲突/重叠类型 | 推荐处理策略 |
|---|---|---|
| `#1223` vs 其余全部 10 单 + `Flat-1` | **0 文件重叠**（`merge-tree` CLEAN） | 推荐作为上游 Wave 1 第一单先行审合。 |
| `Flat-1` vs 上游全部 11 单 + `Stack [1/5]` | **0 文件重叠**（不碰 `TweaksViewModel.kt` 与 `strings*.xml`） | 可随时独立合入 `main`。 |
| `#1218` vs `#1267` | **硬文本冲突**（`values/strings.xml`、`values-zh-rCN/strings-zh-rCN.xml`）+ 共享 `TweaksRepository*`/`Tweaks*` | 按 Wave 1-4 -> Wave 1-5 顺序审合，后合入方解决 `strings*.xml` 增量追加冲突。 |
| `#1218` / `#1308` vs `#1295` / `#1309` | **硬文本冲突**（18 个多语言 `strings*.xml`）+ 共享 `DetailsViewModel.kt` / `DetailsRoot.kt` / `Header.kt` | 先完成 Wave 1-4（`#1218 -> #1308`）或先完成 Wave 2-B1（`#1295 -> #1309`），后合栈按最新 `main` 变基并对齐 `DetailsViewModel`。 |
| `#1267` vs `#1305` | 软重叠（6 文件：`TweaksRepository*`、`strings*.xml`、`feature/tweaks/presentation/stability`） | `#1305` 位于 Wave 2-A，在 `#1287` 与 `#1267` 之后 rebase 时一并刷新稳定性基线。 |

---

## 2. 上游 11 个开放 PR 标题规范化映射与正文改造摘要

所有 11 个上游 PR 统一采用英文评审正文并遵循 `pr` 技能标准四段结构：
1. `## Review & Merge Order`（顶置导航卡：标清波次、全栈树、`👉 This PR` 当前位置、`Must merge after`、下游依赖、已知冲突与 Git/Base 待办提示）；
2. `## Summary`（精炼 ASCII 流程图/文件树/状态机 + 精准变更点）；
3. `## Evidence`（**100% 完整保留原 PR 既有全部 `Closes/Fixes/Refs #issue`、测试命令与真机实证数据，零删减零臆造**）；
4. `## Merge Danger`（`Door: two-way / one-way` + `Blast Radius`）。

| Wave | PR | 栈归属 | 原标题 | 规范化新标题 | 正文关键修订点 |
|---|---|---|---|---|---|
| Wave 1-2 | [#1223](https://github.com/komi-store/komi-store/pull/1223) | Standalone (`main`) | `fix(ui): wrap settings text and show full version lines` | `fix(ui): wrap settings text and show full version lines` | 保持原标题；补顶置 Wave 1-2 无冲突导航卡、组件行宽树、`Evidence` 与 `Merge Danger`（two-way）。 |
| Wave 1-3 | [#1215](https://github.com/komi-store/komi-store/pull/1215) | `auth-stack 1/2` (`main`) | `fix(auth): map OAuth callback error reasons to typed errors` | `fix(auth) [auth-stack 1/2]: map OAuth callback error reasons to typed errors` | 补栈标识与双向链接 `#1216`、ASCII 错误映射表、单元测试证据与 `Merge Danger`（two-way）。 |
| Wave 1-3 | [#1216](https://github.com/komi-store/komi-store/pull/1216) | `auth-stack 2/2` (`stack/auth-error-mapping`) | `fix(auth): pace device-code polling and cool down on rate limit` | `fix(auth) [auth-stack 2/2]: pace device-code polling and cool down on rate limit` | 补栈标识、明确 `Must merge after: #1215` 与合入后 rebase/retarget 提示、节流状态流图与完整验证命令。 |
| Wave 1-4 | [#1218](https://github.com/komi-store/komi-store/pull/1218) | `details-stack 1/2` (`main`) | `feat(details): add a switch to defer README and release loading` | `feat(details) [details-stack 1/2]: add a switch to defer README and release loading` | 补栈标识与下游 `#1308` 链接、标明与 `#1267`/`#1295` `strings*.xml` 冲突提示、补 `SectionsLoad` 状态机图与完整验证证据。 |
| Wave 1-4 | [#1308](https://github.com/komi-store/komi-store/pull/1308) | `details-stack 2/2` (Draft, `feat/detail-deferred-sections`) | `perf(details): publish the header and release window independently` | `perf(details) [details-stack 2/2]: publish header and release window independently` | 补栈标识与 `Must merge after: #1218`、标清 Draft 状态与独立发布流水线图、保留全部本地测试与待真机证明项。 |
| Wave 1-5 | [#1267](https://github.com/komi-store/komi-store/pull/1267) | Standalone (`main`) | `feat(translation): add Index-Translate, Baidu and OpenAI-compatible providers` | `feat(translation): add Index-Translate, Baidu and OpenAI-compatible providers` | 保持原标题；补顶置 Wave 1-5 导航卡与 `strings*.xml` 冲突说明；**100% 完整保留 `Closes #1252`, `Closes #1246`, `Refs #675/#859/#813`、Issues 表、Android 16 平板 Godot README 实测及 Android 17 未测声明**；补 `Merge Danger`（重点标出 Android 全局明文 HTTP 安全边界）。 |
| Wave 1-6 | [#1287](https://github.com/komi-store/komi-store/pull/1287) | `update-stack 1/4` (`main`) | `fix(db): add DB27 and harden failed opens` | `fix(db) [update-stack 1/4]: add DB27 recovery and harden failed opens` | 补 4 层主栈 + 侧支 `#1305` 导航树、已追加单 commit revert `01ee528a7` 彻底清除 `737d6f064` fork README 横幅（`README_IN_PR_FILES=0`，diff vs `origin/main`=0）并刷新 PR 正文、完整保留 DB27 迁移/抢救规则与真机 `outcome=salvaged` 实证、`Merge Danger` 标 `one-way`（schema version bump）。 |
| Wave 2-B | [#1288](https://github.com/komi-store/komi-store/pull/1288) | `update-stack 2/4` (`stack/update-evidence-db`) | `fix(update): one evidence path, one revision fence, and DB25 parity` | `fix(update) [update-stack 2/4]: unify update evidence path, revision fence and DB25 parity` | 顶置完整 4 层栈导航（补齐 `#1309`）；保留全部 8 项核心架构与 `Review map`、88 条 DB25 parity、57 条 `InstalledAppUpdatesTest`、SM-X730 平板实测（`5132c5d7...`）及 `Supersedes #1211/#1212/#1213/#1241/#1242`。 |
| Wave 2-B1 | [#1295](https://github.com/komi-store/komi-store/pull/1295) | `update-stack 3/4` (`stack/update-evidence-main`) | `feat(ui): consume recovery notice, show unknown check state, and record forced selection` | `feat(ui) [update-stack 3/4]: consume recovery notice, show unknown check state and record forced selection` | 顶置完整 4 层栈导航并双向链接 `#1288` 与 `#1309`；**移除过时的 `fee0a2f77` 引用**，改为准确说明当前 base `fc76ecb6a` 落后 `#1288` 最新头 `89dda8249` 1 commit（合并前待同步）；完整保留 14 条测试、审查映射表与 SM-X730 实证。 |
| Wave 2-B1 | [#1309](https://github.com/komi-store/komi-store/pull/1309) | `update-stack 4/4` (`stack/update-evidence-ui`) | `fix(details): sync a refresh through the shown release` | `fix(details) [update-stack 4/4]: sync manual refresh through shown release` | 顶置完整 4 层栈导航并标明 `Must merge after: #1295`；**移除上游不存在的本机路径 `komi-state/2026-12-05-refresh-freshness-contract.md`**；保留全套本地检查与 Xiaomi DB27 Legado 实测（`3.26.33 -> 3.26.34`、`device-t1309d.png`）及待办项。 |
| Wave 2-A | [#1305](https://github.com/komi-store/komi-store/pull/1305) | `after #1287` (`stack/update-evidence-db`) | `feat(diagnostics): add a four-level history manager` | `feat(diagnostics) [after #1287]: add four-level diagnostic history manager` | 补侧支标识与 `Must merge after: #1287`、显式标注当前 base `cfbf89841` 落后 `#1287` 头 8 commits（待 rebase & retarget 至 `main`）、保留 4 车道预算分配与 `23116PN5BC` 真机实证。 |

---

## 3. 自有 Fork（`illumiat/komi-store`）新拆分 PR 已创建总表（全 7 单收官：Batch 1 + Batch 2 + Batch 3）

| 序号 | Fork PR | Wave / 栈位 | 目标 `base` <- `head` (40 位 SHA) | 规范化 PR 标题 | 验证实证 |
|---|---|---|---|---|---|
| Fork PR 1 | [#6](https://github.com/illumiat/komi-store/pull/6) | Wave 1-1（`Flat-1`） | `main` <- `fix/sched-cache-clear-preserve-downloads` (`4d1e02f81dd959555247404e84b8fa11ac7fd319`) | `fix(cache): preserve active and completed downloads when clearing app cache` | `:core:data:jvmTest` 142/142（含 `CacheClearPreservesDownloadsTest` 3/3）+ `:konsist-test:test` 20/20 + 静态/编译全绿 |
| Fork PR 2 | [#11](https://github.com/illumiat/komi-store/pull/11) | Wave 1-1B（`Flat-2`） | `main` <- `fix/sched-bug-dl-cap-race` (`8fa54d9fa8de2e9e79255bb53a53871fd05a4228`) | `fix(downloads): guard download concurrency slots atomically with a semaphore` | 1 原子 Commit（2 files）；撤回必红 20/20 反证；四段 100% 新鲜 Gradle 全绿（30 suites / **163/163 tests**、`FROM-CACHE=0`、0 new Lint、`stabilityCheck` 16/16）+ 独立复核 `F2-1..F2-4` 全部通过 |
| Fork PR 3 | [#7](https://github.com/illumiat/komi-store/pull/7) | Wave 2-C `[1/5]` | `stack/base-1288-update-evidence` (`89dda8249e2babdbe9d894ecee51c8ff03ee2392`) <- `stack/sched-01-gateway-update-tasks` (`9d2f6437bd4f5996a2883e96dc68da703711381d`) | `feat(scheduling) [1/5]: add narrow-gate network gateway, channel gate and update tasks` | 3 原子 Commit（`8d78ce85a` / `b9e6c4aef` / `9d2f6437b`）；`:core:data` 329/329 + `:feature:apps:presentation` 26/26 + AC8 1065ms->438ms + AC1..AC10 通过 |
| Fork PR 4 | [#8](https://github.com/illumiat/komi-store/pull/8) | Wave 2-C `[2/5]` | `stack/sched-01-gateway-update-tasks` (`9d2f6437bd4f5996a2883e96dc68da703711381d`) <- `stack/sched-02-clients-auth-js-hooks` (`d1185162aba40a18bc77cba31a991f2ebdb12f81`) | `feat(scheduling) [2/5]: unify client adapters, auth freeze fence, parallel image probes and JS display hooks` | 3 原子 Commit（`8139c3c83` / `8dbe21816` / `d1185162a`）；四段 100% 新鲜 Gradle 全绿（68 suites / 442 tests、`FROM-CACHE=0`、11 模块 `detekt`、Android/Desktop lint、`stabilityCheck` 16/16）+ 独立复核 `R1..R8` 全部通过（0 阻断） |
| Fork PR 5 | [#9](https://github.com/illumiat/komi-store/pull/9) | Wave 2-C `[3/5]` | `stack/sched-02-clients-auth-js-hooks` (`d1185162aba40a18bc77cba31a991f2ebdb12f81`) <- `stack/sched-03-browse-details-buffering` (`12df4823295fa9e6c895786f2640397ee4050663`) | `feat(scheduling) [3/5]: route browse and details through gateway pools with Replace/Join and UI buffering` | 3 原子 Commit（`7718863e5` / `bbf859a71` / `12df48232`，126 files）；四段 100% 新鲜 Gradle 全绿（19 模块 111 XML **869/869 tests**、`FROM-CACHE=0`、21 模块 `detekt`、`lintAndroidMain`/`lintDebug` 0 new、`stabilityCheck` 16/16）+ 独立复核 `S3-1..S3-7` 全部通过（0 阻断） |
| Fork PR 6 | [#10](https://github.com/illumiat/komi-store/pull/10) | Wave 2-C `[4/5]` | `stack/sched-03-browse-details-buffering` (`12df4823295fa9e6c895786f2640397ee4050663`) <- `stack/sched-04-scene-lifecycle-media` (`fbcd76129d673203e5319cdc350cb92768a2defe`) | `feat(scheduling) [4/5]: add SceneRegistry lifecycle teardown, media pool Coil routing and Konsist client boundary` | 3 原子 Commit（`6ac9af08b` / `eb32dfd71` / `fbcd76129`，54 files）；四段 100% 新鲜 Gradle 全绿（113 XML **886/886 tests**、`NetworkClientRulesTest` 4/4、`FROM-CACHE=0`、13 模块 `detekt`、`lintAndroidMain`/`lintDebug` 0 new、`stabilityCheck` 16/16）+ 独立复核 `S4-1..S4-5` 全部通过（0 阻断） |
| Fork PR 7 | [#12](https://github.com/illumiat/komi-store/pull/12) | Wave 2-C `[5/5]` | `stack/sched-04-scene-lifecycle-media` (`fbcd76129d673203e5319cdc350cb92768a2defe`) <- `stack/sched-05-download-host-autoupdate` (`f05423fd7552354b8d160e9492bc01abc746500e`) | `feat(scheduling) [5/5]: unify download host, BulkTransfer gateway, storage preflight and AutoUpdate yield` | 3 原子 Commit（`8056b9748` / `5479a80a6` / `f05423fd7`，47 files）；四段 100% 新鲜 Gradle 全绿（全量 110 XML **895/895 tests** + 终验复跑 73 XML **457/457 tests**、`FROM-CACHE=0`、**0 new Lint warning**、`stabilityCheck` 16/16）+ 独立复核 `S5-1..S5-6` FINAL PASS（0 阻断） |
| Fork PR 8 | [#13](https://github.com/illumiat/komi-store/pull/13) | Wave 2-C `[6/6]` | `stack/sched-05-download-host-autoupdate` (`f05423fd7552354b8d160e9492bc01abc746500e`) <- `stack/sched-06-details-1308-complete` (`9c4027c3a28264d8bc2fc46359512105e8581cdd`) | `feat(details) [6/6]: complete #1308 first-paint, /releases/latest gateway probe and SceneRegistry convergence` | 3 原子 Commit（`2d7b2211e` / `16d8f3209` / `9c4027c3a`，47 files）；四段 100% 新鲜 Gradle 全绿（80 XML **473/473 tests**、`FROM-CACHE=0`、**0 new Lint warning**、`stabilityCheck` 16/16）+ 独立复核 `P0-1..P0-5` FINAL PASS；另全量 18 PR 细调组合包 `fork/testbuild/all-unmerged-prs-20261211` (`76cea773a`) 经 24 模块 **1,057/1,057** JVM + **43/43** Android Host + Windows 隔离实启 15s（DB27 + 四级诊断 + 0 闪退）+ Android Debug APK 全验通过 |

---

## 4. 四处上游 Git/Base 硬症结诊断与处置状态（1 项已解决，3 项待用户拍板）

以下 4 项均涉及上游已开 PR 的 Git 提交历史或 PR `base` 分支指向；其中 §4.1 已获授权通过非重写单 commit Fast-Forward revert 彻底清除，其余 3 项仍保留不动待用户确认后执行：

### 4.1 `#1287`（`stack/update-evidence-db`）首 Commit 携带个人 Fork `README.md` 公告污染 —— ✅ 已解决（`01ee528a7`）

- **原始诊断**：`#1287` 的第 1 个 commit 为 `737d6f06490d863bcaab693e8f1aa6f4083f985e`（`docs: note that this fork exists only for testing in-progress PRs`），在 `README.md` 顶部新增 `+9/-0` 行个人 Fork 警告横幅。
- **已执行处置（方案 A，不重写下游栈 SHA）**：
  - 在 `<worktrees-root>/komi-db-pr`（分支 `db/pr`）基于 `58dfdb9d55c33bc4b42d5c219d63e588dfcb9ccc` 追加纯净 revert 提交 **`01ee528a7fa78399395a3f74814887fbfca8976f`**（`Revert "docs: note that this fork exists only for testing in-progress PRs"`）；
  - 双硬断言全部通过：仅触碰 `README.md`（`-9` 行），且 `git diff 19eb74474..01ee528a7 -- README.md` 为 0 字节；
  - 已严格 Fast-Forward 推送至 `origin/stack/update-evidence-db` 并更新 `#1287` 正文，`gh pr view 1287 --repo komi-store/komi-store` 实证 `headRefOid=01ee528a7fa78399395a3f74814887fbfca8976f`、`TOTAL_FILES=95`、`README_IN_PR_FILES=0`。

### 4.2 `#1305`（`feat/diagnostics-management`）Base 落后 `#1287` 9 个 Commits，需 Rebase + Retarget

- **实证诊断**：`#1305` 当前 `baseRefName = stack/update-evidence-db`，但 `baseRefOid`（真实 `merge-base`）停在早期提交 `cfbf89841`，落后 `#1287` 当前头 `01ee528a7` 共 **9 个 commits**（`7033ecfa5..01ee528a7`，涵盖 DB26 seen 快照、DB27 抢救路径与 `01ee528a7` README revert）。本地实测 `git merge-tree 58dfdb9d5 e01038711` 为 `CLEAN`（无文本冲突）。
- **影响面**：审查界面和 CI 未基于 `#1287` 最新 DB27 终态校验；且 `#1287` 若经 Squash 合入 `main`，`#1305` 会混入 `#1287` 的前 25 个历史提交。
- **建议处置命令（用户拍板后执行）**：
  - 若在 `#1287` 合并**前**先对齐 `#1287` 最新头：
    ```powershell
    git -C <worktrees-root>/komi-diag-management rebase --onto 01ee528a7 cfbf89841 feat/diagnostics-management
    ```
  - 若在 `#1287` 合入 `main` **后**直接切换至 `main`：
    ```powershell
    git -C <worktrees-root>/komi-diag-management fetch origin
    git -C <worktrees-root>/komi-diag-management rebase --onto origin/main cfbf89841 feat/diagnostics-management
    gh pr edit 1305 --repo komi-store/komi-store --base main
    ```

### 4.3 `#1295`（`stack/update-evidence-ui`）Base 落后 `#1288` 最新头 `89dda8249` 1 个 Commit

- **实证诊断**：`#1295` 当前 `baseRefOid`（`merge-base`）为 `fc76ecb6a`，落后 `#1288` 最新头 `89dda8249`（`fix(update): verify auto-update asset digest before install`）共 **1 个 commit**。本地实测 `git merge-tree 89dda8249 89ea79003` 为 `CLEAN`（无文本冲突）。
- **影响面**：`#1295` 及叠加在其上的 `#1309` 的 CI 跑在缺 `89dda8249` 的旧基底上。
- **建议处置命令（用户拍板后执行）**：
  ```powershell
  git -C <worktrees-root>/komi-diag-ui rebase --onto 89dda8249 fc76ecb6a stack/update-evidence-ui
  # 随后顺带把 #1309 顶层分支一并重放到新的 stack/update-evidence-ui 上：
  git -C <worktrees-root>/pr-detail-sync rebase --onto stack/update-evidence-ui 89ea79003 review/detail-refresh-sync
  ```

### 4.4 `#1216`（`fix/device-flow-polling-stacked`）Base 指向独立分支 `stack/auth-error-mapping`

- **实证诊断**：`#1215` 的 head 是 `fix/auth-error-mapping`（`1dd7185ae`），而 `#1216` 的 `baseRefName` 指向独立分支 `stack/auth-error-mapping`（同为 `1dd7185ae`）。两 PR 在 `AuthenticationViewModel.kt` 上直接叠栈。
- **影响面**：当 `#1215` 合入 `main`（尤其若 Squash Merge）后，`stack/auth-error-mapping` 不会自动并入 `main`，导致 `#1216` 无法直接合入 `main`。
- **建议处置命令（在 `#1215` 合入 `main` 后执行）**：
  ```powershell
  git -C <worktrees-root>/komi-fix-auth-mapping fetch origin
  git -C <worktrees-root>/komi-fix-auth-mapping rebase --onto origin/main 1dd7185ae fix/device-flow-polling-stacked
  gh pr edit 1216 --repo komi-store/komi-store --base main
  ```
