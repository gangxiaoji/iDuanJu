package app.iduanju.tool

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.plugin.PluginException
import app.iduanju.core.tool.RecipeException
import app.iduanju.core.tool.RecipeResult
import app.iduanju.plugin.PluginStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Minimal native surface for the safe, declarative subset of installed idj1 tool plugins. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeToolScreen(onBack: () -> Unit) {
    val app = IdjApp.instance
    val store = app.plugins
    val toolStore = remember(app) { ToolStore(app) }
    val adapter = remember(store) { ToolRecipeRuntimeAdapter(app, store) }
    val scope = rememberCoroutineScope()
    val adultUnlocked = app.cms.adultUnlocked
    // Reading the snapshot list here keeps this screen current when plugins are enabled/disabled.
    val availablePlugins = store.plugins.filter { it.enabled && it.type == "tool" && (adultUnlocked || !it.adult) }
        .take(MAX_VISIBLE_PLUGINS)

    var pluginId by remember { mutableStateOf("") }
    var pluginMenuExpanded by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf<RecipeToolCatalog?>(null) }
    var loadingCatalog by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var selectedToolKey by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var executionError by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<RecipeResult?>(null) }
    val inputValues = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(availablePlugins.map { it.id }) {
        if (availablePlugins.none { it.id == pluginId }) pluginId = availablePlugins.firstOrNull()?.id.orEmpty()
    }

    LaunchedEffect(pluginId, refreshToken) {
        val plugin = availablePlugins.firstOrNull { it.id == pluginId }
        catalog = null
        selectedToolKey = null
        result = null
        executionError = null
        catalogError = null
        if (plugin == null) {
            loadingCatalog = false
        } else {
            loadingCatalog = true
            val loaded = withContext(Dispatchers.IO) { runCatching { adapter.loadCatalog(plugin) } }
            loaded.onSuccess { catalog = it }.onFailure { catalogError = describeError(it) }
            loadingCatalog = false
        }
    }

    val selectedTool = catalog?.tools?.firstOrNull { it.key == selectedToolKey }
    LaunchedEffect(selectedTool?.key) {
        inputValues.clear()
        selectedTool?.fields.orEmpty().forEach { field ->
            inputValues[field.key] = field.defaultValue.ifBlank {
                if (field.type == RecipeToolField.Type.SELECT) field.options.firstOrNull()?.value.orEmpty() else ""
            }
        }
        result = null
        executionError = null
    }

    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("工具") },
                navigationIcon = {
                    TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("返回")
                    }
                },
                actions = {
                    if (pluginId.isNotEmpty()) {
                        TextButton(onClick = { refreshToken++ }, enabled = !loadingCatalog && !running) { Text("刷新") }
                    }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (availablePlugins.isEmpty()) {
                Text("没有已启用的工具插件。可先在插件管理中安装并启用 type=tool 插件。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("工具插件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Box {
                    OutlinedTextField(
                        value = availablePlugins.firstOrNull { it.id == pluginId }?.let { "${it.name} · ${it.id}" }.orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        enabled = !running,
                        label = { Text("选择插件") },
                        modifier = Modifier.fillMaxWidth().clickable { pluginMenuExpanded = true },
                        trailingIcon = { Text("⌄", fontSize = 18.sp) },
                        shape = RoundedCornerShape(14.dp),
                    )
                    DropdownMenu(expanded = pluginMenuExpanded, onDismissRequest = { pluginMenuExpanded = false }) {
                        availablePlugins.forEach { plugin ->
                            DropdownMenuItem(
                                text = { Text(plugin.name, maxLines = 1) },
                                onClick = { pluginId = plugin.id; pluginMenuExpanded = false },
                            )
                        }
                    }
                }

                if (availablePlugins.size == MAX_VISIBLE_PLUGINS) {
                    Text("仅显示前 $MAX_VISIBLE_PLUGINS 个工具插件。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (loadingCatalog) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在读取工具目录…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                catalogError?.let { InlineMessage(it, isError = true) }
                catalog?.let { loaded ->
                    loaded.warning?.let { InlineMessage(it, isError = false) }
                    if (loaded.tools.isEmpty()) {
                        Text("此插件没有可用的 Recipe 工具。仅显示 mode=recipe 且 request 有效的工具。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("可用工具", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val recentRanks = toolStore.recent.withIndex().associate { it.value to it.index }
                        val orderedTools = loaded.tools.sortedWith(
                            compareBy<RecipeToolDefinition> { if (toolStore.isFavorite(loaded.plugin.id, it.key)) 0 else 1 }
                                .thenBy { recentRanks["${loaded.plugin.id}:${it.key}"] ?: Int.MAX_VALUE }
                                .thenBy { loaded.tools.indexOf(it) },
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            orderedTools.forEach { tool ->
                                val favorite = toolStore.isFavorite(loaded.plugin.id, tool.key)
                                ToolChoiceCard(
                                    tool = tool,
                                    selected = tool.key == selectedToolKey,
                                    favorite = favorite,
                                    onClick = { selectedToolKey = tool.key },
                                    onToggleFavorite = { toolStore.setFavorite(loaded.plugin.id, tool.key, !favorite) },
                                )
                            }
                        }
                    }
                }

                selectedTool?.let { tool ->
                    Spacer(Modifier.height(2.dp))
                    Text(tool.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (tool.description.isNotBlank()) {
                        Text(tool.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (tool.fields.isNotEmpty()) {
                        Text("输入", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        tool.fields.forEach { field ->
                            val value = inputValues[field.key].orEmpty()
                            when (field.type) {
                                RecipeToolField.Type.TEXT, RecipeToolField.Type.TEXTAREA -> OutlinedTextField(
                                    value = value,
                                    onValueChange = { inputValues[field.key] = it.take(if (field.type == RecipeToolField.Type.TEXTAREA) ToolRecipeRuntimeAdapter.MAX_INPUT_VALUE_CHARS else 4_000) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(field.label + if (field.required) " *" else "") },
                                    placeholder = { Text(if (field.required) "必填" else "可选") },
                                    minLines = if (field.type == RecipeToolField.Type.TEXTAREA) 3 else 1,
                                    maxLines = if (field.type == RecipeToolField.Type.TEXTAREA) 6 else 1,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                RecipeToolField.Type.NUMBER -> OutlinedTextField(
                                    value = value,
                                    onValueChange = { inputValues[field.key] = it.take(80) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(field.label + if (field.required) " *" else "") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                RecipeToolField.Type.SELECT -> SelectInput(
                                    field = field,
                                    value = value,
                                    enabled = !running,
                                    onSelect = { inputValues[field.key] = it },
                                )
                            }
                        }
                    }
                    Button(
                        onClick = {
                            val values = validateValues(tool, inputValues.toMap())
                            if (values is InputCheck.Invalid) {
                                executionError = values.message
                                result = null
                            } else {
                                executionError = null
                                result = null
                                running = true
                                val payload = (values as InputCheck.Valid).values
                                val selectedPlugin = pluginId
                                scope.launch {
                                    val executed = withContext(Dispatchers.IO) {
                                        runCatching { adapter.execute(selectedPlugin, tool, payload) }
                                    }
                                    executed.onSuccess {
                                        toolStore.recordOpen(selectedPlugin, tool.key)
                                        result = it
                                    }.onFailure { executionError = describeError(it) }
                                    running = false
                                }
                            }
                        },
                        enabled = !running && !loadingCatalog,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (running) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (running) "执行中…" else "执行工具")
                    }
                }

                executionError?.let { InlineMessage(it, isError = true) }
                result?.let { RecipeResultCard(it, selectedTool?.outputTitle ?: "结果") }
            }
        }
    }
}

@Composable
private fun ToolChoiceCard(
    tool: RecipeToolDefinition,
    selected: Boolean,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(tool.name, fontWeight = FontWeight.SemiBold)
                if (tool.description.isNotBlank()) {
                    Text(tool.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
            }
            TextButton(onClick = onToggleFavorite, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Text(if (favorite) "已收藏" else "收藏")
            }
        }
    }
}

@Composable
private fun SelectInput(
    field: RecipeToolField,
    value: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var expanded by remember(field.key) { mutableStateOf(false) }
    val selectedLabel = field.options.firstOrNull { it.value == value }?.label.orEmpty()
    Box {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(field.label + if (field.required) " *" else "") },
            trailingIcon = { Text("⌄", fontSize = 18.sp) },
            modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { expanded = true },
            shape = RoundedCornerShape(14.dp),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            field.options.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = { onSelect(option.value); expanded = false })
            }
        }
    }
}

@Composable
private fun InlineMessage(message: String, isError: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Text(
            message,
            modifier = Modifier.padding(12.dp),
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun RecipeResultCard(result: RecipeResult, title: String) {
    val display = when (val value = result.value) {
        is JSONObject -> runCatching { value.toString(2) }.getOrDefault(value.toString())
        is JSONArray -> runCatching { value.toString(2) }.getOrDefault(value.toString())
        null -> ""
        else -> value.toString()
    }.take(MAX_RESULT_CHARS)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${title.take(120)} · HTTP ${result.status}", fontWeight = FontWeight.SemiBold)
            Text(display, style = MaterialTheme.typography.bodyMedium)
            Text(result.url.take(500), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("结果仅保存在当前页面状态。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private sealed interface InputCheck {
    data class Valid(val values: Map<String, Any?>) : InputCheck
    data class Invalid(val message: String) : InputCheck
}

private fun validateValues(tool: RecipeToolDefinition, raw: Map<String, String>): InputCheck {
    val output = LinkedHashMap<String, Any?>()
    for (field in tool.fields) {
        val value = raw[field.key].orEmpty().trimEnd()
        if (field.required && value.isBlank()) return InputCheck.Invalid("「${field.label}」为必填项。")
        if (value.length > ToolRecipeRuntimeAdapter.MAX_INPUT_VALUE_CHARS) return InputCheck.Invalid("「${field.label}」输入过长。")
        if (value.isBlank() && !field.required) continue
        when (field.type) {
            RecipeToolField.Type.NUMBER -> {
                val number = value.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: return InputCheck.Invalid("「${field.label}」请输入有效数字。")
                output[field.key] = if (number % 1.0 == 0.0 && number >= Long.MIN_VALUE.toDouble() && number <= Long.MAX_VALUE.toDouble()) number.toLong() else number
            }
            RecipeToolField.Type.SELECT -> {
                if (field.options.none { it.value == value }) return InputCheck.Invalid("「${field.label}」选项无效。")
                output[field.key] = value
            }
            else -> output[field.key] = value
        }
    }
    return InputCheck.Valid(output)
}

private fun describeError(error: Throwable): String = when (error) {
    is RecipeException -> "${error.code}: ${error.message.orEmpty()}"
    is PluginException -> "${error.code}: ${error.friendly}"
    else -> error.message?.take(1_000)?.ifBlank { null } ?: "工具执行失败。"
}

private const val MAX_VISIBLE_PLUGINS = 40
private const val MAX_RESULT_CHARS = 12_000
