package app.iduanju.ui.player

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.iduanju.BuildConfig
import app.iduanju.ui.UiEvidence
import app.iduanju.ui.components.LayoutMetrics

internal enum class PlayerPanel(val id: String) {
    Episodes("episodes"), Speed("speed"), Quality("quality"), Tracks("audio"), More("more"), Danmaku("danmaku"), Channels("channels"), Guide("guide");

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

/** View state of the player screen: chrome, the one open panel, lock, aspect, gestures. */
@Stable
internal class PlayerUi(private val ctx: Context) {
    var showChrome by mutableStateOf(true)
    /** One panel at a time. */
    var panel by mutableStateOf(if (BuildConfig.DEBUG) PlayerPanel.of(UiEvidence.panel) else null)
    var locked by mutableStateOf(false)
    var danmaku by mutableStateOf(PlayerPrefs.getDanmaku(ctx))
        private set
    var fill by mutableStateOf(PlayerPrefs.getFillMode(ctx))
        private set
    var padDrawerOpen by mutableStateOf(true)
    var showTech by mutableStateOf(false)
    /** Landscape live: the channel drawer on the right edge. */
    var channelDrawer by mutableStateOf(false)
    /** null = follow the sensor, true / false = chosen by hand. */
    var manualLandscape by mutableStateOf<Boolean?>(null)
    /** Monotonic timestamp of the latest manual orientation toggle (prevents instant sensor bounce-back). */
    var manualLandscapeChangedAtMs: Long = 0L
    /** Vertical offset (px) of the video while the centre zone is dragged; read in draw / layout only. */
    var dragY by mutableFloatStateOf(0f)

    fun toggle(p: PlayerPanel) { panel = if (panel == p) null else p }
    fun applyFill(on: Boolean) { fill = on; PlayerPrefs.setFillMode(ctx, on) }
    fun applyDanmaku(on: Boolean) { danmaku = on; PlayerPrefs.setDanmaku(ctx, on) }
}

/** Sizes of the chrome for phone portrait / phone landscape / tablet. */
@Stable
internal class PlayerDimens(val metrics: LayoutMetrics) {
    val tablet: Boolean get() = metrics.isTablet
    val landscape: Boolean get() = metrics.isLandscape
    /** Landscape phones and every tablet get the floating console; portrait phones keep the short-drama layout. */
    val wide: Boolean get() = landscape || tablet
    val button: Dp get() = if (tablet) 48.dp else 42.dp
    val buttonIcon: Dp get() = if (tablet) 22.dp else 20.dp
    val pad: Dp get() = when { tablet && landscape -> 32.dp; landscape -> 52.dp; tablet -> 24.dp; else -> 14.dp }
    val main: Dp get() = when { tablet -> 76.dp; landscape -> 64.dp; else -> 68.dp }
    val side: Dp get() = if (tablet) 48.dp else 44.dp
}

internal enum class PlayerChromeProfile(val densityScale: Float) {
    Standard(1f), CompactInline(0.82f),
}

/** Shrink chrome only in a bounded, horizontal inline video; fullscreen and portrait keep the standard profile. */
internal fun playerChromeProfile(
    inlinePlayer: Boolean,
    fullscreen: Boolean,
    aspectRatio: Float,
    widthDp: Float,
    heightDp: Float,
): PlayerChromeProfile = if (
    inlinePlayer && !fullscreen && aspectRatio.isFinite() && aspectRatio >= 1.5f &&
    widthDp.isFinite() && widthDp > 0f && widthDp <= 640f &&
    heightDp.isFinite() && heightDp > 0f && heightDp <= 360f
) PlayerChromeProfile.CompactInline else PlayerChromeProfile.Standard

/** Effective danmaku sizing for one player stage, in dp / sp units (already density-normalised). */
internal data class DanmakuGeometry(
    val fontSp: Float,
    val laneHeightDp: Float,
    val laneTopDp: Float,
    val usableHeightDp: Float,
    val rows: Int,
)

/**
 * Size danmaku from the stage that actually shows it.
 *
 * A short embedded (inline) stage must not reuse the fullscreen font: scale the user's font
 * down in proportion to the stage height (360dp reference, never upscale, floored so text
 * stays readable), and never let a window-relative top offset (status bar + top bar, meant
 * for a full-screen stage) push the first lane into the middle of a short stage. For stages
 * at least 360dp tall this returns the user's font and the requested top unchanged, so
 * fullscreen and TV behaviour is preserved. Pure function of the inputs: switching between
 * embedded and fullscreen recomputes it from the new stage height.
 */
internal fun danmakuGeometry(
    containerHeightDp: Float,
    requestedLaneTopDp: Float,
    bottomLimitDp: Float,
    areaFraction: Float,
    userFontSp: Float,
    avoidSubtitle: Boolean,
): DanmakuGeometry {
    val height = if (containerHeightDp.isFinite() && containerHeightDp > 0f) containerHeightDp else 360f
    val fontSp = (userFontSp.coerceAtLeast(1f) * (height / 360f).coerceIn(0.5f, 1f))
    val laneH = fontSp * 1.55f
    val maxTop = maxOf(height * 0.25f, laneH)
    val laneTop = requestedLaneTopDp.coerceIn(0f, maxTop).coerceAtMost((height - laneH).coerceAtLeast(0f))
    val availableH = (height - laneTop).coerceAtLeast(0f)
    val subtitleGuard = if (avoidSubtitle) maxOf(height * 0.18f, minOf(72f, height * 0.30f)) else 0f
    val baseBottom = minOf(bottomLimitDp, height * 0.08f)
    val bottomReserve = if (avoidSubtitle) maxOf(subtitleGuard, baseBottom) else baseBottom
    val usableH = (availableH - bottomReserve).coerceAtLeast(laneH)
    val maxRows = (usableH / laneH).toInt().coerceIn(1, 40)
    val targetH = (availableH * areaFraction.coerceIn(0f, 1f)).coerceAtMost(usableH).coerceAtLeast(laneH)
    val rows = (targetH / laneH).toInt().coerceIn(1, maxRows)
    return DanmakuGeometry(fontSp = fontSp, laneHeightDp = laneH, laneTopDp = laneTop, usableHeightDp = usableH, rows = rows)
}

/** A tablet already in sensor landscape has nothing to exit; phones and portrait layouts always expose the toggle. */
internal fun canTogglePlayerOrientation(tablet: Boolean, landscape: Boolean, manualLandscape: Boolean?): Boolean =
    !(tablet && landscape && manualLandscape != true)

/** Base colour of every glass surface over video. */
internal val PlayerGlass = Color(0xFF15171C)

internal fun fmtClock(ms: Long): String {
    val s = (ms.coerceAtLeast(0L) / 1000).toInt(); val h = s / 3600; val m = s / 60 % 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}

internal fun speedText(s: Float): String = if (s == 1f) "1.0×" else "${s}×".replace(".0×", "×")
