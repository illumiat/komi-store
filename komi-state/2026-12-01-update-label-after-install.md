# 更新完成后残留“更新”标签

## 现象

平板 SM-X730 安装 `testbuild-all-prs-20261201` 后，应用库仍把 Komi Store 显示为可更新。

设备版本：

```text
package     zed.rainxch.githubstore
versionName 1.9.4
versionCode 23
```

数据库 `user_version=26`，`integrity_check=ok`。异常行：

```text
installedVersion       testbuild-all-prs-20261201
latestVersion          testbuild-all-prs-20261201
installedReleaseId     463921616
latestReleaseId        463921616
installedAssetId       814374193
latestAssetId          814374193
installedAssetDigest   sha256:bbc5d135...c96e
latestAssetDigest      sha256:bbc5d135...c96e
latestVersionCode      NULL
isUpdateAvailable      1
updateMetadataJson     NULL
```

release、asset、digest、tag 全部相同，仍被标记为有更新，说明不是滚动 tag 的正常重报，而是安装后的 flag 重算错误。

## 原因

安装日志顺序：

```text
04:53:51  self check: old tag -> testbuild-all-prs-20261201, isUpdate=true
04:53:59  Updating app version ... to testbuild-all-prs-20261201
04:54:02  app restarts
04:54:02  Broadcast touch with no version change
04:54:02  Resolved self-update pending install: 1.9.4 (code=23, tag=testbuild-all-prs-20261201)
```

进程重启后，`resolveSelfPendingInstall` 调用 `settleInstallFromSystem`。该函数用：

```kotlin
updateFlagAgainstSnapshot(reached.versionCode, reached.versionName)
```

重算 flag。`latestVersionCode == NULL` 时，这个函数退回比较：

```text
latestVersion      testbuild-all-prs-20261201
installedVersionName 1.9.4
```

两者不可调和，`isVersionNewer` 判为 true，于是把已经安装完成的状态重新写成 `isUpdateAvailable=1`。

结算路径没有先判断：

```text
reached.resolvedTag == latestVersion
```

滚动 tag 和 versionName 不可比，导致“已经装到 stored latest”仍被当成“快照更新”。

## 修复

最小修复只改 `settleInstallFromSystem`：

```kotlin
val snapshotCodeIsKnown = latestVersionCode != null && latestVersionCode > 0L
val settledTheStoredTag =
    !snapshotCodeIsKnown &&
        VersionMath.isExactSameVersion(reached.resolvedTag, latestVersion)

isUpdateAvailable = !settledTheStoredTag && updateFlagAgainstSnapshot(
    reached.versionCode,
    reached.versionName,
)
```

语义：

- `latestVersionCode` 未知或为 0，且结算 tag 已等于 stored latest：清 flag。
- `latestVersionCode` 已知且大于已装 code：保留原来的“快照仍更新”判决。
- 其他路径不改。

## 测试

新增回归测试：

```text
InstalledAppUpdatesTest.settleInstallFromSystemClearsFlagWhenTheSettledTagIsTheStoredTag
```

反证结果：

- 修改前：该测试精确失败，`Expected value to be false`，复现平板现场。
- 修改后：该测试通过。
- 既有契约 `settleInstallFromSystemKeepsUpdateFlagWhenSnapshotNewer` 继续通过。

## 结果

修复提交：

```text
98038ea0c fix(update): clear the settled update flag when the stored tag is installed
```

已推送 #1288，并同步到 #1295 与组合测试分支 `f1e609957`。

组合闸门：

```text
spotlessCheck / compileKotlinJvm / compileAndroidMain   pass
jvmTest                                                 756 tests, 0 failures
konsist                                                  20 tests, 0 failures
detekt                                                   0 findings
lintDebug / lintAndroidMain                              pass, no new issues
stabilityCheck                                           16/16 pass
assembleDebug                                            pass
git status                                               clean
```

新 APK：

```text
androidApp-debug.apk
73,616,156 bytes
sha256 5132c5d7d26a433c544eca6b4429bb08f1200e18ab77f8af1c5dd0ac1ec16254
```

平板复验：

```text
设备                  SM-X730
安装包 SHA256         5132c5d7d26a433c544eca6b4429bb08f1200e18ab77f8af1c5dd0ac1ec16254
与 20261201a 一致     是
应用库                 已是最新，无更新标签
self isUpdateAvailable 0
可用更新数             0
user_version           26
integrity_check        ok
```

说明：精确的 pending-settle 路径由新增回归测试固定（修改前精确变红、修改后变绿）；真机确认修复后的安装包不再显示残留标签。

PR 测试状态：

```text
#1288  GitHub CI 全绿
#1295  GitHub CI 全绿
```

#1288 与 #1295 正文已加入红/绿回归测试、真机安装 hash、数据库 flag=0 与“无更新标签”的验证结论。

---

## 后续审查与 identity 补强（2026-12-01）

后续双轴审查确认，原最小修复解决了真机现场，但 `settledTheStoredTag` 只比较 tag，没有区分同 tag 下的不同 build。若安装期间 stored latest 的资产被重建，原条件可能把仍有更新的状态清成 `isUpdateAvailable=0`。

保留原修复并做局部补强：

```text
code 未知 + 同 tag + build 未变 -> false
code 未知 + 同 tag + build 已变 -> true
code 已知或异 tag               -> 保持原比较逻辑
```

实现先计算 `settled = withSettledInstallIdentity(...)`，再用现有 `VersionMath.assetBuildChanged` 比较 stored latest 与结算后的 installed identity。digest 仍优先于 asset id，未引入新的并行判据。

最终提交：

```text
817e3ac35 fix(update): compare the settled build within a stored tag
```

UI 栈已重放到 `73746933d`，Main 修复是其祖先。

新增并执行四条回归用例：

```text
settling_the_installed_stored_tag_without_a_build_change_clears_the_flag
settling_the_stored_tag_with_a_new_digest_keeps_the_flag
settling_the_stored_tag_trusts_the_digest_over_the_asset_id
a_zero_snapshot_code_still_counts_as_unknown_when_settling
```

第一条从真实 `pendingInstallResolution` 入口生成 `Reached`，不再只手工构造结算输入。

反证：临时恢复旧表达式后，379 个 domain 测试中恰好 `settling_the_stored_tag_with_a_new_digest_keeps_the_flag` 失败；恢复增强实现后全绿。`InstalledAppUpdatesTest` 最终 57 tests / 0 failures。

Main 与重放后的组合栈均通过：

```text
spotlessCheck / compileKotlinJvm / compileAndroidMain   pass
jvmTest / detekt / konsist                              pass
lintDebug / lintAndroidMain                              pass, no new issues
stabilityCheck                                           pass
assembleDebug                                            pass
git diff --check / git status                            clean
```

范围边界：`latestVersionCode > 0` 的比较分支未改；target code 未知时 parked identity 未提升的极窄旧路径也未扩大处理，避免把本次小修复变成全局结算重写。

远端 CI：#1288 与 #1295 在最终 SHA 上均为全绿。

## 最终上游状态

DB26 命名收尾后，上游 stack 更新为：

```text
DB PR #1287    d4c019526
Main PR #1288  fee0a2f77
UI PR #1295    988e48599
```

三只 PR 的 GitHub CI 全绿，完成列名/DAO/codec 改名与根目录 `DB-NAMING.md` 契约同步。

fork 镜像 PR #3/#4/#5 已关闭，指向同一组 head，不再作为评审入口。
