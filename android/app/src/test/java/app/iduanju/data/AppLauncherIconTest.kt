package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
