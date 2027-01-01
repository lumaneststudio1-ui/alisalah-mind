package com.alisalah.mind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoteAlt
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.SourceType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun parseHexColor(hex: String, fallback: Color = Color(0xFF0381FE)): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

fun sourceIcon(type: SourceType): ImageVector = when (type) {
    SourceType.NOTE -> Icons.Rounded.NoteAlt
    SourceType.FAQ -> Icons.Rounded.HelpOutline
    SourceType.DOCUMENT -> Icons.Rounded.Description
    SourceType.IMAGE -> Icons.Rounded.Image
    SourceType.WEB_URL -> Icons.Rounded.Link
    SourceType.AUDIO -> Icons.Rounded.Mic
    SourceType.CLIPBOARD -> Icons.Rounded.ContentPaste
    SourceType.CHAT_SAVE -> Icons.Rounded.AutoAwesome
}

fun collectionIcon(name: String): ImageVector = when (name) {
    "sparkles" -> Icons.Rounded.AutoAwesome
    "person" -> Icons.Rounded.Person
    "work" -> Icons.Rounded.Work
    "book" -> Icons.Rounded.MenuBook
    else -> Icons.Rounded.Folder
}

fun formatRelativeDate(epochMs: Long): String {
    val diff = System.currentTimeMillis() - epochMs
    val minutes = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        minutes < 1 -> "الآن"
        minutes < 60 -> "منذ $minutes د"
        hours < 24 -> "منذ $hours س"
        days < 7 -> "منذ $days ي"
        else -> SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(epochMs))
    }
}

@Composable
fun SourceBadge(type: SourceType, modifier: Modifier = Modifier) {
    val tint = parseHexColor(type.badgeColorHex)
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = sourceIcon(type),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = type.labelAr,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun StatusPill(status: ItemStatus, modifier: Modifier = Modifier) {
    if (status == ItemStatus.READY) return
    val color = when (status) {
        ItemStatus.PENDING_EXTRACTION -> Color(0xFFF59E0B)
        ItemStatus.PROCESSING -> MaterialTheme.colorScheme.primary
        ItemStatus.ERROR -> MaterialTheme.colorScheme.error
        ItemStatus.READY -> Color(0xFF10B981)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = status.labelAr,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}
