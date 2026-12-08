package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.viewmodel.MainTab

/**
 * Floating pill-shaped 2-tab navigation bar (Chat / Documents) localized with AppStrings.
 */
@Composable
fun FloatingPillNav(
    activeTab: MainTab,
    docCount: Int,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    onDocsTabPositioned: (Rect) -> Unit = {},
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = colors.surface.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier.border(
                width = 1.dp,
                color = colors.border,
                shape = CircleShape,
            ),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(6.dp),
            ) {
                PillTabItem(
                    label = strings.tabChat,
                    selected = activeTab == MainTab.CHAT,
                    icon = if (activeTab == MainTab.CHAT) Icons.Rounded.ChatBubble else Icons.Outlined.ChatBubbleOutline,
                    badgeCount = 0,
                    onClick = { onSelectTab(MainTab.CHAT) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tab_chat"),
                )
                PillTabItem(
                    label = strings.tabDocuments,
                    selected = activeTab == MainTab.DOCUMENTS,
                    icon = if (activeTab == MainTab.DOCUMENTS) Icons.Rounded.Folder else Icons.Outlined.Folder,
                    badgeCount = docCount,
                    onClick = { onSelectTab(MainTab.DOCUMENTS) },
                    modifier = Modifier
                        .weight(1f)
                        .onGloballyPositioned { onDocsTabPositioned(it.boundsInRoot()) }
                        .testTag("tab_documents"),
                )
            }
        }
    }
}

@Composable
private fun PillTabItem(
    label: String,
    selected: Boolean,
    icon: ImageVector,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val textColor by animateColorAsState(
        targetValue = if (selected) Color.White else colors.textSecondary,
        label = "pillTextColor",
    )

    val bgModifier = if (selected) {
        Modifier.background(brush = colors.accentBrush, shape = CircleShape)
    } else {
        Modifier.background(Color.Transparent, shape = CircleShape)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .then(bgModifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = textColor,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (badgeCount > 0) {
            Spacer(Modifier.width(6.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) Color.White.copy(alpha = 0.22f)
                        else colors.surfaceElevated,
                    )
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = badgeCount.toString(),
                    color = textColor,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}
