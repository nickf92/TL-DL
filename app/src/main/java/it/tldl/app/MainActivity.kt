package it.tldl.app

import androidx.compose.ui.res.stringResource
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import it.tldl.app.core.database.TranscriptionEntity
import it.tldl.app.core.stt.ModelInfo
import it.tldl.app.core.stt.canCleanText
import it.tldl.app.core.stt.TRANSCRIPTION_LANGUAGES
import it.tldl.app.ui.LicensesDialog
import it.tldl.app.ui.aboutItems
import it.tldl.app.ui.copyText
import it.tldl.app.ui.EmptyHistory
import it.tldl.app.ui.HistoryItemCard
import it.tldl.app.ui.HistoryOffRow
import it.tldl.app.ui.HistoryProblemCard
import it.tldl.app.ui.HomeNotice
import it.tldl.app.core.service.TranscriptionState
import it.tldl.app.ui.ModelReadyBar
import it.tldl.app.ui.ModelRow
import it.tldl.app.ui.SettingsSection
import it.tldl.app.ui.SingleChoiceDialog
import it.tldl.app.ui.SwitchSetting
import it.tldl.app.ui.ValueSetting
import it.tldl.app.ui.formatMemory
import it.tldl.app.ui.SheetPlayback
import it.tldl.app.ui.TranscriptionSheetContent
import it.tldl.app.ui.historyDate
import it.tldl.app.ui.historyDetailSubtitle
import it.tldl.app.ui.sheetUiState
import it.tldl.app.ui.WelcomeCard
import it.tldl.app.ui.Wordmark
import it.tldl.app.ui.homeNotice
import it.tldl.app.ui.visibleHistory
import it.tldl.app.ui.SettingsViewModel
import it.tldl.app.ui.theme.Appearance
import it.tldl.app.ui.theme.ThemeMode
import it.tldl.app.ui.theme.isAppInDarkTheme

class MainActivity : ComponentActivity() {

    companion object {
        /** Opens the settings, where the models are, for a voice message waiting for one: going back returns to it. */
        const val EXTRA_OPEN_SETTINGS = "open_settings"

        /** Behind the navigation buttons where Android draws none itself: the defaults of enableEdgeToEdge. */
        private val LIGHT_BAR_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        private val DARK_BAR_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }

    /** Every short confirmation of the app, on whichever screen is open. */
    private val snackbarHostState = SnackbarHostState()

    /** The previous run crashed: show the report, ready to copy and send. */
    private fun showCrashReport(report: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.crash_title)
            .setMessage(report)
            .setPositiveButton(R.string.action_copy) { _, _ ->
                if (copyText(this, getString(R.string.crash_title), report)) {
                    lifecycleScope.launch { snackbarHostState.showSnackbar(getString(R.string.crash_copied)) }
                }
            }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Clock and battery dark on the light theme and light on the dark one, on every version.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Shared audio left in the cache by a sheet closed mid-transcription or a killed process.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            it.tldl.app.core.audio.SharedAudioImporter.deleteOrphans(cacheDir)
        }

        CrashLog.take(this)?.let { showCrashReport(it) }

        setContent {
            // The theme chosen in the settings can differ from the phone's: the bars follow the app.
            val isDark = isAppInDarkTheme()
            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_BAR_SCRIM, DARK_BAR_SCRIM) { isDark }
                )
                onDispose {}
            }
            it.tldl.app.ui.theme.AppTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        snackbarHostState = snackbarHostState,
                        openSettings = intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false),
                        onReturnToSheet = { finish() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    snackbarHostState: SnackbarHostState,
    viewModel: SettingsViewModel = viewModel(),
    openSettings: Boolean = false,
    onReturnToSheet: () -> Unit = {}
) {
    var isSettingsOpen by rememberSaveable { mutableStateOf(openSettings) }
    // Kept here, above both screens: a visit to the settings must not lose the place in the history.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val historyListState = rememberLazyListState()
    val historyItems by viewModel.historyItems.collectAsState()
    var isMenuOpen by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    val closeSettings = {
        // Opened by a voice message that needs a model: back to it, not to the home.
        if (openSettings) onReturnToSheet() else isSettingsOpen = false
    }
    BackHandler(enabled = isSettingsOpen) { closeSettings() }

    if (isSettingsOpen) {
        SettingsScreen(
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            onBackClick = { closeSettings() },
            isFromSheet = openSettings
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        // The name drawn as in the app icon.
                        Wordmark()
                    },
                    actions = {
                        IconButton(onClick = { isSettingsOpen = true }) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.home_settings)
                            )
                        }
                        if (historyItems.isNotEmpty()) {
                            Box {
                                IconButton(onClick = { isMenuOpen = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
                                }
                                DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.home_delete_all)) },
                                        onClick = {
                                            isMenuOpen = false
                                            showClearHistoryDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
            ) {
                HistoryScreen(
                    viewModel = viewModel,
                    snackbarHostState = snackbarHostState,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    listState = historyListState,
                    showClearHistoryDialog = showClearHistoryDialog,
                    onClearHistoryDialogClosed = { showClearHistoryDialog = false },
                    onNavigateToSettings = { isSettingsOpen = true }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    onBackClick: () -> Unit,
    /** Opened by a voice message that needs a model: going back returns to it. */
    isFromSheet: Boolean = false
) {
    val transcriptionModels by viewModel.transcriptionModels.collectAsState()
    val cleaningModels by viewModel.cleaningModels.collectAsState()
    val selectedCleanerId by viewModel.selectedTextCleanerId.collectAsState()
    val freeStorageMb by viewModel.freeStorageMb.collectAsState()
    val isCleanerEnabled by viewModel.isTextCleanerEnabled.collectAsState()
    val isHistoryOptIn by viewModel.isHistoryOptInEnabled.collectAsState()
    val showsNotificationText by viewModel.showsNotificationText.collectAsState()
    val transcriptionLanguage by viewModel.transcriptionLanguage.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // Read here, where they follow configuration changes, for the callbacks below.
    val savedDeletedText = stringResource(R.string.history_saved_deleted)
    val modelDeletedText = stringResource(R.string.model_deleted)
    val notificationsDeniedText = stringResource(R.string.notifications_denied)
    var showDisableHistoryDialog by remember { mutableStateOf(false) }

    // Turning the history off with transcriptions saved: the user decides what happens to them.
    if (showDisableHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showDisableHistoryDialog = false },
            title = { Text(stringResource(R.string.history_disable_dialog_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(stringResource(R.string.history_disable_dialog_body))
            },
            // Three long labels, one under the other: the choice that loses nothing stands out.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    Button(onClick = {
                        viewModel.disableHistory(deleteSaved = false)
                        showDisableHistoryDialog = false
                    }) { Text(stringResource(R.string.history_disable_dialog_keep)) }
                    TextButton(
                        onClick = {
                            viewModel.disableHistory(deleteSaved = true)
                            showDisableHistoryDialog = false
                            coroutineScope.launch { snackbarHostState.showSnackbar(savedDeletedText) }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text(stringResource(R.string.history_disable_dialog_delete)) }
                    TextButton(onClick = { showDisableHistoryDialog = false }) { Text(stringResource(R.string.action_cancel)) }
                }
            }
        )
    }

    var modelToDownload by remember { mutableStateOf<ModelInfo?>(null) }
    val notificationsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (!isGranted) coroutineScope.launch {
            snackbarHostState.showSnackbar(notificationsDeniedText, duration = SnackbarDuration.Long)
        }
    }
    fun startDownload(info: ModelInfo, allowMobileData: Boolean) {
        viewModel.downloadModel(info, allowMobileData)
        // It takes minutes: a notification says when the model is ready.
        if (NotificationPermission.shouldAsk(context)) {
            NotificationPermission.markAsked(context)
            notificationsLauncher.launch(NotificationPermission.NAME)
        }
    }
    val onDownload = { info: ModelInfo ->
        // Hundreds of MB: without Wi-Fi the user decides.
        if (viewModel.isOnMeteredNetwork()) modelToDownload = info else startDownload(info, allowMobileData = false)
    }
    val onCancelDownload = remember(viewModel) { { id: String -> viewModel.cancelDownload(id) } }
    val onSelectSTT = remember(viewModel) { { id: String -> viewModel.selectModel(id) } }
    val onSelectCleaner = remember(viewModel) { { id: String -> viewModel.selectTextCleaner(id) } }
    val onDelete = remember(viewModel) { { id: String -> viewModel.deleteModel(id) } }

    modelToDownload?.let { model ->
        AlertDialog(
            onDismissRequest = { modelToDownload = null },
            title = { Text(stringResource(R.string.model_metered_dialog_title)) },
            text = { Text(stringResource(R.string.model_metered_dialog_body, model.name, formatMemory(model.sizeMb))) },
            confirmButton = {
                Button(onClick = {
                    modelToDownload = null
                    startDownload(model, allowMobileData = true)
                }) { Text(stringResource(R.string.action_download)) }
            },
            dismissButton = {
                TextButton(onClick = { modelToDownload = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    var modelToDelete by remember { mutableStateOf<ModelInfo?>(null) }

    modelToDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            icon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(stringResource(R.string.model_delete_dialog_title, model.name))
            },
            text = {
                Text(stringResource(R.string.model_delete_dialog_body))
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(model.id)
                        modelToDelete = null
                        coroutineScope.launch { snackbarHostState.showSnackbar(modelDeletedText) }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    var isLanguageDialogOpen by remember { mutableStateOf(false) }
    if (isLanguageDialogOpen) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_language),
            options = TRANSCRIPTION_LANGUAGES.map { (code, name) -> code to stringResource(name) },
            selected = transcriptionLanguage,
            onSelect = {
                viewModel.setTranscriptionLanguage(it)
                isLanguageDialogOpen = false
            },
            onDismiss = { isLanguageDialogOpen = false }
        )
    }

    val appearance = remember { Appearance.get(context) }
    val themeMode by appearance.themeMode.collectAsState()
    val usesPhoneColors by appearance.usesPhoneColors.collectAsState()
    val themeOptions = listOf(
        ThemeMode.SYSTEM.name to stringResource(R.string.settings_theme_system),
        ThemeMode.LIGHT.name to stringResource(R.string.settings_theme_light),
        ThemeMode.DARK.name to stringResource(R.string.settings_theme_dark)
    )
    val colorOptions = listOf(
        true.toString() to stringResource(R.string.settings_colors_phone),
        false.toString() to stringResource(R.string.settings_colors_app)
    )
    var isThemeDialogOpen by remember { mutableStateOf(false) }
    if (isThemeDialogOpen) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = themeOptions,
            selected = themeMode.name,
            onSelect = {
                isThemeDialogOpen = false
                appearance.setThemeMode(ThemeMode.valueOf(it))
            },
            onDismiss = { isThemeDialogOpen = false }
        )
    }
    var isColorsDialogOpen by remember { mutableStateOf(false) }
    if (isColorsDialogOpen) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_colors),
            options = colorOptions,
            selected = usesPhoneColors.toString(),
            onSelect = {
                isColorsDialogOpen = false
                appearance.setUsesPhoneColors(it.toBoolean())
            },
            onDismiss = { isColorsDialogOpen = false }
        )
    }

    var isLicensesDialogOpen by remember { mutableStateOf(false) }
    if (isLicensesDialogOpen) LicensesDialog(onDismiss = { isLicensesDialogOpen = false })

    // The order of the sections depends on it: nothing to show until it is known, a moment later.
    val hasModel = viewModel.hasActiveSTTModel.collectAsState().value ?: return
    // Decided on arrival: the sections do not move while a model downloads.
    val isFirstModel = rememberSaveable { !hasModel }

    fun LazyListScope.appearanceItems() {
        item(key = "section_appearance") { SettingsSection(stringResource(R.string.settings_section_appearance)) }
        item(key = "theme") {
            ValueSetting(
                title = stringResource(R.string.settings_theme),
                value = themeOptions.first { it.first == themeMode.name }.second,
                onClick = { isThemeDialogOpen = true }
            )
        }
        if (Appearance.hasPhoneColors) item(key = "colors") {
            ValueSetting(
                title = stringResource(R.string.settings_colors),
                value = colorOptions.first { it.first == usesPhoneColors.toString() }.second,
                onClick = { isColorsDialogOpen = true }
            )
        }
    }

    fun LazyListScope.modelItems() {
        item(key = "section_models") { SettingsSection(stringResource(R.string.settings_section_models)) }
        item(key = "free_storage") {
            Text(
                text = stringResource(R.string.settings_free_storage, formatMemory(freeStorageMb)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        items(
            items = transcriptionModels,
            key = { it.info.id },
            contentType = { "model_item" }
        ) { modelState ->
            ModelRow(
                state = modelState,
                onDownloadClick = onDownload,
                onSelectClick = onSelectSTT,
                onCancelDownload = onCancelDownload,
                onDeleteClick = { id ->
                    val info = transcriptionModels.find { it.info.id == id }?.info
                    if (info != null) {
                        modelToDelete = info
                    } else {
                        onDelete(id)
                    }
                }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (isFirstModel && hasModel) ModelReadyBar(
                action = stringResource(if (isFromSheet) R.string.model_ready_back_to_voice else R.string.model_ready_done),
                onClick = onBackClick
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Without a model nothing works: choosing one comes first, next to the other transcription settings.
            if (isFirstModel) modelItems() else appearanceItems()

            item(key = "section_transcription") { SettingsSection(stringResource(R.string.settings_section_transcription)) }
            item(key = "transcription_language") {
                ValueSetting(
                    title = stringResource(R.string.settings_language),
                    value = TRANSCRIPTION_LANGUAGES.firstOrNull { it.first == transcriptionLanguage }?.let { stringResource(it.second) }
                        ?: transcriptionLanguage,
                    onClick = { isLanguageDialogOpen = true }
                )
            }
            item(key = "cleaner_switch") {
                // With another language it would do nothing. The choice is kept for when Italian is back.
                val canClean = canCleanText(transcriptionLanguage)
                SwitchSetting(
                    title = stringResource(R.string.settings_cleaner),
                    description = stringResource(
                        if (canClean) R.string.settings_cleaner_description else R.string.settings_cleaner_italian_only
                    ),
                    checked = isCleanerEnabled && canClean,
                    enabled = canClean,
                    onCheckedChange = { viewModel.toggleTextCleaner(it) }
                )
            }

            if (isFirstModel) appearanceItems() else modelItems()

            // Only worth a section when there is more than the built-in rules to choose from.
            if (cleaningModels.isNotEmpty()) {
                item(key = "section_cleaner") { SettingsSection(stringResource(R.string.settings_section_cleaner)) }
                item(key = "rules_cleaner") {
                    val isRulesSelected = selectedCleanerId == "rules"
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_rules_cleaner)) },
                        supportingContent = {
                            Text(stringResource(if (isRulesSelected) R.string.model_in_use else R.string.settings_rules_cleaner_description))
                        },
                        trailingContent = {
                            if (!isRulesSelected) TextButton(onClick = { onSelectCleaner("rules") }) { Text(stringResource(R.string.action_use)) }
                        }
                    )
                }
                items(
                    items = cleaningModels,
                    key = { it.info.id },
                    contentType = { "model_item" }
                ) { modelState ->
                    ModelRow(
                        state = modelState,
                        onDownloadClick = onDownload,
                        onSelectClick = onSelectCleaner,
                        onCancelDownload = onCancelDownload,
                        onDeleteClick = onDelete
                    )
                }
            }

            item(key = "section_privacy") { SettingsSection(stringResource(R.string.settings_section_privacy)) }
            item(key = "history_opt_in_switch") {
                SwitchSetting(
                    title = stringResource(R.string.settings_history),
                    description = stringResource(R.string.settings_history_description),
                    checked = isHistoryOptIn,
                    onCheckedChange = { enabled ->
                        if (!enabled && viewModel.hasSavedHistory()) showDisableHistoryDialog = true
                        else viewModel.toggleHistoryOptIn(enabled)
                    }
                )
            }

            item(key = "notification_text_switch") {
                SwitchSetting(
                    title = stringResource(R.string.settings_notification_text),
                    description = stringResource(R.string.settings_notification_text_description),
                    checked = showsNotificationText,
                    onCheckedChange = { viewModel.setShowsNotificationText(it) }
                )
            }

            aboutItems(onLicensesClick = { isLicensesDialogOpen = true })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    listState: LazyListState,
    /** Asked from the top bar's menu: confirm before deleting every transcription. */
    showClearHistoryDialog: Boolean,
    onClearHistoryDialogClosed: () -> Unit,
    onNavigateToSettings: () -> Unit = {}
) {
    val historyItems by viewModel.historyItems.collectAsState()
    val isHistoryOptIn by viewModel.isHistoryOptInEnabled.collectAsState()
    val hasActiveSTTModel by viewModel.hasActiveSTTModel.collectAsState()
    val historyAvailability by viewModel.historyAvailability.collectAsState()
    var showResetHistoryDialog by remember { mutableStateOf(false) }
    var selectedDetailId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Deleted from the list but still undoable from the snackbar.
    var pendingDeletes by remember { mutableStateOf(emptySet<Long>()) }
    val coroutineScope = rememberCoroutineScope()
    val nowMs = remember(historyItems) { System.currentTimeMillis() }

    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    // Read here, where they follow configuration changes, for the callbacks below.
    val deletedText = stringResource(R.string.history_deleted)
    val undoText = stringResource(R.string.action_cancel)
    val copiedText = stringResource(R.string.text_copied)
    val clearedText = stringResource(R.string.history_cleared)
    val clipLabel = stringResource(R.string.clip_label_transcription)
    val shareTitle = stringResource(R.string.share_transcription)

    val filteredItems = remember(historyItems, searchQuery, pendingDeletes) {
        visibleHistory(historyItems, searchQuery, pendingDeletes)
    }
    val notice = homeNotice(hasActiveSTTModel != false, isHistoryOptIn, historyAvailability)

    /** Hides [item] at once and deletes it when the snackbar goes without an undo. */
    fun deleteWithUndo(item: TranscriptionEntity) {
        pendingDeletes = pendingDeletes + item.id
        coroutineScope.launch {
            var undone = false
            try {
                undone = snackbarHostState.showSnackbar(
                    message = deletedText,
                    actionLabel = undoText,
                    duration = SnackbarDuration.Short
                ) == SnackbarResult.ActionPerformed
            } finally {
                // Also when the screen goes away first: no undo was asked for.
                if (undone) pendingDeletes = pendingDeletes - item.id
                else viewModel.deleteHistoryItem(item.id)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadHistory()
        viewModel.refreshModels()
    }

    if (showResetHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showResetHistoryDialog = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.history_reset_dialog_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(stringResource(R.string.history_reset_dialog_body))
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetUnreadableHistory()
                        showResetHistoryDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.history_reset_dialog_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetHistoryDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = onClearHistoryDialogClosed,
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(stringResource(R.string.history_clear_dialog_title), fontWeight = FontWeight.Bold)
            },
            text = {
                Text(stringResource(R.string.history_clear_dialog_body))
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearHistory()
                        onClearHistoryDialogClosed()
                        coroutineScope.launch { snackbarHostState.showSnackbar(clearedText) }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.home_delete_all))
                }
            },
            dismissButton = {
                TextButton(onClick = onClearHistoryDialogClosed) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // An opened transcription: the same sheet as a shared voice message, without the audio.
    historyItems.firstOrNull { it.id == selectedDetailId }?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { selectedDetailId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            TranscriptionSheetContent(
                title = historyDate(LocalResources.current, item.timestampMs, nowMs),
                subtitle = historyDetailSubtitle(LocalResources.current, item.durationSeconds, item.transcribedText),
                uiState = sheetUiState(TranscriptionState.Success(item.transcribedText)),
                playback = SheetPlayback(),
                // The sheet confirms the copy where Android does not.
                onCopyClick = { text -> copyText(context, clipLabel, text) },
                onShareClick = { text ->
                    val sendIntent = android.content.Intent().apply {
                        action = android.content.Intent.ACTION_SEND
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                        type = "text/plain"
                    }
                    context.startActivity(android.content.Intent.createChooser(sendIntent, shareTitle))
                },
                onClose = { selectedDetailId = null },
                onCancelClick = {},
                onChooseModel = {},
                onPlayAudioClick = {},
                onSeekAudio = {},
                onDelete = {
                    selectedDetailId = null
                    deleteWithUndo(item)
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // One notice at a time, the most important: never a pile of banners.
        when (notice) {
            HomeNotice.NO_MODEL -> WelcomeCard(onChooseModel = onNavigateToSettings, modifier = Modifier.padding(bottom = 16.dp))
            HomeNotice.HISTORY_UNREADABLE, HomeNotice.HISTORY_UNAVAILABLE -> HistoryProblemCard(
                keyLost = notice == HomeNotice.HISTORY_UNREADABLE,
                onReset = { showResetHistoryDialog = true },
                onRetry = { viewModel.loadHistory() },
                modifier = Modifier.padding(bottom = 16.dp)
            )
            HomeNotice.HISTORY_OFF -> HistoryOffRow(
                onEnable = {
                    // Those just deleted go now: turning the history on saves the ones still in memory.
                    pendingDeletes.forEach { viewModel.deleteHistoryItem(it) }
                    snackbarHostState.currentSnackbarData?.dismiss()
                    viewModel.toggleHistoryOptIn(true)
                },
                modifier = Modifier.padding(bottom = 8.dp)
            )
            HomeNotice.NONE -> {}
        }

        // Searching needs something to search in.
        if (historyItems.isNotEmpty()) OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_icon)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.search_clear))
                    }
                }
            } else null,
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() })
        )

        Spacer(Modifier.height(12.dp))

        if (filteredItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (searchQuery.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.search_no_results, searchQuery),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (notice == HomeNotice.NONE || notice == HomeNotice.HISTORY_OFF) {
                    // The other notices already say why the list is empty, or how to start.
                    EmptyHistory()
                }
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(
                    items = filteredItems,
                    key = { it.id }
                ) { item ->
                    HistoryItemCard(
                        item = item,
                        nowMs = nowMs,
                        onItemClick = { selectedDetailId = it.id },
                        onCopyClick = { text ->
                            if (copyText(context, clipLabel, text)) {
                                coroutineScope.launch { snackbarHostState.showSnackbar(copiedText) }
                            }
                        },
                        onDeleteClick = { deleteWithUndo(it) }
                    )
                }
            }
        }
    }
}
