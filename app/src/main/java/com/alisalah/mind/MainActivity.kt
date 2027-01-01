package com.alisalah.mind

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.ui.components.AddKnowledgeSheet
import com.alisalah.mind.ui.components.AudioRecordDialog
import com.alisalah.mind.ui.components.ItemDetailSheet
import com.alisalah.mind.ui.screens.ChatScreen
import com.alisalah.mind.ui.screens.CollectionsScreen
import com.alisalah.mind.ui.screens.LibraryScreen
import com.alisalah.mind.ui.screens.SettingsScreen
import com.alisalah.mind.ui.state.MainTab
import com.alisalah.mind.ui.state.MindViewModel
import com.alisalah.mind.ui.theme.AliSalahMindTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MindViewModel = viewModel()
            val settings by vm.settings.collectAsState()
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
    val vaultStats by vm.vaultStats.collectAsState()
    val isSending by vm.isSending.collectAsState()
    val isBusy by vm.isBusy.collectAsState()
    val toastMessage by vm.toastMessage.collectAsState()
    val connectionTestStatus by vm.connectionTestStatus.collectAsState()
    val openedItem by vm.openedItem.collectAsState()

    var showAddSheet by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var pendingCollectionId by remember { mutableLongStateOf(1L) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearToast()
    }

    // Pickers & Permissions
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId)
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId, forcedSourceType = SourceType.IMAGE)
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.ingestUris(uris, pendingCollectionId, forcedSourceType = SourceType.AUDIO)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            vm.ingestUris(listOf(uri), pendingCollectionId, forcedSourceType = SourceType.IMAGE)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showAudioDialog = true
        else vm.showToast("يحتاج التسجيل الصوتي إلى إذن الميكروفون")
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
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
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) showAudioDialog = true
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (selectedTab == MainTab.LIBRARY) {
                    FloatingActionButton(
                        onClick = { showAddSheet = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "إضافة")
                    }
                }
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = selectedTab == MainTab.CHAT,
                        onClick = { vm.selectTab(MainTab.CHAT) },
                        icon = { Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null) },
                        label = { Text("المحادثة") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTab.LIBRARY,
                        onClick = { vm.selectTab(MainTab.LIBRARY) },
                        icon = { Icon(Icons.Rounded.LibraryBooks, contentDescription = null) },
                        label = { Text("المعرفة") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTab.COLLECTIONS,
                        onClick = { vm.selectTab(MainTab.COLLECTIONS) },
                        icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                        label = { Text("الأقسام") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTab.SETTINGS,
                        onClick = { vm.selectTab(MainTab.SETTINGS) },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text("الإعدادات") }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    MainTab.CHAT -> ChatScreen(
                        settings = settings,
                        collections = collections,
                        sessions = sessions,
                        activeSessionId = activeSessionId,
                        messages = messages,
                        collectionFilterId = chatCollectionFilterId,
                        strictMode = chatStrictMode,
                        isSending = isSending,
                        totalItemsCount = allItems.size,
                        onSelectCollectionFilter = vm::setChatCollectionFilter,
                        onToggleStrictMode = vm::setChatStrictMode,
                        onSend = vm::sendChatMessage,
                        onNewChat = vm::startNewChat,
                        onSelectSession = vm::selectSession,
                        onDeleteSession = vm::deleteSession,
                        onOpenSource = vm::openItemById,
                        onSaveMessageToVault = vm::saveMessageToKnowledge,
                        onOpenAddSheet = { showAddSheet = true },
                        onOpenSettings = { vm.selectTab(MainTab.SETTINGS) },
                        onCopied = { vm.showToast("تم النسخ") }
                    )

                    MainTab.LIBRARY -> LibraryScreen(
                        items = filteredItems,
                        collections = collections,
                        query = libraryQuery,
                        selectedCollectionId = libraryCollectionId,
                        selectedSourceType = librarySourceFilter,
                        pendingCount = vaultStats.pendingItems + vaultStats.errorItems,
                        onQueryChange = vm::setLibraryQuery,
                        onSelectCollection = vm::setLibraryCollection,
                        onSelectSourceType = vm::setLibrarySourceFilter,
                        onItemClick = vm::openItem,
                        onProcessPending = vm::processAllPending,
                        onAddClick = { showAddSheet = true }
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
        }

        if (isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(14.dp))
                        Text("جارٍ المعالجة والفهرسة...", style = MaterialTheme.typography.titleSmall)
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
            onAddNote = { title, content, colId, tags, type ->
                vm.addNote(title, content, colId, tags, type)
            },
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
            onDelete = vm::deleteItem,
            onCopied = { vm.showToast("تم النسخ") }
        )
    }
}
