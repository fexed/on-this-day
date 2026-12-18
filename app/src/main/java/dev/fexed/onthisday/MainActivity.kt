package dev.fexed.onthisday

import android.Manifest
import android.app.TimePickerDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.text.format.DateFormat
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.text.DateFormat as JavaDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

private sealed interface SettingsLoadState {
    data object Loading : SettingsLoadState
    data object Failed : SettingsLoadState
    data class Ready(val settings: AppSettings) : SettingsLoadState
}

class MainActivity : ComponentActivity() {
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshNotificationStatus() }
    private lateinit var settingsStore: NotificationSettingsStore
    private var notificationsEnabled by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = NotificationSettingsStore(applicationContext)
        lifecycleScope.launch {
            try {
                Scheduler.schedule(applicationContext, settingsStore.times.first())
            } catch (e: IOException) {
                Log.e("Onboarding", "Unable to load notification schedule", e)
            }
        }
        val store = HistoryStore(applicationContext)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = if (darkTheme) DarkColors else LightColors
            SideEffect {
                window.statusBarColor = colorScheme.surface.toArgb()
                window.navigationBarColor = colorScheme.surface.toArgb()
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            MaterialTheme(colorScheme = colorScheme) {
                Surface(Modifier.fillMaxSize()) {
                    val items by store.items.collectAsState(initial = null)
                    var tutorialReadAttempt by remember { mutableStateOf(0) }
                    val settingsFlow = remember(tutorialReadAttempt) {
                        settingsStore.settings.map<AppSettings, SettingsLoadState> { SettingsLoadState.Ready(it) }.catch { e ->
                            if (e !is IOException) throw e
                            Log.e("Onboarding", "Unable to load settings", e)
                            emit(SettingsLoadState.Failed)
                        }
                    }
                    val settingsState by settingsFlow.collectAsState(initial = SettingsLoadState.Loading)
                    var replayTutorial by rememberSaveable { mutableStateOf(false) }
                    var savingTutorial by remember { mutableStateOf(false) }
                    var tutorialSaveError by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    val loadedSettings = (settingsState as? SettingsLoadState.Ready)?.settings
                    if (settingsState == SettingsLoadState.Failed) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(stringResource(R.string.tutorial_load_error))
                            TextButton(onClick = { tutorialReadAttempt++ }) { Text(stringResource(R.string.retry)) }
                        }
                    } else if (loadedSettings == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val loadedTimes = loadedSettings.times
                        val lifecycleOwner = LocalLifecycleOwner.current
                        LaunchedEffect(lifecycleOwner) {
                            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                snapshotFlow { settingsState }.collect { current ->
                                    if ((current as? SettingsLoadState.Ready)?.settings?.tutorialPermissionPending == true) {
                                        try {
                                            settingsStore.consumeTutorialPermissionRequest()
                                            requestNotificationPermissionIfNeeded()
                                        } catch (e: IOException) {
                                            Log.e("Onboarding", "Unable to save permission state", e)
                                            Toast.makeText(
                                                this@MainActivity,
                                                R.string.tutorial_save_error,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            }
                        }
                        MainScreen(
                            items = items,
                            notificationTimes = loadedTimes,
                            notificationsEnabled = notificationsEnabled,
                            onOpenNotificationSystemSettings = ::openNotificationSystemSettings,
                            onShowTutorial = { replayTutorial = true },
                            onAddTime = { selectedTime ->
                                if (selectedTime in loadedTimes) {
                                    showDuplicateTimeMessage()
                                } else {
                                    saveTimes(loadedTimes + selectedTime)
                                }
                            },
                            onChangeTime = { oldTime, selectedTime ->
                                if (selectedTime in loadedTimes && selectedTime != oldTime) {
                                    showDuplicateTimeMessage()
                                } else {
                                    saveTimes(
                                        loadedTimes.map { if (it == oldTime) selectedTime else it }
                                    )
                                }
                            },
                            onRemoveTime = { time ->
                                saveTimes(loadedTimes - time)
                            },
                            onDebugNotification = {
                                Scheduler.scheduleDebugNotification(applicationContext)
                                Toast.makeText(
                                    this@MainActivity,
                                    "Test notification scheduled for about one minute from now.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                        if (shouldShowTutorial(loadedSettings.tutorialVersion, replayTutorial)) {
                            Tutorial(
                                saving = savingTutorial,
                                saveError = tutorialSaveError,
                                onFinish = {
                                    if (replayTutorial) {
                                        replayTutorial = false
                                    } else if (!savingTutorial) {
                                        savingTutorial = true
                                        tutorialSaveError = false
                                        scope.launch {
                                            try {
                                                settingsStore.completeTutorial()
                                            } catch (e: IOException) {
                                                Log.e("Onboarding", "Unable to save tutorial state", e)
                                                tutorialSaveError = true
                                            } finally {
                                                savingTutorial = false
                                            }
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

    override fun onResume() {
        super.onResume()
        refreshNotificationStatus()
    }

    private fun refreshNotificationStatus() {
        val manager = NotificationManagerCompat.from(this)
        val channel = manager.getNotificationChannel(Notifier.CHANNEL_ID)
        notificationsEnabled = manager.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && shouldRequestNotificationPermission(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED,
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            )
        ) {
            permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openNotificationSystemSettings() {
        val manager = NotificationManagerCompat.from(this)
        val channel = manager.getNotificationChannel(Notifier.CHANNEL_ID)
        val intent = if (manager.areNotificationsEnabled() &&
            channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_CHANNEL_ID, Notifier.CHANNEL_ID)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        }.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w("Onboarding", "Unable to open notification settings", e)
            Toast.makeText(this, R.string.notification_settings_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDuplicateTimeMessage() {
        Toast.makeText(
            this,
            "A notification is already scheduled for that time.",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun saveTimes(times: List<LocalTime>) {
        val sortedTimes = times.distinct().sorted()
        lifecycleScope.launch {
            settingsStore.setTimes(sortedTimes)
            Scheduler.schedule(applicationContext, sortedTimes, replaceExisting = true)
        }
    }
}

@Composable
fun MainScreen(
    items: List<HistoryItem>?,
    notificationTimes: List<LocalTime>,
    notificationsEnabled: Boolean,
    onOpenNotificationSystemSettings: () -> Unit,
    onShowTutorial: () -> Unit,
    onAddTime: (LocalTime) -> Unit,
    onChangeTime: (LocalTime, LocalTime) -> Unit,
    onRemoveTime: (LocalTime) -> Unit,
    onDebugNotification: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val previewStore = remember(context) { PreviewSelectionStore(context.applicationContext) }
    var events by remember { mutableStateOf<DailyEvents>(DailyEvents.Loading) }
    var showEvents by remember { mutableStateOf(false) }
    var showRandomArticles by remember { mutableStateOf(false) }
    var showHistoryMap by rememberSaveable { mutableStateOf(false) }
    var mapFocus by remember { mutableStateOf<RelatedLocation?>(null) }
    var mapToday by remember { mutableStateOf(false) }
    var mapArticle by remember { mutableStateOf<MapEvent?>(null) }
    var eventsRetry by remember { mutableStateOf(0) }
    var showNotificationSettings by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val atListEnd by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.viewportSize.height > 0 &&
                listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward
        }
    }
    val showActionLabels = items != null && atListEnd
    val lastNotificationTime = notificationTimes.maxOrNull()
    var clock by remember { mutableStateOf(ZonedDateTime.now()) }
    val today = clock.toLocalDate()
    val previewAvailable = isPreviewAvailable(clock.toLocalDateTime(), lastNotificationTime)
    var showPreview by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<TomorrowPreview>(TomorrowPreview.Loading) }
    var previewRetry by remember { mutableStateOf(0) }
    LaunchedEffect(lifecycleOwner, eventsRetry) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val dates = flow {
                while (true) {
                    val now = ZonedDateTime.now()
                    emit(now.toLocalDate())
                    val nextDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                    delay(Duration.between(now, nextDay).toMillis().coerceIn(1, 30_000))
                }
            }
            dailyEvents(dates, { date ->
                WikiApi.fetchEvents(date.monthValue, date.dayOfMonth)
            }).collect { events = it }
        }
    }
    LaunchedEffect(lifecycleOwner, lastNotificationTime) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    clock = ZonedDateTime.now()
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            try {
                while (true) {
                    clock = ZonedDateTime.now()
                    delay(previewClockDelay(clock, lastNotificationTime))
                }
            } finally {
                context.unregisterReceiver(receiver)
            }
        }
    }
    LaunchedEffect(previewAvailable, today) {
        if (!previewAvailable) {
            showPreview = false
            preview = TomorrowPreview.Loading
        }
    }
    LaunchedEffect(showPreview, today, previewRetry, lifecycleOwner, lastNotificationTime, previewAvailable) {
        if (showPreview && previewAvailable) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                preview = TomorrowPreview.Loading
                preview = loadTomorrowPreview(
                    today = today,
                    lastNotificationTime = lastNotificationTime,
                    fetchEvents = { date -> WikiApi.fetchEvents(date.monthValue, date.dayOfMonth) },
                    selectEvent = { date, entries ->
                        previewStore.select(date, entries, lastNotificationTime)
                    }
                )
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            state = listState,
            contentPadding = PaddingValues(bottom = 144.dp)
        ) {
            item {
                val countLabel = when (val state = events) {
                    DailyEvents.Loading -> stringResource(R.string.event_count_loading)
                    DailyEvents.Unavailable -> stringResource(R.string.event_count_unavailable)
                    is DailyEvents.Available ->
                        pluralStringResource(
                            R.plurals.event_count,
                            state.events.size,
                            state.events.size
                        )
                }
                Column {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        val title = stringResource(R.string.app_name)
                        val titleStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold)
                        val titleWidth = rememberTextMeasurer().measure(title, style = titleStyle).size.width
                        val actionWidth = with(LocalDensity.current) { 48.dp.roundToPx() }
                        val useOverflow = titleWidth + 3 * actionWidth > constraints.maxWidth
                        var menuExpanded by remember { mutableStateOf(false) }
                        LaunchedEffect(useOverflow) {
                            if (!useOverflow) menuExpanded = false
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, modifier = Modifier.weight(1f), style = titleStyle)
                            if (useOverflow) {
                                Box {
                                    IconButton(onClick = { menuExpanded = true }) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_more_vert),
                                            contentDescription = stringResource(R.string.more_actions)
                                        )
                                    }
                                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.history_map_open)) },
                                            leadingIcon = {
                                                Icon(painterResource(R.drawable.ic_map), contentDescription = null)
                                            },
                                            onClick = { menuExpanded = false; showHistoryMap = true }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.notification_schedule_settings)) },
                                            leadingIcon = {
                                                Icon(painterResource(R.drawable.ic_settings), contentDescription = null)
                                            },
                                            onClick = { menuExpanded = false; showNotificationSettings = true }
                                        )
                                    }
                                }
                            } else {
                                IconButton(onClick = { showHistoryMap = true }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_map),
                                        contentDescription = stringResource(R.string.history_map_open)
                                    )
                                }
                                IconButton(onClick = { showNotificationSettings = true }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_settings),
                                        contentDescription = stringResource(R.string.notification_schedule_settings)
                                    )
                                }
                            }
                            IconButton(onClick = onShowTutorial) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_help),
                                    contentDescription = stringResource(R.string.tutorial_help)
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(role = Role.Button) {
                                    uriHandler.openUri(EventPicker.datePageUrl(LocalDate.now()))
                                }
                                .defaultMinSize(minHeight = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.today_on_wikipedia),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_open_in_new),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            if (events == DailyEvents.Loading) {
                                ShimmeringCountLabel(countLabel)
                            } else {
                                Text(
                                    countLabel,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
            if (!notificationsEnabled) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                    ) {
                        Text(
                            stringResource(R.string.notifications_disabled),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = onOpenNotificationSystemSettings) {
                            Text(stringResource(R.string.notification_system_settings))
                        }
                    }
                }
            }
            item {
                TomorrowPreviewSection(
                    date = today.plusDays(1),
                    expanded = showPreview && previewAvailable,
                    preview = preview,
                    available = previewAvailable,
                    lastNotificationTime = lastNotificationTime,
                    currentTime = clock,
                    onToggle = {
                        clock = ZonedDateTime.now()
                        if (isPreviewAvailable(clock.toLocalDateTime(), lastNotificationTime)) {
                            if (!showPreview) preview = TomorrowPreview.Loading
                            showPreview = !showPreview
                        }
                    },
                    onRetry = { previewRetry++ },
                    onOpenEvent = { date, event ->
                        clock = ZonedDateTime.now()
                        if (date == clock.toLocalDate().plusDays(1) &&
                            isPreviewAvailable(clock.toLocalDateTime(), lastNotificationTime)
                        ) {
                            uriHandler.openUri(EventPicker.urlFor(date, event))
                        }
                    }
                )
            }
            if (items == null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (items.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.history_empty_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            stringResource(
                                when (emptyHistoryMessage(notificationTimes.size)) {
                                    EmptyHistoryMessage.SET_UP -> R.string.history_empty_setup
                                    EmptyHistoryMessage.WAITING -> R.string.history_empty_waiting
                                }
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (notificationTimes.isEmpty()) {
                            TextButton(onClick = {
                                showNotificationSettings = true
                            }) {
                                Text(stringResource(R.string.history_setup_action))
                            }
                        }
                    }
                }
            } else {
                items(items, key = { it.sentAt }) { item ->
                    EventRow(
                        item.year, item.text, item.sentAt,
                        date = historyEventDate(item, clock.zone),
                        today = today,
                        imageCandidates = item.articleUrls.ifEmpty { listOf(item.url) },
                        savedImage = item.image,
                        historyItem = item,
                        dailyEvents = events,
                        onShowLocation = { mapFocus = it; showHistoryMap = true }
                    ) { uriHandler.openUri(item.url) }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
            item(key = "home_byline") {
                Text(
                    stringResource(R.string.made_by_fexed),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SmallFloatingActionButton(
                onClick = { showRandomArticles = true },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                ActionButtonContent(R.drawable.ic_shuffle, R.string.random_articles, showActionLabels)
            }
            FloatingActionButton(
                onClick = { showEvents = true },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                ActionButtonContent(R.drawable.ic_event_list, R.string.all_events, showActionLabels)
            }
        }
    }
    if (showNotificationSettings) {
        NotificationSettingsDialog(
            times = notificationTimes,
            onDismiss = { showNotificationSettings = false },
            onAddTime = onAddTime,
            onChangeTime = onChangeTime,
            onRemoveTime = onRemoveTime,
            onDebugNotification = onDebugNotification
        )
    }
    if (showHistoryMap) {
        HistoryMapDialog(
            dailyEvents = events,
            history = items,
            focus = mapFocus,
            startOnToday = mapToday,
            article = mapArticle,
            onRetryEvents = { eventsRetry++ },
            onDismiss = { showHistoryMap = false; mapFocus = null; mapToday = false; mapArticle = null }
        )
    }
    if (showEvents) {
        EventsDialog(
            events = events,
            today = today,
            onDismiss = { showEvents = false },
            onShowLocation = { mapFocus = it; mapToday = true; showHistoryMap = true },
            onOpenEvent = { date, event ->
                showEvents = false
                uriHandler.openUri(EventPicker.urlFor(date, event))
            }
        )
    }
    if (showRandomArticles) {
        RandomArticlesDialog(
            onDismiss = { showRandomArticles = false },
            onShowLocation = { article, place ->
                mapFocus = place
                mapArticle = randomArticleMapEvent(article)
                showHistoryMap = true
            },
            onOpenArticle = { url ->
                showRandomArticles = false
                uriHandler.openUri(url)
            }
        )
    }
}

@Composable
private fun ActionButtonContent(icon: Int, label: Int, expanded: Boolean) {
    Row(
        modifier = Modifier.padding(horizontal = if (expanded) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = if (expanded) null else stringResource(label)
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
            exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
        ) {
            Text(stringResource(label), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun RandomArticlesDialog(
    onDismiss: () -> Unit,
    onShowLocation: (RandomArticle, RelatedLocation) -> Unit,
    onOpenArticle: (String) -> Unit
) {
    var refresh by remember { mutableStateOf(0) }
    var state by remember { mutableStateOf<RandomArticlesState>(RandomArticlesState.Loading) }
    LaunchedEffect(Unit) {
        randomArticleStates(snapshotFlow { refresh }, RandomArticles::fetch).collect {
            if (it is RandomArticlesState.Unavailable) {
                Log.w("RandomArticles", "Random article request failed", it.cause)
            }
            state = it
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.random_wikipedia_articles)) },
        text = {
            when (val current = state) {
                RandomArticlesState.Loading -> Text(stringResource(R.string.random_articles_loading))
                is RandomArticlesState.Unavailable -> Text(stringResource(R.string.random_articles_unavailable))
                is RandomArticlesState.Available -> {
                    if (current.articles.isEmpty()) {
                        Text(stringResource(R.string.random_articles_empty))
                    } else {
                        LazyColumn(Modifier.heightIn(max = 400.dp)) {
                            items(current.articles, key = { it.id }) { article ->
                                ContentRow(
                                    title = article.title,
                                    text = article.summary,
                                    imageCandidates = listOf(article.url),
                                    locationEvent = randomArticleMapEvent(article),
                                    onShowLocation = { onShowLocation(article, it) },
                                    onClick = { onOpenArticle(article.url) }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { refresh++ }) {
                Text(stringResource(if (state is RandomArticlesState.Unavailable) R.string.retry else R.string.refresh))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
private fun EventsDialog(
    events: DailyEvents,
    today: LocalDate,
    onDismiss: () -> Unit,
    onShowLocation: (RelatedLocation) -> Unit,
    onOpenEvent: (LocalDate, WikiEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxHeight(0.9f),
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                if (events is DailyEvents.Available) {
                    pluralStringResource(
                        R.plurals.today_history_event_count,
                        events.events.size,
                        events.events.size
                    )
                } else {
                    stringResource(R.string.today_in_history)
                }
            )
        },
        text = {
            when (events) {
                DailyEvents.Loading -> Text(stringResource(R.string.event_count_loading))
                DailyEvents.Unavailable -> Text(stringResource(R.string.event_count_unavailable))
                is DailyEvents.Available -> {
                    if (events.events.isEmpty()) {
                        Text(stringResource(R.string.no_events))
                    } else {
                        LazyColumn(Modifier.fillMaxHeight()) {
                            itemsIndexed(events.events) { index, event ->
                                EventRow(
                                    event.year, event.text,
                                    date = events.date,
                                    today = today,
                                    imageCandidates = EventPicker.imageCandidates(event),
                                    locationEvent = dailyMapEvent(events, index, event),
                                    onShowLocation = onShowLocation
                                ) {
                                    onOpenEvent(events.date, event)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun EventRow(
    year: Int,
    text: String,
    sentAt: Long? = null,
    date: LocalDate,
    today: LocalDate,
    imageCandidates: List<String> = emptyList(),
    savedImage: EventImage? = null,
    historyItem: HistoryItem? = null,
    dailyEvents: DailyEvents? = null,
    locationEvent: MapEvent? = null,
    onShowLocation: (RelatedLocation) -> Unit = {},
    onClick: () -> Unit
) {
    val locale = LocalConfiguration.current.locales[0]
    val title = when (relativeEventDate(date, today)) {
        RelativeEventDate.TODAY -> stringResource(R.string.today_in, year)
        RelativeEventDate.YESTERDAY -> stringResource(R.string.yesterday_in, year)
        RelativeEventDate.TOMORROW -> stringResource(R.string.tomorrow_in, year)
        RelativeEventDate.OTHER -> {
            val pattern = DateFormat.getBestDateTimePattern(locale, "MMMd")
            val formattedDate = date.format(DateTimeFormatter.ofPattern(pattern, locale))
            stringResource(R.string.date_in, formattedDate, year)
        }
    }
    ContentRow(title, text, sentAt, imageCandidates, savedImage, historyItem, dailyEvents, locationEvent, onShowLocation, onClick)
}

@Composable
private fun ContentRow(
    title: String,
    text: String,
    sentAt: Long? = null,
    imageCandidates: List<String> = emptyList(),
    savedImage: EventImage? = null,
    historyItem: HistoryItem? = null,
    dailyEvents: DailyEvents? = null,
    locationEvent: MapEvent? = null,
    onShowLocation: (RelatedLocation) -> Unit = {},
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var location by remember(historyItem, dailyEvents, locationEvent) { mutableStateOf<RelatedLocation?>(null) }
    LaunchedEffect(historyItem, dailyEvents, locationEvent) {
        val mapEvent = locationEvent ?: if (historyItem != null && dailyEvents != null) {
            historyMapEvent(historyItem.id, historyItem, dailyEvents)
        } else null
        location = mapEvent?.let {
            HistoryMapCoordinates.shared.resolve(listOf(it)).events.firstOrNull()?.location
        }
    }
    var image by remember(imageCandidates, savedImage) { mutableStateOf<EventImage?>(null) }
    var imageBytes by remember(imageCandidates, savedImage) { mutableStateOf<ByteArray?>(null) }
    var loaded by remember(imageCandidates, savedImage) { mutableStateOf(false) }
    var failed by remember(imageCandidates, savedImage) { mutableStateOf(false) }
    var showImage by remember(imageCandidates, savedImage) { mutableStateOf(false) }
    var showCredit by remember(imageCandidates, savedImage) { mutableStateOf(false) }
    LaunchedEffect(imageCandidates, savedImage, historyItem, dailyEvents) {
        try {
            val verifiedSaved = savedImage?.takeIf(ImageMetadata::valid)
            val candidates = if (historyItem != null && dailyEvents != null && verifiedSaved == null) {
                try {
                    HistoryImages.backfill.candidates(historyItem, dailyEvents)
                } catch (e: IOException) {
                    Log.w("EventRow", "History image lookup failed", e)
                    imageCandidates
                } catch (e: SerializationException) {
                    Log.w("EventRow", "Invalid history image feed", e)
                    imageCandidates
                }
            } else imageCandidates
            val resolved = verifiedSaved ?: EventImages.resolve(candidates)
            if (resolved != null) {
                val data = EventImages.load(resolved)
                if (data != null) {
                    image = resolved
                    imageBytes = data
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w("EventRow", "Image processing failed", e)
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onClick),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium)
                }
                val data = imageBytes
                if (data != null && !failed) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(data).size(192).build(),
                        contentDescription = stringResource(R.string.event_image_description),
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = stringResource(R.string.open_image)
                            ) { if (loaded) showImage = true },
                        contentScale = ContentScale.Crop,
                        onSuccess = { loaded = true },
                        onError = {
                            Log.w("EventRow", "Image decode failed", it.result.throwable)
                            failed = true
                        }
                    )
                }
            }
            if (sentAt != null) {
                Text(
                    JavaDateFormat.getDateTimeInstance(JavaDateFormat.MEDIUM, JavaDateFormat.SHORT)
                        .format(Date(sentAt)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        val credit = image
        val creditVisible = loaded && !failed && credit != null
        if (location != null || creditVisible) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                location?.let { place ->
                    val description = stringResource(R.string.show_on_map)
                    Surface(
                        onClick = { onShowLocation(place) },
                        modifier = Modifier.semantics { contentDescription = description },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_pin),
                            contentDescription = null,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (creditVisible) {
                    val description = stringResource(R.string.image_info)
                    Surface(
                        onClick = { showCredit = true },
                        modifier = Modifier.semantics { contentDescription = description },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_info),
                            contentDescription = null,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        if (creditVisible && credit != null) {
            if (showCredit) {
                AlertDialog(
                    onDismissRequest = { showCredit = false },
                    title = { Text(stringResource(R.string.image_info)) },
                    text = {
                        Text(
                            stringResource(R.string.image_creator_cropped, ImageMetadata.title(credit).orEmpty(), credit.creator),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Row {
                            TextButton(onClick = { uriHandler.openUri(credit.fileUrl) }) {
                                Text(stringResource(R.string.image_source))
                            }
                            TextButton(onClick = { uriHandler.openUri(credit.licenseUrl) }) { Text(credit.license) }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCredit = false }) { Text(stringResource(R.string.history_map_close)) }
                    }
                )
            }
            val data = imageBytes
            if (showImage && data != null) {
                ImagePreview(credit, data) { showImage = false }
            }
        }
    }
}

@Composable
private fun TomorrowPreviewSection(
    date: LocalDate,
    expanded: Boolean,
    preview: TomorrowPreview,
    available: Boolean,
    lastNotificationTime: LocalTime?,
    currentTime: ZonedDateTime,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onOpenEvent: (LocalDate, WikiEvent) -> Unit
) {
    val context = LocalContext.current
    val expandedDescription = stringResource(
        if (expanded) R.string.settings_expanded else R.string.settings_collapsed
    )
    val availabilityLabel = if (lastNotificationTime == null) {
        stringResource(R.string.tomorrow_preview_needs_notification)
    } else {
        val unlockDate = currentTime.toLocalDate().atTime(lastNotificationTime)
            .atZone(currentTime.zone)
        val formattedTime = DateFormat.getTimeFormat(context).format(Date.from(unlockDate.toInstant()))
        stringResource(R.string.tomorrow_preview_available_after, formattedTime)
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .then(
                        if (available) {
                            Modifier
                                .semantics { stateDescription = expandedDescription }
                                .clickable(role = Role.Button, onClick = onToggle)
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.tomorrow_preview_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        if (available) {
                            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                        } else {
                            availabilityLabel
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (available) {
                    Text(
                        stringResource(if (expanded) R.string.hide else R.string.reveal),
                        modifier = Modifier.padding(start = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (expanded && available) {
                when (preview) {
                    TomorrowPreview.Loading, TomorrowPreview.Stale, TomorrowPreview.Locked ->
                        Text(
                            stringResource(R.string.tomorrow_preview_loading),
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    TomorrowPreview.Empty, TomorrowPreview.Unavailable,
                    TomorrowPreview.SelectedEventUnavailable -> {
                        val message = when (preview) {
                            TomorrowPreview.Empty -> R.string.tomorrow_preview_empty
                            TomorrowPreview.SelectedEventUnavailable -> R.string.tomorrow_preview_missing
                            else -> R.string.tomorrow_preview_unavailable
                        }
                        Text(
                            stringResource(message),
                            modifier = Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                    is TomorrowPreview.Available -> {
                        if (preview.date == date) {
                            EventRow(
                                year = preview.event.year,
                                text = preview.event.text,
                                date = preview.date,
                                today = currentTime.toLocalDate(),
                                imageCandidates = EventPicker.imageCandidates(preview.event)
                            ) {
                                onOpenEvent(preview.date, preview.event)
                            }
                        } else {
                            Text(stringResource(R.string.tomorrow_preview_loading))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShimmeringCountLabel(label: String, modifier: Modifier = Modifier) {
    var width by remember { mutableStateOf(1f) }
    val transition = rememberInfiniteTransition(label = "count shimmer")
    val position by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "count shimmer position"
    )
    val baseColor = MaterialTheme.colorScheme.onSurfaceVariant
    val highlightColor = MaterialTheme.colorScheme.onSurface
    val brush = Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(width * position, 0f),
        end = Offset(width * (position + 0.5f), 0f)
    )
    Text(
        label,
        modifier = modifier.onSizeChanged { width = it.width.coerceAtLeast(1).toFloat() },
        textAlign = TextAlign.End,
        style = MaterialTheme.typography.bodyMedium.copy(brush = brush)
    )
}

@Composable
private fun NotificationSettingsDialog(
    times: List<LocalTime>,
    onDismiss: () -> Unit,
    onAddTime: (LocalTime) -> Unit,
    onChangeTime: (LocalTime, LocalTime) -> Unit,
    onRemoveTime: (LocalTime) -> Unit,
    onDebugNotification: () -> Unit
) {
    val context = LocalContext.current
    val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notification_schedule_settings)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(pluralStringResource(R.plurals.notification_summary, times.size, times.size))
                times.forEach { time ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute ->
                                        onChangeTime(time, LocalTime.of(hour, minute))
                                    },
                                    time.hour,
                                    time.minute,
                                    DateFormat.is24HourFormat(context)
                                ).show()
                            }
                        ) {
                            Text(time.format(formatter))
                        }
                        TextButton(onClick = { onRemoveTime(time) }) {
                            Text("Remove")
                        }
                    }
                }
                if (times.size < Scheduler.MAX_TIMES) {
                    Button(
                        onClick = {
                            val initialTime = LocalTime.NOON
                            TimePickerDialog(
                                context,
                                { _, hour, minute -> onAddTime(LocalTime.of(hour, minute)) },
                                initialTime.hour,
                                initialTime.minute,
                                DateFormat.is24HourFormat(context)
                            ).show()
                        }
                    ) {
                        Text("Add notification time")
                    }
                }
                if (BuildConfig.DEBUG) {
                    OutlinedButton(onClick = onDebugNotification) {
                        Text("Test notification in 1 minute")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}
