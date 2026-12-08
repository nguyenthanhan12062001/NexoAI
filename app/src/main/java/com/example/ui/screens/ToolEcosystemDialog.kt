package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.FileVersionEntity
import com.example.data.db.WorkflowRunEntity
import com.example.tools.RegisteredTool
import com.example.tools.ToolCategory
import com.example.tools.ToolRiskLevel
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolEcosystemDialog(
    tools: List<RegisteredTool>,
    fileVersions: List<FileVersionEntity>,
    workflowRuns: List<WorkflowRunEntity>,
    onDismiss: () -> Unit,
    onToggleTool: (toolId: String, enabled: Boolean) -> Unit,
    onRollbackVersion: (fileName: String, versionNumber: Int) -> Unit,
    onCancelWorkflow: (runId: String) -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Tools, 1 = Versions, 2 = Workflows
    var selectedCategory by remember { mutableStateOf<ToolCategory?>(null) }

    val filteredTools = remember(tools, selectedCategory) {
        if (selectedCategory == null) tools else tools.filter { it.metadata.category == selectedCategory }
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
                        modifier = Modifier.testTag("tool_ecosystem_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.backLabel,
                            tint = colors.textPrimary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.toolEcosystemTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${tools.count { it.isEnabled }}/${tools.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentSecondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                // Segmented 3 Tabs
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    listOf(
                        Triple(0, "${strings.toolTabTools} (${tools.count { it.isEnabled }})", "tab_ecosystem_tools"),
                        Triple(1, "${strings.toolTabVersions} (${fileVersions.size})", "tab_ecosystem_versions"),
                        Triple(2, "${strings.toolTabWorkflows} (${workflowRuns.size})", "tab_ecosystem_workflows"),
                    ).forEach { (idx, label, tag) ->
                        val active = selectedTab == idx
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(CircleShape)
                                .then(
                                    if (active) Modifier.background(colors.accentBrush)
                                    else Modifier
                                        .background(colors.surfaceElevated)
                                        .border(1.dp, colors.border, CircleShape),
                                )
                                .clickable { selectedTab = idx }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag(tag),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) Color.White else colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (selectedTab == 0) {
                    // Category filter row
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 8.dp),
                    ) {
                        val catItems: List<Pair<ToolCategory?, String>> =
                            listOf(null to strings.docFilterAll) + ToolCategory.entries.map { it to it.label }
                        catItems.forEach { (cat, label) ->
                            val selected = selectedCategory == cat
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) colors.accentPrimary.copy(alpha = 0.22f)
                                        else colors.surfaceElevated,
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) colors.accentSecondary else colors.border,
                                        CircleShape,
                                    )
                                    .clickable { selectedCategory = cat }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) colors.accentSecondary else colors.textSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                // Body
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    when (selectedTab) {
                        0 -> {
                            if (filteredTools.isEmpty()) {
                                item {
                                    EmptyStateBanner(strings.toolEcosystemEmptyTools)
                                }
                            } else {
                                items(filteredTools, key = { it.metadata.id }) { tool ->
                                    ToolItemCard(
                                        tool = tool,
                                        runsLabel = strings.toolRunsCountFormat(tool.runCount),
                                        onToggle = { enabled -> onToggleTool(tool.metadata.id, enabled) },
                                    )
                                }
                            }
                        }
                        1 -> {
                            if (fileVersions.isEmpty()) {
                                item {
                                    EmptyStateBanner(strings.toolEcosystemEmptyVersions)
                                }
                            } else {
                                items(fileVersions, key = { it.id }) { version ->
                                    FileVersionCard(
                                        version = version,
                                        rollbackLabel = strings.toolRollbackLabel,
                                        onRollback = {
                                            onRollbackVersion(version.fileName, version.versionNumber)
                                        },
                                    )
                                }
                            }
                        }
                        2 -> {
                            if (workflowRuns.isEmpty()) {
                                item {
                                    EmptyStateBanner(strings.toolEcosystemEmptyWorkflows)
                                }
                            } else {
                                items(workflowRuns, key = { it.runId }) { run ->
                                    WorkflowRunCard(
                                        run = run,
                                        cancelLabel = strings.toolCancelWorkflowLabel,
                                        onCancel = { onCancelWorkflow(run.runId) },
                                    )
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateBanner(text: String) {
    val colors = LocalNexoColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(24.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun ToolItemCard(
    tool: RegisteredTool,
    runsLabel: String,
    onToggle: (Boolean) -> Unit,
) {
    val colors = LocalNexoColors.current
    val riskColor = when (tool.metadata.riskLevel) {
        ToolRiskLevel.CRITICAL, ToolRiskLevel.HIGH -> NexoDanger
        ToolRiskLevel.MEDIUM -> NexoWarning
        ToolRiskLevel.LOW -> colors.accentSecondary
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(
                1.dp,
                if (tool.isEnabled && tool.availability.isAvailable) colors.accentPrimary.copy(alpha = 0.4f)
                else colors.border,
                RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("tool_card_${tool.metadata.id}"),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = tool.metadata.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                BadgeChip(text = tool.metadata.category.label, color = colors.accentSecondary)
                BadgeChip(text = tool.metadata.riskLevel.name, color = riskColor)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${tool.metadata.id} • v${tool.metadata.version} • $runsLabel • ${tool.lastStatus}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = tool.metadata.description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (!tool.availability.isAvailable && tool.availability.reason.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tool.availability.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = NexoWarning,
                )
            }
            val err = tool.lastError
            if (!err.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = NexoDanger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = tool.isEnabled,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag("tool_toggle_${tool.metadata.id}"),
        )
    }
}

@Composable
private fun FileVersionCard(
    version: FileVersionEntity,
    rollbackLabel: String,
    onRollback: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val timeStr = remember(version.createdAt) {
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date(version.createdAt))
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.History,
            contentDescription = null,
            tint = colors.accentSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = version.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                BadgeChip(text = "v${version.versionNumber}", color = colors.accentSecondary)
            }
            Text(
                text = "${version.operation} • ${formatBytes(version.sizeBytes)} • $timeStr",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "SHA-256: ${version.sha256.take(12)}...",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary.copy(alpha = 0.75f),
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onRollback,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("rollback_${version.fileName}_v${version.versionNumber}"),
        ) {
            Text(rollbackLabel, maxLines = 1)
        }
    }
}

@Composable
private fun WorkflowRunCard(
    run: WorkflowRunEntity,
    cancelLabel: String,
    onCancel: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val statusColor = when (run.status) {
        "COMPLETED" -> colors.accentSecondary
        "FAILED", "CANCELLED" -> NexoDanger
        "WAITING_FOR_APPROVAL", "RETRYING" -> NexoWarning
        else -> colors.accentPrimary
    }
    val canCancel = run.status in setOf("PENDING", "RUNNING", "RETRYING", "WAITING_FOR_APPROVAL")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AccountTree,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = run.goal,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                BadgeChip(text = run.status, color = statusColor)
            }
            if (!run.currentStepId.isNullOrBlank()) {
                Text(
                    text = "Step: ${run.currentStepId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            if (!run.errorSummary.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = run.errorSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = NexoDanger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canCancel) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cancel_workflow_${run.runId}"),
            ) {
                Text(cancelLabel, color = NexoDanger)
            }
        }
    }
}

@Composable
private fun BadgeChip(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.1f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}
