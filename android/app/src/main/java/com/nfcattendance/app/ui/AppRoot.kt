package com.nfcattendance.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nfcattendance.app.ui.screens.EmployeeDetailScreen
import com.nfcattendance.app.ui.screens.EmployeeEditScreen
import com.nfcattendance.app.ui.screens.EmployeesScreen
import com.nfcattendance.app.ui.screens.FeedbackOverlay
import com.nfcattendance.app.ui.screens.HomeScreen
import com.nfcattendance.app.ui.screens.IncompleteScreen
import com.nfcattendance.app.ui.screens.LoginScreen
import com.nfcattendance.app.ui.screens.SetupScreen
import com.nfcattendance.app.ui.screens.SyncLogScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel, screen: Screen, nfcSupported: Boolean, nfcEnabled: () -> Boolean) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val feedback by vm.feedback.collectAsStateWithLifecycle()

    val canGoBack = screen !is Screen.Home && screen !is Screen.Login && screen !is Screen.Setup
    BackHandler(enabled = canGoBack) { vm.back() }

    val title = when (screen) {
        Screen.Setup -> "Backend Setup"
        Screen.Login -> "Sign In"
        Screen.Home -> "NFC Attendance"
        Screen.Employees -> "Employee Management"
        is Screen.EmployeeDetail -> "Employee"
        is Screen.EmployeeEdit -> if (screen.id == null) "Add Employee" else "Edit Employee"
        Screen.Incomplete -> "Incomplete Sessions"
        Screen.SyncLog -> "Synchronisation"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (canGoBack) IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.Setup -> SetupScreen(vm)
                Screen.Login -> LoginScreen(vm)
                Screen.Home -> HomeScreen(vm, nfcSupported, nfcEnabled)
                Screen.Employees -> EmployeesScreen(vm)
                is Screen.EmployeeDetail -> EmployeeDetailScreen(vm, screen.id)
                is Screen.EmployeeEdit -> EmployeeEditScreen(vm, screen.id)
                Screen.Incomplete -> IncompleteScreen(vm)
                Screen.SyncLog -> SyncLogScreen(vm)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            feedback?.let { FeedbackOverlay(it, onDismiss = vm::dismissFeedback) }
        }
    }

    error?.let {
        AlertDialog(
            onDismissRequest = vm::clearError,
            confirmButton = { TextButton(onClick = vm::clearError) { Text("OK") } },
            title = { Text("Attention") },
            text = { Text(it) },
        )
    }
}
