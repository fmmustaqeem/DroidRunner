package io.github.m96chan.droidrunner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
 * Honest UI entry point for the FM Home local-action bridge.
 *
 * The Android-side authenticated bridge is not wired yet. Keep Run controls
 * visibly unavailable rather than implying that a dashboard tap can execute
 * work before the local authority, worker identity, and result transport exist.
 */
@Composable
fun FmHomeActionsPanel(onOpenSetup: () -> Unit) {
    Panel("fm home actions", titleColor = BtopColors.Cyan) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Local bridge not connected",
                color = BtopColors.Yellow,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "SETUP REQUIRED",
                color = BtopColors.Dim,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Text(
            "The app cannot submit or execute FM Home tasks yet. No action is sent from this screen.",
            color = BtopColors.Dim,
            style = MaterialTheme.typography.bodySmall,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionRow("Device health", "device.health")
            ActionRow("Repository status", "repo.status")
            ActionRow("Bridge self-test", "bridge.self_test")
        }
        Text(
            "Only fixed, read-only actions will appear here. Approval and fresh authorization remain mandatory.",
            color = BtopColors.Dim,
            style = MaterialTheme.typography.labelSmall,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onOpenSetup) { Text("Open Setup") }
            Button(
                onClick = {},
                enabled = false,
                colors = ButtonDefaults.buttonColors(
                    disabledContainerColor = BtopColors.Border,
                    disabledContentColor = BtopColors.Dim,
                ),
            ) { Text("Run action unavailable") }
        }
    }
}

@Composable
private fun ActionRow(label: String, actionId: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = BtopColors.Text, modifier = Modifier.weight(1f))
        Text(actionId, color = BtopColors.Dim, style = MaterialTheme.typography.labelSmall)
    }
}
