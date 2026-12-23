# Android 新版视频插件对接指南

> 本文补充仓库现有 [idj1 插件规范](./SPEC_ZH.md)，聚焦 Android 当前实现的通用双轨 DASH、详情相关推荐及 Bilibili UGC 云端进度。字段与边界以本文列出的 Kotlin/JS 实现和本地测试为准；不要把 Bilibili 专用上报策略泛化成任意插件权限。

## 1. 插件结构与能力声明

视频、短剧插件仍使用 idj1 单入口脚本结构：`manifest.json` 声明插件身份、权限与能力，`entry` 指向同目录的一个 JavaScript 文件。Android 的 `video` 插件必须声明并实现 `detail`、`play`；其他导出只在实现并声明后使用。能力名就是导出函数名。

### Manifest 字段要点

| 字段 | Android 当前要求或含义 |
|---|---|
| `schema` | 应提供 JSON 数值 `1`；当前 Android decoder 会先把 `Number` 转为 `Int` 再检查，插件应写成整数 `1`，不要依赖非整数转换。 |
| `id` | 必填，小写反向域名；安装后的身份键。 |
| `name` / `version` | 必填；`version` 使用 `x.y.z`。 |
| `author` | 必填对象，至少有非空 `name`；`contact` 可选。 |
| `type` | `video` 或 `shortdrama` 都要求 `detail`、`play`。 |
| `adult` | 必须提供；当前 Android decoder 对缺失字段拒绝 manifest，但非布尔值会回退为 `false`。插件应显式写布尔值。 |
| `minAppVersion` | 必填；App 版本低于该值时不能安装。 |
| `entry` | 必填，同目录 `.js` 文件名。 |
| `permissions.http` | 必填且至少一个合法 host/IP 或 `*.example.com` 规则；Android manifest 会校验声明，并用它校验 `cookieShare` 的 `from` / `to`。当前 Android `host.http` 请求入口不按此列表拦截目标 host/IP。 |
| `permissions.media` | 可选的媒体域名声明；未设置时 manifest 解析会沿用 `http` 域名。当前视频播放 URL 不按此字段或 host/IP 类别过滤。 |
| `permissions.login` | 仅需使用插件登录态或账号能力时设为 `true`。 |
| `permissions.cookieShare` | 可选；必须同时声明 `login: true`，`from` 和每个 `to` 都必须在 `permissions.http` 内，`names` 必须是 1–30 个具体 Cookie 名称，不能用通配符。宿主只在 HTTPS 请求中按规则转发；启用 `login` 的脚本可用 `host.cookie.get(url[, name])` 读取该 URL 可见的 Cookie 值（包括命中共享规则的 Cookie），但不能读取原始 `Cookie` 请求头。 |
| `capabilities` | 必填数组。video 示例至少含 `detail`、`play`；按实际导出补入 `home`、`category`、`search`、`danmaku`、账号函数等。 |
| `integrity` | 打包时由插件打包流程生成入口脚本 SHA-256；开发中的裸 manifest/fixture 可不带。 |

最小可安装 manifest 形状如下。将示例域名换成实际 API 与 CDN 域名，并确保 `main.js` 真正导出清单中声明的能力：

```json
{
  "schema": 1,
  "id": "com.example.dualtrack",
  "name": "示例视频源",
  "version": "1.0.0",
  "author": { "name": "示例作者" },
  "type": "video",
  "adult": false,
  "minAppVersion": "1.0",
  "entry": "main.js",
  "permissions": {
    "http": ["api.example.net"],
    "media": ["cdn.example.net"]
  },
  "capabilities": ["detail", "play"]
}
```

这只是字段模板，不是可直接访问的线上源。当前 Android `host.http` URL 校验要求 `http` / `https`、拒绝非空的 URL username/password 凭据，端口限 `80` / `443`；它不按 `permissions.http` 对请求目标做 host/IP 白名单匹配。`permissions.http` 仍是必填 manifest 声明，也用于 `cookieShare` 规则校验。播放器媒体地址有独立且更严格的 URL 校验，详见 §2。

## 2. 通用双轨 DASH 与回退

### 返回结构

`play({ line, episodeId, id })` 返回 `streams` 数组。每个 `format: "dash"` 项表示一个视频 representation 配一条音频 representation；不同清晰度通常各自返回一项。双轨信息必须放在 `dash.video` 与 `dash.audio` 中。有效结构化 DASH 项可以不带顶层 `url`；播放器实际地址来自两条轨道自己的 `url`。同一项的 `headers` 会用于视频和音频请求。

```js
return {
  streams: [
    {
      name: '1080P DASH',
      format: 'dash',
      headers: { Referer: 'https://www.example.net/' },
      dash: {
        duration: 180,
        minBufferTime: 1.5,
        video: {
          id: 101,
          url: 'https://cdn.example.net/video-1080.m4s?sig=temporary',
          backupUrls: ['https://backup.example.net/video-1080.m4s?sig=temporary'],
          mimeType: 'video/mp4',
          codecs: 'avc1.640028',
          bandwidth: 3500000,
          width: 1920,
          height: 1080,
          frameRate: '29.970',
          initializationRange: '0-799',
          indexRange: '800-1599'
        },
        audio: {
          id: 201,
          url: 'https://cdn.example.net/audio.m4s?sig=temporary',
          mimeType: 'audio/mp4',
          codecs: 'mp4a.40.2',
          bandwidth: 128000,
          initializationRange: '0-199',
          indexRange: '200-399'
        }
      }
    },
    {
      name: '720P MP4 fallback',
      format: 'mp4',
      url: 'https://cdn.example.net/fallback-720.mp4'
    },
    {
      name: 'HLS fallback',
      format: 'hls',
      url: 'https://cdn.example.net/fallback.m3u8'
    }
  ]
};
```

`backupUrls` 可省略，或给最多 20 个备用候选。每条视频/音频轨独立校验主地址与备用地址；无效主地址不妨碍合格的备用地址被采用。轨道地址可带签名 query，但不要把 query 输出到日志。

### 字段和校验

| 位置 | 当前有效要求 |
|---|---|
| `dash.duration` | 秒，有限数值，范围 `0.001`–`86400`（含边界）。 |
| `dash.minBufferTime` | 秒，有限数值，范围 `0.001`–`120`（含边界）。 |
| 两条轨的 `id` | 正整数。 |
| 两条轨的 `mimeType` / `codecs` | 视频：`video/mp4`，支持 `avc1.<6位十六进制>`、`avc3.<6位十六进制>`、`hev1.*`、`hvc1.*`、`av01.*`、`vp09.*`（后四种后缀为 1–80 个字母、数字或点）；音频：`audio/mp4`，支持 `mp4a.40.2`、`mp4a.40.5`、`mp4a.40.29`、`ac-3`、`ec-3`、`opus`。 |
| 两条轨的 `bandwidth` | 正整数，最大 `100000000`。 |
| 视频轨 | 另外必须有 `width`、`height` 正整数（各不超过 `16384`）和 `frameRate` 字符串。帧率可为 `29.970` 或 `30000/1001` 形式；解析数值须在 `0.1`–`240`。 |
| 两条轨的范围 | 必须有 `initializationRange` 与 `indexRange`，格式为无符号十进制闭区间 `起始-结束`，起始不大于结束，结束不大于 `1000000000000`；除 `0` 外不接受前导零。 |
| 两条轨的 URL | 必须是绝对 HTTPS URL，host 非空，不得含 URL userinfo 或 fragment；端口只能省略或为 `443`，长度不超过 2000 字符且不能含控制字符。 |

`format: "dash"` 却缺少非空 `dash` 对象，或缺少任一有效轨道/必需字段时，该 DASH 项会被丢弃；即使它有顶层 `url`，也不会被降格成普通单轨媒体。播放器根据校验后的静态 MPD 使用 `SegmentBase` 和两轨范围播放。

同一次 `play()` 中其余合格的 MP4/HLS 项仍会保留，供播放器选择或回退。无效 DASH 本身不应阻止有效 fallback；只有没有任何合格 stream 时，宿主才会报“插件未返回流地址”或“流地址被宿主校验拒绝”。建议按首选清晰度、再到较低清晰度 MP4/HLS 的顺序返回，因为宿主默认选第一个通过校验的 stream。

### 网络边界

DASH URL 与播放器重定向落点不按 hostname/IP 类别、DNS 公网/私网结果筛选；地址检查仍要求 HTTPS、无凭据、端口省略或 `443`，DASH 地址及重定向也拒绝 fragment。普通 MP4/HLS 走现有非 DASH 路径，仍要求 HTTPS、无 userinfo、端口省略或 `443`。不要重新加入 host/IP 类型拦截。

插件 `host.http` 请求仍执行 `http` / `https`、拒绝非空 username/password 凭据、端口限 `80` / `443` 的校验；Android 当前请求入口不将 `permissions.http` 当作 host/IP 拦截表。`cookieShare` 仍按 §1 显式来源/目标域名和 Cookie 名称规则校验，并且只在宿主 HTTPS 请求中转发；启用 `login` 的插件可用 `host.cookie.get` 读取对该 URL 可见的 Cookie 值。`permissions.media` 是可选 manifest 声明，不能把它误写成当前 DASH validator 的 host/IP 过滤器。

## 2A. 首页看板布局：多榜货架与单榜纵向

编辑式首页的布局由 `home()` 返回的 `categories` 决定，只使用既有字段 `id`、`name`、`isRank`、`group`、`isHome`，没有单独的布局字段：

- **同 `group` 多看板（组内看板数 ≥2）**：该组渲染为首页分区：顶部页签、首个看板前 5 条的大图、每个看板一行货架，货架标题带「查看更多」进入该看板的完整分页列表（纵向网格，滚到近尾自动加载下一页）。手机端货架为横向滚动，完整内容通过「查看更多」查看。
- **单看板组（组内看板数 =1）**：保留顶部页签与首 5 条大图，下方直接渲染纵向海报网格，滚动接近底部时自动加载下一页；下拉刷新重新加载第 1 页。大图已展示的 5 条不重复出现在网格中；`isRank` 看板在网格中显示序号。
- **无 `group` 且未触发编辑式看板**（只有推荐与分类、没有点名或排名聚合）：仍走经典式列表：分类 chips、仅首个分类有大图、纵向网格自动分页，行为不变。

配置方式：逻辑上属于同一首页分区的看板设为相同 `group`，每个独立分类用各自唯一的 `group`。例如：

```js
categories: [
  { id: "home_hot_movie", name: "热门电影", group: "首页" },
  { id: "home_hot_tv", name: "热门剧集", group: "首页" },
  { id: "movie", name: "电影", group: "电影" },
  { id: "tv", name: "剧集", group: "剧集" },
]
```

分页契约不变：分类数据通过既有 `category(id, page)` 取数，宿主按页递增请求并按条目 id（`seriesId`）去重；插件应正确返回 `hasMore`（到尾时为 `false`），返回空的新一页也会停止自动加载。单榜纵向网格与多榜「查看更多」页共用同一契约。

兼容性：此前单看板组在手机端渲染为一行横向货架，完整列表需点进「查看更多」；自本版起改为直接纵向加载（保留大图）。多看板组与经典式插件不变。电视端首页渲染不受本次改动影响（仍为货架加合集页）。

播放清晰度展示：非 DASH 流对象可带 `width`、`height`、`bitrate`、`codec`（或 `codecs`），宿主会保留这些字段。播放器顶部信息行对插件流优先显示实际宽高（实测分辨率优先、声明值兜底），例如显示 `1920x800`；播放切换菜单仍显示插件给出的档位名（如 `1080P`）。结构化双轨 DASH 维持既有短边档位徽标，不受影响。

## 3. 详情页相关推荐

视频 `detail({ id })` 可在原有详情对象中增加 `recommendations`。它与 `mode: "list"` 的 `items`（二级列表）以及 `relatedSeries`（季/系列关系）是不同字段，不会改变当前详情页类型。

推荐项使用与 `category()` 相同的基础条目形状：`id`、`title` 必须非空；可选 `cover`、`remarks`、`author`、`actors`、`tags`、`badges`、`episodeCount`、`playCount`、`followCount`、`orientation`、`isNew`、`rank` 等当前 `PluginVideo.series()` 会映射的字段。`remarks` 映射为展示副标题；`actors` 非空时用于作者/演员展示，否则使用 `author`。不要放入已经加过 `plugin:<id>:` 前缀的宿主内部 ID，插件应返回自己原本使用的条目 ID。

```js
return {
  title: '当前视频',
  lines: [{ name: '默认线路', episodes: [{ id: '24680', name: '第 1 P' }] }],
  recommendations: [
    {
      id: 'BV1234567891',
      title: '相关视频甲',
      cover: 'https://img.example.net/video.jpg',
      author: '推荐作者',
      remarks: '2:05',
      playCount: 23456
    }
  ]
};
```

宿主最多读取 40 个推荐候选，并应用条目有效性/内容过滤；当前条目和重复条目会被去掉。点击推荐卡片时，宿主调用同一片源的 `detail({ id: 推荐项.id })` 流程，不会按标题或 URL 猜测跳转。相关推荐接口或站点数据不可用时，可以省略该字段；推荐失败不应破坏主体详情。当前 Bilibili 插件也是 best-effort：关联接口失败时仍返回详情，只是不带推荐。

## 4. `accountReportProgress`：真实播放门槛与 UGC/PGC 边界

这是可选账号导出。宿主调用参数为：

```js
accountReportProgress({
  seriesId: 'BV1234567890',
  episodeId: '24680',
  episodeNumber: 1,
  positionMs: 98765,
  durationMs: 180000,
  accumulatedMs: 4500
});
```

`seriesId`、`episodeId` 是插件自己的原始 ID，不是宿主内部 ID。Android 当前调用同时检查以下条件：

1. 插件 ID 必须是 `com.cue.bilibili`，manifest 声明 `permissions.login: true`，用户的插件登录态有效，且 `capabilities` 明确声明 `accountReportProgress`。
2. 内容身份必须是 UGC：`seriesId` 符合 `BV` + 10 个字母/数字，或 `av` + 正整数；`episodeId` 必须是正整数 CID。episodeNumber 与 `positionMs` 必须大于 0，`accumulatedMs` 至少 `1000` 毫秒。
3. 播放器侧还要求非直播、非队列内容、媒体与播放器已就绪；普通周期上报只在正在播放时发送。累计时长按真实播放 tick 记录，不会因跳到较大 position 而达到门槛。
4. 非强制上报按同一视频/分 P 30 秒节流。暂停/退出时的最终 flush 可绕过节流，但不能绕过“实际播放累计至少 1 秒”的条件。

**PGC 番剧/影视不支持。** `ss...` / `ep...` 等 PGC 标识不满足上述 UGC 身份门槛；宿主拒绝发起请求，Bilibili 插件本身也明确返回 `ok: false`。不要把 PGC CID 当成 UGC CID，也不要伪造播放累计值或为测试创建账号历史记录。

Bilibili 插件在宿主门槛之外还会再次核验登录 Cookie/CSRF、通过视频详情确认 aid 与当前 CID/分 P 序号、拒绝受限视频，并把 `positionMs` 换算为整秒（若有正的 `durationMs` 则不超过视频时长）。它向站点提交的是 UGC history report；成功返回 `{ ok: true, message: '已同步 Bilibili 观看进度。' }`，未登录、CID 不匹配、接口拒绝或网络失败返回 `{ ok: false, message: '…' }`。`ok: false` 不是已同步。

当前宿主把本地播放历史写入本地库，与上报插件云端历史分开处理；云端上报失败不等于本地进度丢失。若不是 `com.cue.bilibili` 的插件，仅在 manifest 增加 `accountReportProgress` 不会开放这条 Android UGC history report 路径。

## 5. 错误处理与日志脱敏

- 输入/站点结构变化用 `throw host.error('E_PARSE', '可读原因')`；不支持的功能用 `E_UNSUPPORTED`；需要重新登录用 `E_LOGIN_REQUIRED`；按情况使用 `E_HTTP`、`E_NETWORK`、`E_TIMEOUT`、`E_RATE_LIMIT`。不要吞掉错误并返回空列表来伪装“确实没有内容”。
- 播放返回有效 fallback 时，不要因为另一条 DASH 轨损坏而抛弃整组 `streams`；由宿主逐项过滤。相关推荐是可选数据，相关推荐单独请求失败时保留主体详情。
- `accountReportProgress` 对可预期的未登录、非法/PGC ID、尚未达到播放门槛、接口拒绝等情形返回 `{ ok: false, message }`；只有站点确认接受时返回 `{ ok: true, message? }`。
- `host.log` **不会自动脱敏**：Android 当前实现将插件传入的消息内容截到 500 字符（之后还会添加宿主日志前缀），并为每个插件保留最近 200 条。签名 URL、query 参数、Cookie、CSRF、账号凭据、原始响应体或可识别用户的数据，都不得直接写入日志。
- 用稳定、低敏的结构化字段排障：`stream_index`、representation ID、分辨率、阶段 `stage`、原因 `reason`、HTTP 状态码、是否登录/是否命中 CID 等布尔值。不要输出完整媒体 URL；双轨校验失败日志使用阶段/原因而非 URL，测试也断言签名值不出现在日志中。

## 6. Fixture 与测试方法

建议按离线夹具分层验证，不需要登录真实 Bilibili 账号，也不应创建真实云端观看记录：

- 双轨响应 fixture：[dash-dual-track-play.json](../../android/core/src/test/resources/plugin-video/dash-dual-track-play.json)，覆盖两组有效 DASH、MP4 fallback、缺音轨和错误帧率。
- Kotlin 协议/映射：[PluginVideoDashTest.kt](../../android/core/src/test/kotlin/app/iduanju/core/plugin/PluginVideoDashTest.kt)，覆盖字段校验、URL 结构、fallback、相关推荐去重/过滤和安全日志。
- 播放器渲染与网络：[DashMpdTest.kt](../../android/app/src/test/java/app/iduanju/ui/player/DashMpdTest.kt)、[EpisodeCacheDashRoutingTest.kt](../../android/app/src/test/java/app/iduanju/ui/player/EpisodeCacheDashRoutingTest.kt)、[PlayerDashNetworkIntegrationTest.kt](../../android/app/src/test/java/app/iduanju/ui/player/PlayerDashNetworkIntegrationTest.kt)。这些是 JVM 单元/模拟网络测试，不是 Android emulator UI 测试。
- 进度门槛：[PluginProgressReportPolicyTest.kt](../../android/app/src/test/java/app/iduanju/plugin/PluginProgressReportPolicyTest.kt)，验证 999/1000ms、未登录、缺能力、PGC、暂停强制 flush、live/queued 与节流边界。
- 插件级模拟网络：[plugins/bilibili-public-dash/test.cjs](../../plugins/bilibili-public-dash/test.cjs)，使用 fake `host` / 合成响应测试推荐、DASH、脱敏与 UGC 进度响应，不请求真实账号。

在仓库根目录运行：

```bash
cd android
./gradlew :core:test --tests 'app.iduanju.core.plugin.PluginVideoDashTest'
./gradlew :app:testDebugUnitTest \
  --tests 'app.iduanju.plugin.PluginProgressReportPolicyTest' \
  --tests 'app.iduanju.ui.player.DashMpdTest' \
  --tests 'app.iduanju.ui.player.EpisodeCacheDashRoutingTest' \
  --tests 'app.iduanju.ui.player.PlayerDashDiagnosticsTest' \
  --tests 'app.iduanju.ui.player.PlayerDashNetworkIntegrationTest'
cd ..
node --test plugins/bilibili-public-dash/test.cjs
```

本次新增的是文档，不需要为其打包或发布 APK。变更协议代码时，按对应实现测试重跑；不要用真实登录态代替 synthetic fixture。

## 7. 实现索引

- 插件输出映射、双轨解析、相关推荐及安全诊断：[`PluginVideo.kt`](../../android/core/src/main/kotlin/app/iduanju/core/plugin/PluginVideo.kt)
- 首页看板布局（多榜货架、单榜纵向分页网格）：[`HomeFeedViews.kt`](../../android/app/src/main/java/app/iduanju/ui/home/HomeFeedViews.kt)（`PluginEditorialPage` / `PluginSingleBoardPage`）
- DASH 数据结构与限制：[`HGModels.kt`](../../android/core/src/main/kotlin/app/iduanju/core/hongguo/HGModels.kt)
- MPD 生成与 URL/重定向网络测试：[`DashMpd.kt`](../../android/app/src/main/java/app/iduanju/ui/player/DashMpd.kt)、[`PlayerDashNetworkIntegrationTest.kt`](../../android/app/src/test/java/app/iduanju/ui/player/PlayerDashNetworkIntegrationTest.kt)
- 进度门槛及上报请求：[`PluginProgressReportPolicy.kt`](../../android/app/src/main/java/app/iduanju/plugin/PluginProgressReportPolicy.kt)、[`PluginAccountManager.kt`](../../android/app/src/main/java/app/iduanju/plugin/PluginAccountManager.kt)、[`PlayerSession.kt`](../../android/app/src/main/java/app/iduanju/ui/player/PlayerSession.kt)
- 参考插件实现与模拟测试：[`plugins/bilibili-public-dash/main.js`](../../plugins/bilibili-public-dash/main.js)、[`test.cjs`](../../plugins/bilibili-public-dash/test.cjs)
