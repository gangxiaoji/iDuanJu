package app.iduanju.plugin

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import app.iduanju.core.plugin.*
import app.iduanju.data.SettingsStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Installed idj1 plugins (iOS PluginStore): files/plugins/<id>/{bundle.idjplugin,storage.json}; index in prefs. */
class PluginStore(private val ctx: Context,
    // Injectable only as an app-code dependency for deterministic native storage tests.
    // Production callers keep the HTTPS/capped downloader below.
    private val subscriptionLoader: (String) -> String = { download(it) }
) {
    data class Installed(
        val id: String,
        val name: String,
        val type: String,
        val adult: Boolean,
        val version: String,
        val enabled: Boolean,
        val origin: String,
        val extraDomains: List<String> = emptyList(),
    ) {
        fun toJSON() = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("type", type)
            .put("adult", adult)
            .put("version", version)
            .put("enabled", enabled)
            .put("origin", origin)
            .apply {
                if (extraDomains.isNotEmpty()) put("extraDomains", JSONArray(extraDomains))
            }
        companion object {
            fun of(o: JSONObject): Installed {
                val arr = o.optJSONArray("extraDomains")
                val extra = if (arr != null) {
                    (0 until arr.length()).mapNotNull { idx ->
                        DomainRule.parse(arr.optString(idx))?.text
                    }.distinct()
                } else emptyList()
                return Installed(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    type = o.optString("type"),
                    adult = o.optBoolean("adult"),
                    version = o.optString("version"),
                    enabled = o.optBoolean("enabled", true),
                    origin = o.optString("origin"),
                    extraDomains = extra,
                )
            }
        }
    }

    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    private val root = File(ctx.filesDir, "plugins")
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autoRefreshInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    val plugins = mutableStateListOf<Installed>()
    private val live = HashMap<String, PluginVideo>()
    private val danmakuCaps = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val manifestCache = java.util.concurrent.ConcurrentHashMap<String, PluginManifest>()
    private val capsCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    private val extraDomainsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val lastVerifyUrl = java.util.concurrent.ConcurrentHashMap<String, String>()
    val logs = HashMap<String, ArrayDeque<String>>()

    init {
        allowInsecureURLs = sp.getBoolean(ALLOW_INSECURE, false)
        try { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) } catch (_: Exception) {}
        plugins.forEach {
            extraDomainsCache[it.id] = it.extraDomains
            refreshDanmakuCap(it.id)
        }
    }

    val allowInsecureImports: Boolean get() = sp.getBoolean(ALLOW_INSECURE, false)

    fun setAllowInsecureImports(on: Boolean) {
        sp.edit().putBoolean(ALLOW_INSECURE, on).apply()
        allowInsecureURLs = on
    }

    private fun onMainSync(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { block(); return }
        val latch = java.util.concurrent.CountDownLatch(1)
        var err: Throwable? = null
        mainHandler.post { try { block() } catch (t: Throwable) { err = t } finally { latch.countDown() } }
        latch.await()
        err?.let { throw it }
    }

    private fun save() { sp.edit().putString(KEY, JSONArray(plugins.map { it.toJSON() }).toString()).apply() }

    /** Cached manifest loaded from disk (never blocks QuickJS). */
    fun manifest(id: String): PluginManifest? = manifestCache[id] ?: runCatching {
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.readText() ?: return null
        PluginBundle.parse(text).manifest.also { manifestCache[id] = it }
    }.getOrNull()

    /** Static capability check (manifest.capabilities or source export) — never blocks QuickJS on the main thread. */
    fun hasCapability(id: String, cap: String): Boolean {
        val caps = capsCache.getOrPut(id) { detectCapsFromDisk(id) }
        return cap in caps
    }

    fun hasDanmakuCapability(id: String): Boolean = danmakuCaps.getOrPut(id) {
        hasCapability(id, "danmaku")
    }

    fun videoPlugins(adultUnlocked: Boolean, capability: String? = null): List<Installed> =
        visible(adultUnlocked).filter {
            isPlayableVideoType(it.type) && (capability == null || hasCapability(it.id, capability))
        }

    fun musicPlugins(capability: String? = null): List<Installed> =
        plugins.filter {
            it.enabled && it.type == "music" && (capability == null || hasCapability(it.id, capability))
        }

    private fun refreshDanmakuCap(id: String, bundle: PluginBundle? = null) {
        if (bundle != null) {
            manifestCache[id] = bundle.manifest
            val caps = buildStaticCaps(bundle)
            capsCache[id] = caps
            danmakuCaps[id] = "danmaku" in caps
        } else {
            val caps = detectCapsFromDisk(id)
            capsCache[id] = caps
            danmakuCaps[id] = "danmaku" in caps
        }
    }

    private fun buildStaticCaps(b: PluginBundle): Set<String> {
        val out = HashSet<String>(b.manifest.capabilities)
        for (name in KNOWN_OPTIONAL_EXPORTS) {
            if (Regex("""(?:async\s+)?$name\s*(?:\(|:)""").containsMatchIn(b.source)) out.add(name)
        }
        return out
    }

    private fun detectCapsFromDisk(id: String): Set<String> = runCatching {
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.readText() ?: return emptySet()
        val b = PluginBundle.parse(text)
        manifestCache[id] = b.manifest
        buildStaticCaps(b)
    }.getOrDefault(emptySet())

    fun reloadFromDisk() {
        synchronized(live) { live.values.forEach { runCatching { it.inst.close() } }; live.clear() }
        danmakuCaps.clear()
        manifestCache.clear()
        capsCache.clear()
        extraDomainsCache.clear()
        onMainSync {
            plugins.clear()
            runCatching { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) }
            plugins.forEach {
                extraDomainsCache[it.id] = it.extraDomains
                refreshDanmakuCap(it.id)
            }
            subscriptions.clear()
            runCatching { val a = JSONArray(sp.getString(SUBS, "[]")); for (i in 0 until a.length()) subscriptions.add(PluginSubscription.fromJSON(a.getJSONObject(i))) }
            app.iduanju.ui.profile.invalidateActorRanking()
        }
    }

    fun log(id: String, m: String) {
        android.util.Log.i("idj-plugin", "[$id] $m")
        synchronized(logs) { val q = logs.getOrPut(id) { ArrayDeque() }; q.addLast(m); while (q.size > 200) q.removeFirst() }
    }

    fun logLines(id: String): List<String> = synchronized(logs) { logs[id]?.toList().orEmpty() }

    fun clearLogs(id: String) {
        synchronized(logs) { logs.remove(id) }
    }

    /** Validates + test-loads in a fresh engine before saving (a broken plugin never gets installed). */
    fun install(text: String, origin: String = "manual"): Installed {
        val b = PluginBundle.parse(text)
        val dir = File(root, b.manifest.id)
        val probe = PluginInstance(b, PluginHost(b.manifest, dir, log = { log(b.manifest.id, it) }), ::QuickJSEngine)
        try {
            val missing = b.manifest.type?.required.orEmpty().filterNot { probe.has(it) }
            if (missing.isNotEmpty()) {
                throw PluginException("E_INSTALL", "脚本缺少必需导出函数：${missing.joinToString("、")}")
            }
        } finally {
            probe.close()
        }
        dir.mkdirs(); File(dir, "bundle.idjplugin").writeText(text)
        synchronized(live) { live.remove(b.manifest.id)?.inst?.close() }
        refreshDanmakuCap(b.manifest.id, b)
        val m = b.manifest
        var rec: Installed? = null
        onMainSync {
            val prev = plugins.firstOrNull { it.id == m.id }
            val r = Installed(
                id = m.id,
                name = m.name,
                type = m.typeRaw,
                adult = m.adult,
                version = m.version,
                enabled = prev?.enabled ?: true,
                origin = origin,
                extraDomains = prev?.extraDomains.orEmpty(),
            )
            extraDomainsCache[m.id] = r.extraDomains
            val i = plugins.indexOfFirst { it.id == m.id }
            if (i >= 0) plugins[i] = r else plugins.add(r)
            save()
            app.iduanju.data.Catalog.invalidatePlugin(m.id)
            app.iduanju.ui.home.PluginEditorialCache.invalidate(m.id)
            app.iduanju.ui.home.BoardCache.invalidate(m.id)
            app.iduanju.ui.search.clearSearchHotCache()
            app.iduanju.ui.profile.invalidateActorRanking()
            rec = r
        }
        log(m.id, "✓ 已安装 ${m.name} ${m.version}")
        return rec!!
    }

    /**
     * Bytes of the stored .idjplugin bundle for an installed plugin, validated
     * through the same parser the importer uses. Only bundle.idjplugin is read:
     * runtime storage.json / cookies.json (login state) in the same directory
     * are never included, so the exported file re-imports exactly as installed.
     */
    fun exportBundleBytes(installed: Installed): ByteArray {
        val file = File(root, "${installed.id}/bundle.idjplugin")
        if (!file.isFile) throw PluginException("E_INSTALL", "插件包文件不存在，无法导出「${installed.name}」")
        return validatedExportBytes(installed.id, file.readBytes())
    }

    fun remove(id: String) {
        synchronized(live) { live.remove(id)?.inst?.close() }
        danmakuCaps.remove(id)
        manifestCache.remove(id)
        capsCache.remove(id)
        extraDomainsCache.remove(id)
        app.iduanju.ui.components.DomainAuthHost.clearDenials(id)
        File(root, id).deleteRecursively()
        onMainSync {
            plugins.removeAll { it.id == id }
            save()
            app.iduanju.data.Catalog.invalidatePlugin(id)
            app.iduanju.ui.home.PluginEditorialCache.invalidate(id)
            app.iduanju.ui.home.BoardCache.invalidate(id)
            app.iduanju.ui.search.clearSearchHotCache()
            app.iduanju.ui.profile.invalidateActorRanking()
        }
        runCatching { app.iduanju.IdjApp.instance.pluginAccounts.onPluginRemoved(id) }
    }

    fun clearData(id: String) {
        synchronized(live) { live.remove(id)?.inst?.close() }
        val dir = File(root, id)
        runCatching { File(dir, "cookies.json").delete() }
        runCatching { File(dir, "storage.json").delete() }
        onMainSync {
            app.iduanju.data.Catalog.invalidatePlugin(id)
            app.iduanju.ui.home.PluginEditorialCache.invalidate(id)
            app.iduanju.ui.home.BoardCache.invalidate(id)
            app.iduanju.ui.search.clearSearchHotCache()
            app.iduanju.ui.profile.invalidateActorRanking()
        }
        runCatching { app.iduanju.IdjApp.instance.pluginAccounts.onPluginDataCleared(id) }
        log(id, "已清除 cookie 与插件存储")
    }

    fun clearCookies(id: String) {
        synchronized(live) { live[id]?.inst?.host?.clearCookies() }
        runCatching { File(root, "$id/cookies.json").delete() }
    }

    fun authorizedCookieProbeUrls(id: String): List<String> {
        val m = manifest(id)
        val rules: List<String> = m?.httpDomains.orEmpty() + extraDomains(id)
        val policy = DomainPolicy(rules)
        return buildList {
            for (d in rules) {
                val trimmed = d.trim().lowercase()
                val clean = trimmed.removePrefix("*.")
                if (clean.isEmpty()) continue
                if (policy.allows(clean)) add("https://$clean/")
                if (trimmed.startsWith("*.")) {
                    for (sub in listOf("www", "api", "m")) {
                        val subHost = "$sub.$clean"
                        if (policy.allows(subHost)) add("https://$subHost/")
                    }
                }
                val parts = clean.split('.')
                if (parts.size >= 3) {
                    val rootHost = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
                    if (policy.allows(rootHost)) add("https://$rootHost/")
                }
            }
        }.distinct()
    }

    fun importWebCookies(
        id: String,
        url: String,
        rawCookies: String,
        ua: String = "",
        perUrlCookies: Map<String, String> = emptyMap(),
    ) {
        val v = runCatching { video(id) }.getOrNull() ?: return
        val host = v.inst.host
        if (perUrlCookies.isNotEmpty()) {
            for ((u, raw) in perUrlCookies) {
                if (host.allowed(u) && raw.isNotBlank()) {
                    host.importCookies(u, raw)
                }
            }
        } else {
            host.importCookies(url, rawCookies)
        }
        if (ua.isNotBlank()) host.learnedUA = ua
        log(id, "已从登录/验证页同步 Cookie")
    }

    /** Parses manual Cookie text/JSON and writes only to the manifest's HTTPS login origin. */
    fun importManualCookies(id: String, rawCookie: String): Int {
        if (rawCookie.isBlank()) return 0
        val v = runCatching { video(id) }.getOrNull() ?: return 0
        val count = PluginManualCookieImporter.import(v.inst.host, v.m, rawCookie)
        if (count > 0) log(id, "已手动导入 $count 条登录 Cookie")
        return count
    }

    fun setEnabled(id: String, on: Boolean) {
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                plugins[i] = plugins[i].copy(enabled = on)
                save()
                app.iduanju.data.Catalog.invalidatePlugin(id)
                app.iduanju.ui.profile.invalidateActorRanking()
            }
        }
    }

    fun setEnabledBatch(ids: Set<String>, on: Boolean): Int {
        if (ids.isEmpty()) return 0
        var changed = 0
        onMainSync {
            for (i in plugins.indices) {
                val p = plugins[i]
                if (p.id in ids && p.enabled != on) {
                    plugins[i] = p.copy(enabled = on)
                    app.iduanju.data.Catalog.invalidatePlugin(p.id)
                    changed++
                }
            }
            if (changed > 0) {
                save()
                app.iduanju.ui.profile.invalidateActorRanking()
            }
        }
        return changed
    }

    fun removeBatch(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        var removed = 0
        synchronized(live) {
            for (id in ids) live.remove(id)?.inst?.close()
        }
        for (id in ids) {
            danmakuCaps.remove(id)
            manifestCache.remove(id)
            capsCache.remove(id)
            extraDomainsCache.remove(id)
            app.iduanju.ui.components.DomainAuthHost.clearDenials(id)
            File(root, id).deleteRecursively()
        }
        onMainSync {
            val before = plugins.size
            plugins.removeAll { it.id in ids }
            removed = before - plugins.size
            if (removed > 0) {
                save()
                for (id in ids) {
                    app.iduanju.data.Catalog.invalidatePlugin(id)
                    app.iduanju.ui.home.PluginEditorialCache.invalidate(id)
                    app.iduanju.ui.home.BoardCache.invalidate(id)
                }
                app.iduanju.ui.search.clearSearchHotCache()
                app.iduanju.ui.profile.invalidateActorRanking()
            }
        }
        for (id in ids) {
            runCatching { app.iduanju.IdjApp.instance.pluginAccounts.onPluginRemoved(id) }
        }
        return removed
    }

    fun visible(adultUnlocked: Boolean) = plugins
        .filter { it.enabled && (!it.adult || adultUnlocked) }
        .sortedBy { it.adult }

    fun extraDomains(id: String): List<String> = extraDomainsCache[id].orEmpty()

    fun addDomain(id: String, domain: String): Boolean {
        val rule = DomainRule.parse(domain) ?: return false
        var added = false
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                val cur = plugins[i]
                val next = if (rule.text in cur.extraDomains) cur.extraDomains else (cur.extraDomains + rule.text)
                plugins[i] = cur.copy(extraDomains = next)
                extraDomainsCache[id] = next
                save()
                app.iduanju.data.Catalog.invalidatePlugin(id)
                app.iduanju.ui.home.PluginEditorialCache.invalidate(id)
                app.iduanju.ui.home.BoardCache.invalidate(id)
                added = true
            }
        }
        if (added) {
            synchronized(live) { live[id]?.inst?.host?.addExtraDomain(rule.text) }
            app.iduanju.ui.components.DomainAuthHost.clearDenials(id)
            log(id, "✓ 已授权域名 ${rule.text}")
        }
        return added
    }

    fun removeDomain(id: String, domain: String) {
        val normalized = DomainRule.parse(domain)?.text ?: domain.trim().lowercase()
        synchronized(live) { live.remove(id)?.inst?.close() }
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                val cur = plugins[i]
                val next = cur.extraDomains.filterNot { it == normalized }
                plugins[i] = cur.copy(extraDomains = next)
                extraDomainsCache[id] = next
                save()
                app.iduanju.data.Catalog.invalidatePlugin(id)
                app.iduanju.ui.home.PluginEditorialCache.invalidate(id)
                app.iduanju.ui.home.BoardCache.invalidate(id)
            }
        }
        app.iduanju.ui.components.DomainAuthHost.clearDenials(id)
        log(id, "已移除授权域名 $normalized")
    }

    private fun requestCloudflareVerification(id: String, title: String, host: PluginHost, url: String): Boolean {
        lastVerifyUrl[id] = url
        val probeUrls = authorizedCookieProbeUrls(id)
        val completed = app.iduanju.ui.components.SiteVerifyHost.requestUserVerificationBlocking(
            title = title,
            url = url,
            extraCookieUrls = probeUrls,
            onSyncedPerUrl = { perUrl, _ ->
                VerifiedCookieSources.importAllowedCookies(perUrl, { u -> host.allowed(u) }) { u, raw ->
                    host.importCookies(u, raw)
                }
            },
        ) { _, ua ->
            if (ua.isNotBlank()) host.learnedUA = ua
        }
        if (completed) lastVerifyUrl.remove(id, url)
        return completed
    }

    /** Opens the same Cloudflare WebView used by challenge detection, on the caller's IO thread. */
    fun verifyCloudflare(id: String): Boolean {
        val m = manifest(id) ?: throw PluginException("E_INTERNAL", "插件未安装")
        if (!m.cloudflare) throw PluginException("E_UNSUPPORTED", "插件未声明 Cloudflare 验证")
        val host = video(id).inst.host
        val url = lastVerifyUrl[id] ?: authorizedCookieProbeUrls(id).firstOrNull()
            ?: throw PluginException("E_CF_REQUIRED", "找不到可验证的授权站点")
        return requestCloudflareVerification(id, m.name, host, url)
    }

    /** Loaded video/shortdrama provider (lazily creates the QuickJS instance on the caller's IO thread). */
    fun video(id: String): PluginVideo = synchronized(live) {
        live[id]?.takeIf { it.inst.broken == null }?.let { return it }
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.exists() }?.readText() ?: throw PluginException("E_INTERNAL", "插件未安装")
        val b = PluginBundle.parse(text)
        refreshDanmakuCap(id, b)
        val initialExtra = extraDomains(id)
        val host = PluginHost(b.manifest, File(root, id), extraDomains = initialExtra, log = { log(id, it) }).apply {
            onVerifyRequired = { url ->
                requestCloudflareVerification(id, b.manifest.name, this, url)
            }
            onDomainPermissionRequired = { reqHost ->
                app.iduanju.ui.components.DomainAuthHost.requestApprovalBlocking(
                    pluginId = id,
                    pluginName = b.manifest.name,
                    rawHost = reqHost,
                    isAlreadyAllowed = { currentMediaPolicy().allows(reqHost) && DomainPolicy(b.manifest.httpDomains + currentExtraDomains()).allows(reqHost) },
                    onGrant = { ruleText ->
                        addExtraDomain(ruleText)
                        addDomain(id, ruleText)
                    },
                )
            }
        }
        val v = PluginVideo(PluginInstance(b, host, ::QuickJSEngine), extraDomains = initialExtra)
        live[id] = v; v
    }

    /** Novel plugin runtime (shares the QuickJS instance with [video]) — idj1 `type: "novel"`. */
    fun novel(id: String): PluginNovel = PluginNovel(video(id).inst)

    /** Enabled `type: "novel"` plugins, optionally filtered by a declared capability (e.g. `accountBookshelf`). */
    fun novelPlugins(adultUnlocked: Boolean = false, capability: String? = null): List<Installed> =
        visible(adultUnlocked).filter {
            it.type == "novel" && (capability == null || hasCapability(it.id, capability))
        }

    /** Comic plugin as a manga provider (shares the QuickJS instance with [video]). */
    fun comic(id: String): app.iduanju.core.plugin.PluginComic {
        val v = video(id); val m = v.inst.bundle.manifest
        return app.iduanju.core.plugin.PluginComic(v.inst, m.name, m.description ?: "JS 插件")
    }
    /** Media allow-list for idjimg:// refs (manifest media + http + extra domains); null when the plugin is missing or disabled. */
    fun mediaPolicy(id: String): app.iduanju.core.plugin.DomainPolicy? {
        if (plugins.none { it.id == id && it.enabled }) return null
        return manifest(id)?.let { app.iduanju.core.plugin.DomainPolicy(it.mediaDomains + it.httpDomains + extraDomains(id)) }
    }

    // MARK: subscriptions (iOS PluginStore.subscriptions, key stv.plugins.subscriptions)
    val subscriptions = mutableStateListOf<PluginSubscription>().also { l ->
        runCatching { val a = JSONArray(sp.getString(SUBS, "[]")); for (i in 0 until a.length()) l.add(PluginSubscription.fromJSON(a.getJSONObject(i))) }
    }
    private fun saveSubs() { sp.edit().putString(SUBS, JSONArray(subscriptions.map { it.toJSON() }).toString()).apply() }
    fun addSubscription(url: String): PluginSubscription {
        val u = url.trim()
        val sub = PluginSubscription.apply(subscriptionLoader(u), u)
        onMainSync { subscriptions.removeAll { it.url == u }; subscriptions.add(sub); saveSubs() }
        return sub
    }
    fun refreshSubscription(url: String): PluginSubscription? {
        val u = url.trim()
        var existing: PluginSubscription? = null
        onMainSync { existing = subscriptions.firstOrNull { it.url == u } }
        val base = existing ?: return null
        val updated = PluginSubscription.refreshPreservingLastGood(base) { subscriptionLoader(u) }
        var committed = false
        onMainSync {
            val idx = subscriptions.indexOfFirst { it.url == u }
            if (idx >= 0 && subscriptions[idx] === base) {
                subscriptions[idx] = updated
                saveSubs()
                committed = true
            }
        }
        return updated.takeIf { committed }
    }

    fun refreshSubscriptions() {
        val snap = ArrayList<PluginSubscription>()
        onMainSync { snap.addAll(subscriptions) }
        if (snap.isEmpty()) return
        val workers = minOf(6, maxOf(1, snap.size))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        val updated = try {
            val futures = snap.map { s ->
                pool.submit<PluginSubscription> {
                    PluginSubscription.refreshPreservingLastGood(s) { subscriptionLoader(s.url) }
                }
            }
            futures.mapIndexed { idx, f ->
                runCatching { f.get() }.getOrElse { snap[idx].copy(error = it.message ?: "刷新失败") }
            }
        } finally {
            pool.shutdownNow()
        }
        onMainSync {
            val merged = mergeSubscriptionRefreshResults(subscriptions.toList(), snap, updated)
            subscriptions.clear()
            subscriptions.addAll(merged)
            saveSubs()
        }
    }

    /** Run a silent refresh at most once per six hours, only when enabled and subscriptions exist. */
    fun autoRefreshSubscriptionsIfNeeded(): Boolean {
        var hasSubscriptions = false
        onMainSync { hasSubscriptions = subscriptions.isNotEmpty() }
        val nowMs = System.currentTimeMillis()
        val lastRefreshMs = sp.getLong(SettingsStore.KEY_LAST_AUTO_REFRESH_SUBS_AT, 0L)
        if (!shouldAutoRefreshSubscriptions(
                enabled = sp.getBoolean(SettingsStore.KEY_AUTO_REFRESH_SUBS, true),
                hasSubscriptions = hasSubscriptions,
                nowMs = nowMs,
                lastRefreshMs = lastRefreshMs,
                inFlight = autoRefreshInFlight.get(),
            ) || !autoRefreshInFlight.compareAndSet(false, true)
        ) return false

        Thread({
            try {
                refreshSubscriptions()
                sp.edit().putLong(SettingsStore.KEY_LAST_AUTO_REFRESH_SUBS_AT, System.currentTimeMillis()).apply()
            } catch (e: Exception) {
                android.util.Log.w("PluginStore", "自动刷新订阅失败", e)
            } finally {
                autoRefreshInFlight.set(false)
            }
        }, "idj-subscription-auto-refresh").apply { isDaemon = true }.start()
        return true
    }

    fun removeFailedSubscriptions(): Int {
        var removed = 0
        onMainSync {
            val before = subscriptions.size
            subscriptions.removeAll { !it.error.isNullOrBlank() }
            removed = before - subscriptions.size
            if (removed > 0) saveSubs()
        }
        return removed
    }

    fun removeSubscription(url: String) { onMainSync { subscriptions.removeAll { it.url == url }; saveSubs() } }

    sealed class Pasted {
        data class Plugin(val rec: Installed) : Pasted()
        data class Subscription(val sub: PluginSubscription) : Pasted()
        /** A TVBox config (its text, or its address so relative paths resolve): the TVBox store imports the whole of it. */
        data class TVBox(val source: String) : Pasted()
    }
    /** iOS PluginInstaller.interpret: an https manifest / .idjplugin / subscription / M3U URL, or a pasted bundle or M3U. Blocking. */
    fun interpret(text: String, origin: String? = null, name: String? = null): Pasted {
        val t = text.trim()
        if (M3UImport.isChannelList(t)) return Pasted.Plugin(installM3U(t, null, name, origin ?: "paste"))
        if (!t.startsWith("https://", ignoreCase = true) && !t.startsWith("http://", ignoreCase = true)) {
            if (isTVBox(t)) return Pasted.TVBox(t)
            val decoded = runCatching { app.iduanju.core.tvbox.TVBoxDecoder.decode(t.toByteArray()) }.getOrNull()
            if (decoded != null && isTVBox(decoded)) return Pasted.TVBox(decoded)
            return Pasted.Plugin(install(t, origin ?: "paste"))
        }
        val body = download(t)
        if (M3UImport.isChannelList(body)) return Pasted.Plugin(installM3U(body, t, name, origin ?: t))
        if (isTVBox(body)) return Pasted.TVBox(t)
        val decodedBody = runCatching { app.iduanju.core.tvbox.TVBoxDecoder.decode(body.toByteArray()) }.getOrNull()
        if (decodedBody != null && isTVBox(decodedBody)) return Pasted.TVBox(t)
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表 / M3U")
        return when {
            PluginSubscription.isSubscription(o) -> Pasted.Subscription(addSubscription(t))
            o.has("manifest") -> Pasted.Plugin(install(body, origin ?: t))
            o.has("schema") -> {
                val entry = o.optString("entry")
                if (!Regex("^[A-Za-z0-9_-]+\\.js$").matches(entry)) throw PluginException("E_INSTALL", "entry 地址无效")
                val js = download(java.net.URI(t).resolve(entry).toString())
                Pasted.Plugin(install(PluginSubscription.bundleFromManifest(body, js), origin ?: t))
            }
            else -> throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表")
        }
    }

    /** Comments, trailing commas and bare keys are normal in these configs. */
    private fun isTVBox(text: String): Boolean {
        val o = app.iduanju.core.tvbox.LenientJson.objectOrNull(text) ?: return false
        return o.has("sites") || o.has("spider") || o.has("lives") || o.has("storeHouse") ||
            o.optJSONArray("pingtai") != null || o.optJSONArray("zhubo") != null ||
            (o.optJSONArray("urls") != null && !o.has("plugins"))
    }

    /** A reviewed M3U channel list becomes a static video plugin, under the same rules as scripts/source-compat/m3u_to_idj.py. */
    private fun installM3U(text: String, url: String?, name: String?, origin: String): Installed {
        val channels = try { M3UImport.parse(text, url) } catch (e: M3UImport.Rejected) { throw PluginException("E_INSTALL", "M3U 导入失败：${e.message}") }
        val title = name?.trim()?.takeIf { it.isNotEmpty() } ?: url?.let(M3UImport::nameFromUrl) ?: "M3U 频道列表"
        return install(M3UImport.bundle(channels, title, M3UImport.importId(url ?: text), author = "M3U 导入"), origin)
    }

    /** iOS bundles adult comic plugins under 推荐插件 (never auto-installed). */
    fun bundled(): List<String> = runCatching { ctx.assets.list("plugins")?.filter { it.endsWith(".idjplugin") }?.sorted() ?: emptyList() }.getOrDefault(emptyList())
    fun bundledText(name: String): String = ctx.assets.open("plugins/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    /** (file, manifest) for 推荐插件; unparsable files and native built-in duplicates are skipped. */
    fun bundledManifests(): List<Pair<String, PluginManifest>> = bundled().mapNotNull { f ->
        runCatching { f to PluginBundle.parse(bundledText(f)).manifest }.getOrNull()
    }.filterNot { (_, m) -> m.id in NATIVE_BUNDLED_SKIP_IDS }

    companion object {
        private val NATIVE_BUNDLED_SKIP_IDS = setOf("com.iduanju.hongguo", "com.iduanju.huangguo")
        const val AUTO_REFRESH_SUBS_INTERVAL_MS = 6L * 60 * 60 * 1000
        const val KEY = "stv.plugins.index"
        const val SUBS = "stv.plugins.subscriptions"
        const val ALLOW_INSECURE = "stv.plugins.allowInsecureURLs"

        internal fun shouldAutoRefreshSubscriptions(
            enabled: Boolean,
            hasSubscriptions: Boolean,
            nowMs: Long,
            lastRefreshMs: Long,
            inFlight: Boolean,
        ): Boolean = enabled && hasSubscriptions && !inFlight &&
            (lastRefreshMs <= 0L || (nowMs >= lastRefreshMs && nowMs - lastRefreshMs >= AUTO_REFRESH_SUBS_INTERVAL_MS))

        internal fun mergeSubscriptionRefreshResults(
            current: List<PluginSubscription>,
            snapshot: List<PluginSubscription>,
            refreshed: List<PluginSubscription>,
        ): List<PluginSubscription> {
            val originalByUrl = snapshot.associateBy { it.url }
            val refreshedByUrl = refreshed.associateBy { it.url }
            return current.map { currentSubscription ->
                val original = originalByUrl[currentSubscription.url]
                val replacement = refreshedByUrl[currentSubscription.url]
                if (original === currentSubscription && replacement != null) replacement else currentSubscription
            }
        }

        /**
         * Validates bytes as an importable .idjplugin for [id] and returns them
         * unchanged. PluginBundle.parse applies manifest rules and the declared
         * integrity hash, so an exported file passes install() as-is.
         */
        internal fun validatedExportBytes(id: String, bytes: ByteArray): ByteArray {
            val bundle = PluginBundle.parse(bytes.toString(Charsets.UTF_8))
            if (bundle.manifest.id != id) {
                throw PluginException("E_INSTALL", "插件包与插件 ID 不匹配，未导出")
            }
            return bytes
        }

        /** Suggested SAF file name for an exported plugin: name + id + version, filesystem-safe. */
        fun exportFileName(name: String, id: String, version: String): String {
            fun clean(raw: String): String = raw
                .replace(Regex("[\\/:*?\"<>|\u0000-\u001F]"), "_")
                .trim().trim('.', ' ')
            val base = listOf(clean(name), clean(id), clean(version))
                .filter { it.isNotEmpty() }
                .joinToString("-")
                .ifEmpty { "plugin" }
            return "$base.idjplugin"
        }

        /**
         * Installed plugins belonging to [sub]: listed in the subscription's
         * current entries, or installed from it (origin "订阅：<url>"). Adult
         * plugins follow the same visibility rule as the installed list.
         * Locally imported plugins that no subscription lists are never
         * included here; they export via single/batch export instead.
         */
        internal fun installedForSubscription(
            sub: PluginSubscription,
            installed: List<Installed>,
            adultUnlocked: Boolean,
        ): List<Installed> {
            val entryIds = sub.plugins
                .filter { it.adult != true || adultUnlocked }
                .map { it.id }
                .toSet()
            val origin = "\u8ba2\u9605\uff1a" + sub.url
            return installed.filter {
                (!it.adult || adultUnlocked) && (it.id in entryIds || it.origin == origin)
            }
        }

        fun isPlayableVideoType(type: String): Boolean = type == "video" || type == "shortdrama" || type == "live"
        fun isVodType(type: String): Boolean = type == "video" || type == "shortdrama"
        private val KNOWN_OPTIONAL_EXPORTS = listOf(
            "danmaku", "filterPanel", "peopleRank", "person", "suggestions",
            "charts", "playlists", "searchPlaylists", "playlistDetail", "daily", "fm", "lyrics", "artist", "album", "accountPlaylists",
            "authQrStart", "authQrPoll",
            "accountProfile", "accountLogout", "accountHistory", "accountReportProgress",
            "accountFavorites", "accountSetFavorite",
            // type: "novel" (SPEC_ZH §6.6)
            "chapters", "content", "contentBatch", "reviews", "paragraphComments", "audioPlay",
            "accountBookshelf", "accountSetBookshelf", "accountReportNovelProgress",
        )
        private val http: okhttp3.OkHttpClient get() = app.iduanju.core.plugin.PluginInstallHttp.client

        /** Opt-in for self-hosted reverse proxies: http, custom ports and credentials. */
        @Volatile var allowInsecureURLs = false

        fun checkedDownloadURL(value:String):okhttp3.HttpUrl {
            val u=value.toHttpUrlOrNull()?:throw PluginException("E_INSTALL","插件地址无效")
            if(!allowInsecureURLs&&(u.scheme!="https"||u.username.isNotEmpty()||u.password.isNotEmpty()||u.port!=443))throw PluginException("E_INSTALL","插件/订阅地址只支持无凭证的 HTTPS 地址和443端口")
            return u
        }
        /** Validate every redirect BEFORE fetching it; no implicit HTTPS downgrade. */
        fun download(url:String):String = download(url, http)

        /** Testable request path; destination DNS answers do not gate outbound requests. */
        internal fun download(
            url: String,
            client: okhttp3.OkHttpClient,
            requestObserver: ((okhttp3.OkHttpClient, okhttp3.Request) -> Unit)? = null,
        ): String {
            var next=url
            for(hop in 0..5){
                val u=checkedDownloadURL(next)
                val requestClient = client.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val request = okhttp3.Request.Builder().url(u).build()
                requestObserver?.invoke(requestClient, request)
                requestClient.newCall(request).execute().use{r->
                    val location=r.header("Location")
                    if(r.code in listOf(301,302,303,307,308)&&location!=null){
                        if(hop==5)throw PluginException("E_INSTALL","插件跳转过多")
                        next=u.resolve(location)?.toString()?:throw PluginException("E_INSTALL","跳转地址无效")
                    }else{
                        if(!r.isSuccessful)throw PluginException("E_INSTALL","下载失败 HTTP ${r.code}")
                        val b=r.body?.byteStream()?.use{PluginHost.readCapped(it,(2 shl 20)+1)}?:ByteArray(0)
                        if(b.size>2 shl 20)throw PluginException("E_INSTALL","插件文件超过 2MB")
                        return String(b,Charsets.UTF_8)
                    }
                }
            }
            throw PluginException("E_INSTALL","插件跳转过多")
        }
    }
}
