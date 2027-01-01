// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.icanbenchurcat.voicenotes.ai.AskNotesUseCase
import com.icanbenchurcat.voicenotes.ai.CapabilityProbe
import com.icanbenchurcat.voicenotes.ai.CapabilityStatus
import com.icanbenchurcat.voicenotes.ai.NanoNoteQuestionAnswerer
import com.icanbenchurcat.voicenotes.ai.RagAnswerResult
import com.icanbenchurcat.voicenotes.ai.SearchOnlyNoteQuestionAnswerer
import com.icanbenchurcat.voicenotes.ai.Tier
import com.icanbenchurcat.voicenotes.capture.CaptureSessionState
import com.icanbenchurcat.voicenotes.capture.ImageFileManager
import com.icanbenchurcat.voicenotes.capture.ImageIngestionCoordinator
import com.icanbenchurcat.voicenotes.capture.RecordingService
import com.icanbenchurcat.voicenotes.capture.StartCaptureUseCase
import com.icanbenchurcat.voicenotes.data.ActionItem
import com.icanbenchurcat.voicenotes.data.ActionItemWithNote
import com.icanbenchurcat.voicenotes.data.AppDatabase
import com.icanbenchurcat.voicenotes.data.Bucket
import com.icanbenchurcat.voicenotes.data.BucketManager
import com.icanbenchurcat.voicenotes.data.FtsQuerySanitizer
import com.icanbenchurcat.voicenotes.data.Note
import com.icanbenchurcat.voicenotes.data.NoteDao
import com.icanbenchurcat.voicenotes.data.NoteDeletionCoordinator
import com.icanbenchurcat.voicenotes.data.DefaultSearchRepository
import com.icanbenchurcat.voicenotes.data.SearchRepository
import com.icanbenchurcat.voicenotes.data.NoteStatus
import com.icanbenchurcat.voicenotes.data.NoteTag
import com.icanbenchurcat.voicenotes.data.StorageRetentionManager
import com.icanbenchurcat.voicenotes.data.StorageStats
import com.icanbenchurcat.voicenotes.data.Tag
import com.icanbenchurcat.voicenotes.debug.DebugSeedToolbar
import com.icanbenchurcat.voicenotes.service.BulkReprocessCoordinator
import com.icanbenchurcat.voicenotes.service.BulkReprocessWorker
import androidx.work.WorkManager
import com.icanbenchurcat.voicenotes.ui.ActiveRecordingBanner
import com.icanbenchurcat.voicenotes.ui.AskNotesUiState
import com.icanbenchurcat.voicenotes.ui.BucketManagementDialog
import com.icanbenchurcat.voicenotes.ui.CapabilitySettingsUiState
import com.icanbenchurcat.voicenotes.ui.NoteDetailScreen
import com.icanbenchurcat.voicenotes.ui.NoteShareHelper
import com.icanbenchurcat.voicenotes.ui.NotesListScreen
import com.icanbenchurcat.voicenotes.ui.RootTopAppBar
import com.icanbenchurcat.voicenotes.ui.SettingsScreen
import com.icanbenchurcat.voicenotes.ui.TasksScreen
import com.icanbenchurcat.voicenotes.ui.theme.VoiceNoteSorterTheme
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object NotesListKey : NavKey

@Serializable
data object TasksKey : NavKey

@Serializable
data object SettingsKey : NavKey

@Serializable
data class NoteDetailKey(val noteId: Long) : NavKey

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(
    private val dao: NoteDao,
    private val searchRepo: SearchRepository = DefaultSearchRepository(dao),
    private val askNotesUseCase: AskNotesUseCase = AskNotesUseCase(searchRepo, SearchOnlyNoteQuestionAnswerer)
) : ViewModel() {
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _askNotesState = MutableStateFlow<AskNotesUiState>(AskNotesUiState.Idle)
    val askNotesState: StateFlow<AskNotesUiState> = _askNotesState.asStateFlow()
    private var askJob: Job? = null

    val notes: Flow<List<Note>> = _searchQuery
        .flatMapLatest { query ->
            searchRepo.search(query)
        }

    val tasks: Flow<List<ActionItemWithNote>> = dao.observeAllActions()
    val pendingActions: Flow<List<ActionItemWithNote>> = dao.observePendingActions()
    val allTags: Flow<List<Tag>> = dao.observeAllTags()
    val allNoteTags: Flow<List<NoteTag>> = dao.observeAllNoteTags()

    fun onSearchQueryChange(query: String) {
        if (_searchQuery.value != query) {
            clearAskNotes()
        }
        _searchQuery.value = query
    }

    fun clearAskNotes() {
        askJob?.cancel()
        askJob = null
        _askNotesState.value = AskNotesUiState.Idle
    }

    fun askNotes(question: String = _searchQuery.value) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) {
            clearAskNotes()
            return
        }
        askJob?.cancel()
        _askNotesState.value = AskNotesUiState.Loading
        askJob = viewModelScope.launch {
            val result = askNotesUseCase.ask(trimmed)
            _askNotesState.value = if (result is RagAnswerResult.Unavailable) {
                AskNotesUiState.Idle
            } else {
                AskNotesUiState.Ready(result)
            }
        }
    }
}

class MainActivity : ComponentActivity() {

    private val pendingStartRecording = MutableStateFlow(false)

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.get(this)
        val dao = db.noteDao()
        val deletionCoordinator = NoteDeletionCoordinator.fromContext(this)
        val capabilityProbe = CapabilityProbe.get(this)
        val storageManager = StorageRetentionManager.fromContext(this)
        enableEdgeToEdge()
        if (consumeStartRecordingIntent(intent)) {
            pendingStartRecording.value = true
        }

        setContent {
            VoiceNoteSorterTheme {
                val context = LocalContext.current
                val captureUseCase = remember { StartCaptureUseCase(context) }
                val recordingSessionState by RecordingService.sessionState.collectAsState()
                val shouldStartRecording by pendingStartRecording.collectAsState()

                var showMicRationaleDialog by remember { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    val micGranted = permissions[Manifest.permission.RECORD_AUDIO] == true
                    if (micGranted) {
                        captureUseCase.startRecording()
                    } else {
                        showMicRationaleDialog = true
                    }
                }

                fun triggerCapture() {
                    val hasMic = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    } else true

                    if (hasMic) {
                        captureUseCase.startRecording()
                        if (!hasNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    } else {
                        val permsToRequest = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (!hasNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        permissionLauncher.launch(permsToRequest.toTypedArray())
                    }
                }

                LaunchedEffect(shouldStartRecording) {
                    if (shouldStartRecording) {
                        pendingStartRecording.value = false
                        triggerCapture()
                    }
                }

                if (showMicRationaleDialog) {
                    AlertDialog(
                        onDismissRequest = { showMicRationaleDialog = false },
                        title = { Text(stringResource(R.string.app_name)) },
                        text = { Text(stringResource(R.string.permission_microphone_rationale)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showMicRationaleDialog = false
                                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                }
                            ) {
                                Text(stringResource(R.string.permission_grant))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showMicRationaleDialog = false }) {
                                Text(stringResource(R.string.dialog_cancel))
                            }
                        }
                    )
                }
                val backStack = rememberNavBackStack(NotesListKey)
                val vm = remember {
                    val searchRepo = DefaultSearchRepository(dao)
                    NotesViewModel(
                        dao = dao,
                        searchRepo = searchRepo,
                        askNotesUseCase = AskNotesUseCase(searchRepo, NanoNoteQuestionAnswerer())
                    )
                }
                val notes by vm.notes.collectAsState(initial = emptyList())
                val buckets by dao.observeAllBuckets().collectAsState(initial = emptyList())
                val bucketManager = remember { BucketManager(dao) }
                var showBucketManagementDialog by remember { mutableStateOf(false) }
                val tasks by vm.tasks.collectAsState(initial = emptyList())
                val pendingActions by vm.pendingActions.collectAsState(initial = emptyList())
                val pendingActionsByNote = remember(pendingActions) {
                    pendingActions.groupBy { it.noteId }
                }
                val allTags by vm.allTags.collectAsState(initial = emptyList())
                val allNoteTags by vm.allNoteTags.collectAsState(initial = emptyList())
                var deviceTier by remember { mutableStateOf<Tier?>(null) }
                var transcriberStatus by remember { mutableStateOf(CapabilityStatus.UNAVAILABLE) }
                var summarizerStatus by remember { mutableStateOf(CapabilityStatus.UNAVAILABLE) }
                var actionExtractorStatus by remember { mutableStateOf(CapabilityStatus.UNAVAILABLE) }
                var isProbingCapabilities by remember { mutableStateOf(false) }
                var isDownloadingTranscriber by remember { mutableStateOf(false) }
                var isDownloadingFoundationModel by remember { mutableStateOf(false) }
                var storageStats by remember { mutableStateOf(StorageStats(0L, 0L, 0)) }
                val isAutoDeleteOldAudioEnabled by storageManager.isAutoDeleteOldAudioEnabled.collectAsState(initial = false)
                val isDeveloperModeEnabled by storageManager.isDeveloperModeEnabled.collectAsState(initial = false)
                val bulkWorkInfos by remember(context) {
                    WorkManager.getInstance(context)
                        .getWorkInfosForUniqueWorkFlow(BulkReprocessCoordinator.WORK_NAME)
                }.collectAsState(initial = emptyList())
                val bulkReprocessProgress = remember(bulkWorkInfos) {
                    BulkReprocessCoordinator.progressFromWorkInfos(bulkWorkInfos)
                }
                val scope = rememberCoroutineScope()

                fun refreshStorageStats() {
                    scope.launch {
                        storageStats = storageManager.getStorageStats()
                    }
                }

                var showImageCaptureDialog by remember { mutableStateOf(false) }
                var pendingCameraImagePath by rememberSaveable { mutableStateOf<String?>(null) }

                val pickVisualMediaLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia()
                ) { uri ->
                    if (uri != null) {
                        scope.launch(Dispatchers.IO) {
                            val noteId = ImageIngestionCoordinator.ingestFromPickedUri(context, uri)
                            if (noteId != null) {
                                refreshStorageStats()
                            }
                        }
                    }
                }

                val takePictureLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.TakePicture()
                ) { saved ->
                    val path = pendingCameraImagePath
                    pendingCameraImagePath = null
                    if (path != null) {
                        val file = java.io.File(path)
                        if (saved) {
                            scope.launch(Dispatchers.IO) {
                                val noteId = ImageIngestionCoordinator.ingestFromCameraFile(context, file)
                                if (noteId == null && file.exists()) {
                                    file.delete()
                                } else {
                                    refreshStorageStats()
                                }
                            }
                        } else if (file.exists()) {
                            file.delete()
                        }
                    }
                }

                if (showImageCaptureDialog) {
                    AlertDialog(
                        onDismissRequest = { showImageCaptureDialog = false },
                        title = { Text(stringResource(R.string.dialog_image_capture_title)) },
                        text = {
                            Column {
                                Text(stringResource(R.string.dialog_image_capture_message))
                                Spacer(modifier = Modifier.height(16.dp))
                                FilledTonalButton(
                                    onClick = {
                                        showImageCaptureDialog = false
                                        val outputFile = ImageFileManager.createImageOutputFile(context)
                                        pendingCameraImagePath = outputFile.absolutePath
                                        try {
                                            val uri = ImageFileManager.createCameraImageUri(context, outputFile)
                                            takePictureLauncher.launch(uri)
                                        } catch (_: Exception) {
                                            pendingCameraImagePath = null
                                            if (outputFile.exists()) outputFile.delete()
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(stringResource(R.string.action_take_photo))
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        showImageCaptureDialog = false
                                        runCatching {
                                            pickVisualMediaLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(stringResource(R.string.action_pick_photo))
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { showImageCaptureDialog = false }) {
                                Text(stringResource(R.string.dialog_cancel))
                            }
                        }
                    )
                }

                fun probeAllCapabilities() {
                    scope.launch {
                        isProbingCapabilities = true
                        transcriberStatus = capabilityProbe.transcriberStatus()
                        summarizerStatus = capabilityProbe.summarizerStatus()
                        actionExtractorStatus = capabilityProbe.actionExtractorStatus()
                        deviceTier = capabilityProbe.resolveDeviceTier()
                        isProbingCapabilities = false
                    }
                }

                LaunchedEffect(Unit) {
                    probeAllCapabilities()
                    refreshStorageStats()
                    // Run retention purge opportunistically on app launch if enabled
                    storageManager.runRetentionPolicyIfEnabled()
                }

                if (showBucketManagementDialog) {
                    BucketManagementDialog(
                        buckets = buckets,
                        onDismissRequest = { showBucketManagementDialog = false },
                        onRenameBucket = { kind, newName ->
                            scope.launch {
                                bucketManager.renameBucket(kind, newName)
                            }
                        },
                        onAddBucket = { kind, name ->
                            scope.launch {
                                try {
                                    bucketManager.addCustomBucket(kind, name)
                                } catch (e: Exception) {
                                    // Logged / prevented by validation
                                }
                            }
                        }
                    )
                }

                val currentDestination = backStack.lastOrNull()
                val isRootTab = currentDestination is NotesListKey || currentDestination is TasksKey
                val developerTopBarAction: @Composable RowScope.() -> Unit = {
                    if (isDeveloperModeEnabled) {
                        DebugSeedToolbar(
                            db = db,
                            onReset = {
                                while (backStack.size > 1) {
                                    backStack.removeLastOrNull()
                                }
                            }
                        )
                    }
                }

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        if (isRootTab) {
                            RootTopAppBar(
                                onManageBuckets = { showBucketManagementDialog = true },
                                onOpenSettings = { backStack.add(SettingsKey) },
                                developerActions = developerTopBarAction
                            )
                        }
                    },
                    floatingActionButton = {
                        if (isRootTab) {
                            val scanPhotoDesc = stringResource(R.string.cd_scan_photo_fab)
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.navigationBarsPadding()
                            ) {
                                SmallFloatingActionButton(
                                    onClick = { showImageCaptureDialog = true },
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .semantics { contentDescription = scanPhotoDesc }
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_scan_photo),
                                        contentDescription = null
                                    )
                                }
                                RootRecordFab(
                                    isRecording = recordingSessionState is CaptureSessionState.Recording,
                                    onStartRecording = { triggerCapture() },
                                    onStopRecording = { captureUseCase.stopRecording() }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        val hasActiveRecording = recordingSessionState is CaptureSessionState.Recording
                        (recordingSessionState as? CaptureSessionState.Recording)?.let { activeSession ->
                            ActiveRecordingBanner(
                                state = activeSession,
                                onPause = { captureUseCase.pauseRecording() },
                                onResume = { captureUseCase.resumeRecording() },
                                onStop = { captureUseCase.stopRecording() },
                                onCancel = { captureUseCase.cancelRecording() },
                                modifier = if (!isRootTab) Modifier.statusBarsPadding() else Modifier
                            )
                        }

                        // Top tab navigation for root destinations
                        if (isRootTab) {
                            val selectedTabIndex = if (currentDestination is TasksKey) 1 else 0
                            PrimaryTabRow(selectedTabIndex = selectedTabIndex) {
                                Tab(
                                    selected = selectedTabIndex == 0,
                                    onClick = {
                                        if (currentDestination !is NotesListKey) {
                                            while (backStack.isNotEmpty()) {
                                                backStack.removeLastOrNull()
                                            }
                                            backStack.add(NotesListKey)
                                        }
                                    },
                                    text = { Text(stringResource(R.string.tab_notes)) },
                                    modifier = Modifier.testTag("tab_notes")
                                )
                                Tab(
                                    selected = selectedTabIndex == 1,
                                    onClick = {
                                        if (currentDestination !is TasksKey) {
                                            while (backStack.isNotEmpty()) {
                                                backStack.removeLastOrNull()
                                            }
                                            backStack.add(TasksKey)
                                        }
                                    },
                                    text = {
                                        val pendingCount = tasks.count { !it.done }
                                        val label = if (pendingCount > 0) {
                                            "${stringResource(R.string.tab_tasks)} ($pendingCount)"
                                        } else {
                                            stringResource(R.string.tab_tasks)
                                        }
                                        Text(label)
                                    },
                                    modifier = Modifier.testTag("tab_tasks")
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (!isRootTab && hasActiveRecording) {
                                        Modifier.consumeWindowInsets(WindowInsets.statusBars)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            NavDisplay(
                                backStack = backStack,
                                onBack = { backStack.removeLastOrNull() },
                                entryProvider = entryProvider {
                                    entry<NotesListKey> {
                                        val searchQuery by vm.searchQuery.collectAsState()
                                        val askNotesState by vm.askNotesState.collectAsState()
                                        val canAskNotes = deviceTier == Tier.FULL
                                        NotesListScreen(
                                            notes = notes,
                                            searchQuery = searchQuery,
                                            onSearchQueryChange = vm::onSearchQueryChange,
                                            buckets = buckets,
                                            tasks = tasks,
                                            tags = allTags.map { it.name },
                                            noteTags = allNoteTags,
                                            pendingActionsByNote = pendingActionsByNote,
                                            canAskNotes = canAskNotes,
                                            askNotesState = askNotesState,
                                            onAskNotes = { vm.askNotes(searchQuery) },
                                            onClearAskNotes = vm::clearAskNotes,
                                            onOpenCitedNote = { noteId ->
                                                backStack.add(NoteDetailKey(noteId))
                                            },
                                            onApproveAllActions = { noteId ->
                                                scope.launch {
                                                    dao.approveAllActionsForNote(noteId)
                                                }
                                            },
                                            onDismissAllPendingActions = { noteId ->
                                                scope.launch {
                                                    dao.dismissAllPendingActionsForNote(noteId)
                                                }
                                            },
                                        ) { note ->
                                            backStack.add(NoteDetailKey(note.id))
                                        }
                                    }
                                    entry<SettingsKey> {
                                        SettingsScreen(
                                            uiState = CapabilitySettingsUiState(
                                                tier = deviceTier,
                                                transcriberStatus = transcriberStatus,
                                                summarizerStatus = summarizerStatus,
                                                actionExtractorStatus = actionExtractorStatus,
                                                isLoading = isProbingCapabilities,
                                                storageStats = storageStats,
                                                isAutoDeleteOldAudioEnabled = isAutoDeleteOldAudioEnabled,
                                                isDeveloperModeEnabled = isDeveloperModeEnabled,
                                                isDownloadingTranscriber = isDownloadingTranscriber,
                                                isDownloadingSummarizer = isDownloadingFoundationModel,
                                                isDownloadingActionExtractor = isDownloadingFoundationModel,
                                                bulkReprocessProgress = bulkReprocessProgress
                                            ),
                                            onBack = { backStack.removeLastOrNull() },
                                            onRefreshProbe = {
                                                scope.launch {
                                                    capabilityProbe.invalidate()
                                                    probeAllCapabilities()
                                                    refreshStorageStats()
                                                }
                                            },
                                            onDownloadTranscriber = {
                                                if (!isDownloadingTranscriber) {
                                                    scope.launch {
                                                        isDownloadingTranscriber = true
                                                        try {
                                                            capabilityProbe.downloadTranscriber()
                                                            probeAllCapabilities()
                                                        } finally {
                                                            isDownloadingTranscriber = false
                                                        }
                                                    }
                                                }
                                            },
                                            onDownloadSummarizer = {
                                                if (!isDownloadingFoundationModel) {
                                                    scope.launch {
                                                        isDownloadingFoundationModel = true
                                                        try {
                                                            capabilityProbe.downloadFoundationModel()
                                                            probeAllCapabilities()
                                                        } finally {
                                                            isDownloadingFoundationModel = false
                                                        }
                                                    }
                                                }
                                            },
                                            onDownloadActionExtractor = {
                                                if (!isDownloadingFoundationModel) {
                                                    scope.launch {
                                                        isDownloadingFoundationModel = true
                                                        try {
                                                            capabilityProbe.downloadFoundationModel()
                                                            probeAllCapabilities()
                                                        } finally {
                                                            isDownloadingFoundationModel = false
                                                        }
                                                    }
                                                }
                                            },
                                            onToggleAutoDeleteOldAudio = { enabled ->
                                                scope.launch {
                                                    storageManager.setAutoDeleteOldAudioEnabled(enabled)
                                                    if (enabled) {
                                                        storageManager.runRetentionPolicyIfEnabled()
                                                        refreshStorageStats()
                                                    }
                                                }
                                            },
                                            onToggleDeveloperMode = { enabled ->
                                                scope.launch {
                                                    storageManager.setDeveloperModeEnabled(enabled)
                                                }
                                            },
                                            onDeleteAllNotes = {
                                                scope.launch {
                                                    deletionCoordinator.deleteAllNotes()
                                                    refreshStorageStats()
                                                }
                                            },
                                            onManageBuckets = { showBucketManagementDialog = true },
                                            onResortAllNotes = {
                                                BulkReprocessWorker.enqueue(context)
                                            },
                                            onCancelResortAllNotes = {
                                                BulkReprocessWorker.cancel(context)
                                            },
                                            topBarActions = developerTopBarAction
                                        )
                                    }
                                    entry<TasksKey> {
                                        TasksScreen(
                                            tasks = tasks,
                                            onToggleDone = { id, done ->
                                                scope.launch {
                                                    dao.updateActionDone(id, done)
                                                }
                                            },
                                            onOpenNote = { noteId ->
                                                backStack.add(NoteDetailKey(noteId))
                                            },
                                            onUpdateTask = { id, text, dueAtEpochMs ->
                                                scope.launch {
                                                    dao.updateAction(id, text, dueAtEpochMs)
                                                }
                                            },
                                            onDeleteTask = { id ->
                                                scope.launch {
                                                    dao.deleteActionById(id)
                                                }
                                            }
                                        )
                                    }
                                    entry<NoteDetailKey> { key ->
                                        val note = notes.firstOrNull { it.id == key.noteId }
                                        if (note != null) {
                                            val noteActions by dao.observeActionsFor(note.id).collectAsState(initial = emptyList())
                                            val noteTagsList by dao.observeTagsFor(note.id).collectAsState(initial = emptyList())
                                            val context = androidx.compose.ui.platform.LocalContext.current
                                            val hasAudio = remember(note.audioPath) {
                                                note.audioPath.isNotBlank() && java.io.File(note.audioPath).exists()
                                            }
                                            val hasImage = remember(note.imagePath) {
                                                note.imagePath.isNotBlank() && java.io.File(note.imagePath).exists()
                                            }
                                            NoteDetailScreen(
                                                note = note,
                                                actions = noteActions,
                                                tags = noteTagsList,
                                                transcriberStatus = transcriberStatus,
                                                hasAudioFile = hasAudio,
                                                hasImageFile = hasImage,
                                                buckets = buckets,
                                                isDeveloperModeEnabled = isDeveloperModeEnabled,
                                                onBack = {
                                                    if (backStack.lastOrNull() == key) {
                                                        backStack.removeLastOrNull()
                                                    }
                                                },
                                                onConfirmOrChangeBucket = { bucketKind ->
                                                    scope.launch {
                                                        dao.confirmOrChangeBucket(
                                                            noteId = note.id,
                                                            bucketKind = bucketKind,
                                                            status = NoteStatus.SORTED.name
                                                        )
                                                    }
                                                },
                                                onToggleActionDone = { actionId, done ->
                                                    scope.launch {
                                                        dao.updateActionDone(actionId, done)
                                                    }
                                                },
                                                onAddAction = { text, dueAtEpochMs ->
                                                    scope.launch {
                                                        dao.insertAction(
                                                            ActionItem(
                                                                noteId = note.id,
                                                                text = text,
                                                                dueAtEpochMs = dueAtEpochMs,
                                                                done = false
                                                            )
                                                        )
                                                    }
                                                },
                                                onUpdateAction = { actionId, text, dueAtEpochMs ->
                                                    scope.launch {
                                                        dao.updateAction(actionId, text, dueAtEpochMs)
                                                    }
                                                },
                                                onDeleteAction = { actionId ->
                                                    scope.launch {
                                                        dao.deleteActionById(actionId)
                                                    }
                                                },
                                                onApproveAction = { actionId ->
                                                    scope.launch {
                                                        dao.approveAction(actionId)
                                                    }
                                                },
                                                onApproveAllActions = {
                                                    scope.launch {
                                                        dao.approveAllActionsForNote(note.id)
                                                    }
                                                },
                                                onDismissAllPendingActions = {
                                                    scope.launch {
                                                        dao.dismissAllPendingActionsForNote(note.id)
                                                    }
                                                },
                                                onDeleteNote = {
                                                    scope.launch {
                                                        deletionCoordinator.deleteNote(note.id)
                                                        refreshStorageStats()
                                                        if (backStack.lastOrNull() == key) {
                                                            backStack.removeLastOrNull()
                                                        }
                                                    }
                                                },
                                                onSaveEdit = { newTitle, newTranscript ->
                                                    scope.launch {
                                                        dao.updateTitleAndTranscript(
                                                            noteId = note.id,
                                                            title = newTitle,
                                                            transcript = newTranscript
                                                        )
                                                    }
                                                },
                                                onSaveTags = { newTags ->
                                                    scope.launch {
                                                        dao.replaceTagsForNote(
                                                            noteId = note.id,
                                                            tags = newTags
                                                        )
                                                    }
                                                },
                                                onShareText = {
                                                    val chooser = NoteShareHelper.createShareTextIntent(
                                                        note = note,
                                                        chooserTitle = context.getString(R.string.share_sheet_title)
                                                    )
                                                    context.startActivity(chooser)
                                                },
                                                onShareAudio = {
                                                    val chooser = NoteShareHelper.createShareAudioIntent(
                                                        context = context,
                                                        note = note,
                                                        chooserTitle = context.getString(R.string.share_sheet_title)
                                                    )
                                                    if (chooser != null) {
                                                        context.startActivity(chooser)
                                                    }
                                                },
                                                onShareImage = {
                                                    val chooser = NoteShareHelper.createShareImageIntent(
                                                        context = context,
                                                        note = note,
                                                        chooserTitle = context.getString(R.string.share_sheet_title)
                                                    )
                                                    if (chooser != null) {
                                                        context.startActivity(chooser)
                                                    }
                                                },
                                                onManageBuckets = { showBucketManagementDialog = true },
                                                developerActions = developerTopBarAction
                                            )
                                        } else {
                                            LaunchedEffect(key.noteId) {
                                                if (backStack.lastOrNull() == key) {
                                                    backStack.removeLastOrNull()
                                                }
                                            }
                                            Text("Note not found")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (consumeStartRecordingIntent(intent)) {
            pendingStartRecording.value = true
        }
    }

    companion object {
        const val EXTRA_START_RECORDING = "extra_start_recording"

        internal fun consumeStartRecordingIntent(intent: Intent?): Boolean {
            if (intent?.getBooleanExtra(EXTRA_START_RECORDING, false) == true) {
                intent.removeExtra(EXTRA_START_RECORDING)
                return true
            }
            return false
        }
    }
}

@Composable
internal fun RootRecordFab(
    isRecording: Boolean,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isRecording) {
        val stopFabDesc = stringResource(R.string.cd_stop_record_fab)
        ExtendedFloatingActionButton(
            onClick = onStopRecording,
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
            modifier = modifier.semantics { contentDescription = stopFabDesc }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_notif_stop),
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(stringResource(R.string.action_stop_recording))
        }
    } else {
        val recordDesc = stringResource(R.string.cd_record_fab)
        ExtendedFloatingActionButton(
            onClick = onStartRecording,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = modifier.semantics { contentDescription = recordDesc }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_tile_record),
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(stringResource(R.string.action_record))
        }
    }
}
