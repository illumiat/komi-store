# iOS 27 人格规范（第三种人格）

> 状态：草案，待评审。代码实现等 #1113 / #1117 / #1119 合入后再开始。
> 前置事实：人格 token 文件（`Personality.kt` / `MangaPersonality.kt` / `ClassicPersonality.kt`）正被 5 个开放 PR 改动，其中 #1117 就是动效 token。

## 定位

第三套 `AppPersonality`，与 MANGA、CLASSIC 平行，参照 iOS 27 / iPadOS 27 的**动效语言**与**磨砂材质**。

**明确不做**：真实背景采样（液态玻璃），以及字体替换。Compose 没有采样身后内容的公开 API，近似实现需要每帧离屏渲染；字体沿用现有字体栈。

**改为**：磨砂（frosted）= 半透明表面 + 噪点纹理 + 高光边，全部在绘制期完成，可缓存。

## 一、Token

### 颜色

| token | 用途 | 取值方向 |
|---|---|---|
| `surface` | 内容区底色 | 不透明，浅色接近 `#F2F2F7` / 深色接近 `#1C1C1E` |
| `surfaceFrosted` | chrome（顶栏/底栏/弹层）| 同底色 + alpha 0.72 |
| `surfaceElevated` | 卡片/分组容器 | 不透明，比 surface 高一级明度 |
| `separator` | 分隔线 | alpha 0.18 |
| `label` / `secondaryLabel` | 文字层级 | 两档即可，不做三档 |
| `tint` | 强调色 | 沿用现有 accent 体系 |

### 形状

| token | 值 |
|---|---|
| `cardCorner` | 16.dp（连续曲率近似）|
| `groupCorner` | 12.dp |
| `chipCorner` | 全圆角（height/2）|
| `barCorner` | 25.dp（胶囊）|

**连续曲率（squircle）**：Compose 无原生支持，用 `RoundedCornerShape` 近似；若后期需要真曲率，需自绘 `Path`（成本可控，属静态几何）。

### 动效（核心差异所在）

| token | 用途 | 建议参数 |
|---|---|---|
| `pressSpring` | 按压回弹 | `spring(dampingRatio = 0.62, stiffness = 900)` |
| `releaseSpring` | 松手回位 | `spring(dampingRatio = 0.78, stiffness = 620)` |
| `pageSpring` | 页面转场 | `spring(dampingRatio = 0.86, stiffness = 420)` |
| `sheetSpring` | 弹层进出 | `spring(dampingRatio = 0.82, stiffness = 520)` |
| `indicatorSpring` | 底栏指示器滑动 | `spring(dampingRatio = 0.74, stiffness = 780)` |

**统一规则**：所有动画值必须在 `graphicsLayer{}` / `layout{}` / `drawWithContent{}` 里读取，避免逐帧重组（参照 AppMarket 的 `AnimatedRectModifier` 写法）。

## 二、磨砂实现

```
Modifier
  .background(surfaceFrosted)          // 半透明底
  .screentoneFill(noiseBrush)          // 噪点纹理，brush 用 drawWithCache 缓存
  .border(1.dp, white.copy(alpha=0.06)) // 顶部高光边
```

| 部分 | 成本 |
|---|---|
| 半透明底 | 1 个 drawRect |
| 噪点 | 1 个 drawRect（brush 缓存，与现有 screentone 同机制）|
| 高光边 | 1 个 drawRect |

**每帧 3 个指令，无离屏、无模糊。** 与 Manga screentone 完全同构，机制已验证。

## 三、动效清单（本次的主体）

| # | 动效 | 实现 | 成本 |
|---|---|---|---|
| 1 | **按压弹簧缩放**（按钮/卡片/行）| `graphicsLayer{ scaleX/scaleY }` 读 `Animatable.value` | 无重组 |
| 2 | **底栏切换指示器滑动** | 指示器位置由 `Animatable` 驱动，`layout{}` 内读取 | 无重组 |
| 3 | **底栏图标弹跳** | 选中项 `scale` 弹簧 | 无重组 |
| 4 | **页面转场（横向滑入 + 淡入）** | `AnimatedContent` 改为 transform-only 层动画 | 需注意与原转场互斥 |
| 5 | **弹层弹簧进场（带阻尼回弹）** | `KomiSheet` 的 offset 用 spring | 低 |
| 6 | **列表项出现（缩放+透明度）** | 仅新项，滚动中禁用 | 低 |
| 7 | **大标题折叠** | scroll 驱动，`graphicsLayer` 内读 offset | 需相位跳过 |
| 8 | **分段控件滑块弹簧** | 同 2 | 无重组 |

**共同约束**：滚动期间只允许 1/2/3 类（chrome 动画），列表项动画（6）只在静止时触发，避免与瀑布流每帧重录叠加。

## 四、组件映射（56 个 Komi* 里需要分支的）

| 组件 | iOS 分支差异 |
|---|---|
| `KomiSurface` | 磨砂/不透明两态，圆角，无投影（用 1px 边代替）|
| `KomiBottomBar` | **悬浮胶囊 + 磨砂 + 指示器滑动** |
| `KomiTopBar` | 磨砂背景 + 大标题折叠 |
| `KomiButton` / `KomiIconButton` | 弹簧按压，胶囊形 |
| `KomiSegmented` | 胶囊滑块 + 弹簧 |
| `KomiSheet` | 磨砂 + 弹簧进场 + 分档 |
| `KomiDialog` | 磨砂 + 缩放进场 |
| `KomiChip` | 胶囊，无边框 |
| `KomiSwitch` / `KomiCheckbox` / `KomiRadioButton` | 形变按压 |
| `KomiTextField` / `KomiList` / `KomiDivider` | 分组内缩列表形态 |
| 其余（Badge/Toast/Progress/Headline/Text 等）| 复用 Classic，只换 token |

**⇒ 真正需要写 iOS 实现的大约 12 个，其余共享 token。**

## 五、性能预算

| 项 | 上限 |
|---|---|
| chrome 磨砂 | 每帧 ≤ 3 个绘制指令，无离屏 |
| 按压动画 | 不触发重组（相位跳过）|
| 列表项动画 | 滚动中禁用 |
| 大标题折叠 | 相位跳过，禁止 `derivedStateOf` 逐帧重组 |

## 六、执行顺序

```
1. 本文档评审定稿
2. 等 #1117（动效 token）与 #1119（M3 层级）合入
3. S1：AppPersonality.IOS + IosPersonality token（46 个分派点先全部回落 Classic）
4. S2：Surface / BottomBar / TopBar（chrome 三件套，验证磨砂与指示器动效）
5. S3：按钮族 + 分段 + Chip（按压弹簧）
6. S4：Sheet / Dialog（弹簧进场）
7. S5：设置项 + 14 语言
```

## 七、风险

| 风险 | 应对 |
|---|---|
| 46 个分派点都要加分支 | S1 先全部指向 Classic，逐个替换，保证每步可编译可运行 |
| 与 #1113–#1124 冲突 | 等它们合入；S1 只新增文件与枚举值 |
| 字体 | **不改**，沿用现有字体栈；只调整字号/字重既有 token |
| 动效过多反而更卡 | 只允许 chrome 动效常驻，列表动效仅静止触发 |

---

## 附：spike 实测结论（2026-10-20）

在平板上验证过的结论，可直接指导正式实现。

### 已跑通

| 项 | 结论 |
|---|---|
| 磨砂（半透明 + 噪点 + 高光边）| 可行，每帧 3 个指令，无离屏 |
| 悬浮胶囊底栏 | 需要**覆盖层 + 去掉内容区预留 padding**，否则内容永远到不了底栏下面 |
| 指示器弹簧滑动 | `Animatable` 在 `layout{}` 内读取，不重组 |
| 底栏图标弹跳 | `graphicsLayer{}` 内读，不重组 |
| 按压弹簧（按钮/图标按钮/Chip）| 复用已有 `inkPress` 的延迟读取，仅换曲线 |
| 开关 / 单选 / 复选 / 分段 | 弹簧替换 tween，均已跑通 |
| 对话框缩放进场 | `Animatable(0.9 → 1)` + `bouncy`，贴在容器 modifier 上 |
| 列表项出现/移动 | `animateItem(fadeIn/placement/fadeOut = 弹簧)` |
| 导航转场 | `tween` 换 `SpringSpec<IntOffset>` |
| 大标题折叠 | 顶栏新增 `collapseFraction: () -> Float`，在 `graphicsLayer` 内读，**已接 FeedRoot 的滚动** |

### 关键教训

| 教训 | 说明 |
|---|---|
| **不透明度必须 ≥ 0.9** | 没有背景模糊时，0.68 会让背后文字穿透到胶囊上，两条信息叠字 |
| 磨砂感在没有模糊时只能靠噪点和高光边 | 单靠透明度只会"变淡"，不会"变磨砂" |
| 底栏悬浮是布局问题，不是样式问题 | `Scaffold.bottomBar` 槽位 + `padding(bottom = barHeight)` 双重预留，必须都去掉 |
| 大标题折叠必须走 `graphicsLayer` | 用 `derivedStateOf` 驱动字号会逐帧重组 |

### 未覆盖

| 项 | 原因 |
|---|---|
| 背景模糊（液态玻璃）| Compose 无采样 API |
| SF 字体 | 不可分发 |
| 真曲率（squircle）| 需自绘 Path，本轮未做 |

## 附：底栏缩小态的状态机（实机调通）

| 当前 | 手势/动作 | 阈值 | 结果 |
|---|---|---|---|
| 展开 | 上滑（内容下行）| 同向累计 48px | 缩成小胶囊 | 
| 缩小 | 下滑（内容上行）| 同向累计 24px | 展开 |
| 缩小 | 点击小胶囊 | 无 | 展开，并抑制收起直到下次真实触摸 |

三条必须遵守的规则（都是实机踩出来的）：

1. **方向一变就清零**：否则反向滑动要先抵消上一段距离，表现为"滑很短没反应"。
2. **缩小态只从 0 计上滑量**：否则惯性余量会让展开变得迟钝。
3. **缩小态的透明可点层只在缩小态挂 `clickable`**：`fillMaxSize` 的透明层会吞掉展开态所有 tab 点击。

实测：长上滑→缩小；长下滑→展开；随后短上滑→立即缩小。
