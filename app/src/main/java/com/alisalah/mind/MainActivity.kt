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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.ui.components.AddKnowledgeSheet
import com.alisalah.mind.ui.components.AudioRecordDialog
import com.alisalah.mind.ui.components.ItemDetailSheet
import com.alisalah.mind.ui.screens.ChatScreen
import com.alisalah.mind.ui.screens.CollectionsScreen
import com.alisalah.mind.ui.screens.LibraryScreen
import com.alisalah.mind.ui.screens.NikoHubScreen
import com.alisalah.mind.ui.screens.SettingsScreen
import com.alisalah.mind.ui.state.MainTab
import com.alisalah.mind.ui.state.MindViewModel
import com.alisalah.mind.ui.theme.AliSalahMindTheme
import com.alisalah.mind.ui.theme.isOneUiDark
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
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
                    MindRootScaffold(vm = vm)
                }
            }
        }
    }
}

@Composable
private fun MindRootScaffold(vm: MindViewModel) {
    val context = LocalContext.current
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
    val isSending by vm.isSending.collectAsState()
    val streamingText by vm.streamingText.collectAsState()
    val streamingSources by vm.streamingSources.collectAsState()
    val isBusy by vm.isBusy.collectAsState()
    val toastMessage by vm.toastMessage.collectAsState()
    val connectionTestStatus by vm.connectionTestStatus.collectAsState()
    val openedItem by vm.openedItem.collectAsState()
    val people by vm.people.collectAsState()
    val recentEvents by vm.recentEvents.collectAsState()
    val isVoiceRunning by vm.isVoiceRunning.collectAsState()
    val voiceStatusText by vm.voiceStatusText.collectAsState()
    val voiceLastHeard by vm.voiceLastHeard.collectAsState()
    val rootStatusText by vm.rootStatusText.collectAsState()

    var showAddSheet by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var pendingCollectionId by remember { mutableLongStateOf(1L) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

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
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            vm.ingestUris(listOf(uri), pendingCollectionId, forcedSourceType = SourceType.IMAGE)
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

    fun launchCamera(collectionId: Long) {
        pendingCollectionId = collectionId
        val camDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(camDir, "scan_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    fun launchRecorder(collectionId: Long) {
        pendingCollectionId = collectionId
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) showAudioDialog = true
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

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
            transitionSpec = {
                fadeIn(tween(170)) togetherWith fadeOut(tween(130))
            },
            label = "tabTransition",
            modifier = Modifier.fillMaxSize()
        ) { tab ->
            when (tab) {
                MainTab.CHAT -> ChatScreen(
                    settings = settings,
                    collections = collections,
                    sessions = sessions,
                    activeSessionId = activeSessionId,
                    messages = messages,
                    collectionFilterId = chatCollectionFilterId,
                    strictMode = chatStrictMode,
                    isSending = isSending,
                    streamingText = streamingText,
                    streamingSources = streamingSources,
                    totalItemsCount = allItems.size,
                    onSelectCollectionFilter = vm::setChatCollectionFilter,
                    onToggleStrictMode = vm::setChatStrictMode,
                    onSend = { vm.sendChatMessage(it) },
                    onStopGeneration = vm::stopGeneration,
                    onRegenerate = vm::regenerateReply,
                    onNewChat = vm::startNewChat,
                    onSelectSession = vm::selectSession,
                    onDeleteSession = vm::deleteSession,
                    onOpenSource = vm::openItemById,
                    onExecuteAction = vm::executeNikoAction,
                    onSaveMessageToVault = vm::saveMessageToKnowledge,
                    onOpenAddSheet = { showAddSheet = true },
                    onOpenSettings = { vm.selectTab(MainTab.SETTINGS) },
                    onCopied = vm::showToast,
                    onVoiceError = vm::showToast
                )

                MainTab.LIBRARY -> LibraryScreen(
                    items = filteredItems,
                    collections = collections,
                    query = libraryQuery,
                    selectedCollectionId = libraryCollectionId,
                    selectedSourceType = librarySourceFilter,
                    sortOrder = librarySort,
                    pendingCount = vaultStats.pendingItems + vaultStats.errorItems,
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
                    onAddClick = { showAddSheet = true },
                    onCopied = { vm.showToast("تم النسخ") }
                )

                MainTab.NIKO -> NikoHubScreen(
                    settings = settings,
                    people = people,
                    recentEvents = recentEvents,
                    isVoiceRunning = isVoiceRunning,
                    voiceStatusText = voiceStatusText,
                    voiceLastHeard = voiceLastHeard,
                    rootStatusText = rootStatusText,
                    onSaveSettings = vm::updateSettings,
                    onToggleAlwaysOnVoice = vm::setAlwaysOnVoice,
                    onSavePerson = vm::savePerson,
                    onDeletePerson = vm::deletePerson,
                    onClearEvents = vm::clearCapturedEvents,
                    onSyncContacts = vm::syncContacts,
                    onSyncCallLog = vm::syncCallLog,
                    onSyncSms = vm::syncSms,
                    onSyncCalendar = vm::syncCalendar,
                    onCheckRoot = vm::checkRoot,
                    onScanRootFolder = vm::scanRootFolder,
                    onToast = vm::showToast
                )

                MainTab.COLLECTIONS -> CollectionsScreen(
                    collections = collections,
                    allItems = allItems,
                    onCreateCollection = vm::addCollection,
                    onUpdateCollection = vm::updateCollection,
                    onDeleteCollection = vm::deleteCollection,
                    onOpenInLibrary = vm::openCollectionInLibrary,
                    onAskInChat = vm::openCollectionInChat
                )

                MainTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    stats = vaultStats,
                    connectionTestStatus = connectionTestStatus,
                    onSaveSettings = vm::updateSettings,
                    onTestConnection = vm::testAiConnection,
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

        // Snackbar positioned nicely above floating pill nav
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp, start = 16.dp, end = 16.dp)
        )

        // Floating One UI 7 Pill Navigation Bar
        FloatingOneUiNavBar(
            selectedTab = selectedTab,
            pendingCount = vaultStats.pendingItems + vaultStats.errorItems,
            onSelect = vm::selectTab,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp, vertical = 12.dp)
        )

        if (isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(14.dp))
                        Text("جارٍ المعالجة بالذكاء...", style = MaterialTheme.typography.titleSmall)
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
                filePicker.launch(arrayOf("*/*"))
            },
            onPickImage = { colId ->
                pendingCollectionId = colId
                imagePicker.launch(arrayOf("image/*"))
            },
            onTakePhoto = ::launchCamera,
            onPickAudio = { colId ->
                pendingCollectionId = colId
                audioPicker.launch(arrayOf("audio/*"))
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
}

private data class NavItem(
    val tab: MainTab,
    val label: String,
    val icon: ImageVector
)

@Composable
private fun FloatingOneUiNavBar(
    selectedTab: MainTab,
    pendingCount: Int,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val items = remember {
        listOf(
            NavItem(MainTab.CHAT, "المحادثة", Icons.Rounded.ChatBubbleOutline),
            NavItem(MainTab.LIBRARY, "المعرفة", Icons.Rounded.LibraryBooks),
            NavItem(MainTab.NIKO, "نيكو", Icons.Rounded.AutoAwesome),
            NavItem(MainTab.COLLECTIONS, "الأقسام", Icons.Rounded.Folder),
            NavItem(MainTab.SETTINGS, "الإعدادات", Icons.Rounded.Settings)
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 10.dp,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = item.tab == selectedTab
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    animationSpec = tween(180),
                    label = "navPillBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "navPillFg"
                )
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(bg)
                        .clickable(interactionSource = interaction, indication = null) {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(item.tab)
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box {
                            Icon(item.icon, contentDescription = item.label, tint = fg, modifier = Modifier.size(22.dp))
                            if (item.tab == MainTab.LIBRARY && pendingCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-2).dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF8F1F))
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            color = fg,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
