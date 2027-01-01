package com.alisalah.mind.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.ui.components.collectionIcon
import com.alisalah.mind.ui.components.parseHexColor

private val COLLECTION_COLORS = listOf(
    "#0381FE", "#8B5CF6", "#10B981", "#F59E0B", "#EC4899", "#06B6D4", "#EF4444", "#64748B"
)

@Composable
fun CollectionsScreen(
    collections: List<CollectionEntity>,
    allItems: List<KnowledgeItemEntity>,
    onCreateCollection: (name: String, description: String, colorHex: String) -> Unit,
    onUpdateCollection: (CollectionEntity) -> Unit,
    onDeleteCollection: (CollectionEntity) -> Unit,
    onOpenInLibrary: (Long) -> Unit,
    onAskInChat: (Long) -> Unit
) {
    var editing by remember { mutableStateOf<CollectionEntity?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CollectionEntity?>(null) }

    val counts = allItems.groupingBy { it.collectionId }.eachCount()

    if (showCreate || editing != null) {
        val target = editing
        var name by remember(target?.id) { mutableStateOf(target?.name.orEmpty()) }
        var desc by remember(target?.id) { mutableStateOf(target?.description.orEmpty()) }
        var colorHex by remember(target?.id) { mutableStateOf(target?.colorHex ?: COLLECTION_COLORS.first()) }

        AlertDialog(
            onDismissRequest = {
                showCreate = false
                editing = null
            },
            title = { Text(if (target == null) "قسم جديد" else "تعديل القسم") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("اسم القسم") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("وصف مختصر (اختياري)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("اللون:", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        COLLECTION_COLORS.forEach { hex ->
                            val c = parseHexColor(hex)
                            val selected = hex.equals(colorHex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .then(
                                        if (selected) Modifier.border(2.5.dp, Color.White, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (target == null) onCreateCollection(name, desc, colorHex)
                        else onUpdateCollection(target.copy(name = name.trim(), description = desc.trim(), colorHex = colorHex))
                        showCreate = false
                        editing = null
                    },
                    enabled = name.isNotBlank()
                ) {
                    Text("حفظ")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreate = false
                    editing = null
                }) { Text("إلغاء") }
            }
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("حذف قسم «${target.name}»؟") },
            text = { Text("لن تُحذف معلوماتك؛ سيتم نقل جميع العناصر الموجودة بداخله تلقائياً إلى قسم «عام».") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCollection(target)
                    deleting = null
                }) {
                    Text("حذف", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("إلغاء") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("الأقسام", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "نظّم معلوماتك واسأل الذكاء داخل قسم محدد فقط",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { showCreate = true },
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("جديد")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(collections, key = { it.id }) { col ->
                val tint = parseHexColor(col.colorHex)
                val itemCount = counts[col.id] ?: 0
                Surface(
                    onClick = { onOpenInLibrary(col.id) },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(tint.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = collectionIcon(col.iconName),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(col.name, style = MaterialTheme.typography.titleMedium)
                            if (col.description.isNotBlank()) {
                                Text(
                                    col.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "$itemCount عنصر",
                                style = MaterialTheme.typography.labelSmall,
                                color = tint
                            )
                        }
                        IconButton(onClick = { onAskInChat(col.id) }) {
                            Icon(
                                Icons.Rounded.ChatBubbleOutline,
                                contentDescription = "اسأل في هذا القسم",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { editing = col }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "تعديل")
                        }
                        if (!col.isDefault && col.id != 1L) {
                            IconButton(onClick = { deleting = col }) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
