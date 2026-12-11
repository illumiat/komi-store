# 五个 PR 的提交规划

## 一、事实基线（已核实）

| PR | 分支 | tip | 提交数 | 改动 | 可送审 |
|---|---|---|---|---|---|
| **A** | `perf/app-icon-cache` | `96a4bd38` | **8** | 6 文件 **+517/−66** | ✅ 需压提交 |
| **B** | `perf/search-layoutinfo` | `a0a0939a` | 1 | 1 文件 +22/−17 | ✅ 直接可用 |
| **C** | `chore/drop-shared-transition-scaffold` | `eb68516a` | 1 | 2 文件 +147/−177（实质 +1/−31）| ✅ 建议改一句提交信息 |
| **D** | `perf/image-loading-indicator-loading-state` | `ef564698` | 1 | 1 文件 +28/−1 | ✅ 直接可用 |
| **F** | `perf/throttle-download-progress` | `4195b845` | **6** | **53 文件 +5458/−461** | ❌ **不可直接送审** |

远端状态：
- `origin` = `kurikomi-labs/komi-store`，`origin/main` = **`3351dd8d`（未移动，五个分支都基于它）**
- `fork` = `illumiat/komi-store`，只有 `fork/perf/app-icon-cache`，且停在 **`1ebde030`**（原始提交，缺全部修复）
- `gh` 可用，已登录 `illumiat`

## 二、PR-F 的阻塞原因

`4195b845`（节流，+25/−0）的父提交是 `0b0bc2a7`，属于一个**未合并的 5 提交下载栈**：

```
4195b845  perf(download): emit progress on a time budget      ← 只有这个是我们的
0b0bc2a7  fix(apps): settle a pending park ...
5532c21b  fix(updates): let the parked-file sweep re-prove ...
e4ad6c20  fix(apps): keep a parked install until ...
60864062  fix: let a details-screen download show up ...
21cb3dd3  feat(downloads): resume interrupted downloads ...   ← 这个栈的根
```

**已实测**：该提交的补丁 `git apply --check` 到 `3351dd8d` **失败**（两个文件都已有其他改动，AndroidDownloader 差 475 行、DesktopDownloader 差 465 行）。

**但 `origin/main` 的循环结构与节流所需的位置几乎一致**：

| 文件 | main 上的位置 |
|---|---|
| `AndroidDownloader.kt` | `L158` 循环、`L163` emit、`L180` 最终 emit |
| `DesktopDownloader.kt` | `L148` 循环、`L153` emit、`L170` 最终 emit |

⇒ **唯一可行路径：在 `3351dd8d` 上手工重做这 ~10 行/文件**，产出独立的 1 提交分支。

## 三、提交计划

### 步骤 0 · 前置（必须你确认）

| # | 决策 | 我的建议 |
|---|---|---|
| 0.1 | PR-A 压成几个提交 | **压成 2 个**（试验历史对审核者只是噪声，理由已写进代码注释与账本）|
| 0.2 | PR-A 是否等设备测量预热效果后再送审 | **先送审、正文标注"预热效果未测"**；设备回来自行补测并在 PR 里更新读数 |
| 0.3 | PR-C 是否 amend 那句机制描述 | **是**（"它本身就是个 Box" 是错的，实为 `LookaheadScope` + `Box`）|

### 步骤 1 · PR-A 压提交

保留原 8 提交到 tag `backup/prA-8commits`，然后重排为：

| 新提交 | 内容 |
|---|---|
| **1** | `perf(apps): resolve application icons off the main thread and cache them` —— `AppIconCache` 三件套 + `InstalledAppIcon` + 目标尺寸栅格化 + affected 集合含 `states` + `prefetch` 接口 |
| **2** | `perf(apps): warm the icon cache from the composition root` —— `AppIconWarmup.kt` + `AppNavigation` 一行 |

理由：8 个提交里同一文件被改写 5 次（净增 517，但各提交增行数相加 566），审核者只能要么跟着试错走一遍、要么只看最终 diff。压平后**设计理由全部在代码注释里**，演进过程在账本 [fix-ledger.md](verify/fix-ledger.md) 里。

**⚠️ 副作用**：压提交会改变 SHA ⇒ 三模型评审（跑在 `c564cf8b`）与最终 tip 不再对应。实际内容对应关系是：`c564cf8b` + `96a4bd38` 的四项修复 = 最终树。**正文里要如实写这一句。**

### 步骤 2 · PR-F 在 main 上重做

新建 `perf/throttle-download-progress-v2`，基于 `3351dd8d`，把节流手工落进两个 downloader。产物体量应回到 **2 文件 +25/−0**。

原分支 `perf/throttle-download-progress` 保留不动（它属于那个下载栈）。

### 步骤 3 · PR-C 改提交信息

`git commit --amend` 改写机制描述（SHA 变化，无其他影响）。

### 步骤 4 · 推送到 fork

```
git push fork perf/app-icon-cache                     # 需要 --force（fork 上停在 1ebde030）
git push fork perf/search-layoutinfo
git push fork chore/drop-shared-transition-scaffold
git push fork perf/image-loading-indicator-loading-state
git push fork perf/throttle-download-progress-v2
```

**只有 `perf/app-icon-cache` 需要 `--force-with-lease`**（其余从未推送过）。

### 步骤 5 · 开 PR

全部对 `kurikomi-labs/komi-store:main`，**彼此独立，无先后依赖**（A/B/C/D/F 改的是不同文件）。

```
gh pr create --repo kurikomi-labs/komi-store --base main \
  --head illumiat:perf/app-icon-cache --title "..." --body-file ...
```

| PR | 标题建议 | 正文状态 |
|---|---|---|
| A | `perf(apps): resolve application icons off the main thread and cache them` | [PR-A-body.md](PR-A-body.md) **需更新**（加预热、栅格化、两项评审修复）|
| B | `perf(search): key the load-more effect on a derived flag, not layout values` | **待写** |
| C | `chore(nav): drop the shared-element scaffold that nothing consumes` | **待写** |
| D | `perf(images): show the loading spinner only after the load drags on` | **待写** |
| F | `perf(download): emit progress on a time budget, not once per buffer` | **待写** |

## 四、送审前仍未闭合的项（必须如实写进 PR 正文）

| 项 | 状态 | 处理 |
|---|---|---|
| PR-A 预热是否真的让首帧有图 | **未测**（设备掉线）| 正文标注；设备回来自行补 |
| PR-A 位图驻留量级 | **未测** | 正文标注 |
| PR-A `states` 无上界（`ICON_CACHE_SIZE` 不是内存上界）| 已知未修 | 正文列为已知限制（已有）|
| PR-A 三广播重复失效 | 已知未修（契约核不到）| 正文列为已知限制（已有）|
| PR-A 无负缓存 | 已知未修 | 正文列为已知限制（已有）|
| PR-A 最后 4 项修复未经二次评审 | `96a4bd38` | 正文写明：那 4 项来自三模型交叉确认 + 逐条 C1 核对 |
| PR-B/D/F 只有一次针对性核对 | 通过 | 正文写一句核对依据 |
| PR-C 机制描述 | 待 amend | 步骤 3 |

## 五、我建议的执行顺序

1. **先确认 0.1 / 0.2 / 0.3**
2. 做 PR-F v2（唯一有技术风险的动作，越早暴露越好）
3. 压 PR-A 提交
4. 改 PR-C 提交信息
5. 写 B/C/D/F 四个正文
6. 更新 PR-A 正文
7. 推送 → 开 PR

**第 2 步建议先做**：如果节流在 `origin/main` 上难以干净落地（比如那个循环里 `percent` 的计算方式不同），我会更早知道，而不是等推到第 7 步才发现。
