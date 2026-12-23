# i短剧 Android 独立版 (iDuanJu Android)

> 本仓库是一个完全免费、开源的项目，禁止任何形式的付费分发 / 售卖，请勿上当受骗。
> 本项目以 **GPL-3.0** 协议发布：任何使用、修改、衍生本项目代码的作品，都必须同样以 GPL-3.0 开源并公开完整源代码。

## 这是什么

本仓库是上游 [my-name-is-alan/iDuanJu](https://github.com/my-name-is-alan/iDuanJu) 的 **Android fork（独立版）**，只维护 Android 版。其他平台不在本仓库的审查、测试和发版范围内。

**i短剧 Android** 是一款面向 **Android（8.0+，手机 / 平板）** 的播放与阅读框架。

> [!IMPORTANT]
> **App 本身只是一个空壳，不内置任何片源、书源、漫画源或频道，也不附带任何插件。**
> 首次打开只有「首页」「我的」两个页面；只有当你自行导入对应的插件、订阅或配置后，相应的板块和功能才会出现。

| 你导入的内容 | 出现的功能 |
| --- | --- |
| 视频 / 短剧插件（`.idjplugin`）、苹果 CMS 采集站 | 首页对应站点板块、搜索来源、详情页与播放器 |
| 漫画插件（`.idjplugin`） | 首页「漫画」板块、条漫阅读 |
| TVBox 配置（单仓 / 多仓） | 底栏「TVBox」页（点播 + 直播） |
| 本地 `TXT` / `EPUB`、阅读（Legado）书源 | 首页「小说」板块、听书与视频书 |
| Telegram 公开频道 | 首页「频道」板块 |

## 核心能力

- **插件系统（idj1）**
  - 单文件 JS 插件，运行在 QuickJS 沙箱中；Android 视频媒体 URL 不按 host/IP 类别过滤，仍保留 HTTPS、URL 凭证与标准端口校验；Android `cookieShare` 只按显式规则在 HTTPS 请求中转发；脚本安装时固定 SHA-256，可选 Ed25519 作者签名。
  - 支持 `video` / `shortdrama` / `comic` / `live` 四类插件，支持订阅列表、手动粘贴、链接导入与 M3U 频道列表转换。
  - 插件规范见 [`docs/plugins/SPEC_ZH.md`](docs/plugins/SPEC_ZH.md)。
  - Android 视频插件的当前字段、双轨 DASH、相关推荐、进度上报与测试方法见 [Android 视频插件对接指南](docs/plugins/ANDROID-VIDEO-PLUGIN-GUIDE_ZH.md)。
- **Android 视频插件新能力**（并入对接指南，要点如下，字段与校验以指南为准）
  - **通用双轨 DASH 与回退**：`play()` 返回的 `format: "dash"` 项用 `dash.video` + `dash.audio` 双轨描述（各自的 `url`、`backupUrls`、`mimeType`、`codecs`、`bandwidth`、`initializationRange` / `indexRange`，视频轨另需 `width` / `height` / `frameRate`）；`backupUrls` 最多 20 个候选。结构化 DASH 项可不带顶层 `url`。同一 `play()` 里其余合格的 MP4/HLS 项保留作回退，无效 DASH 不拖垮整组流。轨道地址须为绝对 HTTPS、无 URL 凭据、无 fragment，端口只能省略或为 443。
  - **详情页相关推荐**：视频 `detail()` 可增加 `recommendations`（与二级列表 `mode: "list"`、多季关系 `relatedSeries` 是不同字段）；推荐项可用 `cover`、`author` / `actors`、`remarks`、`tags`、`playCount`、`followCount`、`episodeCount`、`isNew`、`rank` 等字段，宿主最多读取 40 个并去重、去掉当前条目，点击走同一插件的 `detail`。推荐失败不影响主体详情。
  - **首页看板布局**：`categories` 同一 `group` 的多个看板渲染为首页分区货架并带「查看更多」；只有一个看板的组渲染为大图加纵向网格、滚到近尾自动加载下一页；无 `group` 的经典式插件不受影响。字段与兼容说明见指南第 2A 节。
  - **账号观看进度上报**：可选能力 `accountReportProgress` 只在真实播放累计达标后触发（累计至少 1 秒、按真实播放 tick 记录、非强制上报 30 秒节流，暂停/退出可最终 flush 但不能绕过最低门槛）。当前 Android 路径限定 Bilibili UGC 插件（`permissions.login: true` 且声明该能力），PGC（番剧/影视）不支持；返回 `{ ok: false }` 表示未同步。本地历史与云端上报分开，上报失败不丢本地进度。
  - **错误与日志**：用 `host.error('E_PARSE' | 'E_UNSUPPORTED' | 'E_LOGIN_REQUIRED' | 'E_HTTP' | 'E_NETWORK' | 'E_TIMEOUT' | 'E_RATE_LIMIT', …)` 表达失败，不要吞错返回空列表伪装无内容。`host.log` 不会自动脱敏（截断到 500 字符、每插件保留最近 200 条），签名 URL、query、Cookie、CSRF 等不得写入日志。
  - **测试方法**：本仓库不包含旧版 `harness/idj.mjs` 通用测试 CLI；Android 视频/短剧插件的离线 fixture、Gradle 单测与 synthetic 插件测试见指南第 6 节，不要把 Android 专项测试当作所有插件类型的通用 harness。
- **TVBox 配置**：CMS、T4、JS（drpy / CatVod）、Python、JAR 站点，解析、嗅探、弹幕、字幕、直播与 EPG / 回看；点播与直播共用统一的详情页和播放器，JAR 在 Android 本机运行。
- **小说与有声阅读**：本地 `TXT` / `EPUB` 导入与阅读书源规则，仿真 / 平滑翻页、滚动阅读、字体与主题切换、离线缓存、听书朗读与视频书播放。
- **漫画阅读**：条漫沉浸阅读、横向翻页、章节连续加载、阅读进度与收藏。
- **精细化播放体验**
  - **手势与交互**：单击显隐控制栏、双击快进 / 快退、长按临时倍速、左右侧滑动调节亮度与音量、双指捏合切换适应 / 铺满。
  - **实用工具**：系统画中画（PiP）、自动连播、倍速与画面比例记忆、定时关闭、弹幕样式调节、音轨与字幕切换、收藏与断点续播。
  - **GPU 画质增强**：实时锐化（关闭 / 标准 / 强效）。
- **多季合并浏览**：同一剧多季在详情页顶部切换选季、页内切季不跳页；观看历史同源同剧只显示最新看的一季，但每季进度按季保留，切回任意一季仍恢复该季进度。
- **设备与外观适配**：Android 手机 / 平板（大屏双栏、横屏侧边选集抽屉），深色 / 浅色自适应。

## 播放内核（Android）

- **Android（8.0+）**：**Media3 ExoPlayer** + FFmpeg 音频扩展解码器 + OpenGL ES CAS 实时锐化着色器。
- 第三方开源组件许可全文见 App 内「开源许可」及 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

## 下载独立版

请前往本仓库的 [Releases 页面](https://github.com/gangxiaoji/iDuanJu/releases) 下载（在 Assets 中选择，不要下载 Source code）：

- **Android**：已签名 APK（位于对应版本的 `v*-android` Release，唯一资产形如 `iDuanJu-<版本号>-android.apk`）。Release 标题为「i短剧 独立版 Android <版本号>」，支持应用内检查更新与同包名、同签名覆盖安装。

安装后请在「我的 → 插件 / TVBox 配置 / 小说 / Telegram 频道」中导入你自己的内容。**本仓库与 Releases 均不提供任何插件或源。**

## 构建与发版（维护者）

- 本仓库只构建 Android 独立版（`-Pidj.independentApp=true`，包名 `app.iduanju.legadoport`）。
- 在临时修复分支（`fix/**`）或功能分支（`feature/**`）上修改，推送后 GitHub Actions 只跑单元测试（`:core:test :app:testDebugUnitTest`），不打包 APK。
- 测试通过后合回 `main`，再从 `main` 打 tag `v<版本号>-android`：Actions 只构建签名 APK、校验包名/版本/签名指纹并发布 Release，不重复跑测试（同一提交已在分支上测过）；同一提交只跑一遍，不在分支和主分支各跑一遍。
- 签名材料不入仓库，放在 GitHub Secrets（`IDUANJU_INDEPENDENT_KEYSTORE_BASE64`、`IDUANJU_INDEPENDENT_KEYSTORE_PASSWORD`），仓库外另有备份。
- 本地等价命令（需 JDK 21、Android SDK 35、Python 3.11 与签名环境变量）：

```bash
cd android
./gradlew :core:test :app:testDebugUnitTest -Pidj.python=true -Pidj.independentApp=true
./gradlew :app:assembleRelease -Pidj.python=true -Pidj.independentApp=true
```

## 问题反馈

使用问题与反馈请在本仓库提 [GitHub Issue](https://github.com/gangxiaoji/iDuanJu/issues)。

## 免责声明

- 本项目是一个通用的播放与阅读框架，仅供个人学习与技术研究使用，**不内置、不提供、不存储、不分发**任何视频、音频、图片、小说、漫画内容，也不提供任何插件、片源或书源。
- 通过插件、订阅或配置导入的一切内容均由使用者自行选择和负责，与本项目及作者无关。
- 所有内容版权归原站点和权利人所有。使用时请遵守相关服务条款及你所在地的法律法规，由此产生的一切后果由使用者自行承担。
- 如有权利人认为项目存在侵权问题，请提 Issue 联系处理。

## 许可证

[GPL-3.0](LICENSE)。第三方组件及其许可见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

**禁止付费分发**：本项目是免费软件，作者不授权任何人以收费方式出售、分发本 App 或其代码。任何衍生作品都必须以 GPL-3.0 公开源代码。
