package com.alisalah.mind.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoteAlt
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.ChatSessionEntity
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
import com.alisalah.mind.ui.components.formatRelativeDate
import com.alisalah.mind.ui.theme.GalaxyAiBadge
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiChip
import com.alisalah.mind.ui.theme.OneUiCircularIconButton
import com.alisalah.mind.ui.theme.OneUiIconBadge
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.theme.oneUiBadgeColors
import com.alisalah.mind.ui.theme.oneUiBounceClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    settings: AppSettingsState,
    collections: List<CollectionEntity>,
    sessions: List<ChatSessionEntity>,
    activeSessionId: Long?,
    messages: List<ChatMessageEntity>,
    collectionFilterId: Long?,
    strictMode: Boolean,
    isSending: Boolean,
    streamingText: String,
    streamingSources: List<CitedSource>,
    totalItemsCount: Int,
    onSelectCollectionFilter: (Long?) -> Unit,
    onToggleStrictMode: (Boolean) -> Unit,
    onSend: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onRegenerate: (ChatMessageEntity) -> Unit,
    onNewChat: () -> Unit,
    onSelectSession: (ChatSessionEntity) -> Unit,
    onDeleteSession: (ChatSessionEntity) -> Unit,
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
    var inputText by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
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
        val totalCount = messages.size + if (isSending) 1 else 0
        if (totalCount > 0) {
            runCatching { listState.scrollToItem(totalCount - 1) }
        }
    }

    if (showHistory) {
        ModalBottomSheet(
            onDismissRequest = { showHistory = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("سجل المحادثات", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    OneUiPillButton(
                        text = "جديدة",
                        leadingIcon = Icons.Rounded.Add,
                        onClick = {
                            onNewChat()
                            showHistory = false
                        }
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (sessions.isEmpty()) {
                    Text(
                        "لا توجد محادثات سابقة بعد.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    sessions.forEach { s ->
                        OneUiCard(
                            onClick = {
                                onSelectSession(s)
                                showHistory = false
                            },
                            color = if (s.id == activeSessionId) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            corner = 20.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        s.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        formatRelativeDate(s.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteSession(s) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "حذف",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // One UI Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GalaxyAiBadge(size = 42.dp, animating = isSending)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = settings.assistantName,
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = when {
                        isSending -> "يبحث في معلوماتك ويجيب..."
                        settings.hasActiveCredentials -> "هجين مباشر • ${settings.activeModel}"
                        else -> "وضع البحث المحلي • بدون نت"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSending) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OneUiCircularIconButton(
                icon = Icons.Rounded.History,
                contentDescription = "السجل",
                onClick = { showHistory = true }
            )
            Spacer(Modifier.width(8.dp))
            OneUiCircularIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "محادثة جديدة",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNewChat()
                }
            )
        }

        // Strict/Hybrid + Collection scope pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OneUiChip(
                label = if (strictMode) "معلوماتي فقط" else "هجين ذكي",
                selected = strictMode,
                leadingIcon = if (strictMode) Icons.Rounded.Lock else Icons.Rounded.Public,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleStrictMode(!strictMode)
                }
            )
            OneUiChip(
                label = "كل الأقسام",
                selected = collectionFilterId == null,
                onClick = { onSelectCollectionFilter(null) }
            )
            collections.forEach { col ->
                OneUiChip(
                    label = col.name,
                    selected = collectionFilterId == col.id,
                    onClick = { onSelectCollectionFilter(col.id) }
                )
            }
        }

        AnimatedVisibility(visible = !settings.hasActiveCredentials, enter = fadeIn(), exit = fadeOut()) {
            OneUiCard(
                onClick = onOpenSettings,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                corner = 20.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "اضغط هنا لإضافة مفتاح Gemini API المجاني وتفعيل البث الفوري وقراءة الصور والصوت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Messages list OR Galaxy AI Bento Welcome
        if (messages.isEmpty() && !isSending) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GalaxyAiBadge(size = 64.dp, animating = false)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "أهلاً بك في ${settings.assistantName}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (totalItemsCount == 0) {
                        "غذّه بمعلوماتك، ملفاتك، صورك، وصوتياتك ليصبح ذكاءك الشخصي"
                    } else {
                        "لديك $totalItemsCount معلومة مفهرسة وجاهزة للإجابة الفورية"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(22.dp))

                // 2x2 Galaxy AI Quick Bento
                val blue = oneUiBadgeColors("blue")
                val green = oneUiBadgeColors("green")
                val orange = oneUiBadgeColors("orange")
                val pink = oneUiBadgeColors("pink")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoActionCard(
                        title = "أضف معلومة",
                        subtitle = "ملاحظة أو س&ج",
                        icon = Icons.Rounded.NoteAlt,
                        badgeBg = blue.background,
                        badgeTint = blue.tint,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAddSheet
                    )
                    BentoActionCard(
                        title = "لخّص معلوماتي",
                        subtitle = "أهم ما عندي",
                        icon = Icons.Rounded.Description,
                        badgeBg = green.background,
                        badgeTint = green.tint,
                        modifier = Modifier.weight(1f),
                        onClick = { onSend("لخّص لي أهم المعلومات المحفوظة عندي بشكل نقاط واضحة") }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoActionCard(
                        title = "اقرأ صورة",
                        subtitle = "فواتير ومستندات",
                        icon = Icons.Rounded.Image,
                        badgeBg = orange.background,
                        badgeTint = orange.tint,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAddSheet
                    )
                    BentoActionCard(
                        title = "سجّل صوتاً",
                        subtitle = "تفريغ تلقائي لنص",
                        icon = Icons.Rounded.Mic,
                        badgeBg = pink.background,
                        badgeTint = pink.tint,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAddSheet
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubbleItem(
                        message = msg,
                        isSpeaking = speakingMsgId == msg.id,
                        onOpenSource = onOpenSource,
                        onExecuteAction = onExecuteAction,
                        onCopy = {
                            val clean = if (msg.role == MessageRole.USER) msg.content else NikoActionParser.parse(msg.content).visibleText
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
                    item(key = "streaming_bubble") {
                        StreamingBubble(
                            text = streamingText,
                            sources = streamingSources,
                            onOpenSource = onOpenSource
                        )
                    }
                }
            }
        }

        // One UI Floating Pill Composer (leaves comfortable clearance above floating bottom nav)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(30.dp),
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 4.dp, bottom = 86.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OneUiCircularIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "إضافة",
                    size = 40.dp,
                    onClick = onOpenAddSheet
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = "اسأل من معلوماتك...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (!isSending && inputText.isBlank()) {
                    OneUiCircularIconButton(
                        icon = Icons.Rounded.Mic,
                        contentDescription = "إملاء صوتي",
                        size = 40.dp,
                        tint = MaterialTheme.colorScheme.primary,
                        background = MaterialTheme.colorScheme.primaryContainer,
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
                        }
                    )
                } else if (isSending) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                            .oneUiBounceClick(scaleDown = 0.88f, onClick = onStopGeneration),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            contentDescription = "إيقاف",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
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
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeBg: Color,
    badgeTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OneUiCard(
        modifier = modifier.oneUiBounceClick(onClick = onClick),
        contentPadding = PaddingValues(14.dp),
        corner = 24.dp
    ) {
        OneUiIconBadge(icon = icon, tint = badgeTint, background = badgeBg, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun StreamingBubble(
    text: String,
    sources: List<CitedSource>,
    onOpenSource: (Long) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                if (text.isBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GalaxyAiBadge(size = 20.dp, animating = true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "أفحص معلوماتك وأصيغ الإجابة...",
                            style = MaterialTheme.typography.bodySmall,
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
                        textColor = MaterialTheme.colorScheme.onSurface,
                        linkColor = MaterialTheme.colorScheme.primary,
                        showCursor = true,
                        onCitationClick = { num ->
                            sources.firstOrNull { it.index == num }?.itemId?.let(onOpenSource)
                        }
                    )
                }
            }
        }
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            SourcesCarousel(sources = sources, onOpenSource = onOpenSource)
        }
    }
}

@Composable
private fun ChatBubbleItem(
    message: ChatMessageEntity,
    isSpeaking: Boolean,
    onOpenSource: (Long) -> Unit,
    onExecuteAction: (NikoAction) -> Unit,
    onCopy: () -> Unit,
    onCodeCopied: () -> Unit,
    onSaveToVault: () -> Unit,
    onToggleSpeak: () -> Unit,
    onRegenerate: () -> Unit
) {
    val isUser = message.role == MessageRole.USER
    val parsedReply = remember(message.content, isUser) {
        if (isUser) null else NikoActionParser.parse(message.content)
    }
    val displayText = parsedReply?.visibleText ?: message.content
    val pendingActions = parsedReply?.actions.orEmpty()
    val sources: List<CitedSource> = remember(message.sourcesJson) {
        if (isUser) emptyList() else RagPromptBuilder.deserializeSources(message.sourcesJson)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 24.dp,
                topEnd = 24.dp,
                bottomStart = if (isUser) 24.dp else 8.dp,
                bottomEnd = if (isUser) 8.dp else 24.dp
            ),
            color = if (isUser) com.alisalah.mind.ui.theme.OneUiBlue else MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                if (isUser) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White
                    )
                } else {
                    MarkdownRichText(
                        markdown = displayText,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        linkColor = MaterialTheme.colorScheme.primary,
                        onCitationClick = { num ->
                            sources.firstOrNull { it.index == num }?.itemId?.let(onOpenSource)
                        },
                        onCodeCopied = onCodeCopied
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!isUser && !message.modelUsed.isNullOrBlank()) {
                        Text(
                            text = if (message.isOfflineFallback) "محلي بدون نت" else message.modelUsed,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "نسخ",
                        tint = if (isUser) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).clickable(onClick = onCopy)
                    )
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = "حفظ",
                        tint = if (isUser) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).clickable(onClick = onSaveToVault)
                    )
                    if (!isUser) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                            contentDescription = "قراءة صوتية",
                            tint = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp).clickable(onClick = onToggleSpeak)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "إعادة التوليد",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp).clickable(onClick = onRegenerate)
                        )
                    }
                }
            }
        }

        if (pendingActions.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            pendingActions.forEach { action ->
                OneUiCard(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    corner = 20.dp,
                    contentPadding = PaddingValues(13.dp),
                    modifier = Modifier.widthIn(max = 320.dp)
                ) {
                    Text(
                        text = action.type.labelAr + if (action.recipient.isNotBlank()) " — ${action.recipient}" else "",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (action.title.isNotBlank()) {
                        Text(
                            action.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (action.text.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            action.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OneUiPillButton(
                        text = when (action.type) {
                            NikoActionType.SAVE_MEMORY -> "حفظ في الذاكرة"
                            else -> "تأكيد وتنفيذ"
                        },
                        onClick = { onExecuteAction(action) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            SourcesCarousel(sources = sources, onOpenSource = onOpenSource)
        }
    }
}

@Composable
private fun SourcesCarousel(
    sources: List<CitedSource>,
    onOpenSource: (Long) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sources.forEach { src ->
            OneUiCard(
                onClick = { if (src.itemId > 0) onOpenSource(src.itemId) },
                corner = 18.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                modifier = Modifier.widthIn(max = 215.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "[${src.index}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(5.dp))
                    SourceBadge(src.sourceType)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = src.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
