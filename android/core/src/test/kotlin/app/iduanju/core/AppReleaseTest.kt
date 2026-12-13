package app.iduanju.core

import app.iduanju.core.update.AppRelease
import org.junit.Assert.*
import org.junit.Test

class AppReleaseTest {
    private fun rel(
        tag: String,
        apk: Boolean = true,
        draft: Boolean = false,
        repo: String = AppRelease.REPO,
        assetName: String? = null,
        releaseName: String = "iDuanJu 独立版 $tag",
    ): String {
        val version = AppRelease.parseVersion(tag)?.joinToString(".") ?: "invalid"
        val name = assetName ?: "iDuanJu-$version-android.apk"
        return """{"tag_name":"$tag","name":"$releaseName","draft":$draft,"prerelease":true,
            "body":"### 修复\n- **a**\n\n### 校验\n```\nSHA256 x\n```","html_url":"https://github.com/$repo/releases/tag/$tag",
            "assets":[${if (apk) """{"name":"$name","size":123,"digest":"sha256:ABCD","browser_download_url":"https://github.com/$repo/releases/download/$tag/$name"}""" else """{"name":"x.ipa"}"""}]}"""
    }

    @Test fun parseAndCompare() {
        assertEquals("https://api.github.com/repos/gangxiaoji/iDuanJu/releases?per_page=30", AppRelease.API)
        assertEquals(listOf(1, 5, 4), AppRelease.parseVersion("v1.5.4-android"))
        assertEquals(listOf(1, 5, 3), AppRelease.parseVersion("1.5.3-android"))
        assertNull(AppRelease.parseVersion("android-1"))
        assertTrue(AppRelease.compare(listOf(1, 5, 10), listOf(1, 5, 9)) > 0)
        assertEquals(0, AppRelease.compare(listOf(1, 5), listOf(1, 5, 0)))
        assertTrue(AppRelease.compare(listOf(1, 6), listOf(1, 5, 9)) > 0)
    }

    @Test fun picksNewestExactIndependentAndroidReleaseOnly() {
        val json = "[" + listOf(
            rel("v1.5b3-45d3971", apk = false),
            rel("v1.5.99-android", releaseName = "iDuanJu Android 1.5.99"),
            rel("v1.5.3-android"),
            rel("v1.5.10-android", apk = false),
            rel("v1.6.0-android", draft = true),
            rel("v1.5.4-android"),
            rel("v1.5.2-android"),
        ).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.5.4-android", r.tag)
        assertEquals("1.5.4", r.versionName)
        assertEquals("https://github.com/gangxiaoji/iDuanJu/releases/download/v1.5.4-android/iDuanJu-1.5.4-android.apk", r.apkUrl)
        assertEquals("abcd", r.sha256)
        assertTrue(r.isIndependentAndroidRelease())
        assertEquals("修复\n- a", AppRelease.plainNotes(r.notes))
    }

    @Test fun upstreamReleaseTagsOwnersAndNonIndependentAssetsAreNeverSelected() {
        val json = "[" + listOf(
            rel("v1.0.24-release", repo = "my-name-is-alan/iDuanJu"),
            rel("v1.0.24-release-android", repo = "my-name-is-alan/iDuanJu"),
            rel("v1.0.25-android", repo = "my-name-is-alan/iDuanJu"),
            rel("v1.0.28-android", releaseName = "iDuanJu Android 1.0.28"),
            rel("v1.0.26-android", assetName = "iDuanJu-1.0.26-android.apk"),
            rel("v1.0.27-android", assetName = "iDuanJu-1.0.27-release-android.apk"),
            rel("v1.0.23-android"),
        ).joinToString(",") + "]"
        val all = AppRelease.allAndroid(json)
        assertEquals(listOf("v1.0.26-android", "v1.0.23-android"), all.map { it.tag })
        assertEquals("https://github.com/gangxiaoji/iDuanJu/releases/download/v1.0.26-android/iDuanJu-1.0.26-android.apk", all.first().apkUrl)
        assertEquals("gangxiaoji/iDuanJu", AppRelease.REPO)
    }

    @Test fun originalPackageAndWrongOrExtraSignersAreRejected() {
        val signer = AppRelease.SIGNER_SHA256
        assertTrue(AppRelease.acceptsApkIdentity("app.iduanju.legadoport", listOf(signer)))
        assertFalse(AppRelease.acceptsApkIdentity("app.iduanju", listOf(signer)))
        assertFalse(AppRelease.acceptsApkIdentity("app.iduanju.legadoport", listOf("00".repeat(32))))
        assertFalse(AppRelease.acceptsApkIdentity("app.iduanju.legadoport", listOf(signer, "11".repeat(32))))
    }

    @Test fun forkReleaseIdentityAndGithubMirrorSourceRemainScoped() {
        val release = AppRelease.newestAndroid("[${rel("v1.5.4-android")}]")!!
        assertTrue(release.isIndependentAndroidRelease())
        assertEquals("https://gh-proxy.com/https://github.com/gangxiaoji/iDuanJu/releases/download/v1.5.4-android/iDuanJu-1.5.4-android.apk",
            AppRelease.applyMirror(release.apkUrl, "https://gh-proxy.com/"))
        assertEquals("https://other.example/file.apk",
            AppRelease.applyMirror("https://other.example/file.apk", "https://gh-proxy.com/"))
    }

    @Test fun noneWhenEmpty() { assertNull(AppRelease.newestAndroid("[]")) }

    @Test fun autoCheckRespectsToggleAndInterval() {
        val interval = 6 * 60 * 60 * 1000L
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = false, lastCheckMs = 0L, nowMs = interval * 2, intervalMs = interval))
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval - 1, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 0L, nowMs = interval, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval, intervalMs = interval))
    }
}
