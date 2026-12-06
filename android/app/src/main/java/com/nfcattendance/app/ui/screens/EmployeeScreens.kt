package com.nfcattendance.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nfcattendance.app.ui.Gap
import com.nfcattendance.app.ui.MainViewModel
import com.nfcattendance.app.ui.ScanMode
import com.nfcattendance.app.ui.Screen
import com.nfcattendance.app.ui.StatusChip
import com.nfcattendance.app.ui.day
import com.nfcattendance.app.ui.employeeStatusColor
import com.nfcattendance.app.ui.employeeStatusLabel
import com.nfcattendance.app.ui.hhmm
import com.nfcattendance.app.ui.sessionStatusColor
import com.nfcattendance.app.ui.sessionStatusLabel
import com.nfcattendance.app.ui.theme.StatusColors
import com.nfcattendance.core.TagUid

@Composable
fun EmployeesScreen(vm: MainViewModel) {
    val list by vm.employees.collectAsStateWithLifecycle()
    val query by vm.employeeQuery.collectAsStateWithLifecycle()
    val filter by vm.employeeStatusFilter.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { vm.employeeQuery.value = it }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                label = { Text("Search by name or Employee ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null to "All", "ACTIVE" to "Active", "TEMPORARILY_INACTIVE" to "Temporarily Inactive", "ARCHIVED" to "Archived").forEach { (value, label) ->
                    FilterChip(selected = filter == value, onClick = { vm.employeeStatusFilter.value = value }, label = { Text(label) })
                }
            }
            Text("${list.size} employee(s)", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
            items(list, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().clickable { vm.navigate(Screen.EmployeeDetail(e.id)) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.fullName, style = MaterialTheme.typography.titleMedium)
                        Text(e.employeeCode, style = MaterialTheme.typography.bodySmall)
                    }
                    StatusChip(employeeStatusLabel(e.status), employeeStatusColor(e.status))
                }
                HorizontalDivider()
            }
        }
        ExtendedFloatingActionButton(onClick = { vm.navigate(Screen.EmployeeEdit(null)) }, modifier = Modifier.padding(16.dp).align(Alignment.End),
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add employee") })
    }
}

@Composable
fun EmployeeDetailScreen(vm: MainViewModel, id: String) {
    val employee by remember(id) { vm.employee(id) }.collectAsState(initial = null)
    val tag by remember(id) { vm.tagFor(id) }.collectAsState(initial = null)
    val history by remember(id) { vm.history(id) }.collectAsState(initial = emptyList())
    val mode by vm.scanMode.collectAsStateWithLifecycle()
    val e = employee ?: run { Text("Employee not found on this device.", Modifier.padding(16.dp)); return }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Gap) {
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(e.fullName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Employee ID: ${e.employeeCode}")
                    StatusChip(employeeStatusLabel(e.status), employeeStatusColor(e.status))
                    e.notes?.takeIf { it.isNotBlank() }?.let { Text("Notes: $it", style = MaterialTheme.typography.bodyMedium) }
                    TextButton(onClick = { vm.navigate(Screen.EmployeeEdit(e.id)) }) { Text("Edit information") }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Employment status", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.setEmployeeStatus(e.id, "ACTIVE") }, enabled = e.status != "ACTIVE") { Text("Activate") }
                        OutlinedButton(onClick = { vm.setEmployeeStatus(e.id, "TEMPORARILY_INACTIVE") }, enabled = e.status != "TEMPORARILY_INACTIVE") { Text("Deactivate") }
                        OutlinedButton(onClick = { vm.setEmployeeStatus(e.id, "ARCHIVED") }, enabled = e.status != "ARCHIVED") { Text("Archive") }
                    }
                    Text("Attendance history is always kept, whatever the status.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NFC tag", style = MaterialTheme.typography.titleMedium)
                    Text(tag?.let { "Assigned tag: ${TagUid.display(it.uid)}" } ?: "No tag assigned.")
                    if (mode is ScanMode.AssignTag) {
                        Text("Hold the new tag against the phone now...", color = StatusColors.pending, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { vm.setScanMode(ScanMode.Off) }) { Text("Cancel") }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.setScanMode(ScanMode.AssignTag(e.id, e.fullName)) }, enabled = e.status != "ARCHIVED") {
                                Text(if (tag == null) "Assign tag" else "Replace tag")
                            }
                            if (tag != null) OutlinedButton(onClick = { vm.unassignTag(e.id) }) { Text("Unassign tag") }
                        }
                    }
                }
            }
        }
        item { Text("Attendance history (last 100 sessions on this device)", style = MaterialTheme.typography.titleMedium) }
        if (history.isEmpty()) item { Text("No attendance recorded.") }
        items(history, key = { it.id }) { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(day(s.checkInAt), fontWeight = FontWeight.SemiBold)
                    Text("In ${hhmm(s.checkInAt)}  -  Out ${s.checkOutAt?.let { hhmm(it) } ?: "not recorded"}" + if (s.pendingSync) "  (pending sync)" else "")
                }
                StatusChip(sessionStatusLabel(s.status), sessionStatusColor(s.status))
            }
            HorizontalDivider()
        }
    }
}

@Composable
fun EmployeeEditScreen(vm: MainViewModel, id: String?) {
    val existing by remember(id) { id?.let { vm.employee(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(initial = null)
    var code by rememberSaveable(existing?.id) { mutableStateOf(existing?.employeeCode ?: "") }
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.fullName ?: "") }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes ?: "") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Gap) {
        OutlinedTextField(code, { code = it }, label = { Text("Employee ID (for example EMP-001)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(name, { name = it }, label = { Text("Full name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(notes, { notes = it }, label = { Text("Administrative notes (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Text("Saving requires an internet connection. Changes are validated and recorded in the audit log by the server.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { vm.saveEmployee(id, code, name, notes) }, enabled = !busy && code.isNotBlank() && name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (id == null) "Add employee" else "Save changes")
        }
    }
}
