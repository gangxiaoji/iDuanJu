package app.iduanju.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * preferredLine 的键匹配：写入与读取统一走 normalizePortableSid。
 * 历史记录里的 sid 存的是归一化形式，从历史重进详情页时必须能读到当初按原始 sid
 * 记住的线路（手动选的或自动切到的）；插件 sid 本身不归一化、原样往返。
 */
@RunWith(RobolectricTestRunner::class)
class PreferredLineKeyTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("library", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun store(): LibraryStore = LibraryStore(ctx)

    @Test
    fun pluginSidRoundTrips() {
        val sid = "plugin:com.gangxiaoji.icetv:778899"
        val lib = store()
        lib.setPreferredLine(sid, "l2")
        assertEquals("l2", lib.preferredLine(sid))
    }

    @Test
    fun legacyHgSidWrittenIsReadByNormalizedHistorySid() {
        val lib = store()
        lib.setPreferredLine("hg:abc/def", "l1")
        assertEquals("l1", lib.preferredLine("huangguo:abc~def"))
    }

    @Test
    fun normalizedSidWrittenIsReadByLegacyHgSid() {
        val lib = store()
        lib.setPreferredLine("huangguo:abc~def", "l3")
        assertEquals("l3", lib.preferredLine("hg:abc/def"))
    }

    @Test
    fun clearingPreferredLineRemovesItForEverySidForm() {
        val lib = store()
        lib.setPreferredLine("hg:abc/def", "l1")
        lib.setPreferredLine("huangguo:abc~def", null)
        assertNull(lib.preferredLine("hg:abc/def"))
        assertNull(lib.preferredLine("huangguo:abc~def"))
    }
}
