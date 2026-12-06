package com.nfcattendance.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.data.repository.ScanFeedback
import com.nfcattendance.app.data.repository.VerificationResult
import com.nfcattendance.app.ui.Gap
import com.nfcattendance.app.ui.InfoRow
import com.nfcattendance.app.ui.MainViewModel
import com.nfcattendance.app.ui.ScanMode
import com.nfcattendance.app.ui.Screen
import com.nfcattendance.app.ui.StatTile
import com.nfcattendance.app.ui.dayTimeIso
import com.nfcattendance.app.ui.hhmm
import com.nfcattendance.app.ui.theme.StatusColors

@Composable
fun HomeScreen(vm: MainViewModel, nfcSupported: Boolean, nfcEnabled: () -> Boolean) {
    val state by vm.dashboard.collectAsStateWithLifecycle()
    val mode by vm.scanMode.collectAsStateWithLifecycle()
    val verification by vm.verification.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Gap) {
        if (!nfcSupported) {
            Banner("This device has no NFC reader. NFC attendance is not available.", StatusColors.error, Icons.Filled.Error)
        } else if (!nfcEnabled()) {
            Banner("NFC is turned off. Enable NFC in the Android settings to scan tags.", StatusColors.warning, Icons.Filled.Warning)
        }

        ScanModeCard(mode, verification, vm)

        Row(horizontalArrangement = Gap) {
            StatTile("Present now", state.presentCount.toString(), StatusColors.success, Modifier.weight(1f))
            StatTile("Active employees", state.activeEmployees.toString(), StatusColors.checkout, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Gap) {
            StatTile("Incomplete sessions", state.incompleteCount.toString(),
                if (state.incompleteCount > 0) StatusColors.warning else StatusColors.neutral,
                Modifier.weight(1f).clickable { vm.navigate(Screen.Incomplete) })
            StatTile("Pending sync", state.pendingSync.toString(),
                if (state.pendingSync > 0) StatusColors.pending else StatusColors.neutral,
                Modifier.weight(1f).clickable { vm.navigate(Screen.SyncLog) })
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Status", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                InfoRow(
                    if (state.online) Icons.Filled.Cloud else Icons.Filled.CloudOff, "Internet connection",
                    if (state.online) "Online" else "Offline", if (state.online) StatusColors.success else StatusColors.error,
                )
                val syncText = when {
                    syncing -> "Synchronising..."
                    state.pendingSync > 0 && !state.online -> "Pending (offline)"
                    state.pendingSync > 0 -> "Pending"
                    state.lastError != null -> "Error"
                    else -> "Up to date"
                }
                val syncColor = when (syncText) {
                    "Up to date" -> StatusColors.success
                    "Error" -> StatusColors.error
                    else -> StatusColors.pending
                }
                InfoRow(Icons.Filled.CloudSync, "Synchronisation", syncText, syncColor)
                InfoRow(Icons.Filled.Sync, "Pending operations", state.pendingSync.toString(),
                    if (state.pendingSync > 0) StatusColors.pending else StatusColors.neutral)
                InfoRow(Icons.Filled.History, "Last successful sync", dayTimeIso(state.lastSuccess) ?: "Never")
                if (state.problemCount > 0) {
                    InfoRow(Icons.Filled.Warning, "Operations needing review", state.problemCount.toString(), StatusColors.warning)
                }
                state.lastError?.let { Text(it, color = StatusColors.error, style = MaterialTheme.typography.bodySmall) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Last attendance operation", style = MaterialTheme.typography.labelLarge)
                LastOperation(state.latestOperation)
                Row {
                    TextButton(onClick = vm::syncNow, enabled = !syncing) { Text("Synchronise now") }
                    TextButton(onClick = { vm.navigate(Screen.SyncLog) }) { Text("View log") }
                }
            }
        }

        if (vm.isAdmin) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("My attendance", style = MaterialTheme.typography.titleMedium)
                    Text(vm.myEmployeeName?.let { "Registered as $it" } ?: "Your account is not linked to an employee record.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Gap) {
                        Button(onClick = { vm.registerSelf(true) }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusColors.success)) {
                            Icon(Icons.Filled.Login, null); Spacer(Modifier.size(6.dp)); Text("Register My Check-In")
                        }
                        Button(onClick = { vm.registerSelf(false) }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusColors.checkout)) {
                            Icon(Icons.Filled.Logout, null); Spacer(Modifier.size(6.dp)); Text("Register My Check-Out")
                        }
                    }
                }
            }
            OutlinedButton(onClick = { vm.navigate(Screen.Employees) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Groups, null); Spacer(Modifier.size(8.dp)); Text("Employee Management")
            }
        }

        Text("Signed in as ${vm.authEmail ?: "-"}${if (vm.isAdmin) " (Administrator)" else " (Attendance device)"}",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = vm::signOut) { Text("Sign out") }
    }
}

@Composable
private fun ScanModeCard(mode: ScanMode, verification: VerificationResult?, vm: MainViewModel) {
    val (color, title, text) = when (mode) {
        ScanMode.Off -> Triple(StatusColors.neutral, "NFC scanning is stopped", "Start scanning to register attendance.")
        ScanMode.Attendance -> Triple(StatusColors.success, "Ready to scan", "Hold an employee NFC tag against the back of the phone.")
        ScanMode.Verification -> Triple(StatusColors.checkout, "Verification mode (read-only)", "Scan a tag to view today's attendance. Nothing will be recorded.")
        is ScanMode.AssignTag -> Triple(StatusColors.pending, "Assign tag", "Scan the new tag for ${mode.employeeName}.")
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Nfc, null, tint = color, modifier = Modifier.size(36.dp))
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold)
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            when (mode) {
                ScanMode.Verification -> {
                    verification?.let { VerificationPanel(it) }
                    Button(onClick = { vm.setScanMode(ScanMode.Attendance) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Exit verification and return to attendance")
                    }
                }
                else -> Row(horizontalArrangement = Gap) {
                    Button(onClick = { vm.setScanMode(ScanMode.Attendance) }, enabled = mode != ScanMode.Attendance, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Nfc, null); Spacer(Modifier.size(6.dp)); Text("Start NFC Scanning")
                    }
                    OutlinedButton(onClick = { vm.setScanMode(ScanMode.Off) }, enabled = mode != ScanMode.Off, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.size(6.dp)); Text("Stop NFC Scanning")
                    }
                }
            }
            if (mode != ScanMode.Verification) {
                OutlinedButton(onClick = { vm.setScanMode(ScanMode.Verification) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Search, null); Spacer(Modifier.size(6.dp)); Text("Check Attendance Status")
                }
            }
        }
    }
}

@Composable
private fun VerificationPanel(result: VerificationResult) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!result.found) {
                Text(result.message, color = StatusColors.error, fontWeight = FontWeight.SemiBold)
                return@Column
            }
            Text("${result.employeeName} (${result.employeeCode})", style = MaterialTheme.typography.titleMedium)
            Text(result.message, fontWeight = FontWeight.SemiBold)
            result.report?.lines?.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text("Read-only: no attendance record was created or changed.", style = MaterialTheme.typography.bodySmall, color = StatusColors.neutral)
        }
    }
}

@Composable
private fun LastOperation(op: SyncOpEntity?) {
    if (op == null) { Text("No operations yet.", style = MaterialTheme.typography.bodyMedium); return }
    val status = when (op.status) {
        SyncOpEntity.PENDING -> "pending synchronisation"
        SyncOpEntity.CONFIRMED -> "synchronised"
        SyncOpEntity.CONFLICT -> "server applied a different result"
        else -> "failed: ${op.lastError ?: ""}"
    }
    Text("${hhmm(op.occurredAt)} - ${op.localMessage} (${status})", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Banner(text: String, color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color); Spacer(Modifier.size(8.dp)); Text(text, color = color)
    }
}

/** Large full-screen feedback after a scan; dismissed automatically after a few seconds or by tapping it. */
@Composable
fun FeedbackOverlay(fb: ScanFeedback, onDismiss: () -> Unit) {
    val color = when (fb.kind) {
        ScanFeedback.Kind.CHECK_IN -> StatusColors.success
        ScanFeedback.Kind.CHECK_OUT -> StatusColors.checkout
        ScanFeedback.Kind.IGNORED -> StatusColors.warning
        else -> StatusColors.error
    }
    val icon = when (fb.kind) {
        ScanFeedback.Kind.CHECK_IN, ScanFeedback.Kind.CHECK_OUT -> Icons.Filled.CheckCircle
        ScanFeedback.Kind.IGNORED -> Icons.Filled.Info
        else -> Icons.Filled.Error
    }
    Box(Modifier.fillMaxSize().background(color.copy(alpha = 0.95f)).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(28.dp)) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(96.dp))
            Text(fb.title, style = MaterialTheme.typography.displaySmall, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            fb.employeeName?.let { Text(it, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center) }
            fb.time?.let { Text(it, style = MaterialTheme.typography.displayMedium, color = Color.White, fontWeight = FontWeight.Bold) }
            Text(fb.message, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
            if (fb.pendingSync) Text("Saved on this device. It will be synchronised automatically.", color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Text("Tap to close", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
        }
    }
}
