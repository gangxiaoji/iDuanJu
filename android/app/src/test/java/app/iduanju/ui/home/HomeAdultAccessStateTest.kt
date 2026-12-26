package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import app.iduanju.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAdultAccessStateTest {
    @Test
    fun requiresFiveTapsWithinThreeSecondsAndDoesNotPersistAcrossInstances() {
        val access = HomeAdultAccessState()
        repeat(4) { access.recordHomeTap(it * 500L) }
        assertFalse(access.unlocked)
        access.recordHomeTap(2_000L)
        assertTrue(access.unlocked)
        assertFalse(HomeAdultAccessState().unlocked)
    }

    @Test
    fun fiveHomeTapsToggleAdultAccessAndNewProcessStateStartsLocked() {
        val access = HomeAdultAccessState()
        repeat(5) { access.recordHomeTap(it * 100L) }
        assertTrue(access.unlocked)

        repeat(5) { access.recordHomeTap(1_000L + it * 100L) }
        assertFalse(access.unlocked)

        repeat(5) { access.recordHomeTap(2_000L + it * 100L) }
        assertTrue(access.unlocked)
        assertFalse(HomeAdultAccessState().unlocked)
    }

    @Test
    fun expiredSequenceAndNonHomeTapInterruptUnlocking() {
        val expired = HomeAdultAccessState()
        repeat(4) { expired.recordHomeTap(it.toLong()) }
        expired.recordHomeTap(3_001L)
        assertFalse(expired.unlocked)

        val interrupted = HomeAdultAccessState()
        repeat(4) { interrupted.recordHomeTap(it.toLong()) }
        interrupted.interruptSequence()
        interrupted.recordHomeTap(10L)
        assertFalse(interrupted.unlocked)
        repeat(4) { interrupted.recordHomeTap(11L + it) }
        assertTrue(interrupted.unlocked)
    }

    @Test
    fun onlyExplicitlyMarkedFoldersAreHiddenRegardlessOfTheirName() {
        val folders = listOf(
            HomeFolder(id = "named-adult", name = "18+", adult = false),
            HomeFolder(id = "explicit", name = "普通收藏", adult = true),
        )
        assertEquals(listOf("named-adult"), visibleHomeFolders(folders, adultUnlocked = false).map { it.id })
        assertEquals(folders, visibleHomeFolders(folders, adultUnlocked = true))
        assertFalse(HomeFolder(id = "legacy", name = "旧文件夹").adult)
    }

    @Test
    fun lockedAdultFolderDoesNotLoadItsHistoryAndHidesOldRowsOnlyByExactFolderId() {
        var loads = 0
        val lockedFolder = historyForHomeFolder(
            folderId = "explicit",
            folderAdult = true,
            adultUnlocked = false,
            adultFolderIds = setOf("explicit"),
            loader = { loads++; listOf(progress("explicit", true)) },
        )
        assertTrue(lockedFolder.isEmpty())
        assertEquals(0, loads)

        val preMarked = progress("explicit", false)
        val unrelated = progress("other", false)
        val unknownSource = progress("", true)
        val history = listOf(preMarked, unrelated, unknownSource)
        assertEquals(
            listOf(unrelated, unknownSource),
            visibleHistoryForHome(history, adultUnlocked = false, adultFolderIds = setOf("explicit")),
        )
        assertEquals(history, visibleHistoryForHome(history, adultUnlocked = true, adultFolderIds = setOf("explicit")))

        val unlockedFolder = historyForHomeFolder(
            folderId = "explicit",
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = setOf("explicit"),
            loader = { loads++; listOf(preMarked, unrelated) },
        )
        assertEquals(1, loads)
        assertEquals(listOf("explicit"), unlockedFolder.map { it.homeGroupId })
    }

    @Test
    fun onlyConfirmedUniqueKeysFilterStrictLegacySidAndExactFolderIdWins() {
        val folders = listOf(
            HomeFolder(id = "native", name = "内建", adult = true, sourceKeys = listOf("huangguo"), confirmedSourceKeys = listOf("huangguo")),
            HomeFolder(id = "same-name-plugin", name = "插件", adult = true, sourceKeys = listOf("plugin:huangguo")),
            HomeFolder(id = "old", name = "旧来源", adult = true, sourceKeys = listOf("plugin:old-unknown")),
            HomeFolder(id = "dup-adult", name = "重复归属 A", adult = true, sourceKeys = listOf("huangguo"), confirmedSourceKeys = listOf("huangguo")),
            HomeFolder(id = "dup-ordinary", name = "重复归属 B", sourceKeys = listOf("huangguo")),
        )
        assertEquals(emptySet<String>(), adultHomeFolderSourceKeys(folders))
        assertEquals(emptySet<String>(), homeFolderSourceKeysForId(folders, "native"))
        assertEquals(emptySet<String>(), homeFolderSourceKeysForId(folders, "old"))

        val builtinSid = "hg:video:legacy/ref"
        val history = listOf(
            progress("", false).copy(seriesId = builtinSid),
            progress("different-folder", false).copy(seriesId = builtinSid),
            progress("", false).copy(seriesId = "hg:garbage", title = "garbage-title"),
        )
        val visible = visibleHistoryForHome(
            history,
            adultUnlocked = false,
            adultFolderIds = adultHomeFolderIds(folders),
            adultFolderSourceKeys = adultHomeFolderSourceKeys(folders),
        )
        // Duplicate membership means no row is adult-filtered; the two same-series rows then
        // collapse to one display row across folders (merge key excludes homeGroupId), won by the first on a tie.
        assertEquals(listOf(history[0], history[2]), visible)

        val uniqueFolders = folders.filterNot { it.id == "dup-adult" || it.id == "dup-ordinary" }
        val uniqueVisible = visibleHistoryForHome(
            history,
            adultUnlocked = false,
            adultFolderIds = adultHomeFolderIds(uniqueFolders),
            adultFolderSourceKeys = adultHomeFolderSourceKeys(uniqueFolders),
        )
        assertFalse(uniqueVisible.any { it.seriesId == builtinSid && it.homeGroupId.isBlank() })
        assertTrue(uniqueVisible.any { it.seriesId == builtinSid && it.homeGroupId == "different-folder" })
        assertTrue(uniqueVisible.any { it.seriesId == "hg:garbage" })
    }

    @Test
    fun staleAdultMarkerCannotClaimAKeyMovedToAnOrdinaryFolder() {
        val folders = listOf(
            HomeFolder(
                id = "adult-owner-before-move",
                name = "成人来源已移出",
                adult = true,
                sourceKeys = listOf("plugin:keep"),
                confirmedSourceKeys = listOf("cms:retired"),
            ),
            HomeFolder(
                id = "ordinary-owner-after-move",
                name = "普通新归属",
                sourceKeys = listOf("cms:retired"),
                confirmedSourceKeys = listOf("cms:retired"),
            ),
        )
        val oldRow = progress("", adult = false).copy(seriesId = "cms:retired:legacy-row")

        assertEquals(emptySet<String>(), adultHomeFolderSourceKeys(folders))
        assertEquals(emptySet<String>(), homeFolderSourceKeysForId(folders, "adult-owner-before-move"))
        assertEquals(
            listOf(oldRow),
            visibleHistoryForHome(
                listOf(oldRow),
                adultUnlocked = false,
                adultFolderIds = adultHomeFolderIds(folders),
                adultFolderSourceKeys = adultHomeFolderSourceKeys(folders),
            ),
        )
    }

    @Test
    fun pendingMoveSnapshotsTheSelectedKeysAndCancelReturnsNoSavePayload() {
        val movingKey = "plugin:move-confirmed"
        val lateKey = "cms:added-after-confirmation-opened"
        val draft = HomeFolder(
            id = "target",
            name = "目标",
            sourceKeys = listOf("plugin:target", movingKey),
            confirmedSourceKeys = listOf("plugin:target", movingKey),
        )
        val pending = pendingHomeFolderMove(draft, mapOf(movingKey to setOf("owner")))
        val changedDraft = draft.copy(
            sourceKeys = draft.sourceKeys + lateKey,
            confirmedSourceKeys = draft.confirmedSourceKeys + lateKey,
        )

        assertNull(resolvePendingHomeFolderMove(changedDraft, pending, confirm = false))
        val confirmed = resolvePendingHomeFolderMove(changedDraft, pending, confirm = true)
        assertEquals(draft.sourceKeys, confirmed?.first?.sourceKeys)
        assertEquals(draft.confirmedSourceKeys, confirmed?.first?.confirmedSourceKeys)
        assertEquals(mapOf(movingKey to setOf("owner")), confirmed?.second)
        assertFalse(lateKey in requireNotNull(confirmed).first.sourceKeys)
    }

    @Test
    fun folderPickerKeepsBuiltinHuangguoDistinctFromSameNamePlugin() {
        val plugin = HomePageRef("plugin:huangguo", "黄瓜短剧", Any(), HomePageKind.PLUGIN)
        val candidates = homeFolderSourceCandidates(listOf(plugin))
        assertEquals(setOf("huangguo", "plugin:huangguo"), candidates.map { it.key }.toSet())
        assertEquals(HomePageKind.BUILTIN, candidates.single { it.key == "huangguo" }.kind)
        assertEquals(HomePageKind.PLUGIN, candidates.single { it.key == "plugin:huangguo" }.kind)
    }

    @Test
    fun removingUnknownLegacyKeyThenSelectingBuiltinStoresOnlyCanonicalBuiltinKey() {
        val legacy = HomeFolder(id = "legacy", name = "旧 folder", sourceKeys = listOf("plugin:unknown-old"))
        var selection = initialHomeFolderSourceSelection(legacy, seedKey = null)
        assertEquals(listOf("plugin:unknown-old"), selection.selectedKeys)
        assertTrue(selection.confirmedKeys.isEmpty())

        selection = removeUnmatchedHomeFolderSource(selection, "plugin:unknown-old")
        selection = toggleHomeFolderSourceSelection(selection, "huangguo")
        assertEquals(listOf("huangguo"), selection.selectedKeys)
        assertEquals(listOf("huangguo"), selection.confirmedKeys)
        assertEquals(listOf("huangguo"), selection.newlySelectedKeys)
    }

    private fun progress(folderId: String, adult: Boolean) = WatchProgress(
        seriesId = "series-${folderId.ifBlank { "legacy" }}",
        title = "title",
        cover = "",
        episodeIndex = 0,
        episodeNumber = 1,
        seconds = 1.0,
        duration = 2.0,
        updatedAt = 1L,
        homeGroupId = folderId,
        homeGroupAdult = adult,
    )

    private fun folder(id: String, vararg keys: String, adult: Boolean = false) =
        HomeFolder(id = id, name = id, sourceKeys = keys.toList(), adult = adult)

    private fun ref(key: String) = HomePageRef(key, key, Any(), HomePageKind.PLUGIN)

    @Test
    fun lockedAdultClaimedKeysHideOnlyAdultFirstClaimedSources() {
        val folders = listOf(
            folder("adult1", "a", "b", adult = true),
            folder("ordinary", "c", "d"),
            folder("adult2", "e", adult = true),
        )
        assertEquals(setOf("a", "b", "e"), lockedAdultClaimedSourceKeys(folders, adultUnlocked = false))
        assertEquals(emptySet<String>(), lockedAdultClaimedSourceKeys(folders, adultUnlocked = true))
        val items = listOf("a", "b", "c", "d", "e", "f").map(::ref)
        // Ordinary (incl. hidden-on-home managed elsewhere) and ungrouped stay manageable.
        assertEquals(listOf("c", "d", "f"),
            visibleManageableHomePages(items, folders, adultUnlocked = false).map { it.key })
        assertEquals(listOf("a", "b", "c", "d", "e", "f"),
            visibleManageableHomePages(items, folders, adultUnlocked = true).map { it.key })
    }

    @Test
    fun lockedAdultClaimFollowsFirstFolderWinsForDuplicateKeys() {
        val ordinaryFirst = listOf(
            folder("ordinary", "x"),
            folder("adult", "x", "y", adult = true),
        )
        assertEquals(setOf("y"), lockedAdultClaimedSourceKeys(ordinaryFirst, adultUnlocked = false))

        val adultFirst = listOf(
            folder("adult", "x", "y", adult = true),
            folder("ordinary", "x", "z"),
        )
        assertEquals(setOf("x", "y"), lockedAdultClaimedSourceKeys(adultFirst, adultUnlocked = false))
        val items = listOf("x", "y", "z").map(::ref)
        assertEquals(listOf("z"),
            visibleManageableHomePages(items, adultFirst, adultUnlocked = false).map { it.key })
    }
}
