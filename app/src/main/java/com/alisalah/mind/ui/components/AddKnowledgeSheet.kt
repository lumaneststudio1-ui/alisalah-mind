package com.alisalah.mind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoteAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.SourceType

private enum class AddSheetMode {
    HUB, NOTE, FAQ, URL
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddKnowledgeSheet(
    collections: List<CollectionEntity>,
    defaultCollectionId: Long,
    onDismiss: () -> Unit,
    onAddNote: (title: String, content: String, collectionId: Long, tags: String, sourceType: SourceType) -> Unit,
    onAddFaq: (question: String, answer: String, collectionId: Long, tags: String) -> Unit,
    onAddUrl: (url: String, collectionId: Long, tags: String) -> Unit,
    onPickFile: (collectionId: Long) -> Unit,
    onPickImage: (collectionId: Long) -> Unit,
    onTakePhoto: (collectionId: Long) -> Unit,
    onPickAudio: (collectionId: Long) -> Unit,
    onRecordAudio: (collectionId: Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(AddSheetMode.HUB) }
    var selectedCollectionId by remember {
        mutableLongStateOf(
            collections.firstOrNull { it.id == defaultCollectionId }?.id
                ?: collections.firstOrNull()?.id ?: 1L
        )
    }

    var noteTitle by remember { mutableStateOf("") }
    var noteContent by remember { mutableStateOf("") }
    var noteTags by remember { mutableStateOf("") }
    var noteSourceType by remember { mutableStateOf(SourceType.NOTE) }

    var faqQ by remember { mutableStateOf("") }
    var faqA by remember { mutableStateOf("") }
    var faqTags by remember { mutableStateOf("") }

    var urlInput by remember { mutableStateOf("") }
    var urlTags by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (mode != AddSheetMode.HUB) {
                    IconButton(onClick = { mode = AddSheetMode.HUB }) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "رجوع")
                    }
                }
                Text(
                    text = when (mode) {
                        AddSheetMode.HUB -> "أضف معلومة إلى عقلي"
                        AddSheetMode.NOTE -> "ملاحظة أو نص"
                        AddSheetMode.FAQ -> "سؤال وجواب"
                        AddSheetMode.URL -> "استيراد رابط أو مقال"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Collection selector
            Text(
                text = "احفظ في قسم:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                collections.forEach { col ->
                    FilterChip(
                        selected = col.id == selectedCollectionId,
                        onClick = { selectedCollectionId = col.id },
                        label = { Text(col.name) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            when (mode) {
                AddSheetMode.HUB -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AddActionTile(
                            title = "ملاحظة",
                            subtitle = "نص أو قاعدة",
                            icon = Icons.Rounded.NoteAlt,
                            tint = Color(0xFF3B82F6),
                            modifier = Modifier.weight(1f)
                        ) {
                            noteSourceType = SourceType.NOTE
                            mode = AddSheetMode.NOTE
                        }
                        AddActionTile(
                            title = "سؤال وجواب",
                            subtitle = "أدق للبحث",
                            icon = Icons.Rounded.HelpOutline,
                            tint = Color(0xFF8B5CF6),
                            modifier = Modifier.weight(1f)
                        ) { mode = AddSheetMode.FAQ }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AddActionTile(
                            title = "ملف / مستند",
                            subtitle = "PDF / Word / Excel",
                            icon = Icons.Rounded.Description,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            onPickFile(selectedCollectionId)
                        }
                        AddActionTile(
                            title = "رابط ويب",
                            subtitle = "جلب مقال تلقائي",
                            icon = Icons.Rounded.Link,
                            tint = Color(0xFF06B6D4),
                            modifier = Modifier.weight(1f)
                        ) { mode = AddSheetMode.URL }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AddActionTile(
                            title = "صورة (OCR)",
                            subtitle = "فاتورة / مستند",
                            icon = Icons.Rounded.Image,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            onPickImage(selectedCollectionId)
                        }
                        AddActionTile(
                            title = "كاميرا",
                            subtitle = "صوّر واقرأ فوراً",
                            icon = Icons.Rounded.CameraAlt,
                            tint = Color(0xFFEA580C),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            onTakePhoto(selectedCollectionId)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AddActionTile(
                            title = "تسجيل صوتي",
                            subtitle = "تفريغ لنص",
                            icon = Icons.Rounded.Mic,
                            tint = Color(0xFFEC4899),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            onRecordAudio(selectedCollectionId)
                        }
                        AddActionTile(
                            title = "ملف صوتي",
                            subtitle = "MP3 / M4A / WAV",
                            icon = Icons.Rounded.AudioFile,
                            tint = Color(0xFFD946EF),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            onPickAudio(selectedCollectionId)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty().trim()
                            noteContent = clip
                            noteSourceType = SourceType.CLIPBOARD
                            mode = AddSheetMode.NOTE
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF64748B).copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    tint = Color(0xFF64748B)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("لصق سريع من الحافظة", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "يحفظ آخر نص نسخته مباشرة في قاعدتك",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                AddSheetMode.NOTE -> {
                    OutlinedTextField(
                        value = noteTitle,
                        onValueChange = { noteTitle = it },
                        label = { Text("العنوان (اختياري)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = noteContent,
                        onValueChange = { noteContent = it },
                        label = { Text("المعلومة أو النص") },
                        minLines = 5,
                        maxLines = 10,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = noteTags,
                        onValueChange = { noteTags = it },
                        label = { Text("وسوم للبحث (اختياري، مفصولة بفاصلة)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            onAddNote(noteTitle, noteContent, selectedCollectionId, noteTags, noteSourceType)
                            onDismiss()
                        },
                        enabled = noteContent.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("حفظ وفهرسة", fontWeight = FontWeight.Bold)
                    }
                }

                AddSheetMode.FAQ -> {
                    OutlinedTextField(
                        value = faqQ,
                        onValueChange = { faqQ = it },
                        label = { Text("السؤال") },
                        placeholder = { Text("مثال: ما رقم حسابي أو مواعيد عملي؟") },
                        minLines = 2,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = faqA,
                        onValueChange = { faqA = it },
                        label = { Text("الإجابة الدقيقة") },
                        minLines = 4,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = faqTags,
                        onValueChange = { faqTags = it },
                        label = { Text("وسوم (اختياري)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            onAddFaq(faqQ, faqA, selectedCollectionId, faqTags)
                            onDismiss()
                        },
                        enabled = faqQ.isNotBlank() && faqA.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("حفظ السؤال والجواب", fontWeight = FontWeight.Bold)
                    }
                }

                AddSheetMode.URL -> {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("رابط الصفحة أو المقال") },
                        placeholder = { Text("https://example.com/article") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = urlTags,
                        onValueChange = { urlTags = it },
                        label = { Text("وسوم (اختياري)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "سيجلب التطبيق محتوى الصفحة تلقائياً وينظّفه ويحفظه لتبحث فيه حتى بدون نت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            onAddUrl(urlInput, selectedCollectionId, urlTags)
                            onDismiss()
                        },
                        enabled = urlInput.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("جلب وحفظ", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
