# Komi Store PR / 安装包状态

更新时间：2026-11-02
主线仓库：`komi-store/komi-store`
Fork：`illumiat/komi-store`

## 主线已开 PR（9 个，均 open）

| PR | 内容 | base |
|---|---|---|
| #1241 | 同 release 内 asset 重建基础修复 | main |
| #1223 | 设置行/版本行 UI | main |
| #1218 | 详情延迟加载开关 | main |
| #1217 | 详情跟随应用主题 | main |
| #1216 | device-code 轮询限流 | stack/auth-error-mapping |
| #1215 | OAuth 错误映射 | main |
| #1213 | update revision CAS / DB24 | stack/1171-binding-v2 |
| #1212 | boundAt / DB23 | stack/1171-pending-v2 |
| #1211 | pending install / DB22 | main |

## 未提交主线：3 组 stack

### A. 详情性能
提交范围（旧 integration 上）：

```text
d9e66f751  header first
799928563  latest first
3ca4d0dd8  skeleton
89488e249  asset skeleton
255c5c16d  latest short endpoint
5075735c2  latest parallel
6dcc023bb  latest after header + timeout
6b682f451  parallel sections
d577ec7b4  unified skeleton
```

依赖：#1217、#1218。

### B. 详情刷新同步

```text
016cca179  persist refreshed release
e22516b02  same-tag guard
e574e9def  no-identity guard
32403dd13  unified update writer
91f3dec4e  distinct unknown tag
f71cc2bab  library re-read
e1ad33b06  timestamp tag ordering
```

依赖：#1211 → #1212 → #1213（DB24）。

### C. DB25 每包开关

本地分支：`feat/release-asset-rebuild-detection`

```text
b7e6e6489  DB25 setting
ee7178835  bytes/asset identity detection
be3ef0a37  advanced settings UI
```

依赖：B + #1241。
注意：不能再新增独立 helper/parser 模块；逻辑已折回 `InstalledAppUpdateWrites` / `CheckAgainstWindow` / `VersionMath`。

## 安装包
最新包是 `testbuild-all-prs-20261025u`，不代表最新主线，也不包含：

- #1241 基础修复；
- DB25 开关；
- 最新 upstream main（当前 `19eb74474`，reviews 合并）。

“最新 main + 全部 open PR”的 overlay 已尝试：

```text
<workspace-root>/komi-state\main-latest
```

结果：117 个文件覆盖后，`core/presentation` 编译失败，原因与 reviews 合并后的改动重叠。暂停，等前置 PR 合并后再处理。

## 前置合并后的操作
1. fetch 最新 main；
2. 按 PR 合并顺序更新：
   ```text
   #1211 → #1212 → #1213
   #1215 → #1216
   #1217 → #1218
   #1223
   #1241
   ```
3. 性能 stack：
   ```bash
   git rebase --onto main <old-base> <perf-stack>
   ```
   重点冲突：`DetailsViewModel.kt`、`Header.kt`、`SmartInstallButton.kt`。
4. 同步 stack：rebase 到含 DB24 的 main。
5. DB25 stack：rebase 到含同步 + #1241 的 main，处理 DB 24→25 迁移编号。
6. 出包：最新 main + 上述全部改动，构建 DB25 安装包。

## 弃置内容
旧 WIP / verify 分支不进包、不再提交：

- `wip/1040-external-installer-20261102`
- `wip/download-pr5-20261102`
- `wip/perf-coil-20261102`
- `wip/perf-transition-20261102`
- `verify/pr1041-cellrishi`
- `verify/all`
- `backup/*`

原因：对应功能已在集成/主线或属于临时验证。
