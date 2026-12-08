package com.example.ui.components

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.office.PdfEngine
import com.example.office.ScanFilterMode
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ScanPageItem(
    val id: String = UUID.randomUUID().toString(),
    val file: File,
    val rotationDeg: Int = 0,
)

@Composable
fun ScanToPdfDialog(
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onCreatePdf: (
        imageFiles: List<File>,
        rotationsDeg: List<Int>,
        filterMode: ScanFilterMode,
        outputFileName: String,
        openChatAfter: Boolean,
    ) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()

    var pages by remember { mutableStateOf<List<ScanPageItem>>(emptyList()) }
    var filterMode by remember { mutableStateOf(ScanFilterMode.DOCUMENT_ENHANCE) }
    var outputFileName by remember {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        mutableStateOf("Scan_$stamp.pdf")
    }
    var openChatAfter by remember { mutableStateOf(true) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { ok ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (ok && file != null && file.exists() && file.length() > 0L) {
            pages = pages + ScanPageItem(file = file)
        } else {
            file?.delete()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(16),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    val scanDir = File(context.cacheDir, "scans").apply { mkdirs() }
                    uris.mapNotNull { uri ->
                        runCatching {
                            val target = File(scanDir, "gal_${UUID.randomUUID().toString().take(8)}.jpg")
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                target.outputStream().use { output -> input.copyTo(output) }
                            }
                            if (target.exists() && target.length() > 0L) ScanPageItem(file = target) else null
                        }.getOrNull()
                    }
                }
                if (imported.isNotEmpty()) {
                    pages = pages + imported
                }
            }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val scanDir = File(context.cacheDir, "scans").apply { mkdirs() }
            val tempFile = File(scanDir, "cam_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = tempFile
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "Camera unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    Dialog(
        onDismissRequest = { if (!isCreating) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(enabled = !isCreating) { onDismiss() }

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
                        onClick = { if (!isCreating) onDismiss() },
                        modifier = Modifier.testTag("scan_pdf_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.backLabel,
                            tint = colors.textPrimary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.scanPdfTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (pages.isNotEmpty()) {
                        Text(
                            text = "${pages.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accentSecondary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.accentPrimary.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }

                // Capture / Pick action bar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Button(
                        onClick = { launchCameraCapture() },
                        enabled = !isCreating,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("scan_pdf_camera_button"),
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.scanCameraAction)
                    }
                    OutlinedButton(
                        onClick = {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !isCreating,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("scan_pdf_gallery_button"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.scanGalleryAction)
                    }
                }

                // Filter selector pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    listOf(
                        ScanFilterMode.ORIGINAL to strings.scanFilterOriginal,
                        ScanFilterMode.DOCUMENT_ENHANCE to strings.scanFilterEnhance,
                        ScanFilterMode.BW_SCAN to strings.scanFilterBw,
                    ).forEach { (mode, label) ->
                        val selected = filterMode == mode
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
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
                                .clickable(enabled = !isCreating) { filterMode = mode }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("scan_filter_${mode.name.lowercase()}"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) colors.accentSecondary else colors.textPrimary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Page List or Empty Hint
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    if (pages.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DocumentScanner,
                                contentDescription = null,
                                tint = colors.accentSecondary.copy(alpha = 0.7f),
                                modifier = Modifier.size(56.dp),
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = strings.scanEmptyHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 18.dp),
                            )
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(pages, key = { _, item -> item.id }) { idx, item ->
                                ScanPageRowCard(
                                    index = idx,
                                    totalCount = pages.size,
                                    item = item,
                                    filterMode = filterMode,
                                    pageLabel = strings.scanPageLabel(idx + 1),
                                    rotateLabel = strings.scanRotateLabel,
                                    deleteLabel = strings.menuDelete,
                                    onMoveUp = {
                                        if (idx > 0) {
                                            val mut = pages.toMutableList()
                                            val moved = mut.removeAt(idx)
                                            mut.add(idx - 1, moved)
                                            pages = mut
                                        }
                                    },
                                    onMoveDown = {
                                        if (idx < pages.lastIndex) {
                                            val mut = pages.toMutableList()
                                            val moved = mut.removeAt(idx)
                                            mut.add(idx + 1, moved)
                                            pages = mut
                                        }
                                    },
                                    onRotate = {
                                        pages = pages.map { p ->
                                            if (p.id == item.id) p.copy(rotationDeg = (p.rotationDeg + 90) % 360) else p
                                        }
                                    },
                                    onDelete = {
                                        pages = pages.filterNot { it.id == item.id }
                                    },
                                )
                            }
                        }
                    }
                }

                // Bottom Export Settings Bar
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .border(1.dp, colors.border)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    OutlinedTextField(
                        value = outputFileName,
                        onValueChange = { outputFileName = it },
                        label = { Text(strings.scanFileNameLabel) },
                        singleLine = true,
                        enabled = !isCreating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_pdf_filename_input"),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isCreating) { openChatAfter = !openChatAfter },
                    ) {
                        Checkbox(
                            checked = openChatAfter,
                            onCheckedChange = { if (!isCreating) openChatAfter = it },
                        )
                        Text(
                            text = strings.scanOpenChatAfter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        onClick = {
                            val cleanName = outputFileName.trim().ifBlank { "Scan.pdf" }
                                .let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }
                            onCreatePdf(
                                pages.map { it.file },
                                pages.map { it.rotationDeg },
                                filterMode,
                                cleanName,
                                openChatAfter,
                            )
                        },
                        enabled = pages.isNotEmpty() && !isCreating,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 50.dp)
                            .testTag("scan_pdf_create_button"),
                    ) {
                        if (isCreating) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = "${strings.scanCreatePdfAction} (${pages.size})",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanPageRowCard(
    index: Int,
    totalCount: Int,
    item: ScanPageItem,
    filterMode: ScanFilterMode,
    pageLabel: String,
    rotateLabel: String,
    deleteLabel: String,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val previewBmp by produceState<Bitmap?>(initialValue = null, item.file.absolutePath, item.rotationDeg, filterMode) {
        value = withContext(Dispatchers.IO) {
            PdfEngine.decodeAndProcessScanBitmap(
                file = item.file,
                extraRotateDeg = item.rotationDeg,
                filterMode = filterMode,
                maxDim = 420,
            )
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(74.dp)
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceElevated)
                .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
        ) {
            val bmp = previewBmp
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = pageLabel,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pageLabel,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            if (item.rotationDeg != 0) {
                Text(
                    text = "${item.rotationDeg}°",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentSecondary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onRotate,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("scan_rotate_${index}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = rotateLabel,
                        tint = colors.accentSecondary,
                    )
                }
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move up",
                        tint = if (index > 0) colors.textPrimary else colors.textSecondary.copy(alpha = 0.35f),
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move down",
                        tint = if (index < totalCount - 1) colors.textPrimary else colors.textSecondary.copy(alpha = 0.35f),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = deleteLabel,
                        tint = colors.textSecondary,
                    )
                }
            }
        }
    }
}
