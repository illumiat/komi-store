# komi-store 继承台账（接手清单）

> 生成：2026-10-17，接手 handover-komi-store-20261017.md 后补全
> 用途：把「主交接文档 §5/§6/§7」+「仓库根目录旧交接材料」+「文档未完项」合成一份**查询用**台账
> 原则：只记**可执行契约与事实**，不重复抄已有文档的规则原文

## ⚠️ 本文件的定位（先读这条）

**这是「沉淀 + 通知」，不是待办清单。** 继承内容按性质分三类：

| 性质 | 内容 | 何时用到 |
|---|---|---|
| **通知**（少量） | 上游 slug 改名、技能真实位置、open PR 集合变化、#1041 head 变动、`verdict-pr1033.md` 缺失 | 只在动到相关对象时查一眼，避免用错事实 |
| **契约沉淀**（大量） | §2 的远端/验证命令/代码规范/评审方法论/写操作铁律/命令卡 | **不是要执行的任务**，而是行动的边界——做任何事之前对照，别违反 |
| **历史产物**（大量） | 旧交接文档、设计稿、调查中间产物、1700 张截图、9 份 testbuild notes | 需要时检索，不需要时不必读 |

**§3 的「未完项」= 积压（backlog），不是排期。** 它们本来就挂着，不被本文件激活；除非用户单独指派或有外部触发（如维护者合并 #1011），否则**不动**。

**当前唯一的活动任务**是用户当场指派的那条（性能调查：tab 切换延迟 + 滑动掉帧）。

---

## 一、继承来源总览

| 来源 | 位置 | 日期 | 性质 | 是否仍有效 |
|---|---|---|---|---|
| 主交接文档 | WorkBuddy `outputs/handover-komi-store-20261017.md` | 10-17 | 在办事务 + 栈结构 + 风险登记册 | 有效（事实层已按 `takeover-verification-20261017.md` 校正） |
| 维护者交接 | `<worktrees-root>/komi-store/HANDOVER.md`（未跟踪） | 09-08 | 项目结构/技术栈/代码规范红线/验证清单 | **有效**，是代码规范与验证命令的权威源 |
| Git 管理交接 | `<worktrees-root>/komi-store/GIT-HANDOVER.md`（未跟踪） | 09-10 | 纯 Git/PR 方法论（可跨仓库复用） | **有效**，是流程与审查方法论的权威源 |
| 版本比较设计 | `<worktrees-root>/komi-store/VERSION-ORDERING-DESIGN.md` | 09-15 | 22KB，#934 那条线的设计稿 | 待核（#934 相关产物已落地，设计稿是否已完全兑现未验证） |
| 调查中间产物 | `<worktrees-root>/komi-store/_*.txt`（12 个） | 09-15 | 版本检测调查的原始命令输出 | 归档价值，非契约 |
| 领域技能 | `<user-home>/.dsh/skills/komi-store-{testbuild,update-detect,download-verify}` | — | 三条报障/发布流程 | 可用（**文档 §5 写的位置「WorkBuddy」是错的**） |

---

## 二、可执行契约速查（合并去重后）

### 2.1 仓库与远端（**主文档 §5 此处有误，以此为准**）

| 名称 | 地址 | 用途 |
|---|---|---|
| `origin` | `github.com/kurikomi-labs/komi-store` | 上游主仓库（组织 2026-09-04 由 `komi-store` 改名；旧 URL 仅 web 重定向，`gh api` 用新路径最稳） |
| `fork` | `github.com/illumiat/komi-store` | 个人 fork，**所有 PR 头分支推这里** |
| `cellrishi` | `github.com/cellrishi-code/komi-store` | 本次为跟进 #1041 新增；#1041 头分支在作者自己 fork |

**核心纪律：push 永远指名 remote。** `git push origin <branch>` 无上游写权限会 403，正解是 `git push fork <branch>`。

### 2.2 本地验证清单（PR 前必跑；本仓库**无 CI**）

```bash
./gradlew ktlintCheck                                        # 风格（注意：模块级没有 ktlintCheck 任务）
./gradlew :core:domain:jvmTest                               # 领域测试（当前 79 个）
./gradlew :composeApp:compileKotlinJvm :composeApp:compileDebugKotlinAndroid   # 双端编译
# 改了 feature 模块再加对应 :feature:<x>:presentation:compileKotlinJvm
```

- JVM 测试任务名是 `:core:domain:jvmTest`，**不是** `allTests`/`jvm`；
- Android 编译任务名带后缀：`compileDebugKotlinAndroid`，**不是** `compileKotlinDesktop`；
- 构建需 `local.properties` 指向 Android SDK；**git worktree 里不会自动有，必须手工拷**（我已对本轮新建的 worktree 逐一补上）。
- ⚠️ 质量闸门假象（主文档 R4）：`ktlintCheck` 恒绿（`ignoreFailures`）且只覆盖 `:composeApp`。

### 2.3 代码规范红线（违反会被拒或要求整改）

1. **无 KDoc、无函数/类文档**；inline 注释仅限「非显然不变量 / 棘手并发 / workaround」。判据：read 代码能回答的 why，删掉注释。
2. 布尔命名 `isXxx/hasXxx/canXxx`；私有状态用下划线前缀 `_state`。
3. 提交信息：`fix:`/`feat:`/`refactor:` 前缀 + 小写祈使句 + 一句话 what，**<72 字符**；**不带 ` (#编号)`**（会生成删不掉的 timeline 引用事件）。
4. 绝对化措辞（"only"/"never"/"always"）容易在演进中变成谎言——写的时候留诚实余地。

### 2.4 评审方法论（双轴 + 盲审 + 收敛判据）

- **双轴分开跑、不合并不排序**：Standards 轴（仓库成文规范 + Fowler 坏味道基线）／Spec 轴（是否忠实兑现 PR 正文与 issue：缺失、多做、看似实现实则错）。
- **盲审**：审查者只喂 diff + PR 正文，**不给历史结论、不给严重度引导词**；实测带严重度引导语会让 ~60% 指控变成虚报。
- **每条报告先实弹核验再采纳**：正则行为写脚本复现、并发时序读源码推演、对照 main 分辨「新引入」还是「既有问题」。
- **收敛判据**：单轮 0 硬性违规 + ≤2 判断项 + 0 真问题 → 内部审查收敛停手，剩余增量留给人工评审。
- 重构 PR 的核心不变量是**行为等价**：逐 hunk 对比重构前后，专盯副作用位置变化、异常语义变化、**陈旧快照（列级写 vs 整行写）**。

### 2.5 GitHub 写操作控制（铁律）

1. **未经人确认，AI 禁止任何 GitHub 写操作**（评论、编辑 PR 正文、创建 PR、合并、push）。流程：起草 → 人过目 → 批准 → 执行。
2. AI 审查报告只落本地文件，不直接发 GitHub。
3. PR 正文修改标准回路（改完必须核实生效）：

```bash
gh api repos/<org>/<repo>/pulls/<n> --jq .body > draft.md
gh pr edit <n> --repo <org>/<repo> --body-file draft.md
gh api repos/<org>/<repo>/pulls/<n> --jq '.updated_at'    # "发出去" ≠ "生效了"
```

4. gh 工具坑：Git Bash 下 `gh api` 端点**去前导斜杠**；`git/commits` 端点短 sha=404（须完整 40 位）；`gh api` 传 stdin body 须显式 `--input -`；Bash 里 `--body-file` 用相对路径找不到文件，用绝对路径。
5. 撤回已推分支用显式 lease：`git push --force-with-lease=refs/heads/<b>:<sha>`。
6. **审查者放弃的注释不得回带**（force-push/换代后做「复活比对」）。

### 2.6 快速命令卡

```bash
# worktree 隔离（多 PR 在飞时禁止直接切分支改代码）
git worktree add .worktree-x fork/<branch> && cp local.properties .worktree-x/
git worktree remove --force .worktree-x

# 多 PR 本地合并验证
git checkout -b test/combined origin/main
git merge --no-ff fork/<b1> && git merge --no-ff fork/<b2>

# 文件集重叠检查（零交零 = 任意顺序合并都无冲突风险）
git diff origin/main...fork/<branch> --name-only

# 真机冒烟最小流程
adb install -r <apk> && adb logcat -c && adb shell am start -n <pkg>/.MainActivity
adb shell pidof <pkg>          # 存活
adb logcat -d | grep -c "FATAL EXCEPTION"   # 计数
```

---

## 三、未完项盘点（文档说要做但没做的）

| # | 未完项 | 出处 | 现状（10-17 实测） | 阻塞条件 |
|---|---|---|---|---|
| U1 | `ocr-review/verdict-pr1033.md` | 主文档 §7 索引 | ❌ **文件不存在**（`pr1033-glm53flash.json` 在，但无 verdict 落盘） | 需重跑或确认当初未生成 |
| U2 | 测试包冒烟 `testbuild-all-prs-20261010a @9777acd7` | §3⑤ | ❌ 未做（装机时设备掉线） | **无设备** |
| U3 | UI 级场景验证 4 项 | §3④ | ❌ 未做 | **无设备** |
| U4 | `#871` 星标页 loading 崩溃排查 | §3⑥ | open，2 评论，最后活动 **09-28**（停约 3 周） | 待核 |
| U5 | `#1034` 驳回项「等 URL+digest 不同⇒替换」 | §3⑥ | 未做 | 需另案设计 |
| U6 | #1040 剩余工作：A 的 UI 提示部分 + D 产品决策（预发布是否展示） | §3① | 未做 | **已按用户指示冻结** |
| U7 | #1040 的 B 方案（fallback 判据） | §3① | 10-12 复核判低价值（场景不可达），建议正式搁置 | 待正式关闭 |
| U8 | 下一轮测试包刷新时换提交 | §3⑤ | 组合分支里 #1011 仍是压缩前提交，应换 `0a73c671`（树同，APK 字节不变）；#1024 用 `da931af1` | 待下次刷新 |
| U9 | 槽位闸门 PR 放行 | §3② | 本地就绪 `055f4c80`，**确认未推** | 待用户拍板 |
| U10 | 本地 pr2/pr3 工作树对齐 fork | 本轮新发现 | 内容 tree 相同，仅提交 sha 落后 1 | 纯卫生，无阻塞 |
| U11 | #1041 评审意见 | §3① | 草稿就绪（`pr1041-review-draft.md`），**按指示不发出** | **已冻结** |

### 设备依赖说明

U2/U3 完全依赖真机（平板 SM-X730 `<device-serial-redacted>` 或手机 23116PN5BC `shennong`）。当前 `adb devices` 为空。
⚠️ 手机装机前**必须先备份 DB**（文档 §5 明文要求）。

---

## 四、与主文档的差异汇总（接手者须知）

1. **上游 slug**：主文档写 `komi-store/komi-store`，实际 `kurikomi-labs/komi-store`。
2. **技能位置**：主文档 §5 写在 WorkBuddy，实际在 `~/.dsh/skills`（`.agents/skills` 不存在）。
3. **open PR 集合**：主文档列 22+4，实际 26 且含主文档未提的 **#1036**（cellrishi，`KomiSurface` 长按）。
4. **#1041 head**：主文档未记精确 sha，实际 `b0af7da0`；且**头分支在作者 fork**，不在我方 fork。
5. **U1**：§7 索引里的 `verdict-pr1033.md` 实际缺失。
6. **依赖 git 历史的「结论」而非「事实」之处**：主文档 §2.1 的栈结构图与实测 head 全部一致（已逐条核对），可信。
