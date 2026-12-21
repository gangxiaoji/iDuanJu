package app.iduanju.rss

import android.content.Context
import app.iduanju.IdjApp
import app.iduanju.core.plugin.PluginException
import app.iduanju.core.rss.RssPlugin

/** Shared native RSS repository; plugin feeds reuse their installed per-plugin PluginInstance/PluginHost. */
object RssRuntime {
    @Volatile private var shared: RssRepository? = null

    fun repository(context: Context): RssRepository = shared ?: synchronized(this) {
        shared ?: create(context.applicationContext).also { shared = it }
    }

    private fun create(context: Context): RssRepository {
        val pluginStore = IdjApp.instance.plugins
        return RssRepository(
            store = RssStoreStorage(RssStore(context)),
            fetch = RssHttp::get,
            pluginLoader = { pluginId ->
                val installed = pluginStore.plugins.firstOrNull { it.id == pluginId && it.enabled }
                    ?: throw PluginException("E_PLUGIN_DISABLED", "RSS 插件未安装或已停用")
                val manifest = pluginStore.manifest(pluginId)
                    ?: throw PluginException("E_PLUGIN_DISABLED", "RSS 插件清单不可用")
                if (installed.type != "rss" || manifest.typeRaw != "rss") {
                    throw PluginException("E_PERMISSION", "此插件不是 RSS 类型")
                }
                RssPlugin(pluginStore.video(pluginId).inst)
            },
        )
    }
}
