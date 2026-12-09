package dev.fexed.onthisday

import android.Manifest
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.text.DateFormat as JavaDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private lateinit var settingsStore: NotificationSettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = NotificationSettingsStore(applicationContext)
        if (Build.VERSION.SDK_INT >= 33) {
            permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        lifecycleScope.launch {
            Scheduler.schedule(applicationContext, settingsStore.times.first())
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
                    val items by store.items.collectAsState(initial = emptyList())
                    val times by settingsStore.times.collectAsState(
                        initial = Scheduler.DEFAULT_TIMES
                    )
                    MainScreen(
                        items = items,
                        notificationTimes = times,
                        onAddTime = { selectedTime ->
                            if (selectedTime in times) {
                                showDuplicateTimeMessage()
                            } else {
                                saveTimes(times + selectedTime)
                            }
                        },
                        onChangeTime = { oldTime, selectedTime ->
                            if (selectedTime in times && selectedTime != oldTime) {
                                showDuplicateTimeMessage()
                            } else {
                                saveTimes(times.map { if (it == oldTime) selectedTime else it })
                            }
                        },
                        onRemoveTime = { time ->
                            saveTimes(times - time)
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
                }
            }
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
    items: List<HistoryItem>,
    notificationTimes: List<LocalTime>,
    onAddTime: (LocalTime) -> Unit,
    onChangeTime: (LocalTime, LocalTime) -> Unit,
    onRemoveTime: (LocalTime) -> Unit,
    onDebugNotification: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var events by remember { mutableStateOf<DailyEvents>(DailyEvents.Loading) }
    var showEvents by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycleOwner) {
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
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 88.dp)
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "On This Day",
                        modifier = Modifier.weight(1.15f),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (events == DailyEvents.Loading) {
                        ShimmeringCountLabel(countLabel, Modifier.weight(0.85f))
                    } else {
                        Text(
                            countLabel,
                            modifier = Modifier.weight(0.85f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            item {
                NotificationSettings(
                    times = notificationTimes,
                    onAddTime = onAddTime,
                    onChangeTime = onChangeTime,
                    onRemoveTime = onRemoveTime,
                    onDebugNotification = onDebugNotification
                )
            }
            if (items.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "No notifications yet.",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "They will appear here once sent.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                items(items, key = { it.sentAt }) { item ->
                    EventRow(item.year, item.text, item.sentAt) { uriHandler.openUri(item.url) }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }
        FloatingActionButton(
            onClick = { showEvents = true },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Text(
                stringResource(R.string.all_events),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
    if (showEvents) {
        EventsDialog(
            events = events,
            onDismiss = { showEvents = false },
            onOpenEvent = { date, event ->
                showEvents = false
                uriHandler.openUri(EventPicker.urlFor(date, event))
            }
        )
    }
}

@Composable
private fun EventsDialog(
    events: DailyEvents,
    onDismiss: () -> Unit,
    onOpenEvent: (LocalDate, WikiEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.all_events)) },
        text = {
            when (events) {
                DailyEvents.Loading -> Text(stringResource(R.string.event_count_loading))
                DailyEvents.Unavailable -> Text(stringResource(R.string.event_count_unavailable))
                is DailyEvents.Available -> {
                    if (events.events.isEmpty()) {
                        Text(stringResource(R.string.no_events))
                    } else {
                        LazyColumn(Modifier.heightIn(max = 400.dp)) {
                            items(events.events) { event ->
                                EventRow(event.year, event.text) {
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
    onClick: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "Today in $year",
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleMedium
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (sentAt != null) {
            Text(
                JavaDateFormat.getDateTimeInstance(JavaDateFormat.MEDIUM, JavaDateFormat.SHORT)
                    .format(Date(sentAt)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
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
private fun NotificationSettings(
    times: List<LocalTime>,
    onAddTime: (LocalTime) -> Unit,
    onChangeTime: (LocalTime, LocalTime) -> Unit,
    onRemoveTime: (LocalTime) -> Unit,
    onDebugNotification: () -> Unit
) {
    val context = LocalContext.current
    val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    var expanded by remember { mutableStateOf(false) }

    val expandedDescription = stringResource(
        if (expanded) R.string.settings_expanded else R.string.settings_collapsed
    )
    Surface(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { stateDescription = expandedDescription }
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Notifications (${times.size} per day)",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    if (expanded) "Hide" else "Edit",
                    modifier = Modifier.padding(start = 8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (expanded) {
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
        }
    }
}
