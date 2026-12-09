package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceEntity
import com.example.office.OfficeCliExecutor
import com.example.ui.components.DocumentTypeBadge
import com.example.ui.components.NexoLogoIcon
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoSuccess
import com.example.ui.viewmodel.DocFilter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class DocTimeBucket {
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    THIS_MONTH,
    OLDER,
}

fun classifyDocTimeBucket(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): DocTimeBucket {
    if (timestampMs <= 0L) return DocTimeBucket.OLDER
    val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
    val calDoc = Calendar.getInstance().apply { timeInMillis = timestampMs }

    val startOfToday = (calNow.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    if (timestampMs >= startOfToday) return DocTimeBucket.TODAY

    val startOfYesterday = startOfToday - 24L * 60L * 60L * 1000L
    if (timestampMs >= startOfYesterday) return DocTimeBucket.YESTERDAY

    val startOfWeek = (calNow.clone() as Calendar).apply {
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    if (timestampMs >= startOfWeek) return DocTimeBucket.THIS_WEEK

    if (calNow.get(Calendar.YEAR) == calDoc.get(Calendar.YEAR) &&
        calNow.get(Calendar.MONTH) == calDoc.get(Calendar.MONTH)
    ) {
        return DocTimeBucket.THIS_MONTH
    }

    return DocTimeBucket.OLDER
}

private fun DocTimeBucket.label(strings: AppStrings): String = when (this) {
    DocTimeBucket.TODAY -> strings.docTimeToday
    DocTimeBucket.YESTERDAY -> strings.docTimeYesterday
    DocTimeBucket.THIS_WEEK -> strings.docTimeThisWeek
    DocTimeBucket.THIS_MONTH -> strings.docTimeThisMonth
    DocTimeBucket.OLDER -> strings.docTimeOlder
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentsScreen(
    workspace: WorkspaceEntity?,
    activeWorkspacePath: String = "",
    documents: List<DocumentEntity>,
    hasAnyDocsInWorkspace: Boolean = documents.isNotEmpty(),
    searchQuery: String,
    activeFilter: DocFilter,
    selectedDocIds: Set<String>,
    bottomNavInsetPadding: PaddingValues,
    onSearchChange: (String) -> Unit,
    onFilterChange: (DocFilter) -> Unit,
    onToggleSelectDoc: (String) -> Unit,
    onClearSelection: () -> Unit,
    onImportMultipleAndNewChat: (List<Uri>) -> Unit,
    onOpenNewChatWithSelected: () -> Unit,
    onShareSelected: () -> Unit = {},
    onDeleteSelected: () -> Unit = {},
    onOpenNewChatWithSingle: (DocumentEntity) -> Unit,
    onToggleTemplate: (DocumentEntity) -> Unit,
    onPreviewDocument: (DocumentEntity) -> Unit,
    onShareDocument: (DocumentEntity) -> Unit,
    onOpenExternal: (DocumentEntity) -> Unit,
    onRenameDocument: (DocumentEntity, String) -> Unit,
    onDeleteDocument: (DocumentEntity) -> Unit,
    onOpenWorkspaceSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScanPdf: () -> Unit = {},
    onImportFabPositioned: (Rect) -> Unit = {},
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    var renameTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var isGridView by rememberSaveable { mutableStateOf(false) }

    val multiImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportMultipleAndNewChat(uris)
        }
    }

    val groupedDocs = remember(documents) {
        val nowMs = System.currentTimeMillis()
        val sorted = documents.sortedWith(
            compareByDescending<DocumentEntity> { it.isTemplate }
                .thenByDescending { it.importedAt },
        )
        DocTimeBucket.entries.mapNotNull { bucket ->
            val itemsInBucket = sorted.filter { classifyDocTimeBucket(it.importedAt, nowMs) == bucket }
            if (itemsInBucket.isEmpty()) null else bucket to itemsInBucket
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(bottom = bottomNavInsetPadding.calculateBottomPadding()),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Top Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                NexoLogoIcon(size = 28.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.tabDocuments,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable(onClick = onOpenWorkspaceSheet)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("docs_workspace_selector"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Workspaces,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = workspace?.name ?: strings.workspaceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = strings.workspaceLabel,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }

                IconButton(
                    onClick = { isGridView = !isGridView },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("docs_view_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = if (isGridView) strings.docsListViewDesc else strings.docsGridViewDesc,
                        tint = colors.accentSecondary,
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("docs_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = colors.textSecondary,
                    )
                }
            }

            if (activeWorkspacePath.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenWorkspaceSheet)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("docs_workspace_path_bar"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = activeWorkspacePath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Prominent Search Bar with clear button
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(strings.docsSearchPlaceholder, color = colors.textSecondary) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textSecondary)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.testTag("docs_clear_search_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.clearLabel,
                                tint = colors.textSecondary,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedBorderColor = colors.accentPrimary,
                    unfocusedBorderColor = colors.border,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("docs_search_field"),
            )

            Spacer(Modifier.height(10.dp))

            // Horizontal Scrollable Format Filter Chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                DocFilter.entries.forEach { filter ->
                    val selected = filter == activeFilter
                    val label = when (filter) {
                        DocFilter.ALL -> strings.docFilterAll
                        DocFilter.PDF -> "PDF"
                        DocFilter.DOCX -> "DOCX"
                        DocFilter.XLSX -> "XLSX"
                        DocFilter.PPTX -> "PPTX"
                        DocFilter.OTHER -> strings.docFilterOther
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .then(
                                if (selected) Modifier.background(colors.accentBrush)
                                else Modifier
                                    .background(colors.surfaceElevated)
                                    .border(1.dp, colors.border, CircleShape),
                            )
                            .clickable { onFilterChange(filter) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                            .testTag("docs_filter_${filter.name.lowercase()}"),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) Color.White else colors.textPrimary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            // Batch Multi-Select Action Toolbar
            AnimatedVisibility(visible = selectedDocIds.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.accentPrimary.copy(alpha = 0.14f))
                        .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("docs_batch_toolbar"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = strings.selectedFilesCount(selectedDocIds.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.cancelLabel,
                                tint = colors.textSecondary,
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = onOpenNewChatWithSelected,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("docs_chat_selected_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.openNewChat, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = onShareSelected,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("docs_share_selected_button"),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = strings.batchShareLabel, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.batchShareLabel, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = { confirmBatchDelete = true },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = NexoDanger.copy(alpha = 0.16f),
                                contentColor = NexoDanger,
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("docs_delete_selected_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.batchDeleteLabel, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Document List / Grid with Time-Based Grouping
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .animateContentSize(tween(220)),
            ) {
                if (documents.isEmpty()) {
                    item {
                        val isFilteredEmpty = hasAnyDocsInWorkspace || searchQuery.isNotBlank() || activeFilter != DocFilter.ALL
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 44.dp, horizontal = 20.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.card)
                                .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                .padding(horizontal = 20.dp, vertical = 28.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = if (isFilteredEmpty) Icons.Rounded.SearchOff else Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = colors.accentSecondary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = if (isFilteredEmpty) strings.docsSearchEmptyTitle else strings.docsEmptyTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (isFilteredEmpty) strings.docsSearchEmptyHint else strings.docsEmptyHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            if (isFilteredEmpty) {
                                OutlinedButton(
                                    onClick = {
                                        onSearchChange("")
                                        onFilterChange(DocFilter.ALL)
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("docs_clear_filters_empty_button"),
                                ) {
                                    Text(strings.docsClearFilterLabel)
                                }
                            } else {
                                Button(
                                    onClick = { multiImportLauncher.launch(arrayOf("*/*")) },
                                    shape = CircleShape,
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(strings.smartAssistantIdleHint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    groupedDocs.forEach { (bucket, groupDocs) ->
                        item(key = "header_${bucket.name}") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp),
                            ) {
                                Text(
                                    text = bucket.label(strings),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.textSecondary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${groupDocs.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }

                        if (!isGridView) {
                            items(groupDocs, key = { it.id }) { doc ->
                                DocumentListRow(
                                    doc = doc,
                                    isSelected = doc.id in selectedDocIds,
                                    selectionActive = selectedDocIds.isNotEmpty(),
                                    dateFmt = dateFmt,
                                    onClick = {
                                        if (selectedDocIds.isNotEmpty()) onToggleSelectDoc(doc.id)
                                        else onPreviewDocument(doc)
                                    },
                                    onLongClick = { onToggleSelectDoc(doc.id) },
                                    onToggleSelect = { onToggleSelectDoc(doc.id) },
                                    onPreview = { onPreviewDocument(doc) },
                                    onAskAi = { onOpenNewChatWithSingle(doc) },
                                    onToggleTemplate = { onToggleTemplate(doc) },
                                    onOpenExternal = { onOpenExternal(doc) },
                                    onShare = { onShareDocument(doc) },
                                    onRename = { renameTarget = doc },
                                    onDelete = { onDeleteDocument(doc) },
                                )
                            }
                        } else {
                            val rows = groupDocs.chunked(2)
                            items(rows, key = { row -> "grid_${bucket.name}_${row.first().id}" }) { pair ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    pair.forEach { doc ->
                                        DocumentGridCard(
                                            doc = doc,
                                            isSelected = doc.id in selectedDocIds,
                                            selectionActive = selectedDocIds.isNotEmpty(),
                                            dateFmt = dateFmt,
                                            onClick = {
                                                if (selectedDocIds.isNotEmpty()) onToggleSelectDoc(doc.id)
                                                else onPreviewDocument(doc)
                                            },
                                            onLongClick = { onToggleSelectDoc(doc.id) },
                                            onToggleSelect = { onToggleSelectDoc(doc.id) },
                                            onPreview = { onPreviewDocument(doc) },
                                            onAskAi = { onOpenNewChatWithSingle(doc) },
                                            onToggleTemplate = { onToggleTemplate(doc) },
                                            onOpenExternal = { onOpenExternal(doc) },
                                            onShare = { onShareDocument(doc) },
                                            onRename = { renameTarget = doc },
                                            onDelete = { onDeleteDocument(doc) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Smart Assistant card + Scan PDF + Floating "+" Import FAB
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.accentPrimary.copy(alpha = 0.24f),
                                colors.accentSecondary.copy(alpha = 0.14f),
                            ),
                        ),
                    )
                    .border(1.dp, colors.accentPrimary.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                    .clickable {
                        if (selectedDocIds.isNotEmpty()) {
                            onOpenNewChatWithSelected()
                        } else {
                            multiImportLauncher.launch(arrayOf("*/*"))
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.accentSecondary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.smartAssistantTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (selectedDocIds.isNotEmpty()) {
                            strings.smartAssistantSelectedHint(selectedDocIds.size)
                        } else {
                            strings.smartAssistantIdleHint
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                )
            }

            Spacer(Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable(onClick = onOpenScanPdf)
                    .testTag("docs_scan_pdf_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = strings.scanPdfTitle,
                    tint = colors.accentSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }

            Spacer(Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(54.dp)
                    .onGloballyPositioned { onImportFabPositioned(it.boundsInRoot()) }
                    .clip(CircleShape)
                    .background(colors.accentBrush)
                    .clickable { multiImportLauncher.launch(arrayOf("*/*")) }
                    .testTag("docs_import_fab"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = strings.smartAssistantIdleHint,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }

    renameTarget?.let { doc ->
        var newName by remember(doc.id) { mutableStateOf(doc.fileName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(strings.renameDialogTitle) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(strings.fileNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onRenameDocument(doc, newName)
                            renameTarget = null
                        }
                    },
                ) { Text(strings.saveLabel) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(strings.cancelLabel) }
            },
        )
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(strings.menuDelete) },
            text = { Text(strings.selectedFilesCount(selectedDocIds.size)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = NexoDanger),
                    onClick = {
                        confirmBatchDelete = false
                        onDeleteSelected()
                    },
                ) { Text(strings.menuDelete, color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text(strings.cancelLabel) }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentListRow(
    doc: DocumentEntity,
    isSelected: Boolean,
    selectionActive: Boolean,
    dateFmt: SimpleDateFormat,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
    onAskAi: () -> Unit,
    onToggleTemplate: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isSelected) colors.accentPrimary.copy(alpha = 0.14f)
                else colors.card,
            )
            .border(
                width = 1.dp,
                color = if (isSelected) colors.accentPrimary.copy(alpha = 0.55f) else colors.border.copy(alpha = 0.7f),
                shape = RoundedCornerShape(14.dp),
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("doc_item_${doc.fileName}"),
    ) {
        if (selectionActive) {
            IconButton(
                onClick = onToggleSelect,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = strings.menuPreview,
                    tint = if (isSelected) colors.accentSecondary else colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
        }

        DocumentTypeBadge(extension = doc.extension, size = 40.dp)
        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = doc.fileName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (doc.isTemplate) {
                    Spacer(Modifier.width(6.dp))
                    DocPinBadge(strings.templateBadge)
                }
                if (doc.isGeneratedByAi) {
                    Spacer(Modifier.width(6.dp))
                    DocAiGeneratedBadge(strings.docAiBadge)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${OfficeCliExecutor.formatBytes(doc.sizeBytes)} • ${dateFmt.format(Date(doc.importedAt))}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = strings.menuPreview,
                    tint = colors.textSecondary,
                )
            }
            DocumentActionDropdown(
                expanded = menuExpanded,
                doc = doc,
                onDismiss = { menuExpanded = false },
                onPreview = onPreview,
                onAskAi = onAskAi,
                onToggleTemplate = onToggleTemplate,
                onOpenExternal = onOpenExternal,
                onShare = onShare,
                onRename = onRename,
                onDelete = onDelete,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentGridCard(
    doc: DocumentEntity,
    isSelected: Boolean,
    selectionActive: Boolean,
    dateFmt: SimpleDateFormat,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
    onAskAi: () -> Unit,
    onToggleTemplate: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .height(172.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isSelected) colors.accentPrimary.copy(alpha = 0.14f)
                else colors.card,
            )
            .border(
                width = 1.dp,
                color = if (isSelected) colors.accentPrimary.copy(alpha = 0.6f) else colors.border,
                shape = RoundedCornerShape(16.dp),
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(10.dp)
            .testTag("doc_grid_item_${doc.fileName}"),
    ) {
        // Top visual stage + badges + menu
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceSubtle),
        ) {
            DocumentTypeBadge(
                extension = doc.extension,
                size = 44.dp,
                modifier = Modifier.align(Alignment.Center),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            ) {
                if (doc.isGeneratedByAi) DocAiGeneratedBadge(strings.docAiBadge)
                if (doc.isTemplate) DocPinBadge(strings.templateBadge)
            }

            if (selectionActive) {
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(34.dp),
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = strings.menuPreview,
                        tint = if (isSelected) colors.accentSecondary else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = strings.menuPreview,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DocumentActionDropdown(
                        expanded = menuExpanded,
                        doc = doc,
                        onDismiss = { menuExpanded = false },
                        onPreview = onPreview,
                        onAskAi = onAskAi,
                        onToggleTemplate = onToggleTemplate,
                        onOpenExternal = onOpenExternal,
                        onShare = onShare,
                        onRename = onRename,
                        onDelete = onDelete,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = doc.fileName,
            style = MaterialTheme.typography.labelLarge,
            color = colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "${OfficeCliExecutor.formatBytes(doc.sizeBytes)} • ${dateFmt.format(Date(doc.importedAt)).substringBefore(' ')}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DocPinBadge(label: String) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.accentPrimary.copy(alpha = 0.2f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PushPin,
            contentDescription = null,
            tint = colors.accentSecondary,
            modifier = Modifier.size(10.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.accentSecondary,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun DocAiGeneratedBadge(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(NexoSuccess.copy(alpha = 0.16f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = NexoSuccess,
            modifier = Modifier.size(10.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NexoSuccess,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun DocumentActionDropdown(
    expanded: Boolean,
    doc: DocumentEntity,
    onDismiss: () -> Unit,
    onPreview: () -> Unit,
    onAskAi: () -> Unit,
    onToggleTemplate: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text(strings.menuPreview) },
            onClick = {
                onDismiss()
                onPreview()
            },
        )
        DropdownMenuItem(
            text = { Text(strings.menuAskAi) },
            onClick = {
                onDismiss()
                onAskAi()
            },
        )
        DropdownMenuItem(
            text = {
                Text(if (doc.isTemplate) strings.menuUnpinTemplate else strings.menuPinTemplate)
            },
            onClick = {
                onDismiss()
                onToggleTemplate()
            },
        )
        DropdownMenuItem(
            text = { Text(strings.menuOpenExternal) },
            onClick = {
                onDismiss()
                onOpenExternal()
            },
        )
        DropdownMenuItem(
            text = { Text(strings.menuShare) },
            onClick = {
                onDismiss()
                onShare()
            },
        )
        DropdownMenuItem(
            text = { Text(strings.menuRename) },
            onClick = {
                onDismiss()
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(strings.menuDelete, color = NexoDanger) },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}
