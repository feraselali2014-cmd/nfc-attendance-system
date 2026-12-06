package com.nfcattendance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nfcattendance.app.ui.MainViewModel
import com.nfcattendance.app.ui.Screen

@Composable
fun SetupScreen(vm: MainViewModel) {
    var url by rememberSaveable { mutableStateOf(vm.supabaseUrl) }
    var key by rememberSaveable { mutableStateOf(vm.anonKey) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Connect this device to your Supabase project.", style = MaterialTheme.typography.titleMedium)
        Text(
            "Find both values in the Supabase Dashboard under Project Settings > API. " +
                "Use the anon (public) key only. Never enter the service-role key on a device.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(url, { url = it }, label = { Text("Supabase project URL") }, placeholder = { Text("https://your-project.supabase.co") },
            singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(key, { key = it }, label = { Text("Anon (public) key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { vm.saveBackend(url, key) }, modifier = Modifier.fillMaxWidth()) { Text("Save and continue") }
    }
}

@Composable
fun LoginScreen(vm: MainViewModel) {
    var email by rememberSaveable { mutableStateOf(vm.authEmail ?: "") }
    var password by rememberSaveable { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Sign in with an administrator account or an attendance device account.", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Button(onClick = { vm.signIn(email, password) }, enabled = !busy && email.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Signing in..." else "Sign in")
        }
        Text("Backend: ${vm.supabaseUrl}", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { vm.navigate(Screen.Setup) }) { Text("Change backend settings") }
    }
}
