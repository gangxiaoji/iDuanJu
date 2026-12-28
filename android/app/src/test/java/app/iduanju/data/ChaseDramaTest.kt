package app.iduanju.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import app.iduanju.IdjApp

@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
class ChaseDramaTest {

    private lateinit var app: Context
    private lateinit var store: ChaseStore

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ChaseStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        store = ChaseStore(app)
    }

    private fun enable(sid: String = "111", title: String = "长安夜话第二季", eps: Int = 80) = store.enable(
        sid = sid, title = title, cover = "", seasonNumber = 2, knownEpisodes = eps,
        knownSeasonSids = setOf(sid, "110"), sourceLabel = "wabi红果", now = 1_000L,
    )

    @Test
    fun pureLogicEpisodeRangeAndSeason() {
        assertNull(ChaseLogic.episodeRange(80, 80))
        assertNull(ChaseLogic.episodeRange(80, 79))
        assertEquals(81..83, ChaseLogic.episodeRange(80, 83))
        assertTrue(ChaseLogic.isNewSeason(3, 2, "333", setOf("111", "222")))
        assertFalse(ChaseLogic.isNewSeason(2, 2, "333", setOf("111", "222")))
        assertFalse(ChaseLogic.isNewSeason(3, 3, "333", setOf("111")))
        assertFalse(ChaseLogic.isNewSeason(3, 2, "222", setOf("111", "222")))
    }

    @Test
    fun pureLogicSuggestionKind() {
        val base = seasonMergeBaseKey("长安夜话第二季")
        assertEquals("season", ChaseLogic.suggestionKind(seasonMergeBaseKey("长安夜话第三季"), base!!, 3, 2))
        assertEquals("same", ChaseLogic.suggestionKind(seasonMergeBaseKey("长安夜话第二季"), base, 2, 2))
        assertNull(ChaseLogic.suggestionKind(seasonMergeBaseKey("别的剧第三季"), base, 3, 2))
        assertNull(ChaseLogic.suggestionKind(base, base, 0, 2))
        assertNull(ChaseLogic.suggestionKind(null, base, 3, 2))
    }

    @Test
    fun episodeGrowthReportsOnceAndShrinkNeverRollsBack() {
        enable()
        assertNull(store.applyEpisodeCheck("111", "111", 80, 2_000L))
        val up = store.applyEpisodeCheck("111", "111", 83, 3_000L)
        assertNotNull(up)
        assertEquals("episode", up!!.kind)
        assertEquals(81, up.fromEp); assertEquals(83, up.toEp)
        assertEquals("新增第81-83集", up.message)
        // 同区间重复检测不再重复报。
        assertNull(store.applyEpisodeCheck("111", "111", 83, 4_000L))
        // 缩水不回滚：84 只报新增一集。
        assertNull(store.applyEpisodeCheck("111", "111", 70, 5_000L))
        val one = store.applyEpisodeCheck("111", "111", 84, 6_000L)
        assertNotNull(one)
        assertEquals(84, one!!.fromEp); assertEquals("新增第84集", one.message)
        assertEquals(2, store.updates.size)
    }

    @Test
    fun boundSidFirstSightOnlySetsBaseline() {
        enable()
        val s = ChaseSuggestion(
            id = ChaseLogic.suggestionId("111", "cms:x:9"), entrySid = "111", candidateSid = "cms:x:9",
            candidateTitle = "长安夜话第二季", candidateCover = "", candidateSeason = 2,
            candidateEpisodes = 0, sourceLabel = "某采集站", kind = "same", detectedAt = 2_000L,
        )
        assertTrue(store.addSuggestion(s))
        assertFalse(store.addSuggestion(s)) // 重复不加
        store.bindSuggestion(s.id, 3_000L)
        assertTrue(store.isChasing("cms:x:9"))
        // 绑定时候选集数未知：首见 80 集只建基线不误报。
        assertNull(store.applyEpisodeCheck("111", "cms:x:9", 80, 4_000L))
        val up = store.applyEpisodeCheck("111", "cms:x:9", 82, 5_000L)
        assertNotNull(up)
        assertEquals(81, up!!.fromEp)
    }

    @Test
    fun bindSeasonSuggestionRecordsSeasonUpdate() {
        enable()
        val s = ChaseSuggestion(
            id = ChaseLogic.suggestionId("111", "222"), entrySid = "111", candidateSid = "222",
            candidateTitle = "长安夜话第三季", candidateCover = "", candidateSeason = 3,
            candidateEpisodes = 24, sourceLabel = "另一源", kind = "season", detectedAt = 2_000L,
        )
        assertTrue(store.addSuggestion(s))
        val up = store.bindSuggestion(s.id, 3_000L)
        assertNotNull(up)
        assertEquals("season", up!!.kind)
        assertEquals(3, up.seasonNumber)
        assertEquals("第3季已上线", up.message)
        val entry = store.entryForSid("222")!!
        assertEquals(setOf("111", "110", "222"), entry.knownSeasonSids)
        assertEquals(3, entry.knownMaxSeason)
        assertEquals(24, entry.episodesOf("222"))
        assertTrue(store.suggestions.isEmpty())
        // 绑定源基线来自候选集数：25 集才报新增一集。
        assertNull(store.applyEpisodeCheck("111", "222", 24, 4_000L))
        assertNotNull(store.applyEpisodeCheck("111", "222", 25, 5_000L))
    }

    @Test
    fun dismissSuggestionNeverResuggests() {
        enable()
        val mk = ChaseSuggestion(
            id = ChaseLogic.suggestionId("111", "999"), entrySid = "111", candidateSid = "999",
            candidateTitle = "长安夜话第三季", candidateCover = "", candidateSeason = 3,
            candidateEpisodes = 10, sourceLabel = "另一源", kind = "season", detectedAt = 2_000L,
        )
        assertTrue(store.addSuggestion(mk))
        store.dismissSuggestion(mk.id)
        assertFalse(store.addSuggestion(mk))
        assertTrue(store.suggestions.isEmpty())
    }

    @Test
    fun clearWatchedOnlyAfterCatchingUp() {
        enable()
        store.applyEpisodeCheck("111", "111", 83, 2_000L)
        store.applySeasonCheck("111", "333", 3, "长安夜话第三季", "", 2_500L)
        assertEquals(2, store.unreadCount(emptySet(), emptySet(), adultUnlocked = false))
        store.clearWatched("111", 82) // 还差一集：不消
        assertEquals(2, store.unreadCount(emptySet(), emptySet(), adultUnlocked = false))
        store.clearWatched("111", 83) // 看完末集：消新集
        assertEquals(1, store.unreadCount(emptySet(), emptySet(), adultUnlocked = false))
        store.clearWatched("333", 0) // 打开新季详情：消新季
        assertEquals(0, store.unreadCount(emptySet(), emptySet(), adultUnlocked = false))
    }

    @Test
    fun adultLockedEntriesStayHidden() {
        store.enable(
            sid = "a1", title = "成人剧", cover = "", seasonNumber = 1, knownEpisodes = 10,
            knownSeasonSids = setOf("a1"), homeGroupId = "adult-fold", homeGroupAdult = true, now = 1_000L,
        )
        enable(sid = "111")
        store.applyEpisodeCheck("a1", "a1", 12, 2_000L)
        val locked = store.visibleEntries(setOf("adult-fold"), emptySet(), adultUnlocked = false)
        assertEquals(listOf("111"), locked.map { it.sid })
        assertEquals(0, store.unreadCount(setOf("adult-fold"), emptySet(), adultUnlocked = false))
        val unlocked = store.visibleEntries(setOf("adult-fold"), emptySet(), adultUnlocked = true)
        assertEquals(2, unlocked.size)
        assertEquals(1, store.unreadCount(setOf("adult-fold"), emptySet(), adultUnlocked = true))
    }

    @Test
    fun disableRemovesEntryUpdatesAndSuggestions() {
        enable()
        store.applyEpisodeCheck("111", "111", 85, 2_000L)
        store.addSuggestion(
            ChaseSuggestion(
                id = ChaseLogic.suggestionId("111", "999"), entrySid = "111", candidateSid = "999",
                candidateTitle = "长安夜话第三季", candidateCover = "", candidateSeason = 3,
                candidateEpisodes = 10, sourceLabel = "另一源", kind = "season", detectedAt = 2_000L,
            )
        )
        store.disable("111")
        assertFalse(store.isChasing("111"))
        assertTrue(store.updates.isEmpty())
        assertTrue(store.suggestions.isEmpty())
    }

    @Test
    fun failureRecordedWithoutTouchingBaseline() {
        enable()
        store.recordFailure("111", "详情加载超时", 2_000L)
        var e = store.entryForSid("111")!!
        assertEquals(1, e.consecutiveFailures)
        assertEquals("详情加载超时", e.lastError)
        assertEquals(80, e.knownEpisodes)
        store.recordSuccess("111", 3_000L)
        e = store.entryForSid("111")!!
        assertEquals(0, e.consecutiveFailures)
        assertEquals("", e.lastError)
        assertNotNull(store.applyEpisodeCheck("111", "111", 81, 4_000L))
    }

    @Test
    fun stateSurvivesReload() {
        enable()
        store.applyEpisodeCheck("111", "111", 82, 2_000L)
        store.touchLastCheck(9_000L)
        val reloaded = ChaseStore(app)
        assertEquals(1, reloaded.entries.size)
        assertEquals(82, reloaded.entryForSid("111")!!.knownEpisodes)
        // 正在追来源名随条目持久化（疑似子行要显示 wabi红果 → 候选源）。
        assertEquals("wabi红果", reloaded.entryForSid("111")!!.sourceLabel)
        assertEquals(1, reloaded.updates.size)
        assertEquals(9_000L, reloaded.lastCheckAt)
    }
}
