package dev.fexed.onthisday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun Tutorial(saving: Boolean, saveError: Boolean, onFinish: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val titles = listOf(
        R.string.tutorial_welcome_title,
        R.string.tutorial_discover_title,
        R.string.tutorial_images_title,
        R.string.tutorial_tomorrow_title
    )
    val descriptions = listOf(
        R.string.tutorial_welcome_description,
        R.string.tutorial_discover_description,
        R.string.tutorial_images_description,
        R.string.tutorial_tomorrow_description
    )
    AlertDialog(
        onDismissRequest = { if (!saving) onFinish() },
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(titles[step])) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.tutorial_progress, step + 1, titles.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
                if (step == 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_event_list), contentDescription = null, modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.all_events))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null, modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.random_articles))
                    }
                }
                Text(stringResource(descriptions[step]), style = MaterialTheme.typography.bodyMedium)
                if (saveError) {
                    Text(
                        stringResource(R.string.tutorial_save_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = { if (step == titles.lastIndex) onFinish() else step++ }
            ) {
                Text(stringResource(if (step == titles.lastIndex) R.string.tutorial_done else R.string.tutorial_next))
            }
        },
        dismissButton = {
            Row {
                if (step > 0) {
                    TextButton(enabled = !saving, onClick = { step-- }) {
                        Text(stringResource(R.string.tutorial_back))
                    }
                }
                TextButton(enabled = !saving, onClick = onFinish) {
                    Text(stringResource(R.string.tutorial_skip))
                }
            }
        }
    )
}
