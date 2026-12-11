# #1309 重建后的死代码残留

## 原因

#1309 新 head `28cb50a1` 用 `checkTrackedPackages` 与 `relocateToUpdatedTarget` 取代旧的 `syncShownApp` 刷新路径。

新分支本身已不再包含 `syncShownApp`，但从上一版组合分支重合并时，旧的 merge 结果把它留在了 `DetailsViewModel` 中，形成无调用私有函数。

## 经过

20261205 组合树合并新 #1309 后，完整闸门在 detekt 失败：

```text
DetailsViewModel.kt:3617
Private function `syncShownApp` is unused. [UnusedPrivateMember]
```

确认：

- 全仓只有定义，没有调用；
- #1309 新 head 中该函数不存在；
- 旧 merge 残留只存在于组合分支，不是 #1309 PR 自身缺调用。

## 修复

只在组合分支删除 29 行死函数，不修改 #1309 PR。

```text
f4a51128b chore: drop the stale detail sync helper after the 1309 merge
```

修复后针对性检查：

```text
:feature:details:presentation:detekt       pass
:feature:details:presentation:jvmTest      pass
spotlessApply / spotlessCheck              pass
```

## 结果

完整组合闸门通过：

```text
jvmTest          786 tests, 0 failures
konsist           20 tests, 0 failures
detekt            0 findings
lint              通过
stabilityCheck    16/16 通过
assembleDebug     通过
```

APK：

```text
73,281,590 bytes
sha256 ba30ade70e2f28ac325feeacc9cb347ec66a48743bfa9260fc7d209943ae4403
```
