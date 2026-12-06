package com.nfcattendance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.ui.Gap
import com.nfcattendance.app.ui.MainViewModel
import com.nfcattendance.app.ui.StatusChip
import com.nfcattendance.app.ui.day
import com.nfcattendance.app.ui.dayTime
import com.nfcattendance.app.ui.hhmm
import com.nfcattendance.app.ui.theme.StatusColors
import com.nfcattendance.core.AttendanceRules

@Composable
fun IncompleteScreen(vm: MainViewModel) {
    val list by vm.incompleteSessions.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Gap) {
        item {
            Text("Sessions with a check-in but no recorded check-out. No check-out time is invented. " +
                "An administrator reviews and resolves them in the web dashboard (Attendance > Incomplete).",
                style = MaterialTheme.typography.bodyMedium)
        }
        if (list.isEmpty()) item { Text("There are no incomplete sessions.", fontWeight = FontWeight.SemiBold) }
        items(list, key = { it.id }) { s ->
            Card {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${s.fullName} (${s.employeeCode})", style = MaterialTheme.typography.titleMedium)
                    Text("${day(s.checkInAt)} - checked in at ${hhmm(s.checkInAt)}")
                    Text("Check-out: not recorded", color = StatusColors.warning)
                    Text("Note: ${AttendanceRules.MISSING_CHECKOUT_NOTE}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun SyncLogScreen(vm: MainViewModel) {
    val ops by vm.recentOperations.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Gap) {
        item {
            Row(horizontalArrangement = Gap) {
                OutlinedButton(onClick = vm::syncNow, enabled = !syncing) { Text(if (syncing) "Synchronising..." else "Synchronise now") }
                OutlinedButton(onClick = vm::retryFailed, enabled = !syncing) { Text("Retry failed") }
            }
        }
        item { Text("Operations registered on this device (newest first). Operations are never deleted.", style = MaterialTheme.typography.bodySmall) }
        items(ops, key = { it.eventId }) { op ->
            val (label, color) = when (op.status) {
                SyncOpEntity.PENDING -> "Pending" to StatusColors.pending
                SyncOpEntity.CONFIRMED -> "Synchronised" to StatusColors.success
                SyncOpEntity.CONFLICT -> "Server result applied" to StatusColors.warning
                else -> "Failed" to StatusColors.error
            }
            Card {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(dayTime(op.occurredAt), fontWeight = FontWeight.SemiBold)
                        StatusChip(label, color)
                    }
                    Text(op.localMessage)
                    op.serverMessage?.let { Text("Server: $it", style = MaterialTheme.typography.bodySmall) }
                    op.lastError?.let { Text("Last error: $it", style = MaterialTheme.typography.bodySmall, color = StatusColors.error) }
                    Text("Event ID: ${op.eventId}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
