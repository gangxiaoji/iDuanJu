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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.data.WatchProgress
import app.iduanju.ui.category.PosterCell
import app.iduanju.ui.components.LayoutMetrics
import app.iduanju.ui.components.LocalLayoutMetrics
import app.iduanju.ui.detail.DetailPosterHero
import app.iduanju.ui.home.ContinueRow
import app.iduanju.ui.home.PosterHero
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
            // Distant hills + a "figure" block so the crop is not a flat field.
            canvas.drawRect(0f, 300f, 300f, 340f, shapes)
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
    private fun capture(name: String, dark: Boolean, bgArgb: Int, content: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            IdjTheme(dark = dark) {
                CompositionLocalProvider(
                    LocalLayoutMetrics provides LayoutMetrics(widthDp = 411, heightDp = 891, smallestWidthDp = 411),
                ) {
                    val c = IdjThemeColors
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(c.bg),
                    ) {
                        Column(Modifier.fillMaxWidth()) { content() }
                    }
                }
            }
        }
        var latest: Bitmap? = null
        var lastError: String? = null
        var ready = false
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
                    if (diff > 30 && stablePolls >= 3) ready = true
                } else {
                    candidate.recycle()
                }
            }.onFailure { lastError = "${it::class.simpleName}: ${it.message}" }
            if (!ready) Thread.sleep(150)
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
        DetailPosterHero(
            d = d,
            sid = "shot-detail",
            startEp = 0,
            eps = eps,
            playTitle = "继续第 1 集",
            resumeFraction = 0f,
            canSwitchSource = false,
            onSwitchSource = {},
            onPlay = { _, _ -> },
            showActions = true,
            topInset = true,
            horizontalPadding = 20.dp,
        )
        // Body below the hero on the plain page ground: the hero melt must end
        // exactly here with no tinted rectangle continuing under the synopsis.
        val c = IdjThemeColors
        Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text(synopsis, color = c.text, fontSize = 15.sp, lineHeight = 23.sp)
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

    @Test
    fun homeImmersiveHeroDarkTheme() {
        capture("home-hero-dark", dark = true, bgArgb = 0xFF0A0A0C.toInt()) {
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
