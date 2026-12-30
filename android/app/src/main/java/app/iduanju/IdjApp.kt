package app.iduanju

import android.app.Application
import app.iduanju.core.hongguo.HGPlayerDevice
import app.iduanju.core.hongguo.HongguoClient
import app.iduanju.data.LibraryStore
import app.iduanju.data.SettingsStore
import app.iduanju.data.ChaseStore
import app.iduanju.ui.home.HomeAdultAccess

class IdjApp : Application(), coil.ImageLoaderFactory {
    lateinit var settings: SettingsStore
        private set
    /** 用户可配置的内容过滤词表（我的 → 内容过滤词表）；启动时把保存的词推入 core 过滤器。 */
    lateinit var contentFilter: app.iduanju.data.ContentFilterStore
        private set
    lateinit var hongguo: HongguoClient
        private set
    lateinit var hgWebAccount: app.iduanju.data.HongguoWebAccount
        private set
    lateinit var library: LibraryStore
        private set
    lateinit var chase: ChaseStore
        private set
    lateinit var cms: app.iduanju.data.CMSStore
    lateinit var tvbox: app.iduanju.tvbox.TVBoxStore
        private set
    lateinit var plugins: app.iduanju.plugin.PluginStore
        private set
    lateinit var pluginAccounts: app.iduanju.plugin.PluginAccountManager
        private set
    lateinit var tdlib: app.iduanju.tg.TDLibService
        private set
    lateinit var tg: app.iduanju.tg.TGStore
        private set
    lateinit var manga: app.iduanju.manga.MangaStore
        private set
    lateinit var huangguo: app.iduanju.core.huangguo.HuangguoClient
        private set
    lateinit var updater: app.iduanju.update.AppUpdater
        private set
    lateinit var webdav: app.iduanju.data.WebDAVSync
        private set
    lateinit var musicStore: app.iduanju.music.MusicStore
        private set
    lateinit var lxMusicStore: app.iduanju.music.LXMusicSourceStore
        private set
    lateinit var musicFreeStore: app.iduanju.music.MusicFreePluginStore
        private set
    lateinit var musicPlayer: app.iduanju.music.MusicPlayerController
        private set
    val toolStore by lazy { app.iduanju.tool.ToolStore(this) }
    val toolFiles by lazy { app.iduanju.tool.ToolFileBridge(this) }
    val toolStreams by lazy { app.iduanju.tool.ToolStreamBridge() }

    /** Covers: 黄果 CDNs obfuscate images (AES / XOR) — decoded in an OkHttp interceptor; TVBox covers carry request headers. */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient {
            okhttp3.OkHttpClient.Builder().addInterceptor(app.iduanju.huangguo.CoverDecryptInterceptor)
                .dns(app.iduanju.tvbox.TVBoxPictureGuard).addNetworkInterceptor(app.iduanju.tvbox.TVBoxPictureGuard).build()
        }
        .components {
            add(app.iduanju.tvbox.TVBoxPictureInterceptor)
            add(app.iduanju.plugin.PluginImageFetcher.Factory())
            add(app.iduanju.tg.TDLibImageFetcher.Factory())
        }
        .crossfade(true).build()

    override fun onCreate() {
        super.onCreate()
        instance = this
        app.iduanju.ui.components.GlassRenderSafety.init(this)
        app.iduanju.ui.components.StartupCrashLog.install(this)
        settings = SettingsStore(this)
        // 桌面启动图标：把已保存的选择同步到启动器别名状态（与清单默认一致时不动）。
        runCatching { app.iduanju.data.AppIconPref.applyStoredOnStartup(this) }
        app.iduanju.core.plugin.PluginHost.toolCapabilityBridge = app.iduanju.tool.ToolHostBridge::handle
        contentFilter = app.iduanju.data.ContentFilterStore(this).also { it.apply() }
        app.iduanju.core.novel.NovelSources.configureStorage(filesDir)
        HGPlayerDevice.storageDir = filesDir
        app.iduanju.core.hongguo.HGNet.playerUsesSystemProxy = settings.playerUsesSystemProxy
        HGPlayerDevice.overrideProvider = {
            settings.playerDeviceOverride()?.let { it }
        }
        hongguo = HongguoClient(filesDir)
        hgWebAccount = app.iduanju.data.HongguoWebAccount(this)
        app.iduanju.core.hls.HLSAdFilter.enabled = getSharedPreferences("idj", MODE_PRIVATE).getBoolean("stv.hls.adstrip", true)
        library = LibraryStore(this)
        chase = ChaseStore(this)
        // Repair stock history rows misattributed by older builds before any playback
        // write rewrites them: resolve each row to its unique confirmed owning folder.
        // Locked at startup, so adult partitions stay unloaded here; ordinary rows
        // owned by an adult folder are sealed into that partition internally.
        runCatching { library.repairMisattributedHistoryRows(settings.homeFolders, adultUnlocked = false) }
        // Folder ownership changes mid-session must re-run the same repair right away
        // (by current gate state), or history recorded before a source joined an adult
        // folder stays visible until the next cold start. Locked runs never load adult
        // partitions; ordinary rows owned by an adult folder are sealed internally.
        settings.onHomeFoldersChanged = {
            runCatching {
                library.repairMisattributedHistoryRows(
                    settings.homeFolders,
                    adultUnlocked = HomeAdultAccess.state.unlocked,
                )
            }
        }
        // Offline-download tasks persist across restarts; finished files rejoin the
        // player's lookup so downloaded episodes play without a network round trip.
        runCatching { app.iduanju.data.VideoDownloadStore.init(this) }
        cms = app.iduanju.data.CMSStore(this)
        tvbox = app.iduanju.tvbox.TVBoxStore(this)
        plugins = app.iduanju.plugin.PluginStore(this)
        // After PluginStore exists: cover backfill unwraps idjimg:// covers, gated on
        // the owning plugin being enabled — running it before PluginStore was
        // initialized made every plugin cover look disallowed and skipped it, while
        // plain https covers (no plugin gate) still persisted.
        runCatching { app.iduanju.ui.player.VideoDownloads.registerCompletedAll(this) }
        runCatching { app.iduanju.ui.player.VideoDownloads.ensureNetworkCoverBackfill(this) }
        pluginAccounts = app.iduanju.plugin.PluginAccountManager(this)
        tdlib = app.iduanju.tg.TDLibService(this)
        tdlib.bootstrapAsync()
        tg = app.iduanju.tg.TGStore(this)
        manga = app.iduanju.manga.MangaStore(this)
        huangguo = app.iduanju.core.huangguo.HuangguoClient(filesDir, app.iduanju.huangguo.PrefsMap(this), app.iduanju.huangguo.WebViewCookieJar)
        app.iduanju.core.hls.HLSAdFilter.enabled = settings.adStripEnabled
        updater = app.iduanju.update.AppUpdater(this)
        webdav = app.iduanju.data.WebDAVSync(this)
        app.iduanju.music.AppAudioArbiter.init(this)
        musicStore = app.iduanju.music.MusicStore(this)
        lxMusicStore = app.iduanju.music.LXMusicSourceStore(this)
        musicFreeStore = app.iduanju.music.MusicFreePluginStore(this)
        musicPlayer = app.iduanju.music.MusicPlayerController(this, musicStore)
        // idj1 novel plugins: core engine asks the app for a plugin instance; the reader's progress writes push
        // to the site's official bookshelf through the shared PluginAccountManager (SPEC_ZH §6.6).
        app.iduanju.core.plugin.PluginNovelBridge.resolver = { id ->
            runCatching { plugins.novel(id) }.getOrNull()
        }
        app.iduanju.core.novel.NovelSources.onChapterLoaded = { sourceId, bookId, chapterIndex, chapterId ->
            app.iduanju.core.plugin.PluginNovelSource.pluginIdOf(sourceId)?.let { pid ->
                pluginAccounts.notePluginChapter(pid, bookId, chapterIndex, chapterId)
            }
        }
        app.iduanju.core.novel.NovelSources.onProgress = { sourceId, bookId, chapterIndex, _ ->
            app.iduanju.core.plugin.PluginNovelSource.pluginIdOf(sourceId)?.let { pid ->
                pluginAccounts.reportNovelProgressAsync(pid, bookId, chapterIndex)
            }
        }
        app.iduanju.core.novel.LegadoWebView.backstage = app.iduanju.novel.AndroidBackstageWebView(this)
        app.iduanju.core.novel.LegadoCookies.bridge = object : app.iduanju.core.novel.LegadoCookies.PlatformBridge {
            override fun getCookies(url: String): String? = runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()
            override fun setCookie(url: String, cookieHeader: String) {
                runCatching {
                    val cm = android.webkit.CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setCookie(url, cookieHeader)
                    cm.flush()
                }
            }
            override fun removeCookiesForDomain(url: String) {
                runCatching {
                    val cm = android.webkit.CookieManager.getInstance()
                    val existing = cm.getCookie(url) ?: return
                    for (part in existing.split(';')) {
                        val name = part.substringBefore('=').trim()
                        if (name.isNotEmpty()) cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                    cm.flush()
                }
            }
        }
    }

    companion object {
        lateinit var instance: IdjApp
            private set
    }
}
