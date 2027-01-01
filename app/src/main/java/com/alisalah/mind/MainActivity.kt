package com.alisalah.mind

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alisalah.mind.data.ingest.FileIngestHelper
import com.alisalah.mind.data.live.LiveCallState
import com.alisalah.mind.data.local.ChatSessionEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.local.ThemeMode
import com.alisalah.mind.ui.components.AddKnowledgeSheet
import com.alisalah.mind.ui.components.AudioRecordDialog
import com.alisalah.mind.ui.components.BiometricGate
import com.alisalah.mind.ui.components.ItemDetailSheet
import com.alisalah.mind.ui.components.LiveCallOverlay
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.screens.ChatScreen
import com.alisalah.mind.ui.screens.CollectionsScreen
import com.alisalah.mind.ui.screens.LibraryScreen
import com.alisalah.mind.ui.screens.NikoHubScreen
import com.alisalah.mind.ui.screens.SettingsScreen
import com.alisalah.mind.ui.state.MainTab
import com.alisalah.mind.ui.state.MindViewModel
import com.alisalah.mind.ui.theme.AliSalahMindTheme
import com.alisalah.mind.ui.theme.OneUiBlue
import com.alisalah.mind.ui.theme.isOneUiDark
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ExternalLaunchRequest(
    val id: Long,
    val startLive: Boolean = false,
    val askText: String? = null
)

class MainActivity : ComponentActivity() {

    private var externalLaunch by mutableStateOf<ExternalLaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        handleExternalIntent(intent)
        setContent {
            val vm: MindViewModel = viewModel()
            val settings by vm.settings.collectAsState()
            val dark = isOneUiDark(settings.themeMode, isSystemInDarkTheme())
            val view = LocalView.current
            LaunchedEffect(dark) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
            AliSalahMindTheme(themeMode = settings.themeMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MindRootScaffold(
                        vm = vm,
                        isDark = dark,
                        externalLaunch = externalLaunch,
                        onExternalLaunchHandled = { externalLaunch = null }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isInForeground = true
    }

    override fun onPause() {
        isInForeground = false
        super.onPause()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalIntent(intent)
    }

    private fun handleExternalIntent(incoming: android.content.Intent?) {
        if (incoming == null) return
        val ask = incoming.getStringExtra(EXTRA_ASK_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
        val isAssist = incoming.action == android.content.Intent.ACTION_ASSIST ||
            incoming.action == android.content.Intent.ACTION_VOICE_COMMAND
        if (ask != null || isAssist) {
            externalLaunch = ExternalLaunchRequest(
                id = System.nanoTime(),
                startLive = isAssist && ask == null,
                askText = ask
            )
            incoming.removeExtra(EXTRA_ASK_TEXT)
        }
    }

    companion object {
        const val EXTRA_ASK_TEXT = "com.alisalah.mind.extra.ASK_TEXT"

        @Volatile
        var isInForeground: Boolean = false
    }
}

@Composable
private fun MindRootScaffold(
    vm: MindViewModel,
    isDark: Boolean,
    externalLaunch: ExternalLaunchRequest? = null,
    onExternalLaunchHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by vm.selectedTab.collectAsState()
    val settings by vm.settings.collectAsState()
    val collections by vm.collections.collectAsState()
    val allItems by vm.allItems.collectAsState()
    val filteredItems by vm.filteredItems.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val activeSessionId by vm.activeSessionId.collectAsState()
    val messages by vm.messages.collectAsState()
    val chatCollectionFilterId by vm.chatCollectionFilterId.collectAsState()
    val chatStrictMode by vm.chatStrictMode.collectAsState()
    val libraryQuery by vm.libraryQuery.collectAsState()
    val libraryCollectionId by vm.libraryCollectionId.collectAsState()
    val librarySourceFilter by vm.librarySourceFilter.collectAsState()
    val librarySort by vm.librarySort.collectAsState()
    val vaultStats by vm.vaultStats.collectAsState()
    val embeddedChunkCount by vm.embeddedChunkCount.collectAsState()
    val isSending by vm.isSending.collectAsState()
    val streamingText by vm.streamingText.collectAsState()
    val streamingSources by vm.streamingSources.collectAsState()
    val agentStatusText by vm.agentStatusText.collectAsState()
    val mcpServers by vm.mcpServers.collectAsState()
    val liveCallState by vm.liveCallState.collectAsState()
    val liveCallStatus by vm.liveCallStatus.collectAsState()
    val liveUserTranscript by vm.liveUserTranscript.collectAsState()
    val liveAssistantTranscript by vm.liveAssistantTranscript.collectAsState()
    val liveIsMuted by vm.liveIsMuted.collectAsState()
    val deepResearchStatus by vm.deepResearchStatus.collectAsState()
    val isBusy by vm.isBusy.collectAsState()
    val toastMessage by vm.toastMessage.collectAsState()
    val connectionTestStatus by vm.connectionTestStatus.collectAsState()
    val isPreviewingVoice by vm.isPreviewingVoice.collectAsState()
    val openedItem by vm.openedItem.collectAsState()
    val organizationPlan by vm.organizationPlan.collectAsState()
    val people by vm.people.collectAsState()
    val recentEvents by vm.recentEvents.collectAsState()
    val isVoiceRunning by vm.isVoiceRunning.collectAsState()
    val voiceStatusText by vm.voiceStatusText.collectAsState()
    val voiceLastHeard by vm.voiceLastHeard.collectAsState()
    val rootStatusText by vm.rootStatusText.collectAsState()
    val fileCatalogCount by vm.fileCatalogCount.collectAsState()
    val catalogSearchResults by vm.catalogSearchResults.collectAsState()
    val pendingAttachments by vm.pendingAttachments.collectAsState()

    var showAddSheet by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var pendingCollectionId by remember { mutableLongStateOf(1L) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var cameraForChat by remember { mutableStateOf(false) }
    var cameraForLive by remember { mutableStateOf(false) }
    var isAppUnlocked by remember(settings.biometricLockEnabled) {
        mutableStateOf(!settings.biometricLockEnabled)
    }

    val liveMicPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startLiveCall()
        else vm.showToast("يلزم إذن الميكروفون لبدء المكالمة الحيّة")
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, settings.biometricLockEnabled) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (settings.biometricLockEnabled && event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                isAppUnlocked = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isAppUnlocked, settings.biometricLockEnabled) {
        if (settings.biometricLockEnabled && !isAppUnlocked) {
            val act = context as? android.app.Activity ?: return@LaunchedEffect
            if (BiometricGate.canAuthenticate(act)) {
                BiometricGate.promptUnlock(
                    activity = act,
                    onSuccess = { isAppUnlocked = true },
                    onError = { vm.showToast(it) }
                )
            } else {
                isAppUnlocked = true
            }
        }
    }

    fun startLiveCallWithPerm() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) vm.startLiveCall()
        else liveMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(externalLaunch?.id) {
        val req = externalLaunch ?: return@LaunchedEffect
        vm.selectTab(MainTab.CHAT)
        when {
            !req.askText.isNullOrBlank() -> vm.sendChatMessage(req.askText)
            req.startLive -> {
                if (settings.geminiApiKey.isNotBlank()) startLiveCallWithPerm()
                else vm.showToast("أضف مفتاح Gemini API لتشغيل المكالمة الحيّة")
            }
        }
        onExternalLaunchHandled()
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearToast()
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId, forcedSourceType = SourceType.IMAGE)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId, forcedSourceType = SourceType.AUDIO)
    }
    val chatImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.attachChatUris(uris)
    }
    val chatFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.attachChatUris(uris)
    }
    val chatAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.attachChatUris(uris)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        val forChat = cameraForChat
        val forLive = cameraForLive
        pendingCameraUri = null
        cameraForChat = false
        cameraForLive = false
        if (success && uri != null) {
            when {
                forLive -> {
                    val temp = File(context.cacheDir, "live_frame_${System.currentTimeMillis()}.jpg")
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { ins ->
                            temp.outputStream().use { out -> ins.copyTo(out) }
                        }
                        val bytes = FileIngestHelper.compressImageForUpload(temp)
                        if (bytes != null) vm.sendLiveCameraFrame(bytes)
                    }
                    runCatching { temp.delete() }
                }
                forChat -> vm.attachChatUris(listOf(uri))
                else -> vm.ingestUris(listOf(uri), pendingCollectionId, forcedSourceType = SourceType.IMAGE)
            }
        }
    }

    val liveImageFallbackPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val temp = File(context.cacheDir, "live_pick_${System.currentTimeMillis()}.jpg")
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    temp.outputStream().use { out -> ins.copyTo(out) }
                }
                val bytes = FileIngestHelper.compressImageForUpload(temp)
                if (bytes != null) vm.sendLiveCameraFrame(bytes)
            }
            runCatching { temp.delete() }
        }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showAudioDialog = true
        else vm.showToast("يحتاج التسجيل الصوتي إلى إذن الميكروفون")
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    fun launchCamera(collectionId: Long, forChat: Boolean = false, forLive: Boolean = false) {
        pendingCollectionId = collectionId
        cameraForChat = forChat
        cameraForLive = forLive
        runCatching {
            val camDir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File(camDir, "scan_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            pendingCameraUri = null
            cameraForChat = false
            cameraForLive = false
            vm.showToast("لا يوجد تطبيق كاميرا يدعم الالتقاط المباشر — اختر صورة من المعرض بدلاً من ذلك.")
            runCatching {
                when {
                    forLive -> liveImageFallbackPicker.launch("image/*")
                    forChat -> chatImagePicker.launch(arrayOf("image/*"))
                    else -> imagePicker.launch(arrayOf("image/*"))
                }
            }
        }
    }

    fun launchRecorder(collectionId: Long) {
        pendingCollectionId = collectionId
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) showAudioDialog = true
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun openDrawer() {
        scope.launch { drawerState.open() }
    }

    fun closeDrawerAnd(action: () -> Unit) {
        scope.launch {
            drawerState.close()
            action()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = if (isDark) Color(0xFF121214) else Color.White,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(305.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    // New Chat primary row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                closeDrawerAnd {
                                    vm.startNewChat()
                                    vm.selectTab(MainTab.CHAT)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("محادثة جديدة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }

                    Spacer(Modifier.height(6.dp))

                    // Clean sections (replaces cluttered 5-tab bottom bar!)
                    DrawerNavRow(
                        icon = Icons.Rounded.LibraryBooks,
                        label = "قاعدة المعرفة",
                        badgeText = allItems.size.takeIf { it > 0 }?.toString(),
                        hasAlertDot = (vaultStats.pendingItems + vaultStats.errorItems) > 0,
                        selected = selectedTab == MainTab.LIBRARY
                    ) { closeDrawerAnd { vm.selectTab(MainTab.LIBRARY) } }

                    DrawerNavRow(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "يزن والصوت 24 ساعة",
                        activeDotColor = if (isVoiceRunning) Color(0xFF13A55A) else null,
                        selected = selectedTab == MainTab.NIKO
                    ) { closeDrawerAnd { vm.selectTab(MainTab.NIKO) } }

                    DrawerNavRow(
                        icon = Icons.Rounded.Folder,
                        label = "الأقسام",
                        selected = selectedTab == MainTab.COLLECTIONS
                    ) { closeDrawerAnd { vm.selectTab(MainTab.COLLECTIONS) } }

                    DrawerNavRow(
                        icon = Icons.Rounded.Settings,
                        label = "الإعدادات",
                        selected = selectedTab == MainTab.SETTINGS
                    ) { closeDrawerAnd { vm.selectTab(MainTab.SETTINGS) } }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )

                    Text(
                        "المحادثات",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(sessions, key = { it.id }) { s: ChatSessionEntity ->
                            val isSelected = selectedTab == MainTab.CHAT && s.id == activeSessionId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        closeDrawerAnd {
                                            vm.selectSession(s)
                                            vm.selectTab(MainTab.CHAT)
                                        }
                                    }
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = s.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { vm.deleteSession(s) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "حذف",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )

                    // Profile & Theme Toggle footer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val initial = settings.userName.trim().firstOrNull()?.toString()
                            ?: settings.assistantName.trim().firstOrNull()?.toString() ?: "ع"
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(OneUiBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(initial, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = settings.userName.ifBlank { settings.assistantName },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            val next = if (isDark) ThemeMode.LIGHT else ThemeMode.DARK
                            vm.updateSettings(settings.copy(themeMode = next))
                        }) {
                            Icon(
                                imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "تبديل المظهر",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                    label = "screenTransition",
                    modifier = Modifier.fillMaxSize()
                ) { tab ->
                    when (tab) {
                        MainTab.CHAT -> ChatScreen(
                            settings = settings,
                            collections = collections,
                            messages = messages,
                            collectionFilterId = chatCollectionFilterId,
                            strictMode = chatStrictMode,
                            isSending = isSending,
                            isVoiceRunning = isVoiceRunning,
                            streamingText = streamingText,
                            streamingSources = streamingSources,
                            agentStatusText = agentStatusText,
                            pendingAttachments = pendingAttachments,
                            onOpenDrawer = ::openDrawer,
                            onSelectCollectionFilter = vm::setChatCollectionFilter,
                            onToggleStrictMode = vm::setChatStrictMode,
                            onSend = { vm.sendChatMessage(it) },
                            onStopGeneration = vm::stopGeneration,
                            onRegenerate = vm::regenerateReply,
                            onNewChat = vm::startNewChat,
                            onOpenSource = vm::openItemById,
                            onExecuteAction = vm::executeNikoAction,
                            onSaveMessageToVault = vm::saveMessageToKnowledge,
                            onAttachCamera = { launchCamera(chatCollectionFilterId ?: 1L, forChat = true) },
                            onAttachImage = {
                                runCatching { chatImagePicker.launch(arrayOf("image/*")) }
                                    .onFailure { vm.showToast("تعذر فتح معرض الصور") }
                            },
                            onAttachFile = {
                                runCatching { chatFilePicker.launch(arrayOf("*/*")) }
                                    .onFailure { vm.showToast("تعذر فتح مدير الملفات") }
                            },
                            onAttachAudio = {
                                runCatching { chatAudioPicker.launch(arrayOf("audio/*")) }
                                    .onFailure { vm.showToast("تعذر فتح منتقي الصوت") }
                            },
                            onRemoveAttachment = vm::removePendingAttachment,
                            onOpenAddSheet = { showAddSheet = true },
                            onOpenSettings = { vm.selectTab(MainTab.SETTINGS) },
                            onStartLiveCall = ::startLiveCallWithPerm,
                            onSelectPersona = { p -> vm.updateSettings(settings.copy(persona = p)) },
                            onCopied = vm::showToast,
                            onVoiceError = vm::showToast
                        )

                        MainTab.LIBRARY -> Column(Modifier.fillMaxSize()) {
                            SubScreenTopBar(
                                onOpenDrawer = ::openDrawer,
                                onBackToChat = { vm.selectTab(MainTab.CHAT) }
                            )
                            Box(Modifier.weight(1f)) {
                                LibraryScreen(
                                    items = filteredItems,
                                    collections = collections,
                                    query = libraryQuery,
                                    selectedCollectionId = libraryCollectionId,
                                    selectedSourceType = librarySourceFilter,
                                    sortOrder = librarySort,
                                    pendingCount = vaultStats.pendingItems + vaultStats.errorItems,
                                    organizationPlan = organizationPlan,
                                    onQueryChange = vm::setLibraryQuery,
                                    onSelectCollection = vm::setLibraryCollection,
                                    onSelectSourceType = vm::setLibrarySourceFilter,
                                    onSelectSort = vm::setLibrarySort,
                                    onItemClick = vm::openItem,
                                    onTogglePin = vm::togglePin,
                                    onMoveItem = vm::moveItemToCollection,
                                    onRetryItem = vm::retryExtraction,
                                    onDeleteItem = vm::deleteItem,
                                    onProcessPending = vm::processAllPending,
                                    onAnalyzeOrganize = vm::analyzeVaultOrganization,
                                    onApplyOrganize = vm::applyOrganizationPlan,
                                    onRunAiOrganize = vm::runAiAutoOrganize,
                                    onDismissOrganize = vm::dismissOrganizationPlan,
                                    onAddClick = { showAddSheet = true },
                                    onCopied = { vm.showToast("تم النسخ") }
                                )
                            }
                        }

                        MainTab.NIKO -> Column(Modifier.fillMaxSize()) {
                            SubScreenTopBar(
                                onOpenDrawer = ::openDrawer,
                                onBackToChat = { vm.selectTab(MainTab.CHAT) }
                            )
                            Box(Modifier.weight(1f)) {
                                NikoHubScreen(
                                    settings = settings,
                                    people = people,
                                    recentEvents = recentEvents,
                                    isVoiceRunning = isVoiceRunning,
                                    voiceStatusText = voiceStatusText,
                                    voiceLastHeard = voiceLastHeard,
                                    rootStatusText = rootStatusText,
                                    fileCatalogCount = fileCatalogCount,
                                    catalogSearchResults = catalogSearchResults,
                                    mcpServers = mcpServers,
                                    deepResearchStatus = deepResearchStatus,
                                    onSaveSettings = vm::updateSettings,
                                    onAddMcpServer = vm::addOrUpdateMcpServer,
                                    onToggleMcpServer = vm::toggleMcpServer,
                                    onTestMcpServer = vm::testMcpServer,
                                    onDeleteMcpServer = vm::deleteMcpServer,
                                    onStartLiveCall = ::startLiveCallWithPerm,
                                    onStartDeepResearch = vm::startDeepResearch,
                                    onCancelDeepResearch = vm::cancelDeepResearch,
                                    onToggleAlwaysOnVoice = vm::setAlwaysOnVoice,
                                    onSavePerson = vm::savePerson,
                                    onDeletePerson = vm::deletePerson,
                                    onClearEvents = vm::clearCapturedEvents,
                                    onSyncContacts = vm::syncContacts,
                                    onSyncCallLog = vm::syncCallLog,
                                    onSyncSms = vm::syncSms,
                                    onSyncCalendar = vm::syncCalendar,
                                    onCheckRoot = vm::checkRoot,
                                    onIndexFullStorage = vm::indexFullStorageCatalog,
                                    onSearchCatalog = vm::searchCatalog,
                                    onScanRootFolder = vm::scanRootFolder,
                                    onOpenSettings = { vm.selectTab(MainTab.SETTINGS) },
                                    onToast = vm::showToast
                                )
                            }
                        }

                        MainTab.COLLECTIONS -> Column(Modifier.fillMaxSize()) {
                            SubScreenTopBar(
                                onOpenDrawer = ::openDrawer,
                                onBackToChat = { vm.selectTab(MainTab.CHAT) }
                            )
                            Box(Modifier.weight(1f)) {
                                CollectionsScreen(
                                    collections = collections,
                                    allItems = allItems,
                                    onCreateCollection = vm::addCollection,
                                    onUpdateCollection = vm::updateCollection,
                                    onDeleteCollection = vm::deleteCollection,
                                    onOpenInLibrary = vm::openCollectionInLibrary,
                                    onAskInChat = vm::openCollectionInChat
                                )
                            }
                        }

                        MainTab.SETTINGS -> Column(Modifier.fillMaxSize()) {
                            SubScreenTopBar(
                                onOpenDrawer = ::openDrawer,
                                onBackToChat = { vm.selectTab(MainTab.CHAT) }
                            )
                            Box(Modifier.weight(1f)) {
                                SettingsScreen(
                                    settings = settings,
                                    stats = vaultStats,
                                    embeddedChunkCount = embeddedChunkCount,
                                    connectionTestStatus = connectionTestStatus,
                                    isPreviewingVoice = isPreviewingVoice,
                                    onSaveSettings = vm::updateSettings,
                                    onTestConnection = vm::testAiConnection,
                                    onIndexEmbeddings = vm::indexSemanticEmbeddings,
                                    onPreviewVoice = vm::previewVoice,
                                    onStopVoicePreview = vm::stopVoicePreview,
                                    onDesignVoice = vm::designCustomVoice,
                                    onProcessPending = vm::processAllPending,
                                    onExportBackup = {
                                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                        exportBackupLauncher.launch("alisalah_mind_backup_$stamp.zip")
                                    },
                                    onImportBackup = {
                                        importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                                    }
                                )
                            }
                        }
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 78.dp, start = 16.dp, end = 16.dp)
                ) { data ->
                    androidx.compose.material3.Snackbar(
                        containerColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFF1C1C1E),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            text = data.visuals.message,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isBusy) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Spacer(Modifier.width(14.dp))
                                Text("جارٍ المعالجة...", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        val defaultCol = when (selectedTab) {
            MainTab.LIBRARY -> libraryCollectionId ?: 1L
            MainTab.CHAT -> chatCollectionFilterId ?: 1L
            else -> 1L
        }
        AddKnowledgeSheet(
            collections = collections,
            defaultCollectionId = defaultCol,
            onDismiss = { showAddSheet = false },
            onAddNote = { title, content, colId, tags, type -> vm.addNote(title, content, colId, tags, type) },
            onAddFaq = vm::addFaq,
            onAddUrl = vm::addUrl,
            onPickFile = { colId ->
                pendingCollectionId = colId
                runCatching { filePicker.launch(arrayOf("*/*")) }
                    .onFailure { vm.showToast("تعذر فتح مدير الملفات") }
            },
            onPickImage = { colId ->
                pendingCollectionId = colId
                runCatching { imagePicker.launch(arrayOf("image/*")) }
                    .onFailure { vm.showToast("تعذر فتح معرض الصور") }
            },
            onTakePhoto = { colId -> launchCamera(colId, forChat = false) },
            onPickAudio = { colId ->
                pendingCollectionId = colId
                runCatching { audioPicker.launch(arrayOf("audio/*")) }
                    .onFailure { vm.showToast("تعذر فتح منتقي الصوت") }
            },
            onRecordAudio = ::launchRecorder
        )
    }

    if (showAudioDialog) {
        AudioRecordDialog(
            onDismiss = { showAudioDialog = false },
            onRecorded = { file -> vm.ingestRecordedAudio(file, pendingCollectionId) },
            onError = vm::showToast
        )
    }

    openedItem?.let { item ->
        ItemDetailSheet(
            item = item,
            collections = collections,
            onDismiss = vm::closeItemDetail,
            onSave = vm::updateItem,
            onTogglePin = vm::togglePin,
            onRetryExtraction = vm::retryExtraction,
            onAutoSummarize = vm::autoSummarizeItem,
            onDelete = vm::deleteItem,
            onCopied = { vm.showToast("تم النسخ") }
        )
    }

    if (liveCallState != LiveCallState.IDLE) {
        LiveCallOverlay(
            assistantName = settings.assistantName,
            callState = liveCallState,
            statusText = liveCallStatus,
            userTranscript = liveUserTranscript,
            assistantTranscript = liveAssistantTranscript,
            isMuted = liveIsMuted,
            onToggleMute = vm::toggleLiveMute,
            onSendCameraSnapshot = { launchCamera(1L, forChat = false, forLive = true) },
            onEndCall = vm::endLiveCall
        )
    }

    if (settings.biometricLockEnabled && !isAppUnlocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) Color.Black else Color(0xFFF2F2F7)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = OneUiBlue,
                    modifier = Modifier.size(48.dp)
                )
                Text("«عقلي» مقفل لحماية خصوصيتك", style = MaterialTheme.typography.titleLarge)
                OneUiPillButton(
                    text = "فتح بالبصمة أو رمز الهاتف",
                    onClick = {
                        val act = context as? android.app.Activity ?: return@OneUiPillButton
                        BiometricGate.promptUnlock(
                            activity = act,
                            onSuccess = { isAppUnlocked = true },
                            onError = { vm.showToast(it) }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun SubScreenTopBar(
    onOpenDrawer: () -> Unit,
    onBackToChat: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onOpenDrawer) {
            Icon(Icons.Rounded.Menu, contentDescription = "القائمة", tint = MaterialTheme.colorScheme.onBackground)
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onBackToChat)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("المحادثة", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Rounded.ArrowForward,
                contentDescription = "رجوع للمحادثة",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeText: String? = null,
    hasAlertDot: Boolean = false,
    activeDotColor: Color? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (activeDotColor != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(activeDotColor))
        } else if (hasAlertDot) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFF8F1F)))
        } else if (!badgeText.isNullOrBlank()) {
            Text(badgeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
