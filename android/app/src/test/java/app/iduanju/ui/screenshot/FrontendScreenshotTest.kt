package app.iduanju.ui.screenshot

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.core.hongguo.HGPage
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.data.Catalog
import app.iduanju.data.WatchProgress
import app.iduanju.ui.category.PosterCell
import app.iduanju.ui.category.RankRow
import app.iduanju.ui.category.DiscoverWheel
import app.iduanju.ui.components.GlassStyle
import app.iduanju.ui.components.GlassStylePref
import app.iduanju.ui.components.LayoutMetrics
import app.iduanju.ui.components.LocalLayoutMetrics
import app.iduanju.ui.detail.DetailPosterHero
import app.iduanju.ui.detail.EpisodeGroups
import app.iduanju.ui.detail.EpisodeRangeTabRow
import app.iduanju.ui.detail.DetailScreen
import app.iduanju.ui.home.ContinueRow
import app.iduanju.ui.home.FeedGrid
import app.iduanju.ui.home.fullBleedWidth
import app.iduanju.ui.home.PosterHero
import app.iduanju.ui.home.BoardCache
import app.iduanju.ui.home.BoardSpec
import app.iduanju.ui.home.HomePageKind
import app.iduanju.ui.home.HomePageRef
import app.iduanju.ui.home.HomeScreen
import app.iduanju.ui.home.HomeAdultAccess
import app.iduanju.ui.home.HomeSourceSelectorSheetContent
import app.iduanju.ui.home.ChannelSheetContent
import app.iduanju.ui.home.LocalHomeHeaderHeight
import app.iduanju.ui.home.HomeTopEntry
import app.iduanju.ui.home.HomeUpdateSheetContent
import app.iduanju.ui.home.UpdateIgnoreChoicePanel
import app.iduanju.update.PluginUpdateItem
import app.iduanju.update.UpdateHubLogic
import app.iduanju.update.UpdateHubSnapshot
import app.iduanju.update.UpdateIgnores
import app.iduanju.ui.home.PluginEditorialCache
import app.iduanju.core.cms.CMSCategory
import app.iduanju.core.hongguo.HGRankGenre
import app.iduanju.core.hongguo.HGRankSub
import app.iduanju.data.HomeFolder
import app.iduanju.plugin.PluginStore
import app.iduanju.data.DownloadParallelPrefs
import app.iduanju.data.ChaseLogic
import app.iduanju.data.ChaseSuggestion
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadStore
import app.iduanju.data.VideoDownloadTask
import app.iduanju.ui.downloads.DownloadEpisodeSheetContent
import app.iduanju.ui.downloads.DownloadSeriesDeleteConfirmContent
import app.iduanju.ui.downloads.groupDownloadTasks
import app.iduanju.ui.downloads.DownloadsScreen
import app.iduanju.ui.downloads.downloadSeriesKeyForSid
import app.iduanju.ui.category.BoardScreen
import app.iduanju.ui.category.CategoryScreen
import app.iduanju.ui.components.ymDockSurface
import app.iduanju.ui.components.PosterSkeleton
import app.iduanju.ui.components.SheetShape
import app.iduanju.ui.components.SkeletonBlock
import app.iduanju.ui.components.overlaySurface
import app.iduanju.ui.library.LibraryListScreen
import app.iduanju.ui.profile.ContentFilterScreen
import app.iduanju.ui.profile.CrashLogScreen
import app.iduanju.ui.profile.LicensesScreen
import app.iduanju.ui.profile.PluginsScreen
import app.iduanju.ui.profile.ProfileScreen
import app.iduanju.ui.downloads.DownloadSettingsGroup
import app.iduanju.ui.profile.SourcesScreen
import app.iduanju.ui.search.SearchScreen
import app.iduanju.ui.search.HotCarousel
import app.iduanju.ui.search.HotCache
import app.iduanju.ui.search.clearSearchHotCache
import app.iduanju.core.tool.ToolDescriptor
import app.iduanju.core.tool.ToolMode
import app.iduanju.ui.tool.ToolEntry
import app.iduanju.ui.tool.ToolLibraryContent
import app.iduanju.ui.tool.ToolLibraryScreen
import app.iduanju.music.MusicHomePage
import app.iduanju.novel.NovelScreen
import app.iduanju.ui.theme.IdjTheme
import app.iduanju.ui.theme.IdjThemeColors
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Visual-regression renders for the whole-app frontend refactor (1.0.95).
 *
 * These tests do not assert pixels against golden files: they render the real
 * composables with fake poster files at a phone size (411dp wide) in light and
 * dark themes and write PNGs under `build/screenshot-tests/`. CI uploads them
 * as an artifact so a human/agent can actually look at every page shape the
 * boss rejected on 1.0.94 (hard white seam under the detail hero, colour
 * block, rating row overflowing the right edge, inset home banner, dashed
 * continue cards, missing ranking numerals) before any release claims it.
 *
 * Poster art is generated locally (gradient + shapes, no network): a light
 * pink poster and a dark earth poster, mirroring the two boss screenshots.
 * Detail sampling reads the same files through Coil, so the dynamic
 * foreground palette on the hero is exercised for real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrontendScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    // --- fake posters -------------------------------------------------------

    private fun posterUri(name: String, topHex: String, bottomHex: String, accentHex: String): String {
        val dir = File(IdjApp.instance.cacheDir, "shot-posters").apply { mkdirs() }
        val file = File(dir, "$name.png")
        if (!file.exists()) {
            val bmp = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, 400f,
                    AndroidColor.parseColor(topHex), AndroidColor.parseColor(bottomHex),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, 300f, 400f, paint)
            val shapes = Paint().apply { color = AndroidColor.parseColor(accentHex); isAntiAlias = true }
            // A "figure" block + circle so the crop is not a flat field. No
            // full-width horizontal strip: its hard edge read as a fake
            // gradient band at the hero foot in captures (the 1.0.97 review
            // mistook that strip for a product contour line).
            shapes.alpha = 140
            canvas.drawCircle(190f, 120f, 46f, shapes)
            shapes.alpha = 200
            canvas.drawColor(AndroidColor.TRANSPARENT)
            canvas.drawRect(96f, 150f, 204f, 400f, shapes)
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        return Uri.fromFile(file).toString()
    }

    private fun pinkPoster() = posterUri("pink", "#EBC9CD", "#D69AA1", "#B97A85")
    private fun earthPoster() = posterUri("earth", "#6B5638", "#33271A", "#241A10")
    private fun redPoster() = posterUri("red", "#7A2E2E", "#2A1214", "#4A1C1C")
    private fun bluePoster() = posterUri("blue", "#3E5C76", "#16222E", "#2A3F52")
    private fun magentaPoster(): String {
        val dir = File(IdjApp.instance.cacheDir, "shot-posters").apply { mkdirs() }
        val file = File(dir, "magenta.png")
        if (!file.exists()) {
            val bmp = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(AndroidColor.parseColor("#FF00FF"))
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        return Uri.fromFile(file).toString()
    }

    // --- capture ------------------------------------------------------------

    /**
     * Finds the compose host view by class name (the type itself is internal
     * in Compose 1.9.4, so tests cannot reference it directly; CI run
     * 51700532081 failed to compile for exactly that reason).
     */
    private fun composeView(): View? {
        fun find(v: View): View? {
            if (v.javaClass.simpleName == "AndroidComposeView" && v.width > 0) return v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    find(v.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        return hostDecorView()?.let { find(it) }
    }

    /**
     * The decor view of the activity the compose rule launched. Neither
     * `composeRule.activity` (unresolved under createComposeRule() in
     * Compose 1.9.4, CI 51701164099) nor the internal AndroidComposeView type
     * is visible to tests, so locate the activity reflectively: first a
     * getActivity() getter, then the scenario rule's onActivity callback.
     */
    private fun hostDecorView(): View? {
        fun declaredFieldOwner(cls: Class<*>?): Class<*>? {
            var c = cls
            while (c != null) {
                if (runCatching { c.getDeclaredField("activityRule") }.isSuccess) return c
                c = c.superclass
            }
            return null
        }
        val byGetter = runCatching {
            composeRule.javaClass.getMethod("getActivity").invoke(composeRule)
        }.getOrNull()
        if (byGetter is Activity) return byGetter.window?.decorView
        val owner = declaredFieldOwner(composeRule.javaClass) ?: return null
        val field = owner.getDeclaredField("activityRule").apply { isAccessible = true }
        val scenarioRule = field.get(composeRule) ?: return null
        val scenario = runCatching {
            scenarioRule.javaClass.getMethod("getActivityScenario").invoke(scenarioRule)
        }.getOrNull() ?: return null
        var act: Activity? = null
        runCatching {
            scenario.javaClass
                .getMethod("onActivity", java.util.function.Consumer::class.java)
                .invoke(scenario, java.util.function.Consumer<Activity> { act = it })
        }
        return act?.window?.decorView
    }

    /**
     * Renders [content] at phone width and writes `<name>.png` under
     * `build/screenshot-tests/`.
     *
     * Capture deliberately avoids semantics capture (`onRoot().captureToImage()`):
     * under Robolectric it burns the whole screen wait on semantics-root idle
     * (ComposeTimeoutException, 5/5 screenshots failed in CI 51699006941 while
     * every other test passed). Instead this draws the compose host view
     * straight onto a Bitmap and polls until the poster area (top strip, well
     * above the hero foot) no longer has the page-ground colour, i.e. Coil has
     * decoded the fake poster and drawn it. [bgArgb] is the page ground both
     * themes resolve to for the check; the last draw error is reported in the
     * assertion so a timeout names the underlying cause instead of a bare
     * "no frame".
     */
    private fun capture(name: String, dark: Boolean, bgArgb: Int, dockTab: Int = -1, scrollUpSwipes: Int = 0, swipeStepFraction: Float = 0.035f, heroDragFraction: Float = 0f, groupDragFraction: Float = 0f, widthDp: Int = 411, heightDp: Int = 891, content: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            IdjTheme(dark = dark) {
                CompositionLocalProvider(
                    LocalLayoutMetrics provides LayoutMetrics(widthDp = widthDp, heightDp = heightDp, smallestWidthDp = widthDp),
                ) {
                    val c = IdjThemeColors
                    Column(Modifier.fillMaxSize().background(c.bg)) {
                        // Replica status strip: real devices draw the hero under a
                        // transparent status bar; Robolectric has no insets, so an
                        // opaque strip keeps the whole-page framing honest and the
                        // header from colliding with the replica top.
                        Row(
                            Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("10:07", color = c.text, fontSize = 12.sp)
                            Text("5G  95", color = c.secondary, fontSize = 11.sp)
                        }
                        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
                        if (dockTab >= 0) DockReplica(dockTab)
                    }
                }
            }
        }
        var latest: Bitmap? = null
        var lastError: String? = null
        var ready = false
        var swipesLeft = scrollUpSwipes
        var dragDone = false
        var prevSignature: List<Int>? = null
        var stablePolls = 0
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline && !ready) {
            repeat(3) { runCatching { composeRule.mainClock.advanceTimeByFrame() } }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val view = composeView()
            if (view == null || view.width <= 0 || view.height <= 0) {
                lastError = "no laid-out compose host view"
                Thread.sleep(150)
                continue
            }
            runCatching {
                val candidate = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(candidate)
                view.draw(canvas)
                candidate
            }.onSuccess { candidate ->
                if (candidate.width > 0 && candidate.height > 0) {
                    // Poster probe below the top status scrim (the old 14%
                    // point matched the scrim gradient before Coil decoded,
                    // so light-theme captures showed a blank poster area).
                    val px = candidate.getPixel(
                        candidate.width / 2,
                        (candidate.height * 0.30f).toInt().coerceIn(0, candidate.height - 1),
                    )
                    val diff = kotlin.math.abs(AndroidColor.red(px) - AndroidColor.red(bgArgb)) +
                        kotlin.math.abs(AndroidColor.green(px) - AndroidColor.green(bgArgb)) +
                        kotlin.math.abs(AndroidColor.blue(px) - AndroidColor.blue(bgArgb))
                    // Settle probe: a grid signature must stop changing for
                    // several polls (Coil finishing later posters, text
                    // layout) before the frame counts as the final render.
                    val signature = ArrayList<Int>()
                    for (fy in 0..8) {
                        for (fx in 0..4) {
                            signature += candidate.getPixel(
                                (candidate.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, candidate.width - 1),
                                (candidate.height * (0.05f + fy * 0.11f)).toInt().coerceIn(0, candidate.height - 1),
                            )
                        }
                    }
                    if (signature == prevSignature) stablePolls++ else { stablePolls = 0; prevSignature = signature }
                    latest?.recycle()
                    latest = candidate
                    val needsDrag = heroDragFraction > 0f || groupDragFraction > 0f
                    if (!dragDone && needsDrag && stablePolls >= 3 && diff > 30) {
                        // Held mid-transition scene (boss 1.0.98 verdict): drag
                        // most of a page width and hold without ACTION_UP, so
                        // the capture judges the transition state itself.
                        val w = view.width.toFloat()
                        val h = view.height.toFloat()
                        val frac = if (heroDragFraction > 0f) heroDragFraction else groupDragFraction
                        val startY = if (heroDragFraction > 0f) h * 0.30f else h * 0.60f
                        val startX = w * 0.85f
                        val downT = SystemClock.uptimeMillis()
                        view.dispatchTouchEvent(MotionEvent.obtain(downT, downT, MotionEvent.ACTION_DOWN, startX, startY, 0))
                        for (step in 1..24) {
                            view.dispatchTouchEvent(MotionEvent.obtain(downT, downT + step * 16L, MotionEvent.ACTION_MOVE, startX - frac * w * step / 24f, startY, 0))
                        }
                        dragDone = true
                        stablePolls = 0
                        prevSignature = null
                    } else if (dragDone && stablePolls >= 2) {
                        ready = true
                    } else if (stablePolls >= 3 && swipesLeft > 0 && (diff > 30 || stablePolls >= 6)) {
                        // Scrolled-state scene: dispatch one synthetic upward
                        // swipe on the compose host, then keep polling until
                        // the scrolled frame itself settles.
                        val w = view.width.toFloat()
                        val h = view.height.toFloat()
                        val downT = SystemClock.uptimeMillis()
                        view.dispatchTouchEvent(MotionEvent.obtain(downT, downT, MotionEvent.ACTION_DOWN, w / 2f, h * 0.78f, 0))
                        for (step in 1..12) {
                            view.dispatchTouchEvent(MotionEvent.obtain(downT, downT + step * 16L, MotionEvent.ACTION_MOVE, w / 2f, h * 0.78f - step * h * swipeStepFraction, 0))
                        }
                        view.dispatchTouchEvent(MotionEvent.obtain(downT, downT + 13 * 16L, MotionEvent.ACTION_UP, w / 2f, h * 0.78f - 12 * h * swipeStepFraction, 0))
                        swipesLeft--
                        stablePolls = 0
                        prevSignature = null
                    } else if (!needsDrag && stablePolls >= 3 && swipesLeft == 0 && (diff > 30 || stablePolls >= 8)) ready = true
                } else {
                    candidate.recycle()
                }
            }.onFailure { lastError = "${it::class.simpleName}: ${it.message}" }
            if (!ready) Thread.sleep(150)
        }
        // Settle frame-driven animations (dsPinned fade, collapse transforms)
        // to their steady state before the final draw: the readiness loop can
        // freeze mid-fade because slow pixel drift still looks stable on the
        // coarse probe grid, which left a ghost of hero text behind the
        // pinned header in scrolled captures. Advancing the manual clock far
        // past any fade duration and redrawing matches the real-device
        // steady state a user scrolling and resting would see.
        runCatching {
            repeat(90) { composeRule.mainClock.advanceTimeByFrame() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val view = composeView()
            if (view != null && view.width > 0 && view.height > 0) {
                val settled = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(settled))
                latest?.recycle()
                latest = settled
            }
        }
        val bmp = latest
        assertNotNull("no frame captured for $name (lastError=$lastError)", bmp)
        val outDir = File(System.getProperty("user.dir"), "build/screenshot-tests").apply { mkdirs() }
        val out = File(outDir, "$name.png")
        FileOutputStream(out).use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT ${out.absolutePath} ${bmp!!.width}x${bmp.height} bytes=${out.length()}")
        assertTrue("screenshot $name suspiciously small: ${out.length()}", out.length() > 8_192)
        bmp.recycle()
    }

    // --- detail scenes ------------------------------------------------------

    @Composable
    private fun detailScene(
        dark: Boolean,
        poster: String,
        title: String,
        rating: Double,
        ratingCount: String,
        hotText: String,
        favoriteCount: Long,
        synopsis: String,
        playTitle: String = "继续第 1 集",
        canSwitchSource: Boolean = false,
        heroFullBleed: Boolean = true,
    ) {
        val d = HGSeriesDetail(
            seriesId = "shot-detail",
            title = title,
            cover = poster,
            desc = synopsis,
            totalEps = 73,
            rating = rating,
            ratingCount = ratingCount,
            hotText = hotText,
            favoriteCount = favoriteCount,
            episodeLabel = "全 73 集",
            author = "源源滚滚",
            source = "wabi红果",
            tags = listOf("爱情", "都市爱情", "故人重逢"),
        )
        val eps = (1..3).map { HGEpisode(it, "vid$it") }
        val c = IdjThemeColors
        // Single scrolling root: capture()'s Box stacks multiple roots on top
        // of each other, which drew the synopsis over the poster (CI
        // 51709837324 shots) instead of below the hero as on device.
        Column(Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState())) {
            DetailPosterHero(
                d = d,
                sid = "shot-detail",
                startEp = 0,
                eps = eps,
                playTitle = playTitle,
                resumeFraction = 0f,
                canSwitchSource = canSwitchSource,
                onSwitchSource = {},
                onPlay = { _, _ -> },
                showActions = true,
                // Full-bleed phone hero returns before the action row (phone
                // actions live in DetailBody); the non-full-bleed hero draws
                // the same two-row play pill + icon row, so these scenes use
                // it to actually capture the row on screen.
                topInset = heroFullBleed,
                horizontalPadding = 20.dp,
            )
            // Body below the hero on the plain page ground: the hero melt must end
            // exactly here with no tinted rectangle continuing under the synopsis.
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text(synopsis, color = c.text, fontSize = 15.sp, lineHeight = 23.sp)
            }
        }
    }

    @Test
    fun detailPinkPosterLightTheme() {
        capture("detail-pink-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            detailScene(
                dark = false,
                poster = pinkPoster(),
                title = "心野",
                rating = 8.4, ratingCount = "2163", hotText = "4830 万热度", favoriteCount = 320_000,
                synopsis = "体育新闻主播沈西柠撞破未婚夫不可告人秘密失望离开，失意之时遇梁行野，第二天仓皇逃离。不料对方竟是闺蜜多年未见的梁行野，一次意外让两个人的命运纠缠在一起。",
            )
        }
    }

    @Test
    fun detailDarkPosterLightThemeLongTitle() {
        capture("detail-earth-light-longtitle", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            detailScene(
                dark = false,
                poster = earthPoster(),
                title = "凡人百世书第十一季·萧玄辰为母寻亲终章",
                rating = 9.6, ratingCount = "13017", hotText = "6850 万热度", favoriteCount = 89_700_000,
                synopsis = "英雄家的柴房里，萧小凤把儿子石娃一点点喂大；守墓的严威带着孙女严宁，教他信义与担当。觉醒石猿血脉后，萧玄辰为母亲查找旧事，一路翻山越岭。",
            )
        }
    }

    @Test
    fun detailDarkPosterDarkTheme() {
        capture("detail-earth-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            detailScene(
                dark = true,
                poster = earthPoster(),
                title = "走了二十年，我翻过那座山",
                rating = 7.8, ratingCount = "645", hotText = "4813 万热度", favoriteCount = 124_000,
                synopsis = "林昭在夜色里关上了那扇门，把十八岁的马小军留在了身后。她翻过山，搭上货车，口袋里只有两百块，和一张写着马林氏的户口页。",
            )
        }
    }

    // Boss 2026-12-26 (A2280233): with all four icon buttons present the
    // primary pill was starved and 开始播放 ellipsized to 开…; the
    // 2026-12-28 two-row layout (A2460420, chase button squeezed it again to
    // …) puts the pill on its own full-width row, so long labels and
    // switch-source present must stay fully visible (light + dark).
    @Test
    fun detailPlayButtonLongTitleLight() {
        capture("detail-play-long-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            detailScene(
                dark = false,
                poster = pinkPoster(),
                title = "丑小鸭与万人迷",
                rating = 9.0, ratingCount = "20984", hotText = "4372 万热度", favoriteCount = 643_000,
                synopsis = "米珂生得又胖又丑，只是万人迷宋静伊身边不起眼的陪衬。后来米珂绑定系统，靠祛痘变白瘦身，从不起眼的小胖妞活成顶级美人，也不再做受气的那个孩子。",
                playTitle = "继续第 183 集",
                canSwitchSource = true,
                heroFullBleed = false,
            )
        }
    }

    // Narrow-width proof for the two-row layout (boss 2026-12-28 A2460420):
    // at 320dp the full-width play pill must still show its whole label in
    // both themes, with all five icon actions on the row below.
    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp")
    fun detailPlayButtonNarrowLight() {
        capture("detail-play-narrow-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), widthDp = 320, heightDp = 640) {
            detailScene(
                dark = false,
                poster = pinkPoster(),
                title = "丑小鸭与万人迷",
                rating = 9.0, ratingCount = "20984", hotText = "4372 万热度", favoriteCount = 643_000,
                synopsis = "米珂生得又胖又丑，只是万人迷宋静伊身边不起眼的陪衬。后来米珂绑定系统，靠祛痘变白瘦身，从不起眼的小胖妞活成顶级美人，也不再做受气的那个孩子。",
                playTitle = "继续播放 12:34",
                canSwitchSource = true,
                heroFullBleed = false,
            )
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp")
    fun detailPlayButtonNarrowDark() {
        capture("detail-play-narrow-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), widthDp = 320, heightDp = 640) {
            detailScene(
                dark = true,
                poster = earthPoster(),
                title = "我合成了全世界啊第4季",
                rating = 9.4, ratingCount = "13017", hotText = "6850 万热度", favoriteCount = 857_000,
                synopsis = "程乞接受绯红歌姬的邀请观看完演唱会后前往出发，经历生地球进行对“高等人”的打击，经过“艰难”的战斗后“勉为其难”的接受了全王的战争赔款。",
                playTitle = "继续第 183 集",
                canSwitchSource = true,
                heroFullBleed = false,
            )
        }
    }

    @Test
    fun detailPlayButtonStartDark() {
        capture("detail-play-start-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            detailScene(
                dark = true,
                poster = earthPoster(),
                title = "心野",
                rating = 8.4, ratingCount = "2163", hotText = "4830 万热度", favoriteCount = 320_000,
                synopsis = "体育新闻主播沈西柠撞破未婚夫不可告人秘密失望离开，失意之时遇梁行野，第二天仓皇逃离。",
                playTitle = "开始播放",
                canSwitchSource = true,
                heroFullBleed = false,
            )
        }
    }

    // --- home scenes --------------------------------------------------------

    private fun heroPicks(): List<HGSeries> = listOf(
        HGSeries(
            seriesId = "shot-hero-1", title = "天物觉醒：我能刻印一切魔法", cover = redPoster(),
            subtitle = "奇幻 · 奇幻脑洞 · 1000 集", episodeCount = 1000, playCount = 31_655_000,
        ),
        HGSeries(
            seriesId = "shot-hero-2", title = "风雨清北路", cover = bluePoster(),
            subtitle = "青春 · 校园成长 · 71 集", episodeCount = 71, playCount = 49_250_000,
        ),
    )

    @Test
    fun homeImmersiveHeroContinueAndRankLight() {
        capture("home-hero-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            val hc = IdjThemeColors
            Column(Modifier.fillMaxSize().background(hc.bg).verticalScroll(rememberScrollState())) {
            // Immersive hero: edge-to-edge poster pinned to the top (no side
            // gutters, no bottom corners), title/meta/CTA on its foot scrim.
            PosterHero(board = "热播榜", picks = heroPicks(), onOpen = {})
            // Categories/shelves continue below the poster in page order.
            ContinueRow(
                list = listOf(
                    WatchProgress("shot-w1", "风雨清北路", bluePoster(), 0, 1, 42.0, 120.0, 0L),
                    WatchProgress("shot-w2", "心野", pinkPoster(), 0, 1, 96.0, 110.0, 0L),
                ),
                onOpen = {},
            )
            // Ranking shelf cells: large bottom-left numerals (design B).
            val ranks = listOf(
                HGSeries(seriesId = "shot-r1", title = "凡人百世书第十一季", cover = earthPoster(), episodeCount = 200, playCount = 68_500_000),
                HGSeries(seriesId = "shot-r2", title = "天物觉醒", cover = redPoster(), episodeCount = 1000, playCount = 31_650_000),
                HGSeries(seriesId = "shot-r3", title = "心野", cover = pinkPoster(), episodeCount = 73, playCount = 48_300_000),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ranks.forEachIndexed { i, s ->
                    PosterCell(s, rank = i + 1, subtitle = "8850 万热度", onOpen = {}, modifier = Modifier.weight(1f))
                }
            }
            }
        }
    }

    @Test
    fun homeImmersiveHeroDarkTheme() {
        capture("home-hero-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            PosterHero(board = "热播榜", picks = heroPicks(), onOpen = {})
            val c = IdjThemeColors
            Text(
                "继续观看与货架在海报下方按序排布（暗色）",
                color = c.secondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            }
        }
    }

    // --- whole-page frame helpers (1.0.96) ----------------------------------
    // Boss ruling 10:10/10:11: component crops do not count. Every scene below
    // renders a real screen (or the real selector sheet) inside a full phone
    // frame: replica status strip on top, content in the middle, and for
    // root-tab pages a dock replica built on the production
    // ymDockSurface surface so layering against poster cards
    // is judged exactly as on device.

    @Composable
    private fun DockReplica(active: Int) {
        val c = IdjThemeColors
        val items = listOf("⌂" to "首页", "▦" to "找剧", "♪" to "音乐", "▤" to "小说", "◯" to "我的")
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .ymDockSurface(RoundedCornerShape(percent = 50), shadowElevation = 18.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { i, (glyph, label) ->
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(glyph, color = if (i == active) c.accent else c.secondary, fontSize = 19.sp)
                        Text(label, color = if (i == active) c.accent else c.secondary, fontSize = 10.sp)
                    }
                }
            }
        }
    }

    private fun shotSeries(id: String, title: String, cover: String, eps: Int, plays: Long) =
        HGSeries(seriesId = id, title = title, cover = cover, subtitle = "全 $eps 集", episodeCount = eps, playCount = plays)

    /**
     * Seeds the public caches the real HomeScreen reads, so the whole-page
     * home scene exercises the production PluginEditorialPage path: a fake
     * playable plugin, two rank categories in one group (2 boards, so the
     * page never falls into the runtime-driven single-board fetch), seeded
     * board items, and continue-watching / favorites rows. Music, novel,
     * category-filter and search-result content load through plugin runtime
     * or network and cannot be seeded this way; those scenes honestly render
     * their empty/error states and are carried as named residuals.
     */
    private fun seedShotData() {
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin", name = "wabi红果", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin"] = 0
        BoardCache.clearAll()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        fun board(suffix: String, base: Int) = (1..8).map { i ->
            val titles = listOf(
                "万妖图录传第十六季", "风雨清北路", "心野", "凡人百世书第十一季",
                "天物觉醒：我能刻印一切魔法", "走了二十年，我翻过那座山", "清北路", "夜色码头",
            )
            shotSeries(
                "shot-$suffix-$i", titles[(i + base - 1) % titles.size],
                covers[(i + base) % covers.size], 60 + i * 9, 80_000_000L - i * 3_000_000L,
            )
        }
        BoardCache.seed("pl-shotplugin-hot", board("hot", 0))
        BoardCache.seed("pl-shotplugin-new", board("new", 3))
        BoardCache.seed(
            "hg-all-hot",
            (1..8).map { i -> shotSeries("shot-hg-$i", "热播剧目 $i", covers[i % covers.size], 40 + i * 7, 90_000_000L - i * 4_000_000L) },
        )
        val lib = ia.library
        lib.history.clear()
        lib.history.addAll(
            listOf(
                WatchProgress("shot-w1", "风雨清北路", bluePoster(), 0, 1, 42.0, 120.0, System.currentTimeMillis()),
                WatchProgress("shot-w2", "心野", pinkPoster(), 0, 1, 96.0, 110.0, System.currentTimeMillis() - 1000),
            ),
        )
        lib.favorites.clear()
        lib.favorites["shot-w2"] = Triple("心野", pinkPoster(), System.currentTimeMillis())
        lib.favorites["shot-hero-2"] = Triple("风雨清北路", bluePoster(), System.currentTimeMillis() - 2000)
        lib.searchHistory.clear()
        lib.searchHistory.addAll(listOf("心野", "清北路"))
    }

    // --- whole-page scenes ---------------------------------------------------

    @Test
    fun homeFullPageLight() {
        seedShotData()
        capture("home-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    @Test
    fun homeFullPageDark() {
        seedShotData()
        capture("home-full-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 0) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    // Scrolled home (boss 11:12/11:18): swipe the real HomeScreen feed up so
    // the header pins; the pinned band must cover the status strip and melt
    // below the header instead of straddling the poster remnant.
    @Test
    fun homeScrolledPageLight() {
        seedShotData()
        capture("home-scrolled-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0, scrollUpSwipes = 2) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    @Test
    fun homeScrolledPageDark() {
        seedShotData()
        capture("home-scrolled-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 0, scrollUpSwipes = 2) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    // --- group-switch position preservation scene (boss 2026-12-29) -------
    // Boss ruling after the first top-reset attempt: revisiting a group must
    // restore ITS OWN saved scroll position (group A left mid-page, group B
    // left at a third — neither overwrites the other); only a first visit
    // lands at the top. Plus the cold-cache anchor scene: the top spacer
    // used to vanish when board content arrived, shifting saved indices by
    // one item (hero <-> category row).

    private fun shotDraw(view: android.view.View): Bitmap {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        return bmp
    }

    private fun shotWaitStable(view: android.view.View): Bitmap {
        var prev: List<Int>? = null
        var stable = 0
        var latest: Bitmap? = null
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline && stable < 4) {
            repeat(3) { runCatching { composeRule.mainClock.advanceTimeByFrame() } }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (view.width <= 0 || view.height <= 0) { Thread.sleep(120); continue }
            val bmp = shotDraw(view)
            val sig = ArrayList<Int>()
            for (fy in 0..8) for (fx in 0..4) {
                sig += bmp.getPixel(
                    (bmp.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, bmp.width - 1),
                    (bmp.height * (0.05f + fy * 0.11f)).toInt().coerceIn(0, bmp.height - 1),
                )
            }
            if (sig == prev) stable++ else { stable = 0; prev = sig }
            latest?.recycle()
            latest = bmp
            if (stable < 4) Thread.sleep(120)
        }
        // Flush frame-driven fades/animations to their steady state.
        repeat(90) { runCatching { composeRule.mainClock.advanceTimeByFrame() } }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val settled = shotDraw(view)
        latest?.recycle()
        return settled
    }

    private fun shotSwipe(view: android.view.View, fromX: Float, toX: Float, atY: Float, horizontal: Boolean) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val downT = SystemClock.uptimeMillis()
        val startX = if (horizontal) fromX * w else w / 2f
        val startY = if (horizontal) atY * h else h * 0.78f
        view.dispatchTouchEvent(MotionEvent.obtain(downT, downT, MotionEvent.ACTION_DOWN, startX, startY, 0))
        val steps = if (horizontal) 24 else 12
        for (step in 1..steps) {
            val frac = step.toFloat() / steps
            val x = if (horizontal) startX + (toX * w - startX) * frac else startX
            val y = if (horizontal) startY else startY - step * h * 0.035f
            view.dispatchTouchEvent(MotionEvent.obtain(downT, downT + step * 16L, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        val endX = if (horizontal) toX * w else startX
        val endY = if (horizontal) startY else startY - steps * h * 0.035f
        view.dispatchTouchEvent(MotionEvent.obtain(downT, downT + (steps + 1) * 16L, MotionEvent.ACTION_UP, endX, endY, 0))
    }

    private fun shotSave(name: String, bmp: Bitmap) {
        val outDir = File(System.getProperty("user.dir"), "build/screenshot-tests").apply { mkdirs() }
        val out = File(outDir, "$name.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT ${out.absolutePath} ${bmp.width}x${bmp.height} bytes=${out.length()}")
    }

    @Test
    fun homeGroupSwitchPreservesEachPositionLight() {
        seedShotData()
        // Second scrollable plugin page as group B. Without it the next pager
        // page is the (empty, unscrolled) channels page and the round trip
        // proves nothing — the first top-reset scene had exactly that flaw.
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "wabi短剧", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        val covers2 = listOf(earthPoster(), pinkPoster(), bluePoster(), redPoster())
        BoardCache.seed(
            "pl-shotplugin2-hot",
            (1..8).map { i -> shotSeries("shot2-hot-$i", "夜色码头 $i", covers2[i % covers2.size], 50 + i * 8, 70_000_000L - i * 2_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin2-new",
            (1..8).map { i -> shotSeries("shot2-new-$i", "清北路 $i", covers2[(i + 1) % covers2.size], 55 + i * 6, 60_000_000L - i * 2_000_000L) },
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            IdjTheme(dark = false) {
                CompositionLocalProvider(
                    LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                ) {
                    val c = IdjThemeColors
                    Column(Modifier.fillMaxSize().background(c.bg)) {
                        Row(
                            Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("10:07", color = c.text, fontSize = 12.sp)
                            Text("5G  95", color = c.secondary, fontSize = 11.sp)
                        }
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
                        }
                    }
                }
            }
        }
        val view = composeView()
        assertNotNull("no laid-out compose host view", view)
        val host = view!!
        fun avgDiff(a: Bitmap, b: Bitmap): Double {
            var diffSum = 0L
            var points = 0
            for (fy in 0..8) {
                for (fx in 0..4) {
                    val x = (a.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, a.width - 1)
                    val y = (a.height * (0.08f + fy * 0.10f)).toInt().coerceIn(0, a.height - 1)
                    val pa = a.getPixel(x, y)
                    val pb = b.getPixel(x, y)
                    diffSum += kotlin.math.abs(AndroidColor.red(pa) - AndroidColor.red(pb)) +
                        kotlin.math.abs(AndroidColor.green(pa) - AndroidColor.green(pb)) +
                        kotlin.math.abs(AndroidColor.blue(pa) - AndroidColor.blue(pb))
                    points++
                }
            }
            return diffSum.toDouble() / (points * 3)
        }
        fun scrollUp() {
            shotSwipe(host, fromX = 0f, toX = 0f, atY = 0f, horizontal = false)
            shotWaitStable(host).recycle()
        }
        // 1) Page A first landing (top), then scroll it deep (its own position).
        val aTop = shotWaitStable(host)
        shotSave("home-group-switch-a-top", aTop)
        scrollUp()
        scrollUp()
        val aScrolled = shotWaitStable(host)
        shotSave("home-group-switch-a-scrolled", aScrolled)
        // 2) Switch to page/group B: FIRST visit must land at its top.
        shotSwipe(host, fromX = 0.85f, toX = 0.08f, atY = 0.60f, horizontal = true)
        val bFirst = shotWaitStable(host)
        shotSave("home-group-switch-b-first-top", bFirst)
        // 3) Scroll B only a little (a shallower, distinct own position).
        scrollUp()
        val bScrolled = shotWaitStable(host)
        shotSave("home-group-switch-b-scrolled", bScrolled)
        // 4) Back to A: must restore A's deep position — not top, not B's.
        shotSwipe(host, fromX = 0.15f, toX = 0.92f, atY = 0.60f, horizontal = true)
        val aBack = shotWaitStable(host)
        shotSave("home-group-switch-a-back", aBack)
        // 5) To B again: must restore B's shallow position — not top, not A's.
        shotSwipe(host, fromX = 0.85f, toX = 0.08f, atY = 0.60f, horizontal = true)
        val bBack = shotWaitStable(host)
        shotSave("home-group-switch-b-back", bBack)

        val dABackAScrolled = avgDiff(aBack, aScrolled)
        val dABackATop = avgDiff(aBack, aTop)
        val dBBackBScrolled = avgDiff(bBack, bScrolled)
        val dBBackBFirst = avgDiff(bBack, bFirst)
        val dBFirstBScrolled = avgDiff(bFirst, bScrolled)
        println("GROUP_SWITCH_PRESERVE aBack~aScrolled=$dABackAScrolled aBack~aTop=$dABackATop " +
            "bBack~bScrolled=$dBBackBScrolled bBack~bFirst=$dBBackBFirst bFirst~bScrolled=$dBFirstBScrolled")
        listOf(aTop, aScrolled, bFirst, bScrolled, aBack, bBack).forEach { it.recycle() }
        assertTrue("A back must restore A's own scrolled position ($dABackAScrolled)", dABackAScrolled < 40.0)
        assertTrue("A back must not reset to top ($dABackATop vs $dABackAScrolled)", dABackATop > dABackAScrolled + 10.0)
        assertTrue("B back must restore B's own scrolled position ($dBBackBScrolled)", dBBackBScrolled < 40.0)
        assertTrue("B back must not reset to top ($dBBackBFirst vs $dBBackBScrolled)", dBBackBFirst > dBBackBScrolled + 10.0)
        assertTrue("B first visit must land at top, not at its later scrolled position ($dBFirstBScrolled)",
            dBFirstBScrolled > dBBackBScrolled + 10.0)
    }

    // Direct group landing (boss 2026-12-29 torn transition, A2510744):
    // swiping into a folder must land straight on that folder's remembered
    // plugin — the first member must never appear as a transit page. The
    // folder's remembered plugin is shotplugin2; dissolving the folder at
    // the end puts the first member (shotplugin) on screen so the pixel
    // diff can prove the landing was NOT the first member.
    @Test
    fun homeGroupSwipeLandsDirectlyOnRememberedPluginLight() {
        seedShotData()
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "wabi短剧", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        val covers2 = List(4) { magentaPoster() }
        BoardCache.seed(
            "pl-shotplugin2-hot",
            (1..8).map { i -> shotSeries("shot2-hot-$i", "夜色码头 $i", covers2[i % covers2.size], 50 + i * 8, 70_000_000L - i * 2_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin2-new",
            (1..8).map { i -> shotSeries("shot2-new-$i", "清北路 $i", covers2[(i + 1) % covers2.size], 55 + i * 6, 60_000_000L - i * 2_000_000L) },
        )
        val folder = ia.settings.createFolder(
            name = "直达测试组",
            sourceKeys = listOf("plugin:shotplugin", "plugin:shotplugin2"),
        )
        ia.settings.setFolderLastActive(folder.id, "plugin:shotplugin2")
        ia.settings.clearLastHomePageKey()
        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                IdjTheme(dark = false) {
                    CompositionLocalProvider(
                        LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                    ) {
                        val c = IdjThemeColors
                        Column(Modifier.fillMaxSize().background(c.bg)) {
                            Row(
                                Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("10:07", color = c.text, fontSize = 12.sp)
                                Text("5G  95", color = c.secondary, fontSize = 11.sp)
                            }
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
                            }
                        }
                    }
                }
            }
            val view = composeView()
            assertNotNull("no laid-out compose host view", view)
            val host = view!!
            fun avgDiff(a: Bitmap, b: Bitmap): Double {
                var diffSum = 0L
                var points = 0
                for (fy in 0..8) for (fx in 0..4) {
                    val x = (a.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, a.width - 1)
                    val y = (a.height * (0.08f + fy * 0.10f)).toInt().coerceIn(0, a.height - 1)
                    val pa = a.getPixel(x, y)
                    val pb = b.getPixel(x, y)
                    diffSum += kotlin.math.abs(AndroidColor.red(pa) - AndroidColor.red(pb)) +
                        kotlin.math.abs(AndroidColor.green(pa) - AndroidColor.green(pb)) +
                        kotlin.math.abs(AndroidColor.blue(pa) - AndroidColor.blue(pb))
                    points++
                }
                return diffSum.toDouble() / (points * 3)
            }
            // 1) First composition lands on the folder entry: must already be
            //    the remembered plugin (shotplugin2), at its top.
            val landed = shotWaitStable(host)
            shotSave("home-group-direct-landed", landed)
            // 2) Swipe away and back: still the remembered plugin, still top.
            shotSwipe(host, fromX = 0.85f, toX = 0.08f, atY = 0.60f, horizontal = true)
            shotWaitStable(host).recycle()
            shotSwipe(host, fromX = 0.15f, toX = 0.92f, atY = 0.60f, horizontal = true)
            val back = shotWaitStable(host)
            shotSave("home-group-direct-back", back)
            val dBackLanded = avgDiff(back, landed)
            back.recycle()
            // 3) Dissolve the folder: entry 0 becomes the first member
            //    standalone (shotplugin). Its page must differ clearly from
            //    the remembered-plugin landing, proving no first-member
            //    transit page was involved.
            ia.settings.clearLastHomePageKey()
            ia.settings.dissolveFolder(folder.id)
            val firstMember = shotWaitStable(host)
            shotSave("home-group-direct-first-member", firstMember)
            val dLandedFirst = avgDiff(landed, firstMember)
            landed.recycle()
            firstMember.recycle()
            println("GROUP_DIRECT_LANDING back~landed=$dBackLanded landed~firstMember=$dLandedFirst")
            assertTrue("swipe back must land directly on the remembered plugin again ($dBackLanded)", dBackLanded < 40.0)
            assertTrue("landing must be the remembered plugin, not the first member ($dLandedFirst)", dLandedFirst > dBackLanded + 10.0)
        } finally {
            runCatching { ia.settings.dissolveFolder(folder.id) }
            ia.settings.clearLastHomePageKey()
            ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
            PluginEditorialCache.invalidate("shotplugin2")
        }
    }

    // Mid-drag frame inside a folder entry (boss 2026-12-29 torn transition):
    // held past halfway leaving the folder, the visible pages are the
    // remembered plugin (shotplugin2, left) and the next entry — never the
    // folder's first member. Visual evidence saved for review.
    @Test
    fun homeGroupDragInsideFolderShowsRememberedPluginLight() {
        seedShotData()
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "wabi短剧", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        val covers2 = listOf(earthPoster(), pinkPoster(), bluePoster(), redPoster())
        BoardCache.seed(
            "pl-shotplugin2-hot",
            (1..8).map { i -> shotSeries("shot2-hot-$i", "夜色码头 $i", covers2[i % covers2.size], 50 + i * 8, 70_000_000L - i * 2_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin2-new",
            (1..8).map { i -> shotSeries("shot2-new-$i", "清北路 $i", covers2[(i + 1) % covers2.size], 55 + i * 6, 60_000_000L - i * 2_000_000L) },
        )
        val folder = ia.settings.createFolder(
            name = "直达拖动组",
            sourceKeys = listOf("plugin:shotplugin", "plugin:shotplugin2"),
        )
        ia.settings.setFolderLastActive(folder.id, "plugin:shotplugin2")
        ia.settings.clearLastHomePageKey()
        try {
            capture("home-group-drag-remembered-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0, groupDragFraction = 0.55f) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            ia.settings.dissolveFolder(folder.id)
            ia.settings.clearLastHomePageKey()
            ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
            PluginEditorialCache.invalidate("shotplugin2")
        }
    }

    // True-top landing (boss 2026-12-29, A2511754/A2511755): after landing
    // and resting a few px into the hero, leaving and returning must settle
    // at true item 0 / offset 0 — same first frame as the fresh landing, with
    // no pinned melt band washing the poster top (the returned frame must
    // match the landed frame in the top band, where the band would show).
    @Test
    fun homeGroupLandingTrueTopAfterTinyScrollLight() {
        seedShotData()
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "wabi短剧", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        val covers2 = listOf(earthPoster(), pinkPoster(), bluePoster(), redPoster())
        BoardCache.seed(
            "pl-shotplugin2-hot",
            (1..8).map { i -> shotSeries("shot2-hot-$i", "夜色码头 $i", covers2[i % covers2.size], 50 + i * 8, 70_000_000L - i * 2_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin2-new",
            (1..8).map { i -> shotSeries("shot2-new-$i", "清北路 $i", covers2[(i + 1) % covers2.size], 55 + i * 6, 60_000_000L - i * 2_000_000L) },
        )
        val folder = ia.settings.createFolder(
            name = "真顶测试组",
            sourceKeys = listOf("plugin:shotplugin", "plugin:shotplugin2"),
        )
        ia.settings.setFolderLastActive(folder.id, "plugin:shotplugin2")
        ia.settings.clearLastHomePageKey()
        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                IdjTheme(dark = false) {
                    CompositionLocalProvider(
                        LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                    ) {
                        val c = IdjThemeColors
                        Column(Modifier.fillMaxSize().background(c.bg)) {
                            Row(
                                Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("10:07", color = c.text, fontSize = 12.sp)
                                Text("5G  95", color = c.secondary, fontSize = 11.sp)
                            }
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
                            }
                        }
                    }
                }
            }
            val view = composeView()
            assertNotNull("no laid-out compose host view", view)
            val host = view!!
            fun avgDiff(a: Bitmap, b: Bitmap, topRowsOnly: Boolean): Double {
                var diffSum = 0L
                var points = 0
                val fyRange = if (topRowsOnly) 0..2 else 0..8
                for (fy in fyRange) for (fx in 0..4) {
                    val x = (a.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, a.width - 1)
                    val y = (a.height * (0.04f + fy * 0.05f)).toInt().coerceIn(0, a.height - 1)
                    val pa = a.getPixel(x, y)
                    val pb = b.getPixel(x, y)
                    diffSum += kotlin.math.abs(AndroidColor.red(pa) - AndroidColor.red(pb)) +
                        kotlin.math.abs(AndroidColor.green(pa) - AndroidColor.green(pb)) +
                        kotlin.math.abs(AndroidColor.blue(pa) - AndroidColor.blue(pb))
                    points++
                }
                return diffSum.toDouble() / (points * 3)
            }
            fun tinyUp() {
                val w = host.width.toFloat()
                val h = host.height.toFloat()
                val downT = SystemClock.uptimeMillis()
                val x = w / 2f
                val y0 = h * 0.78f
                host.dispatchTouchEvent(MotionEvent.obtain(downT, downT, MotionEvent.ACTION_DOWN, x, y0, 0))
                val steps = 8
                for (step in 1..steps) {
                    host.dispatchTouchEvent(
                        MotionEvent.obtain(downT, downT + step * 40L, MotionEvent.ACTION_MOVE, x, y0 - step * h * 0.005f, 0),
                    )
                }
                host.dispatchTouchEvent(
                    MotionEvent.obtain(downT, downT + (steps + 1) * 40L, MotionEvent.ACTION_UP, x, y0 - steps * h * 0.005f, 0),
                )
            }
            // Fresh first landing: already true item 0 / offset 0.
            val landed = shotWaitStable(host)
            shotSave("home-group-top-landed", landed)
            // Rest a few px into the hero, leave, and return.
            tinyUp()
            shotWaitStable(host).recycle()
            shotSwipe(host, fromX = 0.85f, toX = 0.08f, atY = 0.60f, horizontal = true)
            shotWaitStable(host).recycle()
            shotSwipe(host, fromX = 0.15f, toX = 0.92f, atY = 0.60f, horizontal = true)
            val back = shotWaitStable(host)
            shotSave("home-group-top-back", back)
            val dTop = avgDiff(back, landed, topRowsOnly = true)
            val dAll = avgDiff(back, landed, topRowsOnly = false)
            back.recycle()
            landed.recycle()
            println("GROUP_TRUE_TOP topDiff=$dTop allDiff=$dAll")
            assertTrue("returned landing must be true top with no pinned band (topDiff=$dTop)", dTop < 20.0)
            assertTrue("returned landing must match fresh landing overall (allDiff=$dAll)", dAll < 40.0)
        } finally {
            runCatching { ia.settings.dissolveFolder(folder.id) }
            ia.settings.clearLastHomePageKey()
            ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
            PluginEditorialCache.invalidate("shotplugin2")
        }
    }

    // New-group first frame (boss 2026-12-29 21:24, A2520739/A2520740):
    // landing on a never-visited group at its top must ALREADY show the
    // transparent-on-poster header (dark pill, no light mask band). The
    // device showed a light opaque band + white pill on the first frame
    // that only cleared after a light slide, with content position
    // unchanged. Assert the landed header band against the pinned band:
    // landed must be dark (poster under the scrim), pinned (after a real
    // scroll) must be the light page colour, and returning to the top
    // must restore the landed frame.
    @Test
    fun homeNewGroupFirstFrameTopTransparentLight() {
        seedShotData()
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "wabi短剧", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        // One solid cover for every B item: hero auto-carousel page changes
        // then cannot move pixels between frames.
        BoardCache.seed(
            "pl-shotplugin2-hot",
            (1..8).map { i -> shotSeries("shot2-hot-$i", "夜色码头 $i", earthPoster(), 50 + i * 8, 70_000_000L - i * 2_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin2-new",
            (1..8).map { i -> shotSeries("shot2-new-$i", "清北路 $i", earthPoster(), 55 + i * 6, 60_000_000L - i * 2_000_000L) },
        )
        ia.settings.clearLastHomePageKey()
        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                IdjTheme(dark = false) {
                    CompositionLocalProvider(
                        LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                    ) {
                        val c = IdjThemeColors
                        Column(Modifier.fillMaxSize().background(c.bg)) {
                            Row(
                                Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("10:07", color = c.text, fontSize = 12.sp)
                                Text("5G  95", color = c.secondary, fontSize = 11.sp)
                            }
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
                            }
                        }
                    }
                }
            }
            val view = composeView()
            assertNotNull("no laid-out compose host view", view)
            val host = view!!
            // Mean brightness of the empty header band above the search pill
            // (between the fake status row and the pill): transparent state
            // is the poster under the dark scrim; pinned/mask state is the
            // light page colour drawn over it.
            fun headerBandBrightness(bmp: Bitmap): Double {
                var sum = 0L
                var n = 0
                for (fx in 1..7) {
                    val x = (bmp.width * (0.08f + fx * 0.11f)).toInt().coerceIn(0, bmp.width - 1)
                    val y = (bmp.height * 0.045f).toInt().coerceIn(0, bmp.height - 1)
                    val px = bmp.getPixel(x, y)
                    sum += AndroidColor.red(px) + AndroidColor.green(px) + AndroidColor.blue(px)
                    n++
                }
                return sum.toDouble() / (n * 3)
            }
            fun topDiff(a: Bitmap, b: Bitmap): Double {
                var diffSum = 0L
                var points = 0
                for (fy in 0..2) for (fx in 0..4) {
                    val x = (a.width * (0.1f + fx * 0.2f)).toInt().coerceIn(0, a.width - 1)
                    val y = (a.height * (0.04f + fy * 0.05f)).toInt().coerceIn(0, a.height - 1)
                    val pa = a.getPixel(x, y)
                    val pb = b.getPixel(x, y)
                    diffSum += kotlin.math.abs(AndroidColor.red(pa) - AndroidColor.red(pb)) +
                        kotlin.math.abs(AndroidColor.green(pa) - AndroidColor.green(pb)) +
                        kotlin.math.abs(AndroidColor.blue(pa) - AndroidColor.blue(pb))
                    points++
                }
                return diffSum.toDouble() / (points * 3)
            }
            fun dragVert(downward: Boolean) {
                val w = host.width.toFloat()
                val h = host.height.toFloat()
                val downT = SystemClock.uptimeMillis()
                val x = w / 2f
                val y0 = if (downward) h * 0.30f else h * 0.78f
                host.dispatchTouchEvent(MotionEvent.obtain(downT, downT, MotionEvent.ACTION_DOWN, x, y0, 0))
                val steps = 24
                for (step in 1..steps) {
                    val y = if (downward) y0 + step * h * 0.02f else y0 - step * h * 0.035f
                    host.dispatchTouchEvent(MotionEvent.obtain(downT, downT + step * 16L, MotionEvent.ACTION_MOVE, x, y, 0))
                }
                val endY = if (downward) y0 + steps * h * 0.02f else y0 - steps * h * 0.035f
                host.dispatchTouchEvent(MotionEvent.obtain(downT, downT + (steps + 1) * 16L, MotionEvent.ACTION_UP, x, endY, 0))
            }
            // First visit to group B: swipe sideways and capture the landing
            // frame WITHOUT any vertical scroll.
            shotWaitStable(host).recycle()
            shotSwipe(host, fromX = 0.85f, toX = 0.08f, atY = 0.60f, horizontal = true)
            val landed = shotWaitStable(host)
            shotSave("home-newgroup-firstframe-landed", landed)
            val landedBand = headerBandBrightness(landed)
            // A real scroll pins the header: the band must turn light.
            dragVert(downward = false)
            dragVert(downward = false)
            val pinnedBmp = shotWaitStable(host)
            shotSave("home-newgroup-firstframe-pinned", pinnedBmp)
            val pinnedBand = headerBandBrightness(pinnedBmp)
            // Pull back to the top: the frame must return to the landed one.
            dragVert(downward = true)
            dragVert(downward = true)
            dragVert(downward = true)
            val backTop = shotWaitStable(host)
            shotSave("home-newgroup-firstframe-backtop", backTop)
            val backBand = headerBandBrightness(backTop)
            val dLandedBack = topDiff(landed, backTop)
            println("NEWGROUP_FIRST_FRAME landedBand=$landedBand pinnedBand=$pinnedBand backBand=$backBand landedVsBackTop=$dLandedBack")
            listOf(landed, pinnedBmp, backTop).forEach { it.recycle() }
            assertTrue("first landing on a new group must already be transparent-on-poster (band=$landedBand)", landedBand < 170.0)
            assertTrue("a real scroll must still pin the light header band (band=$pinnedBand)", pinnedBand > 200.0)
            assertTrue("pulling back to top must restore the landed transparent frame (topDiff=$dLandedBack)", dLandedBack < 25.0)
            assertTrue("back-at-top band must be transparent again (band=$backBand)", backBand < 170.0)
        } finally {
            ia.settings.clearLastHomePageKey()
            ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
            PluginEditorialCache.invalidate("shotplugin2")
        }
    }

    @Test
    fun homeColdHeroSeedKeepsAnchorLight() {
        seedShotData()
        BoardCache.clearAll()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            IdjTheme(dark = false) {
                CompositionLocalProvider(
                    LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                ) {
                    val c = IdjThemeColors
                    Column(Modifier.fillMaxSize().background(c.bg)) {
                        Row(
                            Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("10:07", color = c.text, fontSize = 12.sp)
                            Text("5G  95", color = c.secondary, fontSize = 11.sp)
                        }
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
                        }
                    }
                }
            }
        }
        val view = composeView()
        assertNotNull("no laid-out compose host view", view)
        val host = view!!
        val coldTop = shotWaitStable(host)
        shotSave("home-group-cold-top", coldTop)
        coldTop.recycle()
        // Scroll a little while the board is still cold (hero skeleton under
        // the header spacer), then let the content arrive underneath.
        shotSwipe(host, fromX = 0f, toX = 0f, atY = 0f, horizontal = false)
        val coldScrolled = shotWaitStable(host)
        shotSave("home-group-cold-scrolled", coldScrolled)
        coldScrolled.recycle()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        BoardCache.seed(
            "hg-all-hot",
            (1..8).map { i -> shotSeries("shot-hg-$i", "热播剧目 $i", covers[i % covers.size], 40 + i * 7, 90_000_000L - i * 4_000_000L) },
        )
        BoardCache.seed(
            "pl-shotplugin-hot",
            (1..8).map { i -> shotSeries("shot-hot-$i", "万妖图录传第十六季", covers[i % covers.size], 60 + i * 9, 80_000_000L - i * 3_000_000L) },
        )
        val warmAfterSeed = shotWaitStable(host)
        shotSave("home-group-warm-after-seed", warmAfterSeed)
        val laidOut = warmAfterSeed.width > 0 && warmAfterSeed.height > 0
        warmAfterSeed.recycle()
        assertTrue("warm-after-seed frame must be laid out", laidOut)
    }

    // Mid-scroll homepage (boss T452/T453): one swipe stops between the
    // poster state and the pinned state; judged against design A and the
    // boss's scrolled screenshot for any hard boundary line.
    @Test
    fun homeMidScrollPageLight() {
        seedShotData()
        capture("home-midscroll-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0, scrollUpSwipes = 1, swipeStepFraction = 0.012f) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    @Test
    fun homeMidScrollPageDark() {
        seedShotData()
        capture("home-midscroll-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 0, scrollUpSwipes = 1, swipeStepFraction = 0.012f) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }
    // Hero mid-swipe (boss 1.0.98 verdict): held at 55% between poster
    // pages; both colorful posters must stay opaque, no black strip.
    @Test
    fun homeHeroSwipeMidLight() {
        capture("home-hero-swipe-mid-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), heroDragFraction = 0.55f) {
            val hc = IdjThemeColors
            Column(Modifier.fillMaxSize().background(hc.bg).verticalScroll(rememberScrollState())) {
                PosterHero(board = "热播榜", picks = heroPicks(), onOpen = {})
                ContinueRow(
                    list = listOf(
                        WatchProgress("shot-w1", "风雨清北路", bluePoster(), 0, 1, 42.0, 120.0, 0L),
                        WatchProgress("shot-w2", "心野", pinkPoster(), 0, 1, 96.0, 110.0, 0L),
                    ),
                    onOpen = {},
                )
            }
        }
    }

    @Test
    fun homeHeroSwipeMidDark() {
        capture("home-hero-swipe-mid-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), heroDragFraction = 0.55f) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                PosterHero(board = "热播榜", picks = heroPicks(), onOpen = {})
            }
        }
    }

    // Group swipe mid-transition (boss 1.0.98 verdict): held past halfway
    // into the next page; the top-bar plugin name must still show the
    // page the gesture started from, never the transient edge plugin.
    @Test
    fun homeGroupSwipeMidLight() {
        seedShotData()
        capture("home-groupswipe-mid-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0, groupDragFraction = 0.62f) {
            HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
        }
    }

    // Real DetailScreen over the built-in DEBUG sample (ui-detail-full):
    // poster hero (cover seeded through Catalog preview cache, exactly as a
    // list tap would), title/stats on the poster foot, DetailBody below with
    // tags, actors entry, season row, episode section and cast shelf.
    @Test
    fun detailFullPageSampleLight() {
        Catalog.rememberPreview("ui-detail-full", "本地界面测试", pinkPoster())
        capture("detail-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            DetailScreen(seriesId = "ui-detail-full", onBack = {})
        }
    }

    @Test
    fun detailFullPageSampleLightScrolled() {
        Catalog.rememberPreview("ui-detail-full", "本地界面测试", pinkPoster())
        capture("detail-full-scrolled-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), scrollUpSwipes = 3) {
            DetailScreen(seriesId = "ui-detail-full", onBack = {})
        }
    }

    @Test
    fun detailFullPageSampleDarkScrolled() {
        Catalog.rememberPreview("ui-detail-full", "本地界面测试", earthPoster())
        capture("detail-full-scrolled-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), scrollUpSwipes = 3) {
            DetailScreen(seriesId = "ui-detail-full", onBack = {})
        }
    }

    // --- emergency-fix scenes (1.0.100 candidate) ---------------------------
    // Boss device reports on 1.0.99 (15:15-15:19): continue-watching bound to
    // the first group/source only; a brought-out hidden group's hero showing
    // a blank strip on the right (A2228697) with its history covers missing;
    // cold start always returning to the first group.

    /** Grid-path hero replica: single-board LazyVerticalGrid (16.dp content
     * padding) with the production fullBleedWidth hero item. Column/editorial
     * heroes already measure full-width (home-hero-light); the grid slot is
     * the suspect, so the hero right edge is pixel-checked on this capture. */
    @Test
    fun homeGridHeroLight() {
        capture("home-grid-hero-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            val c = IdjThemeColors
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize().background(c.bg),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fullBleedWidth(16.dp)) {
                        PosterHero(board = "梦影资源", picks = heroPicks(), onOpen = {}, horizontalPadding = 0.dp, edgeToEdge = true)
                    }
                }
                item(key = "tabs", span = { GridItemSpan(maxLineSpan) }) {
                    Text("成人AI短剧    成人视频    全部榜单", color = c.text, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                }
                items(6) { i ->
                    PosterCell(shotSeries("shot-grid-$i", "网格剧目 $i", bluePoster(), 60, 10_000_000L), rank = null, subtitle = "更新至7集", onOpen = {})
                }
            }
        }
    }

    /** Continue-watching gate: a non-primary page (isPrimary=false on
     * purpose) must show the row on its default tab after the fix. History
     * is seeded by seedShotData; rows use folder=null (global ordinary). */
    @Test
    fun homeContinueNonPrimaryLight() {
        seedShotData()
        capture("home-continue-nonprimary-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            FeedGrid(
                key = "shotgrid-continue",
                cats = listOf("" to "推荐", "movie" to "电影"),
                load = { _, _ ->
                    HGPage(
                        items = (1..8).map { i -> shotSeries("shot-fg-$i", "网格剧目 $i", bluePoster(), 60, 10_000_000L) },
                        hasMore = false,
                    )
                },
                onOpen = {},
                isPrimary = false,
                showHero = true,
                homeFolder = null,
            )
        }
    }

    /** Cover fallback: a history row stored with a blank cover still shows
     * the catalog preview cover for the same series. */
    @Test
    fun homeContinueCoverFallbackLight() {
        Catalog.rememberPreview("shot-cover-fb", "封面回退剧", pinkPoster())
        capture("home-continue-cover-fallback-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            Column(Modifier.fillMaxSize().background(IdjThemeColors.bg)) {
                ContinueRow(
                    list = listOf(
                        WatchProgress("shot-cover-fb", "封面回退剧", "", 0, 1, 42.0, 120.0, 0L),
                        WatchProgress("shot-w2", "心野", pinkPoster(), 0, 1, 96.0, 110.0, 0L),
                    ),
                    onOpen = {},
                )
            }
        }
    }

    /** Cold-start restore: with the last settled page saved as the second
     * plugin page, HomeScreen must open on that page (header shows its
     * source name), not the first group. Cleanup restores shared fixtures. */
    @Test
    fun homeColdStartSecondPageLight() {
        seedShotData()
        val ia = IdjApp.instance
        ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
        ia.plugins.plugins.add(
            PluginStore.Installed(
                id = "shotplugin2", name = "影视源二", type = "shortdrama", adult = false,
                version = "1.0.0", enabled = true, origin = "shot",
            ),
        )
        PluginEditorialCache.categories["shotplugin2"] = listOf(
            CMSCategory("hot", "热播", true, "榜单"),
            CMSCategory("new", "新剧", true, "榜单"),
        )
        PluginEditorialCache.selectedTab["shotplugin2"] = 0
        val covers = listOf(pinkPoster(), earthPoster(), redPoster(), bluePoster())
        BoardCache.seed("pl-shotplugin2-hot", (1..8).map { i -> shotSeries("shot2-hot-$i", "冷启第二源剧目 $i", covers[i % covers.size], 50 + i * 5, 50_000_000L - i * 2_000_000L) })
        BoardCache.seed("pl-shotplugin2-new", (1..8).map { i -> shotSeries("shot2-new-$i", "冷启第二源新剧 $i", covers[(i + 1) % covers.size], 40 + i * 5, 40_000_000L - i * 2_000_000L) })
        ia.settings.saveLastHomePageKey("plugin:shotplugin2")
        try {
            capture("home-coldstart-second-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            ia.settings.clearLastHomePageKey()
            ia.plugins.plugins.removeAll { it.id == "shotplugin2" }
            PluginEditorialCache.invalidate("shotplugin2")
            BoardCache.items.remove("pl-shotplugin2-hot")
            BoardCache.items.remove("pl-shotplugin2-new")
        }
    }

    // No-banner source (boss 1.0.101 report, A2233456): a source without a
    // carousel/hero must start its category chips fully below the search
    // pill. The 1.0.100 build measured the overlay header without the
    // status inset, so the chips row sat statusTop too high and its top
    // half hid under the pill. Replica geometry inside the capture box:
    // status replica 26dp + top padding 6dp + pill 44dp = 76dp header, the
    // value HomeScreen now provides; the pill replica is drawn at the same
    // 32dp top so the pixel check compares real bottom edges.
    @Test
    fun homeNoBannerMenuLight() {
        seedShotData()
        capture("home-nobanner-menu-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            val c = IdjThemeColors
            Box(Modifier.fillMaxSize().background(c.bg)) {
                CompositionLocalProvider(LocalHomeHeaderHeight provides 76.dp) {
                    FeedGrid(
                        key = "shot-nobanner",
                        cats = listOf("" to "推荐", "new" to "最新更新", "hg" to "黄果短剧", "ag" to "爱果原创"),
                        load = { _, _ ->
                            HGPage(
                                items = (1..8).map { i -> shotSeries("shot-nb-$i", "无轮播剧目 $i", bluePoster(), 60, 10_000_000L) },
                                hasMore = false,
                            )
                        },
                        onOpen = {},
                        isPrimary = false,
                        showHero = false,
                        homeFolder = null,
                    )
                }
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .padding(top = 32.dp, start = 16.dp, end = 16.dp).height(44.dp)
                        .clip(RoundedCornerShape(22.dp)).background(androidx.compose.ui.graphics.Color.White),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        "爱果短剧    在「爱果短剧」中搜索",
                        color = c.secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }

    // Hidden-folder history (boss 1.0.101 report): with the adult gate
    // unlocked, the global history page shows ordinary rows plus the hidden
    // folder's row; locked again it must show ordinary rows only.
    private fun seedAdultShotRow(): String {
        val ia = IdjApp.instance
        val suffix = System.nanoTime().toString()
        val pluginId = "shotadult-$suffix"
        val folder = ia.settings.createFolder(
            name = "隐藏文件夹 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        ia.library.record(
            WatchProgress(
                "shot-adult-$suffix", "隐藏剧目甲", pinkPoster(), 0, 1, 30.0, 90.0,
                System.currentTimeMillis() + 5000,
                homeGroupId = folder.id, homeGroupAdult = true,
            ),
        )
        return folder.id
    }

    private fun tapAdultGate(times: Int) {
        val state = HomeAdultAccess.state
        val now = System.currentTimeMillis()
        repeat(times) { state.recordHomeTap(now + it * 10L) }
    }

    @Test
    fun libraryHistoryUnlockedMixedLight() {
        seedShotData()
        seedAdultShotRow()
        tapAdultGate(5)
        try {
            capture("history-unlocked-mixed-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                LibraryListScreen(kind = "history", onBack = {}, onOpenDetail = {})
            }
        } finally {
            tapAdultGate(5)
        }
    }

    // Boss 1.1.2 report: rows watched in a hidden folder whose plugin detail
    // omitted cover were persisted with a blank cover, so after exit/re-enter
    // and re-showing the folder the history thumb (and detail hero) was blank
    // while playback still worked. The row must fall back to the peek cover.
    @Test
    fun libraryHistoryAdultCoverFallbackLight() {
        seedShotData()
        val ia = IdjApp.instance
        val suffix = System.nanoTime().toString()
        val pluginId = "shotadultcover-$suffix"
        val folder = ia.settings.createFolder(
            name = "隐藏封面 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        val sid = "shot-adult-cover-$suffix"
        ia.library.record(
            WatchProgress(
                sid, "隐藏剧目乙", "", 0, 1, 30.0, 90.0,
                System.currentTimeMillis() + 6000,
                homeGroupId = folder.id, homeGroupAdult = true,
            ),
        )
        Catalog.rememberPreview(sid, "隐藏剧目乙", pinkPoster())
        tapAdultGate(5)
        try {
            capture("history-adult-cover-fallback-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                LibraryListScreen(kind = "history", onBack = {}, onOpenDetail = {})
            }
        } finally {
            tapAdultGate(5)
        }
    }

    @Test
    fun libraryHistoryLockedHidesAdultLight() {
        seedShotData()
        seedAdultShotRow()
        capture("history-locked-hides-adult-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            LibraryListScreen(kind = "history", onBack = {}, onOpenDetail = {})
        }
    }

    // Selector shot data mirrors the boss phone (A2219505): the current
    // group (duanju) is NOT first -- yingshi is. Opening the sheet must
    // land on the current group, chip highlighted and scrolled into view.
    private fun selectorShotEntries(): List<HomeTopEntry> {
        val plugin = IdjApp.instance.plugins.plugins.first { it.id == "shotplugin" }
        fun src(key: String, label: String) = HomePageRef(key, label, plugin, HomePageKind.PLUGIN)
        fun folder(id: String, name: String, members: List<HomePageRef>) =
            HomeTopEntry.Folder(HomeFolder(id = id, name = name, sourceKeys = members.map { it.key }), members)
        return listOf(
            folder("shot-folder-yingshi", "影视", listOf(src("icetv", "IceTV"), src("bilibili", "哔哩哔哩"), src("hanxiaoquan", "韩小圈"), src("nangua", "南瓜影视"))),
            folder("shot-folder-duanju", "短剧", listOf(src("shotplugin", "wabi红果"), src("duoduo", "多多红果"), src("duanjuheji", "短剧合集"), src("xifan", "喜番短剧"), src("hongguo2", "红果短剧"), src("huolong", "火龙漫剧"))),
            folder("shot-folder-manju", "漫剧", listOf(src("manju1", "快看漫剧"))),
            folder("shot-folder-jilu", "纪录片", listOf(src("jilu1", "纪录片源"))),
            folder("shot-folder-shaoer", "少儿动画", listOf(src("shaoer1", "少儿源"))),
            folder("shot-folder-tiyu", "体育赛事", listOf(src("tiyu1", "体育源"))),
        )
    }

    @Test
    fun homeSelectorSheetLight() {
        seedShotData()
        val entries = selectorShotEntries()
        // GlassBottomSheet renders in a popup window host-view drawing
        // cannot capture, so render the extracted sheet body directly
        // under a replica header (same route as the 1.0.96 scenes).
        capture("home-selector-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            val c = IdjThemeColors
            Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择分组与片源", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                HomeSourceSelectorSheetContent(
                    entries = entries, activeKey = "shotplugin", activeFolderId = "shot-folder-duanju",
                    onDismiss = {}, onSelectSource = {}, onSelectFolder = { _, _ -> }, onEditFolder = {}, onNewFolderWithSource = {}, onRenameSource = {},
                    onSearchFolder = {}, onToggleFolderLock = {}, onToast = {},
                )
            }
        }
    }

    @Test
    fun homeSelectorSheetDark() {
        seedShotData()
        val entries = selectorShotEntries()
        capture("home-selector-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            val c = IdjThemeColors
            Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择分组与片源", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                HomeSourceSelectorSheetContent(
                    entries = entries, activeKey = "shotplugin", activeFolderId = "shot-folder-duanju",
                    onDismiss = {}, onSelectSource = {}, onSelectFolder = { _, _ -> }, onEditFolder = {}, onNewFolderWithSource = {}, onRenameSource = {},
                    onSearchFolder = {}, onToggleFolderLock = {}, onToast = {},
                )
            }
        }
    }

    @Test
    fun categoryFullPageLight() {
        seedShotData()
        capture("discover-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            CategoryScreen(onOpenDetail = {}, onSearch = {})
        }
    }

    @Test
    fun discoverWheelLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        capture("discover-wheel-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {})
            }
        }
    }

    @Test
    fun discoverWheelLandedLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        capture("discover-wheel-landed-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewLandedIndex = 3)
            }
        }
    }

    @Test
    fun discoverWheelSpinningLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        capture("discover-wheel-spinning-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewRotationDegrees = 140f, previewSpinning = true)
            }
        }
    }

    @Test
    fun discoverWheelWaitingLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        // Mid wait-spin: disc caught between ticks while a fresh batch is
        // being sampled; the button keeps its normal single-line size and
        // label (spinner icon only), and the static glass sheen/bezel sits
        // over the dial with the cover still readable underneath.
        capture("discover-wheel-waiting-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewRotationDegrees = 200f, previewSpinning = true)
            }
        }
    }

    @Test
    fun discoverWheelDefaultRandomLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        capture("discover-wheel-default-random-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewInitialIndex = 4)
            }
        }
    }

    @Test
    fun discoverWheelDraggingLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        // Mid-drag: rotation sits halfway between the index-2 tick (240deg)
        // and the index-1 tick (300deg) for a 6-item pool.
        capture("discover-wheel-dragging-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewRotationDegrees = 270f)
            }
        }
    }

    @Test
    fun discoverWheelCoverFallbackLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = listOf(
            shotSeries("wheel-1", "转盘剧目 1", covers[0], 45, 50_000_000L),
            shotSeries("wheel-2", "转盘剧目 2无封面", "", 50, 50_000_000L),
            shotSeries("wheel-3", "转盘剧目 3", covers[2], 55, 50_000_000L),
            shotSeries("wheel-4", "转盘剧目 4", covers[3], 60, 50_000_000L),
        )
        // Landed on item 2 whose cover is blank: title stays item 2, centre
        // cover falls back to the first usable pool cover (item 1).
        capture("discover-wheel-cover-fallback-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewLandedIndex = 1)
            }
        }
    }

    @Test
    fun searchHotRestoredLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val hot = (1..20).map { i -> shotSeries("hot-$i", "热搜剧目 $i", covers[i % covers.size], 60 + i, 90_000_000L - i * 1_000_000L) }
        // Restored landing at the 5th film (as after returning from detail):
        // centre cover, circled 05 and the integrated red needle all agree.
        capture("search-hot-restored-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            Column(Modifier.fillMaxSize().background(IdjThemeColors.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
                HotCarousel(hot = hot, onOpenDetail = {}, onSearchTitle = {}, previewPosition = 4f)
            }
        }
    }

    @Test
    fun searchHotMidDragLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val hot = (1..20).map { i -> shotSeries("hot-$i", "热搜剧目 $i", covers[i % covers.size], 60 + i, 90_000_000L - i * 1_000_000L) }
        capture("search-hot-middrag-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            Column(Modifier.fillMaxSize().background(IdjThemeColors.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
                HotCarousel(hot = hot, onOpenDetail = {}, onSearchTitle = {}, previewPosition = 2.45f)
            }
        }
    }

    @Test
    fun discoverFindPageLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        capture("discover-findpage-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            val c = IdjThemeColors
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("找片", color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    Text("榜单", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                    Spacer(Modifier.weight(1f))
                    Text("wabi红果 ▾", color = c.text, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
                    Text("搜索", color = c.text, fontSize = 13.sp)
                }
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {})
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("全部影片", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("筛选", color = c.text, fontSize = 13.sp)
                }
                pool.take(3).chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { item ->
                            PosterCell(item, null, item.tags.take(2).joinToString(" · ").ifEmpty { null }, onOpen = {}, modifier = Modifier.weight(1f).padding(bottom = 16.dp))
                        }
                    }
                }
            }
        }
    }


    @Test
    fun discoverWheelSkeletonLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val pool = (1..6).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i * 5, 50_000_000L) }
        // Synchronous skeleton first frame (assembly): wheel block is only a
        // skeleton and the below title/grid are skeletons too, before the
        // together-reveal.
        capture("discover-wheel-skeleton-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                DiscoverWheel(loadPool = { pool }, poolKey = "shot", onOpen = {}, initialPool = pool, previewLandedIndex = 3, contentReady = false)
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SkeletonBlock(Modifier.width(120.dp).height(18.dp), 6.dp)
                    Spacer(Modifier.weight(1f))
                    SkeletonBlock(Modifier.width(72.dp).height(34.dp), 17.dp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { PosterSkeleton(Modifier.weight(1f).padding(bottom = 16.dp)) }
                }
            }
        }
    }

    @Test
    fun discoverFindPageBatchBLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        // A fresh sampled batch (later-ranked films 25-30), disjoint from the
        // batch-A frame in discoverFindPageLight: wheel and grid below show
        // the same new batch together.
        val poolB = (25..30).map { i -> shotSeries("wheel-$i", "转盘剧目 $i", covers[i % covers.size], 40 + i, 50_000_000L) }
        capture("discover-findpage-batchb-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            val c = IdjThemeColors
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("找片", color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    Text("榜单", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                    Spacer(Modifier.weight(1f))
                    Text("wabi\u7ea2\u679c ▾", color = c.text, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
                    Text("搜索", color = c.text, fontSize = 13.sp)
                }
                DiscoverWheel(loadPool = { poolB }, poolKey = "shot-b", onOpen = {}, initialPool = poolB, previewLandedIndex = 3)
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("全部影片", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("筛选", color = c.text, fontSize = 13.sp)
                }
                poolB.take(3).chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { item ->
                            PosterCell(item, null, item.tags.take(2).joinToString(" \u00b7 ").ifEmpty { null }, onOpen = {}, modifier = Modifier.weight(1f).padding(bottom = 16.dp))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun discoverRank24TopLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        val items = (1..8).map { i -> shotSeries("rank24-$i", "榜单剧目 $i", covers[i % covers.size], 40 + i * 7, 90_000_000L - i * 4_000_000L) }
        capture("discover-rank24-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items.take(3).forEachIndexed { i, s ->
                        PosterCell(s, rank = i + 1, subtitle = "8850 万热度", onOpen = {}, modifier = Modifier.weight(1f))
                    }
                }
                items.drop(3).forEachIndexed { j, s -> RankRow(s, j + 4, onOpen = {}) }
            }
        }
    }

    @Test
    fun discoverRank24TailLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        capture("discover-rank24-tail-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 1) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                (19..24).forEach { rank ->
                    RankRow(shotSeries("rank24-$rank", "榜单剧目 $rank", covers[rank % covers.size], 40 + rank * 7, 90_000_000L - rank * 4_000_000L), rank, onOpen = {})
                }
            }
        }
    }

    @Test
    fun searchLandingHotLight() {
        seedShotData()
        val covers = listOf(redPoster(), bluePoster(), pinkPoster(), earthPoster())
        HotCache.hot = (1..20).map { i -> shotSeries("hot-$i", "热搜剧目 $i", covers[i % covers.size], 60 + i, 90_000_000L - i * 1_000_000L) }
        try {
            capture("search-hot-landing-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), scrollUpSwipes = 2) {
                SearchScreen(onOpenDetail = {}, initialQuery = "", onBack = {})
            }
        } finally {
            clearSearchHotCache()
        }
    }

    @Test
    fun boardFullPageLight() {
        seedShotData()
        capture("board-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            BoardScreen(board = BoardSpec.Hongguo(HGRankGenre.all, HGRankSub.hot), onBack = {}, onOpenDetail = {})
        }
    }

    @Test
    fun searchFullPageLight() {
        seedShotData()
        capture("search-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            SearchScreen(onOpenDetail = {}, initialQuery = "心野", onBack = {})
        }
    }

    @Test
    fun libraryFavoritesFullPageLight() {
        seedShotData()
        capture("favorites-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            LibraryListScreen(kind = "favorites", onBack = {}, onOpenDetail = {})
        }
    }

    @Test
    fun libraryHistoryFullPageLight() {
        seedShotData()
        capture("history-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            LibraryListScreen(kind = "history", onBack = {}, onOpenDetail = {})
        }
    }

    @Test
    fun profileFullPageLight() {
        seedShotData()
        capture("profile-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 4) {
            ProfileScreen(onOpenDetail = {})
        }
    }

    @Test
    fun profileFullPageDark() {
        seedShotData()
        capture("profile-full-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 4) {
            ProfileScreen(onOpenDetail = {})
        }
    }

    @Test
    fun sourcesFullPageLight() {
        seedShotData()
        capture("sources-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            SourcesScreen(onBack = {})
        }
    }

    @Test
    fun sourcesFullPageDark() {
        seedShotData()
        capture("sources-full-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            SourcesScreen(onBack = {})
        }
    }

    // 1.1.8 rename (boss 01:03, corrected 01:04): the upper manage entry is
    // now 「设置」 (still route "sources" / SourcesScreen), the lower entry
    // keeps 「插件」. Scrolled profile scenes bring the manage group into
    // view so both labels are judged on the real page in light and dark.
    @Test
    fun profileManageGroupLight() {
        seedShotData()
        capture("profile-manage-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 4, scrollUpSwipes = 5, swipeStepFraction = 0.018f) {
            ProfileScreen(onOpenDetail = {})
        }
    }

    @Test
    fun profileManageGroupDark() {
        seedShotData()
        capture("profile-manage-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 4, scrollUpSwipes = 5, swipeStepFraction = 0.018f) {
            ProfileScreen(onOpenDetail = {})
        }
    }

    // 1.1.7 (boss 00:10): the two parallel settings moved from SourcesScreen
    // into Download Management (outer page, first item). The production group
    // is extracted (DownloadSettingsGroup in DownloadsScreen.kt) so the rig
    // renders the exact composable. Light = changed values (3 / 24),
    // dark = defaults (5 / 16).
    @Test
    fun downloadsDownloadSettingsLight() {
        capture("downloads-download-settings-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            Column(Modifier.fillMaxWidth().background(IdjThemeColors.bg).padding(16.dp)) {
                DownloadSettingsGroup(
                    parallelEpisodes = 3, threadsPerEpisode = 24,
                    onParallelChange = {}, onParallelFinished = {},
                    onThreadsChange = {}, onThreadsFinished = {},
                )
            }
        }
    }

    @Test
    fun downloadsDownloadSettingsDark() {
        capture("downloads-download-settings-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            Column(Modifier.fillMaxWidth().background(IdjThemeColors.bg).padding(16.dp)) {
                DownloadSettingsGroup(
                    parallelEpisodes = DownloadParallelPrefs.DEFAULT_PARALLEL_EPISODES,
                    threadsPerEpisode = DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE,
                    onParallelChange = {}, onParallelFinished = {},
                    onThreadsChange = {}, onThreadsFinished = {},
                )
            }
        }
    }

    @Test
    fun pluginsFullPageLight() {
        seedShotData()
        capture("plugins-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            PluginsScreen(onBack = {})
        }
    }

    @Test
    fun toolsFullPageLight() {
        seedShotData()
        capture("tools-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            ToolLibraryScreen(onOpen = { _, _ -> }, onMarket = {})
        }
    }

    @Test
    fun toolsLoadingLight() {
        capture("tools-loading-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            ToolLibraryContent(
                entries = emptyList(), favorites = emptySet(), recent = emptyList(), history = emptyList(),
                onFavorite = {}, onOpen = {}, onMarket = {}, loading = true,
            )
        }
    }

    @Test
    fun toolsLoadingDark() {
        capture("tools-loading-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            ToolLibraryContent(
                entries = emptyList(), favorites = emptySet(), recent = emptyList(), history = emptyList(),
                onFavorite = {}, onOpen = {}, onMarket = {}, loading = true,
            )
        }
    }

    private fun shotToolEntries() = listOf(
        ToolEntry("shot-tool", "示例工具插件", ToolDescriptor(id = "clean", name = "文本清理", description = "清理多余空格和换行", mode = ToolMode.RECIPE)),
        ToolEntry("shot-tool", "示例工具插件", ToolDescriptor(id = "poster", name = "海报拼图", description = "把多张图片拼成一张", mode = ToolMode.NATIVE)),
        ToolEntry("shot-tool", "示例工具插件", ToolDescriptor(id = "page", name = "网页工具", description = "在应用内打开的网页小工具", mode = ToolMode.WEB)),
    )

    @Test
    fun toolsLoadedLight() {
        capture("tools-loaded-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            val entries = shotToolEntries()
            ToolLibraryContent(
                entries = entries, favorites = setOf(entries[0].key), recent = listOf(entries[1].key),
                history = emptyList(), onFavorite = {}, onOpen = {}, onMarket = {},
            )
        }
    }

    @Test
    fun toolsLoadedDark() {
        capture("tools-loaded-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            val entries = shotToolEntries()
            ToolLibraryContent(
                entries = entries, favorites = setOf(entries[0].key), recent = listOf(entries[1].key),
                history = emptyList(), onFavorite = {}, onOpen = {}, onMarket = {},
            )
        }
    }

    // --- update centre grouped ignore scenes (boss 2026-12-26) --------------
    // Grouped by subscription with App as its own group; group/plugin/App
    // ignore offers permanent vs this-version; ignored items stay restorable.
    private fun updateShotItem(
        id: String, name: String, current: String, new: String, subUrl: String, subName: String,
    ) = PluginUpdateItem(
        pluginId = id, name = name, currentVersion = current, newVersion = new,
        subscriptionUrl = subUrl, subscriptionName = subName,
        manifestUrl = "https://example.com/$id.idjplugin",
    )

    private fun updateShotSnapshot(
        appNew: String?, plugins: List<PluginUpdateItem>,
    ) = UpdateHubSnapshot(
        checkedAtMs = 1_700_000_000_000L,
        appTag = appNew?.let { "v$it-android" },
        appCurrentVersion = "1.1.10", appNewVersion = appNew, appLatestVersion = appNew,
        pluginUpdates = plugins, failures = emptyList(), subscriptionsChecked = 2,
    )

    private fun updateGroupedPlugins() = listOf(
        updateShotItem("com.cue.bilibili", "哔哩哔哩", "0.1.19", "0.1.20", "https://example.com/wabi.json", "Wabi-i短剧订阅源"),
        updateShotItem("com.gangxiaoji.wabihongguo", "wabi红果", "1.1.29", "1.1.30", "https://example.com/wabi.json", "Wabi-i短剧订阅源"),
        updateShotItem("com.gangxiaoji.icetv", "IceTV", "0.1.3", "0.1.4", "https://example.com/ice.json", "IceTV订阅"),
    )

    @Composable
    private fun updateSheetShotContent(
        snapshot: UpdateHubSnapshot,
        ignores: UpdateIgnores,
        ignoredSnapshot: UpdateHubSnapshot?,
    ) {
        Column(Modifier.fillMaxWidth().background(IdjThemeColors.bg).padding(16.dp)) {
            HomeUpdateSheetContent(
                detecting = false, progressText = null, snapshot = snapshot, ignores = ignores,
                ignoredSnapshot = ignoredSnapshot,
                selectedKeys = UpdateHubLogic.defaultSelectedKeys(snapshot),
                onToggleKey = { _, _ -> }, results = emptyMap(), upgrading = false,
                onRedetect = {}, onUpgradeSelected = {},
                onIgnoreApp = { _ -> }, onIgnorePlugin = { _, _ -> },
                onIgnoreGroup = { _, _, _, _ -> }, onRestoreIgnore = {},
            )
        }
    }

    @Test
    fun updateGroupedLight() {
        val snap = updateShotSnapshot("1.1.11", updateGroupedPlugins())
        capture("update-grouped-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            updateSheetShotContent(snap, UpdateIgnores(), null)
        }
    }

    @Test
    fun updateGroupedDark() {
        val snap = updateShotSnapshot("1.1.11", updateGroupedPlugins())
        capture("update-grouped-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            updateSheetShotContent(snap, UpdateIgnores(), null)
        }
    }

    @Test
    fun updateIgnoreChoiceLight() {
        capture("update-ignore-choice-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            Column(Modifier.fillMaxWidth().background(IdjThemeColors.bg).padding(16.dp)) {
                UpdateIgnoreChoicePanel(
                    message = "忽略「哔哩哔哩」的更新（v0.1.19 → v0.1.20）？\n永久忽略：今后所有版本都不再提示。\n忽略这个版本：只忽略 v0.1.20，有更新版本再提示。",
                    onPermanent = {}, onThisVersion = {}, onCancel = {},
                )
            }
        }
    }

    @Test
    fun updateIgnoreChoiceDark() {
        capture("update-ignore-choice-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            Column(Modifier.fillMaxWidth().background(IdjThemeColors.bg).padding(16.dp)) {
                UpdateIgnoreChoicePanel(
                    message = "忽略订阅「Wabi-i短剧订阅源」整组的 2 项更新？\n永久忽略：这个订阅今后所有更新都不再提示。\n忽略这个版本：只忽略组内当前检测到的版本，组内有更新版本再提示。",
                    onPermanent = {}, onThisVersion = {}, onCancel = {},
                )
            }
        }
    }

    @Test
    fun updateIgnoredLight() {
        val plugins = updateGroupedPlugins()
        val raw = updateShotSnapshot("1.1.11", plugins)
        var ignores = UpdateHubLogic.ignorePlugin(UpdateIgnores(), plugins[0], permanent = true)
        ignores = UpdateHubLogic.ignoreGroup(ignores, plugins[2].subscriptionUrl, listOf(plugins[2]), permanent = false)
        ignores = UpdateHubLogic.ignoreApp(ignores, "1.1.11", permanent = false)
        val (visible, ignored) = UpdateHubLogic.splitByIgnores(raw, ignores)
        capture("update-ignored-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            updateSheetShotContent(visible, ignores, ignored)
        }
    }

    @Test
    fun updateIgnoredDark() {
        val plugins = updateGroupedPlugins()
        val raw = updateShotSnapshot("1.1.11", plugins)
        var ignores = UpdateHubLogic.ignorePlugin(UpdateIgnores(), plugins[0], permanent = true)
        ignores = UpdateHubLogic.ignoreGroup(ignores, plugins[2].subscriptionUrl, listOf(plugins[2]), permanent = false)
        ignores = UpdateHubLogic.ignoreApp(ignores, "1.1.11", permanent = false)
        val (visible, ignored) = UpdateHubLogic.splitByIgnores(raw, ignores)
        capture("update-ignored-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            updateSheetShotContent(visible, ignores, ignored)
        }
    }

    @Test
    fun musicFullPageLight() {
        capture("music-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 2) {
            MusicHomePage(isRootTab = true, onBack = {})
        }
    }

    @Test
    fun novelFullPageLight() {
        capture("novel-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 3) {
            NovelScreen(onBack = {}, embedded = true, isRootTab = true)
        }
    }

    @Test
    fun licensesFullPageLight() {
        capture("licenses-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            LicensesScreen(onBack = {})
        }
    }

    @Test
    fun crashLogFullPageLight() {
        capture("crashlog-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            CrashLogScreen(onBack = {})
        }
    }

    @Test
    fun contentFilterFullPageLight() {
        capture("contentfilter-full-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            ContentFilterScreen(onBack = {})
        }
    }
    // --- downloads two-level scenes (1.1.5) ----------------------------------
    // Boss 21:45: 1.1.4 still expanded flat, and one drama's episodes were
    // split into repeated headers because grouping keyed on per-episode vid.
    // These scenes seed real VideoDownloadStore tasks (incl. the screenshot
    // shape: same title/cover, ep2 before ep1, different vids) and render the
    // production screens: outer one-row-per-drama list, per-drama inner page,
    // episode sheet opened on episode 237 of 260, and the detail page's
    // persistent download entry.

    private val shotDownloadIds = listOf(
        "shot-dl-a1", "shot-dl-a2", "shot-dl-a3", "shot-dl-b1", "shot-dl-b2",
        "shot-dl-c4", "shot-dl-w1", "shot-dl-w2",
        "shot-dl2-e1", "shot-dl2-e2", "shot-dl2-e3",
    )

    private fun shotDownloadTask(
        id: String, sid: String, vid: String, ep: Int, title: String, cover: String,
        state: VideoDownloadState, kind: String = "mp4Cenc",
        downloaded: Long = 0L, total: Long = 0L, segmentsDone: Int = 0, segmentsTotal: Int = 0,
        quality: String = "1080p", codec: String = "h264", error: String = "",
        relPath: String? = null, stamp: Long,
    ) = VideoDownloadTask(
        id = id, sid = sid, vid = vid, ep = ep, epTitle = "第$ep 集", page = null, media = null,
        title = title, cover = cover, quality = quality, codec = codec, kind = kind,
        state = state, downloaded = downloaded, total = total,
        segmentsDone = segmentsDone, segmentsTotal = segmentsTotal,
        relPath = relPath ?: "$id.mp4", error = error, createdAt = stamp, updatedAt = stamp,
    )

    private fun seedShotDownloads() {
        VideoDownloadStore.init(IdjApp.instance.applicationContext)
        VideoDownloadStore.snapshot().map { it.id }.forEach { VideoDownloadStore.remove(it) }
        val a = { id: String, ep: Int, mb: Double ->
            shotDownloadTask(id, "shot-dl-a", "shot-dl-a-v$ep", ep, "天物觉醒：我能刻印一切魔法", redPoster(),
                VideoDownloadState.COMPLETED, downloaded = (mb * 1024 * 1024).toLong(), total = (mb * 1024 * 1024).toLong(), stamp = 1000L + ep)
        }
        // inserted out of episode order on purpose: rows/inner pages sort 1,2,3
        VideoDownloadStore.upsert(a("shot-dl-a3", 3, 7.4))
        VideoDownloadStore.upsert(a("shot-dl-a1", 1, 22.9))
        VideoDownloadStore.upsert(a("shot-dl-a2", 2, 10.3))
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-b1", "shot-dl-b", "shot-dl-b-v1", 1, "风雨清北路", bluePoster(),
                VideoDownloadState.COMPLETED, downloaded = 500L * 1024 * 1024, total = 500L * 1024 * 1024, stamp = 9000L),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-b2", "shot-dl-b", "shot-dl-b-v2", 2, "风雨清北路", bluePoster(),
                VideoDownloadState.DOWNLOADING, downloaded = 250L * 1024 * 1024, total = 500L * 1024 * 1024, stamp = 9001L),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-c4", "shot-dl-c", "shot-dl-c-v4", 4, "心野", pinkPoster(),
                VideoDownloadState.PAUSED, kind = "hls", segmentsDone = 3, segmentsTotal = 12, stamp = 8000L),
        )
        // Boss screenshot shape: one drama, same title/cover, ep2 queued before
        // ep1, different vid per episode. Must be ONE outer row (2 active).
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-w2", "shot-dl-w", "shot-dl-w-v2", 2, "万妖图录传第十六季", earthPoster(),
                VideoDownloadState.QUEUED, stamp = 9502L),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-w1", "shot-dl-w", "shot-dl-w-v1", 1, "万妖图录传第十六季", earthPoster(),
                VideoDownloadState.QUEUED, stamp = 9501L),
        )
    }

    /** Phase-2 scenes: one drama covering a completed multi-bitrate HLS master
     *  download, a downloading DASH dual-track task, and a live playlist that
     *  download time rejected, so the inner page shows all three outcomes. */
    private fun seedShotDownloadsPhase2() {
        VideoDownloadStore.init(IdjApp.instance.applicationContext)
        VideoDownloadStore.snapshot().map { it.id }.forEach { VideoDownloadStore.remove(it) }
        val title = "二期下载验证剧"
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl2-e1", "shot-dl2", "shot-dl2-v1", 1, title, redPoster(),
                VideoDownloadState.COMPLETED, kind = "hls", quality = "原画", codec = "avc1",
                downloaded = 320L * 1024 * 1024, total = 320L * 1024 * 1024,
                segmentsDone = 48, segmentsTotal = 48, stamp = 1001L, relPath = "shot-dl2-v1.hls"),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl2-e2", "shot-dl2", "shot-dl2-v2", 2, title, redPoster(),
                VideoDownloadState.DOWNLOADING, kind = "dash", quality = "1080P", codec = "hevc",
                downloaded = 250L * 1024 * 1024, total = 800L * 1024 * 1024, stamp = 1002L,
                relPath = "shot-dl2-v2.dash"),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl2-e3", "shot-dl2", "shot-dl2-v3", 3, title, redPoster(),
                VideoDownloadState.FAILED, kind = "hls", quality = "原画", codec = "avc1",
                error = "直播内容不支持下载", stamp = 1003L, relPath = "shot-dl2-v3.hls"),
        )
    }

    /** Watched rows for the 1.1.12 download-label scenes: shot-dl-b reached ep2 (newest wins over ep1). */
    private fun seedShotWatchHistory() {
        IdjApp.instance.library.history.addAll(
            listOf(
                WatchProgress("shot-dl-b", "风雨清北路", bluePoster(), 0, 1, 42.0, 120.0, System.currentTimeMillis() - 2000),
                WatchProgress("shot-dl-b", "风雨清北路", bluePoster(), 1, 2, 10.0, 120.0, System.currentTimeMillis()),
            ),
        )
    }

    private fun clearShotDownloads() = shotDownloadIds.forEach { VideoDownloadStore.remove(it) }

    private fun shotSeriesKey(sid: String, title: String): String =
        downloadSeriesKeyForSid(VideoDownloadStore.snapshot(), sid, title)

    @Test
    fun downloadsOuterLight() {
        seedShotData()
        seedShotDownloads()
        try {
            capture("downloads-outer-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                DownloadsScreen(onBack = {}, onOpenPlayer = { _, _, _ -> })
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsOuterDark() {
        seedShotData()
        seedShotDownloads()
        try {
            capture("downloads-outer-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                DownloadsScreen(onBack = {}, onOpenPlayer = { _, _, _ -> })
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsInnerLight() {
        seedShotData()
        seedShotDownloads()
        try {
            val key = shotSeriesKey("shot-dl-w", "万妖图录传第十六季")
            capture("downloads-inner-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                DownloadsScreen(
                    onBack = {}, onOpenPlayer = { _, _, _ -> },
                    seriesKey = key, focusEp = 2,
                )
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsInnerDark() {
        seedShotData()
        seedShotDownloads()
        try {
            val key = shotSeriesKey("shot-dl-b", "风雨清北路")
            capture("downloads-inner-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                DownloadsScreen(
                    onBack = {}, onOpenPlayer = { _, _, _ -> },
                    seriesKey = key,
                )
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsInnerPhase2Light() {
        seedShotData()
        seedShotDownloadsPhase2()
        try {
            val key = shotSeriesKey("shot-dl2", "二期下载验证剧")
            capture("downloads-inner-phase2-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                DownloadsScreen(
                    onBack = {}, onOpenPlayer = { _, _, _ -> },
                    seriesKey = key,
                )
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsOuterWatchedLight() {
        seedShotData()
        seedShotDownloads()
        seedShotWatchHistory()
        try {
            capture("downloads-outer-watched-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                DownloadsScreen(onBack = {}, onOpenPlayer = { _, _, _ -> })
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsOuterWatchedDark() {
        seedShotData()
        seedShotDownloads()
        seedShotWatchHistory()
        try {
            capture("downloads-outer-watched-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                DownloadsScreen(onBack = {}, onOpenPlayer = { _, _, _ -> })
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsInnerWatchedLight() {
        seedShotData()
        seedShotDownloads()
        seedShotWatchHistory()
        try {
            val key = shotSeriesKey("shot-dl-b", "风雨清北路")
            capture("downloads-inner-watched-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                DownloadsScreen(
                    onBack = {}, onOpenPlayer = { _, _, _ -> },
                    seriesKey = key,
                )
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsInnerWatchedDark() {
        seedShotData()
        seedShotDownloads()
        seedShotWatchHistory()
        try {
            val key = shotSeriesKey("shot-dl-b", "风雨清北路")
            capture("downloads-inner-watched-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                DownloadsScreen(
                    onBack = {}, onOpenPlayer = { _, _, _ -> },
                    seriesKey = key,
                )
            }
        } finally {
            clearShotDownloads()
        }
    }

    // Whole-series delete confirmation body rendered directly (production hosts
    // it in GlassDialog; the popup host is not visible to the capture draw).
    @Composable
    private fun downloadDeleteSeriesScene() {
        val c = app.iduanju.ui.theme.IdjThemeColors
        val group = groupDownloadTasks(VideoDownloadStore.snapshot()).first { it.sid == "shot-dl-b" }
        Column(Modifier.fillMaxWidth().background(c.bg).padding(20.dp)) {
            DownloadSeriesDeleteConfirmContent(group = group, onDismiss = {}, onConfirm = {})
        }
    }

    @Test
    fun downloadsDeleteSeriesConfirmLight() {
        seedShotData()
        seedShotDownloads()
        try {
            capture("downloads-delete-series-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                downloadDeleteSeriesScene()
            }
        } finally {
            clearShotDownloads()
        }
    }

    @Test
    fun downloadsDeleteSeriesConfirmDark() {
        seedShotData()
        seedShotDownloads()
        try {
            capture("downloads-delete-series-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                downloadDeleteSeriesScene()
            }
        } finally {
            clearShotDownloads()
        }
    }

    // Episode sheet body rendered directly (the production GlassBottomSheet
    // hosts in a popup the capture draw cannot see, same route as the
    // selector scenes). 260 episodes, current ep 237: the list must open
    // scrolled to 237 with it checked, not at episode 1.
    @Composable
    private fun downloadEpisodeSheetScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-long",
                eps = (1..260).map { HGEpisode(it, "shot-vid-$it", 60, "第 $it 集") },
                startEp = 237,
                preferQuality = "1080p",
                onDismiss = {},
                onConfirm = {},
            )
        }
    }

    @Test
    fun downloadEpisodes237Light() {
        capture("download-episodes-237-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadEpisodeSheetScene()
        }
    }

    @Test
    fun downloadEpisodes237Dark() {
        capture("download-episodes-237-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadEpisodeSheetScene()
        }
    }

    // 1.1.7 (boss 00:10 screenshot): episodes already downloading must render
    // checked+locked with a state label, not selectable. Scene mirrors that
    // shot: eps 1-3 DOWNLOADING, 4 COMPLETED, 5 QUEUED, 6 PAUSED (all locked),
    // 7 FAILED (labelled reselectable), 8+ not downloaded (selectable).
    // startEp=1 is locked, so no phantom selection is pre-checked.
    @Composable
    private fun downloadPickerExistingScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-existing",
                eps = (1..20).map { HGEpisode(it, "shot-ex-vid-$it", 60, "第 $it 集") },
                startEp = 1,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.DOWNLOADING,
                    3 to VideoDownloadState.COMPLETED,
                    4 to VideoDownloadState.QUEUED,
                    5 to VideoDownloadState.PAUSED,
                    6 to VideoDownloadState.FAILED,
                ),
            )
        }
    }

    @Test
    fun downloadPickerExistingLight() {
        capture("download-picker-existing-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerExistingScene()
        }
    }

    @Test
    fun downloadPickerExistingDark() {
        capture("download-picker-existing-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerExistingScene()
        }
    }

    // 1.1.9 (boss 08:14): after tapping 「全选」on the mixed-state picker —
    // only selectable episodes (FAILED ep7 + undownloaded ep8+) are checked
    // as new selection; locked eps 1-6 stay checked+greyed with state labels
    // and are not part of the 下载所选 count.
    @Composable
    private fun downloadPickerSelectAllScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-existing",
                eps = (1..20).map { HGEpisode(it, "shot-ex-vid-$it", 60, "第 $it 集") },
                startEp = 1,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.DOWNLOADING,
                    3 to VideoDownloadState.COMPLETED,
                    4 to VideoDownloadState.QUEUED,
                    5 to VideoDownloadState.PAUSED,
                    6 to VideoDownloadState.FAILED,
                ),
                initialSelectedIndices = (6..19).toSet(),
            )
        }
    }

    @Test
    fun downloadPickerSelectAllLight() {
        capture("download-picker-selectall-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerSelectAllScene()
        }
    }

    @Test
    fun downloadPickerSelectAllDark() {
        capture("download-picker-selectall-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerSelectAllScene()
        }
    }

    // 1.1.9: after tapping 「全不选」— manual selection back to 0 集 (confirm
    // disabled), locked eps 1-6 still render checked+greyed with labels.
    @Composable
    private fun downloadPickerDeselectAllScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-existing",
                eps = (1..20).map { HGEpisode(it, "shot-ex-vid-$it", 60, "第 $it 集") },
                startEp = 1,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.DOWNLOADING,
                    3 to VideoDownloadState.COMPLETED,
                    4 to VideoDownloadState.QUEUED,
                    5 to VideoDownloadState.PAUSED,
                    6 to VideoDownloadState.FAILED,
                ),
                initialSelectedIndices = emptySet(),
            )
        }
    }

    // 1.1.10 (boss 09:24/09:25): 区间选武装态——点「区间选」后提示点起始，
    // 选第 9 集（idx 8）作锚点：格子带「起」徽标与 accent 环；网格多列排布，
    // 锁定集 1-6 灰勾带状态小字、失败集 7 红字可重选，与手动勾选可区分。
    @Composable
    private fun downloadPickerRangeScene(armed: Boolean) {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-existing",
                eps = (1..20).map { HGEpisode(it, "shot-ex-vid-$it", 60, "第 $it 集") },
                startEp = 1,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.DOWNLOADING,
                    3 to VideoDownloadState.COMPLETED,
                    4 to VideoDownloadState.QUEUED,
                    5 to VideoDownloadState.PAUSED,
                    6 to VideoDownloadState.FAILED,
                ),
                // armed: anchor on ep9 (idx 8) awaiting the end tap.
                // done: range idx 6..12 added over a manual outside pick (idx 18),
                // mode already exited.
                initialSelectedIndices = if (armed) emptySet() else setOf(18) + (6..12).toSet(),
                initialRangeMode = armed,
                initialRangeAnchor = if (armed) 8 else null,
            )
        }
    }

    @Test
    fun downloadPickerRangeStartLight() {
        capture("download-picker-range-start-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerRangeScene(armed = true)
        }
    }

    @Test
    fun downloadPickerRangeStartDark() {
        capture("download-picker-range-start-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerRangeScene(armed = true)
        }
    }

    @Test
    fun downloadPickerRangeDoneLight() {
        capture("download-picker-range-done-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerRangeScene(armed = false)
        }
    }

    @Test
    fun downloadPickerRangeDoneDark() {
        capture("download-picker-range-done-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerRangeScene(armed = false)
        }
    }

    // 1.1.11 (boss 10:12 fig1): playback drawer REOPENED at ep183 of 210 — the
    // production EpisodeRangeTabRow must scroll the selected 181-210 segment
    // into view (previously the tab row sat on 1-30 while the grid was already
    // at 181-210). First-segment variant guards the unchanged start case.
    @Composable
    private fun episodeRangeTabsScene(group: Int, currentEpNo: Int) {
        val c = IdjThemeColors
        val eps210 = (1..210).map { HGEpisode(it, "shot-range-vid-$it", 60, "第 $it 集") }
        val ranges = EpisodeGroups.ranges(eps210.size)
        val segment = ranges[group].toList()
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("全部选集（210）", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            EpisodeRangeTabRow(ranges, eps210, group, reversed = false, modifier = Modifier.padding(top = 10.dp)) {}
            LazyVerticalGrid(
                GridCells.Fixed(5),
                Modifier.fillMaxWidth().height(240.dp).padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(segment) { idx ->
                    val ep = eps210[idx]
                    Box(
                        Modifier.background(
                            if (ep.ep == currentEpNo) c.accentSoft else c.card,
                            RoundedCornerShape(10.dp),
                        ).padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${ep.ep}", color = if (ep.ep == currentEpNo) c.accent else c.text, fontSize = 14.sp)
                    }
                }
            }
        }
    }

    @Test
    fun episodeRangeTabs183Light() {
        capture("episode-range-tabs183-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            episodeRangeTabsScene(group = 6, currentEpNo = 183)
        }
    }

    @Test
    fun episodeRangeTabs183Dark() {
        capture("episode-range-tabs183-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            episodeRangeTabsScene(group = 6, currentEpNo = 183)
        }
    }

    @Test
    fun episodeRangeTabsFirstLight() {
        capture("episode-range-tabsfirst-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            episodeRangeTabsScene(group = 0, currentEpNo = 3)
        }
    }

    // 1.1.11 (boss 10:12 follow-up): download picker OPENED at ep183 of 210 —
    // same range tabs as playback: tab row lands on 181-210, grid opens
    // located at the current episode (pre-checked, uncounted if locked).
    @Composable
    private fun downloadPickerRangeTabsScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-long",
                eps = (1..210).map { HGEpisode(it, "shot-long-vid-$it", 60, "第 $it 集") },
                startEp = 183,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.COMPLETED,
                    3 to VideoDownloadState.QUEUED,
                    4 to VideoDownloadState.PAUSED,
                    5 to VideoDownloadState.COMPLETED,
                    6 to VideoDownloadState.FAILED,
                ),
            )
        }
    }

    @Test
    fun downloadPickerRangeTabs183Light() {
        capture("download-picker-rangetabs183-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerRangeTabsScene()
        }
    }

    @Test
    fun downloadPickerRangeTabs183Dark() {
        capture("download-picker-rangetabs183-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerRangeTabsScene()
        }
    }

    // 1.1.11 (boss 10:12 follow-up): AFTER 「反选」— pre-invert manual picks
    // were eps 8/9/19 (idx 7/8/18); invertible set is idx 6..19 (FAILED idx 6
    // included, locked idx 0..5 excluded), so the seeded after-state is
    // 6..19 minus {7,8,18}. Locked rows keep grey-checked labels; count in the
    // confirm button (11 集) excludes them.
    @Composable
    private fun downloadPickerInvertScene() {
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("下载集数", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            DownloadEpisodeSheetContent(
                sid = "shot-existing",
                eps = (1..20).map { HGEpisode(it, "shot-ex-vid-$it", 60, "第 $it 集") },
                startEp = 1,
                preferQuality = "自动",
                onDismiss = {},
                onConfirm = {},
                existingStates = mapOf(
                    0 to VideoDownloadState.DOWNLOADING,
                    1 to VideoDownloadState.DOWNLOADING,
                    2 to VideoDownloadState.DOWNLOADING,
                    3 to VideoDownloadState.COMPLETED,
                    4 to VideoDownloadState.QUEUED,
                    5 to VideoDownloadState.PAUSED,
                    6 to VideoDownloadState.FAILED,
                ),
                initialSelectedIndices = (6..19).toSet() - setOf(7, 8, 18),
            )
        }
    }

    @Test
    fun downloadPickerInvertLight() {
        capture("download-picker-invert-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerInvertScene()
        }
    }

    @Test
    fun downloadPickerInvertDark() {
        capture("download-picker-invert-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerInvertScene()
        }
    }

    @Test
    fun downloadPickerDeselectAllLight() {
        capture("download-picker-deselectall-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
            downloadPickerDeselectAllScene()
        }
    }

    @Test
    fun downloadPickerDeselectAllDark() {
        capture("download-picker-deselectall-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            downloadPickerDeselectAllScene()
        }
    }

    // Detail page persistent entry: the debug fixture detail (ui-detail-full)
    // with real tasks seeded for the same sid — ep2 downloading, ep1 done.
    // The entry must be present on the detail page itself (one light swipe
    // brings the action row + entry into view); it is derived live from the
    // task store, so creating a task (toast only, no navigation) makes it
    // appear and returning from the inner page leaves it in place.
    private val shotDetailDownloadIds = listOf("shot-dl-detail1", "shot-dl-detail2")

    private fun seedShotDetailDownloads() {
        VideoDownloadStore.init(IdjApp.instance.applicationContext)
        VideoDownloadStore.snapshot().map { it.id }.forEach { VideoDownloadStore.remove(it) }
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-detail2", "ui-detail-full", "shot-detail-v2", 2,
                "本地界面测试 · 非真实片源", pinkPoster(), VideoDownloadState.DOWNLOADING,
                downloaded = 60L * 1024 * 1024, total = 120L * 1024 * 1024, stamp = 7002L),
        )
        VideoDownloadStore.upsert(
            shotDownloadTask("shot-dl-detail1", "ui-detail-full", "shot-detail-v1", 1,
                "本地界面测试 · 非真实片源", pinkPoster(), VideoDownloadState.COMPLETED,
                downloaded = 110L * 1024 * 1024, total = 110L * 1024 * 1024, stamp = 7001L),
        )
    }

    private fun clearShotDetailDownloads() = shotDetailDownloadIds.forEach { VideoDownloadStore.remove(it) }

    @Test
    fun detailDownloadEntryLight() {
        seedShotData()
        seedShotDetailDownloads()
        try {
            capture("detail-download-entry-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), scrollUpSwipes = 1) {
                DetailScreen(seriesId = "ui-detail-full", onBack = {})
            }
        } finally {
            clearShotDetailDownloads()
        }
    }

    @Test
    fun detailDownloadEntryDark() {
        seedShotData()
        seedShotDetailDownloads()
        try {
            capture("detail-download-entry-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), scrollUpSwipes = 1) {
                DetailScreen(seriesId = "ui-detail-full", onBack = {})
            }
        } finally {
            clearShotDetailDownloads()
        }
    }

    // 1.1.8 (boss 00:53 screenshot): a persisted detection made before an App
    // update was installed must not keep counting that update on the home
    // badge after reopening on the new version. Scenes seed a real persisted
    // snapshot into the same SharedPreferences the home controller loads:
    // shown = recorded update strictly newer than the installed version
    // (badge 1 stays), cleared = recorded update equals the installed
    // version (badge must disappear without opening the hub).
    private fun seedBadgeSnapshot(shown: Boolean) {
        val installed = IdjApp.instance.updater.currentVersion.ifEmpty { listOf(9, 9, 9) }
        val installedText = installed.joinToString(".")
        val newerText = installed.toMutableList()
            .also { it[it.lastIndex] = it[it.lastIndex] + 1 }.joinToString(".")
        val olderText = installed.toMutableList()
            .also { if (it[it.lastIndex] > 0) it[it.lastIndex] -= 1 }.joinToString(".")
        val appNew = if (shown) newerText else installedText
        val snap = app.iduanju.update.UpdateHubSnapshot(
            checkedAtMs = System.currentTimeMillis(),
            appTag = "v$appNew-android",
            appCurrentVersion = olderText,
            appNewVersion = appNew,
            appLatestVersion = appNew,
            pluginUpdates = emptyList(),
            failures = emptyList(),
            subscriptionsChecked = 0,
        )
        IdjApp.instance.applicationContext
            .getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
            .edit().putString("updateHub.snapshot", snap.toJSON().toString()).apply()
    }

    private fun clearBadgeSnapshot() {
        IdjApp.instance.applicationContext
            .getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
            .edit().remove("updateHub.snapshot").apply()
    }

    @Test
    fun homeUpdateBadgeShownLight() {
        seedShotData()
        seedBadgeSnapshot(shown = true)
        try {
            capture("home-update-badge-shown-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            clearBadgeSnapshot()
        }
    }

    @Test
    fun homeUpdateBadgeShownDark() {
        seedShotData()
        seedBadgeSnapshot(shown = true)
        try {
            capture("home-update-badge-shown-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 0) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            clearBadgeSnapshot()
        }
    }

    @Test
    fun homeUpdateBadgeClearedLight() {
        seedShotData()
        seedBadgeSnapshot(shown = false)
        try {
            capture("home-update-badge-cleared-light", dark = false, bgArgb = 0xFFF5F5F6.toInt(), dockTab = 0) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            clearBadgeSnapshot()
        }
    }

    // --- glass transparency scenes (1.1.10) -----------------------------------
    // Boss: dragging 通透度 changed nothing on the dock because the dock veil
    // floor pinned every strength term to a constant. These scenes overlay the
    // production ymDockSurface dock (DockReplica) on a coloured poster card
    // whose title slides behind it, at strength 0 and 1 in both themes. The rig
    // has no backdrop, so the dock takes its non-live fallback fill - this
    // judges the strength mapping and label readability, never real blur.
    @Composable
    private fun glassStrengthScene() {
        val c = IdjThemeColors
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Box(
                    Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(24.dp)).background(c.accent),
                    contentAlignment = Alignment.TopStart,
                ) {
                    Text(
                        "海报卡片标题",
                        color = androidx.compose.ui.graphics.Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                Text(
                    "这行卡片标题会滑到底栏后面：清澈端应只剩模糊色块，不应看清字",
                    color = c.text,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(top = 10.dp, bottom = 96.dp),
                )
            }
            // Teal strip behind the dock so the non-live fallback alpha shows
            // against colour (over the plain page bg min/max would both read
            // white): densest at strength 0, clearly paler/tealer at 1.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp)
                    .background(c.accent),
            )
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                DockReplica(0)
            }
        }
    }

    private fun captureGlassStrength(name: String, dark: Boolean, strength: Float) {
        val originalStrength = GlassStylePref.strength
        val originalStyle = GlassStylePref.style
        try {
            GlassStylePref.update(GlassStyle.LIQUID)
            GlassStylePref.updateStrength(strength)
            capture(name, dark = dark, bgArgb = if (dark) 0xFF0A0A0C.toInt() else 0xFFF5F5F6.toInt()) {
                glassStrengthScene()
            }
        } finally {
            GlassStylePref.updateStrength(originalStrength)
            GlassStylePref.update(originalStyle)
        }
    }

    @Test
    fun glassStrengthMinLight() = captureGlassStrength("home-glass-strength-min-light", dark = false, strength = 0f)

    @Test
    fun glassStrengthMaxLight() = captureGlassStrength("home-glass-strength-max-light", dark = false, strength = 1f)

    @Test
    fun glassStrengthMinDark() = captureGlassStrength("home-glass-strength-min-dark", dark = true, strength = 0f)

    @Test
    fun glassStrengthMaxDark() = captureGlassStrength("home-glass-strength-max-dark", dark = true, strength = 1f)

    @Test
    fun homeUpdateBadgeClearedDark() {
        seedShotData()
        seedBadgeSnapshot(shown = false)
        try {
            capture("home-update-badge-cleared-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt(), dockTab = 0) {
                HomeScreen(onOpenDetail = { _, _ -> }, onSearch = {}, onPlay = { _, _ -> }, onOpenManga = {}, onImmersiveChanged = {})
            }
        } finally {
            clearBadgeSnapshot()
        }
    }

    // --- liquid sheet glass + channel adult-filter scenes (1.1.10) ----------
    // Boss: selector & channel sheets should take the same liquid glass as
    // the dock, following 通透度, and locked channel management must show no
    // adult folder/source/counts. GlassBottomSheet is a popup window the rig
    // cannot capture, so these scenes render the real sheet bodies inside a
    // replica panel using production overlaySurface(liquidSheet = true) over
    // a fake poster. The rig has no window blur/behind backdrop: this judges
    // the alpha mapping, readability and filtering, never real blur/refraction.
    @Composable
    private fun sheetGlassReplica(title: String, content: @Composable () -> Unit) {
        val c = IdjThemeColors
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(c.accent)) {
                Text(
                    "背后海报标题不该透清",
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(22.dp),
                )
                Text(
                    "第二行海报字也会被面板盖住",
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(start = 22.dp, top = 120.dp),
                )
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .overlaySurface(SheetShape, liquidSheet = true)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("完成", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) { content() }
            }
        }
    }

    private fun setAdultGate(unlocked: Boolean) {
        if (HomeAdultAccess.state.unlocked != unlocked) tapAdultGate(5)
    }

    private fun captureSelectorGlass(name: String, dark: Boolean, strength: Float) {
        val originalStrength = GlassStylePref.strength
        val originalStyle = GlassStylePref.style
        try {
            GlassStylePref.update(GlassStyle.LIQUID)
            GlassStylePref.updateStrength(strength)
            seedShotData()
            val entries = selectorShotEntries()
            capture(name, dark = dark, bgArgb = if (dark) 0xFF0A0A0C.toInt() else 0xFFF5F5F6.toInt()) {
                sheetGlassReplica("选择分组与片源") {
                    HomeSourceSelectorSheetContent(
                        entries = entries, activeKey = "shotplugin", activeFolderId = "shot-folder-duanju",
                        onDismiss = {}, onSelectSource = {}, onSelectFolder = { _, _ -> }, onEditFolder = {}, onNewFolderWithSource = {}, onRenameSource = {},
                        onSearchFolder = {}, onToggleFolderLock = {}, onToast = {},
                    )
                }
            }
        } finally {
            GlassStylePref.updateStrength(originalStrength)
            GlassStylePref.update(originalStyle)
        }
    }

    @Test
    fun selectorGlassLight() = captureSelectorGlass("home-selector-glass-light", dark = false, strength = 0.72f)

    @Test
    fun selectorGlassDark() = captureSelectorGlass("home-selector-glass-dark", dark = true, strength = 0.72f)

    @Test
    fun selectorGlassMinLight() = captureSelectorGlass("home-selector-glass-min-light", dark = false, strength = 0f)

    @Test
    fun selectorGlassMaxLight() = captureSelectorGlass("home-selector-glass-max-light", dark = false, strength = 1f)

    private fun captureChannelGlass(name: String, dark: Boolean, strength: Float, unlocked: Boolean) {
        val originalStrength = GlassStylePref.strength
        val originalStyle = GlassStylePref.style
        val originalUnlocked = HomeAdultAccess.state.unlocked
        try {
            seedShotData()
            val ia = IdjApp.instance
            val suffix = System.nanoTime().toString()
            val plugin = ia.plugins.plugins.first { it.id == "shotplugin" }
            val ordinaryKeys = listOf("a", "b", "c").map { "plugin:shotchan-$suffix-$it" }
            val adultKeys = listOf("a", "b").map { "plugin:shotadult-$suffix-$it" }
            ia.settings.createFolder(name = "普通分组", sourceKeys = ordinaryKeys, adult = false)
            ia.settings.createFolder(
                name = "18+", sourceKeys = adultKeys, adult = true,
                confirmedSourceKeys = adultKeys,
            )
            fun src(key: String, label: String) = HomePageRef(key, label, plugin, HomePageKind.PLUGIN)
            val ordinary = listOf(
                src(ordinaryKeys[0], "普通源甲"),
                src(ordinaryKeys[1], "普通源乙"),
                src(ordinaryKeys[2], "普通源丙"),
            )
            val all = ordinary + listOf(src(adultKeys[0], "隐藏源甲"), src(adultKeys[1], "隐藏源乙"))
            val visible = if (unlocked) all else ordinary
            setAdultGate(unlocked)
            GlassStylePref.update(GlassStyle.LIQUID)
            GlassStylePref.updateStrength(strength)
            capture(name, dark = dark, bgArgb = if (dark) 0xFF0A0A0C.toInt() else 0xFFF5F5F6.toInt()) {
                sheetGlassReplica("频道管理") {
                    ChannelSheetContent(
                        allItems = all, visibleItems = visible, currentKey = ordinaryKeys[0],
                        onDismiss = {}, onPickKey = { _, _ -> },
                    )
                }
            }
        } finally {
            setAdultGate(originalUnlocked)
            GlassStylePref.updateStrength(originalStrength)
            GlassStylePref.update(originalStyle)
        }
    }

    @Test
    fun channelGlassLockedLight() =
        captureChannelGlass("home-channel-glass-locked-light", dark = false, strength = 0.72f, unlocked = false)

    @Test
    fun channelGlassLockedDark() =
        captureChannelGlass("home-channel-glass-locked-dark", dark = true, strength = 0.72f, unlocked = false)

    @Test
    fun channelGlassMinLight() =
        captureChannelGlass("home-channel-glass-min-light", dark = false, strength = 0f, unlocked = false)

    @Test
    fun channelGlassMaxLight() =
        captureChannelGlass("home-channel-glass-max-light", dark = false, strength = 1f, unlocked = false)

    @Test
    fun channelGlassUnlockedLight() =
        captureChannelGlass("home-channel-glass-unlocked-light", dark = false, strength = 0.72f, unlocked = true)

    // --- chase-drama scenes (档2追剧推荐版) ------------------------------------

    private fun seedShotChase(): List<String> {
        val store = IdjApp.instance.chase
        val now = System.currentTimeMillis()
        val s1 = "shot-chase-main"
        val s2 = "shot-chase-fail"
        store.enable(
            sid = s1, title = "长安夜话第二季", cover = pinkPoster(), seasonNumber = 2,
            knownEpisodes = 80, knownSeasonSids = setOf(s1, "shot-chase-s1"), sourceLabel = "wabi红果", now = now - 86_400_000L,
        )
        store.applyEpisodeCheck(s1, s1, 83, now - 7_200_000L)
        store.applySeasonCheck(s1, "shot-chase-s3", 3, "长安夜话第三季", earthPoster(), now - 3_600_000L)
        // 疑似很多时第一条正在追仍须在列表上方可见：候选子行挂在 s1 正下方（老板 2026-12-28 改版）。
        store.addSuggestion(
            ChaseSuggestion(
                id = ChaseLogic.suggestionId(s1, "shot-chase-cand4"), entrySid = s1,
                candidateSid = "shot-chase-cand4", candidateTitle = "长安夜话第四季", candidateCover = bluePoster(),
                candidateSeason = 4, candidateEpisodes = 32, sourceLabel = "多多红果",
                kind = "season", detectedAt = now - 3_500_000L,
            )
        )
        store.addSuggestion(
            ChaseSuggestion(
                id = ChaseLogic.suggestionId(s1, "shot-chase-cand5"), entrySid = s1,
                candidateSid = "shot-chase-cand5", candidateTitle = "长安夜话第五季", candidateCover = earthPoster(),
                candidateSeason = 5, candidateEpisodes = 6, sourceLabel = "黄果",
                kind = "season", detectedAt = now - 3_400_000L,
            )
        )
        // 同一候选来源（多多红果）同基名第6季：与第4季合并为一条子行，季集写全（第4季32集 · 第6季3集）。
        store.addSuggestion(
            ChaseSuggestion(
                id = ChaseLogic.suggestionId(s1, "shot-chase-cand6"), entrySid = s1,
                candidateSid = "shot-chase-cand6", candidateTitle = "长安夜话第六季", candidateCover = pinkPoster(),
                candidateSeason = 6, candidateEpisodes = 3, sourceLabel = "多多红果",
                kind = "season", detectedAt = now - 3_300_000L,
            )
        )
        store.enable(
            sid = s2, title = "雾都回声", cover = redPoster(), seasonNumber = 1,
            knownEpisodes = 40, knownSeasonSids = setOf(s2), sourceLabel = "wabi红果", now = now - 172_800_000L,
        )
        store.recordSuccess(s2, now - 21_600_000L)
        store.recordFailure(s2, "详情加载超时", now - 21_000_000L)
        store.addSuggestion(
            ChaseSuggestion(
                id = ChaseLogic.suggestionId(s2, "shot-chase-cand"), entrySid = s2,
                candidateSid = "shot-chase-cand", candidateTitle = "雾都回声第二季", candidateCover = bluePoster(),
                candidateSeason = 2, candidateEpisodes = 24, sourceLabel = "多多红果",
                kind = "season", detectedAt = now - 21_540_000L,
            )
        )
        // 同源同基名另一季条目：与 s1 在正在追列表合并为一行（最新第3季 · 已知104集），基线各自保留。
        store.enable(
            sid = "shot-chase-s3", title = "长安夜话第三季", cover = earthPoster(), seasonNumber = 3,
            knownEpisodes = 24, knownSeasonSids = setOf("shot-chase-s3", s1), sourceLabel = "wabi红果", now = now - 3_000_000L,
        )
        store.touchLastCheck(now - 21_000_000L)
        return listOf(s1, s2, "shot-chase-s3")
    }

    private fun clearShotChase(sids: List<String>) {
        val store = IdjApp.instance.chase
        sids.forEach { store.disable(it) }
    }

    @Test
    fun chaseListLight() {
        val sids = seedShotChase()
        try {
            capture("chase-list-light", dark = false, bgArgb = 0xFFF5F5F6.toInt()) {
                LibraryListScreen(kind = "chase", onBack = {}, onOpenDetail = {})
            }
        } finally {
            clearShotChase(sids)
        }
    }

    @Test
    fun chaseListDark() {
        val sids = seedShotChase()
        try {
            capture("chase-list-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
                LibraryListScreen(kind = "chase", onBack = {}, onOpenDetail = {})
            }
        } finally {
            clearShotChase(sids)
        }
    }

    @Test
    fun chaseEmptyDark() {
        capture("chase-empty-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
            LibraryListScreen(kind = "chase", onBack = {}, onOpenDetail = {})
        }
    }

}
