package com.meterpulse.app

import android.content.Intent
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
import com.meterpulse.app.data.reminder.ReminderIntents
import com.meterpulse.app.data.reminder.ReminderLaunchAction
import com.meterpulse.app.domain.qr.MeterQrPayload
import com.meterpulse.app.ui.shell.MeterPulseApp
import com.meterpulse.app.ui.shell.MeterPulseShellViewModel
import com.meterpulse.app.ui.theme.MeterPulseTheme
import com.meterpulse.app.ui.theme.resolveDarkTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val pendingReminderAction = MutableStateFlow<ReminderLaunchAction?>(null)
    private val pendingQrMeterId = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Consume deep-link intent strictly once on fresh launch (never re-trigger on rotation).
        if (savedInstanceState == null) {
            consumeLaunchIntent(intent)
        }

        setContent {
            val shellViewModel: MeterPulseShellViewModel = hiltViewModel()
            val shellUiState by shellViewModel.uiState.collectAsStateWithLifecycle()
            val launchAction by pendingReminderAction.collectAsStateWithLifecycle()
            val qrMeterId by pendingQrMeterId.collectAsStateWithLifecycle()
            val isDark = resolveDarkTheme(shellUiState.themePreferences.themeMode)

            // Align edge-to-edge system bar icon polarity with Graphite Dark (#121418) and Polished Light (#F2F4F8).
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
                MeterPulseApp(
                    viewModel = shellViewModel,
                    pendingReminderAction = launchAction,
                    onConsumeReminderAction = { pendingReminderAction.value = null },
                    pendingQrMeterId = qrMeterId,
                    onConsumeQrMeterId = { pendingQrMeterId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(targetIntent: Intent?) {
        if (targetIntent == null) return

        if (targetIntent.action == Intent.ACTION_VIEW) {
            val qrMeterId = MeterQrPayload.parseMeterId(targetIntent.dataString)
            if (qrMeterId != null) {
                targetIntent.data = null
                pendingQrMeterId.value = qrMeterId
                return
            }
        }

        val action = ReminderIntents.parseLaunchAction(targetIntent) ?: return
        ReminderIntents.clearLaunchAction(targetIntent)
        pendingReminderAction.value = action
    }
}
