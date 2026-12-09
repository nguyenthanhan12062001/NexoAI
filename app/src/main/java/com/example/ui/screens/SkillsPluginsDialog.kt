package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.PluginEntity
import com.example.data.db.SkillEntity
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import kotlinx.coroutines.launch

@Composable
fun SkillsPluginsDialog(
    skills: List<SkillEntity>,
    plugins: List<PluginEntity>,
    onDismiss: () -> Unit,
    onToggleSkill: (String, Boolean) -> Unit,
    onSaveSkill: (
        id: String?,
        name: String,
        description: String,
        promptInstructions: String,
        triggerHint: String,
    ) -> Unit,
    onDeleteSkill: (String) -> Unit,
    onTogglePlugin: (String, Boolean) -> Unit,
    onSavePlugin: (
        id: String?,
        name: String,
        description: String,
        baseUrl: String,
        method: String,
        headersJson: String,
        defaultParamsJson: String,
    ) -> Unit,
    onDeletePlugin: (String) -> Unit,
    onImportFileUri: (Uri) -> Unit,
    onTestPlugin: (suspend (baseUrl: String, method: String, headersJson: String, defaultParamsJson: String) -> Pair<Boolean, String>)? = null,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Skills, 1 = Plugins
    var editingSkill by remember { mutableStateOf<SkillEntity?>(null) }
    var showCreateSkill by remember { mutableStateOf(false) }
    var editingPlugin by remember { mutableStateOf<PluginEntity?>(null) }
    var showCreatePlugin by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportFileUri(uri)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler { onDismiss() }

        Surface(
            color = colors.bg,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("skills_plugins_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.backLabel,
                            tint = colors.textPrimary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.skillsPluginsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Segmented Tab Switcher
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    listOf(
                        0 to "${strings.skillsTabLabel} (${skills.count { it.isEnabled }})",
                        1 to "${strings.pluginsTabLabel} (${plugins.count { it.isEnabled }})",
                    ).forEach { (idx, label) ->
                        val active = selectedTab == idx
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .then(
                                    if (active) Modifier.background(colors.accentBrush)
                                    else Modifier
                                        .background(colors.surfaceElevated)
                                        .border(1.dp, colors.border, CircleShape),
                                )
                                .clickable { selectedTab = idx }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag(if (idx == 0) "tab_skills" else "tab_plugins"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) Color.White else colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Action Row: + Add & Import file
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                ) {
                    Button(
                        onClick = {
                            if (selectedTab == 0) showCreateSkill = true else showCreatePlugin = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("skills_plugins_add_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedTab == 0) strings.addSkillLabel else strings.addPluginLabel)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("skills_plugins_import_button"),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.importSkillFileLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // List Body
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    if (selectedTab == 0) {
                        items(skills, key = { it.id }) { skill ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.surface)
                                    .border(
                                        1.dp,
                                        if (skill.isEnabled) colors.accentPrimary.copy(alpha = 0.45f) else colors.border,
                                        RoundedCornerShape(16.dp),
                                    )
                                    .clickable { editingSkill = skill }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("skill_item_${skill.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = null,
                                    tint = if (skill.isEnabled) colors.accentSecondary else colors.textSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = skill.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (skill.isBuiltIn) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = strings.builtinBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.accentSecondary,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(colors.accentPrimary.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (skill.description.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = skill.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (!skill.isBuiltIn) {
                                    IconButton(
                                        onClick = { onDeleteSkill(skill.id) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = strings.menuDelete,
                                            tint = NexoDanger,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = { editingSkill = skill },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = strings.editPromptLabel,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Switch(
                                    checked = skill.isEnabled,
                                    onCheckedChange = { onToggleSkill(skill.id, it) },
                                )
                            }
                        }
                    } else {
                        items(plugins, key = { it.id }) { plugin ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.surface)
                                    .border(
                                        1.dp,
                                        if (plugin.isEnabled) colors.accentPrimary.copy(alpha = 0.45f) else colors.border,
                                        RoundedCornerShape(16.dp),
                                    )
                                    .clickable { editingPlugin = plugin }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("plugin_item_${plugin.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Extension,
                                    contentDescription = null,
                                    tint = if (plugin.isEnabled) colors.accentSecondary else colors.textSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = plugin.method,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.accentSecondary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.accentPrimary.copy(alpha = 0.18f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = plugin.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = plugin.baseUrl,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accentSecondary.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (plugin.description.isNotBlank()) {
                                        Text(
                                            text = plugin.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (!plugin.isBuiltIn) {
                                    IconButton(
                                        onClick = { onDeletePlugin(plugin.id) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = strings.menuDelete,
                                            tint = NexoDanger,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = { editingPlugin = plugin },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = strings.editPromptLabel,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Switch(
                                    checked = plugin.isEnabled,
                                    onCheckedChange = { onTogglePlugin(plugin.id, it) },
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (showCreateSkill || editingSkill != null) {
        SkillEditorDialog(
            initial = editingSkill,
            onDismiss = {
                showCreateSkill = false
                editingSkill = null
            },
            onSave = { name, desc, prompt, trigger ->
                onSaveSkill(editingSkill?.id, name, desc, prompt, trigger)
                showCreateSkill = false
                editingSkill = null
            },
        )
    }

    if (showCreatePlugin || editingPlugin != null) {
        PluginEditorDialog(
            initial = editingPlugin,
            onDismiss = {
                showCreatePlugin = false
                editingPlugin = null
            },
            onSave = { name, desc, url, method, headersJson, paramsJson ->
                onSavePlugin(editingPlugin?.id, name, desc, url, method, headersJson, paramsJson)
                showCreatePlugin = false
                editingPlugin = null
            },
            onTestPlugin = onTestPlugin,
        )
    }
}

@Composable
private fun SkillEditorDialog(
    initial: SkillEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, promptInstructions: String, triggerHint: String) -> Unit,
) {
    val strings = LocalAppStrings.current
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var desc by remember(initial?.id) { mutableStateOf(initial?.description.orEmpty()) }
    var trigger by remember(initial?.id) { mutableStateOf(initial?.triggerHint.orEmpty()) }
    var prompt by remember(initial?.id) { mutableStateOf(initial?.promptInstructions.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) strings.addSkillLabel else initial.name) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.skillNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(strings.skillDescLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = trigger,
                    onValueChange = { trigger = it },
                    label = { Text(strings.skillTriggerLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(strings.skillPromptLabel) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && prompt.isNotBlank()) onSave(name, desc, prompt, trigger) },
                enabled = name.isNotBlank() && prompt.isNotBlank(),
            ) {
                Text(strings.saveLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelLabel) }
        },
    )
}

@Composable
private fun PluginEditorDialog(
    initial: PluginEntity?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        description: String,
        baseUrl: String,
        method: String,
        headersJson: String,
        defaultParamsJson: String,
    ) -> Unit,
    onTestPlugin: (suspend (baseUrl: String, method: String, headersJson: String, defaultParamsJson: String) -> Pair<Boolean, String>)? = null,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var desc by remember(initial?.id) { mutableStateOf(initial?.description.orEmpty()) }
    var url by remember(initial?.id) { mutableStateOf(initial?.baseUrl.orEmpty()) }
    var method by remember(initial?.id) { mutableStateOf(initial?.method ?: "GET") }
    var headers by remember(initial?.id) { mutableStateOf(initial?.headersJson ?: "{}") }
    var params by remember(initial?.id) { mutableStateOf(initial?.defaultParamsJson ?: "{}") }
    var isTesting by remember(initial?.id) { mutableStateOf(false) }
    var testResult by remember(initial?.id) { mutableStateOf<Pair<Boolean, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) strings.addPluginLabel else initial.name) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.skillNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("plugin_name_input"),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(strings.skillDescLabel) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("plugin_desc_input"),
                )
                Text(strings.pluginMethodLabel, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        listOf("GET", "POST", "PUT"),
                        listOf("PATCH", "DELETE"),
                    ).forEach { rowMethods ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            rowMethods.forEach { m ->
                                val active = method.equals(m, ignoreCase = true)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (active) colors.accentPrimary.copy(alpha = 0.22f) else colors.surfaceElevated)
                                        .border(1.dp, if (active) colors.accentSecondary else colors.border, CircleShape)
                                        .clickable { method = m }
                                        .testTag("plugin_method_${m.lowercase()}"),
                                ) {
                                    Text(
                                        text = m,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) colors.accentSecondary else colors.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(strings.pluginUrlLabel) },
                    placeholder = { Text("https://api.example.com/v1/items/{{id}}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("plugin_url_input"),
                )
                OutlinedTextField(
                    value = headers,
                    onValueChange = { headers = it },
                    label = { Text(strings.pluginHeadersLabel) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("plugin_headers_input"),
                )
                OutlinedTextField(
                    value = params,
                    onValueChange = { params = it },
                    label = { Text(strings.pluginParamsLabel) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("plugin_params_input"),
                )
                if (onTestPlugin != null) {
                    OutlinedButton(
                        onClick = {
                            if (!isTesting && url.isNotBlank()) {
                                isTesting = true
                                scope.launch {
                                    testResult = try {
                                        onTestPlugin(url, method, headers, params)
                                    } finally {
                                        isTesting = false
                                    }
                                }
                            }
                        },
                        enabled = url.isNotBlank() && !isTesting,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("test_plugin_button"),
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.pluginTestingLabel)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.pluginTestButtonLabel)
                        }
                    }
                    testResult?.let { (success, body) ->
                        val tint = if (success) colors.accentSecondary else NexoDanger
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(tint.copy(alpha = 0.08f))
                                .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(10.dp)
                                .testTag("plugin_test_result_card"),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = body,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (success) colors.textPrimary else NexoDanger,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && url.isNotBlank()) onSave(name, desc, url, method, headers, params) },
                enabled = name.isNotBlank() && url.isNotBlank(),
                modifier = Modifier.testTag("save_plugin_button"),
            ) {
                Text(strings.saveLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelLabel) }
        },
    )
}
