# i短剧 插件规范 idj1（给写源的人看）

> 版本：idj1 草案 · 2026-11-10（UTC+8）。这是插件接口规范；各平台支持范围会在对应章节标明。
> Android 视频/短剧插件的当前字段、双轨 DASH、相关推荐、进度上报和本地测试方法见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md)。

## 1. 一个插件长什么样

```
manga18fx/
├── manifest.json   必须：身份、类型、权限、更新地址
├── main.js         必须：入口脚本（manifest.entry）
└── icon.png        可选
```

插件只有一个脚本文件（不支持 import，包括相对路径 import）。分发时打成 `.idjplugin`：一个 JSON 文件 `{"manifest": {...}, "files": {"main.js": "..."}}`（不是 zip，`files` 里只能有入口脚本）。也可以直接给 `manifest.json` 的网址，App 按 `entry` 把同目录的脚本一起下回来。

## 2. manifest.json 逐项说明

| 字段 | 必填 | 说明 |
|---|---|---|
| `schema` | ✓ | 固定 `1` |
| `id` | ✓ | 反向域名，全局唯一，如 `com.yourname.manga18fx`。装好后不能改，改了算另一个插件 |
| `name` / `version` | ✓ | 显示名；版本号 `x.y.z`，升级必须变大 |
| `author` | ✓ | `{ "name": "...", "contact": "..." }` |
| `type` | ✓ | `video` 长视频 · `shortdrama` 短剧（竖屏、多集） · `comic` 漫画 · `live` 直播 · `music` 音乐 · `novel` 小说（见 §6.6） |
| `adult` | ✓ | 必须显式写 `true/false`。`true` 的插件只在「片源管理」打开成人内容并通过 Face ID 后才出现 |
| `minAppVersion` | ✓ | 低于这个版本的 App 拒绝安装 |
| `entry` | ✓ | 入口脚本文件名 |
| `permissions.http` | ✓ | 必填 host 声明；各平台的字段解析与请求执行范围不同。Android 当前接受精确 host/IP 或 `*.a.com`；Android `host.http` 不按此列表拦截请求目标，但仍用它校验 `cookieShare`。详见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md) |
| `permissions.media` | | 可选的媒体 host 声明；不写时 Android manifest 解析沿用 `http`。Android 当前视频播放 URL 不按此字段拦截 host/IP，详见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md) |
| `permissions.cloudflare` | | `true` = 允许 App 在后台浏览器里替它过 CF 验证（只对 `http` 里的域名） |
| `permissions.storage` | | `true` = 可用 `host.storage`（每插件 1MB，互相看不到） |
| `permissions.login` | | `true` = 支持通用账号登录与云同步（独立 Cookie Jar 持久化、可选二维码登录或独立浏览器 `loginUrl` 登录） |
| `permissions.cookieShare` | | 可选：受控同体系 Cookie 转发 `[{ "from": "a.com", "to": ["api.b.com"], "names": ["sessionid"] }]`；`from`/`to` 必须全在 `permissions.http` 声明内且须声明 `permissions.login: true`，宿主只在 HTTPS 请求中自动转发。启用 `login` 的脚本可通过 `host.cookie.get(url[, name])` 读取该 URL 可见的 Cookie 值（包括命中共享规则的 Cookie），但不能读取原始 `Cookie` 请求头 |
| `loginUrl` | | 可选：网页登录入口（必须是 `https://` 且域名在 `permissions.http` 内）；用于无二维码接口时的通用 WebView 登录或作为扫码登录兜底 |
| `capabilities` | ✓ | 实现了哪些函数。video/shortdrama 至少 `detail`+`play`；comic 至少 `detail`+`pages`；novel 至少 `detail`+`chapters`+`content`（见 §6.6） |
| `settings` | | 让用户填的配置项，如镜像地址、API key：`[{ "key": "mirror", "name": "镜像", "type": "text\|select\|secret", "default": "..." }]`。`secret` 类型脚本只拿到句柄，见安全说明 |
| `update.url` | | 新版 manifest 的地址。必须是 https |
| `integrity` | ✓(打包时) | 每个文件的 `sha256-…`，由 `idj pack` 填写；`signature` 可选（作者 Ed25519 签名） |

**权限越少越好。** 安装时用户会看到完整列表；升级时如果权限变多（多了域名、开了 CF/登录），App 会单独弹窗让用户再确认一次，不同意就停在旧版。

## 3. 要写哪些函数

`export default { ... }`，每个函数收**一个参数对象**，返回**普通对象**（可以 `async`）。

| 函数 | 参数 | 返回 | 何时调用 |
|---|---|---|---|
| `init` | `{}` | 无 | 每次加载插件 |
| `home` | `{}` | `{ categories, items? }` | 打开插件首页 |
| `category` | `{ id, page, filters }` | `{ items, page, hasMore }` | 分类翻页，`page` 从 1 开始 |
| `search` | `{ keyword, page }` | `{ items, page, hasMore }` | 全局搜索会并发调用所有开着的插件 |
| `detail` | `{ id }` | 视频：`{ title, cover, desc, lines:[{name, episodes:[{id,name}]}], blocks?, mode?, items? }`；漫画：`{ title, cover, desc, chapters:[{id,name}] }` | 进详情页或二级列表 |
| `play` | `{ line, episodeId, id }` | `{ streams:[{ url?, format, headers, proxy?, dash?, subtitles? }], subtitles?, danmaku?, skip? }` | 点播放；`expiresAt` 到期前会再调。Android 双轨 DASH 见 §4 |
| `pages` | `{ chapterId }` | `{ images:[{ url, transform? }], headers? }` | 漫画进章节 |
| `danmaku` | `{ episodeKey, episodeId, seriesId, id, line, title, episodeName, ep, url, from, to }` | `{ items:[{ time, text, color?, mode?, likes? }], truncated? }` 等 | 可选；支持独立 `danmaku()` 导出或由 `play()` 直接返回 |
| `filterPanel` | `{ genre? }` | `{ rows:[{ type, name, selectType?: "single"\|"multi"\|1\|2, items:[{ id, name }] }] }` | 可选；分类找片多维筛选面板（配合 `category({ id: "__filter", filters, offset, sessionId, seenIds })`） |
| `suggestions` | `{ keyword, limit? }` | `{ items:[{ id, title, cover?, remarks?, tags? }] }` | 可选；搜索输入联想 |
| `peopleRank` | `{ offset?, sessionId?, limit?, startRank? }` | `{ items:[{ id, name, avatar?, rank?, score?, intro?, subTitles?, change?, changeNum?, gender? }], rankDate?, hasMore, nextOffset?, sessionId? }` | 可选；演员/人物排行榜（剧星榜） |
| `person` | `{ id }` | `{ person:{ id, name, avatar?, role?, intro? }, related?:[...], works:[...], total? }` | 可选；演员/人物主页与参演作品（配合 `detail().cast`） |
| `authQrStart` / `authQrPoll` | `{}` / `{ token, extra? }` | `{ token, qrImage?, qrUrl?, expiresIn?, extra? }` / `{ status: "waiting"\|"scanned"\|"confirmed"\|"expired"\|"failed", message? }` | 可选（需 `permissions.login`）；纯 HTTP 扫码登录，宿主自动展示二维码并轮询 |
| `accountProfile` / `accountLogout` | `{}` | `{ loggedIn, id?, nickname?, avatar?, subtitle? }` / `{ ok }` | 可选（需 `permissions.login`）；查询登录态与退出登录（宿主同时清空 Cookie 与隔离 WebView） |
| `accountHistory` / `accountReportProgress` | `{ page? }` / `{ seriesId, episodeId, episodeNumber, positionMs, durationMs?, accumulatedMs? }` | `{ items:[{ seriesId, title, cover?, episodeNumber, episodeCount?, positionMs?, durationMs?, updatedAtMs? }] }` / `{ ok, message? }` | 可选（需 `permissions.login`）；云端观看历史拉取与播放进度上报（本地按 LWW 墓碑合并） |
| `accountFavorites` / `accountSetFavorite` | `{ page? }` / `{ seriesId, favorite }` | `{ items:[{ id, title, cover?, episodeCount?, remarks?, updatedAtMs? }] }` / `{ ok, message? }` | 可选（需 `permissions.login`）；云端收藏拉取与收藏状态同步 |

规则：
- **id 都是你自己定的字符串**，App 原样存、原样传回。不要把 cookie、token 塞进 id（会被存进观看历史）。
- 所有地址必须是 `http(s)` 绝对地址，相对地址自己补全。
- 列表里 `title` 和 `id` 不能空；没有封面就不写，别写占位图。
- 漫画 `chapters`、视频 `episodes` 一律**旧→新**。
- 出错用 `throw host.error('E_PARSE', '人能看懂的原因')`，不要吞掉错误返回空列表（空列表 App 会当成「真的没有」）。

分类对象支持可选的 `isHome: true`。当插件需要在最上方明确提供「首页」标签时，在对应分类上声明该字段；宿主不会再额外插入默认的「推荐」标签。未声明时行为与旧版完全一致。

### 图文视频混合详情（可选）

视频插件的 `detail()` 可以额外返回 `blocks` 数组（纯只读声明式结构，不提供 DOM 或 WebView 能力）。App 严格按照数组顺序展示其中的文本、图片和视频卡片；旧插件不返回 `blocks` 时，100% 继续使用原来的 `desc / lines` 布局。使用 `blocks` 时，详情顶部不再显示独立的「立即播放」主按钮；视频块只显示封面与播放标识，绝不在详情页自动播放，用户点击后进入 App 现有的全屏播放器。

```js
blocks: [
  { type: 'text', text: '第一段正文' },
  { type: 'image', url: 'https://img.example.com/1.jpg', caption: '图片说明' },
  { type: 'text', text: '小标题', style: 'heading' },
  { type: 'video', url: 'https://cdn.example.com/1.m3u8', format: 'hls', poster: 'https://img.example.com/1.jpg', caption: '视频说明' },
  { type: 'image', url: 'https://img.example.com/2.jpg' },
  { type: 'text', text: '第二段正文' }
]
```

| 字段 | 说明 |
|---|---|
| `text.text` | 纯文本；保留换行。`style: "heading"` 使用标题样式，默认正文样式。 |
| `image.url` | 图片 HTTPS 地址；`caption` 可选。`headers` 与 `transform` 沿用封面图片规则（支持 `aes` / `xor` / `stripes`）。 |
| `video.url` | 视频公网 HTTPS 443 地址；`format` 可为 `hls` 或 `mp4`。可选提供 `poster`、`posterHeaders`、`posterTransform`、`headers`、`caption`。 |

约束：最多读取 80 个块；文本单块最多 12,000 字；各平台按自身实现校验图片/视频 URL，单个块无效时 App 跳过该块，其余块正常渲染。Android 当前详情块解析不会按 `permissions.media` / `permissions.http` 的 host/IP 列表或 DNS 公/私网结果拦截图片和视频 URL；媒体播放约束见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md) §2。

### 二级列表详情（可选）

App 点击任意卡片时都会先调用 `detail({ id })`，不会根据标题或封面猜测跳转类型。当 `detail()` 返回 `mode: "list"` 和有序 `items`（最多 120 条，沿用 `category()` 的条目结构与内容过滤规则）时，App 显示单列子列表卡片，隐藏顶部「立即播放」按钮；点击子卡片继续走同一个 `detail()` 流程，可递归打开下一级列表、图文混排详情或普通视频详情。未返回 `mode: "list"` 或无有效条目时按普通详情页处理，旧插件完全不受影响。

```js
return {
  title: '年度专题合集',
  mode: 'list',
  items: [
    { id: '/item/101', title: '第一篇', cover: 'https://img.example.com/101.jpg', remarks: '图文' },
    { id: '/item/102', title: '第二篇' }
  ]
};
```

### 详情页相关推荐（可选）

普通视频详情可以独立返回 `recommendations: [Item]`。它与 `mode: "list"` 的 `items` 不同：`items` 表示继续浏览的二级列表内容；`recommendations` 是当前视频的候选视频，不改变详情页类型。它也不同于 `relatedSeries`/季（系列）区，后者表示同一系列或剧集关系。App 会在详情页底部单独渲染相关推荐横向卡片，点击后仍通过 `detail({ id })` 打开对应视频；缺失、无效或重复的条目会被忽略。

```js
recommendations: [
  { id: 'BV1...', title: '相关视频', cover: 'https://img.example.com/video.jpg', author: 'UP主', remarks: '2:05' }
]
```

账号云端观看历史与 App 本地“我的－观看记录”是两条独立链路。宿主持续写入本地播放进度，不因插件云端上报失败而丢弃；`accountReportProgress` 只表示插件在用户已登录且实际播放达到宿主门槛后，使用插件隔离登录态请求站点授权接口。接口拒绝或未登录不会伪造云端条目。站点若只支持某类内容，应明确限制范围；例如 Bilibili 普通投稿 UGC 可用其 history report 接口，PGC 番剧/影视本版不通过该 UGC 接口上报。

## 4. 播放怎么描述（插件不碰播放器）

插件只告诉 App **去哪取、带什么请求头、要不要本地代理做什么处理**。播放、倍速、画质切换、预缓冲、弹幕渲染、字幕渲染、横竖屏，全在 App 里，插件不能也不需要控制。

```js
return {
  streams: [
    {
      name: '1080P', url: 'https://cdn.example.com/1080.m3u8', format: 'hls',
      headers: { Referer: 'https://example.com/' },
      proxy: { stripFakeHeader: 'auto' },
      subtitles: [{ url: 'https://example.com/1080.vtt', lang: 'zh-Hans', format: 'vtt', name: '简体中文' }]
    },
    {
      name: '720P', url: 'https://cdn.example.com/720.m3u8', format: 'hls',
      subtitles: [{ url: 'https://example.com/720.srt', lang: 'zh', format: 'srt' }]
    }
  ],
  // 可选：顶层字幕应用到所有清晰度；流内字幕只跟随对应 stream。
  subtitles: [{ url: 'https://example.com/all.vtt', lang: 'en', format: 'vtt' }],
  danmaku: { url: 'https://comment.example.com/ep1.xml', headers: { Referer: 'https://example.com/' } },
  skip: { introEnd: 90 }
};
```

字幕项使用 `{ url, lang?, language?, format?, name?, label?, title? }`；`format` 可用 `vtt`、`srt`、`ass`、`ssa`、`ttml`、`dfxp`，省略时按已知文件扩展名推断。顶层字幕会提供给每条流，流内字幕优先，重复 URL 只留一条。字幕地址遵循与视频流相同的 HTTPS、无 URL 凭据、无端口或 443 规则；不合格字幕单独忽略，不影响视频流。

`play().danmaku` 可返回 URL 字符串、`{ url, headers }`、`{ items: [...] }` 或 `{ xml: "..." }`；也兼容直接返回 XML 文本。URL 形式由 App 请求，`headers` 只接受 `Referer`、`User-Agent`、`Origin`、`Accept`、`Accept-Language`。`items` 与 `xml` 由 App 原生解析并绘制，不会另行调用 `danmaku()`；原有独立 `danmaku(arg)` 导出仍然支持。

`proxy` 能声明的处理（都由 App 原生代码执行，插件不在播放热路径里跑代码）：`stripFakeHeader`（去假头）、`hlsKey`（覆盖 AES-128 key）、`segmentDecrypt`（分段解密）、`drm: {type:'cenc-ctr', key}`（CENC MP4 解密）、`rewriteHosts`（段地址换 CDN）。
图片同理：`transform: {type:'stripes', segments: 10}` 让 App 原生把打乱的横条拼回去（18comic 这类）；`{type:'aes', ...}` 解密加密图片（黄果封面这类）。
### 双轨 DASH（Android 宿主）

Android 插件可在 `play()` 的每个 `streams[]` 项声明一组结构化视频轨与音频轨。宿主按协议字段识别，不依赖插件 ID；一个清晰度/视频 representation 对应一项 stream，并配一条音轨。`format: "dash"` 时必须提供非空 `dash` 对象；缺失或为 `null` 时该 stream 项会被丢弃，不会把顶层 `url` 当普通单轨媒体接受。有效结构化流可省略顶层 `url`，实际播放地址由 `dash.video.url` 与 `dash.audio.url` 提供；同一项的 `headers` 会应用于两条轨。

```js
streams: [{
  name: '1080P DASH',
  format: 'dash',
  headers: { Referer: 'https://example.com/' },
  dash: {
    duration: 180,
    minBufferTime: 1.5,
    video: {
      id: 101,
      url: 'https://cdn.example.com/video.m4s?token=…',
      backupUrls: ['https://backup.example.com/video.m4s?token=…'],
      mimeType: 'video/mp4', codecs: 'avc1.640028', bandwidth: 4000000,
      width: 1920, height: 1080, frameRate: '30',
      initializationRange: '0-799', indexRange: '800-1599'
    },
    audio: {
      id: 201,
      url: 'https://cdn.example.com/audio.m4s?token=…',
      mimeType: 'audio/mp4', codecs: 'mp4a.40.2', bandwidth: 128000,
      initializationRange: '0-199', indexRange: '200-399'
    }
  }
}]
```

`dash.duration` 与 `minBufferTime` 是秒；两者须至少为 0.001，且分别不超过 24 小时与 120 秒。两轨都必须提供正整数 `id`/`bandwidth`、`mimeType`、`codecs`、`url`、`initializationRange` 与 `indexRange`；视频轨另须提供正整数 `width`、`height`，以及符合帧率格式的 `frameRate` 字符串。目前视频 MIME 为 `video/mp4`（AVC、HEVC、AV1、VP9），音频 MIME 为 `audio/mp4`（AAC、AC-3、E-AC-3、Opus）。范围采用 `起始字节-结束字节` 的闭区间格式。可选 `backupUrls` 最多保留 20 个候选。

轨道地址必须是绝对 HTTPS URL，不能包含任何 URL userinfo（即使用户名和密码为空）或 fragment，端口只能省略或为 443；这些规则同样适用于备用地址和播放器重定向。Android 宿主不按 hostname/IP 地址类别或 DNS 公/私网结果筛选目标；当前 Android DASH validator 也不把 `permissions.media` / `permissions.http` 当作播放目标的 host/IP 拦截表。缺轨、字段无效或没有合格地址时，宿主丢弃该 DASH 候选；同一次 `play()` 返回的其他 MP4/HLS fallback 仍可正常使用。旧插件只返回 `url`/`format` 的流保持原有行为，详见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md) §2。

### 4.1 三方插件弹幕接口（参考红果插件实现）

插件可以通过以下**任一方式**接入 App 原生弹幕层（支持竖屏短剧与横屏长视频、字号/透明度/区域/屏蔽词/重复合并全套能力）：

1. **方式 A：导出 `danmaku(arg)` 函数（推荐，与 `PluginsSrc/hongguo/main.js` 一致）**
   - 在 `manifest.json` 的 `capabilities` 中加入 `"danmaku"`（未写但脚本实际导出了 `danmaku` 函数也会自动识别）。
   - App 播放分集时会调用 `danmaku(arg)`，入参同时提供：
     - `episodeKey` / `episodeId`：当前集 ID（与 `play()` 的 `episodeId` 相同）
     - `seriesId` / `id`：剧集 ID（与 `detail()` / `play()` 的 `id` 相同）
     - `line`：当前线路名称；`title`：剧名；`episodeName`：分集标题；`ep`：集数序号（从 1 开始）；`url`：当前选中的视频流地址
     - `from` / `to`：起止秒数（全量拉取时均为 `0`）
   - 支持的返回格式（上限 12,000 条，自动去重与按时间排序）：
     ```js
     // 1) 标准结构化列表（红果插件同款）
     return {
       items: [
         {
           time: 12.5,          // 秒（也兼容毫秒字段 progress: 12500）
           text: '前方高能',     // 弹幕文本（<=200 字）
           color: '#FFFFFF',    // 可选：#RRGGBB 或十进制整数如 16777215
           mode: 'scroll',      // 可选：'scroll' | 'top' | 'bottom'（或 B 站 1/5/4）
           likes: 0             // 可选：点赞数（>=50 高亮加粗）
         }
       ],
       truncated: false
     };

     // 2) 直接透传 B 站 XML 或弹弹Play / DPlayer JSON 文本
     const res = await host.http.get('https://comment.example.com/123.xml');
     return { xml: res.body };

     // 3) 返回白名单内的 HTTPS 弹幕文件地址（自动附带插件 Cookie 与自定义请求头）
     return { url: 'https://comment.example.com/123.xml', headers: { Referer: 'https://example.com/' } };
     ```

2. **方式 B：在 `play()` 返回值中直接附带 `danmaku` 字段**
   - 适合在解析播放地址时就能一并拿到弹幕链接或内联弹幕数据的站点：
     ```js
     return {
       streams: [{ name: '1080P', url: m3u8Url, format: 'hls' }],
       danmaku: 'https://comment.example.com/ep1.xml' // 或 { url, headers } / { items: [...] } / { xml: '...' }
     };
     ```

## 5. 宿主能力 host.*

| 能力 | 说明 |
|---|---|
| `host.http.request(o)` | 唯一的插件联网 API；各平台宿主网络策略可能不同。Android 当前只接受 `http` / `https`、拒绝非空 URL username/password 凭据、端口限 80 / 443，且不按 `permissions.http` 对请求目标做 host/IP 白名单匹配；`cookieShare` 按显式规则校验，且只在宿主 HTTPS 请求中转发。支持 `direct: true` 绕过系统代理直连上游。`cloudflare:'auto'` 时遇到 CF 会由 App 在本插件专用的后台浏览器里过验证再重试。Android 视频媒体地址规则见 [Android 视频插件对接指南](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md) §2 |
| `host.html.parse(text)` | 原生 HTML 解析，`select(css)` / `selectFirst(css)` / `text()` / `attr()` / `html()`。比在 JS 里用正则快得多 |
| `host.crypto.*` | md5 / sha1 / sha256 / hmac / aes(cbc/ecb/ctr/gcm) / rsa 公钥加密与验签 / 随机数 |
| `host.codec.*` | base64、hex、gunzip、`unpackPacker`（解 `eval(function(p,a,c,k,e,d)…)`，纯字符串替换，不执行） |
| `host.m3u8.parse` | 解析 master/media playlist，地址自动补全 |
| `host.storage` | 本插件私有 KV（需 `permissions.storage`） |
| `host.settings` | 用户在插件设置里填的值 |
| `host.log` | 写入本插件日志（「片源管理 → 插件 → 日志」可看） |
| `host.error(code, msg)` | 构造标准错误 |

**没有的东西**：`eval` / `new Function` / 动态 `import()`、`fetch` / `XMLHttpRequest` / `WebSocket`、`document` / `window`、文件系统、剪贴板、通知、打开网页、Telegram/红果/其他插件的任何数据。

## 6. 错误码

| 码 | 含义 | App 怎么处理 |
|---|---|---|
| `E_NETWORK` / `E_TIMEOUT` | 网络不通 / 超时 | 提示重试，可自动换镜像（如果插件设置里有） |
| `E_HTTP` | 非 2xx | 显示状态码 |
| `E_CF_REQUIRED` | 后台过不了 CF | 弹出「去验证」 |
| `E_LOGIN_REQUIRED` | 需要登录 | 有 `login` 权限时弹出登录页 |
| `E_PARSE` | 页面结构变了 | 提示「源可能失效，去更新」 |
| `E_NOT_FOUND` / `E_GEO` / `E_RATE_LIMIT` | 不存在 / 地区限制 / 被限流 | 原样提示 |
| `E_UNSUPPORTED` | 这个操作本插件不支持 | 隐藏入口 |
| `E_PERMISSION` | 访问了未声明的域名 | 宿主抛出，记日志 |
| `E_INTERNAL` | 其他 | 显示消息 |

### 6.5 音乐插件（`type: "music"`）标准导出接口

音乐插件至少导出 `play`，其余能力按需声明在 `capabilities`：

| 导出函数 | 入参 | 返回结构 |
| :--- | :--- | :--- |
| `play`（必需） | `{ id, title?, artist?, quality?, extraHash? }` | `{ url, headers?, quality?, entitlement?: "full"\|"preview" }` 或 `{ streams: [...] }`（`url` 需在 `permissions.media`/`http` 白名单内） |
| `search` | `{ keyword, page?, limit? }` | `{ items: [Track] }` |
| `charts` | `{ limit? }` | `{ items: [{ id, name, subtitle?, updatedLabel?, cover?, tracks: [Track] }] }` |
| `playlists` | `{ limit? }` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, playCountText?, tracks?: [Track] }], personalized? }` |
| `searchPlaylists` | `{ keyword, page?, limit? }` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, playCountText?, tracks?: [Track] }] }`（在线搜索歌单，点开后复用 `playlistDetail`） |
| `playlistDetail` | `{ id }` | `{ tracks: [Track] }` |
| `daily` | `{ limit? }` | `{ items: [Track], personalized? }` |
| `fm` | `{ limit? }` | `{ items: [Track], personalized?, sourceLabel? }` |
| `lyrics` | `{ id, title?, artist?, extraHash? }` | `{ lrc, tlyric?, romalrc? }` 或直接返回 LRC/KRC 字符串 |
| `artist` | `{ id?, name }` | `{ id, name, cover?, bio?, hotSongs: [Track], albums: [{ id, name, artist?, cover?, yearText?, trackCount? }] }` |
| `album` | `{ id?, name, artist? }` | `{ id, name, artist?, artistId?, cover?, releaseDate?, company?, description?, tracks: [Track] }` |
| `accountPlaylists` | `{}` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, isSubscribed?, tracks?: [Track] }] }`（登录账号云歌单同步） |

其中 `Track` 字段：`{ id, title, artist, album?, cover?, duration?, quality?, entitlement?, url?, headers?, artistId?, albumId?, extraHash?, lxPlatform? }`；若设置 `lxPlatform`（如 `"wy"` / `"tx"` / `"kg"`），用户额外导入的洛雪自定义音源脚本（`.js`）可自动对该插件曲目提供补充解析。

## 6.6 小说插件（`type: "novel"`）标准导出接口

小说插件承载**发现/榜单 → 搜索 → 详情与目录 → 正文**的完整阅读链路，并可选接入只读书评/段评与听书音频。三端（Android / iOS / PC）共用同一份契约，宿主只维护 idj1 契约，站点协议留在插件里独立更新。

**必需能力**：`detail`、`chapters`、`content`（`chapters` 单独拆出的原因是千章长篇需要按需加载目录）。

**可选能力**：`home`、`category`、`filterPanel`、`search`、`suggestions`、`contentBatch`、`reviews`、`paragraphComments`、`audioPlay`；账号与云书架（须 `permissions.login: true`）：`authQrStart`、`authQrPoll`、`accountProfile`、`accountLogout`、`accountBookshelf`、`accountSetBookshelf`、`accountReportNovelProgress`。

| 导出函数 | 入参 | 返回结构 |
| :--- | :--- | :--- |
| `home` | `{}` | `{ categories: [{ id, name, group?, isRank? }], items?: [NovelItem] }`（`items` 为空时宿主自动拉第一个分类） |
| `category` | `{ id, page, filters?, offset?, sessionId? }` | `{ items: [NovelItem], page, hasMore, nextOffset?, sessionId? }` |
| `search` | `{ keyword, page, offset? }` | `{ items: [NovelItem], page, hasMore }` |
| `suggestions` | `{ keyword, limit? }` | `{ items: [{ id, title, author?, cover?, remarks? }] }` |
| `detail` | `{ id }` | `{ id, title, author?, cover?, desc?, status?: "ongoing"\|"completed", wordCount?, score?, tags?, chapterCount?, latestChapter?, supportsAudio?, chapters?: [ChapterItem] }` |
| `chapters` | `{ id, page?, cursor? }` | `{ chapters: [ChapterItem], hasMore?, nextCursor? }`；不分页时一次返回全部 |
| `content` | `{ bookId, chapterId }` | `{ title?, paragraphs?: [{ index, text, commentCount? }], text?, images?: [{ url, headers? }], authorNote? }` |
| `contentBatch` | `{ bookId, chapterIds: [string] }` | `{ chapters: [{ chapterId, paragraphs?, text?, images? }] }`（预取用；不支持时宿主逐章调用 `content`） |
| `reviews` | `{ bookId, page?, cursor? }` | `{ items: [{ id, author, avatar?, rating?, content, likes?, createdAtMs? }], hasMore, nextCursor? }` |
| `paragraphComments` | `{ bookId, chapterId, paraIndex, cursor? }` | `{ items: [{ id, author, avatar?, content, likes?, createdAtMs? }], hasMore, nextCursor? }` |
| `audioPlay` | `{ bookId, chapterId, toneId? }` | `{ url, headers?, format?, durationMs?, tones?: [{ id, name }] }`（`url` 须在 `permissions.media`/`http` 白名单内） |
| `accountBookshelf` | `{ page?, group? }` | `{ groups?: [{ id, name, count? }], items: [{ id, title, author?, cover?, groupId?, groupName?, pinned?, sortOrder?, latestChapter?, chapterId?, chapterIndex?, progressRatio?, addedAtMs?, updatedAtMs?, readAtMs? }], hasMore? }` |
| `accountSetBookshelf` | `{ bookId, inShelf, groupId? }` | `{ ok, message? }` |
| `accountReportNovelProgress` | `{ bookId, chapterId, chapterIndex, progressRatio?, readAtMs? }` | `{ ok, message? }` |

数据结构：

```js
NovelItem  = { id, title, author?, cover?, coverHeaders?, remarks?, desc?, tags?: [string], status?, chapterCount?, score?, latestChapter? }
ChapterItem= { id, title, index?, volume?, isVip?, wordCount?, updatedAtMs? }
```

规则（与视频/漫画一致的部分不再重复）：

- `chapters` 一律**旧 → 新**；`index` 缺省时宿主按返回顺序编号。目录超过一页时用 `page`/`cursor` 续拉，`hasMore` 必须准确，否则书架上会缺章。
- `content` 的正文二选一：`paragraphs`（推荐，段评按 `index` 绑定）或 `text`（整段纯文本，宿主自行分段）；两者都为空视为**解析失败**，请 `throw host.error('E_PARSE', …)`。
- `isVip` 章节若当前账号/游客无权访问，直接 `throw host.error('E_LOGIN_REQUIRED', …)` 或 `E_NOT_FOUND`。**插件不得内置绕过付费/会员校验的逻辑**，只展示当前身份本就有权访问的内容。
- `reviews` / `paragraphComments` **只读**：不发评、不点赞、不签到、不刷阅读时长。
- 封面/插图/音频地址走 `permissions.media` 白名单；带防盗链时在 `coverHeaders`/`headers` 里声明允许的请求头（`referer`/`user-agent`/`origin`/`accept`/`accept-language`）。
- 章节正文只在 **App 私有缓存目录**落地（单本清理、预取开关、阅读时前向预取 N 章都由宿主控制）；**不提供 TXT / EPUB 导出**，换设备只同步书架元数据与阅读进度。
- 阅读进度上报按宿主节流（默认 30 秒一次 + 退出阅读器时一次），插件不要自行计时或在 `content` 里上报。

账号书架合并口径（宿主侧，插件不需要实现）：

- 书架条目以 `id` 为键与本地 `web|plugin:<pluginId>|<bookId>` 合并，`readAtMs`/`updatedAtMs` 比本地新时才覆盖阅读位置。
- 本地移出书架时写入 LWW 墓碑并异步调用 `accountSetBookshelf({ inShelf: false })`，避免云端删书回弹。
- 云端拉取失败必须在 UI 显示「同步未生效：原因」，不静默吞错。

可运行的参考实现：`examples/plugins/novel-fanqie/`（番茄小说，只读、无登录）。三端宿主对 `type: "novel"` 的桥接分别见 iOS `STV/Plugins/PluginNovel.swift`、Android `core/.../plugin/PluginNovel.kt`、PC `desktop/rust/src/novel.rs`。

## 6.7 RSS 阅读插件（`type: "rss"`）标准导出接口

RSS 插件把站点或在线服务统一成订阅目录、文章流和全文，阅读状态由 App 本地保存。必需能力为 `feeds`、`articles`、`article`；可选 `search`、`refresh`、`setRead`、`setStarred`、`setReadLater`，账号能力沿用 §3 的登录导出。

| 导出函数 | 入参 | 返回结构 |
| :--- | :--- | :--- |
| `feeds`（必需） | `{}` | `{ groups?: [{ id, name }], feeds: [{ id, name, url, groupId?, icon?, description? }] }` |
| `articles`（必需） | `{ feedId?, page, cursor?, filter?, query? }` | `{ items: [ArticleSummary], hasMore, nextCursor? }` |
| `article`（必需） | `{ feedId, id }` | `ArticleSummary` 加 `content?`、`paragraphs?: [string]`、`images?`、`blocks?` |
| `search` | `{ query, page, cursor? }` | `{ items: [ArticleSummary], hasMore, nextCursor? }`；每条必须带 `feedId` |
| `refresh` | `{ feedId? }` | `{ ok, message? }` |
| `setRead` / `setStarred` / `setReadLater` | `{ id, read?/starred?/readLater? }` | `{ ok, message? }`；只能回写当前账号已有的状态 |

```js
ArticleSummary = {
  id, feedId, title, link, author?, publishedAtMs?, updatedAtMs?,
  cover?, summary?, tags?: [string], unread?, starred?, readLater?
}
```

- `id` 在插件内稳定且唯一，不能使用 Cookie、令牌或一次性地址；宿主生成 `plugin:<pluginId>:<base64url(id)>` 作为跨源键。本地 RSS 使用 `rss:<base64url(feedUrl)>:<base64url(guid 或 link)>`。
- 所有时间为 **Unix 毫秒**。无法解析的日期使用 `0`，不能返回秒、ISO 字符串或 `NaN`。
- `page` 从 1 开始；`nextCursor` 是不透明字符串，下一页由宿主原样回传。单页最多接受 500 篇，Feed 最多 500 个，重复 ID、非对象行、空 ID/标题和非法 URL 会被丢弃；没有有效新增文章时宿主强制 `hasMore=false`，防止无限分页。
- 标题最多 2000 字，摘要最多 12000 字，正文最多 4 MiB；`tags` 最多 30 个并用于文章流展示与搜索。正文优先使用 `content`；`paragraphs` 可表示纯文本段落；图片和 `blocks` 仍受媒体白名单、输出长度与内容过滤限制。
- 宿主提供 `host.has('rss')` 能力检测和同步 `host.rss.parse(xml, sourceUrl)`。后者使用原生安全解析器，返回 `{ title, siteUrl, icon, articles: [ArticleSummary + content] }`，支持 RSS 2.0、Atom、独立封面、作者、分类标签及全文 HTML；插件仍需通过 `host.http` 获取文档并处理 HTTP 错误。可运行实现见 `examples/plugins/rss-ifanr/`。
- `filter` 为 `all` / `unread` / `starred` / `readLater`，`query` 是用户搜索文本。插件不支持某筛选时返回空或 `E_UNSUPPORTED`，不能把异常伪装成空列表。
- `link`、`cover` 和正文资源必须为公网 `http(s)` 绝对地址，并在相应域名白名单内；宿主始终执行 SSRF 防护。插件返回的 `unread`/收藏建议不会覆盖较新的本地状态或删除墓碑。
- 错误使用现有 `E_NETWORK`、`E_TIMEOUT`、`E_HTTP`、`E_RATE_LIMIT`、`E_LOGIN_REQUIRED`、`E_NOT_FOUND`、`E_PARSE`、`E_PERMISSION` 等；单个 Feed 失败不会回滚其他 Feed 的刷新结果。
- 便携备份与 Sync v2 只携带订阅、文章元数据、阅读状态及删除时间戳，不同步正文、图片缓存、通知开关或后台任务状态。RSS 文件位于 `novels` 文件集的 `rss/` 子路径。
- PC 端通过 `rss.list/add/plugin_add/refresh/open/remove/state/mark_read` 提供同一契约，使用相同文件路径；Flutter 采用双栏文章流与阅读器。PC 和 Android 都限制插件分页最多 20 轮，并检测重复游标，避免坏插件造成无限请求。

## 6.8 工具插件（`type: "tool"`）标准导出接口

工具插件把在线接口、网页工具和多步任务包装为 App 内独立工具。`toolApiVersion` 固定为 `1`，必需导出 `catalog`；Native 按需实现 `view`/`action`，Recipe 不需要这两个函数。新增权限：`web`、`webNetwork`、`streams`、`files`、`downloads`。`webNetwork` 必须同时声明 `web`；文件读取需要 `files`，文件导出同时需要 `files` 和 `downloads`。

### 目录与三种模式

```js
export default {
  async catalog() {
    return {
      categories: [{ id: 'text', name: '文本' }],
      tools: [{
        id: 'format', name: '文本格式化', description: '说明', category: 'text',
        mode: 'recipe', // recipe | native | web
        recipe: { /* 见下文 */ }
      }]
    };
  }
}
```

- 工具 ID 在插件内稳定且唯一，最多 200 字；名称最多 200 字；单插件最多 500 个工具。可带 `description/icon/category/tags/keywords/featured/homepage/initialPage/requiredCapabilities/requiredComponents`。
- `recipe` 必须有 `request`、`output`；`native` 必须实现 `view` 和 `action`；`web` 必须声明 `web` 权限并提供公网 `http(s)` `homepage`。
- 宿主校验全部目录并汇总问题；未知模式、重复 ID、缺名称或缺权限不会静默安装成空工具。

### Recipe 请求与解析

```js
recipe: {
  inputs: [{ id: 'text', type: 'textarea', label: '输入文本', required: true }],
  request: {
    method: 'POST', url: 'https://api.example.com/format',
    headers: { Accept: 'application/json' },
    body: { $json: { text: { $value: 'text' } } }, responseType: 'json',
    timeoutMs: 30000, retries: 1, followRedirects: true
  },
  extract: { type: 'jsonpath', rule: '$.data.text' },
  output: { type: 'code', title: '结果', copy: true, share: true },
  pagination: { nextCursor: '$.next', hasMore: '$.hasMore' }
}
```

- 请求支持 GET/POST/PUT/PATCH/DELETE/HEAD、Query、JSON、Form、Text、Base64 和由文件桥生成的 multipart；路径可使用 `{inputId}` 占位。
- 值引用只支持 `$value/$state/$settings/$env/$response`，没有表达式执行器。Secret 永远以设置句柄参与请求，不写入生成源码。
- 提取器：`jsonpath`、`css`、`xpath`、`regex`、`text`、`binary`、`chain`、`each`。CSS 支持 `text/html/attr/abs:href/abs:src` 和列表；Regex 可指定捕获组；Chain 最多 20 步，列表最多接受 5000 项。
- `output.type` 支持 `text/code/json/table/cards/image/audio/video/file` 等宿主组件。分页必须准确返回 `nextCursor/nextOffset/hasMore`；没有新增内容时宿主停止翻页。
- 网络仍由 `host.http` 同一域名白名单、跳转、Cookie、代理、超时、响应上限和 SSRF 防护执行。站点结构变化抛 `E_PARSE`，不能伪装成空结果；HTTP 错误、限流和登录沿用 `E_*`。
- 公共查询接口的完整配方参考 `examples/plugins/tool-privacy-query/`：一个必填输入、URL 编码占位、JSONPath 全文提取和插件声明的原生字段卡片。声明 `permissions.cloudflare=true` 时，站点人机验证沿用现有可见 WebView 流程，不在配方中绕过验证。
- PC 端 Recipe 通过 `tool.catalog/execute/state/favorite/open/clear` 运行，支持必填校验、URL 编码、JSON/JSONPath、CSS、Regex、通用组件规则及历史管理；Native 与 Web 工具仍由各平台容器能力决定，插件应通过 `requiredCapabilities` 明确声明。

### Recipe 通用组件输出

`output.type: "components"` 用于把结构化响应映射为宿主现有组件。组件类型、标题和样式属性都由插件规则提供，宿主不识别具体业务字段，也不会自动把整份响应 JSON 显示出来。

```js
output: {
  type: 'components',
  components: [
    { component: 'badge', path: '$.code', equals: 0, text: '查询成功' },
    { component: 'heading', text: '查询结果' },
    {
      component: 'card', path: '$.data.items', data: true,
      bind: { title: '$.name' },
      components: [
        { component: 'text', bind: { text: '$.summary' } },
        { component: 'image', alt: '封面', bind: { src: { path: '$.cover', default: '' } } },
        { component: 'progress', bind: { value: '$.score' } },
        { component: 'link', title: '打开原文', bind: { url: '$.url' } }
      ]
    },
    { component: 'card', path: '$.data.tags', title: '标签', data: true, each: false, separator: '、' }
  ],
  empty: { component: 'empty', title: '没有查询到相关信息', text: '可更换内容后重试' }
}
```

- `component`：选择下方 Native 组件清单中的任意组件。除 `component/id/path/equals/data/components/bind/each/separator` 外，规则中的其他字段原样进入组件 `props`，因此 `title/text/alt/rows/options/action/copy/share` 等现有及后续通用属性无需新增引擎分支。
- `path`：从 `extract` 的结果中按 JSONPath 取值。数组默认逐项生成组件；`each: false` 时保留为一项，标量数组可用 `separator` 拼接为文本。空数组、空字符串和 `null` 不生成组件。
- `equals`：仅在 `path` 取值与指定字符串、数字、布尔值或空值匹配时显示，适合状态徽标和条件内容。
- `bind`：把任意组件属性绑定到 JSONPath，例如 `bind: { text: '$.name', src: '$.cover', value: '$.score' }`。路径相对于当前组件的数据项；写成 `{ path: '$.cover', default: '' }` 可提供缺省值。表格行、图表数据、选项等数组属性保持数组，不转成文本。
- `components`：声明嵌套子组件，子规则以当前数据项为根节点，可组合卡片、分栏、列表、图片、表格、链接和操作按钮。
- `data: true`：把该规则标记为实际结果。只有标记规则或其子孙规则产生内容时才视为有结果；静态标题和状态徽标不计入。没有实际内容时追加 `empty` 规则。
- 未显式设置 `text` 时，标量取值会成为文本；对象不会序列化成 JSON 冒充文本，需通过 `bind` 明确选择字段。`copy/share` 默认开启，可在每条规则中覆盖。
- 通用输出最多生成 2000 个节点，嵌套深度最多 32。插件可用工具的 `requiredComponents` 提前声明所需组件，供宿主做能力协商。

### Native 页面与动作

```js
async view({ toolId, page, state, values, result, task }) {
  return { title: '格式化', body: [
    { type: 'textarea', id: 'input', label: '输入文本', value: values.input || '' },
    { type: 'button', id: 'run', title: '开始', action: 'run' },
    result ? { type: 'code', id: 'output', text: result.text, copy: true } : { type: 'empty', title: '等待处理' }
  ] };
}

async action({ toolId, id, values, state, event, page }) {
  return { values, state: { ...state, done: true }, result: { text: '完成' },
    next: { action: 'poll', afterMs: 1000 }, effects: [{ type: 'copy', text: '完成' }] };
}
```

组件只包含 JSON 数据，不包含函数。布局：`column/row/card/list/grid/tabs/pager`；展示：`text/heading/code/json/markdown/html/image/table/badge/empty/progress`；输入：`textField/textarea/number/select/multiSelect/toggle/slider/date/file`；操作：`button/iconButton/link/copy/share/download/refresh`；结果：`diff/chart/audio/video/web`。

- 最多 2000 个节点、深度 32；ID 不重复，动作名为安全字符串。未知组件局部降级，非法 URL 和 HTML 主动内容被拒绝或清洗。
- `action` 可更新 `values/state/result/page`，`next` 表示有界轮询。动作串行执行；旧任务不得覆盖新工具；离开页面立即取消。
- Effect 仅允许 `toast/copy/share/download/open/navigate/back/pickFile/refresh/close`。Effect 是宿主命令，不是任意 UI 或系统调用。

### 文件、流与 Web 宿主

- `host.file.pick/readText/readBytes/stat/write`：只能使用系统选择器授予的句柄；句柄绑定插件和授权会话，读取与导出最多 20 MiB，文件名禁止路径穿越。
- `host.stream.openHttp/openWebSocket/next/send/close`：使用 `streamId + next` 拉取事件，不跨桥传回调。事件队列有界，单消息最多 64 KiB，总流量最多 8 MiB；页面关闭后句柄失效。
- `host.web.open/navigate/back/forward/reload/query/queryAll/click/fill/select/check/scroll/waitFor/extract/evaluate/screenshot/close`：操作当前插件的可见 Web 会话。
- 导航、iframe、子资源和下载遵循 `http`/`media` 白名单与 SSRF 检查；禁止文件 URL、弹窗和外部协议。网页不获得任意原生接口，网络观察只发送结构化摘要；读取网络事件需要 `webNetwork`。
- `host.tool.progress/isCancelled/share/download/open` 只更新任务状态或生成待校验 Effect。所有平台调用失败均使用标准 `E_*`，工具间不能访问彼此的文件、流、Cookie、历史或网页会话。

### OpenAPI / GraphQL / PWA 导入

- OpenAPI 3.x JSON/YAML 的 server、path、method、参数、requestBody 和响应转换为 Recipe；YAML 使用安全构造器，文档最多 8 MiB。
- GraphQL introspection 的 query/mutation 转换为参数化请求；选择集深度最多 4、每段最多 20 字段，mutation 设置 `confirmationRequired=true`。
- Web App Manifest 或普通 HTML 元数据生成 `mode: "web"` 的最小工具草稿。所有转换结果安装前重新通过目录、权限、Recipe 和完整性校验。
- 插件包沿用 `plugins` 同步段；`portable.toolItems` 同步收藏和最近排序。临时输入、历史正文、文件句柄、流连接和 Web 会话不备份、不同步，卸载时全部清理。

## 7. 只支持 idj1 格式

App 只接受本规范（idj1）的插件，不提供 FongMi / 影视TV（CatVod）兼容模式；manifest 里出现 `compat` 且不是 `idj1` 会被拒绝安装。老脚本需要按本规范改写（函数名和返回结构见上文）。苹果 CMS 采集站（`/api.php/provide/vod/`）不需要脚本：App 内置通用适配器，在「我的 → 插件 → 采集站」里填接口地址，或写进订阅列表的 `cms` 数组。

可从插件导入入口选择 TVBox JSON 配置。App 只映射 `sites` 里 `type: 1` 且 `api` 可规范化为公网 HTTPS 的站点到内置苹果 CMS 适配器，并逐个请求分类接口验证；单次最多处理 50 个站点。其它 type、无效/重复地址会跳过。`spider`/JAR、CatVod JavaScript、Python spider、直播规则和解析器不会下载或执行，也不因此获得兼容支持。映射后的 MacCMS API 仍受本应用安全检查及只播放直链 m3u8/mp4 的限制。

订阅列表格式：`{"name": "...", "plugins": [{"id","name","manifest","type","adult","version","description"}], "cms": [{"name","api","adult"}]}`，`manifest` 可以是相对订阅地址的路径。

## 8. 写完怎么自测

当前仓库不包含旧版 `harness/idj.mjs`、`idj-plugin.d.ts` 或通用插件动态测试 CLI。Android 视频/短剧插件的 fixture、Gradle 单测和 synthetic 插件测试命令见 [Android 视频插件对接指南 §6](./ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md)。其他插件类型应按对应平台的当前实现和测试编写夹具；不要把 Android 专项测试当作所有插件的通用 harness。
