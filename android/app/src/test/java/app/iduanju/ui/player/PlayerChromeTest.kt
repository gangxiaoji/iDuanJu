package app.iduanju.ui.player

import android.content.pm.ActivityInfo
import android.view.OrientationEventListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerChromeTest {
    @Test
    fun orientationToggleAlwaysEnabledForPhones() {
        assertTrue(canTogglePlayerOrientation(tablet = false, landscape = false, manualLandscape = null))
        assertTrue(canTogglePlayerOrientation(tablet = false, landscape = true, manualLandscape = null))
        assertTrue(canTogglePlayerOrientation(tablet = false, landscape = true, manualLandscape = true))
        assertTrue(canTogglePlayerOrientation(tablet = true, landscape = false, manualLandscape = null))
        assertTrue(canTogglePlayerOrientation(tablet = true, landscape = true, manualLandscape = true))
        assertFalse(canTogglePlayerOrientation(tablet = true, landscape = true, manualLandscape = null))
    }

    @Test
    fun portraitEpisodePillTextFormatsRegularShiftedAndQueued() {
        assertEquals("第 100/120 集", portraitEpisodePillText(queued = false, epIndex = 99, episodeEp = 100, total = 120, shifted = false))
        assertEquals("第 1/12 集", portraitEpisodePillText(queued = false, epIndex = 0, episodeEp = 13, total = 12, shifted = true))
        assertEquals("章节 12/200", portraitEpisodePillText(queued = true, epIndex = 11, episodeEp = null, total = 200, shifted = false))
        assertEquals("选集", portraitEpisodePillText(queued = false, epIndex = 0, episodeEp = 1, total = 1, shifted = false))
    }

    @Test
    fun portraitDockPillTextsCarryVisibleLabels() {
        assertEquals("倍速 1.0×", portraitSpeedPillText("1.0×"))
        assertEquals("倍速 1.5×", portraitSpeedPillText("1.5×"))
        assertEquals("弹幕开", portraitDanmakuPillText(danmakuCapable = true, danmakuOn = true))
        assertEquals("弹幕关", portraitDanmakuPillText(danmakuCapable = true, danmakuOn = false))
        assertEquals("弹幕", portraitDanmakuPillText(danmakuCapable = false, danmakuOn = false))
        assertEquals("全屏", portraitFullscreenPillText(fullscreen = false))
        assertEquals("退出全屏", portraitFullscreenPillText(fullscreen = true))
    }

    @Test
    fun compactChromeAppliesOnlyToSmallHorizontalInlineWindow() {
        assertEquals(PlayerChromeProfile.CompactInline, playerChromeProfile(true, false, 16f / 9f, 393f, 221f))
        assertEquals(0.82f, PlayerChromeProfile.CompactInline.densityScale)
        assertEquals(PlayerChromeProfile.Standard, playerChromeProfile(true, false, 9f / 16f, 221f, 393f))
        assertEquals(PlayerChromeProfile.Standard, playerChromeProfile(true, true, 16f / 9f, 393f, 221f))
        assertEquals(PlayerChromeProfile.Standard, playerChromeProfile(false, false, 16f / 9f, 393f, 221f))
        assertEquals(PlayerChromeProfile.Standard, playerChromeProfile(true, false, 16f / 9f, 800f, 450f))
        assertEquals(PlayerChromeProfile.Standard, playerChromeProfile(true, false, 1.4f, 393f, 280f))
    }

    @Test
    fun playerOrientationUsesFixedLandscapeAndPortraitPhoneDefault() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, defaultAppOrientation(smallestScreenWidthDp = 412))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, defaultAppOrientation(smallestScreenWidthDp = 600))

        // Landscape follows the sensor (either sideways direction, boss 2026-12-30)
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolvePlayerOrientation(locked = false, manual = true, lockPortraitAutoRotate = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolvePlayerOrientation(locked = false, manual = true, lockPortraitAutoRotate = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_USER,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LOCKED,
            resolvePlayerOrientation(locked = true, manual = true, lockPortraitAutoRotate = false),
        )
    }

    @Test
    fun playerEntryOrientationFollowsContentOnPhones() {
        // Boss 2026-12-25: entering fullscreen playback follows the content instead of
        // always entering portrait. Known landscape content (aspect > 1, so no portrait
        // hold) with no manual override must force landscape, not sensor-follow USER.
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = false, contentLandscape = true),
        )
        // Portrait content stays portrait (the caller also sets the portrait hold).
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = true, contentLandscape = false),
        )
        // Unknown aspect before first frame: the portrait hold still wins over an
        // inferred-landscape guess, so playback never rotates landscape -> portrait
        // mid-load; once the real aspect arrives the hold drops and landscape applies.
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = true, contentLandscape = true),
        )
        // Manual override beats the content direction both ways: the orientation
        // toggle stays authoritative over content-forced landscape.
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            resolvePlayerOrientation(locked = false, manual = false, lockPortraitAutoRotate = false, contentLandscape = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolvePlayerOrientation(locked = false, manual = true, lockPortraitAutoRotate = true, contentLandscape = false),
        )
        // Screen lock beats everything, content included.
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LOCKED,
            resolvePlayerOrientation(locked = true, manual = null, lockPortraitAutoRotate = false, contentLandscape = true),
        )
        // Tablets pass contentLandscape = false and keep sensor-follow (pad drawer path).
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_USER,
            resolvePlayerOrientation(locked = false, manual = null, lockPortraitAutoRotate = false, contentLandscape = false),
        )
        // Leaving playback restores the app default (existing dispose path): portrait
        // on phones, unrestricted on tablets, so exit never sticks in landscape.
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, defaultAppOrientation(smallestScreenWidthDp = 412))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, defaultAppOrientation(smallestScreenWidthDp = 600))
    }

    @Test
    fun playerLeaveRestoresDefaultOrientationBeforeNavigating() {
        // Boss 10:12 fig2: leaving landscape fullscreen must request the app
        // default BEFORE the pop composes the page underneath. A phone
        // restores portrait; a tablet/foldable restores unspecified (manual
        // rotation after exit keeps working); an embedded inline player must
        // NOT restore here — its own fullscreen exit restores the saved
        // request (null = no leave-restore at this layer).
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, playerLeaveRestoreOrientation(412, inline = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, playerLeaveRestoreOrientation(600, inline = false))
        assertEquals(null, playerLeaveRestoreOrientation(412, inline = true))
        assertEquals(null, playerLeaveRestoreOrientation(600, inline = true))
        // The restore target never sticks in landscape: content-forced
        // landscape leaving on a phone lands on portrait, not USER/LANDSCAPE.
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            playerLeaveRestoreOrientation(412, inline = false),
        )
    }

    @Test
    fun orientationReleaseTrackerNeverSnapsPortraitVideoBackAndDebouncesHandoff() {
        val tracker = OrientationReleaseTracker(settleCooldownMs = 600L, holdDurationMs = 450L)
        // Portrait video manually toggled to landscape must NEVER release back to portrait when phone is held sideways
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = 90,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = true,
                autoRotateEnabled = true,
                nowMs = 5_000L,
                manualChangedAtMs = 1_000L,
            ),
        )

        // During post-tap settle cooldown (<600ms), ignore sensor samples
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = 90,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 1_500L,
                manualChangedAtMs = 1_000L,
            ),
        )

        // Marginal tilt (62 deg, below Android WindowManager's landscape threshold) must NOT release
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = 62,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 3_000L,
                manualChangedAtMs = 1_000L,
            ),
        )

        // Sustained steady sideways reading (90 deg for >=450ms) releases cleanly to SCREEN_ORIENTATION_USER
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = 90,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 2_000L,
                manualChangedAtMs = 1_000L,
            ),
        )
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = 88,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 2_300L,
                manualChangedAtMs = 1_000L,
            ),
        )
        assertTrue(
            tracker.shouldReleaseManual(
                orientationDeg = 92,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 2_460L,
                manualChangedAtMs = 1_000L,
            ),
        )

        // Unknown orientation resets hold timer
        assertFalse(
            tracker.shouldReleaseManual(
                orientationDeg = OrientationEventListener.ORIENTATION_UNKNOWN,
                manualTargetLandscape = true,
                lockPortraitAutoRotate = false,
                autoRotateEnabled = true,
                nowMs = 2_500L,
                manualChangedAtMs = 1_000L,
            ),
        )
    }

    @Test
    fun playbackClockSeekHoldPreventsZeroSnapAndPreservesPositiveDuration() {
        val clock = PlaybackClock()
        clock.updateFromPlayer(rawPosMs = 30_000L, rawDurMs = 3_600_000L, rawBufferedMs = 60_000L, live = false, buffering = false, nowMs = 1_000L)
        assertEquals(30_000L, clock.pos)
        assertEquals(3_600_000L, clock.dur)

        // User drags scrubber to 30:00 (1,800,000 ms)
        clock.beginSeekHold(targetMs = 1_800_000L, nowMs = 2_000L)
        assertEquals(1_800_000L, clock.pos)

        // Mid-seek: ExoPlayer reports 0ms position and C.TIME_UNSET (<0) duration while buffering
        clock.updateFromPlayer(rawPosMs = 0L, rawDurMs = Long.MIN_VALUE + 1, rawBufferedMs = 0L, live = false, buffering = true, nowMs = 2_500L)
        assertEquals("Scrubber must hold seek target instead of snapping to 0", 1_800_000L, clock.pos)
        assertEquals("Known duration must be preserved across transient TIME_UNSET", 3_600_000L, clock.dur)

        // Even past soft 3s window, keep holding while still buffering on long network seek
        clock.updateFromPlayer(rawPosMs = 0L, rawDurMs = 3_600_000L, rawBufferedMs = 0L, live = false, buffering = true, nowMs = 6_000L)
        assertEquals(1_800_000L, clock.pos)

        // Once engine is READY near target, release hold and follow actual playback position
        clock.updateFromPlayer(rawPosMs = 1_800_400L, rawDurMs = 3_600_000L, rawBufferedMs = 1_820_000L, live = false, buffering = false, nowMs = 6_500L)
        assertEquals(1_800_400L, clock.pos)
        assertEquals(null, clock.activeSeekTargetMs(nowMs = 6_500L))
    }

    @Test
    fun embeddedStageScalesFontWithHeightAndStartsLanesAtTop() {
        // ~202dp-tall inline stage (16:9 across a phone): the legacy window-relative
        // top (status bar + top bar, ~76dp) must not survive as the first-lane offset.
        val legacyTop = danmakuGeometry(
            containerHeightDp = 202f, requestedLaneTopDp = 76f, bottomLimitDp = 210f,
            areaFraction = 0.25f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(16f * 202f / 360f, legacyTop.fontSp, 0.05f)
        assertEquals(202f * 0.25f, legacyTop.laneTopDp, 0.05f)
        assertTrue(legacyTop.laneTopDp + legacyTop.laneHeightDp / 2f < 202f * 0.35f)
        assertEquals(2, legacyTop.rows)

        // The embedded caller now passes a stage-relative top: quarter area still
        // gets multiple rows starting at the top instead of one row mid-screen.
        val quarter = danmakuGeometry(
            containerHeightDp = 202f, requestedLaneTopDp = 10f, bottomLimitDp = 210f,
            areaFraction = 0.25f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(10f, quarter.laneTopDp, 0.05f)
        assertEquals(16f * 202f / 360f, quarter.fontSp, 0.05f)
        assertEquals(3, quarter.rows)

        val half = danmakuGeometry(
            containerHeightDp = 202f, requestedLaneTopDp = 10f, bottomLimitDp = 210f,
            areaFraction = 0.50f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(6, half.rows)
        assertTrue(half.rows > quarter.rows)
    }

    @Test
    fun fullscreenStagesKeepUserFontAndRequestedTop() {
        val landscape = danmakuGeometry(
            containerHeightDp = 393f, requestedLaneTopDp = 16f, bottomLimitDp = 96f,
            areaFraction = 0.34f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(16f, landscape.fontSp, 0.001f)
        assertEquals(16f, landscape.laneTopDp, 0.001f)
        assertEquals(5, landscape.rows)

        val portrait = danmakuGeometry(
            containerHeightDp = 851f, requestedLaneTopDp = 76f, bottomLimitDp = 210f,
            areaFraction = 0.34f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(16f, portrait.fontSp, 0.001f)
        assertEquals(76f, portrait.laneTopDp, 0.001f)
        assertEquals(10, portrait.rows)
    }

    @Test
    fun tinyOrUnknownStageHeightFallsBackSanely() {
        val tiny = danmakuGeometry(
            containerHeightDp = 120f, requestedLaneTopDp = 10f, bottomLimitDp = 210f,
            areaFraction = 0.25f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(8f, tiny.fontSp, 0.001f)
        assertEquals(2, tiny.rows)

        val unknown = danmakuGeometry(
            containerHeightDp = 0f, requestedLaneTopDp = 16f, bottomLimitDp = 96f,
            areaFraction = 0.34f, userFontSp = 16f, avoidSubtitle = true,
        )
        assertEquals(16f, unknown.fontSp, 0.001f)
        assertTrue(unknown.rows >= 1)
    }
}
