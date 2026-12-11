# Resource Catalog Schema v1

状态：字段与命名规范草案，冻结前不开始实现。
适用范围：内置资源、第三方仓库、JS 自定义源的资源声明。
不在本文件内：并发数值、冷却时长、缓存容量数值；这些属于 network/cache profile。

## 1. 文件结构

资源目录由一个 JSON 文件承载，按 section 分段：

```json
{
  "schemaVersion": 1,
  "templates": {},
  "sections": {
    "apps": [],
    "details": [],
    "images": [],
    "downloads": []
  }
}
```

规则：

- `schemaVersion` 是整数，v1 固定为 1。
- `templates` 定义合法资源模板。
- `sections` 是文档与管理分组，不是资源身份的一部分。
- 资源 id 全局唯一，移动 section 不改变 id。
- 每个 section 使用数组，数组顺序可用于生成文档，不用于运行逻辑。
- 标准 JSON 不支持注释；说明写入 `description`。

## 2. 命名规则

- JSON 属性名统一 lowerCamelCase。
- 枚举值统一 lowerCamelCase。
- 资源 id 使用点分隔的 lowerCamelCase 段，例如 `images.avatar`。
- section 名使用复数 lowerCamelCase，例如 `apps`、`details`、`images`、`downloads`。
- profile id 使用命名空间前缀：
  - `network.githubApi`
  - `network.assetCdn`
  - `cache.imageAvatar`
- 时间字段一律以 `Ms` 结尾。
- 字节字段一律以 `Bytes` 结尾。
- 数量字段可用 `Count` 结尾。
- 布尔字段使用正向命名，例如 `prefetchable`，不用 `noPrefetch`。
- 不把 host、URL、packageName、releaseId 等实例值写进资源 id。
- 不使用缩写猜测名：`githubApi`，不用 `ghApi`；`assetCdn`，不用 `acdn`。
- id 一旦发布不可重命名；废弃使用 `deprecated` + `replacedBy`。
- `description` 是面向开发者的技术说明，不作为 UI 文案。

## 3. Resource 字段

每个资源条目必须包含：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---:|---|
| `id` | string | 是 | 全局唯一、稳定资源 id |
| `description` | string | 是 | 一行技术说明，不可为空 |
| `template` | string | 是 | `browsing.text` / `browsing.image` / `bulk.transfer` |
| `networkProfile` | string or null | 是 | 网络资源必须引用 `network.*`；纯本地工作必须为 null |
| `cacheProfile` | string or null | 是 | 引用 `cache.*`；无缓存时为 null |
| `freshness` | object | 是 | 内容新鲜度策略 |
| `cancellation` | string | 是 | `cancelWhenUnobserved` / `continueWhenUnobserved` |
| `defaultDemand` | string or null | 是 | `critical` / `visible` / `prefetch` / `background` / null |
| `prefetchable` | boolean | 是 | 是否允许预取 |
| `owner` | string | 是 | `scene` / `operation` / `process` / `workManager` |
| `executor` | object | 是 | 执行器引用 |
| `storageClass` | string | 是 | `none` / `persistentDownload` |
| `deprecated` | boolean | 否 | 默认 false |
| `replacedBy` | string or null | 否 | 仅废弃资源使用 |

### 3.1 freshness

```json
{
  "mode": "validated",
  "validators": ["etag", "lastModified", "sourceRevision"],
  "softStaleAfterMs": 3600000,
  "hardStaleAfterMs": 604800000
}
```

`mode` 取值：

- `none`：不缓存，`cacheProfile` 必须为 null。
- `immutable`：由 digest、commit SHA 或内容 hash 定位，未变化可长期复用。
- `validated`：优先用 validator 条件验证；`validators` 必须非空。
- `timeBounded`：没有 validator 时的时间兜底，必须提供 soft/hard。

字段规则：

- `softStaleAfterMs`：超过后显示缓存并后台验证。
- `hardStaleAfterMs`：超过后不得未经验证继续当作确认内容。
- `hardStaleAfterMs` 必须大于等于 `softStaleAfterMs`。
- `mode=none` 时不得出现 stale 字段。
- `mode=validated` 时 `cacheProfile` 必须非 null。
- `mode=immutable` 不因时间自动重新下载，但仍受缓存容量淘汰。

### 3.2 cancellation

- `cancelWhenUnobserved`：页面不再引用且无其他 waiter 时可停止。
- `continueWhenUnobserved`：页面退出后继续，必须由显式操作取消。

BulkTransfer 不得使用 `cancelWhenUnobserved`。

### 3.3 defaultDemand 与声明强度

`defaultDemand` 只是声明期的场景输入，不是固定优先级，也不能直接机械映射成运行时的三档准入：

- `critical`：缺失可能导致页面内容错误或主操作不可用；只有当前确实阻挡该结果时才可计算为 `ForegroundNeeded`。
- `visible`：当前视口内容；缺它导致当前可见内容缺失时可急需，已有可用内容只做刷新时通常按 `NormalProgress`。
- `prefetch`：相邻视口或高概率下一步，通常为 `SpareCapacityOnly`，需求失效即撤销。
- `background`：不可见但仍有业务价值；已承诺、有 owner 的工作可为 `NormalProgress`，纯推测工作才为 `SpareCapacityOnly`。
- `null`：不是 scene 内容，由具名操作自己的承诺决定。`defaultDemand=null` 只允许 `owner=operation|workManager`。

资源条目声明稳定身份与默认策略，不声明某个页面此刻是否需要它；预算由执行时选择的 profile 管，不因 scene 切换而改变资源身份。同一个 `WorkKey` 可被多个场景登记。焦点不参与调度，自动/手动来源本身也不决定下载优先级。

声明按强度分三类：

| 强度 | 实际含义 | 例子 |
|---|---|---|
| 硬约束 | 任何场景都不可违反 | digest、persistentDownload、quotaGroup、executor 白名单、总硬上限 |
| 满足条件后的调度承诺 | 前置条件满足时必须提供可验证行为 | ForegroundNeeded 优先准入、NormalProgress 有名额即推进、保留位借用按预算归还 |
| 默认偏好 | 可被更新的用户意图和运行时事实调整，但偏离要可诊断 | 镜像顺序、JS 并发偏好、预取积极程度、默认测速有效期 |

此表同样指导本地 DB 读取、图标读取和解析的需求判定；本地工作必须显式 `networkProfile=null`，网络工作必须提供有效网络 profile，不能让调度器猜。

### 3.4 owner

- `scene`：页面生命周期拥有加载需求。
- `operation`：具名操作拥有，页面只等待。
- `process`：应用进程级资源。
- `workManager`：后台恢复由 WorkManager 驱动。

### 3.5 executor

```json
{ "kind": "namedOperation", "id": "repo.summary" }
```

`kind` 取值：

- `namedOperation`
- `library`
- `platform`

`id` 必须在启动时存在、支持该 template，并且不会执行未注册代码。

### 3.6 storageClass

- `none`：不写用户持久目录。
- `persistentDownload`：APK、压缩包、安装包等用户数据。

`persistentDownload` 不参与图片缓存淘汰。

### 3.7 cacheProfile 的 retention

`cacheProfile` 除了缓存种类和容量，还声明保留期策略：

```json
{
  "retention": {
    "mode": "slidingIdle",
    "idleTtlMs": 604800000
  }
}
```

- `slidingIdle`：实际读/写命中时刷新 `lastAccessedAt`，保留期从最后一次访问重新计算；页面退出不刷新。
- `mode=none`：不保留，仅服务当前读取或会话。
- 如以后需要硬上限，可增加不随访问延长的 `maxLifetimeMs`；它与 `idleTtlMs` 分开，不能用同一个 TTL。
- `idleTtlMs` 必须大于 0；缓存条目缺失、损坏或超容量时，不能靠延长 TTL 冒充命中。
- retention 只决定存储保留时间。内容是否新鲜继续由 `freshness` 的 `lastValidatedAt` 和 soft/hard stale 决定；访问续期不得重置 freshness。
- 页面/SceneSession 的注销由 `cancellation` 和 `owner` 约束；缓存保留由本文的 `retention` 约束，两者不能互相代替。

### 3.8 镜像 profile 与运行时代次

网络 profile 必须能表达实际 host、credential/quotaGroup、共享关系、并发、请求窗口、实测延迟及适用的健康判据、连接/首字节/停滞超时、测量有效期及允许候选集合。每个镜像单独测量并声明，调度器不按名称猜配额或延迟；具体字段和阈值待模块实测。

- 配额和健康共同决定候选资格；测速超过有效期后必须重测。VPN、代理或网络路径变化递增不含隐私的 `networkGeneration`，旧测量失效，新准入重新评估，不强停仍正常推进的在途工作。
- `single` 仅使用用户指定镜像，`smart` 只在用户和宿主允许的集合内选择。JS 或 source 的默认偏好不得把其他镜像静默变成默认调用通道。
- 配置变更只影响新 attempt：降低并发自然排水，提高并发补充合格候选；修改镜像通道、credential 或 quotaGroup 不中途改写旧 attempt。
- 大文件与小请求的最低保障之和不得超过真实共享硬上限；空闲借用必须能在当前用户等待预算内归还。具体数值由 profile 实测，不在 schema 示例中虚构。

## 4. Template 定义

```json
{
  "browsing.text": {
    "traffic": "browsingText",
    "allowedCancellation": ["cancelWhenUnobserved", "continueWhenUnobserved"],
    "allowedPrefetch": false,
    "allowedOwners": ["scene", "operation", "workManager"],
    "allowedCacheKinds": ["metadata"],
    "allowedStorageClasses": ["none"]
  },
  "browsing.image": {
    "traffic": "browsingImage",
    "allowedCancellation": ["cancelWhenUnobserved"],
    "allowedPrefetch": true,
    "allowedOwners": ["scene", "operation"],
    "allowedCacheKinds": ["image"],
    "allowedStorageClasses": ["none"]
  },
  "bulk.transfer": {
    "traffic": "bulkTransfer",
    "allowedCancellation": ["continueWhenUnobserved"],
    "allowedPrefetch": false,
    "allowedOwners": ["operation", "workManager"],
    "allowedCacheKinds": [],
    "allowedStorageClasses": ["persistentDownload"]
  }
}
```

template 是资源的语义约束，不是用户可调策略。

## 5. 完整示例

```json
{
  "schemaVersion": 1,
  "templates": {
    "browsing.text": {
      "traffic": "browsingText",
      "allowedCancellation": ["cancelWhenUnobserved", "continueWhenUnobserved"],
      "allowedPrefetch": false,
      "allowedOwners": ["scene", "operation", "workManager"],
      "allowedCacheKinds": ["metadata"],
      "allowedStorageClasses": ["none"]
    },
    "browsing.image": {
      "traffic": "browsingImage",
      "allowedCancellation": ["cancelWhenUnobserved"],
      "allowedPrefetch": true,
      "allowedOwners": ["scene", "operation"],
      "allowedCacheKinds": ["image"],
      "allowedStorageClasses": ["none"]
    },
    "bulk.transfer": {
      "traffic": "bulkTransfer",
      "allowedCancellation": ["continueWhenUnobserved"],
      "allowedPrefetch": false,
      "allowedOwners": ["operation", "workManager"],
      "allowedCacheKinds": [],
      "allowedStorageClasses": ["persistentDownload"]
    }
  },
  "sections": {
    "apps": [
      {
        "id": "apps.repoSummary",
        "description": "Repository summary and latest release metadata",
        "template": "browsing.text",
        "networkProfile": "network.githubApi",
        "cacheProfile": "cache.metadataEtag",
        "freshness": {
          "mode": "validated",
          "validators": ["etag", "lastModified", "sourceRevision"],
          "softStaleAfterMs": 300000,
          "hardStaleAfterMs": 86400000
        },
        "cancellation": "cancelWhenUnobserved",
        "defaultDemand": "critical",
        "prefetchable": false,
        "owner": "scene",
        "executor": { "kind": "namedOperation", "id": "repo.summary" },
        "storageClass": "none"
      }
    ],
    "details": [
      {
        "id": "details.readme",
        "description": "Repository readme for the selected revision",
        "template": "browsing.text",
        "networkProfile": "network.readme",
        "cacheProfile": "cache.metadataEtag",
        "freshness": {
          "mode": "validated",
          "validators": ["etag", "lastModified", "sourceRevision"],
          "softStaleAfterMs": 300000,
          "hardStaleAfterMs": 604800000
        },
        "cancellation": "cancelWhenUnobserved",
        "defaultDemand": "visible",
        "prefetchable": false,
        "owner": "scene",
        "executor": { "kind": "namedOperation", "id": "details.readme" },
        "storageClass": "none"
      }
    ],
    "images": [
      {
        "id": "images.avatar",
        "description": "User or repository owner avatar at display size",
        "template": "browsing.image",
        "networkProfile": "network.avatarCdn",
        "cacheProfile": "cache.imageAvatar",
        "freshness": {
          "mode": "validated",
          "validators": ["etag", "lastModified"],
          "softStaleAfterMs": 86400000,
          "hardStaleAfterMs": 604800000
        },
        "cancellation": "cancelWhenUnobserved",
        "defaultDemand": "visible",
        "prefetchable": true,
        "owner": "scene",
        "executor": { "kind": "library", "id": "coil" },
        "storageClass": "none"
      }
    ],
    "downloads": [
      {
        "id": "downloads.releaseAsset",
        "description": "APK or archive downloaded for installation",
        "template": "bulk.transfer",
        "networkProfile": "network.assetCdn",
        "cacheProfile": null,
        "freshness": {
          "mode": "immutable",
          "validators": ["digest"]
        },
        "cancellation": "continueWhenUnobserved",
        "defaultDemand": null,
        "prefetchable": false,
        "owner": "operation",
        "executor": { "kind": "namedOperation", "id": "download.enqueue" },
        "storageClass": "persistentDownload"
      }
    ]
  }
}
```

## 6. 校验不变量

启动或构建时必须验证：

1. `schemaVersion == 1`。
2. 资源 id 全局唯一且符合命名规则。
3. 每个 section 只包含对象。
4. `description` 非空。
5. `template` 已定义。
6. `owner` 在 template 允许集合内。
7. `cancellation` 在 template 允许集合内。
8. `prefetchable` 不超过 template 允许值。
9. `cacheProfile` 对应的 cache kind 在 template 允许集合内。
10. `storageClass` 在 template 允许集合内。
11. `defaultDemand` 为 null 时 owner 必须是 operation 或 workManager。
12. 网络资源必须提供有效 `networkProfile`；纯本地工作必须显式 `networkProfile=null`，不得用占位 profile 冒充网络身份。
13. `bulk.transfer` 必须 `prefetchable=false`、`defaultDemand=null`、`cacheProfile=null`、`storageClass=persistentDownload`。
14. `browsing.*` 必须 `storageClass=none`。
15. `freshness.mode=none` 时 `cacheProfile=null`。
16. `freshness.mode=validated` 时 `validators` 非空且 `cacheProfile!=null`。
17. `hardStaleAfterMs >= softStaleAfterMs`。
18. executor 已注册且支持 template。
19. 废弃资源必须有有效 `replacedBy`。
20. `cacheProfile` 的 retention mode 必须已定义；`slidingIdle` 的 `idleTtlMs > 0`。
21. retention 字段不得覆盖或替代 `freshness` 的 soft/hard stale。

失败处理：

- 内置 catalog 失败：构建或启动失败，不能带病发布。
- 外部 JS source catalog 失败：只禁用该 source，并给出诊断。
- profile 文件失败：回退上一份有效 profile 或推荐值，并显示诊断。

## 7. JS source 的声明边界

JS source 不写全局 catalog，只声明自己的资源实例，引用宿主模板与 profile：

```json
{
  "id": "my-js-source",
  "resources": [
    {
      "id": "my-js-source.cover",
      "description": "Cover image declared by the example source",
      "template": "browsing.image",
      "networkProfile": "network.custom",
      "cacheProfile": "cache.imageCustom",
      "freshness": {
        "mode": "validated",
        "validators": ["etag", "lastModified"]
      },
      "cancellation": "cancelWhenUnobserved",
      "defaultDemand": "visible",
      "prefetchable": true,
      "owner": "scene",
      "executor": { "kind": "library", "id": "coil" },
      "storageClass": "none"
    }
  ]
}
```

JS 可以在宿主允许的安全范围内声明 custom profile 偏好，包括镜像、并发、超时、预取积极程度和默认测速策略。默认值应保守并留余量；文档必须写清最低允许值、建议值以及调高/调低分别可能造成的等待、429、卡顿或资源浪费。宿主只保留 credential、quotaGroup、共享关系、硬上限、digest、文件和安装等安全底线，不把全部调度策略收归宿主。

JS 不能：

- 修改 template 的 traffic 语义；
- 把 bulk 声明成 browsing；
- 让 persistentDownload 进入图片缓存；
- 读取其他 source 的 credential 或伪造独立 quotaGroup；
- 注入任意 executor 或第二个调度器；
- 把其他镜像静默设成默认调用通道，或覆盖用户明确动作。

超限和涉及安全的未知字段必须明确拒绝，不能静默放宽；只禁用非法 source，不影响其他 source。偏好与硬约束冲突时以硬约束为准，合法的次优选择不应被宿主擅自改成自己的“最优策略”。

## 8. 版本演进规则

- 新增可选字段：提升 minor schema 版本或保持 v1 兼容，必须写迁移说明。
- 修改字段含义：提升 schemaVersion，拒绝旧解析。
- 重命名字段：不直接改名，增加新字段并保留旧字段解析一个周期。
- 删除资源 id：先 `deprecated=true` + `replacedBy`，至少保留一个发布周期。
- section 移动不影响 id。
- 缓存 key 和 profile id 必须随 schema 版本显式处理，不能静默变化。

## 9. 生成文档

从 catalog 生成 Markdown 表，至少包含：

```text
section
id
description
traffic
defaultDemand
cacheProfile
freshness.mode
cancellation
prefetchable
owner
executor
storageClass
```

CI 检查：

```text
catalog.json 改动后生成的文档未更新 -> 失败
catalog id 与生成 Kotlin 常量不一致 -> 失败
scene demand 引用未注册 id -> 失败
```
