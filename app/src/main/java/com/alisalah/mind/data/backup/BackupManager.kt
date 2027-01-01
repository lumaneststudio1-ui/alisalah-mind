package com.alisalah.mind.data.backup

import android.content.Context
import android.net.Uri
import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.ChatSessionEntity
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.local.MessageRole
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.TextChunker
import com.alisalah.mind.data.local.KnowledgeChunkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupSummary(
    val collections: Int,
    val items: Int,
    val sessions: Int,
    val messages: Int
)

object BackupManager {
    private const val BACKUP_JSON_ENTRY = "alisalah_mind_backup.json"
    private const val BACKUP_VERSION = 1

    suspend fun exportToUri(context: Context, dao: MindDao, targetUri: Uri): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val collections = dao.getAllCollections()
                val items = dao.getAllItems()
                val sessions = dao.getAllSessions()
                val messages = dao.getAllMessages()

                val root = JSONObject().apply {
                    put("version", BACKUP_VERSION)
                    put("exportedAt", System.currentTimeMillis())
                    put("collections", JSONArray().apply {
                        collections.forEach { c ->
                            put(JSONObject().apply {
                                put("id", c.id)
                                put("name", c.name)
                                put("description", c.description)
                                put("iconName", c.iconName)
                                put("colorHex", c.colorHex)
                                put("isDefault", c.isDefault)
                                put("createdAt", c.createdAt)
                            })
                        }
                    })
                    put("items", JSONArray().apply {
                        items.forEach { item ->
                            put(JSONObject().apply {
                                put("id", item.id)
                                put("collectionId", item.collectionId)
                                put("title", item.title)
                                put("content", item.content)
                                put("sourceType", item.sourceType.name)
                                put("sourceUri", item.sourceUri ?: JSONObject.NULL)
                                put("originalFileName", item.originalFileName ?: JSONObject.NULL)
                                put("mimeType", item.mimeType ?: JSONObject.NULL)
                                put("tags", item.tags)
                                put("summary", item.summary)
                                put("status", item.status.name)
                                put("isPinned", item.isPinned)
                                put("createdAt", item.createdAt)
                                put("updatedAt", item.updatedAt)
                            })
                        }
                    })
                    put("sessions", JSONArray().apply {
                        sessions.forEach { s ->
                            put(JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("collectionFilterId", s.collectionFilterId ?: JSONObject.NULL)
                                put("strictMode", s.strictMode)
                                put("createdAt", s.createdAt)
                                put("updatedAt", s.updatedAt)
                            })
                        }
                    })
                    put("messages", JSONArray().apply {
                        messages.forEach { m ->
                            put(JSONObject().apply {
                                put("id", m.id)
                                put("sessionId", m.sessionId)
                                put("role", m.role.name)
                                put("content", m.content)
                                put("sourcesJson", m.sourcesJson)
                                put("providerUsed", m.providerUsed ?: JSONObject.NULL)
                                put("modelUsed", m.modelUsed ?: JSONObject.NULL)
                                put("isOfflineFallback", m.isOfflineFallback)
                                put("createdAt", m.createdAt)
                            })
                        }
                    })
                }

                context.contentResolver.openOutputStream(targetUri)?.use { os ->
                    ZipOutputStream(os).use { zos ->
                        zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
                        zos.write(root.toString().toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                } ?: throw IllegalStateException("تعذر الكتابة إلى الملف المختار")

                BackupSummary(collections.size, items.size, sessions.size, messages.size)
            }
        }

    suspend fun importFromUri(context: Context, dao: MindDao, sourceUri: Uri): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                var jsonText: String? = null
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    ZipInputStream(input).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (entry.name == BACKUP_JSON_ENTRY || entry.name.endsWith(".json")) {
                                jsonText = zis.readBytes().toString(Charsets.UTF_8)
                                break
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: throw IllegalStateException("تعذر قراءة ملف النسخة الاحتياطية")

                val root = JSONObject(jsonText ?: throw IllegalStateException("الملف لا يحتوي على بيانات صالحة"))

                val collectionsArr = root.optJSONArray("collections") ?: JSONArray()
                val itemsArr = root.optJSONArray("items") ?: JSONArray()
                val sessionsArr = root.optJSONArray("sessions") ?: JSONArray()
                val messagesArr = root.optJSONArray("messages") ?: JSONArray()

                // Merge collections safely (map old ID -> new ID)
                val existingCollections = dao.getAllCollections().associateBy { it.name.trim() }.toMutableMap()
                val collectionIdMap = HashMap<Long, Long>()
                var importedCollections = 0

                for (i in 0 until collectionsArr.length()) {
                    val o = collectionsArr.optJSONObject(i) ?: continue
                    val oldId = o.optLong("id", 0L)
                    val name = o.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    val existing = existingCollections[name]
                    if (existing != null) {
                        collectionIdMap[oldId] = existing.id
                    } else {
                        val newId = dao.insertCollection(
                            CollectionEntity(
                                name = name,
                                description = o.optString("description", ""),
                                iconName = o.optString("iconName", "folder"),
                                colorHex = o.optString("colorHex", "#0381FE"),
                                isDefault = false,
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        collectionIdMap[oldId] = newId
                        existingCollections[name] = CollectionEntity(id = newId, name = name)
                        importedCollections++
                    }
                }

                // Import items (skip exact duplicate title+content)
                val existingKeys = dao.getAllItems().map { "${it.title.trim()}|${it.content.take(120).trim()}" }.toMutableSet()
                var importedItems = 0
                for (i in 0 until itemsArr.length()) {
                    val o = itemsArr.optJSONObject(i) ?: continue
                    val title = o.optString("title", "معلومة")
                    val content = o.optString("content", "")
                    val key = "${title.trim()}|${content.take(120).trim()}"
                    if (key in existingKeys) continue
                    val oldCol = o.optLong("collectionId", 1L)
                    val colId = collectionIdMap[oldCol] ?: 1L
                    val sourceType = SourceType.entries.firstOrNull {
                        it.name == o.optString("sourceType", SourceType.NOTE.name)
                    } ?: SourceType.NOTE
                    val status = ItemStatus.entries.firstOrNull {
                        it.name == o.optString("status", ItemStatus.READY.name)
                    } ?: ItemStatus.READY
                    val finalStatus = if (status == ItemStatus.PROCESSING) ItemStatus.PENDING_EXTRACTION else status
                    val norm = ArabicTextNormalizer.normalize("$title\n$content")
                    val newItemId = dao.insertItem(
                        KnowledgeItemEntity(
                            collectionId = colId,
                            title = title,
                            content = content,
                            normalizedContent = norm,
                            sourceType = sourceType,
                            sourceUri = o.optString("sourceUri", "").takeIf { it.isNotBlank() && it != "null" },
                            originalFileName = o.optString("originalFileName", "").takeIf { it.isNotBlank() && it != "null" },
                            mimeType = o.optString("mimeType", "").takeIf { it.isNotBlank() && it != "null" },
                            tags = o.optString("tags", ""),
                            summary = o.optString("summary", ""),
                            status = finalStatus,
                            charCount = content.length,
                            isPinned = o.optBoolean("isPinned", false),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                    if (finalStatus == ItemStatus.READY && content.isNotBlank()) {
                        val drafts = TextChunker.chunk(content)
                        dao.insertChunks(drafts.map { d ->
                            KnowledgeChunkEntity(
                                itemId = newItemId,
                                collectionId = colId,
                                chunkIndex = d.index,
                                title = title,
                                content = d.content,
                                normalizedContent = d.normalizedContent,
                                sourceType = sourceType,
                                tokenEstimate = d.tokenEstimate
                            )
                        })
                    }
                    existingKeys.add(key)
                    importedItems++
                }

                // Import chat sessions & messages
                val sessionIdMap = HashMap<Long, Long>()
                var importedSessions = 0
                for (i in 0 until sessionsArr.length()) {
                    val o = sessionsArr.optJSONObject(i) ?: continue
                    val oldId = o.optLong("id", 0L)
                    val colFilter = if (o.isNull("collectionFilterId")) null
                    else collectionIdMap[o.optLong("collectionFilterId", 0L)]
                    val newId = dao.insertSession(
                        ChatSessionEntity(
                            title = o.optString("title", "محادثة مستعادة"),
                            collectionFilterId = colFilter,
                            strictMode = o.optBoolean("strictMode", true),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                    sessionIdMap[oldId] = newId
                    importedSessions++
                }

                var importedMessages = 0
                for (i in 0 until messagesArr.length()) {
                    val o = messagesArr.optJSONObject(i) ?: continue
                    val oldSession = o.optLong("sessionId", 0L)
                    val newSession = sessionIdMap[oldSession] ?: continue
                    val role = MessageRole.entries.firstOrNull {
                        it.name == o.optString("role", MessageRole.USER.name)
                    } ?: MessageRole.USER
                    dao.insertMessage(
                        ChatMessageEntity(
                            sessionId = newSession,
                            role = role,
                            content = o.optString("content", ""),
                            sourcesJson = o.optString("sourcesJson", "[]"),
                            providerUsed = o.optString("providerUsed", "").takeIf { it.isNotBlank() && it != "null" },
                            modelUsed = o.optString("modelUsed", "").takeIf { it.isNotBlank() && it != "null" },
                            isOfflineFallback = o.optBoolean("isOfflineFallback", false),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    importedMessages++
                }

                BackupSummary(importedCollections, importedItems, importedSessions, importedMessages)
            }
        }
}
