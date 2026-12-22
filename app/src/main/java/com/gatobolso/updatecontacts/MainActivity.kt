package com.gatobolso.updatecontacts

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatobolso.updatecontacts.ui.MainScreen
import com.gatobolso.updatecontacts.ui.MainViewModel
import com.gatobolso.updatecontacts.ui.theme.UpdateContactsTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            UpdateContactsTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                val contactsPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { result ->
                    val readOk = result[Manifest.permission.READ_CONTACTS] == true
                    val writeOk = result[Manifest.permission.WRITE_CONTACTS] == true
                    viewModel.onContactsPermissionResult(readOk && writeOk)
                }

                val notifPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { _ -> }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                MainScreen(
                    state = state,
                    onRequestContactsPermission = {
                        contactsPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_CONTACTS,
                                Manifest.permission.WRITE_CONTACTS
                            )
                        )
                    },
                    onCheckRoot = viewModel::checkRoot,
                    onActivateAccessibility = {
                        viewModel.enableAccessibilityViaRoot {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    },
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenTelegramDialog = viewModel::openTelegramDialog,
                    onDismissTelegramDialog = viewModel::dismissTelegramDialog,
                    onConfigureTelegram = viewModel::configureTelegram,
                    onResetTelegramCredentials = viewModel::resetTelegramCredentials,
                    onSubmitTelegramPhone = viewModel::submitTelegramPhone,
                    onSubmitTelegramCode = viewModel::submitTelegramCode,
                    onSubmitTelegramPassword = viewModel::submitTelegramPassword,
                    onLogoutTelegram = viewModel::logoutTelegram,
                    onScanTelegram = viewModel::scanTelegramPhotos,
                    onSelectSource = viewModel::selectCandidateSource,
                    onRefresh = viewModel::refreshEnvironment,
                    onScanCache = viewModel::scanWhatsAppCache,
                    onStartHd = viewModel::startHdAutomation,
                    onTogglePause = viewModel::togglePauseAutomation,
                    onStopHd = viewModel::stopAutomation,
                    onApplySelected = viewModel::applySelectedPhotos,
                    onToggleSelect = viewModel::toggleContactSelection,
                    onSelectAllVisible = viewModel::selectAllVisible,
                    onClearSelection = viewModel::clearSelection,
                    onDismissAccessibilityGuide = viewModel::dismissAccessibilityGuide,
                    onFilterChange = viewModel::updateFilter,
                    onSearchChange = viewModel::updateSearchQuery,
                    onUpdateSettings = viewModel::updateSettings,
                    onRunDiagnostics = viewModel::runDiagnostics,
                    onClearLogs = viewModel::clearLogs,
                    onResetHistory = viewModel::resetProcessedHistory,
                    onClearSavedPhotos = viewModel::clearSavedPhotos,
                    onConsumeMessage = viewModel::consumeMessage
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshEnvironment()
    }
}
