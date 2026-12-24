package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * 桌面图标三选一映射守护：默认必须是青绿层叠，未知/缺失的已存值回落到默认款，
 * 三款别名与预览图互不重复（重复会让启动器切换失效或选错图标）。
 */
class AppLauncherIconTest {

    @Test
    fun defaultIsTealGreen() {
        assertEquals(AppLauncherIcon.TEAL, AppLauncherIcon.DEFAULT)
        assertEquals(AppLauncherIcon.TEAL, AppLauncherIcon.fromStored(null))
        assertEquals(AppLauncherIcon.TEAL, AppLauncherIcon.fromStored(""))
        assertEquals(AppLauncherIcon.TEAL, AppLauncherIcon.fromStored("unknown-value"))
        assertTrue(AppLauncherIcon.TEAL.manifestDefault)
        assertEquals(1, AppLauncherIcon.entries.count { it.manifestDefault })
    }

    @Test
    fun storedKeysRoundTrip() {
        assertEquals(AppLauncherIcon.TEAL, AppLauncherIcon.fromStored("teal"))
        assertEquals(AppLauncherIcon.VIOLET, AppLauncherIcon.fromStored("violet"))
        assertEquals(AppLauncherIcon.CORAL, AppLauncherIcon.fromStored("coral"))
    }

    @Test
    fun aliasesAndPreviewsAreDistinctAndNamedAsExpected() {
        assertEquals(
            listOf(
                "app.iduanju.MainActivityIconTeal",
                "app.iduanju.MainActivityIconViolet",
                "app.iduanju.MainActivityIconCoral",
            ),
            AppLauncherIcon.entries.map { it.aliasClassName },
        )
        assertEquals(3, AppLauncherIcon.entries.map { it.storedKey }.distinct().size)
        assertEquals(3, AppLauncherIcon.entries.map { it.previewRes }.distinct().size)
        assertEquals(3, AppLauncherIcon.entries.map { it.label }.distinct().size)
        AppLauncherIcon.entries.forEach { assertFalse(it.label.isBlank()) }
    }

    /**
     * 安全区守护（1.0.81 真机验收教训）：自适应前景必须是 108dp 画布且主体
     * 留有内边距。满幅原图前景时顶部中心 15% 高度处会是播放三角的主体色；
     * 缩小进安全区后该点应只是背景色。五档密度尺寸一并核对，防止生成漏档。
     */
    @Test
    fun foregroundsFitAdaptiveSafeArea() {
        val densities = listOf(
            "mdpi" to 1, "hdpi" to 1.5, "xhdpi" to 2, "xxhdpi" to 3, "xxxhdpi" to 4,
        )
        val suffixes = listOf(
            "teal" to "", "violet" to "_violet", "coral" to "_coral",
        )
        for ((variant, suffix) in suffixes) {
            val fg = readIconPng("mipmap-xxxhdpi/ic_launcher${suffix}_foreground.png")
            assertEquals("$variant foreground must be 432px at xxxhdpi", 432, fg.width)
            assertEquals("$variant foreground must be square", fg.width, fg.height)
            val topCentre = fg.getRGB(fg.width / 2, (fg.height * 0.15).toInt())
            assertFalse(
                "$variant top-centre at 15% height is subject colour; foreground likely full-bleed without safe-area padding",
                isSubjectColour(variant, topCentre),
            )
            for ((density, scale) in densities) {
                val legacy = readIconPng("mipmap-$density/ic_launcher$suffix.png")
                assertEquals(
                    "$variant legacy $density size",
                    (48 * scale).toInt(),
                    legacy.width,
                )
                val fgDensity = readIconPng("mipmap-$density/ic_launcher${suffix}_foreground.png")
                assertEquals(
                    "$variant foreground $density size",
                    (108 * scale).toInt(),
                    fgDensity.width,
                )
            }
        }
    }

    private fun isSubjectColour(variant: String, argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return when (variant) {
            "teal" -> r > 180 && g < 150 && b < 120 // 橙色播放三角
            "violet" -> g > 150 && r < 170 // 绿色播放三角
            "coral" -> r < 90 && b > r + 15 // 深蓝播放三角
            else -> false
        }
    }

    private fun readIconPng(relative: String): java.awt.image.BufferedImage {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        repeat(7) {
            val base = dir ?: return@repeat
            listOf(
                File(base, "src/main/res/$relative"),
                File(base, "android/app/src/main/res/$relative"),
                File(base, "app/src/main/res/$relative"),
            ).forEach { candidate ->
                if (candidate.isFile) {
                    val image = ImageIO.read(candidate)
                    if (image != null) return image
                }
            }
            dir = base.parentFile
        }
        throw AssertionError("launcher icon resource not found: $relative (user.dir=${System.getProperty("user.dir")})")
    }
}
