# Komi Store 叠栈管理与公开 Fork 托管规程

更新时间：2026-12-10（Asia/Shanghai）  
适用范围：调度改造多 PR 叠栈开发、前改后跟变基、预览分支合测、以及公开 `fork` 双轨托管（代码分支 + 脱敏孤儿文档分支）。  
关联文档：[工作区总览](../WORKSPACE.md) | [调度工作交接](scheduling-handoff.md) | [PR 台账](scheduling-pr-tracker.md) | [栈锚点清单](stack-manifest.json)

---

## 1. 现实痛点与矛盾

在 Komi Store 当前多条开放 PR 并行演进（`#1287` DB27 -> `#1288` Main 更新证据 -> `#1295` UI / `#1305` 诊断 / `#1226` Library 行改造 / `SCHED-GK-PR1` 调度内核）的真实开发现场，直接叠加开发极易踩中四类高频陷阱：

1. **热点接线文件引发连环冲突**：若新功能把数十行 Koin 绑定直接堆进 `SharedModule.kt`，任何上游或平行 PR（如 `#1295`、`#1305`、`#1226`）一旦调整 `SharedModule.kt` 或 `AppsViewModel.kt`，后续整条调度栈每次变基都要反复手工解同一片冲突。
2. **大杂烩单提交导致级联变基失控**：把网络网关、仓储重构、UI 接线和文档塞进 1 个巨型 Commit 后，前序 PR 一旦微调某一个文件，Git 无法按边界做三方合并，评审、cherry-pick 与局部回滚全部失去抓手。
3. **远端旧分支分叉导致误选错基底**：仓库当前存在 109 个历史 worktree 和 349 条引用，例如 `fork/stack/update-evidence-main`（`fee0a2f77`）仍停留在 2026-12-01 旧线，与 `#1288` 真实最新头 `89dda8249` 在 `d4c019526` 已分叉（ahead 22 / behind 40）。凭分支名肉眼变基极易把整条新栈叠到错的历史分叉上。
4. **私有本机资料混入公开仓库与误推上游的风险**：`komi-state/` 并非 Git 仓库且部分历史日志含本机绝对路径或设备序列号；同时本地同时挂有 `origin`（上游主仓库）、`cellrishi` 与公开 `fork`（`illumiat/komi-store`），手工执行 `git push` 一旦输错远端名或把 `komi-state` 直接并进主代码分支，会立即污染上游历史或暴露本机隐私。

---

## 2. 不可违背的设计目的与取舍方向

为让叠栈在「前序 PR 随时返工」与「后续阶段持续推进」之间保有足够的空间余量，同时守住零误推上游、零隐私外泄的底线，本仓库锁定以下四条不可违背原则：

### 2.1 叠栈空间余量三原则

1. **热点冲突面最小化（DI 与接线单行委托）**：
   - 新增子系统（如调度层）必须在独立模块文件（`SchedulingModule.kt`）定义 `Module.registerSchedulingGateway()` 与 `Module.registerScheduling()`，共享热点文件 `SharedModule.kt` 仅保留单行委托调用（相对基线 `89dda8249` 仅 `+1 / -17` 行），避免多 PR 争夺同一文件大段上下文。
   - 触碰已有平行开放 PR 热点（如 `#1226` 对应的 `AppsViewModel.kt`）时，优先将新策略抽到独立纯逻辑类（如 `AppsUpdateCheckPolicy.kt`），把 `AppsViewModel.kt` 改动压到最小接入面。
2. **正交原子提交分层（底核 -> 仓储重构 -> 接线文档）**：
   - 每条特性栈按依赖方向切分为边界正交的 Conventional Commits：底核无反向依赖可独立编译（Commit 1） -> 仓储拆分与模块补齐（Commit 2） -> 薄接线、UI 策略、后台调度与文档（Commit 3）。
   - 严禁把独立正确性缺陷（如 `SCHED-BUG-CACHE-CLEAR`、`SCHED-BUG-DL-CAP-RACE`）叠在特性栈顶部；独立 bugfix 一律直接平铺在 `origin/main` 之上。
3. **单一机器可读锚点 + 预览分支与 PR 分支彻底解耦**：
   - 所有叠栈基底一律以 [stack-manifest.json](stack-manifest.json) 记录的 **40 位精确 `baseSha` / `headSha`** 为准，绝不凭模糊分支名猜祖先。
   - 多分支联测统一通过一次性可弃置的 `testbuild/sched-preview` 集成预览分支完成；预览分支只进不出，**严禁反向合回任何单个 PR 分支**。

### 2.2 双轨托管与公开 Fork 安全红线

1. **远端硬隔离**：本地开发与栈托管只允许推送至 `fork`（`https://github.com/illumiat/komi-store.git`）。`origin`（`kurikomi-labs/komi-store`）与 `cellrishi` 属绝对禁推远端，未经用户明确指示严禁向其推送或执行 `gh pr create`。
2. **代码与文档双轨零交叉**：
   - 代码分支轨道（如 `fork/feat/sched-gk-update-tasks`）只含通过质量门的源码、测试与仓库内 `docs/agents/`，绝不混入 `komi-state/`。
   - 规范与台账归档轨道（`fork/komi-state-docs`）必须是与 `main` **零共同祖先**的独立孤儿分支（`git merge-base main komi-state-docs` 非 0 退出），严格按白名单纳入脱敏后的 Markdown、`stack-manifest.json` 与 `tools/stack-sync.ps1` 归档副本。
3. **公开仓库零敏感信息红线**：
   - 严禁将 `local.properties`、`build/`、`apk-stage/`、`apks/`、`.db`/`.png`/`.log`/`.patch`、第三方 `index-readme.md`、损坏的 404 占位文件、真实 Token/Cookie/口令、个人绝对主目录路径或真实设备序列号推入公开 `fork`。
   - `komi-state-docs` 每次推送前必须经过只读安全扫描（Secret、隐私路径、二进制与体积、0 共同祖先）放行。

---

## 3. 具体机械操作规程

### 3.1 共享仓库级 Git 栈级联配置

在共享 Git 仓库（任意关联 worktree 中执行一次即对全部 worktree 生效）开启以下三项局部配置，**不改动** `user.name`、`user.email` 或换行配置：

```powershell
git -C <worktree-path> config --local rebase.updateRefs true
git -C <worktree-path> config --local rerere.enabled true
git -C <worktree-path> config --local rerere.autoupdate true
```

作用说明：
- `rebase.updateRefs=true`：变基上层分支时自动级联更新中间分支指针，避免父子分支脱节；
- `rerere.enabled=true` + `rerere.autoupdate=true`：记录已解过的冲突模式，后续同链路前改后跟时自动复用冲突解法。

### 3.2 前改后跟标准四步流程（`status -> backup -> restack -> push-fork`）

所有日常栈同步操作统一通过仓库根目录工具脚本 `tools/stack-sync.ps1`（纯 Windows PowerShell 5.1 实现，无第三方依赖）执行：

1. **核对栈拓扑与锚点偏移（只读）**：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 status
   ```
   核对清单中每条分支的本地真实 HEAD、`baseSha` 与当前 `manifest.headSha` 是否一致，以及工作树是否干净。

2. **变基前强制本地快照备份（隐藏引用）**：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 backup -Branch feat/sched-gk-update-tasks
   ```
   脚本会在 `refs/backup/stack/<yyyyMMdd-HHmmss>/<branch>` 写入不可被远端误推的本地备份引用，并打印一键恢复命令。

3. **前改后跟级联变基（先 `-DryRun` 预演，再实执行）**：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 restack -Branch feat/sched-gk-update-tasks -DryRun
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 restack -Branch feat/sched-gk-update-tasks
   ```
   - 脚本前置检查：对应 worktree 必须 100% clean，拒绝在有未提交改动的工作树上变基；
   - 自动先调用 `backup` 落地备份引用；
   - 使用清单精确旧基底执行 `git rebase --onto <newBaseSha> <oldBaseSha> <branch> --update-refs`；
   - 变基成功后自动写回更新 `komi-state/stack-manifest.json` 中对应层的 `baseSha`、`headSha` 与 `commits`。

4. **受控强推到唯一合法远端 `fork`（`--force-with-lease`）**：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 push-fork -Branch feat/sched-gk-update-tasks -DryRun
   powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 push-fork -Branch feat/sched-gk-update-tasks
   ```
   - 脚本**硬编码校验**：目标 remote 必须严格等于 `fork` 且 `git remote get-url fork` 精确匹配 `illumiat/komi-store`；传入 `origin`、`cellrishi` 或任何其他名称会立即打印拦截报错并以非 0 退出码终止；
   - 一律采用 `--force-with-lease`，拒绝裸 `--force`。

### 3.3 集成预览分支生成（`preview`）

当需要将多条尚未合并的叠栈分支合在一起打本地测试包时，使用独立预览分支 `testbuild/sched-preview`：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 preview -DryRun
powershell -NoProfile -ExecutionPolicy Bypass -File tools\stack-sync.ps1 preview
```

预览分支每次从基底重新按清单顺序合并生成，测完即可丢弃或重建，绝不作为其他 PR 的父分支。

### 3.4 冲突中止与一键回滚规程

若 `restack` 期间遇到意外冲突且需要立即回退到变基前精确状态：

```powershell
# 1. 若仍在 rebase 状态，先中止变基
git -C <worktree-path> rebase --abort

# 2. 使用 backup 步骤打印的隐藏备份引用精确回滚分支指针
git -C <worktree-path> update-ref refs/heads/<branch> refs/backup/stack/<timestamp>/<branch>
git -C <worktree-path> reset --hard refs/heads/<branch>
```

回滚后重新运行 `tools/stack-sync.ps1 status` 确认 `headSha` 与回滚前一致，再定位具体冲突提交。

### 3.5 孤儿文档分支 `komi-state-docs` 同步规程

1. 每次在临时 worktree 中按白名单导出并脱敏（移除个人路径、设备序列号、404 占位文件、控制符与 BOM），提交至本地 `refs/heads/komi-state-docs` 后立即删除临时 worktree，不增加本地常驻 worktree 数量；
2. 核验 `git merge-base main komi-state-docs` 返回非 0（证明与 `main` **0 共同祖先**）；
3. 经只读安全扫描确认 A/B/C 类风险全部 0 命中后，方可执行 `git push -u fork komi-state-docs`（绝不推往 `origin`）。
