package app.iduanju.data

import app.iduanju.core.sync.CanonicalJson
import app.iduanju.core.sync.SyncBaseline
import app.iduanju.core.sync.ThreeWayMerger
import app.iduanju.core.util.Base64Codec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomTabPrefsAndSyncTest {
    private val merger = ThreeWayMerger()

    @Test
    fun orderedKeysRespectsVisibilityAndSavedOrder() {
        assertEquals(
            listOf("home", "tvbox", "discover", "music", "novel", "profile"),
            BottomTabPrefs.orderedKeys(emptyList(), showMusic = true, showNovel = true, showTVBox = true),
        )
        assertEquals(
            listOf("home", "discover", "profile"),
            BottomTabPrefs.orderedKeys(emptyList(), showMusic = false, showNovel = false, showTVBox = false),
        )
        val saved = listOf("discover", "comic", "profile", "music", "telegram", "home", "tvbox")
        assertEquals(
            listOf("discover", "profile", "music", "home", "tvbox"),
            BottomTabPrefs.orderedKeys(saved, showMusic = true, showNovel = false, showTVBox = true),
        )
    }

    @Test
    fun movingVisibleTabsPreservesHiddenAndroidAndDesktopKeys() {
        val existing = listOf("home", "tvbox", "comic", "discover", "music", "telegram", "novel", "profile")
        val reordered = listOf("discover", "home", "profile")
        assertEquals(
            listOf("discover", "home", "profile", "tvbox", "comic", "music", "telegram", "novel"),
            BottomTabPrefs.mergeOrderPreservingForeign(existing, reordered),
        )
        assertEquals(
            listOf("discover", "profile", "home"),
            BottomTabPrefs.orderedTvTabKeys(listOf("music", "discover", "comic", "profile", "novel", "home")),
        )
    }

    @Test
    fun customLabelsTrimCapAndKeepDesktopLabels() {
        var labels = BottomTabPrefs.sanitizeLabels(
            mapOf("comic" to "国漫 - extended desktop label", "telegram" to "频道", "discover" to "  看剧  "),
        )
        assertEquals("看剧", BottomTabPrefs.displayLabel(labels, "discover"))
        assertEquals("首页", BottomTabPrefs.displayLabel(labels, "home"))
        assertEquals("国漫 - extended desktop label", labels["comic"])
        labels = BottomTabPrefs.updateLabel(labels, "home", "1234567890123456")
        assertEquals("123456789012", labels["home"])
        labels = BottomTabPrefs.updateLabel(labels, "home", "首页")
        assertFalse(labels.containsKey("home"))
        assertEquals("国漫 - extended desktop label", labels["comic"])
        labels = BottomTabPrefs.updateLabel(labels, "discover", "   ")
        assertFalse(labels.containsKey("discover"))
        assertEquals("找剧", BottomTabPrefs.displayLabel(labels, "discover"))
    }

    @Test
    fun tabPrefsArePortableOwnedAndRefreshStateIsDeviceLocal() {
        assertTrue(SyncPrefKeys.isPortableOwned(SyncPrefKeys.PREFS_IDJ, SettingsStore.KEY_BOTTOM_TAB_ORDER))
        assertTrue(SyncPrefKeys.isPortableOwned(SyncPrefKeys.PREFS_IDJ, SettingsStore.KEY_BOTTOM_TAB_LABELS))
        assertFalse(SyncPrefKeys.isThreeWayScalar(SyncPrefKeys.PREFS_IDJ, SettingsStore.KEY_BOTTOM_TAB_ORDER))
        assertFalse(SyncPrefKeys.isThreeWayScalar(SyncPrefKeys.PREFS_IDJ, SettingsStore.KEY_BOTTOM_TAB_LABELS))
        assertTrue(SyncPrefKeys.isDeviceLocal(SyncPrefKeys.PREFS_IDJ, "update.lastCheck"))
        assertFalse(SyncPrefKeys.isThreeWayScalar(SyncPrefKeys.PREFS_IDJ, "update.lastCheck"))

        val doc = ConfigDocExtractor.extract(archive(
            JSONObject().put("homePrefs", JSONObject()),
            JSONObject().put("idj", JSONObject()
                .put(SettingsStore.KEY_BOTTOM_TAB_ORDER, stringEntry("[\"home\"]"))
                .put(SettingsStore.KEY_BOTTOM_TAB_LABELS, stringEntry("{\"home\":\"自定义\"}"))
                .put("update.lastCheck", longEntry(123L))),
        ))
        val nativeValues = doc.groups.getValue("android:idj").values
        assertFalse(nativeValues.containsKey(SettingsStore.KEY_BOTTOM_TAB_ORDER))
        assertFalse(nativeValues.containsKey(SettingsStore.KEY_BOTTOM_TAB_LABELS))
        assertFalse(nativeValues.containsKey("update.lastCheck"))
    }

    @Test
    fun syncV2ResetUsesEmptyValuesAndRetainsUnknownDesktopHomePrefs() {
        val baseHome = JSONObject()
            .put("bottomTabOrder", JSONArray(listOf("discover", "comic", "home", "telegram", "profile")))
            .put("bottomTabLabels", JSONObject().put("discover", "影库").put("comic", "国漫"))
            .put("desktopOnlyHomeOption", JSONObject().put("selected", true))
        val baseArchive = archive(JSONObject().put("homePrefs", baseHome))
        val base = SyncBaseline.hash(ConfigDocExtractor.extract(baseArchive))
        val localReset = archive(JSONObject().put("homePrefs", JSONObject()
            .put("bottomTabOrder", JSONArray())
            .put("bottomTabLabels", JSONObject())))
        val remoteStale = archive(JSONObject().put("homePrefs", JSONObject(baseHome.toString())))

        val mergedReset = merger.merge(
            ConfigDocExtractor.extract(localReset),
            base,
            ConfigDocExtractor.extract(remoteStale),
            NOW,
        )
        ConfigDocWriter.apply(remoteStale, mergedReset)
        val resetPrefs = remoteStale.getJSONObject("portable").getJSONObject("homePrefs")
        assertEquals(0, resetPrefs.getJSONArray("bottomTabOrder").length())
        assertEquals(0, resetPrefs.getJSONObject("bottomTabLabels").length())
        assertTrue("unknown desktop homePrefs data must survive Android reset", resetPrefs.getJSONObject("desktopOnlyHomeOption").getBoolean("selected"))

        val desktopArchive = archive(JSONObject().put("homePrefs", JSONObject()
            .put("bottomTabOrder", JSONArray(listOf("home", "comic", "discover", "telegram", "profile")))
            .put("bottomTabLabels", JSONObject().put("comic", "漫屋").put("discover", "片库"))
            .put("desktopOnlyHomeOption", JSONObject().put("selected", false))))
        val mergedFromDesktop = merger.merge(
            ConfigDocExtractor.extract(baseArchive),
            base,
            ConfigDocExtractor.extract(desktopArchive),
            NOW + 1,
        )
        ConfigDocWriter.apply(desktopArchive, mergedFromDesktop)
        val desktopPrefs = desktopArchive.getJSONObject("portable").getJSONObject("homePrefs")
        assertEquals(listOf("home", "comic", "discover", "telegram", "profile"),
            (0 until desktopPrefs.getJSONArray("bottomTabOrder").length()).map { desktopPrefs.getJSONArray("bottomTabOrder").getString(it) })
        assertEquals("漫屋", desktopPrefs.getJSONObject("bottomTabLabels").getString("comic"))
        assertEquals("片库", desktopPrefs.getJSONObject("bottomTabLabels").getString("discover"))
        assertFalse(desktopPrefs.getJSONObject("desktopOnlyHomeOption").getBoolean("selected"))
    }

    private fun archive(portable: JSONObject, native: JSONObject = JSONObject()): JSONObject = JSONObject()
        .put("magic", AppBackup.MAGIC_STRING)
        .put("portable", portable)
        .put("androidPrefsBase64", Base64Codec.encode(native.toString().toByteArray()))

    private fun stringEntry(value: String): JSONObject = JSONObject().put("t", "s").put("v", value)
    private fun longEntry(value: Long): JSONObject = JSONObject().put("t", "l").put("v", value)

    private companion object {
        const val NOW = 1_800_000_000_000L
        init { CanonicalJson.of(JSONObject().put("probe", 1)) }
    }
}
