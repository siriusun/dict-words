package com.lexi.android

import android.content.Intent
import android.Manifest
import android.content.ComponentName
import android.app.Activity
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.IconButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lexi.android.data.BackupCodec
import com.lexi.android.data.BackupRepository
import com.lexi.android.data.ImportPreview
import com.lexi.android.data.HistoryEvent
import com.lexi.android.data.LexiDatabase
import com.lexi.android.data.HistoryRow
import com.lexi.android.data.CardRow
import com.lexi.android.data.LookupService
import com.lexi.android.data.TranslationService
import com.lexi.android.data.WordRow
import com.lexi.android.data.WordEntry
import com.lexi.android.data.StudyCard
import com.lexi.android.data.ReviewRepository
import com.lexi.android.data.HistoryRepository
import com.lexi.android.data.ReviewSettings
import com.lexi.android.data.AppTheme
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.lexi.android.data.ReviewSettingsRepository
import com.lexi.android.core.review.FsrsScheduler
import com.lexi.android.core.platform.PronunciationPlayer
import com.lexi.android.core.lookup.LookupInput
import com.lexi.android.core.review.ReviewRating
import com.lexi.android.core.review.ReviewQueuePlanner
import com.lexi.android.core.sync.NutstoreSyncService
import com.lexi.android.core.sync.SyncSnapshotCodec
import com.lexi.android.core.sync.BackupMerger
import com.lexi.android.core.sync.SyncCredentials
import com.lexi.android.core.sync.SyncCredentialsStore
import com.lexi.android.entry.SelectionAccessibilityService
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class MainActivity : ComponentActivity() {
    private var incomingText by mutableStateOf("")
    private var incomingSource by mutableStateOf("")
    private var incomingNeedsReview by mutableStateOf(false)
    private var incomingRequestId by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) acceptIntent(intent)
        setContent { LexiApp(incomingText, incomingSource, incomingNeedsReview, incomingRequestId) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }

    private fun acceptIntent(intent: Intent?) {
        incomingRequestId++
        val fromClipboard = intent?.action == ACTION_READ_CLIPBOARD
        val receivedText = when {
            intent?.action == Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            fromClipboard -> {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                if (clipboard.hasPrimaryClip()) clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty() else ""
            }
            else -> ""
        }
        incomingText = receivedText.take(LookupInput.MAX_TEXT_LENGTH)
        val truncated = receivedText.length > LookupInput.MAX_TEXT_LENGTH ||
            intent?.getBooleanExtra(EXTRA_TEXT_TRUNCATED, false) == true
        incomingNeedsReview = truncated ||
            intent?.getBooleanExtra(EXTRA_REVIEW_BEFORE_LOOKUP, false) == true
        incomingSource = intent?.getStringExtra(EXTRA_SOURCE).orEmpty().ifBlank {
            when {
                fromClipboard -> "来自快捷设置"
                intent?.action == Intent.ACTION_SEND -> "来自分享"
                else -> ""
            }
        }
        if (truncated) incomingSource += " · 已截断，可编辑后查询"
    }

    companion object {
        const val EXTRA_SOURCE = "com.lexi.android.SOURCE"
        const val EXTRA_REVIEW_BEFORE_LOOKUP = "com.lexi.android.REVIEW_BEFORE_LOOKUP"
        const val EXTRA_TEXT_TRUNCATED = "com.lexi.android.TEXT_TRUNCATED"
        const val ACTION_READ_CLIPBOARD = "com.lexi.android.READ_CLIPBOARD"
    }
}

private enum class Section(val label: String) {
    Today("今日"), Search("查词"), Library("词库"), Review("复习"), Settings("设置")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LexiApp(startQuery: String, source: String, reviewBeforeLookup: Boolean, incomingRequestId: Int) {
    val context = LocalContext.current
    val database = remember { LexiDatabase.get(context) }
    val repository = remember { BackupRepository(database) }
    val settingsRepository = remember { ReviewSettingsRepository(context) }
    val settings by settingsRepository.settings.collectAsState(initial = ReviewSettings())
    val theme by settingsRepository.theme.collectAsState(initial = AppTheme.System)
    val syncCredentialsStore = remember { SyncCredentialsStore(context) }
    val credentials by syncCredentialsStore.credentials.collectAsState(initial = null)
    val syncService = remember { NutstoreSyncService(repository, syncCredentialsStore) }
    val scope = rememberCoroutineScope()
    var section by rememberSaveable { mutableStateOf(Section.Today.name) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var importError by remember { mutableStateOf("") }
    var importJob by remember { mutableStateOf<Job?>(null) }
    var importing by remember { mutableStateOf(false) }
    var searchRequestId by rememberSaveable { mutableStateOf(0) }
    var includeImportedSettings by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var syncBusy by remember { mutableStateOf(false) }
    var syncedSnapshot by remember { mutableStateOf<com.lexi.android.data.LexiBackup?>(null) }
    var localMatchesSync by remember { mutableStateOf(false) }
    var syncFailed by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf("") }
    var syncRevision by remember { mutableStateOf(0) }
    var initialQuery by remember { mutableStateOf("") }
    var selectedQuery by remember { mutableStateOf<String?>(null) }
    val onSelection: (String) -> Unit = { selectedQuery = it }
    var fromLibrary by rememberSaveable { mutableStateOf(false) }
    val libraryState = rememberSaveableStateHolder()
    LaunchedEffect(database, syncedSnapshot, syncRevision) {
        val baseline = syncedSnapshot ?: return@LaunchedEffect
        database.invalidationTracker.createFlow("word_entries", "lookup_events", "study_cards", "sync_deletions")
            .collect {
                localMatchesSync = withContext(Dispatchers.IO) {
                    SyncSnapshotCodec.normalize(repository.readSnapshot()) == baseline
                }
            }
    }
    fun startSync() {
        if (syncBusy) return
        val config = credentials
        if (config == null) {
            section = Section.Settings.name
            return
        }
        syncBusy = true
        syncMessage = ""
        scope.launch {
            syncMessage = try {
                val result = syncService.sync(config, settings.retention)
                syncRevision++
                syncFailed = false
                if (syncedSnapshot != result.snapshot) localMatchesSync = false
                syncedSnapshot = result.snapshot
                "同步完成：新增词条 ${result.summary.wordsAdded}、历史 ${result.summary.historyAdded}、重放 ${result.summary.progressReplayed}、保留较新 ${result.summary.progressKeptNewer}、日志不完整 ${result.summary.progressIncomplete}、远端快照 ${result.remoteSnapshots}" +
                    if (result.cleanupPending) "；旧快照未完全清理" else ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val cause = generateSequence<Throwable>(error) { it.cause }.last()
                syncFailed = true
                cause.message?.takeIf(String::isNotBlank)
                    ?: "同步失败（${cause.javaClass.simpleName}）"
            } finally {
                syncBusy = false
            }
        }
    }
    BackHandler(fromLibrary && section == Section.Search.name) {
        fromLibrary = false
        section = Section.Library.name
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        message = if (granted) "选区通知已允许" else "通知未允许，可继续使用文本选择菜单和分享"
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importJob?.cancel()
            preview = null
            importError = ""
            includeImportedSettings = false
            importJob = scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { BackupCodec.readBounded(it) }
                            ?: error("无法读取所选文件")
                    }
                    preview = withContext(Dispatchers.Default) { BackupCodec.parse(bytes.decodeToString(throwOnInvalidSequence = true)) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    importError = failure.message ?: "读取失败"
                }
            }
        }
    }
    LaunchedEffect(incomingRequestId) {
        if (startQuery.isNotBlank() || source.isNotBlank()) {
            selectedQuery = null
            fromLibrary = false
            initialQuery = startQuery
            searchRequestId++
            section = Section.Search.name
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = withContext(Dispatchers.Default) { repository.exportEncoded(settings.toBackupJson()) }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                        ?: error("无法写入所选文件")
                }
            }.onSuccess { message = "备份已导出" }.onFailure { message = it.message ?: "导出失败" }
        }
    }

    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val dark = theme == AppTheme.Dark || (theme == AppTheme.System && systemDark)
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFF86D7B8), onPrimary = Color(0xFF00382D),
        primaryContainer = Color(0xFF86D7B8), onPrimaryContainer = Color(0xFF00382D),
        secondary = Color(0xFFFFB77C), onSecondary = Color(0xFF482300),
        tertiary = Color(0xFFAEC6FF), onTertiary = Color(0xFF152F60),
        secondaryContainer = Color(0xFF234A3D), onSecondaryContainer = Color(0xFFD7F4E6),
        background = Color(0xFF101918), surface = Color(0xFF101918), surfaceContainer = Color(0xFF16211F),
    ) else lightColorScheme(
        primary = Color(0xFF176B57), onPrimary = Color.White,
        primaryContainer = Color(0xFFDDEFE7), onPrimaryContainer = Color(0xFF174B3B),
        secondary = Color(0xFF9D4D2F), onSecondary = Color.White,
        tertiary = Color(0xFF3D5D91), onTertiary = Color.White,
        secondaryContainer = Color(0xFFD8ECE5), onSecondaryContainer = Color(0xFF123E32),
        background = Color.White, surface = Color.White, surfaceContainer = Color(0xFFF4F6F5),
        surfaceVariant = Color(0xFFE7EFEB), onSurfaceVariant = Color(0xFF41524B),
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    var accessibilityEnabled by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) accessibilityEnabled = isAccessibilityEnabled(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    MaterialTheme(colorScheme = colors) {
        selectedQuery?.let { SelectionResultDialog(database, it) { selectedQuery = null } }
        SideEffect {
            (context as? Activity)?.window?.let { window ->
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(Section.valueOf(section).label) },
                    actions = {
                        IconButton(onClick = ::startSync, enabled = !syncBusy) {
                            when {
                                syncBusy -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp).semantics { contentDescription = "正在同步数据" },
                                    strokeWidth = 2.dp,
                                )
                                credentials == null -> Icon(Icons.Default.CloudOff, contentDescription = "设置同步")
                                syncFailed -> Icon(Icons.Default.SyncProblem, contentDescription = "同步失败，点击重试")
                                syncedSnapshot != null && localMatchesSync -> Icon(Icons.Default.CloudDone, contentDescription = "同步成功，点击再次同步")
                                else -> Icon(Icons.Default.Sync, contentDescription = "待同步，点击同步数据")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                )
            },
            bottomBar = if (wide) ({}) else ({
                NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
                    Section.entries.forEach { item ->
                        NavigationBarItem(
                            selected = section == item.name,
                            onClick = { if (section != item.name) fromLibrary = false; section = item.name },
                            icon = { Icon(item.icon(), contentDescription = null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }),
        ) { inset ->
            Row(Modifier.fillMaxSize().padding(inset)) {
                if (wide) NavigationRail {
                    Section.entries.forEach { item ->
                        NavigationRailItem(
                            selected = section == item.name,
                            onClick = { if (section != item.name) fromLibrary = false; section = item.name },
                            icon = { Icon(item.icon(), contentDescription = null) },
                            label = { Text(item.label) },
                            alwaysShowLabel = true,
                        )
                    }
                }
                androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val width = if (section == Section.Library.name) Modifier else Modifier.widthIn(max = 760.dp)
                Column(width.fillMaxSize().padding(horizontal = if (wide) 28.dp else 20.dp, vertical = 12.dp)) {
                    when (Section.valueOf(section)) {
                        Section.Today -> Column(Modifier.verticalScroll(rememberScrollState())) {
                            TodayPage(database, settings,
                                onReview = { section = Section.Review.name },
                                onSearch = { section = Section.Search.name })
                        }
                        Section.Search -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            if (fromLibrary) TextButton(onClick = {
                                fromLibrary = false
                                section = Section.Library.name
                            }) { Text("返回词库") }
                            SearchPage(database, initialQuery, if (fromLibrary) "" else source,
                                !fromLibrary && reviewBeforeLookup, searchRequestId, fromLibrary,
                                onQueryConsumed = { initialQuery = "" }, onSelection = onSelection)
                        }
                        Section.Library -> libraryState.SaveableStateProvider(Section.Library.name) {
                            LibraryPage(database, onLookup = { word ->
                                fromLibrary = true
                                initialQuery = word
                                searchRequestId++
                                section = Section.Search.name
                            })
                        }
                        Section.Review -> ReviewPage(database, settings, syncRevision, onSelection)
                        Section.Settings -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            SettingsPage(
                        settings = settings,
                        theme = theme,
                        onThemeChange = { value -> scope.launch { settingsRepository.setTheme(value) } },
                        onNewPerDayChange = { value -> scope.launch { settingsRepository.setNewPerDay(value) } },
                        onRetentionChange = { value -> scope.launch { settingsRepository.setRetention(value) } },
                        onReverseChange = { value -> scope.launch { settingsRepository.setReverseCards(value) } },
                        hasImportedSettings = preview?.backup?.settings != null,
                        includeImportedSettings = includeImportedSettings,
                        onIncludeImportedSettingsChange = { includeImportedSettings = it },
                        accessibilityEnabled = accessibilityEnabled,
                        notificationsEnabled = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                        excludedPackages = settings.accessibilityExcludedPackages,
                        onExcludedPackagesChange = { value -> scope.launch {
                            runCatching { settingsRepository.setAccessibilityExcludedPackages(value) }
                                .onFailure { message = it.message ?: "应用列表无效" }
                        } },
                        onOpenAccessibility = {
                            context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        },
                        onRequestNotifications = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        credentials = credentials,
                        syncBusy = syncBusy,
                        syncMessage = syncMessage,
                        onSaveCredentials = { account, folder, password ->
                            scope.launch {
                                runCatching { syncCredentialsStore.save(account, folder, password) }
                                    .onSuccess {
                                        syncedSnapshot = null
                                        syncFailed = false
                                        syncMessage = ""
                                        message = "坚果云凭据已加密保存"
                                    }
                                    .onFailure { message = it.message ?: "保存失败" }
                            }
                        },
                        onDisconnect = {
                            scope.launch {
                                syncCredentialsStore.disconnect()
                                syncedSnapshot = null
                                syncFailed = false
                                syncMessage = ""
                                message = "已断开坚果云凭据，学习数据仍保留在本机"
                            }
                        },
                        onSync = ::startSync,
                        message = message,
                        preview = preview?.summary,
                        error = importError,
                        onImport = { if (!importing) importPicker.launch(arrayOf("application/json", "text/json")) },
                        onExport = { exportPicker.launch("lexi-backup.json") },
                        onConfirmImport = {
                            val checked = preview
                            if (checked != null && !importing) scope.launch {
                                importing = true
                                try {
                                    val result = repository.import(checked.backup, settings.retention)
                                    message = "导入完成。新增词条 ${result.summary.wordsAdded}，新增历史 ${result.summary.historyAdded}，重放进度 ${result.summary.progressReplayed}"
                                    if (includeImportedSettings) {
                                        try {
                                            checked.backup.settings?.let { settingsRepository.importSettings(it) }
                                            message += "；已导入复习设置"
                                        } catch (failure: Exception) {
                                            message += "；学习数据已导入，复习设置未应用：${failure.message ?: "保存失败"}"
                                        }
                                    }
                                    preview = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    message = failure.message ?: "导入失败，未写入数据"
                                } finally {
                                    importing = false
                                }
                            }
                        },
                            )
                        }
                    }
                }
                }
            }
        }
    }
}

private suspend fun loadReviewQueue(database: LexiDatabase, settings: ReviewSettings) = withContext(Dispatchers.Default) {
    ReviewQueuePlanner.plan(database.dao().cards("study"), System.currentTimeMillis(), settings.newPerDay,
        database.dao().cards("recall"), settings.reverseCards)
}

@Composable
private fun SearchPage(
    database: LexiDatabase,
    startQuery: String,
    source: String,
    reviewBeforeLookup: Boolean,
    requestId: Int,
    fromLibrary: Boolean,
    onQueryConsumed: () -> Unit,
    onSelection: (String) -> Unit,
    showInput: Boolean = true,
) {
    var query by remember { mutableStateOf(startQuery) }
    var result by remember { mutableStateOf("") }
    var cached by remember { mutableStateOf<WordEntry?>(null) }
    var phraseTranslation by remember { mutableStateOf("") }
    var phraseProvider by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf("") }
    var favorite by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pronunciationPlayer = remember(context) { PronunciationPlayer(context) }
    DisposableEffect(pronunciationPlayer) { onDispose { pronunciationPlayer.close() } }
    val lookupService = remember { LookupService() }
    val translationService = remember { TranslationService() }
    var activeRequest by remember { mutableStateOf<Job?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }
    suspend fun performLookup(raw: String, recordHistory: Boolean = true) {
        busy = true
        detail = raw.trim()
        cached = null
        phraseTranslation = ""
        phraseProvider = ""
        try {
            val kind = LookupInput.classify(detail.takeIf { it.length <= LookupInput.MAX_TEXT_LENGTH }.orEmpty())
            result = when (kind) {
                null -> when {
                    detail.isEmpty() -> "请输入要查询的内容"
                    detail.length > LookupInput.MAX_TEXT_LENGTH -> "内容最多 5,000 个字符"
                    else -> "请输入英文单词或短语"
                }
                LookupInput.Kind.Phrase -> {
                    val translated = translationService.translate(detail)
                    coroutineContext.ensureActive()
                    phraseTranslation = translated.text
                    phraseProvider = translated.provider
                    ""
                }
                LookupInput.Kind.Word -> {
                    val word = requireNotNull(LookupInput.normalize(detail))
                    val previous = database.dao().word(word)?.let { BackupCodec.decodeWord(it.payloadJson) }
                    val found = previous ?: lookupService.lookup(word).also {
                        coroutineContext.ensureActive()
                        database.dao().putWord(WordRow(word, it.fetchedAt, BackupCodec.encodeWord(it)))
                    }
                    val isFavorite = database.dao().card(word, "study") != null
                    coroutineContext.ensureActive()
                    cached = found
                    favorite = isFavorite
                    if (recordHistory) {
                        val now = System.currentTimeMillis()
                        val id = java.util.UUID.randomUUID().toString()
                        val event = HistoryEvent(id, word, now, context = detail.take(300), title = "Lexi Android")
                        database.dao().putHistory(HistoryRow(id, word, now, BackupCodec.encodeHistory(event)))
                    }
                    ""
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            result = failure.message ?: "查询失败"
        } finally {
            if (coroutineContext[Job]?.isActive == true) {
                busy = false
                onQueryConsumed()
            }
        }
    }
    fun runRequest(action: suspend () -> Unit) {
        activeRequest?.cancel()
        val generation = ++requestGeneration
        busy = true
        activeRequest = scope.launch {
            try {
                action()
            } finally {
                if (generation == requestGeneration) busy = false
            }
        }
    }
    LaunchedEffect(requestId) {
        if (requestId > 0) {
            requestGeneration++
            activeRequest?.cancel()
            busy = false
            query = startQuery
            result = ""
            cached = null
            phraseTranslation = ""
            phraseProvider = ""
            detail = ""
        }
        if (requestId > 0 && startQuery.isNotBlank() && !reviewBeforeLookup) {
            runRequest { performLookup(startQuery, recordHistory = !fromLibrary) }
        }
    }
    if (source.isNotBlank()) Text(source, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
    if (source == "来自快捷设置" && startQuery.isBlank()) Text("剪贴板没有可查询的文字。", modifier = Modifier.padding(top = 8.dp))
    if (reviewBeforeLookup && startQuery.isNotBlank()) Text("已读取文本，请检查或编辑后查询。", modifier = Modifier.padding(top = 8.dp))
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        keyboard?.hide()
        val submitted = query
        runRequest { performLookup(submitted) }
        Unit
    }
    if (showInput) {
        OutlinedTextField(query, { query = it; result = "" }, label = { Text("英文单词、短语或句子") },
            maxLines = 4, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!busy && query.isNotBlank()) search() }),
            modifier = Modifier.fillMaxWidth())
        LexiButton(onClick = search, enabled = !busy && query.isNotBlank(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(if (busy) "处理中…" else LookupInput.classify(query)?.action ?: "查询")
        }
    } else if (busy) {
        Text("处理中…")
    }
    if (result.isNotBlank()) Text(result, modifier = Modifier.padding(top = 12.dp))
    cached?.let { entry ->
        LexiCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(entry.word, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif)
            if (entry.phonetic.isNotBlank()) Text(entry.phonetic, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { pronunciationPlayer.play(entry.word) }) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "播放发音")
        }
        IconButton(onClick = {
            runRequest {
                try {
                    val fetched = lookupService.lookup(entry.word)
                    val refreshed = BackupRepository(database).updateWord(entry.word) { BackupMerger.mergeWord(it, fetched) }
                    coroutineContext.ensureActive()
                    cached = refreshed
                    result = "词条已刷新"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    result = failure.message ?: "刷新失败，保留原缓存"
                }
            }
        }, enabled = !busy) { Icon(Icons.Default.Refresh, contentDescription = "刷新词条") }
        }
        LexiButton(onClick = {
            scope.launch {
                try {
                    ReviewRepository(database).addFavorite(entry.word)
                    if (cached?.word == entry.word) favorite = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (cached?.word == entry.word) result = failure.message ?: "收藏失败"
                }
            }
        }, enabled = !favorite && !busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(if (favorite) "已加入生词本" else "收藏并加入复习")
        }
        }
        }
        if (detail.isNotBlank() && detail != entry.word) Text("原文：$detail", modifier = Modifier.padding(top = 8.dp))
        key(entry.word, entry.fetchedAt) { WordContent(database, entry, onSelection) }
    }
    if (phraseTranslation.isNotBlank()) {
        if (!showInput || detail != query.trim()) SelectionContainer { Text(detail, modifier = Modifier.padding(top = 6.dp)) }
        Text("${providerName(phraseProvider)} · 临时翻译", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
        SelectionContainer { Text(phraseTranslation, modifier = Modifier.padding(top = 6.dp)) }
    }
}

@Composable
private fun SelectionResultDialog(database: LexiDatabase, query: String, onDismiss: () -> Unit) {
    var nestedQuery by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(LookupInput.classify(query)?.action.orEmpty()) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                SearchPage(database, query, "", false, 1, false,
                    onQueryConsumed = {}, onSelection = { nestedQuery = it }, showInput = false)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("返回") } },
    )
    nestedQuery?.let { SelectionResultDialog(database, it) { nestedQuery = null } }
}

@Composable
private fun WordContent(database: LexiDatabase, entry: WordEntry, onSelection: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val body = MaterialTheme.typography.bodyLarge
    val scope = rememberCoroutineScope()
    val repository = remember(database) { BackupRepository(database) }
    val lookupService = remember { LookupService() }
    val translationService = remember { TranslationService() }
    var current by remember(entry) { mutableStateOf(entry) }
    var loadingChinese by remember { mutableStateOf(false) }
    var loadingYoudao by remember { mutableStateOf(false) }
    var loadingExamples by remember { mutableStateOf(false) }
    var chineseError by remember { mutableStateOf("") }
    var youdaoError by remember { mutableStateOf("") }
    var examplesError by remember { mutableStateOf("") }

    fun loadChinese() {
        loadingChinese = true
        chineseError = ""
        val source = translationSource(current)
        scope.launch {
            try {
                val translated = translationService.translateDefinitions(source)
                current = repository.updateWord(entry.word) {
                    check(translationSource(it) == source) { "英文释义已更新，请重试" }
                    it.copy(translation = translated.text, translatedAt = System.currentTimeMillis(),
                        translationSource = source, translationProvider = translated.provider)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                chineseError = failure.message ?: "中文辅助获取失败"
            } finally {
                loadingChinese = false
            }
        }
    }

    fun loadYoudao() {
        loadingYoudao = true
        youdaoError = ""
        scope.launch {
            try {
                val definitions = lookupService.chineseDefinitions(entry.word)
                current = repository.updateWord(entry.word) {
                    it.copy(youdaoTranslation = definitions, youdaoTranslatedAt = System.currentTimeMillis())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                youdaoError = failure.message ?: "有道中文释义获取失败"
            } finally {
                loadingYoudao = false
            }
        }
    }

    fun loadExamples() {
        loadingExamples = true
        examplesError = ""
        scope.launch {
            try {
                val examples = lookupService.examples(entry.word)
                current = repository.updateWord(entry.word) {
                    it.copy(examples = examples.ifEmpty { it.examples.orEmpty() },
                        examplesFetchedAt = System.currentTimeMillis())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                examplesError = failure.message ?: "双语例句获取失败"
            } finally {
                loadingExamples = false
            }
        }
    }

    val machineTranslation = current.translation?.takeIf { it.isNotBlank() && translationMatches(current) }
    val youdaoDefinitions = current.youdaoTranslation?.takeIf { it.isNotBlank() }
    LaunchedEffect(entry.word, entry.fetchedAt) {
        if (youdaoDefinitions == null) loadYoudao()
        if (machineTranslation == null && current.meanings.any { it.definitions.isNotEmpty() }) loadChinese()
        if (current.examples == null) loadExamples()
    }

    Column {
        WordContentHeading("英文释义")
        current.meanings.forEach { meaning ->
            if (meaning.partOfSpeech.isNotBlank()) Text(meaning.partOfSpeech,
                style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.padding(top = 8.dp))
            meaning.definitions.forEach { definition ->
                LookupSelectionText(definition.definition, body, colors.onSurface,
                    Modifier.padding(top = 6.dp), onSelection)
            }
        }

        WordContentHeading("中文释义")
        if (machineTranslation != null || current.meanings.any { it.definitions.isNotEmpty() }) {
            Text(
                if (machineTranslation == null) "机器翻译"
                else "机器翻译 · ${providerName(current.translationProvider.orEmpty())}",
                style = MaterialTheme.typography.labelLarge, color = colors.primary,
            )
            if (machineTranslation != null) {
                SelectionContainer { Text(machineTranslation) }
            } else {
                if (loadingChinese) Text("正在翻译英文释义…", color = colors.onSurfaceVariant)
                if (chineseError.isNotBlank()) {
                    Text(chineseError, color = colors.error)
                    TextButton(onClick = ::loadChinese) { Text("重试机器翻译") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Text("有道词典", style = MaterialTheme.typography.labelLarge, color = colors.primary)
        if (youdaoDefinitions != null) {
            SelectionContainer { Text(youdaoDefinitions) }
        } else {
            if (loadingYoudao) Text("正在获取有道释义…", color = colors.onSurfaceVariant)
            if (youdaoError.isNotBlank()) {
                Text(youdaoError, color = colors.error)
                TextButton(onClick = ::loadYoudao) { Text("重试有道释义") }
            }
        }

        WordContentHeading("用法例句")
        val bilingual = current.examples.orEmpty()
        val english = current.meanings.flatMap { meaning -> meaning.definitions.map { it.example.trim() } }
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        if (bilingual.isNotEmpty()) {
            Text("有道双语例句", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            bilingual.forEach { example ->
                LookupSelectionText(example.sentence, body, colors.onSurface, Modifier.padding(top = 8.dp), onSelection)
                if (example.translation.isNotBlank()) SelectionContainer {
                    Text(example.translation, style = MaterialTheme.typography.bodyMedium)
                }
                if (example.source.isNotBlank()) Text(example.source, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
            }
        }
        val additional = english.filter { sentence -> bilingual.none { it.sentence.equals(sentence, ignoreCase = true) } }
        if (additional.isNotEmpty()) {
            Text("英文词典例句", style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.padding(top = if (bilingual.isEmpty()) 0.dp else 12.dp))
            additional.forEach { sentence ->
                LookupSelectionText(sentence, body, colors.onSurface, Modifier.padding(top = 8.dp), onSelection)
            }
        }
        when {
            loadingExamples -> Text("正在获取双语例句…", color = colors.onSurfaceVariant)
            examplesError.isNotBlank() -> {
                Text(examplesError, color = colors.error)
                TextButton(onClick = ::loadExamples) { Text("重试双语例句") }
            }
            current.examples?.isEmpty() == true -> Text("暂无有道双语例句", color = colors.onSurfaceVariant)
        }

        current.wordForms?.let { forms ->
            WordContentHeading("词形")
            SelectionContainer { Text("原形 · ${forms["base"]?.jsonPrimitive?.content.orEmpty()}") }
            forms["forms"]?.jsonArray?.forEach { item ->
                val form = item.jsonObject
                SelectionContainer {
                    Text("${form["name"]?.jsonPrimitive?.content.orEmpty()} · ${form["value"]?.jsonPrimitive?.content.orEmpty()}")
                }
            }
        }
    }
}

@Composable
private fun WordContentHeading(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryPage(database: LexiDatabase, onLookup: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val reviewRepository = remember(database) { ReviewRepository(database) }
    val historyRepository = remember(database) { HistoryRepository(database) }
    var selected by rememberSaveable { mutableStateOf("历史") }
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("最近") }
    var rows by remember { mutableStateOf(emptyList<LibraryItem>()) }
    var refresh by remember { mutableStateOf(0) }
    var confirmWord by remember { mutableStateOf<String?>(null) }
    var undoWord by remember { mutableStateOf<String?>(null) }
    var undoHistory by remember { mutableStateOf(emptyList<HistoryRow>()) }
    var undoCards by remember { mutableStateOf(emptyList<CardRow>()) }
    var status by remember { mutableStateOf("") }
    var menuWord by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loadedSection by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selected, sort, refresh, search.takeIf { selected == "历史" }) {
        val section = selected
        val order = sort
        val filter = search.trim()
        rows = withContext(Dispatchers.Default) {
            if (section == "历史") {
                database.dao().historyGroups(filter, order).map {
                    LibraryItem(it.word, "${it.queryCount} 次查询 · 最近 ${formatTime(it.latestAt)}")
                }
            } else {
                val cards = database.dao().cards("study")
                val ordered = when (order) {
                    "最早收藏" -> cards.sortedWith(compareBy({ it.addedAt }, { it.word }))
                    "到期" -> cards.sortedWith(compareBy({ it.dueAt }, { it.word }))
                    else -> cards.sortedWith(compareByDescending<CardRow> { it.addedAt }.thenBy { it.word })
                }
                ordered.map { row ->
                    val card = BackupCodec.decodeCard(row.payloadJson)
                    val state = card.fsrs?.get("state")?.toString()?.toIntOrNull() ?: 0
                    LibraryItem(row.word, "${when (state) { 0 -> "新词"; 1 -> "学习中"; 2 -> "复习"; else -> "重学" }} · 到期 ${formatTime(row.dueAt)}")
                }
            }
        }
        loadedSection = section
    }
    val visibleRows = remember(rows, loadedSection, selected, search) {
        if (loadedSection == selected) rows.filter { it.word.contains(search.trim(), ignoreCase = true) } else emptyList()
    }
    Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = selected == "历史", onClick = { selected = "历史"; sort = "最近" }, label = { Text("历史") })
        FilterChip(selected = selected == "生词本", onClick = { selected = "生词本"; sort = "最近收藏" }, label = { Text("生词本") })
    }
    OutlinedTextField(search, { search = it }, label = { Text("筛选单词") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        (if (selected == "历史") listOf("最近", "最早", "次数") else listOf("最近收藏", "最早收藏", "到期")).forEach { item ->
            FilterChip(selected = sort == item, onClick = { sort = item }, label = { Text(item) })
        }
    }
    if (undoWord != null && ((selected == "历史" && undoHistory.isNotEmpty()) || (selected == "生词本" && undoCards.isNotEmpty()))) {
        OutlinedButton(enabled = !editing, onClick = {
            if (undoWord == null) return@OutlinedButton
            val restoreHistory = selected == "历史"
            editing = true
            scope.launch {
                try {
                    if (restoreHistory) historyRepository.restore(undoHistory) else reviewRepository.restoreFavorite(undoCards)
                    undoWord = null
                    undoHistory = emptyList()
                    undoCards = emptyList()
                    refresh++
                    status = "已撤销"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    status = failure.message ?: "撤销失败"
                } finally {
                    editing = false
                }
            }
        }) { Text("撤销") }
    }
    if (status.isNotBlank()) Text(status, modifier = Modifier.padding(bottom = 6.dp))
    if (visibleRows.isEmpty()) Text(when {
        search.isNotBlank() -> "没有匹配的单词"
        selected == "历史" -> "暂无查询记录"
        else -> "暂无收藏单词"
    })
    LazyColumn { items(visibleRows, key = { it.word }) { row ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { onLookup(row.word) }.padding(vertical = 12.dp)) {
                Text(row.word, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif)
                Text(row.subtitle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
            androidx.compose.foundation.layout.Box {
                IconButton(onClick = { menuWord = row.word }, enabled = !editing) {
                    Icon(Icons.Default.MoreVert, contentDescription = "${row.word}的更多操作")
                }
                androidx.compose.material3.DropdownMenu(expanded = menuWord == row.word, onDismissRequest = { menuWord = null }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (selected == "历史") "删除历史" else "取消收藏") },
                        onClick = { menuWord = null; confirmWord = row.word },
                    )
                }
            }
        }
        HorizontalDivider()
    } }
    confirmWord?.let { word ->
        AlertDialog(
            onDismissRequest = { confirmWord = null },
            title = { Text(if (selected == "历史") "删除查询历史？" else "取消收藏？") },
            text = { Text(if (selected == "历史") "将删除“$word”的所有查询记录，词条缓存和复习卡不受影响。" else "将删除“$word”的正向和反向复习进度，词条缓存和查询历史会保留。") },
            confirmButton = { TextButton(onClick = {
                confirmWord = null
                val deleteHistory = selected == "历史"
                editing = true
                scope.launch {
                    try {
                        if (deleteHistory) {
                            undoHistory = historyRepository.deleteWord(word)
                            undoCards = emptyList()
                        } else {
                            undoCards = reviewRepository.cancelFavorite(word)
                            undoHistory = emptyList()
                        }
                        undoWord = word
                        refresh++
                        status = if (deleteHistory) "已删除查询记录" else "已取消收藏"
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        status = failure.message ?: "删除失败"
                    } finally {
                        editing = false
                    }
                }
            }) { Text(if (selected == "历史") "删除" else "取消收藏") } },
            dismissButton = { TextButton(onClick = { confirmWord = null }) { Text("保留") } },
        )
    }
}

private data class LibraryItem(val word: String, val subtitle: String)

@Composable
private fun ReviewPage(database: LexiDatabase, settings: ReviewSettings, syncRevision: Int, onSelection: (String) -> Unit) {
    val repository = remember(database) { ReviewRepository(database) }
    var queue by remember { mutableStateOf(emptyList<CardRow>()) }
    var nextAvailableAt by remember { mutableStateOf<Long?>(null) }
    var current by remember { mutableStateOf<CardRow?>(null) }
    var word by remember { mutableStateOf<WordEntry?>(null) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    var undo by rememberSaveable(
        stateSaver = listSaver<Pair<CardRow, CardRow>?, String>(
            save = { value -> value?.let { listOf(it.first.kind, it.first.payloadJson, it.second.payloadJson) } ?: emptyList() },
            restore = { saved ->
                if (saved.size != 3) null else {
                    val (kind, gradedJson, previousJson) = saved
                    fun row(json: String): CardRow = BackupCodec.decodeCard(json).let { card ->
                        CardRow(card.word, kind, card.addedAt, card.updatedAt, card.dueAt, json)
                    }
                    row(gradedJson) to row(previousJson)
                }
            },
        ),
    ) { mutableStateOf(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pronunciationPlayer = remember(context) { PronunciationPlayer(context) }
    DisposableEffect(pronunciationPlayer) { onDispose { pronunciationPlayer.close() } }

    suspend fun reload(preferredWord: String? = null) {
        val plan = loadReviewQueue(database, settings)
        queue = plan.cards
        nextAvailableAt = plan.nextAvailableAt
        current = plan.cards.firstOrNull { it.word == preferredWord } ?: plan.cards.firstOrNull()
        word = current?.let { row -> database.dao().word(row.word)?.let { BackupCodec.decodeWord(it.payloadJson) } }
    }

    LaunchedEffect(database, settings, syncRevision) {
        val previous = current
        reload(previous?.word)
        if (previous != null && (current?.word != previous.word || current?.kind != previous.kind)) {
            revealed = false
            scroll.scrollTo(0)
        }
    }
    LaunchedEffect(queue.isEmpty(), nextAvailableAt, settings) {
        val due = nextAvailableAt
        if (queue.isEmpty() && due != null) {
            delay((due - System.currentTimeMillis()).coerceAtLeast(0))
            reload()
            revealed = false
        }
    }

    fun submit(rating: ReviewRating) {
        val selected = current ?: return
        if (busy) return
        scope.launch {
            busy = true
            error = ""
            try {
                val oldCard = BackupCodec.decodeCard(selected.payloadJson)
                val updated = FsrsScheduler.schedule(oldCard, rating, System.currentTimeMillis(), settings.retention)
                val updatedRow = selected.copy(updatedAt = updated.updatedAt, dueAt = updated.dueAt,
                    payloadJson = BackupCodec.encodeCard(updated))
                repository.save(selected, updatedRow)
                undo = updatedRow to selected
                reload()
                revealed = false
                scroll.scrollTo(0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "评分保存失败"
            }
            busy = false
        }
    }

    fun undoLast() {
        val latest = undo ?: return
        if (busy) return
        scope.launch {
            busy = true
            try {
                repository.undo(latest.first, latest.second)
                undo = null
                reload(latest.second.word)
                revealed = true
                scroll.scrollTo(0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "撤销失败"
            }
            busy = false
        }
    }
    val row = current
    val entry = word
    val showFixedGrades = revealed && row != null && entry != null
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            Text("${queue.size} 张在本轮 · ${settings.newPerDay} 张新词上限", modifier = Modifier.padding(top = 6.dp))
            if (row == null || entry == null) {
                Spacer(Modifier.height(28.dp))
                Text(nextAvailableAt?.let { "下一张可复习时间：${formatTime(it)}" } ?: "当前没有可复习卡片")
            } else {
                LexiCard(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                    Column(Modifier.padding(24.dp)) {
                        Spacer(Modifier.height(8.dp))
                        Text(if (row.kind == "recall") "看中文/释义想英文" else "看英文回忆释义", style = MaterialTheme.typography.labelLarge)
                        val chinesePrompt = entry.youdaoTranslation ?: entry.translation?.takeIf { translationMatches(entry) }
                        val reversePrompt = chinesePrompt ?: entry.meanings.firstOrNull()?.definitions?.firstOrNull()?.definition.orEmpty()
                        if (row.kind == "recall") {
                            val prompt = maskTarget(reversePrompt, entry.word)
                            val modifier = Modifier.padding(top = 16.dp)
                            val style = MaterialTheme.typography.titleLarge
                            if (chinesePrompt == null) {
                                LookupSelectionText(prompt, style, MaterialTheme.colorScheme.onSurface, modifier, onSelection)
                            } else {
                                Text(prompt, style = style, modifier = modifier)
                            }
                        } else {
                            val focusRequester = remember { FocusRequester() }
                            var focusRequested by remember { mutableStateOf(false) }
                            Text(entry.word, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif,
                                modifier = Modifier.padding(top = 16.dp)
                                    .focusRequester(focusRequester)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when {
                                            event.key == Key.Z && (event.isCtrlPressed || event.isMetaPressed) && undo != null -> { undoLast(); true }
                                            event.key == Key.Spacebar && !revealed -> { revealed = true; true }
                                            event.key == Key.Spacebar && revealed -> { submit(ReviewRating.Good); true }
                                            event.key == Key.Enter && !revealed -> { revealed = true; true }
                                            event.key == Key.Enter && revealed -> { submit(ReviewRating.Good); true }
                                            event.key == Key.One -> { submit(ReviewRating.Again); true }
                                            event.key == Key.Two -> { submit(ReviewRating.Hard); true }
                                            event.key == Key.Three -> { submit(ReviewRating.Good); true }
                                            event.key == Key.Four -> { submit(ReviewRating.Easy); true }
                                            else -> false
                                        }
                                    }
                                    .focusable()
                                    .onGloballyPositioned { coordinates ->
                                        if (!focusRequested && coordinates.isAttached) {
                                            focusRequested = true
                                            focusRequester.requestFocus()
                                        }
                                    })
                        }
                        if (revealed) {
                            if (row.kind == "recall") Text(entry.word, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif)
                            Text(entry.phonetic, modifier = Modifier.padding(top = 8.dp))
                            androidx.compose.material3.IconButton(onClick = { pronunciationPlayer.play(entry.word) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "播放发音")
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                        if (!revealed) {
                            TextButton(onClick = { revealed = true }, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
                                Text("显示答案")
                            }
                            ReviewGradeButtons(enabled = !busy, onGrade = ::submit)
                        }
                        undo?.let {
                            TextButton(onClick = ::undoLast, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
                                Text("撤销上次评分")
                            }
                        }
                        if (revealed) key(row.kind, entry.word, entry.fetchedAt) { WordContent(database, entry, onSelection) }
                    }
                }
            }
        }
        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
        if (showFixedGrades) {
            HorizontalDivider(Modifier.padding(bottom = 6.dp))
            ReviewGradeButtons(enabled = !busy, onGrade = ::submit)
        }
    }
}

@Composable
private fun ReviewGradeButtons(enabled: Boolean, onGrade: (ReviewRating) -> Unit) {
    val compactGrades = LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale > 1.25f
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ReviewRating.entries.chunked(if (compactGrades) 2 else 4).forEach { ratings ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ratings.forEach { rating ->
                    OutlinedButton(
                        onClick = { onGrade(rating) },
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.surface,
                            contentColor = colors.onSurface,
                        ),
                        border = BorderStroke(1.dp, colors.onSurfaceVariant.copy(alpha = if (enabled) 0.66f else 0.12f)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 12.dp),
                    ) { Text(rating.label) }
                }
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPage(
    settings: ReviewSettings,
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    onNewPerDayChange: (Int) -> Unit,
    onRetentionChange: (Double) -> Unit,
    onReverseChange: (Boolean) -> Unit,
    hasImportedSettings: Boolean,
    includeImportedSettings: Boolean,
    onIncludeImportedSettingsChange: (Boolean) -> Unit,
    credentials: SyncCredentials?,
    syncBusy: Boolean,
    syncMessage: String,
    accessibilityEnabled: Boolean,
    notificationsEnabled: Boolean,
    excludedPackages: Set<String>,
    onExcludedPackagesChange: (Set<String>) -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestNotifications: () -> Unit,
    onSaveCredentials: (String, String, String) -> Unit,
    onDisconnect: () -> Unit,
    onSync: () -> Unit,
    message: String,
    preview: String?,
    error: String,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onConfirmImport: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    var account by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("Lexi") }
    var password by remember { mutableStateOf("") }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var excludedApps by remember(excludedPackages) { mutableStateOf(excludedPackages.joinToString("\n")) }
    LaunchedEffect(credentials?.account, credentials?.folder) {
        if (credentials != null) {
            account = credentials.account
            folder = credentials.folder
        }
    }
    Text("版本 ${version.versionName} (${version.longVersionCode})", style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(bottom = 12.dp))
    Text("外观", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppTheme.entries.forEach { option ->
            FilterChip(selected = theme == option, onClick = { onThemeChange(option) }, label = { Text(option.label) })
        }
    }
    Text("复习", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp))
    Text("每日新词上限 ${settings.newPerDay}", modifier = Modifier.padding(top = 8.dp))
    var newPerDay by remember(settings.newPerDay) { mutableStateOf(settings.newPerDay.toFloat()) }
    Slider(value = newPerDay, onValueChange = { newPerDay = it }, onValueChangeFinished = { onNewPerDayChange(newPerDay.toInt()) },
        valueRange = 0f..200f, steps = 19)
    Text("目标记得率", modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
        listOf(0.85, 0.88, 0.9, 0.92, 0.95).forEach { value ->
            FilterChip(selected = settings.retention == value, onClick = { onRetentionChange(value) }, label = { Text("${(value * 100).toInt()}%") })
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("加入反向卡")
            Text("正向卡进入长期复习后加入独立卡片", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = settings.reverseCards, onCheckedChange = onReverseChange)
    }
    Text("同步与数据", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
    Text("坚果云 WebDAV", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    OutlinedTextField(account, { account = it }, label = { Text("坚果云账号") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    OutlinedTextField(folder, { folder = it }, label = { Text("一级文件夹") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    OutlinedTextField(password, { password = it }, label = { Text("应用密码") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
        LexiButton(onClick = onImport) { Text("导入 JSON") }
        LexiButton(onClick = onExport) { Text("导出备份") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        LexiButton(onClick = { onSaveCredentials(account, folder, password); password = "" }, enabled = !syncBusy) { Text("保存凭据") }
        LexiButton(onClick = onSync, enabled = credentials != null && !syncBusy) { Text(if (syncBusy) "同步中" else "立即同步") }
        if (credentials != null) OutlinedButton(onClick = { confirmDisconnect = true }, enabled = !syncBusy) { Text("断开") }
    }
    credentials?.let {
        Text("已配置 · 最近同步 ${it.lastSyncAt?.let(::formatTime) ?: "尚未同步"}", modifier = Modifier.padding(top = 8.dp))
    }
    if (syncMessage.isNotBlank()) Text(syncMessage, modifier = Modifier.padding(top = 8.dp))
    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        title = { Text("断开坚果云？") },
        text = { Text("只会移除本机保存的坚果云凭据，不会删除本机学习数据或云端快照。") },
        confirmButton = { TextButton(onClick = { confirmDisconnect = false; onDisconnect() }) { Text("断开") } },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("取消") } },
    )
    preview?.let {
        LexiCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("导入预览", style = MaterialTheme.typography.titleSmall)
                Text(it, modifier = Modifier.padding(top = 8.dp))
                if (hasImportedSettings) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(includeImportedSettings, onIncludeImportedSettingsChange)
                    Text("导入复习设置")
                }
                LexiButton(onClick = onConfirmImport, modifier = Modifier.padding(top = 12.dp)) { Text("合并到本机") }
            }
        }
    }
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
    if (message.isNotBlank()) Text(message, modifier = Modifier.padding(top = 12.dp))
    Text("取词入口与隐私", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 28.dp))
    Text("支持系统文本选择、分享和快捷设置剪贴板入口。剪贴板只在点击磁贴时读取。", modifier = Modifier.padding(top = 8.dp))
    Text("无障碍选区查词 · ${if (accessibilityEnabled) "已开启" else "已关闭"}", style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 16.dp))
    Text("只接收系统暴露的文本选区事件，忽略密码输入，不读取窗口内容，不自动查询网络。", modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        LexiButton(onClick = onOpenAccessibility) { Text(if (accessibilityEnabled) "管理无障碍服务" else "打开无障碍设置") }
        OutlinedButton(onClick = onRequestNotifications, enabled = !notificationsEnabled) {
            Text(if (notificationsEnabled) "通知已允许" else "允许选区通知")
        }
    }
    OutlinedTextField(excludedApps, { excludedApps = it }, label = { Text("排除的应用包名") },
        supportingText = { Text("每行一个，例如 com.example.reader") }, minLines = 2,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    LexiButton(onClick = {
        val packages = excludedApps.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        onExcludedPackagesChange(packages)
    }, modifier = Modifier.padding(top = 4.dp)) { Text("保存排除列表") }
    Text("主动查词的单词或短语会发送给词典/翻译服务。学习数据默认保存在本机，坚果云只在手动同步时接收学习数据。",
        modifier = Modifier.padding(top = 16.dp))
}

@Composable
internal fun LexiCard(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface),
        content = content,
    )
}

@Composable
internal fun LexiButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
        ),
        contentPadding = contentPadding,
        content = content,
    )
}

private fun Section.icon() = when (this) {
    Section.Today -> Icons.Default.CalendarToday
    Section.Search -> Icons.Default.Search
    Section.Library -> Icons.Default.Book
    Section.Review -> Icons.Default.Style
    Section.Settings -> Icons.Default.Settings
}

private fun translationSource(entry: WordEntry): String = entry.meanings.flatMap { meaning ->
    meaning.definitions.map { definition ->
        "${if (meaning.partOfSpeech.isNotBlank()) "${meaning.partOfSpeech}: " else ""}${definition.definition}"
    }
}.take(6).mapIndexed { index, text -> "${index + 1}. $text" }.joinToString("\n")

private fun translationMatches(entry: WordEntry): Boolean = entry.translationSource?.let { it == translationSource(entry) }
    ?: (entry.translation != null)

private fun maskTarget(text: String, word: String): String =
    text.replace(Regex("(?i)(?<![a-z])${Regex.escape(word)}(?![a-z])"), "_____")

private fun providerName(provider: String) = when (provider) {
    "google" -> "Google 翻译"
    "mymemory" -> "MyMemory"
    "youdao" -> "有道词典"
    else -> "词典"
}

private fun formatTime(at: Long): String = java.time.Instant.ofEpochMilli(at)
    .atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

private fun isAccessibilityEnabled(context: android.content.Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    val expected = ComponentName(context, SelectionAccessibilityService::class.java)
    return manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
        it.resolveInfo.serviceInfo.packageName == expected.packageName && it.resolveInfo.serviceInfo.name == expected.className
    }
}
