package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.InflaterInputStream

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
        val densities: List<Pair<String, Double>> = listOf(
            "mdpi" to 1.0, "hdpi" to 1.5, "xhdpi" to 2.0, "xxhdpi" to 3.0, "xxxhdpi" to 4.0,
        )
        val suffixes = listOf(
            "teal" to "", "violet" to "_violet", "coral" to "_coral",
        )
        for ((variant, suffix) in suffixes) {
            val fg = readIconPng("mipmap-xxxhdpi/ic_launcher${suffix}_foreground.png")
            assertEquals("$variant foreground must be 432px at xxxhdpi", 432, fg.width)
            assertEquals("$variant foreground must be square", fg.width, fg.height)
            val topCentre = fg.pixelArgb(fg.width / 2, (fg.height * 0.15).toInt())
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

    /**
     * 极简 PNG 解码：只处理本仓启动图标的格式（8 位、非隔行、RGB/RGBA）。
     * Android 单元测试编译类路径里没有 java.desktop/ImageIO，故只用
     * java.util.zip 解 IDAT 并自行还原行过滤，够取尺寸与中心像素。
     */
    private class IconPng(val width: Int, val height: Int, private val rows: List<ByteArray>, private val bpp: Int) {
        fun pixelArgb(x: Int, y: Int): Int {
            val row = rows[y]
            val off = x * bpp // rows 已去掉每行首字节过滤类型
            val r = row[off].toInt() and 0xFF
            val g = row[off + 1].toInt() and 0xFF
            val b = row[off + 2].toInt() and 0xFF
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun readIconPng(relative: String): IconPng {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        repeat(7) {
            val base = dir ?: return@repeat
            listOf(
                File(base, "src/main/res/$relative"),
                File(base, "android/app/src/main/res/$relative"),
                File(base, "app/src/main/res/$relative"),
            ).forEach { candidate ->
                if (candidate.isFile) return decodePng(candidate.readBytes())
            }
            dir = base.parentFile
        }
        throw AssertionError("launcher icon resource not found: $relative (user.dir=${System.getProperty("user.dir")})")
    }

    private fun decodePng(bytes: ByteArray): IconPng {
        fun u32(off: Int) =
            ((bytes[off].toInt() and 0xFF) shl 24) or ((bytes[off + 1].toInt() and 0xFF) shl 16) or
                ((bytes[off + 2].toInt() and 0xFF) shl 8) or (bytes[off + 3].toInt() and 0xFF)
        var width = 0
        var height = 0
        var bitDepth = 0
        var colorType = -1
        val idat = mutableListOf<Byte>()
        var off = 8
        while (off + 12 <= bytes.size) {
            val len = u32(off)
            val type = String(bytes, off + 4, 4, Charsets.US_ASCII)
            val dataOff = off + 8
            when (type) {
                "IHDR" -> {
                    width = u32(dataOff)
                    height = u32(dataOff + 4)
                    bitDepth = bytes[dataOff + 8].toInt() and 0xFF
                    colorType = bytes[dataOff + 9].toInt() and 0xFF
                }
                "IDAT" -> for (i in 0 until len) idat.add(bytes[dataOff + i])
                "IEND" -> break
            }
            off = dataOff + len + 4
        }
        check(bitDepth == 8 && (colorType == 2 || colorType == 6)) {
            "unsupported icon png format bitDepth=$bitDepth colorType=$colorType"
        }
        val bpp = if (colorType == 6) 4 else 3
        val raw = InflaterInputStream(ByteArrayInputStream(idat.toByteArray())).readBytes()
        val stride = width * bpp
        val rows = ArrayList<ByteArray>(height)
        var prevRow = ByteArray(stride)
        var pos = 0
        repeat(height) {
            val filter = raw[pos++].toInt() and 0xFF
            val row = ByteArray(stride)
            for (i in 0 until stride) {
                val filt = raw[pos++].toInt() and 0xFF
                val a = if (i >= bpp) row[i - bpp].toInt() and 0xFF else 0
                val b = prevRow[i].toInt() and 0xFF
                val c = if (i >= bpp) prevRow[i - bpp].toInt() and 0xFF else 0
                val pred = when (filter) {
                    0 -> 0
                    1 -> a
                    2 -> b
                    3 -> (a + b) / 2
                    4 -> {
                        val p = a + b - c
                        val pa = kotlin.math.abs(p - a)
                        val pb = kotlin.math.abs(p - b)
                        val pc = kotlin.math.abs(p - c)
                        if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                    }
                    else -> throw AssertionError("unsupported png filter $filter")
                }
                row[i] = (filt + pred).toByte()
            }
            rows.add(row)
            prevRow = row
        }
        return IconPng(width, height, rows, bpp)
    }
}
