package com.nfcattendance.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nfcattendance.app.nfc.NfcReader
import com.nfcattendance.app.ui.AppRoot
import com.nfcattendance.app.ui.MainViewModel
import com.nfcattendance.app.ui.ScanMode
import com.nfcattendance.app.ui.theme.AttendanceTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private lateinit var nfc: NfcReader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfc = NfcReader(this)

        // NFC Reader Mode is active only while the activity is visible and a scan mode is selected.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    viewModel.scanMode.collect { mode ->
                        if (mode == ScanMode.Off) nfc.disable() else nfc.enable(viewModel::onTagScanned)
                    }
                } finally {
                    nfc.disable()
                }
            }
        }

        setContent {
            AttendanceTheme {
                val screen by viewModel.screen.collectAsStateWithLifecycle()
                AppRoot(viewModel, screen, nfcSupported = nfc.isSupported, nfcEnabled = { nfc.isEnabled })
            }
        }
    }
}
