package com.alisalah.mind.data.repository

import android.content.Context
import android.net.Uri
import com.alisalah.mind.data.ai.AiAnswerRequest
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.AiProviderFactory
import com.alisalah.mind.data.ai.AttachmentKind
import com.alisalah.mind.data.ai.GeminiEmbeddingClient
import com.alisalah.mind.data.ai.GeminiProvider
import com.alisalah.mind.data.ai.InlineAttachment
import com.alisalah.mind.data.agent.AgentToolExecutor
import com.alisalah.mind.data.agent.AgentToolRegistry
import com.alisalah.mind.data.agent.AppIntegrationHelper
import com.alisalah.mind.data.agent.DeviceControlHelper
import com.alisalah.mind.data.agent.MindAccessibilityService
import com.alisalah.mind.data.local.ProviderType
import com.alisalah.mind.data.mcp.McpJsonCodec
import com.alisalah.mind.data.local.CitedSource
import com.alisalah.mind.data.ingest.FileIngestHelper
import com.alisalah.mind.data.ingest.WebArticleExtractor
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.ChatSessionEntity
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.KnowledgeChunkEntity
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.local.MessageRole
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.local.CapturedEventEntity
import com.alisalah.mind.data.local.FileCatalogEntity
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.niko.DeviceContextImporter
import com.alisalah.mind.data.niko.FileCatalogSearcher
import com.alisalah.mind.data.niko.NikoContextBuilder
import com.alisalah.mind.data.niko.RootBridge
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.KnowledgeOrganizer
import com.alisalah.mind.data.rag.LocalRetriever
import com.alisalah.mind.data.rag.RagPromptBuilder
import com.alisalah.mind.data.rag.RetrievedChunk
import com.alisalah.mind.data.rag.SemanticVectorMath
import com.alisalah.mind.data.rag.TextChunker
import com.alisalah.mind.data.rag.VaultOrganizationPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

data class SmartSaveResult(
    val itemId: Long,
    val statusMessageAr: String,
    val wasDuplicate: Boolean = false
)

data class InlineAttachmentPreview(
    val id: String,
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val kind: AttachmentKind,
    val sizeBytes: Long
)

class MindRepository(
    private val context: Context,
    private val dao: MindDao
) {
    val collectionsFlow: Flow<List<CollectionEntity>> = dao.observeCollections()
    val itemsFlow: Flow<List<KnowledgeItemEntity>> = dao.observeAllItems()
    val sessionsFlow: Flow<List<ChatSessionEntity>> = dao.observeSessions()
    val chunkCountFlow: Flow<Int> = dao.observeChunkCount()
    val embeddedChunkCountFlow: Flow<Int> =
        dao.observeEmbeddedChunkCount(SemanticVectorMath.EMBEDDING_STORAGE_KEY)
    val peopleFlow: Flow<List<PersonProfileEntity>> = dao.observePeople()
    val recentEventsFlow: Flow<List<CapturedEventEntity>> = dao.observeRecentEvents()
    val fileCatalogCountFlow: Flow<Int> = dao.observeFileCatalogCount()

    suspend fun indexFullStorageCatalog(rootDir: String = "/storage/emulated/0"): Result<Int> =
        withContext(Dispatchers.IO) {
            RootBridge.scanFullStorageCatalog(rootDir).map { files ->
                dao.clearFileCatalog()
                files.chunked(400).forEach { batch ->
                    dao.insertCatalogFiles(batch)
                }
                files.size
            }
        }

    suspend fun searchFileCatalog(query: String, limit: Int = 25): List<FileCatalogEntity> =
        withContext(Dispatchers.IO) {
            val all = dao.getAllCatalogFiles()
            FileCatalogSearcher.search(query, all, limit = limit)
        }

    suspend fun indexMissingEmbeddings(
        settings: AppSettingsState,
        maxChunks: Int = Int.MAX_VALUE
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (settings.geminiApiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("أضف مفتاح Gemini API أولاً لتشغيل البحث الدلالي"))
        }
        if (!FileIngestHelper.isOnline(context)) {
            return@withContext Result.failure(IllegalStateException("لا يوجد اتصال بالإنترنت حالياً"))
        }
        val missing = dao.getUnembeddedChunks(SemanticVectorMath.EMBEDDING_STORAGE_KEY).take(maxChunks)
        if (missing.isEmpty()) return@withContext Result.success(0)

        var indexed = 0
        for (batch in missing.chunked(GeminiEmbeddingClient.MAX_BATCH_SIZE)) {
            val docs = batch.map { c -> c.title to "${c.title}\n${c.content}" }
            when (val res = GeminiEmbeddingClient.embedDocumentsBatch(settings.geminiApiKey, docs)) {
                is AiOutcome.Error -> {
                    return@withContext if (indexed > 0) Result.success(indexed)
                    else Result.failure(IllegalStateException(res.messageAr))
                }
                is AiOutcome.Success -> {
                    res.value.forEachIndexed { i, vec ->
                        val blob = SemanticVectorMath.encodeFloatsLittleEndian(vec)
                        dao.updateChunkEmbedding(batch[i].id, blob, SemanticVectorMath.EMBEDDING_STORAGE_KEY)
                        indexed++
                    }
                }
            }
        }
        Result.success(indexed)
    }

    // --- Niko People & Device Context ---
    suspend fun savePerson(person: PersonProfileEntity): Long = withContext(Dispatchers.IO) {
        if (person.id == 0L) dao.insertPerson(person)
        else {
            dao.updatePerson(person)
            person.id
        }
    }

    suspend fun deletePerson(person: PersonProfileEntity) = withContext(Dispatchers.IO) {
        dao.deletePerson(person)
    }

    suspend fun clearCapturedEvents() = withContext(Dispatchers.IO) {
        dao.clearCapturedEvents()
    }

    suspend fun syncContacts(): Result<Int> = DeviceContextImporter.importContacts(context, dao)

    suspend fun syncCallLog(): Result<Int> = DeviceContextImporter.importCallLogStats(context, dao)

    suspend fun syncSmsToKnowledge(collectionId: Long = 2L, allowRootFallback: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        DeviceContextImporter.readSafeSmsSummary(context, allowRootFallback = allowRootFallback).map { (count, summary) ->
            val existing = dao.getAllItems().firstOrNull { it.title == "ملخص الرسائل النصية (SMS)" }
            if (existing != null) {
                updateItem(existing.copy(content = summary, collectionId = collectionId))
            } else {
                addTextKnowledge(
                    title = "ملخص الرسائل النصية (SMS)",
                    content = summary,
                    collectionId = collectionId,
                    sourceType = SourceType.NOTE,
                    tags = "sms,رسائل,يزن"
                )
            }
            count
        }
    }

    suspend fun syncCalendarToKnowledge(collectionId: Long = 2L): Result<Int> = withContext(Dispatchers.IO) {
        DeviceContextImporter.readUpcomingCalendarSummary(context).map { (count, summary) ->
            val existing = dao.getAllItems().firstOrNull { it.title == "مواعيدي القادمة في التقويم" }
            if (existing != null) {
                updateItem(existing.copy(content = summary, collectionId = collectionId))
            } else {
                addTextKnowledge(
                    title = "مواعيدي القادمة في التقويم",
                    content = summary,
                    collectionId = collectionId,
                    sourceType = SourceType.NOTE,
                    tags = "تقويم,مواعيد,يزن"
                )
            }
            count
        }
    }

    suspend fun scanRootFolderToKnowledge(folderPath: String, collectionId: Long = 1L): Result<Int> =
        withContext(Dispatchers.IO) {
            RootBridge.scanSafeTextFiles(folderPath).map { files ->
                var added = 0
                val existingPaths = dao.getAllItems().mapNotNull { it.sourceUri }.toSet()
                for (entry in files) {
                    if (entry.path in existingPaths) continue
                    addTextKnowledge(
                        title = entry.name.substringBeforeLast('.').ifBlank { entry.name },
                        content = entry.content,
                        collectionId = collectionId,
                        sourceType = SourceType.DOCUMENT,
                        tags = "روت,ملف",
                        sourceUri = entry.path
                    )
                    added++
                }
                added
            }
        }

    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>> = dao.observeMessages(sessionId)

    suspend fun getItemById(id: Long): KnowledgeItemEntity? = withContext(Dispatchers.IO) {
        dao.getItemById(id)
    }

    // --- Collections ---
    suspend fun createCollection(name: String, description: String, colorHex: String): Long =
        withContext(Dispatchers.IO) {
            dao.insertCollection(
                CollectionEntity(
                    name = name.trim(),
                    description = description.trim(),
                    colorHex = colorHex,
                    iconName = "folder"
                )
            )
        }

    suspend fun updateCollection(collection: CollectionEntity) = withContext(Dispatchers.IO) {
        dao.updateCollection(collection)
    }

    suspend fun deleteCollection(collection: CollectionEntity) = withContext(Dispatchers.IO) {
        if (collection.isDefault || collection.id == 1L) return@withContext
        dao.reassignCollection(sourceCollectionId = collection.id, targetCollectionId = 1L)
        dao.reassignChunksCollection(sourceCollectionId = collection.id, targetCollectionId = 1L)
        dao.deleteCollection(collection)
    }

    // --- Direct Knowledge Creation / Editing ---
    suspend fun addTextKnowledgeSmart(
        title: String,
        content: String,
        collectionId: Long,
        sourceType: SourceType = SourceType.NOTE,
        tags: String = "",
        sourceUri: String? = null,
        autoOrganize: Boolean = true,
        allowAutoCategorize: Boolean = true
    ): SmartSaveResult = withContext(Dispatchers.IO) {
        val cleanContent = content.trim()
        val cleanTitle = title.trim().ifBlank {
            cleanContent.lineSequence().firstOrNull()?.take(50)?.ifBlank { "ملاحظة جديدة" } ?: "ملاحظة جديدة"
        }
        val collections = dao.getAllCollections()

        if (autoOrganize) {
            val existingItems = dao.getAllItems()
            val dupMatch = KnowledgeOrganizer.findDuplicateMatchForNewText(cleanTitle, cleanContent, existingItems)
            if (dupMatch != null) {
                val (existing, kind) = dupMatch
                val incomingDraft = existing.copy(
                    title = cleanTitle,
                    content = cleanContent,
                    tags = tags.trim(),
                    collectionId = collectionId,
                    updatedAt = System.currentTimeMillis()
                )
                val (keep, drop) = if (cleanContent.length > existing.content.length && !existing.isPinned) {
                    incomingDraft.copy(id = existing.id, isPinned = existing.isPinned) to existing
                } else {
                    existing to incomingDraft
                }
                val merged = KnowledgeOrganizer.mergeItems(keep, drop)
                if (merged.content != existing.content || merged.tags != existing.tags || merged.collectionId != existing.collectionId) {
                    updateItem(merged)
                }
                val msg = if (kind == com.alisalah.mind.data.rag.DuplicateKind.EXACT) {
                    "هذه المعلومة موجودة مسبقاً — لم يتم تكرارها ✓"
                } else {
                    "تم دمج المعلومة مع «${existing.title}» لمنع التكرار ✓"
                }
                return@withContext SmartSaveResult(existing.id, msg, wasDuplicate = true)
            }
        }

        val finalColId = if (autoOrganize && allowAutoCategorize && collectionId == 1L) {
            KnowledgeOrganizer.classifyCollectionId(cleanTitle, cleanContent, tags, collections, fallbackCollectionId = 1L)
        } else collectionId

        val itemId = addTextKnowledge(cleanTitle, cleanContent, finalColId, sourceType, tags, sourceUri)
        val colName = collections.firstOrNull { it.id == finalColId }?.name
        val msg = if (finalColId != collectionId && !colName.isNullOrBlank()) {
            "تم الحفظ والفرز تلقائياً في «$colName» ✓"
        } else {
            "تمت الإضافة والفهرسة بنجاح ✓"
        }
        SmartSaveResult(itemId, msg, wasDuplicate = false)
    }

    suspend fun analyzeVaultOrganization(): VaultOrganizationPlan = withContext(Dispatchers.IO) {
        val items = dao.getAllItems()
        val collections = dao.getAllCollections()
        val chunks = dao.getAllChunks()
        val itemEmbeddings = HashMap<Long, FloatArray>()
        for (c in chunks) {
            if (c.embeddingModel == SemanticVectorMath.EMBEDDING_STORAGE_KEY &&
                c.embeddingBlob != null &&
                !itemEmbeddings.containsKey(c.itemId)
            ) {
                SemanticVectorMath.decodeFloatsLittleEndian(c.embeddingBlob)?.let { vec ->
                    itemEmbeddings[c.itemId] = vec
                }
            }
        }
        KnowledgeOrganizer.buildOrganizationPlan(items, collections, itemEmbeddings)
    }

    suspend fun applyVaultOrganizationPlan(plan: VaultOrganizationPlan): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            var mergedCount = 0
            val droppedIds = HashSet<Long>()
            for (dup in plan.duplicates) {
                if (dup.drop.id in droppedIds) continue
                val keepNow = dao.getItemById(dup.keep.id) ?: continue
                val dropNow = dao.getItemById(dup.drop.id) ?: continue
                val merged = KnowledgeOrganizer.mergeItems(keepNow, dropNow)
                updateItem(merged)
                deleteItem(dropNow)
                droppedIds.add(dropNow.id)
                mergedCount++
            }
            var movedCount = 0
            for (move in plan.categoryMoves) {
                if (move.item.id in droppedIds) continue
                val current = dao.getItemById(move.item.id) ?: continue
                if (current.collectionId != move.targetCollectionId) {
                    updateItem(current.copy(collectionId = move.targetCollectionId))
                    movedCount++
                }
            }
            mergedCount to movedCount
        }

    suspend fun runAiAutoOrganize(settings: AppSettingsState): Result<Int> =
        withContext(Dispatchers.IO) {
            if (!settings.hasActiveCredentials) {
                return@withContext Result.failure(IllegalStateException("أضف مفتاح API أولاً من الإعدادات"))
            }
            if (!FileIngestHelper.isOnline(context)) {
                return@withContext Result.failure(IllegalStateException("لا يوجد اتصال بالإنترنت حالياً"))
            }
            val collections = dao.getAllCollections()
            val items = dao.getAllItems().filter { it.content.isNotBlank() }.take(40)
            if (items.isEmpty()) return@withContext Result.success(0)

            val colsText = collections.joinToString("\n") { "- id=${it.id}: ${it.name} (${it.description})" }
            val itemsText = items.joinToString("\n") {
                "- itemId=${it.id} | currentCol=${it.collectionId} | title=${it.title.take(60)} | snippet=${it.content.replace('\n', ' ').take(180)}"
            }
            val prompt = buildString {
                append("صنّف العناصر التالية في أنسب قسم من قائمة الأقسام، وحسّن العنوان فقط إن كان مبهماً، واقترح 2-4 وسوم عربية مختصرة مفصولة بفاصلة.\n")
                append("لا تخترع معرّفات أقسام غير موجودة.\n\n")
                append("الأقسام المتاحة:\n$colsText\n\n")
                append("العناصر:\n$itemsText\n\n")
                append("أعد JSON فقط كمصفوفة بهذا الشكل:\n")
                append("[{\"itemId\":1,\"collectionId\":2,\"title\":\"عنوان واضح\",\"tags\":\"وسم1,وسم2\"}]")
            }
            val provider = AiProviderFactory.createActive(settings)
            when (val res = provider.generateAnswer(AiAnswerRequest("أنت نظام أرشفة وترتيب معرفة دقيق. أعد JSON صالح فقط بدون شرح.", prompt))) {
                is AiOutcome.Error -> Result.failure(IllegalStateException(res.messageAr))
                is AiOutcome.Success -> {
                    val decisions = KnowledgeOrganizer.parseAiOrganizationJson(
                        res.value,
                        collections.map { it.id }.toSet()
                    )
                    var updated = 0
                    for (d in decisions) {
                        val existing = dao.getItemById(d.itemId) ?: continue
                        val newCol = d.collectionId ?: existing.collectionId
                        val newTitle = if (existing.title.length < 10 && !d.suggestedTitle.isNullOrBlank()) {
                            d.suggestedTitle
                        } else existing.title
                        val mergedTags = (existing.tags.split(',', '،') + (d.suggestedTags.orEmpty().split(',', '،')))
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinctBy { ArabicTextNormalizer.normalize(it) }
                            .joinToString(", ")
                        if (newCol != existing.collectionId || newTitle != existing.title || mergedTags != existing.tags) {
                            updateItem(existing.copy(collectionId = newCol, title = newTitle, tags = mergedTags))
                            updated++
                        }
                    }
                    Result.success(updated)
                }
            }
        }

    suspend fun addTextKnowledge(
        title: String,
        content: String,
        collectionId: Long,
        sourceType: SourceType = SourceType.NOTE,
        tags: String = "",
        sourceUri: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank {
            content.trim().lineSequence().firstOrNull()?.take(50)?.ifBlank { "ملاحظة جديدة" } ?: "ملاحظة جديدة"
        }
        val cleanContent = content.trim()
        val norm = ArabicTextNormalizer.normalize("$cleanTitle\n$cleanContent\n$tags")
        val now = System.currentTimeMillis()
        val itemId = dao.insertItem(
            KnowledgeItemEntity(
                collectionId = collectionId,
                title = cleanTitle,
                content = cleanContent,
                normalizedContent = norm,
                sourceType = sourceType,
                sourceUri = sourceUri,
                tags = tags.trim(),
                summary = cleanContent.replace('\n', ' ').take(140),
                status = ItemStatus.READY,
                charCount = cleanContent.length,
                createdAt = now,
                updatedAt = now
            )
        )
        reindexItemChunks(itemId, collectionId, cleanTitle, cleanContent, sourceType)
        itemId
    }

    suspend fun updateItem(item: KnowledgeItemEntity) = withContext(Dispatchers.IO) {
        val norm = ArabicTextNormalizer.normalize("${item.title}\n${item.content}\n${item.tags}")
        val updated = item.copy(
            normalizedContent = norm,
            summary = if (item.summary.isBlank()) item.content.replace('\n', ' ').take(140) else item.summary,
            charCount = item.content.length,
            status = if (item.content.isNotBlank() && item.status != ItemStatus.PROCESSING) ItemStatus.READY else item.status,
            errorMessage = if (item.content.isNotBlank()) null else item.errorMessage,
            updatedAt = System.currentTimeMillis()
        )
        dao.updateItem(updated)
        if (updated.status == ItemStatus.READY && updated.content.isNotBlank()) {
            reindexItemChunks(updated.id, updated.collectionId, updated.title, updated.content, updated.sourceType)
        } else {
            dao.deleteChunksForItem(updated.id)
        }
    }

    suspend fun deleteItem(item: KnowledgeItemEntity) = withContext(Dispatchers.IO) {
        dao.deleteChunksForItem(item.id)
        dao.deleteItem(item)
        item.sourceUri?.let { path ->
            if (path.startsWith(context.filesDir.absolutePath)) {
                runCatching { File(path).delete() }
            }
        }
    }

    private suspend fun reindexItemChunks(
        itemId: Long,
        collectionId: Long,
        title: String,
        content: String,
        sourceType: SourceType
    ) {
        dao.deleteChunksForItem(itemId)
        val drafts = TextChunker.chunk(content)
        if (drafts.isEmpty()) return
        dao.insertChunks(
            drafts.map { d ->
                KnowledgeChunkEntity(
                    itemId = itemId,
                    collectionId = collectionId,
                    chunkIndex = d.index,
                    title = title,
                    content = d.content,
                    normalizedContent = d.normalizedContent,
                    sourceType = sourceType,
                    tokenEstimate = d.tokenEstimate
                )
            }
        )
    }

    // --- URL Ingestion ---
    suspend fun ingestUrl(rawUrl: String, collectionId: Long, tags: String = ""): Result<Long> =
        withContext(Dispatchers.IO) {
            val normalized = WebArticleExtractor.normalizeUrl(rawUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("الرابط غير صالح"))

            if (!FileIngestHelper.isOnline(context)) {
                val id = dao.insertItem(
                    KnowledgeItemEntity(
                        collectionId = collectionId,
                        title = normalized,
                        content = "",
                        normalizedContent = ArabicTextNormalizer.normalize(normalized),
                        sourceType = SourceType.WEB_URL,
                        sourceUri = normalized,
                        tags = tags.trim(),
                        status = ItemStatus.PENDING_EXTRACTION,
                        errorMessage = "لا يوجد اتصال بالإنترنت حالياً — سيتم جلب محتوى الرابط عند إعادة المحاولة."
                    )
                )
                return@withContext Result.success(id)
            }

            WebArticleExtractor.fetch(normalized).map { article ->
                addTextKnowledge(
                    title = article.title,
                    content = article.content,
                    collectionId = collectionId,
                    sourceType = SourceType.WEB_URL,
                    tags = tags,
                    sourceUri = article.url
                )
            }
        }

    // --- File / Image / Audio URI Ingestion ---
    suspend fun ingestUri(
        uri: Uri,
        collectionId: Long,
        settings: AppSettingsState,
        tags: String = "",
        forcedSourceType: SourceType? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        val copied = FileIngestHelper.copyUriToVault(context, uri).getOrElse {
            return@withContext Result.failure(it)
        }
        ingestLocalFile(
            file = copied.localFile,
            displayName = copied.displayName,
            mimeType = copied.mimeType,
            collectionId = collectionId,
            settings = settings,
            tags = tags,
            forcedSourceType = forcedSourceType
        )
    }

    suspend fun ingestLocalFile(
        file: File,
        displayName: String,
        mimeType: String,
        collectionId: Long,
        settings: AppSettingsState,
        tags: String = "",
        forcedSourceType: SourceType? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        val sourceType = forcedSourceType ?: FileIngestHelper.classifySourceType(displayName, mimeType)

        // 1) Try zero-cost instant local extraction for text/code/markdown/csv/json/html/docx/xlsx/pptx
        if (sourceType == SourceType.DOCUMENT) {
            val localText = FileIngestHelper.extractLocalTextIfSupported(file, displayName, mimeType)
            if (!localText.isNullOrBlank()) {
                val id = addTextKnowledge(
                    title = displayName.substringBeforeLast('.').ifBlank { displayName },
                    content = localText,
                    collectionId = collectionId,
                    sourceType = SourceType.DOCUMENT,
                    tags = tags,
                    sourceUri = file.absolutePath
                )
                val saved = dao.getItemById(id)
                if (saved != null) {
                    dao.updateItem(saved.copy(originalFileName = displayName, mimeType = mimeType))
                }
                return@withContext Result.success(id)
            }
        }

        // 2) Insert item first so user never loses a file even if offline or API fails
        val baseTitle = displayName.substringBeforeLast('.').ifBlank { displayName }
        val itemId = dao.insertItem(
            KnowledgeItemEntity(
                collectionId = collectionId,
                title = baseTitle,
                content = "",
                normalizedContent = ArabicTextNormalizer.normalize("$baseTitle $displayName $tags"),
                sourceType = sourceType,
                sourceUri = file.absolutePath,
                originalFileName = displayName,
                mimeType = mimeType,
                tags = tags.trim(),
                status = ItemStatus.PENDING_EXTRACTION,
                errorMessage = null
            )
        )

        // 3) Attempt AI extraction right away if Gemini key & internet are available
        val item = dao.getItemById(itemId) ?: return@withContext Result.success(itemId)
        processPendingItem(item, settings)
        Result.success(itemId)
    }

    suspend fun processPendingItem(item: KnowledgeItemEntity, settings: AppSettingsState): String =
        withContext(Dispatchers.IO) {
            // URL pending fetch
            if (item.sourceType == SourceType.WEB_URL) {
                val url = item.sourceUri.orEmpty()
                if (!FileIngestHelper.isOnline(context)) {
                    dao.updateItem(
                        item.copy(
                            status = ItemStatus.PENDING_EXTRACTION,
                            errorMessage = "لا يوجد اتصال بالإنترنت حالياً"
                        )
                    )
                    return@withContext "بانتظار الإنترنت"
                }
                dao.updateItem(item.copy(status = ItemStatus.PROCESSING, errorMessage = null))
                return@withContext WebArticleExtractor.fetch(url).fold(
                    onSuccess = { article ->
                        val norm = ArabicTextNormalizer.normalize("${article.title}\n${article.content}\n${item.tags}")
                        val updated = item.copy(
                            title = article.title,
                            content = article.content,
                            normalizedContent = norm,
                            summary = article.content.replace('\n', ' ').take(150),
                            charCount = article.content.length,
                            status = ItemStatus.READY,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                        dao.updateItem(updated)
                        reindexItemChunks(updated.id, updated.collectionId, updated.title, updated.content, updated.sourceType)
                        "تم جلب محتوى الرابط بنجاح ✓"
                    },
                    onFailure = { e ->
                        dao.updateItem(
                            item.copy(
                                status = ItemStatus.ERROR,
                                errorMessage = e.message ?: "تعذر جلب الرابط",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        e.message ?: "تعذر جلب الرابط"
                    }
                )
            }

            // Local file extraction
            val path = item.sourceUri ?: return@withContext "لا يوجد ملف مرفق"
            val file = File(path)
            if (!file.exists()) {
                dao.updateItem(
                    item.copy(status = ItemStatus.ERROR, errorMessage = "الملف المحلي غير موجود")
                )
                return@withContext "الملف غير موجود"
            }

            // Re-check local extraction first (no API needed)
            if (item.sourceType == SourceType.DOCUMENT) {
                val localText = FileIngestHelper.extractLocalTextIfSupported(
                    file,
                    item.originalFileName ?: file.name,
                    item.mimeType.orEmpty()
                )
                if (!localText.isNullOrBlank()) {
                    val norm = ArabicTextNormalizer.normalize("${item.title}\n$localText\n${item.tags}")
                    val updated = item.copy(
                        content = localText,
                        normalizedContent = norm,
                        summary = localText.replace('\n', ' ').take(150),
                        charCount = localText.length,
                        status = ItemStatus.READY,
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis()
                    )
                    dao.updateItem(updated)
                    reindexItemChunks(updated.id, updated.collectionId, updated.title, updated.content, updated.sourceType)
                    return@withContext "تم استخراج النص محلياً ✓"
                }
            }

            val multimodal = AiProviderFactory.createMultimodal(settings)
            if (multimodal == null) {
                dao.updateItem(
                    item.copy(
                        status = ItemStatus.PENDING_EXTRACTION,
                        errorMessage = "أضف مفتاح Gemini API من الإعدادات لاستخراج النصوص من الصور/PDF/الصوت."
                    )
                )
                return@withContext "أضف مفتاح Gemini API للاستخراج الذكي"
            }

            if (!FileIngestHelper.isOnline(context)) {
                dao.updateItem(
                    item.copy(
                        status = ItemStatus.PENDING_EXTRACTION,
                        errorMessage = "محفوظ محلياً — سيتم الاستخراج عند توفر الإنترنت."
                    )
                )
                return@withContext "محفوظ محلياً بانتظار الإنترنت"
            }

            dao.updateItem(item.copy(status = ItemStatus.PROCESSING, errorMessage = null))

            val outcome = when (item.sourceType) {
                SourceType.IMAGE -> {
                    val jpeg = FileIngestHelper.compressImageForUpload(file)
                    if (jpeg == null) AiOutcome.Error("تعذر قراءة الصورة")
                    else multimodal.extractFromImage(jpeg, "image/jpeg", hint = item.tags.ifBlank { null })
                }
                SourceType.AUDIO -> {
                    if (file.length() > FileIngestHelper.MAX_INLINE_AUDIO_BYTES) {
                        AiOutcome.Error("حجم الملف الصوتي أكبر من 15MB للرفع المباشر.")
                    } else {
                        multimodal.transcribeAudio(
                            bytes = file.readBytes(),
                            mimeType = item.mimeType ?: "audio/mp4",
                            fileName = item.originalFileName ?: file.name
                        )
                    }
                }
                SourceType.DOCUMENT -> {
                    val isPdf = item.mimeType?.contains("pdf", true) == true ||
                        (item.originalFileName ?: file.name).endsWith(".pdf", true)
                    if (!isPdf) {
                        AiOutcome.Error("نوع الملف غير مدعوم للقراءة المباشرة — جرّب TXT / PDF / DOCX / XLSX / PPTX.")
                    } else if (file.length() > FileIngestHelper.MAX_INLINE_PDF_BYTES) {
                        AiOutcome.Error("حجم ملف PDF أكبر من 18MB للتحليل المباشر.")
                    } else {
                        multimodal.extractFromPdf(file.readBytes(), item.originalFileName ?: file.name)
                    }
                }
                else -> AiOutcome.Error("لا يحتاج هذا العنصر لاستخراج إضافي.")
            }

            when (outcome) {
                is AiOutcome.Success -> {
                    val extracted = outcome.value
                    val finalTitle = extracted.suggestedTitle?.takeIf { it.isNotBlank() } ?: item.title
                    val finalContent = extracted.extractedText.trim()
                    val norm = ArabicTextNormalizer.normalize("$finalTitle\n$finalContent\n${item.tags}")
                    val updated = item.copy(
                        title = finalTitle,
                        content = finalContent,
                        normalizedContent = norm,
                        summary = extracted.summary ?: finalContent.replace('\n', ' ').take(150),
                        charCount = finalContent.length,
                        status = ItemStatus.READY,
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis()
                    )
                    dao.updateItem(updated)
                    reindexItemChunks(updated.id, updated.collectionId, updated.title, updated.content, updated.sourceType)
                    "تم استخراج النص وفهرسته بنجاح ✓"
                }
                is AiOutcome.Error -> {
                    dao.updateItem(
                        item.copy(
                            status = ItemStatus.ERROR,
                            errorMessage = outcome.messageAr,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    outcome.messageAr
                }
            }
        }

    suspend fun processAllPending(settings: AppSettingsState): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            val pending = dao.getPendingOrErrorItems()
            var ok = 0
            var fail = 0
            for (item in pending) {
                processPendingItem(item, settings)
                val after = dao.getItemById(item.id)
                if (after?.status == ItemStatus.READY) ok++ else fail++
            }
            ok to fail
        }

    // --- Hybrid Chat (Local RAG + Cloud AI + Offline Fallback) ---
    suspend fun createSession(
        title: String = "محادثة جديدة",
        collectionFilterId: Long? = null,
        strictMode: Boolean = true
    ): Long = withContext(Dispatchers.IO) {
        dao.insertSession(
            ChatSessionEntity(
                title = title,
                collectionFilterId = collectionFilterId,
                strictMode = strictMode
            )
        )
    }

    suspend fun deleteSession(session: ChatSessionEntity) = withContext(Dispatchers.IO) {
        dao.deleteSession(session)
    }

    suspend fun updateSessionSettings(sessionId: Long, collectionFilterId: Long?, strictMode: Boolean) =
        withContext(Dispatchers.IO) {
            val session = dao.getSessionById(sessionId) ?: return@withContext
            dao.updateSession(
                session.copy(
                    collectionFilterId = collectionFilterId,
                    strictMode = strictMode,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

    suspend fun autoSummarizeAndTag(
        item: KnowledgeItemEntity,
        settings: AppSettingsState
    ): Result<KnowledgeItemEntity> = withContext(Dispatchers.IO) {
        if (!settings.hasActiveCredentials) {
            return@withContext Result.failure(IllegalStateException("أضف مفتاح API أولاً من الإعدادات"))
        }
        if (!FileIngestHelper.isOnline(context)) {
            return@withContext Result.failure(IllegalStateException("لا يوجد اتصال بالإنترنت"))
        }
        val provider = AiProviderFactory.createActive(settings)
        val prompt = buildString {
            append("اقرأ المعلومة التالية وأعد فقط:\n")
            append("الملخص: <ملخص دقيق في سطر واحد أو سطرين>\n")
            append("الوسوم: <3 إلى 5 كلمات مفتاحية مفصولة بفاصلة>\n\n")
            append("العنوان: ${item.title}\n")
            append(item.content.take(5000))
        }
        when (val res = provider.generateAnswer(AiAnswerRequest("أنت خبير فهرسة وتلخيص باللغة العربية.", prompt))) {
            is AiOutcome.Error -> Result.failure(IllegalStateException(res.messageAr))
            is AiOutcome.Success -> {
                var newSummary = item.summary
                var newTags = item.tags
                res.value.lines().forEach { line ->
                    val t = line.trim()
                    if (t.startsWith("الملخص:")) {
                        newSummary = t.removePrefix("الملخص:").trim().take(240).ifBlank { newSummary }
                    } else if (t.startsWith("الوسوم:")) {
                        newTags = t.removePrefix("الوسوم:").trim().take(160).ifBlank { newTags }
                    }
                }
                val updated = item.copy(
                    summary = newSummary,
                    tags = newTags,
                    updatedAt = System.currentTimeMillis()
                )
                updateItem(updated)
                Result.success(updated)
            }
        }
    }

    suspend fun prepareChatAttachment(uri: Uri): Result<InlineAttachmentPreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                val copied = FileIngestHelper.copyUriToVault(context, uri).getOrThrow()
                val sourceType = FileIngestHelper.classifySourceType(copied.displayName, copied.mimeType)
                val ext = copied.displayName.substringAfterLast('.', "").lowercase()
                val kind = when {
                    sourceType == SourceType.IMAGE -> AttachmentKind.IMAGE
                    sourceType == SourceType.AUDIO -> AttachmentKind.AUDIO
                    ext == "pdf" || copied.mimeType.contains("pdf", true) -> AttachmentKind.PDF
                    else -> AttachmentKind.TEXT_DOC
                }
                InlineAttachmentPreview(
                    id = java.util.UUID.randomUUID().toString(),
                    localPath = copied.localFile.absolutePath,
                    displayName = copied.displayName,
                    mimeType = copied.mimeType,
                    kind = kind,
                    sizeBytes = copied.sizeBytes
                )
            }
        }

    suspend fun sendMessageStreaming(
        sessionId: Long,
        question: String,
        collectionFilterId: Long?,
        strictMode: Boolean,
        settings: AppSettingsState,
        skipUserInsert: Boolean = false,
        attachments: List<InlineAttachmentPreview> = emptyList(),
        onSourcesReady: (List<CitedSource>) -> Unit,
        onStreamText: (String) -> Unit,
        onAgentStatus: (String?) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val rawQuestion = question.trim()
        val effectiveQuestion = rawQuestion.ifBlank {
            if (attachments.isNotEmpty()) {
                when (attachments.first().kind) {
                    AttachmentKind.IMAGE -> "اقرأ واشرح محتوى هذه الصورة بالتفصيل."
                    AttachmentKind.PDF -> "اقرأ هذا الملف ولخّص أهم ما فيه."
                    AttachmentKind.AUDIO -> "فرّغ هذا التسجيل الصوتي ولخّصه."
                    AttachmentKind.TEXT_DOC -> "اقرأ محتوى هذا الملف ولخّص أهم ما فيه."
                }
            } else return@withContext
        }
        val cleanQuestion = effectiveQuestion

        val displayUserText = buildString {
            if (attachments.isNotEmpty()) {
                attachments.forEach { a ->
                    val icon = when (a.kind) {
                        AttachmentKind.IMAGE -> "🖼️"
                        AttachmentKind.PDF -> "📄"
                        AttachmentKind.AUDIO -> "🎵"
                        AttachmentKind.TEXT_DOC -> "📎"
                    }
                    append("$icon ${a.displayName}\n")
                }
                if (rawQuestion.isNotBlank()) append("\n")
            }
            if (rawQuestion.isNotBlank()) append(rawQuestion)
            else if (attachments.isNotEmpty()) append(cleanQuestion)
        }.trim()

        val inlineAttachments = attachments.mapNotNull { att ->
            val file = File(att.localPath)
            if (!file.exists()) return@mapNotNull null
            when (att.kind) {
                AttachmentKind.IMAGE -> {
                    val bytes = FileIngestHelper.compressImageForUpload(file) ?: return@mapNotNull null
                    InlineAttachment(att.displayName, "image/jpeg", AttachmentKind.IMAGE, bytes = bytes)
                }
                AttachmentKind.PDF -> {
                    if (file.length() > FileIngestHelper.MAX_INLINE_PDF_BYTES) null
                    else InlineAttachment(att.displayName, "application/pdf", AttachmentKind.PDF, bytes = file.readBytes())
                }
                AttachmentKind.AUDIO -> {
                    if (file.length() > FileIngestHelper.MAX_INLINE_AUDIO_BYTES) null
                    else InlineAttachment(att.displayName, att.mimeType.ifBlank { "audio/mp4" }, AttachmentKind.AUDIO, bytes = file.readBytes())
                }
                AttachmentKind.TEXT_DOC -> {
                    val txt = FileIngestHelper.extractLocalTextIfSupported(file, att.displayName, att.mimeType)
                    if (txt.isNullOrBlank()) null
                    else InlineAttachment(att.displayName, att.mimeType, AttachmentKind.TEXT_DOC, extractedText = txt)
                }
            }
        }

        val historyBefore = dao.getMessages(sessionId)
        val now = System.currentTimeMillis()
        if (!skipUserInsert) {
            dao.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = MessageRole.USER,
                    content = displayUserText,
                    createdAt = now
                )
            )
        }

        val session = dao.getSessionById(sessionId)
        if (session != null) {
            val newTitle = if (historyBefore.isEmpty()) cleanQuestion.take(42) else session.title
            dao.updateSession(
                session.copy(
                    title = newTitle,
                    collectionFilterId = collectionFilterId,
                    strictMode = strictMode,
                    updatedAt = now
                )
            )
        }

        // 0) Instant zero-latency direct device control/navigation & app launch commands
        if (attachments.isEmpty()) {
            val directControl = DeviceControlHelper.extractDirectDeviceAction(cleanQuestion)
            if (directControl != null) {
                val ctrlRes = withContext(Dispatchers.Main) {
                    DeviceControlHelper.executeDirectAction(context, directControl)
                }
                val replyMsg = ctrlRes.getOrElse { it.message ?: "تعذر تنفيذ الأمر." }
                dao.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = MessageRole.ASSISTANT,
                        content = replyMsg,
                        sourcesJson = "[]",
                        providerUsed = "أداة التحكم المباشر",
                        modelUsed = "device_control",
                        isOfflineFallback = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
                return@withContext
            }

            val directApp = AppIntegrationHelper.extractDirectOpenAppQuery(cleanQuestion)
            if (directApp != null) {
                val launchRes = withContext(Dispatchers.Main) {
                    AppIntegrationHelper.launchByNameOrPackage(context, directApp)
                }
                if (launchRes.isSuccess) {
                    val okMsg = launchRes.getOrThrow()
                    dao.insertMessage(
                        ChatMessageEntity(
                            sessionId = sessionId,
                            role = MessageRole.ASSISTANT,
                            content = okMsg,
                            sourcesJson = "[]",
                            providerUsed = "أداة الجهاز المباشرة",
                            modelUsed = "open_app",
                            isOfflineFallback = false,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                    return@withContext
                }
            }
        }

        // 1) Hybrid Arabic BM25 + complete personal/pinned context on identity queries + Gemini Semantic RRF
        val candidateChunks = if (collectionFilterId != null) {
            dao.getChunksByCollection(collectionFilterId)
        } else {
            dao.getAllChunks()
        }
        val isIdentity = ArabicTextNormalizer.isIdentityQuery(cleanQuestion)
        val pinnedIds = if (isIdentity) {
            dao.getAllItems().asSequence().filter { it.isPinned }.map { it.id }.toSet()
        } else emptySet()
        val personalColId = if (isIdentity && collectionFilterId == null) {
            dao.getAllCollections().firstOrNull { it.name.contains("شخصي") }?.id ?: 2L
        } else null
        val targetTopK = if (isIdentity) 10 else 6
        val bm25Retrieved = LocalRetriever.retrieve(
            query = cleanQuestion,
            chunks = candidateChunks,
            topK = targetTopK,
            pinnedItemIds = pinnedIds,
            personalCollectionId = personalColId
        )

        val embeddedCandidates = if (
            settings.semanticSearchEnabled &&
            settings.geminiApiKey.isNotBlank() &&
            FileIngestHelper.isOnline(context)
        ) {
            candidateChunks.filter {
                it.embeddingModel == SemanticVectorMath.EMBEDDING_STORAGE_KEY && it.embeddingBlob != null
            }
        } else emptyList()

        val retrieved = if (embeddedCandidates.isNotEmpty()) {
            when (val qEmb = GeminiEmbeddingClient.embedQuery(settings.geminiApiKey, cleanQuestion)) {
                is AiOutcome.Error -> bm25Retrieved
                is AiOutcome.Success -> {
                    val qVec = qEmb.value
                    val semanticHits = embeddedCandidates.mapNotNull { chunk ->
                        val cVec = SemanticVectorMath.decodeFloatsLittleEndian(chunk.embeddingBlob)
                            ?: return@mapNotNull null
                        val sim = SemanticVectorMath.dotProduct(qVec, cVec)
                        if (sim >= 0.42) RetrievedChunk(chunk = chunk, score = sim, matchedTerms = 0)
                        else null
                    }
                        .sortedByDescending { it.score }
                        .take(targetTopK * 2)

                    if (semanticHits.isEmpty()) bm25Retrieved
                    else {
                        val guaranteedFirst = if (isIdentity) {
                            bm25Retrieved.filter {
                                it.chunk.itemId in pinnedIds ||
                                    (personalColId != null && it.chunk.collectionId == personalColId)
                            }
                        } else emptyList()
                        SemanticVectorMath.fuseWithRrf(
                            bm25 = bm25Retrieved,
                            semantic = semanticHits,
                            guaranteedFirst = guaranteedFirst,
                            topK = targetTopK
                        )
                    }
                }
            }
        } else bm25Retrieved
        val citedSources = RagPromptBuilder.toCitedSources(retrieved)
        val sourcesJson = RagPromptBuilder.serializeSources(citedSources)
        onSourcesReady(citedSources)

        // 2) Offline / no-key graceful retrieval fallback
        val canCallCloud = settings.hasActiveCredentials && FileIngestHelper.isOnline(context)
        if (!canCallCloud) {
            val reason = if (!settings.hasActiveCredentials) "لم يتم إضافة مفتاح API" else "لا يوجد اتصال بالإنترنت"
            val offlineText = RagPromptBuilder.buildOfflineFallbackAnswer(cleanQuestion, citedSources, reason)
            dao.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT,
                    content = offlineText,
                    sourcesJson = sourcesJson,
                    providerUsed = "بحث محلي",
                    modelUsed = "Offline RAG",
                    isOfflineFallback = true,
                    createdAt = System.currentTimeMillis()
                )
            )
            return@withContext
        }

        // 3) Build Yazan personal context + instant full-storage file catalog search
        val nikoBase = if (settings.nikoEnabled) {
            val people = dao.getAllPeople()
            val events = dao.getRecentEvents(40)
            val deviceSummary = if (settings.rootEnabled) RootBridge.readDeviceStatusSummary() else null
            NikoContextBuilder.buildPersonaAndDeviceContext(
                question = cleanQuestion,
                settings = settings,
                people = people,
                recentEvents = events,
                deviceSummary = deviceSummary
            )
        } else ""

        val catalogContext = if (FileCatalogSearcher.shouldInjectCatalogContext(cleanQuestion)) {
            val allFiles = dao.getAllCatalogFiles()
            if (allFiles.isNotEmpty()) {
                val hits = FileCatalogSearcher.search(cleanQuestion, allFiles, limit = 15)
                FileCatalogSearcher.formatCatalogContextForAi(cleanQuestion, hits, allFiles.size)
            } else ""
        } else ""

        val nikoContext = listOf(nikoBase, catalogContext).filter { it.isNotBlank() }.joinToString("\n")

        // 4) Strict mode zero-source guard (skip if Yazan context or user attachments exist)
        if (strictMode && retrieved.isEmpty() && nikoContext.isBlank() && inlineAttachments.isEmpty()) {
            dao.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT,
                    content = "غير موجود في معلوماتك المحفوظة حالياً.\n\n(أنت في وضع **معلوماتي فقط** — أضف معلومة عن هذا الموضوع في تبويب «المعرفة»، أو بدّل للوضع **الهجين الذكي** للسماح بالإجابة من المعرفة العامة.)",
                    sourcesJson = "[]",
                    providerUsed = "حماية الصرامة",
                    modelUsed = "Local Check",
                    isOfflineFallback = false,
                    createdAt = System.currentTimeMillis()
                )
            )
            return@withContext
        }

        // 5) Autonomous Agent Loop (Gemini Function Calling + Google Search + Auto-Memory + MCP + Screen) + streaming fallback
        val provider = AiProviderFactory.createActive(settings)
        val useAgentTools = settings.agentModeEnabled && provider is GeminiProvider
        val systemInstruction = RagPromptBuilder.buildSystemInstruction(
            assistantName = settings.assistantName,
            strictMode = strictMode,
            customInstructions = listOf(settings.persona.systemHint, settings.customInstructions)
                .filter { it.isNotBlank() }.joinToString("\n"),
            nikoEnabled = settings.nikoEnabled,
            useAgentTools = useAgentTools
        ) + if (useAgentTools) {
            "\n\nأنت الآن في وضع الوكيل الذاتي المتقدم (Autonomous Agent) ولديك أدوات حقيقية على الهاتف:\n" +
                "- عند طلب المستخدم فتح أي تطبيق (مثل: محاسبي AI، معرضي، مشغّلي، وِرد، AntiGem، واتساب...) استدعِ أداة open_app فوراً باسم التطبيق — لا تطبع أبداً JSON داخل النص، ولا تقل إنك لا تستطيع فتح التطبيقات قبل استدعاء open_app!\n" +
                "- عند مشاركة المستخدم معلومة شخصية جديدة أو تصحيح، استدعِ save_memory تلقائياً فوراً دون أن تنتظر منه الطلب.\n" +
                "- يمكنك البحث في ذاكرتك (search_memory)، فهرس ملفات الهاتف وقراءتها (search_phone_files / read_phone_file)، فحص حالة الجهاز والإشعارات وجهات الاتصال، واستدعاء أدوات MCP المتاحة.\n" +
                "- لديك أدوات تحكم وتنقل كاملة في الهاتف: التنقل (navigate_phone: back/home/recents/notifications/quick_settings/lock_screen/screenshot)، التمرير (scroll_screen)، قراءة الشاشة والضغط والضغط المطوّل والكتابة (read_current_screen / click_screen_element / long_click_screen_element / type_on_screen)، الصوت ووضع عدم الإزعاج (set_volume / set_sound_mode)، السطوع (set_brightness)، الكشاف (set_flashlight)، الرد/إنهاء المكالمات (handle_incoming_call)، فتح إعدادات النظام (open_system_settings)، فتح الروابط والمشاركة (open_url / share_text). استدعِها فوراً عند الطلب ولا تقل إنك لا تستطيع!\n" +
                "- عند حاجة المستخدم لإرسال واتساب أو SMS أو اتصال أو منبه أو موعد، استدعِ prepare_phone_action لتظهر له بطاقة تأكيد."
        } else ""
        val userPrompt = RagPromptBuilder.buildUserPrompt(
            question = cleanQuestion,
            retrieved = retrieved,
            recentHistory = historyBefore.filterNot { it.role == MessageRole.USER && it.content == cleanQuestion && skipUserInsert },
            strictMode = strictMode,
            nikoContext = nikoContext
        )
        val request = AiAnswerRequest(systemInstruction, userPrompt, inlineAttachments)

        val accumulated = StringBuilder()
        var finalOutcome: AiOutcome<String>? = null

        if (settings.agentModeEnabled && provider is GeminiProvider) {
            val mcpServers = McpJsonCodec.deserialize(settings.mcpServersJson).filter { it.enabled }
            val mcpTools = mcpServers.flatMap { it.cachedTools }
            val a11yEnabled = MindAccessibilityService.isEnabled(context)
            val executor = AgentToolExecutor(context, dao, this@MindRepository, settings, mcpServers, mcpTools)

            var includeSearch = !strictMode && settings.agentGoogleSearchEnabled
            val historySteps = org.json.JSONArray().put(provider.buildInitialUserInputStep(request))
            val actionBlocks = mutableListOf<String>()
            val usedTools = mutableListOf<String>()
            var loopError: String? = null

            for (turn in 0 until 6) {
                val tools = AgentToolRegistry.buildToolsJson(
                    settings = settings,
                    strictMode = strictMode,
                    includeGoogleSearch = includeSearch,
                    accessibilityEnabled = a11yEnabled,
                    mcpTools = mcpTools
                )
                onAgentStatus(if (turn == 0) "يفكّر ويختار الأدوات..." else "يحلّل نتائج الأدوات...")
                var res = provider.runAgentTurn(systemInstruction, historySteps, tools)
                if (res is AiOutcome.Error && includeSearch && res.messageAr.contains("(400)")) {
                    android.util.Log.w("MindAgent", "turn=$turn combined search failed: ${res.messageAr}, retrying without search")
                    includeSearch = false
                    val retryTools = AgentToolRegistry.buildToolsJson(settings, strictMode, false, a11yEnabled, mcpTools)
                    res = provider.runAgentTurn(systemInstruction, historySteps, retryTools)
                }
                when (res) {
                    is AiOutcome.Error -> {
                        android.util.Log.w("MindAgent", "turn=$turn agent error: ${res.messageAr}")
                        loopError = res.messageAr
                        break
                    }
                    is AiOutcome.Success -> {
                        val turnRes = res.value
                        if (turnRes.usedGoogleSearch) usedTools.add("google_search")
                        for (i in 0 until turnRes.stepsArray.length()) {
                            historySteps.put(turnRes.stepsArray.get(i))
                        }
                        if (turnRes.functionCalls.isEmpty()) {
                            val finalText = turnRes.outputText.orEmpty().trim()
                            if (finalText.isNotEmpty() || actionBlocks.isNotEmpty()) {
                                val combined = buildString {
                                    if (finalText.isNotEmpty()) append(finalText)
                                    if (actionBlocks.isNotEmpty()) {
                                        if (isNotEmpty()) append("\n\n")
                                        append(actionBlocks.joinToString("\n\n"))
                                    }
                                }.trim()
                                onStreamText(combined)
                                finalOutcome = AiOutcome.Success(combined)
                            }
                            break
                        }
                        for (fc in turnRes.functionCalls) {
                            onAgentStatus(AgentToolRegistry.statusLabelAr(fc.name, mcpTools))
                            usedTools.add(fc.name)
                            val toolOut = executor.execute(fc.name, fc.arguments)
                            toolOut.generatedActionJson?.let(actionBlocks::add)
                            historySteps.put(
                                org.json.JSONObject()
                                    .put("type", "function_result")
                                    .put("name", fc.name)
                                    .put("call_id", fc.id)
                                    .put(
                                        "result",
                                        org.json.JSONArray().put(
                                            org.json.JSONObject()
                                                .put("type", "text")
                                                .put("text", toolOut.outputText)
                                        )
                                    )
                            )
                        }
                    }
                }
            }
            onAgentStatus(null)
            if (finalOutcome == null && loopError != null && usedTools.isEmpty()) {
                finalOutcome = provider.streamAnswer(request) { delta ->
                    accumulated.append(delta)
                    onStreamText(accumulated.toString())
                }
            } else if (finalOutcome == null) {
                finalOutcome = AiOutcome.Error(loopError ?: "انتهت خطوات الوكيل دون إجابة نهائية")
            }
        }

        val resolvedOutcome = finalOutcome ?: provider.streamAnswer(request) { delta ->
            accumulated.append(delta)
            onStreamText(accumulated.toString())
        }

        when (resolvedOutcome) {
            is AiOutcome.Success -> {
                var finalContent = resolvedOutcome.value
                // Safety net: if an LLM still emitted raw {"type":"open_app","app":"..."} JSON in text, execute it cleanly!
                val fakeOpen = AppIntegrationHelper.extractFakeOpenAppJsonTarget(finalContent)
                if (fakeOpen != null) {
                    val (rawBlock, targetApp) = fakeOpen
                    val res = withContext(Dispatchers.Main) {
                        AppIntegrationHelper.launchByNameOrPackage(context, targetApp)
                    }
                    val replacement = res.fold(onSuccess = { it }, onFailure = { "⚠️ ${it.message}" })
                    finalContent = finalContent.replace(rawBlock, replacement).trim()
                }
                dao.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = MessageRole.ASSISTANT,
                        content = finalContent,
                        sourcesJson = sourcesJson,
                        providerUsed = provider.displayNameAr,
                        modelUsed = provider.modelName,
                        isOfflineFallback = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }
            is AiOutcome.Error -> {
                val fallback = RagPromptBuilder.buildOfflineFallbackAnswer(
                    question = cleanQuestion,
                    sources = citedSources,
                    reasonAr = resolvedOutcome.messageAr
                )
                dao.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = MessageRole.ASSISTANT,
                        content = fallback,
                        sourcesJson = sourcesJson,
                        providerUsed = "بحث محلي (بديل)",
                        modelUsed = "Offline RAG",
                        isOfflineFallback = true,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun deleteMessageById(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteMessageById(id)
    }

    suspend fun sendMessage(
        sessionId: Long,
        question: String,
        collectionFilterId: Long?,
        strictMode: Boolean,
        settings: AppSettingsState
    ) = sendMessageStreaming(
        sessionId = sessionId,
        question = question,
        collectionFilterId = collectionFilterId,
        strictMode = strictMode,
        settings = settings,
        skipUserInsert = false,
        onSourcesReady = {},
        onStreamText = {}
    )
}
