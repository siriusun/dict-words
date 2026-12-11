package com.lexi.android

import android.content.Intent
import android.Manifest
import android.content.ComponentName
import android.app.Activity
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lexi.android.data.BackupCodec
import com.lexi.android.data.BackupRepository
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
import com.lexi.android.data.ReviewSettingsRepository
import com.lexi.android.core.review.FsrsScheduler
import com.lexi.android.core.platform.PronunciationPlayer
import com.lexi.android.core.lookup.LookupInput
import com.lexi.android.core.review.ReviewRating
import com.lexi.android.core.review.ReviewQueuePlanner
import com.lexi.android.core.sync.NutstoreSyncService
import com.lexi.android.core.sync.BackupMerger
import com.lexi.android.core.sync.SyncCredentials
import com.lexi.android.core.sync.SyncCredentialsStore
import com.lexi.android.entry.SelectionAccessibilityService
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class MainActivity : ComponentActivity() {
    private var incomingText by mutableStateOf("")
    private var incomingSource by mutableStateOf("")
    private var incomingNeedsReview by mutableStateOf(false)
    private var incomingRequestId by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        acceptIntent(intent)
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
        incomingText = receivedText.take(5000)
        val truncated = receivedText.length > 5000 || intent?.getBooleanExtra(EXTRA_TEXT_TRUNCATED, false) == true
        incomingNeedsReview = truncated || (fromClipboard && '\n' in receivedText) ||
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
    val syncCredentialsStore = remember { SyncCredentialsStore(context) }
    val credentials by syncCredentialsStore.credentials.collectAsState(initial = null)
    val syncService = remember { NutstoreSyncService(repository, syncCredentialsStore) }
    val scope = rememberCoroutineScope()
    var section by rememberSaveable { mutableStateOf(Section.Today.name) }
    var importedJson by remember { mutableStateOf("") }
    var searchRequestId by rememberSaveable { mutableStateOf(0) }
    var includeImportedSettings by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var syncBusy by remember { mutableStateOf(false) }
    var initialQuery by rememberSaveable { mutableStateOf(startQuery) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        message = if (granted) "选区通知已允许" else "通知未允许，可继续使用文本选择菜单和分享"
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("无法读取所选文件")
            }.onSuccess { importedJson = it }.onFailure { message = it.message ?: "读取失败" }
        }
    }
    LaunchedEffect(incomingRequestId) {
        if (startQuery.isNotBlank() || source.isNotBlank()) {
            initialQuery = startQuery
            searchRequestId++
            section = Section.Search.name
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = BackupCodec.encode(repository.export(settings.toBackupJson()))
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                    ?: error("无法写入所选文件")
            }.onSuccess { message = "备份已导出" }.onFailure { message = it.message ?: "导出失败" }
        }
    }

    val preview = remember(importedJson) { runCatching { BackupCodec.parse(importedJson) }.getOrNull() }
    LaunchedEffect(importedJson) { includeImportedSettings = false }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFF86D7B8), onPrimary = Color(0xFF00382D),
        secondary = Color(0xFFFFB77C), onSecondary = Color(0xFF482300),
        tertiary = Color(0xFFAEC6FF), onTertiary = Color(0xFF152F60),
        secondaryContainer = Color(0xFF234A3D), onSecondaryContainer = Color(0xFFD7F4E6),
        background = Color(0xFF101918), surface = Color(0xFF101918), surfaceContainer = Color(0xFF16211F),
    ) else lightColorScheme(
        primary = Color(0xFF176B57), onPrimary = Color.White,
        secondary = Color(0xFF9D4D2F), onSecondary = Color.White,
        tertiary = Color(0xFF3D5D91), onTertiary = Color.White,
        secondaryContainer = Color(0xFFD8ECE5), onSecondaryContainer = Color(0xFF123E32),
        background = Color(0xFFF5F7F6), surface = Color(0xFFF5F7F6), surfaceContainer = Color(0xFFEEF2F0),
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
                    title = {
                        Column {
                            Text("Lexi", style = MaterialTheme.typography.titleSmall)
                            Text(Section.valueOf(section).label, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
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
                            onClick = { section = item.name },
                            icon = { Icon(item.icon(), contentDescription = item.label) },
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
                            onClick = { section = item.name },
                            icon = { Icon(item.icon(), contentDescription = item.label) },
                            label = { Text(item.label) },
                            alwaysShowLabel = true,
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxSize().padding(horizontal = if (wide) 28.dp else 20.dp, vertical = 12.dp)) {
                    when (Section.valueOf(section)) {
                        Section.Today -> TodayPage(database, settings, onReview = { section = Section.Review.name })
                        Section.Search -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            SearchPage(database, initialQuery, source, reviewBeforeLookup, searchRequestId,
                                onQueryConsumed = { initialQuery = "" })
                        }
                        Section.Library -> LibraryPage(database, onLookup = { word ->
                            initialQuery = word
                            searchRequestId++
                            section = Section.Search.name
                        })
                        Section.Review -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            ReviewPage(database, settings)
                        }
                        Section.Settings -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            SettingsPage(
                        settings = settings,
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
                        onSaveCredentials = { account, folder, password ->
                            scope.launch {
                                runCatching { syncCredentialsStore.save(account, folder, password) }
                                    .onSuccess { message = "坚果云凭据已加密保存" }
                                    .onFailure { message = it.message ?: "保存失败" }
                            }
                        },
                        onDisconnect = {
                            scope.launch {
                                syncCredentialsStore.disconnect()
                                message = "已断开坚果云凭据，学习数据仍保留在本机"
                            }
                        },
                        onSync = {
                            val config = credentials
                            if (config == null) message = "请先配置坚果云账号和应用密码"
                            else scope.launch {
                                syncBusy = true
                                runCatching { syncService.sync(config, settings.retention) }
                                    .onSuccess { result ->
                                        message = "同步完成：新增词条 ${result.summary.wordsAdded}、历史 ${result.summary.historyAdded}、重放 ${result.summary.progressReplayed}、保留较新 ${result.summary.progressKeptNewer}、日志不完整 ${result.summary.progressIncomplete}、远端快照 ${result.remoteSnapshots}" +
                                            if (result.cleanupPending) "；旧快照未完全清理" else ""
                                    }
                                    .onFailure { message = it.message ?: "同步失败" }
                                syncBusy = false
                            }
                        },
                        message = message,
                        preview = preview?.summary,
                        error = if (importedJson.isNotBlank() && preview == null) "文件格式无效或字段不符合 schema v3" else "",
                        onImport = { importPicker.launch(arrayOf("application/json", "text/json")) },
                        onExport = { exportPicker.launch("lexi-backup.json") },
                        onConfirmImport = {
                            val checked = preview
                            if (checked != null) scope.launch {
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
                                } catch (failure: Exception) {
                                    message = failure.message ?: "导入失败，未写入数据"
                                }
                                importedJson = ""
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

@Composable
private fun TodayPage(database: LexiDatabase, settings: ReviewSettings, onReview: () -> Unit) {
    var queue by remember { mutableStateOf(ReviewQueuePlanner.plan(emptyList(), System.currentTimeMillis(), settings.newPerDay)) }
    LaunchedEffect(database, settings) {
        queue = ReviewQueuePlanner.plan(database.dao().cards("study"), System.currentTimeMillis(), settings.newPerDay,
            database.dao().cards("recall"), settings.reverseCards)
    }
    Text("今天", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text("到期复习", style = MaterialTheme.typography.labelLarge)
            Text("${queue.dueReviews + queue.dueLearning} 张", style = MaterialTheme.typography.headlineSmall)
        }
        Column {
            Text("生词", style = MaterialTheme.typography.labelLarge)
            Text("${queue.newLeft} 张可学", style = MaterialTheme.typography.headlineSmall)
        }
    }
    Text("今日新词 ${queue.newToday}/${settings.newPerDay} · 目标记得率 ${"%.0f".format(settings.retention * 100)}%",
        modifier = Modifier.padding(top = 10.dp))
    Spacer(Modifier.height(18.dp))
    Button(onClick = onReview, enabled = queue.cards.isNotEmpty()) { Text("开始复习") }
    Spacer(Modifier.height(28.dp))
    Text("下一步", style = MaterialTheme.typography.titleMedium)
    Text("从其他应用选择文字，或在查词页输入单词。收藏的词会进入本地词库。", modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SearchPage(
    database: LexiDatabase,
    startQuery: String,
    source: String,
    reviewBeforeLookup: Boolean,
    requestId: Int,
    onQueryConsumed: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(startQuery) }
    var result by remember { mutableStateOf("") }
    var cached by remember { mutableStateOf<WordEntry?>(null) }
    var phraseTranslation by remember { mutableStateOf("") }
    var phraseProvider by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pronunciationPlayer = remember(context) { PronunciationPlayer(context) }
    DisposableEffect(pronunciationPlayer) { onDispose { pronunciationPlayer.close() } }
    val lookupService = remember { LookupService() }
    val translationService = remember { TranslationService() }
    suspend fun performLookup(raw: String) {
        busy = true
        detail = raw.trim()
        cached = null
        phraseTranslation = ""
        phraseProvider = ""
        try {
            result = when {
                detail.isEmpty() -> "请输入要查询的内容"
                detail.length > 5000 -> "内容最多 5,000 个字符"
                LookupInput.normalize(detail) == null && LookupInput.wordCount(detail) < 2 -> "请输入英文单词或短语"
                LookupInput.normalize(detail) == null -> {
                    val translated = translationService.translate(detail)
                    phraseTranslation = translated.text
                    phraseProvider = translated.provider
                    ""
                }
                else -> {
                    val word = requireNotNull(LookupInput.normalize(detail))
                    val previous = database.dao().word(word)?.let { BackupCodec.decodeWord(it.payloadJson) }
                    val found = previous ?: lookupService.lookup(word).also {
                        database.dao().putWord(WordRow(word, it.fetchedAt, BackupCodec.encodeWord(it)))
                    }
                    cached = found
                    val now = System.currentTimeMillis()
                    val id = java.util.UUID.randomUUID().toString()
                    val event = HistoryEvent(id, word, now, context = detail.take(300), title = "Lexi Android")
                    database.dao().putHistory(HistoryRow(id, word, now, BackupCodec.encodeHistory(event)))
                    if (previous != null) "已从离线缓存打开" else "已查询并保存到本地"
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            result = failure.message ?: "查询失败"
        } finally {
            busy = false
            onQueryConsumed()
        }
    }
    LaunchedEffect(requestId) {
        if (requestId > 0) {
            query = startQuery
            result = ""
            cached = null
            phraseTranslation = ""
            phraseProvider = ""
            detail = ""
        }
        if (requestId > 0 && startQuery.isNotBlank() && !reviewBeforeLookup) {
            performLookup(startQuery)
        }
    }
    Text("查词", style = MaterialTheme.typography.headlineMedium)
    if (source.isNotBlank()) Text(source, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
    if (source == "来自快捷设置" && startQuery.isBlank()) Text("剪贴板没有可查询的文字。", modifier = Modifier.padding(top = 8.dp))
    if (reviewBeforeLookup && startQuery.isNotBlank()) Text("已读取文本，请检查或编辑后查询。", modifier = Modifier.padding(top = 8.dp))
    OutlinedTextField(query, { query = it; result = "" }, label = { Text("英文单词或短语") }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
    Button(onClick = { scope.launch { performLookup(query) } }, enabled = !busy, modifier = Modifier.padding(top = 12.dp)) {
        Text(if (busy) "查询中" else "查询")
    }
    if (result.isNotBlank()) Text(result, modifier = Modifier.padding(top = 12.dp))
    cached?.let { entry ->
        Button(onClick = {
            scope.launch {
                busy = true
                try {
                    val refreshed = BackupMerger.mergeWord(entry, lookupService.lookup(entry.word))
                    database.dao().putWord(WordRow(refreshed.word, refreshed.fetchedAt, BackupCodec.encodeWord(refreshed)))
                    cached = refreshed
                    result = "词条已刷新"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    result = failure.message ?: "刷新失败，保留原缓存"
                }
                busy = false
            }
        }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text(if (busy) "刷新中" else "刷新词条") }
        Text(entry.word, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, modifier = Modifier.padding(top = 20.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(entry.phonetic, modifier = Modifier.weight(1f))
            androidx.compose.material3.IconButton(onClick = { pronunciationPlayer.play(entry.word, entry.audio) }) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "播放发音")
            }
        }
        if (detail.isNotBlank() && detail != entry.word) Text("原文：$detail", modifier = Modifier.padding(top = 8.dp))
        entry.meanings.forEach { meaning ->
            Text(meaning.partOfSpeech, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
            meaning.definitions.forEach { Text("• ${it.definition}${if (it.example.isNotBlank()) "\n${it.example}" else ""}", modifier = Modifier.padding(top = 6.dp)) }
        }
        entry.translation?.takeIf { translationMatches(entry) }?.let { translation ->
            Text("中文辅助 · ${providerName(entry.translationProvider.orEmpty())}", style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 16.dp))
            Text(translation, modifier = Modifier.padding(top = 6.dp))
        }
        val canTranslate = entry.meanings.any { it.definitions.isNotEmpty() }
        if (canTranslate && !translationMatches(entry)) Button(
            onClick = {
                scope.launch {
                    busy = true
                    try {
                        val sourceText = translationSource(entry)
                        val translated = translationService.translate(sourceText)
                        val updated = entry.copy(translation = translated.text, translatedAt = System.currentTimeMillis(),
                            translationSource = sourceText, translationProvider = translated.provider)
                        database.dao().putWord(WordRow(updated.word, updated.fetchedAt, BackupCodec.encodeWord(updated)))
                        cached = updated
                        result = "中文辅助已保存"
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        result = failure.message ?: "中文辅助获取失败"
                    }
                    busy = false
                }
            }, enabled = !busy, modifier = Modifier.padding(top = 12.dp),
        ) { Text(if (busy) "获取中" else "获取中文辅助") }
        Button(onClick = {
            scope.launch {
                val now = System.currentTimeMillis()
                val card = BackupCodec.newCard(entry.word, now)
                database.dao().putCards(listOf(CardRow(entry.word, "study", now, now, now, BackupCodec.encodeCard(card))))
                result = "已加入复习"
            }
        }, modifier = Modifier.padding(top = 16.dp)) { Text("加入复习") }
    }
    if (phraseTranslation.isNotBlank()) {
        Text("${providerName(phraseProvider)} · 临时翻译", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
        Text(phraseTranslation, modifier = Modifier.padding(top = 6.dp))
    }
}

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
    LaunchedEffect(selected, sort, refresh) {
        rows = if (selected == "历史") {
            val groups = database.dao().historyGroups()
            when (sort) {
                "最早" -> groups.sortedWith(compareBy({ it.firstAt }, { it.word }))
                "次数" -> groups.sortedWith(compareByDescending<com.lexi.android.data.HistoryGroupRow> { it.queryCount }.thenBy { it.word })
                else -> groups.sortedWith(compareByDescending<com.lexi.android.data.HistoryGroupRow> { it.latestAt }.thenBy { it.word })
            }.map { LibraryItem(it.word, "${it.queryCount} 次查询 · 最近 ${formatTime(it.latestAt)}", it.latestAt) }
        } else {
            val cards = database.dao().cards("study").map { row ->
                val card = BackupCodec.decodeCard(row.payloadJson)
                val state = card.fsrs?.get("state")?.toString()?.toIntOrNull() ?: 0
                LibraryItem(row.word, "${when (state) { 0 -> "新词"; 1 -> "学习中"; 2 -> "复习"; else -> "重学" }} · 到期 ${formatTime(row.dueAt)}", row.dueAt)
            }
            when (sort) {
                "最早" -> cards.sortedWith(compareBy({ it.sortAt }, { it.word }))
                "到期" -> cards.sortedWith(compareBy({ it.sortAt }, { it.word }))
                else -> cards.sortedWith(compareByDescending<LibraryItem> { it.sortAt }.thenBy { it.word })
            }
        }
    }
    val visibleRows = rows.filter { it.word.contains(search.trim(), ignoreCase = true) }
    Text("词库", style = MaterialTheme.typography.headlineMedium)
    Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = selected == "历史", onClick = { selected = "历史"; sort = "最近" }, label = { Text("历史") })
        FilterChip(selected = selected == "生词本", onClick = { selected = "生词本"; sort = "最近" }, label = { Text("生词本") })
    }
    OutlinedTextField(search, { search = it }, label = { Text("筛选单词") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        (if (selected == "历史") listOf("最近", "最早", "次数") else listOf("最近", "最早", "到期")).forEach { item ->
            FilterChip(selected = sort == item, onClick = { sort = item }, label = { Text(item) })
        }
    }
    if (undoWord != null && ((selected == "历史" && undoHistory.isNotEmpty()) || (selected == "生词本" && undoCards.isNotEmpty()))) {
        OutlinedButton(onClick = {
            if (undoWord == null) return@OutlinedButton
            scope.launch {
                if (selected == "历史") historyRepository.restore(undoHistory) else reviewRepository.restoreFavorite(undoCards)
                undoWord = null
                undoHistory = emptyList()
                undoCards = emptyList()
                refresh++
                status = "已撤销"
            }
        }) { Text("撤销") }
    }
    if (status.isNotBlank()) Text(status, modifier = Modifier.padding(bottom = 6.dp))
    if (visibleRows.isEmpty()) Text(if (selected == "历史") "暂无查询记录" else "暂无收藏单词")
    LazyColumn { items(visibleRows, key = { it.word }) { row ->
        Column(Modifier.fillMaxWidth().clickable { onLookup(row.word) }.padding(vertical = 8.dp)) {
            Text(row.word, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif)
            Text(row.subtitle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            OutlinedButton(onClick = { confirmWord = row.word }, modifier = Modifier.padding(top = 4.dp)) {
                Text(if (selected == "历史") "删除历史" else "取消收藏")
            }
            HorizontalDivider(Modifier.padding(top = 10.dp))
        }
    } }
    confirmWord?.let { word ->
        AlertDialog(
            onDismissRequest = { confirmWord = null },
            title = { Text(if (selected == "历史") "删除查询历史？" else "取消收藏？") },
            text = { Text(if (selected == "历史") "将删除“$word”的所有查询记录，词条缓存和复习卡不受影响。" else "将删除“$word”的正向和反向复习进度，词条缓存和查询历史会保留。") },
            confirmButton = { TextButton(onClick = {
                confirmWord = null
                scope.launch {
                    if (selected == "历史") {
                        undoHistory = historyRepository.deleteWord(word)
                        undoCards = emptyList()
                    } else {
                        undoCards = reviewRepository.cancelFavorite(word)
                        undoHistory = emptyList()
                    }
                    undoWord = word
                    refresh++
                    status = if (selected == "历史") "已删除查询记录" else "已取消收藏"
                }
            }) { Text(if (selected == "历史") "删除" else "取消收藏") } },
            dismissButton = { TextButton(onClick = { confirmWord = null }) { Text("保留") } },
        )
    }
}

private data class LibraryItem(val word: String, val subtitle: String, val sortAt: Long)

@Composable
private fun ReviewPage(database: LexiDatabase, settings: ReviewSettings) {
    val repository = remember(database) { ReviewRepository(database) }
    var queue by remember { mutableStateOf(emptyList<CardRow>()) }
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
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val pronunciationPlayer = remember(context) { PronunciationPlayer(context) }
    DisposableEffect(pronunciationPlayer) { onDispose { pronunciationPlayer.close() } }

    suspend fun reload(preferredWord: String? = null) {
        val plan = ReviewQueuePlanner.plan(database.dao().cards("study"), System.currentTimeMillis(), settings.newPerDay,
            database.dao().cards("recall"), settings.reverseCards)
        queue = plan.cards
        current = plan.cards.firstOrNull { it.word == preferredWord } ?: plan.cards.firstOrNull()
        word = current?.let { row -> database.dao().word(row.word)?.let { BackupCodec.decodeWord(it.payloadJson) } }
    }

    LaunchedEffect(database, settings) {
        reload(current?.word)
        if (current?.kind == "study" && word != null) focusRequester.requestFocus()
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
    Text("复习", style = MaterialTheme.typography.headlineMedium)
    Text("${queue.size} 张在本轮 · ${settings.newPerDay} 张新词上限", modifier = Modifier.padding(top = 6.dp))
    if (row == null || entry == null) {
        Spacer(Modifier.height(28.dp))
        Text("当前没有可复习卡片")
    } else {
        Card(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Column(Modifier.padding(24.dp)) {
        Spacer(Modifier.height(8.dp))
        Text(if (row.kind == "recall") "看中文/释义想英文" else "看英文回忆释义", style = MaterialTheme.typography.labelLarge)
        val reversePrompt = entry.translation?.takeIf { translationMatches(entry) }
            ?: entry.meanings.firstOrNull()?.definitions?.firstOrNull()?.definition.orEmpty()
        if (row.kind == "recall") Text(maskTarget(reversePrompt, entry.word), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 16.dp))
        else Text(entry.word, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif,
            modifier = Modifier.padding(top = 16.dp).focusRequester(focusRequester).focusable().onPreviewKeyEvent { event ->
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
            })
        if (revealed) {
            if (row.kind == "recall") Text(entry.word, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif)
            Text(entry.phonetic, modifier = Modifier.padding(top = 8.dp))
            entry.meanings.forEach { meaning ->
                Text(meaning.partOfSpeech, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
                meaning.definitions.take(4).forEach { Text(it.definition, modifier = Modifier.padding(top = 6.dp)) }
            }
            androidx.compose.material3.IconButton(onClick = { pronunciationPlayer.play(entry.word, entry.audio) }) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "播放发音")
            }
        }
        Spacer(Modifier.height(20.dp))
        if (!revealed) {
            Button(onClick = { revealed = true }) { Text("显示答案") }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReviewRating.entries.forEach { rating ->
                    Button(
                        onClick = { submit(rating) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(rating.label) }
                }
            }
        }
        undo?.let {
            Button(onClick = ::undoLast, modifier = Modifier.padding(top = 12.dp)) { Text("撤销上次评分") }
        }
            }
        }
    }
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
}


@Composable
private fun SettingsPage(
    settings: ReviewSettings,
    onNewPerDayChange: (Int) -> Unit,
    onRetentionChange: (Double) -> Unit,
    onReverseChange: (Boolean) -> Unit,
    hasImportedSettings: Boolean,
    includeImportedSettings: Boolean,
    onIncludeImportedSettingsChange: (Boolean) -> Unit,
    credentials: SyncCredentials?,
    syncBusy: Boolean,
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
    Text("设置", style = MaterialTheme.typography.headlineMedium)
    Text("复习", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp))
    Text("每日新词上限 ${settings.newPerDay}", modifier = Modifier.padding(top = 8.dp))
    var newPerDay by remember(settings.newPerDay) { mutableStateOf(settings.newPerDay.toFloat()) }
    Slider(value = newPerDay, onValueChange = { newPerDay = it }, onValueChangeFinished = { onNewPerDayChange(newPerDay.toInt()) },
        valueRange = 0f..200f, steps = 19)
    Text("目标记得率", modifier = Modifier.padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
        listOf(0.85, 0.88, 0.9, 0.92, 0.95).forEach { value ->
            FilterChip(selected = settings.retention == value, onClick = { onRetentionChange(value) }, label = { Text("${(value * 100).toInt()}%") })
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column {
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
        Button(onClick = onImport) { Text("导入 JSON") }
        Button(onClick = onExport) { Text("导出备份") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        Button(onClick = { onSaveCredentials(account, folder, password); password = "" }, enabled = !syncBusy) { Text("保存凭据") }
        Button(onClick = onSync, enabled = credentials != null && !syncBusy) { Text(if (syncBusy) "同步中" else "立即同步") }
        if (credentials != null) OutlinedButton(onClick = { confirmDisconnect = true }, enabled = !syncBusy) { Text("断开") }
    }
    credentials?.let {
        Text("已配置 · 最近同步 ${it.lastSyncAt?.let(::formatTime) ?: "尚未同步"}", modifier = Modifier.padding(top = 8.dp))
    }
    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        title = { Text("断开坚果云？") },
        text = { Text("只会移除本机保存的坚果云凭据，不会删除本机学习数据或云端快照。") },
        confirmButton = { TextButton(onClick = { confirmDisconnect = false; onDisconnect() }) { Text("断开") } },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("取消") } },
    )
    preview?.let {
        Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("导入预览", style = MaterialTheme.typography.titleSmall)
                Text(it, modifier = Modifier.padding(top = 8.dp))
                if (hasImportedSettings) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(includeImportedSettings, onIncludeImportedSettingsChange)
                    Text("导入复习设置")
                }
                Button(onClick = onConfirmImport, modifier = Modifier.padding(top = 12.dp)) { Text("合并到本机") }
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
        Button(onClick = onOpenAccessibility) { Text(if (accessibilityEnabled) "管理无障碍服务" else "打开无障碍设置") }
        OutlinedButton(onClick = onRequestNotifications, enabled = !notificationsEnabled) {
            Text(if (notificationsEnabled) "通知已允许" else "允许选区通知")
        }
    }
    OutlinedTextField(excludedApps, { excludedApps = it }, label = { Text("排除的应用包名") },
        supportingText = { Text("每行一个，例如 com.example.reader") }, minLines = 2,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    Button(onClick = {
        val packages = excludedApps.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        onExcludedPackagesChange(packages)
    }, modifier = Modifier.padding(top = 4.dp)) { Text("保存排除列表") }
    Text("主动查词的单词或短语会发送给词典/翻译服务。学习数据默认保存在本机，坚果云只在手动同步时接收学习数据。",
        modifier = Modifier.padding(top = 16.dp))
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
