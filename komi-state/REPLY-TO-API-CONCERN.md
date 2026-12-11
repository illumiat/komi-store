# 回复：关于"升级后应用是否还行"的顾虑

---

## English（发给对方）

Thanks — that is exactly the right thing to worry about, and I should be upfront that we
have not fully answered it yet. Here is where we actually stand.

**What we have verified:**

- Kotlin 2.4.21 on our current AGP 8.13.2 builds the whole app (`assembleDebug`
  succeeds). It took one source fix: a `_root_ide_package_` IDE placeholder had leaked
  into `createDataStore.kt`, which Kotlin 2.4 no longer accepts.
- Compose 1.13.0-alpha02 compiles our sources with **zero code changes**. Packaging stops
  at the AAR metadata check, which asks for `compileSdk 37` and AGP 9.1.
- We went through the changelogs for the whole dependency set and noted the actual API
  movement, not just version numbers: coroutines 1.11 deprecates `CoroutineDispatcher` as
  a context key; Koin 4.2.0 rewrote its resolver and needed 4.2.1/4.2.2 to fix the
  fallout; Coil's public surface only gained (`BitmapFetcher`, `SkiaImageDecoder`), with
  one internal class renamed.

**What we have not done:** we have not yet installed a build with the upgraded
dependency set and exercised the app on a device. So "it still works" is a claim we owe
you with evidence, not with reasoning. That is the gap, and I would rather name it than
paper over it.

**On the ordering, which I think is the more important point:**

In this case the SDK level is not a parallel choice next to the dependency bumps — it is a
prerequisite for them, and the dependency graph shows it directly:

| Dependency | What it requires |
|---|---|
| `androidx.core:core-ktx` 1.19.1 | `minCompileSdk=37`, `minAndroidGradlePluginVersion=9.1.0` |
| Compose foundation 1.12.0 / 1.12.1 / 1.13 | `minCompileSdk=37`, `minAndroidGradlePluginVersion=9.1.0` |

Those are AAR metadata checks, so they are enforced at build time, not advisory. On
`compileSdk 36`, `core-ktx` simply cannot go past **1.18.0**.

That means the upgrade naturally has an order:

1. `compileSdk 37` + AGP 9.1 (and Gradle 9.3.1, which AGP 9.1 requires)
2. then the dependency set moves together on top of it

Trying to do the dependencies first would mean deliberately pinning some of them below
their current release, and then unpinning them again in the next change — the same
analysis done twice, with a half-upgraded graph in between.

**So my suggestion:** treat this as one change with one verification pass, and settle the
"does it still work" question by actually running it, rather than by trying to predict
API breakage from release notes. Concretely:

- build both debug and release (release matters: AGP 8.13.2's R8 currently cannot parse
  Kotlin 2.4 metadata, and we have not yet confirmed what that does to a minified build)
- install on a device and exercise the paths that have bitten us before — image loading,
  feed paging, downloads, tab switching
- run the existing test suite
- compare our work-count numbers before and after (recompositions per frame, text layout
  count per frame, recompositions per tab switch), so a regression shows up as a number
  rather than as a later bug report

**The one thing that still needs your call** is the app module: AGP 9 supports Kotlin
Multiplatform for library modules only, and `composeApp` is KMP plus
`com.android.application`. Everything else is ready to go once that is decided.

If it would help, I am happy to prepare the change with the dependency bumps and run the
verification above first, so you can review it against real numbers and a working build
rather than against my assessment of the changelogs.

---

## 中文对照（供你确认语气）

谢谢 —— 这正是该担心的事，我得先坦白：**这个问题我们还没有完全回答。**

**已经验证的：**

- Kotlin 2.4.21 在当前 AGP 8.13.2 上能把整个应用编出来（`assembleDebug` 成功）。只花了一处源码修复：`createDataStore.kt` 里漏进了一个 `_root_ide_package_` 的 IDE 占位符，Kotlin 2.4 不再接受它。
- Compose 1.13.0-alpha02 编译我们的源码**零代码改动**。打包停在 AAR 元数据检查，它要求 `compileSdk 37` 和 AGP 9.1。
- 我们把整套依赖的 changelog 都过了一遍，记的是实际的 API 变动而不是版本号：coroutines 1.11 弃用了用 `CoroutineDispatcher` 作 context key；Koin 4.2.0 重写了 resolver，需要 4.2.1/4.2.2 来修后果；Coil 的公开面只有新增（`BitmapFetcher`、`SkiaImageDecoder`），另有一个内部类改名。

**还没做的：** 我们还没有装上带升级依赖的构建、在真机上跑过。所以"它还能正常工作"这句话，我们欠你的是**证据**而不是推理。这是缺口，我宁愿点出来也不粉饰。

**关于顺序，我觉得这才是更重要的点：**

在这个场景里，SDK 版本不是与依赖升级并列的一个选项，而是它们的**前置条件**，依赖图直接说明了这点：

| 依赖 | 它的要求 |
|---|---|
| `androidx.core:core-ktx` 1.19.1 | `minCompileSdk=37`、`minAndroidGradlePluginVersion=9.1.0` |
| Compose foundation 1.12.0 / 1.12.1 / 1.13 | `minCompileSdk=37`、`minAndroidGradlePluginVersion=9.1.0` |

这些是 AAR 元数据检查，构建期强制，不是建议。在 `compileSdk 36` 上，`core-ktx` **最高只能到 1.18.0**。

所以升级天然有先后：

1. 先 `compileSdk 37` + AGP 9.1（以及 AGP 9.1 要求的 Gradle 9.3.1）
2. 依赖再在这之上一起动

如果硬要先升依赖，等于**故意把一部分依赖压在低于当前版本的位置**，下一次改动再解开 —— 同一套分析做两遍，中间还留着一个半升级的依赖图。

**所以我的建议是：** 当作一次改动、一次验证，用**实际跑起来**来回答"还能不能用"，而不是靠读 release notes 去预测 API 破坏。具体来说：

- debug 和 release 都要编（release 很重要：AGP 8.13.2 的 R8 目前解析不了 Kotlin 2.4 元数据，我们还没确认它对压缩构建的实际影响）
- 装机跑一遍之前踩过的路径 —— 图片加载、feed 分页、下载、tab 切换
- 跑现有测试套件
- 对比改动前后的工作量计数（每帧重组次数、每帧文本布局次数、每次 tab 切换的重组次数），让回归以数字暴露，而不是等以后的报障

**唯一还需要你拍板的**是应用模块：AGP 9 对 KMP 的支持只覆盖库模块，而 `composeApp` 是 KMP 加 `com.android.application`。这一点定了，其余都就绪。

如果这样更顺，我可以先把依赖升级做出来、把上面那套验证跑完，再交给你 —— 这样你对着的是一个能跑的构建和真实的数字，而不是我对 changelog 的判断。
