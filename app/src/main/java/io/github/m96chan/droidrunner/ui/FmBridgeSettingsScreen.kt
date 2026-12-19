package io.github.m96chan.droidrunner.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.m96chan.droidrunner.bridge.FmBridgeService
import io.github.m96chan.droidrunner.ui.theme.BtopColors

/** Local controls only. This screen does not configure credentials or connect to FM Home. */
@Composable
fun FmBridgeSettingsScreen(
    preferences: SharedPreferences,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit,
) {
    var enabled by remember {
        mutableStateOf(preferences.getBoolean(FmBridgeService.KEY_ENABLED, false))
    }
    var startRequested by remember {
        mutableStateOf(preferences.getBoolean(FmBridgeService.KEY_RUNNING, false))
    }
    val lastRecordedRunning = remember {
        preferences.getBoolean(FmBridgeService.KEY_RUNNING, false)
    }

    Column(
        Modifier.fillMaxSize().background(BtopColors.Background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("FM Bridge", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = BtopColors.Text)
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text(
            "Separate local service for the future FM Home connection. Network transport and task execution are not implemented.",
            color = BtopColors.Dim,
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Enable FM Bridge", color = BtopColors.Text)
                Text("Opt-in setting; does not start the service by itself.", color = BtopColors.Dim, style = MaterialTheme.typography.labelSmall)
            }
            Switch(
                checked = enabled,
                onCheckedChange = { checked ->
                    enabled = checked
                    preferences.edit().putBoolean(FmBridgeService.KEY_ENABLED, checked).apply()
                    if (!checked) {
                        onStop()
                        startRequested = false
                    }
                },
            )
        }
        Text("Worker identity", color = BtopColors.Cyan, style = MaterialTheme.typography.titleSmall)
        Text("Not registered", color = BtopColors.Dim)
        Text("Service status", color = BtopColors.Cyan, style = MaterialTheme.typography.titleSmall)
        Text(
            if (lastRecordedRunning) "Last recorded: start requested · not connected"
            else "Last recorded: stopped (live service state is not queried)",
            color = if (lastRecordedRunning) BtopColors.Yellow else BtopColors.Dim,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = enabled && !startRequested,
                onClick = {
                    onStart()
                    startRequested = true
                },
                modifier = Modifier.weight(1f),
            ) { Text("Start") }
            OutlinedButton(
                enabled = startRequested,
                onClick = {
                    onStop()
                    startRequested = false
                },
                modifier = Modifier.weight(1f),
            ) { Text("Stop") }
        }
        Text(
            "Safety: no token or certificate is stored here. No network request, shell command, PRoot action, or device probe can run from this screen.",
            color = BtopColors.Dim,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
