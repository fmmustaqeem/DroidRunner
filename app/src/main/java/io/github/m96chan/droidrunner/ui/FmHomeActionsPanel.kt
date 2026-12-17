package io.github.m96chan.droidrunner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.m96chan.droidrunner.ui.theme.BtopColors

/**
 * FM Home action surface. The Android authenticated bridge is not wired yet;
 * keep Run controls unavailable rather than implying that a tap executes work.
 */
@Composable
fun FmHomeActionsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(BtopColors.Background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "FM Home Actions",
                modifier = Modifier.weight(1f),
                color = BtopColors.Text,
                style = MaterialTheme.typography.headlineSmall,
            )
            OutlinedButton(onClick = onBack) { Text("Dashboard") }
        }
        Panel("device bridge", titleColor = BtopColors.Cyan) {
            Text("● Local bridge not connected", color = BtopColors.Yellow, style = MaterialTheme.typography.titleSmall)
            Text(
                "The app cannot submit or execute FM Home tasks yet. No action is sent from this screen.",
                color = BtopColors.Dim,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Required: local FM Home authority, protected worker credentials, and an authenticated result channel.",
                color = BtopColors.Dim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Panel("approved read-only actions") {
            ActionRow("Device health", "device.health")
            ActionRow("Repository status", "repo.status")
            ActionRow("Bridge self-test", "bridge.self_test")
            Text(
                "Fixed allowlist only · fresh authorization required · arbitrary shell and paths are not accepted.",
                color = BtopColors.Dim,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Panel("availability") {
            Text(
                "Run Action becomes available after the Android bridge is implemented and the local worker is provisioned.",
                color = BtopColors.Dim,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenSetup, modifier = Modifier.weight(1f)) {
                    Text("Open Setup")
                }
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        disabledContainerColor = BtopColors.Border,
                        disabledContentColor = BtopColors.Dim,
                    ),
                ) { Text("Run unavailable") }
            }
        }
    }
}

@Composable
private fun ActionRow(label: String, actionId: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = BtopColors.Text, style = MaterialTheme.typography.bodyMedium)
            Text(actionId, color = BtopColors.Dim, style = MaterialTheme.typography.labelSmall)
        }
        Text("NOT READY", color = BtopColors.Yellow, style = MaterialTheme.typography.labelSmall)
    }
}
