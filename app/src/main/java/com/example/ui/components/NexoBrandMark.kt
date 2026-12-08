package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ColorDocx
import com.example.ui.theme.ColorOtherDoc
import com.example.ui.theme.ColorPdf
import com.example.ui.theme.ColorPptx
import com.example.ui.theme.ColorXlsx

@Composable
fun NexoLogoIcon(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_nexo_logo_fg_1796726555049),
        contentDescription = "Logo NexoAI",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape((size.value * 0.28f).dp)),
    )
}

@Composable
fun DocumentTypeBadge(
    extension: String,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    val ext = extension.lowercase()
    val (bgColor, icon) = when (ext) {
        "pdf" -> ColorPdf to Icons.Rounded.PictureAsPdf
        "docx", "doc" -> ColorDocx to Icons.Rounded.Description
        "xlsx", "xls", "csv" -> ColorXlsx to Icons.Rounded.GridOn
        "pptx", "ppt" -> ColorPptx to Icons.Rounded.Slideshow
        "png", "jpg", "jpeg", "webp" -> ColorOtherDoc to Icons.Rounded.Image
        else -> ColorOtherDoc to Icons.Rounded.InsertDriveFile
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor.copy(alpha = 0.16f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "Định dạng $ext",
            tint = bgColor,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}
