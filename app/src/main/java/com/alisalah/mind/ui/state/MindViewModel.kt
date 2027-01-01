package com.alisalah.mind.ui.state

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.agent.DailyBriefScheduler
import com.alisalah.mind.data.agent.DeepResearchClient
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.AiProviderFactory
import com.alisalah.mind.data.ai.GeminiTtsClient
import com.alisalah.mind.data.live.GeminiLiveCallManager
import com.alisalah.mind.data.live.LiveCallState
import com.alisalah.mind.data.local.VoiceEngine
import com.alisalah.mind.data.mcp.McpClient
import com.alisalah.mind.data.mcp.McpJsonCodec
import com.alisalah.mind.data.mcp.McpServerConfig
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import com.alisalah.mind.data.backup.BackupManager
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.CapturedEventEntity
import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.ChatSessionEntity
import com.alisalah.mind.data.local.CitedSource
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.FileCatalogEntity
import com.alisalah.mind.data.local.ItemStatus
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.local.MessageRole
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.local.VaultStats
import com.alisalah.mind.data.niko.NikoAction
import com.alisalah.mind.data.niko.NikoActionExecutor
import com.alisalah.mind.data.niko.NikoActionType
import com.alisalah.mind.data.niko.NikoVoiceService
import com.alisalah.mind.data.niko.RootBridge
import com.alisalah.mind.data.repository.InlineAttachmentPreview
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.VaultOrganizationPlan
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class MainTab { CHAT, LIBRARY, NIKO, COLLECTIONS, SETTINGS }

enum class LibrarySort(val labelAr: String) {
    RECENT("الأحدث"),
    OLDEST("الأقدم"),
    LARGEST("الأكبر"),
    TITLE("الأبجدي")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MindViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MindApp
    private val repo = app.repository
    private val settingsStore = app.settingsStore

    private val _selectedTab = MutableStateFlow(MainTab.CHAT)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<AppSettingsState> = _settings.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _streamingSources = MutableStateFlow<List<CitedSource>>(emptyList())
    val streamingSources: StateFlow<List<CitedSource>> = _streamingSources.asStateFlow()

    private val _agentStatusText = MutableStateFlow<String?>(null)
    val agentStatusText: StateFlow<String?> = _agentStatusText.asStateFlow()

    private val _mcpServers = MutableStateFlow(McpJsonCodec.deserialize(_settings.value.mcpServersJson))
    val mcpServers: StateFlow<List<McpServerConfig>> = _mcpServers.asStateFlow()

    // Phase 3: Live Voice/Vision Call Manager (Gemini 3.8 Live)
    val liveCallManager = GeminiLiveCallManager(app, app.database.mindDao(), repo)
    val liveCallState: StateFlow<LiveCallState> = liveCallManager.callState
    val liveCallStatus: StateFlow<String> = liveCallManager.statusText
    val liveUserTranscript: StateFlow<String> = liveCallManager.userTranscript
    val liveAssistantTranscript: StateFlow<String> = liveCallManager.assistantTranscript
    val liveIsMuted: StateFlow<Boolean> = liveCallManager.isMuted

    // Phase 4: Deep Research background agent state
    private val _deepResearchStatus = MutableStateFlow<String?>(null)
    val deepResearchStatus: StateFlow<String?> = _deepResearchStatus.asStateFlow()
    private var deepResearchJob: Job? = null
    private var deepResearchCancel = AtomicBoolean(false)

    private val _pendingAttachments = MutableStateFlow<List<InlineAttachmentPreview>>(emptyList())
    val pendingAttachments: StateFlow<List<InlineAttachmentPreview>> = _pendingAttachments.asStateFlow()

    private var activeSendJob: Job? = null

    private val _connectionTestStatus = MutableStateFlow<String?>(null)
    val connectionTestStatus: StateFlow<String?> = _connectionTestStatus.asStateFlow()

    private val _isPreviewingVoice = MutableStateFlow(false)
    val isPreviewingVoice: StateFlow<Boolean> = _isPreviewingVoice.asStateFlow()
    private var voicePreviewJob: Job? = null
    private var voicePreviewCancel = AtomicBoolean(false)

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    private val _chatCollectionFilterId = MutableStateFlow<Long?>(null)
    val chatCollectionFilterId: StateFlow<Long?> = _chatCollectionFilterId.asStateFlow()

    private val _chatStrictMode = MutableStateFlow(_settings.value.strictModeDefault)
    val chatStrictMode: StateFlow<Boolean> = _chatStrictMode.asStateFlow()

    // Library filters & sort
    private val _libraryQuery = MutableStateFlow("")
    val libraryQuery: StateFlow<String> = _libraryQuery.asStateFlow()

    private val _libraryCollectionId = MutableStateFlow<Long?>(null)
    val libraryCollectionId: StateFlow<Long?> = _libraryCollectionId.asStateFlow()

    private val _librarySourceFilter = MutableStateFlow<SourceType?>(null)
    val librarySourceFilter: StateFlow<SourceType?> = _librarySourceFilter.asStateFlow()

    private val _librarySort = MutableStateFlow(LibrarySort.RECENT)
    val librarySort: StateFlow<LibrarySort> = _librarySort.asStateFlow()

    // Detail dialog
    private val _openedItem = MutableStateFlow<KnowledgeItemEntity?>(null)
    val openedItem: StateFlow<KnowledgeItemEntity?> = _openedItem.asStateFlow()

    private val _organizationPlan = MutableStateFlow<VaultOrganizationPlan?>(null)
    val organizationPlan: StateFlow<VaultOrganizationPlan?> = _organizationPlan.asStateFlow()

    // Streams from Room
    val collections: StateFlow<List<CollectionEntity>> = repo.collectionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allItems: StateFlow<List<KnowledgeItemEntity>> = repo.itemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val sessions: StateFlow<List<ChatSessionEntity>> = repo.sessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val chunkCount: StateFlow<Int> = repo.chunkCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val embeddedChunkCount: StateFlow<Int> = repo.embeddedChunkCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val people: StateFlow<List<PersonProfileEntity>> = repo.peopleFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentEvents: StateFlow<List<CapturedEventEntity>> = repo.recentEventsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _rootStatusText = MutableStateFlow<String?>(null)
    val rootStatusText: StateFlow<String?> = _rootStatusText.asStateFlow()

    val fileCatalogCount: StateFlow<Int> = repo.fileCatalogCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _catalogSearchResults = MutableStateFlow<List<FileCatalogEntity>>(emptyList())
    val catalogSearchResults: StateFlow<List<FileCatalogEntity>> = _catalogSearchResults.asStateFlow()

    val isVoiceRunning: StateFlow<Boolean> = NikoVoiceService.isRunning
    val voiceStatusText: StateFlow<String> = NikoVoiceService.statusText
    val voiceLastHeard: StateFlow<String> = NikoVoiceService.lastHeard

    val messages: StateFlow<List<ChatMessageEntity>> = _activeSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repo.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredItems: StateFlow<List<KnowledgeItemEntity>> = combine(
        allItems,
        _libraryQuery,
        _libraryCollectionId,
        _librarySourceFilter,
        _librarySort
    ) { items, query, colId, sourceType, sort ->
        val normQuery = ArabicTextNormalizer.normalize(query)
        val qTokens = ArabicTextNormalizer.tokenize(query, removeStopWords = false)
        val filtered = items.filter { item ->
            val colOk = colId == null || item.collectionId == colId
            val srcOk = sourceType == null || item.sourceType == sourceType
            val qOk = if (normQuery.isBlank()) true else {
                item.normalizedContent.contains(normQuery) ||
                    qTokens.all { t ->
                        item.normalizedContent.contains(t) ||
                            item.normalizedContent.contains(ArabicTextNormalizer.stemVariant(t))
                    }
            }
            colOk && srcOk && qOk
        }
        when (sort) {
            LibrarySort.RECENT -> filtered.sortedWith(
                compareByDescending<KnowledgeItemEntity> { it.isPinned }.thenByDescending { it.updatedAt }
            )
            LibrarySort.OLDEST -> filtered.sortedWith(
                compareByDescending<KnowledgeItemEntity> { it.isPinned }.thenBy { it.createdAt }
            )
            LibrarySort.LARGEST -> filtered.sortedWith(
                compareByDescending<KnowledgeItemEntity> { it.isPinned }.thenByDescending { it.charCount }
            )
            LibrarySort.TITLE -> filtered.sortedWith(
                compareByDescending<KnowledgeItemEntity> { it.isPinned }.thenBy { it.title }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val vaultStats: StateFlow<VaultStats> = combine(
        allItems,
        collections,
        sessions,
        chunkCount
    ) { items, cols, sess, chunks ->
        VaultStats(
            totalItems = items.size,
            totalChunks = chunks,
            pendingItems = items.count { it.status == ItemStatus.PENDING_EXTRACTION },
            errorItems = items.count { it.status == ItemStatus.ERROR },
            totalCollections = cols.size,
            totalSessions = sess.size,
            totalChars = items.sumOf { it.charCount.toLong() }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultStats())

    init {
        viewModelScope.launch {
            sessions.collect { list ->
                if (_activeSessionId.value == null && list.isNotEmpty()) {
                    val first = list.first()
                    _activeSessionId.value = first.id
                    _chatCollectionFilterId.value = first.collectionFilterId
                    _chatStrictMode.value = first.strictMode
                }
            }
        }
    }

    fun selectTab(tab: MainTab) { _selectedTab.value = tab }
    fun clearToast() { _toastMessage.value = null }
    fun showToast(msg: String) { _toastMessage.value = msg }

    fun setLibraryQuery(q: String) { _libraryQuery.value = q }
    fun setLibraryCollection(id: Long?) { _libraryCollectionId.value = id }
    fun setLibrarySourceFilter(type: SourceType?) { _librarySourceFilter.value = type }
    fun setLibrarySort(sort: LibrarySort) { _librarySort.value = sort }

    fun openCollectionInLibrary(collectionId: Long) {
        _libraryCollectionId.value = collectionId
        _librarySourceFilter.value = null
        _selectedTab.value = MainTab.LIBRARY
    }

    fun openCollectionInChat(collectionId: Long?) {
        _chatCollectionFilterId.value = collectionId
        _selectedTab.value = MainTab.CHAT
    }

    fun setChatCollectionFilter(id: Long?) {
        _chatCollectionFilterId.value = id
        val sId = _activeSessionId.value ?: return
        viewModelScope.launch {
            repo.updateSessionSettings(sId, id, _chatStrictMode.value)
        }
    }

    fun setChatStrictMode(strict: Boolean) {
        _chatStrictMode.value = strict
        val sId = _activeSessionId.value ?: return
        viewModelScope.launch {
            repo.updateSessionSettings(sId, _chatCollectionFilterId.value, strict)
        }
    }

    fun startNewChat() {
        stopGeneration()
        viewModelScope.launch {
            val id = repo.createSession(
                title = "محادثة جديدة",
                collectionFilterId = _chatCollectionFilterId.value,
                strictMode = _settings.value.strictModeDefault
            )
            _activeSessionId.value = id
            _chatStrictMode.value = _settings.value.strictModeDefault
        }
    }

    fun selectSession(session: ChatSessionEntity) {
        stopGeneration()
        _activeSessionId.value = session.id
        _chatCollectionFilterId.value = session.collectionFilterId
        _chatStrictMode.value = session.strictMode
    }

    fun deleteSession(session: ChatSessionEntity) {
        viewModelScope.launch {
            repo.deleteSession(session)
            if (_activeSessionId.value == session.id) {
                _activeSessionId.value = null
            }
            showToast("تم حذف المحادثة")
        }
    }

    fun stopGeneration() {
        activeSendJob?.cancel()
        activeSendJob = null
        _isSending.value = false
        _streamingText.value = ""
        _streamingSources.value = emptyList()
        _agentStatusText.value = null
    }

    fun attachChatUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val added = mutableListOf<InlineAttachmentPreview>()
                for (uri in uris) {
                    repo.prepareChatAttachment(uri).onSuccess { added.add(it) }
                }
                if (added.isNotEmpty()) {
                    _pendingAttachments.value = (_pendingAttachments.value + added).take(5)
                    showToast("تم إرفاق ${added.size} عنصر للرسالة ✓")
                } else {
                    showToast("تعذر قراءة الملف المرفق")
                }
            } finally { _isBusy.value = false }
        }
    }

    fun removePendingAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun sendChatMessage(question: String, skipUserInsert: Boolean = false) {
        val trimmed = question.trim()
        val attachmentsToSend = if (skipUserInsert) emptyList() else _pendingAttachments.value
        if ((trimmed.isEmpty() && attachmentsToSend.isEmpty()) || _isSending.value) return
        if (!skipUserInsert && attachmentsToSend.isNotEmpty()) {
            _pendingAttachments.value = emptyList()
        }
        activeSendJob = viewModelScope.launch {
            _isSending.value = true
            _streamingText.value = ""
            _streamingSources.value = emptyList()
            try {
                val sId = _activeSessionId.value ?: repo.createSession(
                    title = trimmed.ifBlank { attachmentsToSend.firstOrNull()?.displayName ?: "محادثة" }.take(40),
                    collectionFilterId = _chatCollectionFilterId.value,
                    strictMode = _chatStrictMode.value
                ).also { _activeSessionId.value = it }

                repo.sendMessageStreaming(
                    sessionId = sId,
                    question = trimmed,
                    collectionFilterId = _chatCollectionFilterId.value,
                    strictMode = _chatStrictMode.value,
                    settings = _settings.value,
                    skipUserInsert = skipUserInsert,
                    attachments = attachmentsToSend,
                    onSourcesReady = { srcs -> _streamingSources.value = srcs },
                    onStreamText = { text -> _streamingText.value = text },
                    onAgentStatus = { status -> _agentStatusText.value = status }
                )
            } finally {
                _isSending.value = false
                _streamingText.value = ""
                _streamingSources.value = emptyList()
                _agentStatusText.value = null
                activeSendJob = null
            }
        }
    }

    fun regenerateReply(assistantMessage: ChatMessageEntity) {
        if (_isSending.value) return
        val list = messages.value
        val idx = list.indexOfFirst { it.id == assistantMessage.id }
        if (idx <= 0) return
        val previousUser = list.subList(0, idx).lastOrNull { it.role == MessageRole.USER } ?: return
        viewModelScope.launch {
            repo.deleteMessageById(assistantMessage.id)
            sendChatMessage(previousUser.content, skipUserInsert = true)
        }
    }

    fun saveMessageToKnowledge(text: String, isUser: Boolean) {
        viewModelScope.launch {
            val title = if (isUser) "سؤال محفوظ: ${text.take(36)}" else "خلاصة من المحادثة: ${text.take(36)}"
            val res = repo.addTextKnowledgeSmart(
                title = title,
                content = text,
                collectionId = _chatCollectionFilterId.value ?: 1L,
                sourceType = SourceType.CHAT_SAVE,
                autoOrganize = _settings.value.autoOrganizeOnSave,
                allowAutoCategorize = _chatCollectionFilterId.value == null
            )
            showToast(res.statusMessageAr)
            if (!res.wasDuplicate) syncEmbeddingsSilently()
        }
    }

    // --- Knowledge Item Actions ---
    fun openItemById(id: Long) {
        viewModelScope.launch {
            val item = repo.getItemById(id)
            if (item != null) _openedItem.value = item
            else showToast("هذا المصدر لم يعد موجوداً")
        }
    }

    fun openItem(item: KnowledgeItemEntity) { _openedItem.value = item }
    fun closeItemDetail() { _openedItem.value = null }

    fun addNote(title: String, content: String, collectionId: Long, tags: String, sourceType: SourceType = SourceType.NOTE) {
        if (content.isBlank()) {
            showToast("اكتب محتوى المعلومة أولاً")
            return
        }
        viewModelScope.launch {
            val res = repo.addTextKnowledgeSmart(
                title = title,
                content = content,
                collectionId = collectionId,
                sourceType = sourceType,
                tags = tags,
                autoOrganize = _settings.value.autoOrganizeOnSave,
                allowAutoCategorize = true
            )
            showToast(res.statusMessageAr)
            if (!res.wasDuplicate) syncEmbeddingsSilently()
        }
    }

    fun addFaq(question: String, answer: String, collectionId: Long, tags: String) {
        if (question.isBlank() || answer.isBlank()) {
            showToast("أدخل السؤال والجواب معاً")
            return
        }
        viewModelScope.launch {
            val res = repo.addTextKnowledgeSmart(
                title = question.trim(),
                content = "السؤال: ${question.trim()}\nالجواب: ${answer.trim()}",
                collectionId = collectionId,
                sourceType = SourceType.FAQ,
                tags = tags,
                autoOrganize = _settings.value.autoOrganizeOnSave,
                allowAutoCategorize = true
            )
            showToast(res.statusMessageAr)
            if (!res.wasDuplicate) syncEmbeddingsSilently()
        }
    }

    fun addUrl(url: String, collectionId: Long, tags: String) {
        if (url.isBlank()) {
            showToast("أدخل الرابط أولاً")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.ingestUrl(url, collectionId, tags).fold(
                    onSuccess = { showToast("تم حفظ الرابط وجلب محتواه ✓") },
                    onFailure = { showToast(it.message ?: "تعذر جلب الرابط") }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun ingestUris(uris: List<Uri>, collectionId: Long, forcedSourceType: SourceType? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                var ok = 0
                var failed = 0
                for (uri in uris) {
                    repo.ingestUri(uri, collectionId, _settings.value, forcedSourceType = forcedSourceType)
                        .onSuccess { ok++ }
                        .onFailure { failed++ }
                }
                val msg = when {
                    failed == 0 && ok == 1 -> "تم استيراد الملف ومعالجته ✓"
                    failed == 0 -> "تم استيراد $ok ملفات ✓"
                    else -> "تم حفظ $ok ملفات، وتعذر $failed"
                }
                showToast(msg)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun ingestRecordedAudio(file: File, collectionId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val displayName = "تسجيل صوتي ${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())}.m4a"
                repo.ingestLocalFile(
                    file = file,
                    displayName = displayName,
                    mimeType = "audio/mp4",
                    collectionId = collectionId,
                    settings = _settings.value,
                    forcedSourceType = SourceType.AUDIO
                )
                showToast("تم حفظ التسجيل الصوتي ومعالجته ✓")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateItem(item: KnowledgeItemEntity) {
        viewModelScope.launch {
            repo.updateItem(item)
            _openedItem.value = repo.getItemById(item.id)
            showToast("تم حفظ التعديلات ✓")
            syncEmbeddingsSilently()
        }
    }

    fun moveItemToCollection(item: KnowledgeItemEntity, collectionId: Long) {
        viewModelScope.launch {
            repo.updateItem(item.copy(collectionId = collectionId))
            showToast("تم نقل العنصر بنجاح ✓")
        }
    }

    fun autoSummarizeItem(item: KnowledgeItemEntity) {
        if (item.content.isBlank()) {
            showToast("لا يوجد نص لتلخيصه")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.autoSummarizeAndTag(item, _settings.value).fold(
                    onSuccess = { updated ->
                        _openedItem.value = updated
                        showToast("تم التلخيص والوسم تلقائياً بالذكاء ✓")
                    },
                    onFailure = { showToast(it.message ?: "تعذر التلخيص") }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun togglePin(item: KnowledgeItemEntity) {
        viewModelScope.launch {
            repo.updateItem(item.copy(isPinned = !item.isPinned))
            _openedItem.value = repo.getItemById(item.id)
        }
    }

    fun retryExtraction(item: KnowledgeItemEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val msg = repo.processPendingItem(item, _settings.value)
                _openedItem.value = repo.getItemById(item.id)
                showToast(msg)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun processAllPending() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val (ok, fail) = repo.processAllPending(_settings.value)
                showToast(
                    when {
                        ok == 0 && fail == 0 -> "لا توجد عناصر معلّقة حالياً"
                        fail == 0 -> "تمت معالجة $ok عناصر بنجاح ✓"
                        else -> "تمت معالجة $ok، وبقي $fail يحتاج مراجعة أو إنترنت"
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun deleteItem(item: KnowledgeItemEntity) {
        viewModelScope.launch {
            repo.deleteItem(item)
            if (_openedItem.value?.id == item.id) _openedItem.value = null
            showToast("تم حذف المعلومة")
        }
    }

    // --- Collections ---
    fun addCollection(name: String, description: String, colorHex: String) {
        if (name.isBlank()) {
            showToast("أدخل اسم القسم")
            return
        }
        viewModelScope.launch {
            repo.createCollection(name, description, colorHex)
            showToast("تم إنشاء القسم «${name.trim()}» ✓")
        }
    }

    fun updateCollection(collection: CollectionEntity) {
        viewModelScope.launch {
            repo.updateCollection(collection)
            showToast("تم تحديث القسم ✓")
        }
    }

    fun deleteCollection(collection: CollectionEntity) {
        viewModelScope.launch {
            repo.deleteCollection(collection)
            if (_libraryCollectionId.value == collection.id) _libraryCollectionId.value = null
            if (_chatCollectionFilterId.value == collection.id) _chatCollectionFilterId.value = null
            showToast("تم حذف القسم ونقل محتواه إلى «عام»")
        }
    }

    // --- Settings & Backup ---
    fun updateSettings(newState: AppSettingsState) {
        val prev = _settings.value
        _settings.value = newState
        settingsStore.save(newState)
        _connectionTestStatus.value = null
        if (prev.floatingOrbEnabled != newState.floatingOrbEnabled) {
            com.alisalah.mind.data.agent.MindAccessibilityService.refreshOverlayFromSettings()
        }
        if (prev.dailyBriefEnabled != newState.dailyBriefEnabled ||
            prev.dailyBriefHour != newState.dailyBriefHour ||
            prev.dailyBriefMinute != newState.dailyBriefMinute
        ) {
            DailyBriefScheduler.scheduleOrCancel(
                app,
                newState.dailyBriefEnabled,
                newState.dailyBriefHour,
                newState.dailyBriefMinute
            )
        }
    }

    fun testAiConnection() {
        viewModelScope.launch {
            _connectionTestStatus.value = "جارٍ اختبار الاتصال..."
            val provider = AiProviderFactory.createActive(_settings.value)
            _connectionTestStatus.value = when (val res = provider.testConnection()) {
                is AiOutcome.Success -> res.value
                is AiOutcome.Error -> "⚠ ${res.messageAr}"
            }
        }
    }

    fun previewVoice(targetSettings: AppSettingsState = _settings.value) {
        stopVoicePreview()
        val modelId = targetSettings.voiceEngine.modelId
        if (targetSettings.voiceEngine == VoiceEngine.DEVICE || modelId == null) {
            showToast("اختر محرك Gemini 3.8 TTS أولاً لتجربة الصوت البشري")
            return
        }
        if (targetSettings.geminiApiKey.isBlank()) {
            showToast("أضف مفتاح Gemini API أولاً لتجربة الصوت")
            return
        }
        val cancelFlag = AtomicBoolean(false)
        voicePreviewCancel = cancelFlag
        _isPreviewingVoice.value = true
        val sampleName = targetSettings.assistantName.ifBlank { "يزن" }
        val userNamePart = targetSettings.userName.trim().takeIf { it.isNotBlank() }?.let { " يا $it" }.orEmpty()
        val sampleText = "أهلاً$userNamePart، أنا $sampleName. هذا هو صوتي الجديد بعد تفعيل Gemini 3.8 TTS. كيف أقدر أساعدك اليوم؟"
        voicePreviewJob = viewModelScope.launch {
            try {
                val (res, _) = GeminiTtsClient.streamAndPlay(
                    apiKey = targetSettings.geminiApiKey,
                    modelName = modelId,
                    text = sampleText,
                    voiceName = targetSettings.geminiTtsVoice,
                    style = targetSettings.geminiTtsStyle,
                    cancelled = cancelFlag
                )
                if (!cancelFlag.get() && res is AiOutcome.Error) {
                    showToast(res.messageAr)
                }
            } finally {
                if (voicePreviewCancel === cancelFlag) {
                    _isPreviewingVoice.value = false
                }
            }
        }
    }

    fun stopVoicePreview() {
        voicePreviewCancel.set(true)
        voicePreviewJob?.cancel()
        voicePreviewJob = null
        _isPreviewingVoice.value = false
    }

    fun designCustomVoice(displayName: String, description: String, gender: String) {
        val current = _settings.value
        if (current.geminiApiKey.isBlank()) {
            showToast("أضف مفتاح Gemini API أولاً لتصميم الصوت")
            return
        }
        if (description.isBlank()) {
            showToast("اكتب وصف الصوت الذي تريده أولاً")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                when (
                    val res = GeminiTtsClient.designVoice(
                        apiKey = current.geminiApiKey,
                        displayName = displayName.ifBlank { "Yazan Custom Voice" },
                        description = description,
                        gender = gender,
                        languageCode = "ar"
                    )
                ) {
                    is AiOutcome.Error -> showToast(res.messageAr)
                    is AiOutcome.Success -> {
                        val designed = res.value
                        val updated = current.copy(
                            voiceEngine = if (current.voiceEngine == VoiceEngine.DEVICE) {
                                VoiceEngine.GEMINI_FLASH
                            } else current.voiceEngine,
                            geminiTtsVoice = designed.voiceId
                        )
                        updateSettings(updated)
                        showToast("تم تصميم وحفظ صوت «${designed.displayName}» ✓")
                        val sample = designed.sampleWavBase64
                        if (!sample.isNullOrBlank()) {
                            stopVoicePreview()
                            val cancelFlag = AtomicBoolean(false)
                            voicePreviewCancel = cancelFlag
                            _isPreviewingVoice.value = true
                            voicePreviewJob = viewModelScope.launch {
                                try {
                                    GeminiTtsClient.playWavBase64(sample, cancelFlag)
                                } finally {
                                    if (voicePreviewCancel === cancelFlag) {
                                        _isPreviewingVoice.value = false
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun analyzeVaultOrganization() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                _organizationPlan.value = repo.analyzeVaultOrganization()
            } finally { _isBusy.value = false }
        }
    }

    fun dismissOrganizationPlan() {
        _organizationPlan.value = null
    }

    fun applyOrganizationPlan() {
        val plan = _organizationPlan.value ?: return
        _organizationPlan.value = null
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val (merged, moved) = repo.applyVaultOrganizationPlan(plan)
                showToast("تم التنظيف والفرز: دمج $merged مكرّر ونقل $moved عنصر ✓")
                syncEmbeddingsSilently()
            } finally { _isBusy.value = false }
        }
    }

    fun runAiAutoOrganize() {
        _organizationPlan.value = null
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.runAiAutoOrganize(_settings.value).fold(
                    onSuccess = { count ->
                        if (count == 0) showToast("مكتبتك مرتبة ومنظمة بالفعل ✓")
                        else showToast("تم ترتيب ووسم $count عنصر بالذكاء الاصطناعي ✓")
                    },
                    onFailure = { showToast(it.message ?: "تعذر التنظيم الذكي بالذكاء") }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun addOrUpdateMcpServer(name: String, url: String, authToken: String) {
        val cleanName = name.trim().ifBlank { "خادم MCP" }
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            showToast("أدخل رابط MCP يبدأ بـ https:// أو http://")
            return
        }
        val newServer = McpServerConfig(
            id = "srv_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            url = cleanUrl,
            authToken = authToken.trim(),
            enabled = true,
            cachedTools = emptyList()
        )
        val updatedList = _mcpServers.value + newServer
        persistMcpServers(updatedList)
        testMcpServer(newServer)
    }

    fun toggleMcpServer(serverId: String, enabled: Boolean) {
        val updatedList = _mcpServers.value.map { if (it.id == serverId) it.copy(enabled = enabled) else it }
        persistMcpServers(updatedList)
    }

    fun deleteMcpServer(serverId: String) {
        val updatedList = _mcpServers.value.filterNot { it.id == serverId }
        persistMcpServers(updatedList)
        showToast("تم حذف خادم MCP")
    }

    fun testMcpServer(server: McpServerConfig) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                when (val res = McpClient.discoverTools(server)) {
                    is AiOutcome.Error -> showToast(res.messageAr)
                    is AiOutcome.Success -> {
                        val updatedList = _mcpServers.value.map {
                            if (it.id == server.id) it.copy(cachedTools = res.value) else it
                        }
                        persistMcpServers(updatedList)
                        showToast("متصل بـ «${server.name}» — تم اكتشاف ${res.value.size} أداة ✓")
                    }
                }
            } finally { _isBusy.value = false }
        }
    }

    private fun persistMcpServers(list: List<McpServerConfig>) {
        _mcpServers.value = list
        val json = McpJsonCodec.serialize(list)
        updateSettings(_settings.value.copy(mcpServersJson = json))
    }

    fun indexSemanticEmbeddings() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.indexMissingEmbeddings(_settings.value).fold(
                    onSuccess = { count ->
                        if (count == 0) showToast("جميع المقاطع مفهرسة دلالياً بالفعل ✓")
                        else showToast("تمت فهرسة $count مقطع للبحث الدلالي الذكي ✓")
                    },
                    onFailure = { showToast(it.message ?: "تعذرت فهرسة البحث الدلالي") }
                )
            } finally { _isBusy.value = false }
        }
    }

    private fun syncEmbeddingsSilently() {
        val current = _settings.value
        if (!current.semanticSearchEnabled || current.geminiApiKey.isBlank()) return
        viewModelScope.launch {
            repo.indexMissingEmbeddings(current, maxChunks = 40)
        }
    }

    fun startLiveCall() {
        if (isVoiceRunning.value) setAlwaysOnVoice(false) // release microphone cleanly
        liveCallManager.startCall(_settings.value)
    }

    fun toggleLiveMute() = liveCallManager.toggleMute()

    fun sendLiveCameraFrame(jpegBytes: ByteArray) = liveCallManager.sendVisionFrame(jpegBytes)

    fun endLiveCall() = liveCallManager.stopCall()

    fun startDeepResearch(topic: String) {
        cancelDeepResearch()
        val cancelFlag = AtomicBoolean(false)
        deepResearchCancel = cancelFlag
        deepResearchJob = viewModelScope.launch {
            _deepResearchStatus.value = "جارٍ بدء البحث المعمّق..."
            val res = DeepResearchClient.runBackgroundResearch(
                apiKey = _settings.value.geminiApiKey,
                topic = topic,
                cancelled = cancelFlag,
                onStatus = { _deepResearchStatus.value = it }
            )
            when (res) {
                is AiOutcome.Error -> {
                    if (!cancelFlag.get()) showToast(res.messageAr)
                }
                is AiOutcome.Success -> {
                    val saved = repo.addTextKnowledgeSmart(
                        title = "بحث معمّق: ${topic.trim().take(50)}",
                        content = res.value,
                        collectionId = 4L,
                        sourceType = SourceType.NOTE,
                        tags = "بحث معمّق,تقرير",
                        autoOrganize = true,
                        allowAutoCategorize = false
                    )
                    showToast("اكتمل التقرير وحُفظ في «دراسة ومراجع» ✓")
                    syncEmbeddingsSilently()
                    openItemById(saved.itemId)
                }
            }
            if (deepResearchCancel === cancelFlag) _deepResearchStatus.value = null
        }
    }

    fun cancelDeepResearch() {
        deepResearchCancel.set(true)
        deepResearchJob?.cancel()
        deepResearchJob = null
        _deepResearchStatus.value = null
    }

    override fun onCleared() {
        stopVoicePreview()
        cancelDeepResearch()
        liveCallManager.release()
        super.onCleared()
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                BackupManager.exportToUri(app, app.database.mindDao(), uri).fold(
                    onSuccess = { s ->
                        showToast("تم تصدير النسخة الاحتياطية (${s.items} معلومة، ${s.sessions} محادثة) ✓")
                    },
                    onFailure = { showToast("فشل التصدير: ${it.message}") }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                BackupManager.importFromUri(app, app.database.mindDao(), uri).fold(
                    onSuccess = { s ->
                        showToast("تم الاستيراد (${s.items} معلومة جديدة، ${s.collections} قسم جديد) ✓")
                    },
                    onFailure = { showToast("فشل الاستيراد: ${it.message}") }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    // --- Niko Hub Actions ---
    fun setAlwaysOnVoice(enabled: Boolean) {
        val updated = _settings.value.copy(alwaysOnVoiceEnabled = enabled)
        updateSettings(updated)
        if (enabled) {
            runCatching { NikoVoiceService.start(app) }
                .onSuccess { showToast("تم تشغيل يزن الصوتي 24 ساعة ✓") }
                .onFailure { showToast("تعذر التشغيل: ${it.message}") }
        } else {
            NikoVoiceService.stop(app)
            showToast("تم إيقاف الاستماع المستمر")
        }
    }

    fun savePerson(person: PersonProfileEntity) {
        viewModelScope.launch {
            repo.savePerson(person)
            showToast("تم حفظ بيانات «${person.name}» ✓")
        }
    }

    fun deletePerson(person: PersonProfileEntity) {
        viewModelScope.launch {
            repo.deletePerson(person)
            showToast("تم حذف جهة الشخص")
        }
    }

    fun clearCapturedEvents() {
        viewModelScope.launch {
            repo.clearCapturedEvents()
            showToast("تم مسح سجل الإشعارات المحفوظ")
        }
    }

    fun syncContacts() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.syncContacts().fold(
                    onSuccess = { count -> showToast("تم استيراد/دمج $count جهة اتصال ✓") },
                    onFailure = { showToast("تعذر قراءة جهات الاتصال: ${it.message}") }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun syncCallLog() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.syncCallLog().fold(
                    onSuccess = { count -> showToast("تم تحليل $count مكالمة وترتيب أكثر الأشخاص تواصلاً ✓") },
                    onFailure = { showToast("تعذر قراءة سجل المكالمات: ${it.message}") }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun syncSms() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.syncSmsToKnowledge(
                    collectionId = 2L,
                    allowRootFallback = _settings.value.rootEnabled
                ).fold(
                    onSuccess = { count -> showToast("تم استيراد $count رسالة SMS آمنة (وحُجبت رموز OTP تلقائياً) ✓") },
                    onFailure = { showToast(it.message ?: "تعذر قراءة الرسائل") }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun syncCalendar() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.syncCalendarToKnowledge(collectionId = 2L).fold(
                    onSuccess = { count -> showToast("تم تحديث $count موعد من التقويم ✓") },
                    onFailure = { showToast("تعذر قراءة التقويم: ${it.message}") }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun checkRoot() {
        viewModelScope.launch {
            _rootStatusText.value = "جارٍ فحص صلاحية الروت..."
            val ok = RootBridge.checkRootAccess()
            _rootStatusText.value = if (ok) "صلاحية الروت متاحة ومفعّلة ✓" else "لم يتم منح صلاحية الروت للتطبيق"
        }
    }

    fun scanRootFolder(path: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.scanRootFolderToKnowledge(path).fold(
                    onSuccess = { count ->
                        _rootStatusText.value = "تمت فهرسة محتوى $count ملف نصي آمن ✓"
                        showToast("تمت فهرسة محتوى $count ملف نصي آمن ✓")
                    },
                    onFailure = {
                        _rootStatusText.value = "⚠ ${it.message}"
                        showToast(it.message ?: "تعذر فحص المجلد")
                    }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun indexFullStorageCatalog() {
        viewModelScope.launch {
            _isBusy.value = true
            _rootStatusText.value = "جارٍ فهرسة كل ملفات الذاكرة الداخلية..."
            try {
                repo.indexFullStorageCatalog("/storage/emulated/0").fold(
                    onSuccess = { count ->
                        _rootStatusText.value = "تمت فهرسة $count ملف في الذاكرة الكاملة بنجاح ✓"
                        showToast("تمت فهرسة $count ملف بنجاح ✓")
                        _catalogSearchResults.value = repo.searchFileCatalog("", limit = 10)
                    },
                    onFailure = {
                        _rootStatusText.value = "⚠ ${it.message}"
                        showToast(it.message ?: "تعذرت فهرسة الذاكرة")
                    }
                )
            } finally { _isBusy.value = false }
        }
    }

    fun searchCatalog(query: String) {
        viewModelScope.launch {
            _catalogSearchResults.value = if (query.isBlank()) emptyList()
            else repo.searchFileCatalog(query, limit = 20)
        }
    }

    fun executeNikoAction(action: NikoAction) {
        if (action.type == NikoActionType.SAVE_MEMORY) {
            addNote(
                title = action.title.ifBlank { "ذاكرة من يزن" },
                content = action.text,
                collectionId = 2L,
                tags = "يزن,ذاكرة",
                sourceType = SourceType.CHAT_SAVE
            )
            return
        }
        NikoActionExecutor.execute(app, action).fold(
            onSuccess = { showToast(it) },
            onFailure = { showToast("تعذر تنفيذ الإجراء: ${it.message}") }
        )
    }
}
