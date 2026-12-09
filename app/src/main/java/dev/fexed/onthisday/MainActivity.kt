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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.text.DateFormat as JavaDateFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import kotlinx.coroutines.flow.first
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
            MaterialTheme {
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
    LazyColumn(Modifier.statusBarsPadding()) {
        item {
            Text(
                "On This Day",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(16.dp)
            )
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
                Text(
                    "No notifications yet.\nThey will appear here once sent.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp)
                )
            }
        } else {
            items(items, key = { it.sentAt }) { item ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { uriHandler.openUri(item.url) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Today in ${item.year}", style = MaterialTheme.typography.titleMedium)
                    Text(item.text, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        JavaDateFormat.getDateTimeInstance(
                            JavaDateFormat.MEDIUM,
                            JavaDateFormat.SHORT
                        )
                            .format(Date(item.sentAt)),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                HorizontalDivider()
            }
        }
    }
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

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Notifications (${times.size} per day)", style = MaterialTheme.typography.titleMedium)
            Text(if (expanded) "Hide" else "Edit", style = MaterialTheme.typography.labelLarge)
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
                                { _, hour, minute -> onChangeTime(time, LocalTime.of(hour, minute)) },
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
