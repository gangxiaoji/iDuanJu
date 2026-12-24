package app.iduanju.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.ui.components.GlassTextButton
import app.iduanju.ui.components.GlassToast
import app.iduanju.ui.components.dsCard
import app.iduanju.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class CrashLogPluginSummary(
    val id: String,
    val type: String,
    val enabled: Boolean,
) {
    val text: String
        get() = "$id · ${type.ifBlank { "未标注类型" }} · ${if (enabled) "启用" else "停用"}"
}

internal data class CrashLogUiState(
    val crashText: String?,
    val renderText: String?,
    val plugins: List<CrashLogPluginSummary>,
    val readError: String?,
)

internal fun readCrashLogUiState(
    filesDir: File,
    plugins: List<CrashLogPluginSummary>,
): CrashLogUiState {
    var readError: String? = null

    fun readText(name: String): String? {
        val file = File(filesDir, name)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrElse { error ->
            readError = error.message ?: error.javaClass.simpleName
            null
        }
    }

    return CrashLogUiState(
        crashText = readText("last_crash.txt"),
        renderText = readText("last_render_fallback.txt"),
        plugins = plugins,
        readError = readError,
    )
}

/** Diagnostic-only viewer for files already persisted by StartupCrashLog / GlassRenderSafety. */
@Suppress("DEPRECATION")
@Composable
fun CrashLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var state by remember { mutableStateOf<CrashLogUiState?>(null) }

    LaunchedEffect(Unit) {
        val installed = runCatching { IdjApp.instance.plugins.plugins.toList() }.getOrDefault(emptyList())
        state = withContext(Dispatchers.IO) {
            readCrashLogUiState(
                filesDir = context.applicationContext.filesDir,
                plugins = installed.map { CrashLogPluginSummary(it.id, it.type, it.enabled) },
            )
        }
    }

    SettingsListPage("崩溃日志（诊断）", onBack, spacing = 14.dp) {
        val loaded = state
        if (loaded == null) {
            item("crash-log-loading") {
                DiagnosticLogCard(
                    title = "正在读取",
                    subtitle = "读取本机保存的崩溃日志",
                    body = "正在读取本机崩溃日志…",
                    emptyText = "",
                    copyLabel = null,
                    onCopy = {},
                )
            }
            return@SettingsListPage
        }

        loaded.readError?.let { error ->
            item("crash-log-read-error") {
                DiagnosticLogCard(
                    title = "读取失败",
                    subtitle = "日志文件读取异常",
                    body = error,
                    emptyText = "",
                    copyLabel = null,
                    onCopy = {},
                )
            }
        }

        item("crash-log-crash") {
            val body = loaded.crashText
            DiagnosticLogCard(
                title = "last_crash.txt",
                subtitle = "最近一次未捕获异常的完整记录；首行 app= 是崩溃发生时的版本号，可长按文字复制全文。",
                body = body,
                emptyText = "没有找到 last_crash.txt。若本次是原生崩溃，可能不会生成这份记录；请保留本页截图并回复。",
                copyLabel = if (body.isNullOrEmpty()) null else "复制崩溃日志",
                onCopy = {
                    if (!body.isNullOrEmpty()) {
                        clipboard.setText(AnnotatedString(body))
                        GlassToast.show("已复制崩溃日志", long = true)
                    }
                },
            )
        }

        item("crash-log-render") {
            val body = loaded.renderText
            DiagnosticLogCard(
                title = "last_render_fallback.txt",
                subtitle = "渲染安全回退诊断记录。",
                body = body,
                emptyText = "没有找到 last_render_fallback.txt。",
                copyLabel = if (body.isNullOrEmpty()) null else "复制渲染诊断",
                onCopy = {
                    if (!body.isNullOrEmpty()) {
                        clipboard.setText(AnnotatedString(body))
                        GlassToast.show("已复制渲染诊断", long = true)
                    }
                },
            )
        }

        item("crash-log-plugins-header") {
            val c = IdjThemeColors
            Column(
                Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("插件索引摘要", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "仅显示 id / 类型 / 启用状态，共 ${loaded.plugins.size} 个。",
                    color = c.secondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }

        if (loaded.plugins.isEmpty()) {
            item("crash-log-plugins-empty") {
                val c = IdjThemeColors
                Text(
                    "没有已安装插件索引。",
                    color = c.secondary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        } else {
            items(loaded.plugins, key = { "plugin-${it.id}-${it.type}-${it.enabled}" }) { plugin ->
                val c = IdjThemeColors
                Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        plugin.text,
                        color = c.text,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLogCard(
    title: String,
    subtitle: String,
    body: String?,
    emptyText: String,
    copyLabel: String?,
    onCopy: () -> Unit,
) {
    val c = IdjThemeColors
    Column(
        Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        body?.lineSequence()?.firstOrNull { it.startsWith("app=") }?.let { versionLine ->
            Text(
                versionLine,
                color = c.accent,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            )
        }
        if (body.isNullOrEmpty()) {
            if (emptyText.isNotEmpty()) {
                Text(emptyText, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
        } else {
            SelectionContainer {
                Text(
                    body,
                    color = c.text,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        copyLabel?.let { label ->
            GlassTextButton(label, fontSize = 14.sp, onClick = onCopy)
        }
    }
}
