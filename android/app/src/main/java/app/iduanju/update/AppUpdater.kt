package app.iduanju.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.iduanju.core.plugin.PluginInstallHttp
import app.iduanju.core.update.AppRelease
import app.iduanju.core.util.NetGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Checks GitHub Releases for a newer `*-android` build, downloads its APK and hands it to the system installer.
 * Auto checks (app start) are throttled and silent on failure; 我的 → 检查更新 reports every outcome.
 */
class AppUpdater(private val ctx: Context) {
    sealed interface Phase {
        data object Idle : Phase
        data class Downloading(val read: Long, val total: Long) : Phase
        data class Ready(val file: File) : Phase
        data class Failed(val message: String) : Phase
    }

    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    private val http get() = PluginInstallHttp.updateClient
    private val dir get() = File(ctx.cacheDir, "updates").apply { mkdirs() }
    private val isIndependentPackage get() = ctx.packageName == AppRelease.APPLICATION_ID

    /** Follow redirects manually so every GitHub/mirror hop is host-checked and DNS-pinned first. */
    private fun executeUpdateRequest(startUrl: String, requestFor: (HttpUrl) -> Request): Response {
        val initial = startUrl.toHttpUrlOrNull() ?: throw IOException("更新地址无效")
        val initialHost = initial.host.lowercase()
        val mirrorHost = AppRelease.mirrorHost(mirrorPrefix).lowercase()
        if (!AppRelease.isAllowedUpdateRedirectHost(initialHost, initialHost, mirrorHost)) {
            throw IOException("更新来源主机不在 GitHub/已配置镜像范围内")
        }
        var next = initial.toString()
        for (hop in 0..5) {
            val url = next.toHttpUrlOrNull() ?: throw IOException("更新跳转地址无效")
            if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) {
                throw IOException("第 ${hop + 1} 跳（${url.host}）不是无凭证的 HTTPS:443 地址")
            }
            if (!AppRelease.isAllowedUpdateRedirectHost(url.host, initialHost, mirrorHost)) {
                throw IOException("第 ${hop + 1} 跳（${url.host}）不在 GitHub/已配置镜像允许列表")
            }
            val resolution = NetGuard.inspectResolution(url.host)
            if (resolution.blocked) {
                throw IOException("第 ${hop + 1} 跳（${url.host}）${resolution.diagnostic}；为保护连接已拦截")
            }
            val pinnedClient = http.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .dns(NetGuard.pinnedDns(url.host, resolution))
                .build()
            val response = pinnedClient.newCall(requestFor(url)).execute()
            val location = response.header("Location")
            if (response.code in 300..399 && location != null) {
                response.close()
                if (hop == 5) throw IOException("更新链接跳转次数过多")
                next = url.resolve(location)?.toString() ?: throw IOException("更新跳转地址无效")
                continue
            }
            return response
        }
        throw IOException("更新链接跳转次数过多")
    }

    /** Release shown in the update dialog (null = no dialog). */
    var offer by mutableStateOf<AppRelease?>(null)
    var phase by mutableStateOf<Phase>(Phase.Idle)
    var checking by mutableStateOf(false)
        private set
    var autoCheckEnabled by mutableStateOf(sp.getBoolean(KEY_AUTO_CHECK, true))
        private set
    var mirrorPrefix by mutableStateOf(
        runCatching { AppRelease.normalizeMirrorPrefix(sp.getString(KEY_MIRROR, "").orEmpty()).orEmpty() }.getOrDefault(""),
    )
        private set

    fun updateAutoCheckEnabled(enabled: Boolean) {
        autoCheckEnabled = enabled
        sp.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    val mirrorLabel: String
        get() = mirrorPrefix.takeIf { it.isNotEmpty() }?.let { AppRelease.mirrorHost(it).ifEmpty { "已配置" } } ?: "直连 GitHub"

    /** Validates and persists the optional GitHub mirror prefix; returns error message on invalid input or null on success. */
    fun setMirrorPrefix(raw: String): String? = try {
        val norm = AppRelease.normalizeMirrorPrefix(raw).orEmpty()
        mirrorPrefix = norm
        sp.edit().putString(KEY_MIRROR, norm).apply()
        null
    } catch (e: IllegalArgumentException) {
        e.message ?: "更新加速镜像格式无效"
    }

    val currentVersion: List<Int> by lazy {
        val name = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
        AppRelease.parseVersion(name) ?: emptyList()
    }

    /** Launch check: respects [autoCheckEnabled], throttled to [AUTO_INTERVAL_MS], skips ignored tag, silent on failure. */
    suspend fun autoCheck() {
        if (!isIndependentPackage) return
        val now = System.currentTimeMillis()
        if (!AppRelease.shouldAutoCheck(autoCheckEnabled, sp.getLong(KEY_LAST, 0), now, AUTO_INTERVAL_MS)) return
        val r = runCatching { fetchNewer() }.getOrNull() ?: return
        sp.edit().putLong(KEY_LAST, now).apply()
        if (r.tag != sp.getString(KEY_IGNORED, null)) present(r)
    }

    /** 我的 → 检查更新: always queries, ignores 忽略此版本, returns a footer message when there is no dialog. */
    suspend fun manualCheck(): String? {
        if (!isIndependentPackage) return "当前安装包不匹配独立 Android 更新渠道"
        if (checking) return null
        checking = true
        return try {
            val r = fetchNewer()
            sp.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            if (r == null) "已是最新版本（${currentVersion.joinToString(".")}）" else { present(r); null }
        } catch (e: Exception) {
            val hint = if (mirrorPrefix.isEmpty()) "（国内网络可在「更新加速镜像」配置 GitHub 加速前缀）" else ""
            "检查更新失败：${e.message ?: e.javaClass.simpleName}$hint"
        } finally { checking = false }
    }

    fun ignore(r: AppRelease) { sp.edit().putString(KEY_IGNORED, r.tag).apply(); dismiss() }
    fun dismiss() { offer = null; if (phase !is Phase.Downloading) phase = Phase.Idle }

    fun selectRelease(r: AppRelease) {
        present(r)
    }

    private fun present(r: AppRelease) {
        if (!isIndependentPackage || !r.isIndependentAndroidRelease()) {
            offer = null
            phase = Phase.Failed("更新包来源不属于 gangxiaoji/iDuanJu 独立 Android 渠道")
            return
        }
        offer = r
        val f = apkFile(r)
        phase = if (f.isFile && runCatching { verifyApk(r, f) }.isSuccess) Phase.Ready(f) else {
            f.delete()
            Phase.Idle
        }
    }

    private suspend fun fetchReleasesJson(): String = withContext(Dispatchers.IO) {
        val mirror = mirrorPrefix
        val urls = buildList {
            if (mirror.isNotEmpty()) add(AppRelease.applyMirror(AppRelease.API, mirror))
            add(AppRelease.API)
        }.distinct()
        var lastError: Exception? = null
        for (url in urls) {
            try {
                return@withContext executeUpdateRequest(url) { target ->
                    Request.Builder().url(target)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "iDuanJu-Android")
                        .build()
                }.use { resp ->
                    if (resp.code == 403 || resp.code == 429) error("GitHub 请求过于频繁，请稍后再试")
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body!!.string()
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("无法连接更新服务器")
    }

    suspend fun fetchReleaseList(): List<AppRelease> =
        if (isIndependentPackage) AppRelease.allAndroid(fetchReleasesJson()) else emptyList()

    private suspend fun fetchNewer(): AppRelease? =
        if (!isIndependentPackage) null else AppRelease.newestAndroid(fetchReleasesJson())
            ?.takeIf { AppRelease.compare(it.version, currentVersion) > 0 }

    private fun apkFile(r: AppRelease) = File(dir, "iDuanJu-${r.versionName}-android.apk")

    @Suppress("DEPRECATION")
    private fun verifyApk(r: AppRelease, file: File) {
        require(isIndependentPackage && r.isIndependentAndroidRelease()) { "更新来源或安装包不匹配独立 Android 渠道" }
        require(file.isFile && (r.apkSize <= 0L || file.length() == r.apkSize)) { "安装包大小不匹配" }
        r.sha256?.let { expected ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual == expected) { "安装包 SHA-256 校验失败" }
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error("无法读取 APK 身份信息")
        val signerDigests = apkSignerDigests(info)
        require(AppRelease.acceptsApkIdentity(info.packageName, signerDigests)) {
            "APK 包名或签名与独立版不匹配"
        }
    }

    @Suppress("DEPRECATION")
    private fun apkSignerDigests(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }

    suspend fun download(r: AppRelease) {
        if (!isIndependentPackage || !r.isIndependentAndroidRelease()) {
            phase = Phase.Failed("已拒绝非 fork 独立 Android Release")
            return
        }
        if (phase is Phase.Downloading) return
        phase = Phase.Downloading(0, r.apkSize)
        phase = runCatching {
            withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { it.delete() } // old APKs
                val part = File(dir, "download.part")
                val mirror = mirrorPrefix
                // Third-party mirrors are ONLY used when GitHub provides a verifiable SHA-256 digest.
                val candidates = buildList {
                    if (mirror.isNotEmpty() && !r.sha256.isNullOrBlank()) {
                        add(AppRelease.applyMirror(r.apkUrl, mirror) to true)
                    }
                    add(r.apkUrl to false)
                }.distinctBy { it.first }
                var lastError: Exception? = null
                for ((targetUrl, viaMirror) in candidates) {
                    try {
                        part.delete()
                        val md = MessageDigest.getInstance("SHA-256")
                        executeUpdateRequest(targetUrl) { target ->
                            Request.Builder().url(target).header("User-Agent", "iDuanJu-Android").build()
                        }.use { resp ->
                            if (!resp.isSuccessful) error("HTTP ${resp.code}")
                            val body = resp.body!!
                            val total = body.contentLength().takeIf { it > 0 } ?: r.apkSize
                            var read = 0L
                            var lastPost = 0L
                            body.byteStream().use { inp ->
                                part.outputStream().use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        val n = inp.read(buf); if (n < 0) break
                                        out.write(buf, 0, n); md.update(buf, 0, n); read += n
                                        if (read - lastPost > 256 * 1024) { lastPost = read; withContext(Dispatchers.Main) { phase = Phase.Downloading(read, total) } }
                                    }
                                }
                            }
                        }
                        val hex = md.digest().joinToString("") { "%02x".format(it) }
                        if (viaMirror && r.sha256.isNullOrBlank()) {
                            part.delete()
                            error("缺少校验摘要，已拒绝镜像安装包")
                        }
                        if (r.sha256 != null && hex != r.sha256) {
                            part.delete()
                            error("校验失败（SHA-256 不一致）")
                        }
                        verifyApk(r, part)
                        val f = apkFile(r)
                        if (!part.renameTo(f)) error("无法保存已验证的 APK")
                        verifyApk(r, f)
                        return@withContext Phase.Ready(f)
                    } catch (e: Exception) {
                        part.delete()
                        lastError = e
                    }
                }
                throw lastError ?: IllegalStateException("下载失败")
            }
        }.getOrElse {
            val hint = if (mirrorPrefix.isEmpty()) "（可在「我的 → 更新加速镜像」配置加速前缀）" else ""
            Phase.Failed("下载失败：${it.message ?: it.javaClass.simpleName}$hint")
        }
    }

    /** True if the system installer was opened; false if we sent the user to 「安装未知应用」 first. */
    fun install(file: File): Boolean {
        val release = offer ?: return false
        val validation = runCatching {
            require(isIndependentPackage && file.canonicalFile == apkFile(release).canonicalFile) { "安装文件不属于当前 fork Release" }
            verifyApk(release, file)
        }
        if (validation.isFailure) {
            phase = Phase.Failed("安装包校验失败：${validation.exceptionOrNull()?.message ?: "身份不匹配"}")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    companion object {
        private const val KEY_LAST = "update.lastCheck"
        private const val KEY_IGNORED = "update.ignoredTag"
        private const val KEY_MIRROR = "update.mirrorPrefix"
        private const val KEY_AUTO_CHECK = "update.autoCheck"
        const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
