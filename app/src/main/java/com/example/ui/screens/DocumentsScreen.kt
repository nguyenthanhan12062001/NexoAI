package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceEntity
import com.example.office.OfficeCliExecutor
import com.example.ui.components.DocumentTypeBadge
import com.example.ui.components.NexoLogoIcon
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoSuccess
import com.example.ui.viewmodel.DocFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentsScreen(
    workspace: WorkspaceEntity?,
    documents: List<DocumentEntity>,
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

    val multiImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportMultipleAndNewChat(uris)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(bottom = bottomNavInsetPadding.calculateBottomPadding()),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                NexoLogoIcon(size = 30.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "NexoAI",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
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
                        modifier = Modifier.size(15.dp),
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
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("docs_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = colors.textSecondary,
                    )
                }
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(strings.docsSearchPlaceholder, color = colors.textSecondary) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textSecondary)
                },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("docs_search_field"),
            )

            Spacer(Modifier.height(12.dp))

            // Format Filter Chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            .clip(CircleShape)
                            .then(
                                if (selected) Modifier.background(colors.accentBrush)
                                else Modifier
                                    .background(colors.surfaceElevated)
                                    .border(1.dp, colors.border, CircleShape),
                            )
                            .clickable { onFilterChange(filter) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) Color.White else colors.textPrimary,
                        )
                    }
                }
            }

            // Multi-select action bar (when user picks 1 or more existing files)
            if (selectedDocIds.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentPrimary.copy(alpha = 0.16f))
                        .border(1.dp, colors.accentPrimary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = strings.selectedFilesCount(selectedDocIds.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onOpenNewChatWithSelected,
                        shape = CircleShape,
                        modifier = Modifier.testTag("docs_chat_selected_button"),
                    ) {
                        Text(strings.openNewChat)
                    }
                    IconButton(onClick = onClearSelection) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.cancelLabel,
                            tint = colors.textSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Document List
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 128.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (documents.isEmpty()) {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 20.dp),
                        ) {
                            Text(
                                text = strings.docsEmptyTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.docsEmptyHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                            )
                        }
                    }
                } else {
                    items(documents, key = { it.id }) { doc ->
                        val isSelected = doc.id in selectedDocIds
                        var menuExpanded by remember { mutableStateOf(false) }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) colors.accentPrimary.copy(alpha = 0.14f)
                                    else Color.Transparent,
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectedDocIds.isNotEmpty()) {
                                            onToggleSelectDoc(doc.id)
                                        } else {
                                            onPreviewDocument(doc)
                                        }
                                    },
                                    onLongClick = { onToggleSelectDoc(doc.id) },
                                )
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("doc_item_${doc.fileName}"),
                        ) {
                            IconButton(
                                onClick = { onToggleSelectDoc(doc.id) },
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
                            DocumentTypeBadge(extension = doc.extension, size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = doc.fileName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (doc.isTemplate) {
                                        Spacer(Modifier.width(6.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.accentPrimary.copy(alpha = 0.22f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = null,
                                                tint = colors.accentSecondary,
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Text(
                                                text = strings.templateBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.accentSecondary,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    if (doc.isGeneratedByAi) {
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(NexoSuccess.copy(alpha = 0.16f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = "AI",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = NexoSuccess,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${OfficeCliExecutor.formatBytes(doc.sizeBytes)} • ${dateFmt.format(Date(doc.importedAt))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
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
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(strings.menuPreview) },
                                        onClick = {
                                            menuExpanded = false
                                            onPreviewDocument(doc)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.menuAskAi) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenNewChatWithSingle(doc)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (doc.isTemplate) strings.menuUnpinTemplate
                                                else strings.menuPinTemplate,
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onToggleTemplate(doc)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.menuOpenExternal) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenExternal(doc)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.menuShare) },
                                        onClick = {
                                            menuExpanded = false
                                            onShareDocument(doc)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.menuRename) },
                                        onClick = {
                                            menuExpanded = false
                                            renameTarget = doc
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.menuDelete, color = NexoDanger) },
                                        onClick = {
                                            menuExpanded = false
                                            onDeleteDocument(doc)
                                        },
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), thickness = 0.6.dp)
                    }
                }
            }
        }

        // Bottom Smart Assistant card + Floating Gradient "+" Import FAB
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
                                colors.accentPrimary.copy(alpha = 0.28f),
                                colors.accentSecondary.copy(alpha = 0.16f),
                            ),
                        ),
                    )
                    .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .clickable {
                        if (selectedDocIds.isNotEmpty()) {
                            onOpenNewChatWithSelected()
                        } else {
                            multiImportLauncher.launch(arrayOf("*/*"))
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.accentSecondary,
                    modifier = Modifier.size(24.dp),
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
                        maxLines = 2,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                )
            }

            Spacer(Modifier.width(10.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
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
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(Modifier.width(10.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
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
                    modifier = Modifier.size(28.dp),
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
}
