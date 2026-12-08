package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.ToolStepProgress
import com.example.agent.ToolStepStatus
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalChatTypography
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoMonoFont
import com.example.ui.theme.NexoSuccess

@Composable
fun ThinkingBlock(
    thinkingText: String,
    isLive: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (thinkingText.isBlank()) return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var expanded by remember(isLive) { mutableStateOf(isLive) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceElevated.copy(alpha = 0.65f))
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Psychology,
                contentDescription = strings.thinkingDone,
                tint = colors.accentSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isLive) strings.thinkingLive else strings.thinkingDone,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (isLive) {
                CircularProgressIndicator(
                    strokeWidth = 1.8.dp,
                    modifier = Modifier.size(12.dp),
                    color = colors.accentSecondary,
                )
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            val chatTypo = LocalChatTypography.current
            Text(
                text = thinkingText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = chatTypo.fontFamily,
                    fontSize = (12.5f * chatTypo.fontScale).sp,
                    lineHeight = (17.5f * chatTypo.fontScale).sp,
                ),
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveToolTimelineCard(
    steps: List<ToolStepProgress>,
    onOpenFileByName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Build,
                contentDescription = null,
                tint = colors.accentSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = strings.runningStepsTitle(steps.size),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        }

        steps.forEach { step ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceElevated.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (step.status) {
                        ToolStepStatus.RUNNING -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp),
                            color = colors.accentSecondary,
                        )
                        ToolStepStatus.DONE -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = NexoSuccess,
                            modifier = Modifier.size(16.dp),
                        )
                        ToolStepStatus.ERROR -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = NexoDanger,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = step.humanTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = step.command,
                            fontFamily = NexoMonoFont,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (step.touchedFiles.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        step.touchedFiles.forEach { fileName ->
                            AssistChip(
                                onClick = { onOpenFileByName(fileName) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = colors.accentSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = "${strings.openFilePrefix} $fileName",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfficeCliToolCard(
    command: String,
    humanTitle: String? = null,
    output: String?,
    isRunning: Boolean,
    onOpenFileByName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }
    val isError = output?.startsWith("Error:") == true || output?.contains("[stderr]") == true

    val touchedFiles = remember(output) {
        val marker = "[files_touched] "
        val line = output?.lines()?.firstOrNull { it.startsWith(marker) } ?: return@remember emptyList()
        line.removePrefix(marker).split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .clickable { if (output != null) expanded = !expanded }
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = "Tool",
                tint = colors.accentSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (!humanTitle.isNullOrBlank()) {
                    Text(
                        text = humanTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = command,
                    fontFamily = NexoMonoFont,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (humanTitle.isNullOrBlank()) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                isRunning -> CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = colors.accentSecondary,
                )
                isError -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Error",
                    tint = NexoDanger,
                    modifier = Modifier.size(18.dp),
                )
                else -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Done",
                    tint = NexoSuccess,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (output != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (touchedFiles.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                touchedFiles.forEach { fileName ->
                    AssistChip(
                        onClick = { onOpenFileByName(fileName) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.accentSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = "${strings.openFilePrefix} $fileName",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded && !output.isNullOrBlank()) {
            Text(
                text = output.orEmpty().take(3500),
                fontFamily = NexoMonoFont,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bg.copy(alpha = 0.7f))
                    .padding(8.dp),
            )
        }
    }
}
