package com.alisalah.mind.ui.components

import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiChip
import com.alisalah.mind.ui.theme.OneUiCircularIconButton
import com.alisalah.mind.ui.theme.OneUiPillButton
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailSheet(
    item: KnowledgeItemEntity,
    collections: List<CollectionEntity>,
    onDismiss: () -> Unit,
    onSave: (KnowledgeItemEntity) -> Unit,
    onTogglePin: (KnowledgeItemEntity) -> Unit,
    onRetryExtraction: (KnowledgeItemEntity) -> Unit,
    onAutoSummarize: (KnowledgeItemEntity) -> Unit,
    onDelete: (KnowledgeItemEntity) -> Unit,
    onCopied: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var title by remember(item.id, item.updatedAt) { mutableStateOf(item.title) }
    var content by remember(item.id, item.updatedAt) { mutableStateOf(item.content) }
    var tags by remember(item.id, item.updatedAt) { mutableStateOf(item.tags) }
    var collectionId by remember(item.id, item.updatedAt) { mutableLongStateOf(item.collectionId) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePreview = if (item.sourceType == SourceType.IMAGE) {
        rememberVaultImage(item.sourceUri, maxSizePx = 720)
    } else null

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف المعلومة؟") },
            text = { Text("سيتم حذف «${item.title}» نهائياً من قاعدة معلوماتك.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(item)
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SourceBadge(item.sourceType)
                Spacer(Modifier.width(8.dp))
                StatusPill(item.status)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onTogglePin(item) }) {
                    Icon(
                        Icons.Rounded.PushPin,
                        contentDescription = "تثبيت",
                        tint = if (item.isPinned) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString("$title\n\n$content"))
                    onCopied()
                }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "نسخ") }
                IconButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title)
                        putExtra(Intent.EXTRA_TEXT, "$title\n\n$content")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "مشاركة المعلومة"))
                }) { Icon(Icons.Rounded.Share, contentDescription = "مشاركة") }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error)
                }
            }

            if (imagePreview != null) {
                Spacer(Modifier.height(10.dp))
                Image(
                    bitmap = imagePreview,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(22.dp))
                )
            }

            if (item.sourceType == SourceType.AUDIO && !item.sourceUri.isNullOrBlank()) {
                val audioFile = File(item.sourceUri)
                if (audioFile.exists()) {
                    Spacer(Modifier.height(10.dp))
                    InlineAudioPlayerCard(audioPath = audioFile.absolutePath)
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        item.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val canReextract = item.sourceType in setOf(
                SourceType.IMAGE, SourceType.AUDIO, SourceType.WEB_URL, SourceType.DOCUMENT
            ) && !item.sourceUri.isNullOrBlank()

            if (canReextract && item.status != ItemStatus.READY) {
                Spacer(Modifier.height(10.dp))
                OneUiPillButton(
                    text = "استخراج النص الآن",
                    leadingIcon = Icons.Rounded.Refresh,
                    onClick = { onRetryExtraction(item) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (item.content.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                OneUiPillButton(
                    text = "تلخيص ووسم تلقائي بالذكاء",
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    filled = false,
                    onClick = { onAutoSummarize(item.copy(title = title, content = content)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("العنوان") },
                shape = RoundedCornerShape(18.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                collections.forEach { col ->
                    OneUiChip(
                        label = col.name,
                        selected = col.id == collectionId,
                        onClick = { collectionId = col.id }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("المحتوى") },
                minLines = 6,
                maxLines = 18,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tags,
                onValueChange = { tags = it },
                label = { Text("الوسوم") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (!item.originalFileName.isNullOrBlank() || !item.sourceUri.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "المصدر: ${item.originalFileName ?: item.sourceUri}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(16.dp))
            OneUiPillButton(
                text = "حفظ التعديلات",
                leadingIcon = Icons.Rounded.Save,
                onClick = {
                    onSave(
                        item.copy(
                            title = title.trim().ifBlank { item.title },
                            content = content.trim(),
                            tags = tags.trim(),
                            collectionId = collectionId
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun InlineAudioPlayerCard(audioPath: String) {
    var playing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val player = remember(audioPath) { MediaPlayer() }

    DisposableEffect(audioPath) {
        runCatching {
            player.setDataSource(audioPath)
            player.prepare()
            player.setOnCompletionListener {
                playing = false
                progress = 0f
            }
        }
        onDispose {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            val dur = runCatching { player.duration }.getOrDefault(1).coerceAtLeast(1)
            val cur = runCatching { player.currentPosition }.getOrDefault(0)
            progress = (cur.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            delay(180L)
        }
    }

    OneUiCard(
        color = Color(0xFFEC4899).copy(alpha = 0.14f),
        corner = 20.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OneUiCircularIconButton(
                icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "إيقاف" else "تشغيل",
                tint = Color.White,
                background = Color(0xFFEC4899),
                size = 40.dp,
                onClick = {
                    runCatching {
                        if (playing) {
                            player.pause()
                            playing = false
                        } else {
                            player.start()
                            playing = true
                        }
                    }
                }
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (playing) "جارٍ تشغيل التسجيل..." else "استمع للتسجيل الأصلي",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    color = Color(0xFFEC4899),
                    trackColor = Color(0xFFEC4899).copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
        }
    }
}
