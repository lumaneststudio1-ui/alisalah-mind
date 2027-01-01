package com.alisalah.mind.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.CitedSource
import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.MessageRole
import com.alisalah.mind.data.niko.NikoAction
import com.alisalah.mind.data.niko.NikoActionParser
import com.alisalah.mind.data.niko.NikoActionType
import com.alisalah.mind.data.rag.RagPromptBuilder
import com.alisalah.mind.ui.components.MarkdownRichText
import com.alisalah.mind.ui.components.MindTtsManager
import com.alisalah.mind.ui.components.SourceBadge
import com.alisalah.mind.ui.theme.GalaxyAiBadge
import com.alisalah.mind.ui.theme.LocalOneUiDark
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.theme.OneUiSettingsDivider
import com.alisalah.mind.ui.theme.oneUiBounceClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    settings: AppSettingsState,
    collections: List<CollectionEntity>,
    messages: List<ChatMessageEntity>,
    collectionFilterId: Long?,
    strictMode: Boolean,
    isSending: Boolean,
    isVoiceRunning: Boolean,
    streamingText: String,
    streamingSources: List<CitedSource>,
    onOpenDrawer: () -> Unit,
    onSelectCollectionFilter: (Long?) -> Unit,
    onToggleStrictMode: (Boolean) -> Unit,
    onSend: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onRegenerate: (ChatMessageEntity) -> Unit,
    onNewChat: () -> Unit,
    onOpenSource: (Long) -> Unit,
    onExecuteAction: (NikoAction) -> Unit,
    onSaveMessageToVault: (String, Boolean) -> Unit,
    onOpenAddSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onCopied: (String) -> Unit,
    onVoiceError: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val isDark = LocalOneUiDark.current

    var inputText by remember { mutableStateOf("") }
    var showScopeSheet by remember { mutableStateOf(false) }
    var openedSourcesList by remember { mutableStateOf<List<CitedSource>?>(null) }
    var speakingMsgId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()

    val tts = remember {
        MindTtsManager(context) { speaking, id ->
            speakingMsgId = if (speaking) id else null
        }
    }
    DisposableEffect(Unit) { onDispose { tts.release() } }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull().orEmpty().trim()
            if (spoken.isNotEmpty()) {
                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
            }
        }
    }

    LaunchedEffect(messages.size, streamingText.length, isSending) {
        val total = messages.size + if (isSending) 1 else 0
        if (total > 0) {
            runCatching { listState.scrollToItem(total - 1) }
        }
    }

    // Scope & Mode Picker Sheet (clean replacement for permanent chip bar!)
    if (showScopeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showScopeSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("إعدادات المحادثة", style = MaterialTheme.typography.titleLarge)

                OneUiCard(color = MaterialTheme.colorScheme.surfaceContainerHigh, corner = 22.dp) {
                    ScopeRow(
                        title = "معلوماتي فقط (صارم)",
                        subtitle = "يجيب حصرياً من بياناتك دون تأليف",
                        selected = strictMode,
                        icon = Icons.Rounded.Lock
                    ) {
                        onToggleStrictMode(true)
                        showScopeSheet = false
                    }
                    OneUiSettingsDivider(startPadding = 54.dp)
                    ScopeRow(
                        title = "هجين ذكي",
                        subtitle = "معلوماتك أولاً + المعرفة العامة عند الحاجة",
                        selected = !strictMode,
                        icon = Icons.Rounded.Public
                    ) {
                        onToggleStrictMode(false)
                        showScopeSheet = false
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("نطاق البحث في الأقسام", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

                OneUiCard(color = MaterialTheme.colorScheme.surfaceContainerHigh, corner = 22.dp) {
                    CollectionScopeRow("كل الأقسام", collectionFilterId == null) {
                        onSelectCollectionFilter(null)
                        showScopeSheet = false
                    }
                    collections.forEach { col ->
                        OneUiSettingsDivider(startPadding = 16.dp)
                        CollectionScopeRow(col.name, collectionFilterId == col.id) {
                            onSelectCollectionFilter(col.id)
                            showScopeSheet = false
                        }
                    }
                }
            }
        }
    }

    // Sources Detail Sheet (clean replacement for permanent source carousel!)
    openedSourcesList?.let { sources ->
        ModalBottomSheet(
            onDismissRequest = { openedSourcesList = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("المصادر (${sources.size})", style = MaterialTheme.typography.titleLarge)
                sources.forEach { src ->
                    OneUiCard(
                        onClick = {
                            openedSourcesList = null
                            if (src.itemId > 0) onOpenSource(src.itemId)
                        },
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        corner = 20.dp,
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "[${src.index}]",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(8.dp))
                            SourceBadge(src.sourceType)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                src.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (src.snippet.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                src.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    val activeColName = collections.firstOrNull { it.id == collectionFilterId }?.name

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Ultra-Clean ChatGPT-Style Top Header (3 items ONLY)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(
                    Icons.Rounded.Menu,
                    contentDescription = "القائمة",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { showScopeSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isVoiceRunning) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF13A55A))
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = buildString {
                            append(settings.assistantName)
                            if (activeColName != null) append(" • $activeColName")
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "تغيير النطاق والوضع",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            IconButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNewChat()
            }) {
                Icon(
                    Icons.Rounded.EditNote,
                    contentDescription = "محادثة جديدة",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        // Calm Spacious Messages Area
        if (messages.isEmpty() && !isSending) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val greeting = if (settings.userName.isNotBlank()) {
                        val firstName = settings.userName.trim().substringBefore(' ')
                        "بماذا أساعدك يا $firstName؟"
                    } else {
                        "بماذا أساعدك اليوم؟"
                    }
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    if (!settings.hasActiveCredentials) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "أضف مفتاح Gemini API من الإعدادات للذكاء السحابي",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenSettings)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (strictMode) "وضع معلوماتي فقط" else "وضع هجين ذكي",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showScopeSheet = true }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatMessageRow(
                        message = msg,
                        isDark = isDark,
                        isSpeaking = speakingMsgId == msg.id,
                        onOpenSource = onOpenSource,
                        onShowSources = { srcs -> openedSourcesList = srcs },
                        onExecuteAction = onExecuteAction,
                        onCopy = {
                            val clean = if (msg.role == MessageRole.USER) msg.content
                            else NikoActionParser.parse(msg.content).visibleText
                            clipboard.setText(AnnotatedString(clean))
                            onCopied("تم النسخ")
                        },
                        onCodeCopied = { onCopied("تم نسخ الكود ✓") },
                        onSaveToVault = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSaveMessageToVault(msg.content, msg.role == MessageRole.USER)
                        },
                        onToggleSpeak = { tts.toggleSpeak(msg.id, msg.content) },
                        onRegenerate = { onRegenerate(msg) }
                    )
                }

                if (isSending) {
                    item(key = "streaming_reply") {
                        StreamingReplyRow(
                            text = streamingText,
                            sources = streamingSources,
                            onOpenSource = onOpenSource,
                            onShowSources = { openedSourcesList = streamingSources }
                        )
                    }
                }
            }
        }

        // Single Clean ChatGPT-Style Bottom Composer (ZERO bottom nav bar clutter!)
        Surface(
            color = if (isDark) Color(0xFF1C1C1E) else Color.White,
            shape = RoundedCornerShape(30.dp),
            shadowElevation = if (isDark) 0.dp else 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 6.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = onOpenAddSheet,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "إضافة معلومة أو ملف",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = "اسأل ${settings.assistantName}...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(4.dp))
                when {
                    isSending -> {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onBackground)
                                .oneUiBounceClick(scaleDown = 0.88f, onClick = onStopGeneration),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = "إيقاف",
                                tint = MaterialTheme.colorScheme.background,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    inputText.isBlank() -> {
                        IconButton(
                            onClick = {
                                runCatching {
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
                                        putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدث بسؤالك...")
                                    }
                                    voiceLauncher.launch(intent)
                                }.onFailure {
                                    onVoiceError("خدمة الإملاء الصوتي غير متوفرة على الجهاز")
                                }
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = "إملاء صوتي",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onBackground)
                                .oneUiBounceClick(scaleDown = 0.88f) {
                                    val text = inputText.trim()
                                    if (text.isNotEmpty()) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        inputText = ""
                                        onSend(text)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.ArrowUpward,
                                contentDescription = "إرسال",
                                tint = MaterialTheme.colorScheme.background,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageRow(
    message: ChatMessageEntity,
    isDark: Boolean,
    isSpeaking: Boolean,
    onOpenSource: (Long) -> Unit,
    onShowSources: (List<CitedSource>) -> Unit,
    onExecuteAction: (NikoAction) -> Unit,
    onCopy: () -> Unit,
    onCodeCopied: () -> Unit,
    onSaveToVault: () -> Unit,
    onToggleSpeak: () -> Unit,
    onRegenerate: () -> Unit
) {
    val isUser = message.role == MessageRole.USER
    if (isUser) {
        val bubbleBg = if (isDark) Color(0xFF222328) else Color(0xFFE7EBF2)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = bubbleBg,
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
        }
        return
    }

    // AI Reply: full width directly on background — calm ChatGPT reading experience!
    val parsedReply = remember(message.content) { NikoActionParser.parse(message.content) }
    val sources = remember(message.sourcesJson) { RagPromptBuilder.deserializeSources(message.sourcesJson) }

    Column(modifier = Modifier.fillMaxWidth()) {
        MarkdownRichText(
            markdown = parsedReply.visibleText,
            textColor = MaterialTheme.colorScheme.onBackground,
            linkColor = MaterialTheme.colorScheme.primary,
            onCitationClick = { num ->
                sources.firstOrNull { it.index == num }?.itemId?.let(onOpenSource)
            },
            onCodeCopied = onCodeCopied
        )

        if (parsedReply.actions.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            parsedReply.actions.forEach { action ->
                OneUiCard(
                    color = MaterialTheme.colorScheme.surface,
                    corner = 22.dp,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = action.type.labelAr + if (action.recipient.isNotBlank()) " — ${action.recipient}" else "",
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (action.title.isNotBlank()) {
                        Text(action.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (action.text.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            action.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OneUiPillButton(
                        text = if (action.type == NikoActionType.SAVE_MEMORY) "حفظ في الذاكرة" else "تأكيد وتنفيذ",
                        onClick = { onExecuteAction(action) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                Icons.Rounded.ContentCopy,
                contentDescription = "نسخ",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp).clickable(onClick = onCopy)
            )
            Icon(
                if (isSpeaking) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                contentDescription = "قراءة صوتية",
                tint = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).clickable(onClick = onToggleSpeak)
            )
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = "إعادة التوليد",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp).clickable(onClick = onRegenerate)
            )
            Icon(
                Icons.Rounded.BookmarkBorder,
                contentDescription = "حفظ في المعرفة",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp).clickable(onClick = onSaveToVault)
            )
            if (sources.isNotEmpty()) {
                Surface(
                    onClick = { onShowSources(sources) },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "المصادر (${sources.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingReplyRow(
    text: String,
    sources: List<CitedSource>,
    onOpenSource: (Long) -> Unit,
    onShowSources: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (text.isBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GalaxyAiBadge(size = 18.dp, animating = true)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "جارٍ التفكير...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val liveVisible = remember(text) {
                val idx = text.indexOf("<<<ACTION")
                if (idx >= 0) text.substring(0, idx).trim() else text
            }
            MarkdownRichText(
                markdown = liveVisible,
                textColor = MaterialTheme.colorScheme.onBackground,
                linkColor = MaterialTheme.colorScheme.primary,
                showCursor = true,
                onCitationClick = { num ->
                    sources.firstOrNull { it.index == num }?.itemId?.let(onOpenSource)
                }
            )
        }
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                onClick = onShowSources,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = "المصادر (${sources.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ScopeRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CollectionScopeRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
