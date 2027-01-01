package com.alisalah.mind.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.rag.VaultOrganizationPlan
import com.alisalah.mind.ui.components.SourceBadge
import com.alisalah.mind.ui.components.StatusPill
import com.alisalah.mind.ui.components.formatRelativeDate
import com.alisalah.mind.ui.components.rememberVaultImage
import com.alisalah.mind.ui.state.LibrarySort
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiChip
import com.alisalah.mind.ui.theme.OneUiCircularIconButton
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.theme.OneUiSettingsDivider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    items: List<KnowledgeItemEntity>,
    collections: List<CollectionEntity>,
    query: String,
    selectedCollectionId: Long?,
    selectedSourceType: SourceType?,
    sortOrder: LibrarySort,
    pendingCount: Int,
    organizationPlan: VaultOrganizationPlan?,
    onQueryChange: (String) -> Unit,
    onSelectCollection: (Long?) -> Unit,
    onSelectSourceType: (SourceType?) -> Unit,
    onSelectSort: (LibrarySort) -> Unit,
    onItemClick: (KnowledgeItemEntity) -> Unit,
    onTogglePin: (KnowledgeItemEntity) -> Unit,
    onMoveItem: (KnowledgeItemEntity, Long) -> Unit,
    onRetryItem: (KnowledgeItemEntity) -> Unit,
    onDeleteItem: (KnowledgeItemEntity) -> Unit,
    onProcessPending: () -> Unit,
    onAnalyzeOrganize: () -> Unit,
    onApplyOrganize: () -> Unit,
    onRunAiOrganize: () -> Unit,
    onDismissOrganize: () -> Unit,
    onAddClick: () -> Unit,
    onCopied: () -> Unit
) {
    val collectionMap = collections.associateBy { it.id }
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    var actionItem by remember { mutableStateOf<KnowledgeItemEntity?>(null) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showMovePickerFor by remember { mutableStateOf<KnowledgeItemEntity?>(null) }

    // Long-press quick action sheet
    actionItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { actionItem = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
            ) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                OneUiCard(color = MaterialTheme.colorScheme.surfaceContainerHigh, corner = 24.dp) {
                    QuickSheetRow(
                        icon = Icons.Rounded.PushPin,
                        label = if (item.isPinned) "إلغاء التثبيت" else "تثبيت بالأعلى"
                    ) {
                        onTogglePin(item)
                        actionItem = null
                    }
                    OneUiSettingsDivider(startPadding = 56.dp)
                    QuickSheetRow(icon = Icons.Rounded.ContentCopy, label = "نسخ النص") {
                        clipboard.setText(AnnotatedString("${item.title}\n\n${item.content}"))
                        onCopied()
                        actionItem = null
                    }
                    OneUiSettingsDivider(startPadding = 56.dp)
                    QuickSheetRow(icon = Icons.Rounded.DriveFileMove, label = "نقل إلى قسم آخر") {
                        showMovePickerFor = item
                        actionItem = null
                    }
                    if (item.status != ItemStatus.READY && !item.sourceUri.isNullOrBlank()) {
                        OneUiSettingsDivider(startPadding = 56.dp)
                        QuickSheetRow(icon = Icons.Rounded.Refresh, label = "إعادة استخراج النص") {
                            onRetryItem(item)
                            actionItem = null
                        }
                    }
                    OneUiSettingsDivider(startPadding = 56.dp)
                    QuickSheetRow(
                        icon = Icons.Rounded.Delete,
                        label = "حذف نهائي",
                        tint = MaterialTheme.colorScheme.error
                    ) {
                        onDeleteItem(item)
                        actionItem = null
                    }
                }
            }
        }
    }

    showMovePickerFor?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { showMovePickerFor = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("اختر القسم الجديد", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                collections.forEach { col ->
                    OneUiCard(
                        onClick = {
                            onMoveItem(target, col.id)
                            showMovePickerFor = null
                        },
                        color = if (col.id == target.collectionId) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        corner = 18.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(col.name, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }

    if (showSortSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("ترتيب العناصر", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                LibrarySort.entries.forEach { s ->
                    OneUiCard(
                        onClick = {
                            onSelectSort(s)
                            showSortSheet = false
                        },
                        color = if (s == sortOrder) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        corner = 18.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            s.labelAr,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (s == sortOrder) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    organizationPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = onDismissOrganize,
            title = { Text("تنظيم وتنظيف ذكي للمكتبة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (plan.isEmpty) {
                        Text(
                            "لا توجد عناصر مكررة واضحة أو عناصر غير مفروزة محلياً. يمكنك تشغيل الفرز الذكي بـ Gemini لتحسين التصنيف والوسوم.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            "• مكررات مكتشفة: ${plan.duplicates.size} (سيُحتفظ بالأطول أو المثبّت مع دمج الوسوم).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        plan.duplicates.take(3).forEach { dup ->
                            Text(
                                "  ← إبقاء «${dup.keep.title.take(28)}» ودمج «${dup.drop.title.take(28)}»",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "• عناصر في «عام» ستُفرز تلقائياً: ${plan.categoryMoves.size}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        plan.categoryMoves.take(3).forEach { mv ->
                            Text(
                                "  ← «${mv.item.title.take(26)}» ← ${mv.targetCollectionName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OneUiPillButton(
                        text = "فرز ووسم بـ Gemini (اختياري)",
                        leadingIcon = Icons.Rounded.AutoFixHigh,
                        filled = false,
                        onClick = onRunAiOrganize,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                if (!plan.isEmpty) {
                    Button(onClick = onApplyOrganize) {
                        Text("تنظيف وفرز الآن")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissOrganize) { Text("إغلاق") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Signature One UI Large Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("قاعدة معرفتي", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "${items.size} عنصر • ${sortOrder.labelAr} • بحث بدون نت",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OneUiCircularIconButton(
                icon = Icons.Rounded.AutoFixHigh,
                contentDescription = "تنظيم ذكي",
                onClick = onAnalyzeOrganize
            )
            Spacer(Modifier.width(8.dp))
            OneUiCircularIconButton(
                icon = Icons.Rounded.Sort,
                contentDescription = "ترتيب",
                onClick = { showSortSheet = true }
            )
            Spacer(Modifier.width(8.dp))
            OneUiCircularIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "إضافة",
                tint = Color.White,
                background = com.alisalah.mind.ui.theme.OneUiBlue,
                onClick = onAddClick
            )
        }

        // One UI Pill Search Bar
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            "ابحث في كل ملاحظاتك وملفاتك وصوتياتك...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "مسح", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Collection chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OneUiChip("الكل", selectedCollectionId == null, { onSelectCollection(null) })
            collections.forEach { col ->
                OneUiChip(col.name, selectedCollectionId == col.id, { onSelectCollection(col.id) })
            }
        }

        // Source-type chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            OneUiChip("كل الأنواع", selectedSourceType == null, { onSelectSourceType(null) })
            SourceType.entries.forEach { t ->
                OneUiChip(
                    t.labelAr,
                    selectedSourceType == t,
                    { onSelectSourceType(if (selectedSourceType == t) null else t) }
                )
            }
        }

        if (pendingCount > 0) {
            OneUiCard(
                color = Color(0xFFFF8F1F).copy(alpha = 0.16f),
                corner = 20.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$pendingCount عنصر بانتظار الاستخراج أو المراجعة",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF8F1F),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    OneUiPillButton(
                        text = "معالجة",
                        leadingIcon = Icons.Rounded.Refresh,
                        accentColor = Color(0xFFFF8F1F),
                        onClick = onProcessPending
                    )
                }
            }
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (query.isNotBlank()) "لا توجد نتائج مطابقة" else "مكتبتك فارغة حالياً",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (query.isNotBlank()) "جرّب كلمة بحث أخرى أو امسح الفلاتر."
                        else "اضغط + لإضافة ملاحظة، PDF، Word، صورة، رابط، أو تسجيل صوتي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (query.isBlank()) {
                        Spacer(Modifier.height(18.dp))
                        OneUiPillButton(
                            text = "أضف أول معلومة",
                            leadingIcon = Icons.Rounded.Add,
                            onClick = onAddClick
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    val colName = collectionMap[item.collectionId]?.name ?: "عام"
                    val thumb = if (item.sourceType == SourceType.IMAGE) {
                        rememberVaultImage(item.sourceUri, maxSizePx = 220)
                    } else null

                    OneUiCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        onClick = { onItemClick(item) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            actionItem = item
                        },
                        contentPadding = PaddingValues(15.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SourceBadge(item.sourceType)
                                    if (item.status != ItemStatus.READY) {
                                        Spacer(Modifier.width(6.dp))
                                        StatusPill(item.status)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (item.isPinned) {
                                        Icon(
                                            Icons.Rounded.PushPin,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                    }
                                    Text(
                                        formatRelativeDate(item.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val preview = item.summary.ifBlank { item.content.replace('\n', ' ') }
                                    .ifBlank { item.errorMessage.orEmpty() }
                                if (preview.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            colName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    if (item.charCount > 0) {
                                        Text(
                                            "${item.charCount} حرف",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (thumb != null) {
                                Spacer(Modifier.width(12.dp))
                                Image(
                                    bitmap = thumb,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
            modifier = Modifier.weight(1f)
        )
    }
}
