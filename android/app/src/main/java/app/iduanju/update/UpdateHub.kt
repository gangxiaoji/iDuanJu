package app.iduanju.update

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.iduanju.core.plugin.PluginException
import app.iduanju.core.plugin.PluginManifest
import app.iduanju.core.plugin.PluginSubscription
import app.iduanju.core.update.AppRelease
import app.iduanju.plugin.PluginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** One installed plugin that a subscription offers a newer version for. */
data class PluginUpdateItem(
    val pluginId: String,
    val name: String,
    val currentVersion: String,
    val newVersion: String,
    val subscriptionUrl: String,
    val subscriptionName: String,
    val manifestUrl: String,
)

/** Whether an ignore suppresses every future version or only the version seen when ignoring. */
enum class UpdateIgnoreKind { PERMANENT, THIS_VERSION }

/**
 * User ignores for detected updates, grouped by subscription. Permanent rules are
 * keyed only by stable identity (subscription URL / plugin id / App itself) and
 * suppress every future version. This-version rules additionally record the exact
 * detected new version, so a newer version prompts again.
 */
data class UpdateIgnores(
    val permanentGroups: Set<String> = emptySet(),
    val permanentPlugins: Set<String> = emptySet(),
    val permanentApp: Boolean = false,
    /** subscriptionUrl -> (pluginId -> ignored newVersion) */
    val versionGroups: Map<String, Map<String, String>> = emptyMap(),
    /** pluginId -> ignored newVersion */
    val versionPlugins: Map<String, String> = emptyMap(),
    /** Ignored App new version (versionName, e.g. "1.1.11"); null when none. */
    val appIgnoredVersion: String? = null,
) {
    fun isEmpty(): Boolean =
        permanentGroups.isEmpty() && permanentPlugins.isEmpty() && !permanentApp &&
            versionGroups.isEmpty() && versionPlugins.isEmpty() && appIgnoredVersion == null

    fun toJSON(): JSONObject = JSONObject()
        .put("permGroups", JSONArray(permanentGroups.sorted()))
        .put("permPlugins", JSONArray(permanentPlugins.sorted()))
        .put("permApp", permanentApp)
        .put("appVer", appIgnoredVersion)
        .put("verGroups", JSONObject(versionGroups.mapValues { (_, m) -> JSONObject(m) }))
        .put("verPlugins", JSONObject(versionPlugins))

    companion object {
        fun fromJSON(o: JSONObject?): UpdateIgnores {
            if (o == null) return UpdateIgnores()
            fun strSet(key: String): Set<String> {
                val a = o.optJSONArray(key) ?: return emptySet()
                return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
            }
            fun strMap(o2: JSONObject?): Map<String, String> {
                if (o2 == null) return emptyMap()
                val out = LinkedHashMap<String, String>()
                o2.keys().forEach { k -> out[k] = o2.optString(k) }
                return out.filterValues { it.isNotEmpty() }
            }
            val groups = LinkedHashMap<String, Map<String, String>>()
            val vg = o.optJSONObject("verGroups")
            vg?.keys()?.forEach { url ->
                val m = strMap(vg.optJSONObject(url))
                if (m.isNotEmpty()) groups[url] = m
            }
            return UpdateIgnores(
                permanentGroups = strSet("permGroups"),
                permanentPlugins = strSet("permPlugins"),
                permanentApp = o.optBoolean("permApp"),
                versionGroups = groups,
                versionPlugins = strMap(o.optJSONObject("verPlugins")),
                appIgnoredVersion = o.optString("appVer").takeIf { it.isNotEmpty() },
            )
        }

        fun decode(raw: String?): UpdateIgnores = runCatching {
            fromJSON(raw?.takeIf { it.isNotBlank() }?.let { JSONObject(it) })
        }.getOrDefault(UpdateIgnores())
    }
}

/** Which scope an ignore.restore entry refers to. */
enum class UpdateIgnoreEntryScope { APP, PLUGIN, GROUP }

/** One restorable line in the ignored area of the update sheet. */
data class UpdateIgnoreEntry(
    val scope: UpdateIgnoreEntryScope,
    val kind: UpdateIgnoreKind,
    val pluginId: String? = null,
    val subscriptionUrl: String? = null,
    val subscriptionName: String? = null,
    val ignoredVersion: String? = null,
    val title: String,
    val detail: String,
)

/** One item whose update check failed; a failure is never reported as "already latest". */
data class UpdateHubFailure(val label: String, val message: String)

/** Persisted result of the last unified update detection (App + plugin subscriptions). */
data class UpdateHubSnapshot(
    val checkedAtMs: Long,
    val appTag: String?,
    val appCurrentVersion: String,
    val appNewVersion: String?,
    val appLatestVersion: String? = null,
    val pluginUpdates: List<PluginUpdateItem>,
    val failures: List<UpdateHubFailure>,
    val subscriptionsChecked: Int,
) {
    val hasAppUpdate: Boolean get() = appNewVersion != null
    val updateCount: Int get() = pluginUpdates.size + if (hasAppUpdate) 1 else 0
    val hasUpdates: Boolean get() = updateCount > 0
    /** Latest only when nothing is updatable AND nothing failed. */
    val isFullyLatest: Boolean get() = checkedAtMs > 0 && updateCount == 0 && failures.isEmpty()

    fun toJSON(): JSONObject = JSONObject()
        .put("checkedAt", checkedAtMs)
        .put("appTag", appTag)
        .put("appCurrent", appCurrentVersion)
        .put("appNew", appNewVersion)
        .put("appLatest", appLatestVersion)
        .put("subsChecked", subscriptionsChecked)
        .put("plugins", JSONArray(pluginUpdates.map {
            JSONObject().put("id", it.pluginId).put("name", it.name)
                .put("current", it.currentVersion).put("new", it.newVersion)
                .put("subUrl", it.subscriptionUrl).put("subName", it.subscriptionName)
                .put("manifest", it.manifestUrl)
        }))
        .put("failures", JSONArray(failures.map {
            JSONObject().put("label", it.label).put("message", it.message)
        }))

    companion object {
        fun fromJSON(o: JSONObject): UpdateHubSnapshot {
            val ps = o.optJSONArray("plugins") ?: JSONArray()
            val fs = o.optJSONArray("failures") ?: JSONArray()
            return UpdateHubSnapshot(
                checkedAtMs = o.optLong("checkedAt"),
                appTag = o.optString("appTag").takeIf { it.isNotEmpty() },
                appCurrentVersion = o.optString("appCurrent"),
                appNewVersion = o.optString("appNew").takeIf { it.isNotEmpty() },
                appLatestVersion = o.optString("appLatest").takeIf { it.isNotEmpty() },
                pluginUpdates = (0 until ps.length()).map { i ->
                    val p = ps.getJSONObject(i)
                    PluginUpdateItem(
                        pluginId = p.optString("id"), name = p.optString("name"),
                        currentVersion = p.optString("current"), newVersion = p.optString("new"),
                        subscriptionUrl = p.optString("subUrl"), subscriptionName = p.optString("subName"),
                        manifestUrl = p.optString("manifest"),
                    )
                },
                failures = (0 until fs.length()).map { i ->
                    val f = fs.getJSONObject(i)
                    UpdateHubFailure(f.optString("label"), f.optString("message"))
                },
                subscriptionsChecked = o.optInt("subsChecked"),
            )
        }
    }
}

/** What a tap on the home update entry should do. */
enum class HomeUpdateClickAction { START_DETECTION, NOOP }

/** Pure aggregation rules for the home update hub; unit-tested without Android UI. */
object UpdateHubLogic {
    /** How long a persisted detection result stays valid on the home entry. */
    const val TTL_MS: Long = 6L * 60 * 60 * 1000
    const val APP_KEY = "app"
    const val APP_FAILURE_LABEL = "App 本身"

    fun isExpired(checkedAtMs: Long, nowMs: Long): Boolean =
        checkedAtMs <= 0L || nowMs < checkedAtMs || nowMs - checkedAtMs >= TTL_MS

    /**
     * Every tap on the home entry forces a fresh detection, even when a cached
     * snapshot is still inside the TTL and says "already latest" — the plugin
     * page can have found a newer remote version in the meantime. The cached
     * snapshot is only for the passive badge/banner, never a tap shortcut.
     * While a detection is already running, taps are ignored so a second run
     * never starts.
     */
    fun homeClickAction(detecting: Boolean, snapshot: UpdateHubSnapshot?): HomeUpdateClickAction =
        if (detecting) HomeUpdateClickAction.NOOP else HomeUpdateClickAction.START_DETECTION

    fun isNewer(remote: String?, installed: String): Boolean =
        !remote.isNullOrBlank() && PluginManifest.compare(remote, installed) > 0

    /**
     * Builds the updatable plugin list from already-refreshed subscriptions.
     * Same rule as the plugin page: installed plugins only, remote version strictly
     * newer, highest remote version wins when several subscriptions carry the plugin.
     */
    fun buildPluginUpdates(
        installed: List<PluginStore.Installed>,
        subscriptions: List<PluginSubscription>,
        adultUnlocked: Boolean = true,
    ): List<PluginUpdateItem> {
        val byId = installed.associateBy { it.id }
        val best = LinkedHashMap<String, PluginUpdateItem>()
        for (sub in subscriptions) {
            for (e in sub.plugins) {
                val inst = byId[e.id] ?: continue
                if (inst.adult && !adultUnlocked) continue
                if (e.adult == true && !adultUnlocked) continue
                val remote = e.version ?: continue
                if (!isNewer(remote, inst.version)) continue
                val prev = best[e.id]
                if (prev == null || PluginManifest.compare(remote, prev.newVersion) > 0) {
                    best[e.id] = PluginUpdateItem(
                        pluginId = e.id,
                        name = inst.name.ifEmpty { e.name },
                        currentVersion = inst.version,
                        newVersion = remote,
                        subscriptionUrl = sub.url,
                        subscriptionName = sub.name.ifEmpty { sub.url },
                        manifestUrl = e.manifest,
                    )
                }
            }
        }
        return best.values.sortedBy { it.name }
    }

    /** Selection keys: [APP_KEY] (when an App update exists) plus every updatable plugin id. */
    fun defaultSelectedKeys(snapshot: UpdateHubSnapshot?): Set<String> {
        if (snapshot == null) return emptySet()
        return buildSet {
            if (snapshot.hasAppUpdate) add(APP_KEY)
            snapshot.pluginUpdates.forEach { add(it.pluginId) }
        }
    }

    fun remainingCount(snapshot: UpdateHubSnapshot?, upgradedPluginIds: Set<String>, appDone: Boolean): Int {
        if (snapshot == null) return 0
        val pluginsLeft = snapshot.pluginUpdates.count { it.pluginId !in upgradedPluginIds }
        val appLeft = if (snapshot.hasAppUpdate && !appDone) 1 else 0
        return pluginsLeft + appLeft
    }

    fun hasAppFailure(snapshot: UpdateHubSnapshot): Boolean =
        snapshot.failures.any { it.label == APP_FAILURE_LABEL }

    /**
     * One-line App status for the detection sheet when App is neither updatable
     * (the selectable App row shows it) nor failed (the failure line shows it),
     * so a detection result always states the App outcome explicitly instead of
     * leaving its absence ambiguous. Null when there is nothing to add.
     */
    fun appStatusLine(snapshot: UpdateHubSnapshot, appIgnored: Boolean = false): String? {
        if (appIgnored || snapshot.hasAppUpdate || hasAppFailure(snapshot)) return null
        val current = snapshot.appCurrentVersion.ifBlank { snapshot.appLatestVersion.orEmpty() }
        if (current.isBlank()) return null
        val latest = snapshot.appLatestVersion
        return if (!latest.isNullOrBlank() && latest != current) {
            "App 本身 v$current，已是最新（最新 v$latest）"
        } else {
            "App 本身 v$current，已是最新"
        }
    }

    fun withoutUpgraded(snapshot: UpdateHubSnapshot, upgradedPluginIds: Set<String>): UpdateHubSnapshot =
        snapshot.copy(pluginUpdates = snapshot.pluginUpdates.filterNot { it.pluginId in upgradedPluginIds })

    fun isPluginIgnored(item: PluginUpdateItem, ignores: UpdateIgnores): Boolean =
        item.pluginId in ignores.permanentPlugins ||
            item.subscriptionUrl in ignores.permanentGroups ||
            ignores.versionPlugins[item.pluginId] == item.newVersion ||
            ignores.versionGroups[item.subscriptionUrl]?.get(item.pluginId) == item.newVersion

    fun isAppIgnored(appNewVersion: String?, ignores: UpdateIgnores): Boolean =
        appNewVersion != null && (ignores.permanentApp || ignores.appIgnoredVersion == appNewVersion)

    /** Splits a raw detection into the visible snapshot (badge/count) and the ignored remainder. */
    fun splitByIgnores(snapshot: UpdateHubSnapshot, ignores: UpdateIgnores): Pair<UpdateHubSnapshot, UpdateHubSnapshot> {
        val ignoredPlugins = snapshot.pluginUpdates.filter { isPluginIgnored(it, ignores) }
        val visiblePlugins = snapshot.pluginUpdates.filterNot { isPluginIgnored(it, ignores) }
        val appIgnored = isAppIgnored(snapshot.appNewVersion, ignores)
        val visible = snapshot.copy(
            appTag = if (appIgnored) null else snapshot.appTag,
            appNewVersion = if (appIgnored) null else snapshot.appNewVersion,
            pluginUpdates = visiblePlugins,
        )
        val ignored = snapshot.copy(
            appTag = if (appIgnored) snapshot.appTag else null,
            appNewVersion = if (appIgnored) snapshot.appNewVersion else null,
            pluginUpdates = ignoredPlugins,
            failures = emptyList(),
        )
        return visible to ignored
    }

    /** Rebuilds the unfiltered detection from its visible + ignored parts (for restore). */
    fun mergeRaw(visible: UpdateHubSnapshot?, ignored: UpdateHubSnapshot?): UpdateHubSnapshot? {
        if (visible == null) return ignored
        if (ignored == null) return visible
        val appSource = if (visible.hasAppUpdate) visible else ignored
        return visible.copy(
            appTag = appSource.appTag,
            appNewVersion = appSource.appNewVersion,
            appLatestVersion = visible.appLatestVersion ?: ignored.appLatestVersion,
            pluginUpdates = (visible.pluginUpdates + ignored.pluginUpdates).sortedBy { it.name },
            subscriptionsChecked = maxOf(visible.subscriptionsChecked, ignored.subscriptionsChecked),
        )
    }

    fun ignorePlugin(ignores: UpdateIgnores, item: PluginUpdateItem, permanent: Boolean): UpdateIgnores =
        if (permanent) ignores.copy(
            permanentPlugins = ignores.permanentPlugins + item.pluginId,
            versionPlugins = ignores.versionPlugins - item.pluginId,
        ) else ignores.copy(versionPlugins = ignores.versionPlugins + (item.pluginId to item.newVersion))

    fun ignoreGroup(ignores: UpdateIgnores, subscriptionUrl: String, items: List<PluginUpdateItem>, permanent: Boolean): UpdateIgnores =
        if (permanent) ignores.copy(
            permanentGroups = ignores.permanentGroups + subscriptionUrl,
            versionGroups = ignores.versionGroups - subscriptionUrl,
        ) else if (items.isEmpty()) ignores else ignores.copy(
            versionGroups = ignores.versionGroups + (subscriptionUrl to items.associate { it.pluginId to it.newVersion }),
        )

    fun ignoreApp(ignores: UpdateIgnores, appNewVersion: String?, permanent: Boolean): UpdateIgnores =
        if (permanent) ignores.copy(permanentApp = true, appIgnoredVersion = null)
        else if (appNewVersion.isNullOrBlank()) ignores
        else ignores.copy(appIgnoredVersion = appNewVersion)

    fun restoreEntry(ignores: UpdateIgnores, entry: UpdateIgnoreEntry): UpdateIgnores = when (entry.scope) {
        UpdateIgnoreEntryScope.APP ->
            if (entry.kind == UpdateIgnoreKind.PERMANENT) ignores.copy(permanentApp = false)
            else ignores.copy(appIgnoredVersion = null)
        UpdateIgnoreEntryScope.PLUGIN -> {
            val id = entry.pluginId ?: return ignores
            if (entry.kind == UpdateIgnoreKind.PERMANENT) ignores.copy(permanentPlugins = ignores.permanentPlugins - id)
            else ignores.copy(versionPlugins = ignores.versionPlugins - id)
        }
        UpdateIgnoreEntryScope.GROUP -> {
            val url = entry.subscriptionUrl ?: return ignores
            if (entry.kind == UpdateIgnoreKind.PERMANENT) ignores.copy(permanentGroups = ignores.permanentGroups - url)
            else ignores.copy(versionGroups = ignores.versionGroups - url)
        }
    }

    /** Restorable lines for the ignored area, from the rules plus names in the last ignored detection. */
    fun ignoredEntries(ignores: UpdateIgnores, ignoredSnapshot: UpdateHubSnapshot?): List<UpdateIgnoreEntry> {
        val items = ignoredSnapshot?.pluginUpdates.orEmpty()
        val out = mutableListOf<UpdateIgnoreEntry>()
        if (ignores.permanentApp) {
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.APP, UpdateIgnoreKind.PERMANENT,
                title = "App 本身", detail = "永久忽略 App 更新：今后所有 App 版本都不再提示",
            )
        }
        ignores.appIgnoredVersion?.let { v ->
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.APP, UpdateIgnoreKind.THIS_VERSION,
                ignoredVersion = v, title = "App 本身",
                detail = "忽略此版本 v$v：App 有更新版本再提示",
            )
        }
        ignores.permanentGroups.sorted().forEach { url ->
            val name = items.firstOrNull { it.subscriptionUrl == url }?.subscriptionName?.takeIf { it.isNotEmpty() }
                ?: url.substringAfterLast('/').ifEmpty { url }
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.GROUP, UpdateIgnoreKind.PERMANENT,
                subscriptionUrl = url, subscriptionName = name, title = name,
                detail = "整个订阅永久忽略：今后所有版本都不再提示",
            )
        }
        ignores.versionGroups.entries.sortedBy { it.key }.forEach { (url, versions) ->
            val name = items.firstOrNull { it.subscriptionUrl == url }?.subscriptionName?.takeIf { it.isNotEmpty() }
                ?: url.substringAfterLast('/').ifEmpty { url }
            val detail = versions.entries.sortedBy { it.key }
                .joinToString("、") { (id, v) -> "${items.firstOrNull { it.pluginId == id }?.name ?: id} v$v" }
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.GROUP, UpdateIgnoreKind.THIS_VERSION,
                subscriptionUrl = url, subscriptionName = name, title = name,
                detail = "忽略组内当前版本${if (detail.isEmpty()) "" else "：$detail"}；组内有更新版本再提示",
            )
        }
        ignores.permanentPlugins.sorted().forEach { id ->
            val item = items.firstOrNull { it.pluginId == id }
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.PLUGIN, UpdateIgnoreKind.PERMANENT,
                pluginId = id, subscriptionUrl = item?.subscriptionUrl, subscriptionName = item?.subscriptionName,
                title = item?.name?.takeIf { it.isNotEmpty() } ?: id,
                detail = "永久忽略：今后所有版本都不再提示" +
                    (item?.subscriptionName?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            )
        }
        ignores.versionPlugins.entries.sortedBy { it.key }.forEach { (id, v) ->
            val item = items.firstOrNull { it.pluginId == id }
            out += UpdateIgnoreEntry(
                UpdateIgnoreEntryScope.PLUGIN, UpdateIgnoreKind.THIS_VERSION,
                pluginId = id, subscriptionUrl = item?.subscriptionUrl, subscriptionName = item?.subscriptionName,
                ignoredVersion = v,
                title = item?.name?.takeIf { it.isNotEmpty() } ?: id,
                detail = "忽略此版本 v$v：有更新版本再提示" +
                    (item?.subscriptionName?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            )
        }
        return out
    }

    /**
     * Reconciles a persisted snapshot with the App version installed now.
     * A detection made before an App update was installed still carries that
     * update as appNewVersion; counting it again after the update (or after a
     * newer one) would keep a stale badge on the home entry. The App component
     * is kept only while the recorded new version is strictly newer than the
     * installed version; plugin updates and failures are preserved unchanged.
     */
    fun reconcileWithInstalled(snapshot: UpdateHubSnapshot, installedVersion: List<Int>): UpdateHubSnapshot {
        if (installedVersion.isEmpty()) return snapshot
        val installedText = installedVersion.joinToString(".")
        val newVersion = snapshot.appNewVersion?.let { AppRelease.parseVersion(it) }
        val appStillNewer = newVersion != null && AppRelease.compare(newVersion, installedVersion) > 0
        return if (appStillNewer) {
            if (snapshot.appCurrentVersion == installedText) snapshot
            else snapshot.copy(appCurrentVersion = installedText)
        } else {
            snapshot.copy(appCurrentVersion = installedText, appTag = null, appNewVersion = null)
        }
    }
}

/**
 * Orchestrates unified detection on top of the existing paths only:
 * App via [AppUpdater.checkNewerRelease], subscriptions via
 * [PluginStore.refreshSubscription], plugin upgrades via [PluginStore.interpret]
 * (which preserves enabled state, extra domains and plugin storage).
 */
class UpdateHubController(
    private val store: PluginStore,
    private val updater: AppUpdater,
    private val sp: SharedPreferences,
) {
    /** Visible (non-ignored) detection result; the badge counts only this. */
    var snapshot by mutableStateOf<UpdateHubSnapshot?>(null)
        private set
    /** Ignored remainder of the last detection, shown in the restorable ignored area. */
    var ignoredSnapshot by mutableStateOf<UpdateHubSnapshot?>(null)
        private set
    var ignores by mutableStateOf(UpdateIgnores())
        private set
    var detecting by mutableStateOf(false)
        private set
    var progressText by mutableStateOf<String?>(null)
        private set

    private var inMemoryAppRelease: AppRelease? = null
    private var rawSnapshot: UpdateHubSnapshot? = null
    private val detectGuard = AtomicBoolean(false)

    init {
        val loadedIgnores = UpdateIgnores.decode(sp.getString(KEY_IGNORES, null))
        ignores = loadedIgnores
        val visible = loadOne(KEY_SNAPSHOT)
        val ignored = loadOne(KEY_IGNORED_SNAPSHOT)
        val raw = UpdateHubLogic.mergeRaw(visible, ignored)
        val reconciled = raw?.let { UpdateHubLogic.reconcileWithInstalled(it, updater.currentVersion) }
        rawSnapshot = reconciled
        if (reconciled != null) {
            val (vis, ign) = UpdateHubLogic.splitByIgnores(reconciled, loadedIgnores)
            snapshot = vis
            ignoredSnapshot = ign
            if (reconciled != raw) persistAll(vis, ign, loadedIgnores)
        }
    }

    private fun loadOne(key: String): UpdateHubSnapshot? = runCatching {
        val raw = sp.getString(key, null)?.takeIf { it.isNotBlank() } ?: return null
        UpdateHubSnapshot.fromJSON(JSONObject(raw))
    }.getOrNull()

    private fun persist(s: UpdateHubSnapshot?, key: String = KEY_SNAPSHOT) {
        val editor = sp.edit()
        if (s == null) editor.remove(key) else editor.putString(key, s.toJSON().toString())
        editor.apply()
    }

    private fun persistAll(visible: UpdateHubSnapshot?, ignored: UpdateHubSnapshot?, allIgnores: UpdateIgnores) {
        sp.edit()
            .putString(KEY_IGNORES, allIgnores.toJSON().toString())
            .apply()
        persist(ignored, KEY_IGNORED_SNAPSHOT)
        persist(visible, KEY_SNAPSHOT)
    }

    /** Re-splits the last raw detection under [newIgnores] and persists every part. */
    private fun applyIgnores(newIgnores: UpdateIgnores) {
        ignores = newIgnores
        val raw = rawSnapshot ?: return
        val (vis, ign) = UpdateHubLogic.splitByIgnores(raw, newIgnores)
        snapshot = vis
        ignoredSnapshot = ign
        persistAll(vis, ign, newIgnores)
    }

    fun ignorePlugin(item: PluginUpdateItem, permanent: Boolean) =
        applyIgnores(UpdateHubLogic.ignorePlugin(ignores, item, permanent))

    fun ignoreGroup(subscriptionUrl: String, permanent: Boolean) {
        val items = rawSnapshot?.pluginUpdates.orEmpty().filter { it.subscriptionUrl == subscriptionUrl }
        applyIgnores(UpdateHubLogic.ignoreGroup(ignores, subscriptionUrl, items, permanent))
    }

    fun ignoreApp(permanent: Boolean) {
        val version = rawSnapshot?.appNewVersion ?: snapshot?.appNewVersion ?: ignoredSnapshot?.appNewVersion
        applyIgnores(UpdateHubLogic.ignoreApp(ignores, version, permanent))
    }

    fun restoreIgnore(entry: UpdateIgnoreEntry) =
        applyIgnores(UpdateHubLogic.restoreEntry(ignores, entry))

    /**
     * Full detection: App first, then each subscription one by one.
     * A failing item is recorded and never stops the remaining items.
     */
    suspend fun detect() {
        if (!detectGuard.compareAndSet(false, true)) return
        detecting = true
        try {
            val failures = mutableListOf<UpdateHubFailure>()
            progressText = "正在检测 App 更新…"
            var appRelease: AppRelease? = null
            var appNewest: AppRelease? = null
            runCatching { updater.checkNewestRelease() }
                .onSuccess { newest ->
                    appNewest = newest
                    appRelease = newest?.takeIf { AppRelease.compare(it.version, updater.currentVersion) > 0 }
                }
                .onFailure {
                    failures += UpdateHubFailure(
                        UpdateHubLogic.APP_FAILURE_LABEL,
                        (it as? PluginException)?.friendly ?: it.message ?: it.javaClass.simpleName,
                    )
                }
            inMemoryAppRelease = appRelease

            val subs = store.subscriptions.toList()
            val successful = mutableListOf<PluginSubscription>()
            subs.forEachIndexed { index, sub ->
                val label = sub.name.ifEmpty { sub.url }
                progressText = "正在检测订阅 ${index + 1}/${subs.size}：$label"
                val refreshed = withContext(Dispatchers.IO) {
                    runCatching { store.refreshSubscription(sub.url) }
                }
                refreshed.fold(
                    onSuccess = { updated ->
                        when {
                            updated == null -> failures += UpdateHubFailure(label, "订阅已不存在")
                            !updated.error.isNullOrBlank() -> failures += UpdateHubFailure(label, updated.error!!)
                            else -> successful += updated
                        }
                    },
                    onFailure = {
                        failures += UpdateHubFailure(
                            label,
                            (it as? PluginException)?.friendly ?: it.message ?: it.javaClass.simpleName,
                        )
                    },
                )
            }

            progressText = "正在汇总…"
            val pluginUpdates = UpdateHubLogic.buildPluginUpdates(store.plugins.toList(), successful)
            val result = UpdateHubSnapshot(
                checkedAtMs = System.currentTimeMillis(),
                appTag = appRelease?.tag,
                appCurrentVersion = updater.currentVersion.joinToString("."),
                appNewVersion = appRelease?.versionName,
                appLatestVersion = appNewest?.versionName,
                pluginUpdates = pluginUpdates,
                failures = failures,
                subscriptionsChecked = subs.size,
            )
            rawSnapshot = result
            val (vis, ign) = UpdateHubLogic.splitByIgnores(result, ignores)
            snapshot = vis
            ignoredSnapshot = ign
            persistAll(vis, ign, ignores)
        } finally {
            detectGuard.set(false)
            detecting = false
            progressText = null
        }
    }

    /** Upgrades one plugin through the existing subscription install path; removes it from the snapshot on success. */
    suspend fun upgradePlugin(item: PluginUpdateItem): String {
        val pasted = withContext(Dispatchers.IO) {
            store.interpret(item.manifestUrl, "订阅：${item.subscriptionUrl}")
        }
        val version = when (pasted) {
            is PluginStore.Pasted.Plugin -> pasted.rec.version
            is PluginStore.Pasted.Subscription -> item.newVersion
            is PluginStore.Pasted.TVBox -> item.newVersion
        }
        withContext(Dispatchers.Main) {
            val base = rawSnapshot ?: snapshot
            base?.let { s ->
                val nextRaw = UpdateHubLogic.withoutUpgraded(s, setOf(item.pluginId))
                rawSnapshot = nextRaw
                val (vis, ign) = UpdateHubLogic.splitByIgnores(nextRaw, ignores)
                snapshot = vis
                ignoredSnapshot = ign
                persistAll(vis, ign, ignores)
            }
        }
        return "已升级到 v$version"
    }

    /** Opens the existing App update dialog for the detected release (download + system installer there). */
    suspend fun openAppUpgrade(): Boolean {
        val tag = snapshot?.appTag ?: inMemoryAppRelease?.tag ?: return false
        val release = inMemoryAppRelease?.takeIf { it.tag == tag }
            ?: updater.fetchReleaseList().firstOrNull { it.tag == tag }
            ?: return false
        updater.selectRelease(release)
        return true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * Runs a full detection surviving navigation; reports the fresh snapshot when done.
     * Returns false (and never calls [onComplete] with a stale snapshot) when a
     * detection is already running, so repeated taps cannot double-run or
     * double-report.
     */
    fun detectAsync(onComplete: (UpdateHubSnapshot?) -> Unit): Boolean {
        if (detecting || detectGuard.get()) return false
        scope.launch {
            runCatching { detect() }
            onComplete(snapshot)
        }
        return true
    }

    /** Sequentially upgrades [items], then optionally opens the existing App update dialog. */
    fun upgradePlugins(
        items: List<PluginUpdateItem>,
        openAppAfter: Boolean,
        onItem: (String, String) -> Unit,
        onAppOpened: () -> Unit,
        onFinished: () -> Unit,
    ) {
        scope.launch {
            for (item in items) {
                val msg = runCatching { upgradePlugin(item) }
                    .fold({ it }, { it.message ?: it.javaClass.simpleName })
                onItem(item.pluginId, msg)
            }
            if (openAppAfter) {
                val opened = runCatching { openAppUpgrade() }.getOrDefault(false)
                if (opened) onAppOpened()
                else onItem(UpdateHubLogic.APP_KEY, "打开 App 更新失败，请到「我的 → 检查更新」重试")
            }
            onFinished()
        }
    }

    companion object {
        private const val KEY_SNAPSHOT = "updateHub.snapshot"
        private const val KEY_IGNORED_SNAPSHOT = "updateHub.ignoredSnapshot"
        private const val KEY_IGNORES = "updateHub.ignores"

        fun formatCheckedAt(ms: Long): String =
            if (ms <= 0L) "暂无" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(java.util.Date(ms))
    }
}
