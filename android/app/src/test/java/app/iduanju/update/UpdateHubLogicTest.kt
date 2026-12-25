package app.iduanju.update

import app.iduanju.core.plugin.PluginSubscription
import app.iduanju.plugin.PluginStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateHubLogicTest {
    private fun installed(id: String, version: String, adult: Boolean = false, name: String = id) =
        PluginStore.Installed(
            id = id, name = name, type = "video", adult = adult,
            version = version, enabled = true, origin = "订阅",
        )

    private fun sub(url: String, name: String, vararg entries: PluginSubscription.Entry) =
        PluginSubscription(url = url, name = name, plugins = entries.toList(), fetchedAt = 1L)

    private fun entry(id: String, version: String?, adult: Boolean? = null, manifest: String = "https://example.com/$id.idjplugin") =
        PluginSubscription.Entry(id = id, name = id, manifest = manifest, type = "video", adult = adult, version = version, description = null)

    private fun snapshot(
        appNew: String? = null,
        appLatest: String? = null,
        plugins: List<PluginUpdateItem> = emptyList(),
        failures: List<UpdateHubFailure> = emptyList(),
        checkedAt: Long = 1_000_000L,
        appCurrent: String = "1.0.48",
    ) = UpdateHubSnapshot(
        checkedAtMs = checkedAt, appTag = if (appNew != null) "v$appNew-android" else null,
        appCurrentVersion = appCurrent, appNewVersion = appNew, appLatestVersion = appLatest,
        pluginUpdates = plugins, failures = failures, subscriptionsChecked = 1,
    )

    private fun item(id: String) = PluginUpdateItem(
        pluginId = id, name = id, currentVersion = "1.0.0", newVersion = "1.1.0",
        subscriptionUrl = "https://example.com/s.json", subscriptionName = "S",
        manifestUrl = "https://example.com/$id.idjplugin",
    )

    @Test
    fun `build picks only strictly newer installed plugins`() {
        val updates = UpdateHubLogic.buildPluginUpdates(
            installed = listOf(
                installed("a", "1.0.0"), installed("b", "2.0.0"), installed("c", "1.0.0"),
            ),
            subscriptions = listOf(
                sub(
                    "https://example.com/s.json", "S",
                    entry("a", "1.1.0"), entry("b", "2.0.0"), entry("c", null), entry("x", "9.0.0"),
                ),
            ),
        )
        assertEquals(listOf("a"), updates.map { it.pluginId })
        assertEquals("1.1.0", updates.single().newVersion)
        assertEquals("S", updates.single().subscriptionName)
    }

    @Test
    fun `build compares versions numerically and dedupes to highest remote`() {
        val updates = UpdateHubLogic.buildPluginUpdates(
            installed = listOf(installed("a", "1.9.0")),
            subscriptions = listOf(
                sub("https://example.com/s1.json", "S1", entry("a", "1.10.0")),
                sub("https://example.com/s2.json", "S2", entry("a", "1.9.5")),
            ),
        )
        assertEquals(1, updates.size)
        assertEquals("1.10.0", updates.single().newVersion)
        assertEquals("https://example.com/s1.json", updates.single().subscriptionUrl)
    }

    @Test
    fun `build respects adult lock`() {
        val updates = UpdateHubLogic.buildPluginUpdates(
            installed = listOf(installed("a", "1.0.0", adult = true), installed("b", "1.0.0")),
            subscriptions = listOf(sub("https://example.com/s.json", "S", entry("a", "2.0.0"), entry("b", "2.0.0"))),
            adultUnlocked = false,
        )
        assertEquals(listOf("b"), updates.map { it.pluginId })
    }

    @Test
    fun `default selection includes app only when present plus all plugins`() {
        assertEquals(
            setOf(UpdateHubLogic.APP_KEY, "a", "b"),
            UpdateHubLogic.defaultSelectedKeys(snapshot(appNew = "1.0.49", plugins = listOf(item("a"), item("b")))),
        )
        assertEquals(
            setOf("a"),
            UpdateHubLogic.defaultSelectedKeys(snapshot(plugins = listOf(item("a")))),
        )
        assertEquals(emptySet<String>(), UpdateHubLogic.defaultSelectedKeys(null))
        assertEquals(emptySet<String>(), UpdateHubLogic.defaultSelectedKeys(snapshot()))
    }

    @Test
    fun `remaining count drops upgraded plugins and counts app until done`() {
        val s = snapshot(appNew = "1.0.49", plugins = listOf(item("a"), item("b")))
        assertEquals(3, UpdateHubLogic.remainingCount(s, emptySet(), appDone = false))
        assertEquals(2, UpdateHubLogic.remainingCount(s, setOf("a"), appDone = false))
        assertEquals(1, UpdateHubLogic.remainingCount(s, setOf("a"), appDone = true))
        assertEquals(0, UpdateHubLogic.remainingCount(s, setOf("a", "b"), appDone = true))
        assertEquals(0, UpdateHubLogic.remainingCount(null, setOf("a"), appDone = true))
    }

    @Test
    fun `withoutUpgraded removes only upgraded plugin items`() {
        val s = snapshot(appNew = "1.0.49", plugins = listOf(item("a"), item("b")))
        val next = UpdateHubLogic.withoutUpgraded(s, setOf("a"))
        assertEquals(listOf("b"), next.pluginUpdates.map { it.pluginId })
        assertEquals("1.0.49", next.appNewVersion)
        assertEquals(2, next.updateCount)
    }

    @Test
    fun `latest requires no updates and no failures`() {
        assertTrue(snapshot().isFullyLatest)
        assertFalse(snapshot(appNew = "1.0.49").isFullyLatest)
        assertFalse(snapshot(plugins = listOf(item("a"))).isFullyLatest)
        // A failed item must never read as already-latest.
        assertFalse(snapshot(failures = listOf(UpdateHubFailure("订阅S", "HTTP 403"))).isFullyLatest)
        assertFalse(snapshot(checkedAt = 0L).isFullyLatest)
    }

    @Test
    fun `expiry uses ttl window`() {
        val t0 = 10_000_000L
        assertTrue(UpdateHubLogic.isExpired(0L, t0))
        assertFalse(UpdateHubLogic.isExpired(t0, t0 + 1000L))
        assertFalse(UpdateHubLogic.isExpired(t0, t0 + UpdateHubLogic.TTL_MS - 1))
        assertTrue(UpdateHubLogic.isExpired(t0, t0 + UpdateHubLogic.TTL_MS))
        assertTrue(UpdateHubLogic.isExpired(t0 + 5000L, t0))
    }

    @Test
    fun `isNewer handles blanks and numeric segments`() {
        assertTrue(UpdateHubLogic.isNewer("1.10.0", "1.9.0"))
        assertFalse(UpdateHubLogic.isNewer("1.9.0", "1.9.0"))
        assertFalse(UpdateHubLogic.isNewer(null, "1.0.0"))
        assertFalse(UpdateHubLogic.isNewer("", "1.0.0"))
        assertFalse(UpdateHubLogic.isNewer("0.9.9", "1.0.0"))
    }

    @Test
    fun `home tap re-detects even with unexpired fully-latest cache`() {
        // Regression: at 14:48 the home entry still reported the 13:09 cached
        // "already latest" snapshot while the plugin page showed bilibili
        // 0.1.20 updatable. A tap must never short-circuit on that cache.
        val cachedLatest = snapshot(checkedAt = 1_000_000L)
        assertTrue(cachedLatest.isFullyLatest)
        assertFalse(UpdateHubLogic.isExpired(cachedLatest.checkedAtMs, cachedLatest.checkedAtMs + 1000L))
        assertEquals(
            HomeUpdateClickAction.START_DETECTION,
            UpdateHubLogic.homeClickAction(detecting = false, snapshot = cachedLatest),
        )
        // Cached "has updates" also re-detects first, so the sheet shows the
        // freshly fetched list rather than the persisted one.
        assertEquals(
            HomeUpdateClickAction.START_DETECTION,
            UpdateHubLogic.homeClickAction(
                detecting = false,
                snapshot = snapshot(plugins = listOf(item("com.cue.bilibili"))),
            ),
        )
        assertEquals(
            HomeUpdateClickAction.START_DETECTION,
            UpdateHubLogic.homeClickAction(detecting = false, snapshot = null),
        )
    }

    @Test
    fun `home tap while detecting does not start a second run`() {
        assertEquals(
            HomeUpdateClickAction.NOOP,
            UpdateHubLogic.homeClickAction(detecting = true, snapshot = null),
        )
        assertEquals(
            HomeUpdateClickAction.NOOP,
            UpdateHubLogic.homeClickAction(detecting = true, snapshot = snapshot()),
        )
    }

    @Test
    fun `freshly fetched remote newer than installed reports updatable`() {
        // The bilibili rename case: installed 0.1.19, subscription now at 0.1.20.
        val updates = UpdateHubLogic.buildPluginUpdates(
            installed = listOf(installed("com.cue.bilibili", "0.1.19", name = "哔哩哔哩")),
            subscriptions = listOf(
                sub(
                    "https://bilibili-public-idj1.peppered-page.workers.dev/subscription.json",
                    "Wabi-i短剧订阅源",
                    entry("com.cue.bilibili", "0.1.20"),
                ),
            ),
        )
        assertEquals(1, updates.size)
        assertEquals("com.cue.bilibili", updates.single().pluginId)
        assertEquals("0.1.19", updates.single().currentVersion)
        assertEquals("0.1.20", updates.single().newVersion)
        assertEquals("Wabi-i短剧订阅源", updates.single().subscriptionName)
        // Same version already installed must stay quiet.
        assertTrue(
            UpdateHubLogic.buildPluginUpdates(
                installed = listOf(installed("com.cue.bilibili", "0.1.20", name = "哔哩哔哩")),
                subscriptions = listOf(
                    sub(
                        "https://bilibili-public-idj1.peppered-page.workers.dev/subscription.json",
                        "Wabi-i短剧订阅源",
                        entry("com.cue.bilibili", "0.1.20"),
                    ),
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun `app status line states latest when app has no update and no failure`() {
        assertEquals(
            "App 本身 v1.0.48，已是最新",
            UpdateHubLogic.appStatusLine(snapshot(appLatest = "1.0.48")),
        )
        // Legacy snapshot persisted before appLatest existed: still states current as latest.
        assertEquals(
            "App 本身 v1.0.48，已是最新",
            UpdateHubLogic.appStatusLine(snapshot()),
        )
        assertEquals(
            "App 本身 v1.0.48，已是最新（最新 v1.0.50）",
            UpdateHubLogic.appStatusLine(snapshot(appLatest = "1.0.50")),
        )
    }

    @Test
    fun `app status line stays hidden when selectable row or failure line covers app`() {
        // Updatable App is shown by the selectable row.
        assertEquals(null, UpdateHubLogic.appStatusLine(snapshot(appNew = "1.0.49", appLatest = "1.0.49")))
        // Failed App check is shown by the failure line; the status line must not duplicate it.
        val failed = snapshot(failures = listOf(UpdateHubFailure(UpdateHubLogic.APP_FAILURE_LABEL, "HTTP 403")))
        assertTrue(UpdateHubLogic.hasAppFailure(failed))
        assertEquals(null, UpdateHubLogic.appStatusLine(failed))
        // A plugin failure does not hide the App status.
        val pluginFailed = snapshot(failures = listOf(UpdateHubFailure("订阅S", "HTTP 403")))
        assertFalse(UpdateHubLogic.hasAppFailure(pluginFailed))
        assertEquals("App 本身 v1.0.48，已是最新", UpdateHubLogic.appStatusLine(pluginFailed))
    }

    @Test
    fun `reconcile clears app update already installed but keeps plugin updates`() {
        // Persisted before the update was installed: current 1.1.6, new 1.1.7.
        // Reopening on 1.1.7 must not count the just-installed App update again.
        val stale = snapshot(
            appCurrent = "1.1.6", appNew = "1.1.7", appLatest = "1.1.7",
            plugins = listOf(item("a"), item("b")),
        )
        val next = UpdateHubLogic.reconcileWithInstalled(stale, listOf(1, 1, 7))
        assertEquals(null, next.appNewVersion)
        assertEquals(null, next.appTag)
        assertEquals("1.1.7", next.appCurrentVersion)
        assertEquals(listOf("a", "b"), next.pluginUpdates.map { it.pluginId })
        assertEquals(2, next.updateCount)
        assertFalse(next.hasAppUpdate)
        assertEquals(setOf("a", "b"), UpdateHubLogic.defaultSelectedKeys(next))
    }

    @Test
    fun `reconcile keeps app update that is still newer than installed`() {
        val stale = snapshot(
            appCurrent = "1.1.6", appNew = "1.1.8", appLatest = "1.1.8",
            plugins = listOf(item("a")),
        )
        // An intermediate install (1.1.7) is still older than the recorded update.
        val next = UpdateHubLogic.reconcileWithInstalled(stale, listOf(1, 1, 7))
        assertEquals("1.1.8", next.appNewVersion)
        assertEquals("v1.1.8-android", next.appTag)
        assertEquals("1.1.7", next.appCurrentVersion)
        assertEquals(2, next.updateCount)
        // Same installed version as recorded at detection time: unchanged.
        assertEquals(stale, UpdateHubLogic.reconcileWithInstalled(stale, listOf(1, 1, 6)))
    }

    @Test
    fun `reconcile clears app update when installed version passed it`() {
        val stale = snapshot(appCurrent = "1.1.6", appNew = "1.1.7", appLatest = "1.1.7")
        val next = UpdateHubLogic.reconcileWithInstalled(stale, listOf(1, 1, 8))
        assertEquals(0, next.updateCount)
        assertEquals("1.1.8", next.appCurrentVersion)
        assertTrue(next.isFullyLatest)
    }

    @Test
    fun `reconcile leaves snapshot untouched when installed version unknown`() {
        val stale = snapshot(appCurrent = "1.1.6", appNew = "1.1.7", appLatest = "1.1.7")
        assertEquals(stale, UpdateHubLogic.reconcileWithInstalled(stale, emptyList()))
    }

    @Test
    fun `reconcile does not resurrect adult locked plugin updates`() {
        val built = UpdateHubLogic.buildPluginUpdates(
            installed = listOf(installed("secret", "1.0.0", adult = true), installed("b", "1.0.0")),
            subscriptions = listOf(
                sub("https://example.com/s.json", "S", entry("secret", "2.0.0"), entry("b", "2.0.0")),
            ),
            adultUnlocked = false,
        )
        val next = UpdateHubLogic.reconcileWithInstalled(
            snapshot(appCurrent = "1.1.6", appNew = "1.1.7", plugins = built),
            listOf(1, 1, 7),
        )
        assertEquals(listOf("b"), next.pluginUpdates.map { it.pluginId })
        assertEquals(1, next.updateCount)
    }
}
