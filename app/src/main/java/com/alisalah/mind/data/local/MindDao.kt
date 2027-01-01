package com.alisalah.mind.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MindDao {
    // --- Collections ---
    @Query("SELECT * FROM collections ORDER BY isDefault DESC, createdAt ASC")
    fun observeCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY isDefault DESC, createdAt ASC")
    suspend fun getAllCollections(): List<CollectionEntity>

    @Query("SELECT * FROM collections WHERE id = :id LIMIT 1")
    suspend fun getCollectionById(id: Long): CollectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCollection(collection: CollectionEntity): Long

    @Update
    suspend fun updateCollection(collection: CollectionEntity)

    @Delete
    suspend fun deleteCollection(collection: CollectionEntity)

    // --- Knowledge Items ---
    @Query("SELECT * FROM knowledge_items ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAllItems(): Flow<List<KnowledgeItemEntity>>

    @Query("SELECT * FROM knowledge_items ORDER BY isPinned DESC, updatedAt DESC")
    suspend fun getAllItems(): List<KnowledgeItemEntity>

    @Query("SELECT * FROM knowledge_items WHERE id = :id LIMIT 1")
    suspend fun getItemById(id: Long): KnowledgeItemEntity?

    @Query("SELECT * FROM knowledge_items WHERE status IN ('PENDING_EXTRACTION', 'ERROR') ORDER BY createdAt ASC")
    suspend fun getPendingOrErrorItems(): List<KnowledgeItemEntity>

    @Query("SELECT COUNT(*) FROM knowledge_items WHERE collectionId = :collectionId")
    suspend fun countItemsInCollection(collectionId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: KnowledgeItemEntity): Long

    @Update
    suspend fun updateItem(item: KnowledgeItemEntity)

    @Query("UPDATE knowledge_items SET collectionId = :targetCollectionId WHERE collectionId = :sourceCollectionId")
    suspend fun reassignCollection(sourceCollectionId: Long, targetCollectionId: Long)

    @Delete
    suspend fun deleteItem(item: KnowledgeItemEntity)

    // --- Chunks ---
    @Query("SELECT * FROM knowledge_chunks")
    suspend fun getAllChunks(): List<KnowledgeChunkEntity>

    @Query("SELECT * FROM knowledge_chunks WHERE collectionId = :collectionId")
    suspend fun getChunksByCollection(collectionId: Long): List<KnowledgeChunkEntity>

    @Query("SELECT COUNT(*) FROM knowledge_chunks")
    fun observeChunkCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM knowledge_chunks WHERE embeddingModel = :model AND embeddingBlob IS NOT NULL")
    fun observeEmbeddedChunkCount(model: String): Flow<Int>

    @Query("SELECT * FROM knowledge_chunks WHERE embeddingModel IS NULL OR embeddingModel != :model OR embeddingBlob IS NULL")
    suspend fun getUnembeddedChunks(model: String): List<KnowledgeChunkEntity>

    @Query("UPDATE knowledge_chunks SET embeddingBlob = :blob, embeddingModel = :model WHERE id = :chunkId")
    suspend fun updateChunkEmbedding(chunkId: Long, blob: ByteArray, model: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<KnowledgeChunkEntity>)

    @Query("DELETE FROM knowledge_chunks WHERE itemId = :itemId")
    suspend fun deleteChunksForItem(itemId: Long)

    @Query("UPDATE knowledge_chunks SET collectionId = :targetCollectionId WHERE collectionId = :sourceCollectionId")
    suspend fun reassignChunksCollection(sourceCollectionId: Long, targetCollectionId: Long)

    // --- Chat Sessions ---
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    suspend fun getAllSessions(): List<ChatSessionEntity>

    @Query("SELECT * FROM chat_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): ChatSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ChatSessionEntity): Long

    @Update
    suspend fun updateSession(session: ChatSessionEntity)

    @Delete
    suspend fun deleteSession(session: ChatSessionEntity)

    // --- Chat Messages ---
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun getMessages(sessionId: Long): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages ORDER BY createdAt ASC, id ASC")
    suspend fun getAllMessages(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSessionMessages(sessionId: Long)

    @Query("DELETE FROM chat_messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: Long)

    // --- Backup Reset ---
    @Query("DELETE FROM chat_messages")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM chat_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM knowledge_chunks")
    suspend fun deleteAllChunks()

    @Query("DELETE FROM knowledge_items")
    suspend fun deleteAllItems()

    @Query("DELETE FROM collections")
    suspend fun deleteAllCollections()

    // --- Person Profiles (Niko) ---
    @Query("SELECT * FROM person_profiles ORDER BY interactionCount DESC, lastContactedAt DESC, name ASC")
    fun observePeople(): Flow<List<PersonProfileEntity>>

    @Query("SELECT * FROM person_profiles ORDER BY interactionCount DESC, lastContactedAt DESC, name ASC")
    suspend fun getAllPeople(): List<PersonProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPerson(person: PersonProfileEntity): Long

    @Update
    suspend fun updatePerson(person: PersonProfileEntity)

    @Delete
    suspend fun deletePerson(person: PersonProfileEntity)

    // --- Captured Notification Events (Niko) ---
    @Query("SELECT * FROM captured_events ORDER BY timestamp DESC LIMIT 120")
    fun observeRecentEvents(): Flow<List<CapturedEventEntity>>

    @Query("SELECT * FROM captured_events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentEvents(limit: Int = 60): List<CapturedEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCapturedEvent(event: CapturedEventEntity): Long

    @Query("DELETE FROM captured_events WHERE id NOT IN (SELECT id FROM captured_events ORDER BY timestamp DESC LIMIT :keepLimit)")
    suspend fun trimCapturedEvents(keepLimit: Int = 300)

    @Query("DELETE FROM captured_events")
    suspend fun clearCapturedEvents()

    // --- Full Storage File Catalog (Metadata only, safe & instant) ---
    @Query("SELECT COUNT(*) FROM file_catalog")
    fun observeFileCatalogCount(): Flow<Int>

    @Query("SELECT * FROM file_catalog ORDER BY modifiedEpochMs DESC LIMIT :limit")
    suspend fun getRecentCatalogFiles(limit: Int = 20): List<FileCatalogEntity>

    @Query("SELECT * FROM file_catalog ORDER BY sizeBytes DESC LIMIT :limit")
    suspend fun getLargestCatalogFiles(limit: Int = 20): List<FileCatalogEntity>

    @Query("SELECT * FROM file_catalog")
    suspend fun getAllCatalogFiles(): List<FileCatalogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCatalogFiles(files: List<FileCatalogEntity>)

    @Query("DELETE FROM file_catalog")
    suspend fun clearFileCatalog()
}
