package app.iduanju.ui.rss

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import app.iduanju.core.rss.RssOpml
import app.iduanju.core.rss.RssSubscriptionDraft
import app.iduanju.rss.RssRuntime
import app.iduanju.ui.profile.Group
import app.iduanju.ui.profile.LinkRow
import app.iduanju.ui.profile.ProfileIcons
import app.iduanju.ui.profile.SettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun RssSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { RssRuntime.repository(context) }
    val scope = rememberCoroutineScope()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/xml")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val drafts = repository.feeds.map { RssSubscriptionDraft(it.name, it.url, it.groups) }
            val xml = RssOpml.export(drafts)
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(xml.toByteArray()) } }
        }
    }
    SettingsPage("RSS 设置", onBack) {
        Group("数据") {
            LinkRow("导出 OPML", ProfileIcons.backup, sub = "保留订阅名称和嵌套分组") {
                exporter.launch("i短剧-RSS.opml")
            }
        }
    }
}
