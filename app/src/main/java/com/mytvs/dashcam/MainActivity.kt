package com.mytvs.dashcam

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mytvs.dashcam.ui.DashcamApp
import com.mytvs.dashcam.ui.theme.DashcamTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Location permission is required by Android to read Wi-Fi SSID / DHCP info.
        val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))

        setContent {
            val vm: DashcamViewModel = viewModel()
            val state by vm.ui.collectAsState()
            DashcamTheme(state.theme) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    DashcamApp(vm)
                }
            }
        }
    }
}
