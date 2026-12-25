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
    fun appStatusLine(snapshot: UpdateHubSnapshot): String? {
        if (snapshot.hasAppUpdate || hasAppFailure(snapshot)) return null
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
    var snapshot by mutableStateOf<UpdateHubSnapshot?>(loadPersisted())
        private set
    var detecting by mutableStateOf(false)
        private set
    var progressText by mutableStateOf<String?>(null)
        private set

    private var inMemoryAppRelease: AppRelease? = null
    private val detectGuard = AtomicBoolean(false)

    private fun loadPersisted(): UpdateHubSnapshot? = runCatching {
        val raw = sp.getString(KEY_SNAPSHOT, null)?.takeIf { it.isNotBlank() } ?: return null
        val loaded = UpdateHubSnapshot.fromJSON(JSONObject(raw))
        val reconciled = UpdateHubLogic.reconcileWithInstalled(loaded, updater.currentVersion)
        if (reconciled != loaded) persist(reconciled)
        reconciled
    }.getOrNull()

    private fun persist(s: UpdateHubSnapshot?) {
        val editor = sp.edit()
        if (s == null) editor.remove(KEY_SNAPSHOT) else editor.putString(KEY_SNAPSHOT, s.toJSON().toString())
        editor.apply()
    }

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
            snapshot = result
            persist(result)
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
            snapshot?.let { s ->
                val next = UpdateHubLogic.withoutUpgraded(s, setOf(item.pluginId))
                snapshot = next
                persist(next)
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

        fun formatCheckedAt(ms: Long): String =
            if (ms <= 0L) "暂无" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(java.util.Date(ms))
    }
}
