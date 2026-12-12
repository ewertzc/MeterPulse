package com.meterpulse.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.ui.shell.MeterPulseApp
import com.meterpulse.app.ui.shell.MeterPulseShellViewModel
import com.meterpulse.app.ui.theme.MeterPulseTheme
import com.meterpulse.app.ui.theme.resolveDarkTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val shellViewModel: MeterPulseShellViewModel = hiltViewModel()
            val shellUiState by shellViewModel.uiState.collectAsStateWithLifecycle()
            val isDark = resolveDarkTheme(shellUiState.themePreferences.themeMode)

            DisposableEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                onDispose {}
            }

            MeterPulseTheme(
                darkTheme = isDark,
                dynamicColor = shellUiState.themePreferences.dynamicColor,
            ) {
                MeterPulseApp(viewModel = shellViewModel)
            }
        }
    }
}
