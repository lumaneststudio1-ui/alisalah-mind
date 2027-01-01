package com.alisalah.mind.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType(val labelAr: String, val badgeColorHex: String) {
    NOTE("ملاحظة", "#3B82F6"),
    FAQ("سؤال وجواب", "#8B5CF6"),
    DOCUMENT("ملف", "#10B981"),
    IMAGE("صورة", "#F59E0B"),
    WEB_URL("رابط", "#06B6D4"),
    AUDIO("صوت", "#EC4899"),
    CLIPBOARD("حافظة", "#64748B"),
    CHAT_SAVE("من المحادثة", "#14B8A6")
}

enum class ItemStatus(val labelAr: String) {
    READY("جاهز"),
    PENDING_EXTRACTION("بانتظار الاستخراج"),
    PROCESSING("جارٍ التحليل..."),
    ERROR("يحتاج مراجعة")
}

enum class MessageRole {
    USER,
    ASSISTANT
}

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val iconName: String = "folder",
    val colorHex: String = "#0381FE",
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "knowledge_items",
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.SET_DEFAULT
        )
    ],
    indices = [
        Index("collectionId"),
        Index("sourceType"),
        Index("status"),
        Index("updatedAt")
    ]
)
data class KnowledgeItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "1")
    val collectionId: Long = 1L,
    val title: String,
    val content: String,
    val normalizedContent: String,
    val sourceType: SourceType = SourceType.NOTE,
    val sourceUri: String? = null,
    val originalFileName: String? = null,
    val mimeType: String? = null,
    val tags: String = "",
    val summary: String = "",
    val status: ItemStatus = ItemStatus.READY,
    val errorMessage: String? = null,
    val charCount: Int = 0,
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "knowledge_chunks",
    foreignKeys = [
        ForeignKey(
            entity = KnowledgeItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("itemId"),
        Index("collectionId")
    ]
)
data class KnowledgeChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val collectionId: Long,
    val chunkIndex: Int,
    val title: String,
    val content: String,
    val normalizedContent: String,
    val sourceType: SourceType,
    val tokenEstimate: Int,
    val embeddingBlob: ByteArray? = null,
    val embeddingModel: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KnowledgeChunkEntity) return false
        return id == other.id && itemId == other.itemId && chunkIndex == other.chunkIndex &&
            content == other.content
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + itemId.hashCode()
        result = 31 * result + chunkIndex
        return result
    }
}

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val collectionFilterId: Long? = null,
    val strictMode: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val role: MessageRole,
    val content: String,
    val sourcesJson: String = "[]",
    val providerUsed: String? = null,
    val modelUsed: String? = null,
    val isOfflineFallback: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class CitedSource(
    val index: Int,
    val itemId: Long,
    val title: String,
    val sourceType: SourceType,
    val snippet: String,
    val score: Double
)

data class VaultStats(
    val totalItems: Int = 0,
    val totalChunks: Int = 0,
    val pendingItems: Int = 0,
    val errorItems: Int = 0,
    val totalCollections: Int = 0,
    val totalSessions: Int = 0,
    val totalChars: Long = 0
)

@Entity(
    tableName = "person_profiles",
    indices = [Index("name"), Index("phone"), Index("lastContactedAt")]
)
data class PersonProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val relationship: String = "",
    val preferredTone: String = "",
    val notes: String = "",
    val styleSamples: String = "",
    val channel: String = "",
    val interactionCount: Int = 0,
    val lastMessagePreview: String = "",
    val lastContactedAt: Long = 0L,
    val autoCreated: Boolean = false
)

@Entity(
    tableName = "captured_events",
    indices = [Index("packageName"), Index("senderName"), Index("timestamp")]
)
data class CapturedEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val senderName: String,
    val messageText: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "file_catalog",
    indices = [Index("normalizedName"), Index("ext"), Index("modifiedEpochMs")]
)
data class FileCatalogEntity(
    @PrimaryKey val path: String,
    val name: String,
    val normalizedName: String,
    val ext: String,
    val parentDir: String,
    val sizeBytes: Long,
    val modifiedEpochMs: Long
)
