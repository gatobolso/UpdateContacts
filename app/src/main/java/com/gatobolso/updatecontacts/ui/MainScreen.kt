package com.gatobolso.updatecontacts.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.gatobolso.updatecontacts.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.gatobolso.updatecontacts.data.telegram.TelegramAuthState
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactFilter
import com.gatobolso.updatecontacts.model.ContactMatchItem
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoSource
import com.gatobolso.updatecontacts.model.SyncSettings
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private val ThumbnailCache = object : LruCache<String, Bitmap>(80) {}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: MainUiState,
    onRequestContactsPermission: () -> Unit,
    onCheckRoot: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenTelegramDialog: () -> Unit,
    onDismissTelegramDialog: () -> Unit,
    onConfigureTelegram: (String, String) -> Unit,
    onResetTelegramCredentials: () -> Unit,
    onSubmitTelegramPhone: (String) -> Unit,
    onSubmitTelegramCode: (String) -> Unit,
    onSubmitTelegramPassword: (String) -> Unit,
    onLogoutTelegram: () -> Unit,
    onScanTelegram: () -> Unit,
    onSelectSource: (Long, PhotoSource) -> Unit,
    onRefresh: () -> Unit,
    onStartHd: () -> Unit,
    onTogglePause: () -> Unit,
    onStopHd: () -> Unit,
    onApplySelected: () -> Unit,
    onToggleSelect: (Long) -> Unit,
    onSelectAllVisible: (List<ContactMatchItem>) -> Unit,
    onClearSelection: () -> Unit,
    onOpenAccessibilityGuide: () -> Unit,
    onDismissAccessibilityGuide: () -> Unit,
    onFilterChange: (ContactFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onUpdateSettings: ((SyncSettings) -> SyncSettings) -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearLogs: () -> Unit,
    onResetHistory: () -> Unit,
    onClearSavedPhotos: () -> Unit,
    onConsumeMessage: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettings by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }

    val hasMissingRequirements = !state.hasContactsPermission ||
        (state.hasRootAccess != true && !state.isAccessibilityEnabled)

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onConsumeMessage()
        }
    }

    val filteredItems = remember(state.items, state.filter, state.searchQuery) {
        val query = state.searchQuery.trim().lowercase()
        state.items.filter { item ->
            val matchesFilter = when (state.filter) {
                ContactFilter.ALL -> true
                ContactFilter.WITHOUT_PHOTO -> !item.contact.hasPhoto
                ContactFilter.WITH_MATCH -> item.candidate != null
                ContactFilter.DIFFERENT_PHOTO -> item.candidate != null && !item.candidateMatchesCurrent
                ContactFilter.UPDATED -> item.status == MatchStatus.UPDATED
            }
            val matchesQuery = query.isEmpty() ||
                item.contact.displayName.lowercase().contains(query) ||
                item.contact.phoneNumbers.any { it.contains(query) }
            matchesFilter && matchesQuery
        }
    }

    val readySelectedCount = remember(state.items) {
        state.items.count { it.isSelected && it.candidate != null }
    }
    val totalSelectedCount = remember(state.items) {
        state.items.count { it.isSelected }
    }
    val allVisibleSelected = remember(filteredItems) {
        filteredItems.isNotEmpty() && filteredItems.all { it.isSelected }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("UpdateContacts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (showSearch) {
                                onSearchChange("")
                                showSearch = false
                            } else {
                                showSearch = true
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Buscar"
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recargar")
                    }
                    IconButton(onClick = { showLogs = true }) {
                        Icon(Icons.Default.Terminal, contentDescription = "Logs y diagnóstico")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        if (hasMissingRequirements) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(8.dp)
                                    )
                                }
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = "Ajustes y requisitos")
                            }
                        } else {
                            Icon(Icons.Default.Settings, contentDescription = "Ajustes y requisitos")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (readySelectedCount > 0 || state.isApplyingBatch) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (state.isApplyingBatch && state.applyProgress != null) {
                            val (done, total) = state.applyProgress
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Actualizando contactos ($done/$total)...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { if (total > 0) done.toFloat() / total else 0f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "$readySelectedCount foto(s) lista(s)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Se escribirán en la cuenta editable del contacto",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = onApplySelected) {
                                Text("Aplicar")
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Compact action bar (requirements & status live in Ajustes)
            val isAutomating = state.automation.state == AutomationState.RUNNING ||
                state.automation.state == AutomationState.PAUSED

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (!state.hasContactsPermission) {
                                onRequestContactsPermission()
                            } else {
                                onStartHd()
                            }
                        },
                        enabled = !isAutomating,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        if (state.isScanningCache) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_whatsapp),
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }

                    FilledTonalButton(
                        onClick = onScanTelegram,
                        enabled = !state.isScanningTelegram && state.hasContactsPermission,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        if (state.isScanningTelegram) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Telegram", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (state.isScanningTelegram && state.telegramScanProgress != null) {
                    val (done, total) = state.telegramScanProgress
                    Column {
                        Text(
                            text = if (total > 0) "Descargando de Telegram ($done/$total)..." else "Consultando contactos en Telegram...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { done.toFloat() / total.toFloat() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // Live HD automation banner
            if (state.automation.state != AutomationState.IDLE) {
                AutomationBanner(
                    state = state,
                    onTogglePause = onTogglePause,
                    onStop = onStopHd
                )
            }

            // Collapsible search field
            if (showSearch || state.searchQuery.isNotEmpty()) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    singleLine = true,
                    placeholder = { Text("Buscar contacto o teléfono...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpiar")
                            }
                        }
                    }
                )
            }

            // Compact "Seleccionar todos" + filter dropdown bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(start = 4.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = filteredItems.isNotEmpty()) {
                            onSelectAllVisible(filteredItems)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = allVisibleSelected,
                        onCheckedChange = { onSelectAllVisible(filteredItems) },
                        enabled = filteredItems.isNotEmpty(),
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = if (allVisibleSelected) {
                            "Quitar (${filteredItems.size})"
                        } else {
                            "Todos (${filteredItems.size})"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (totalSelectedCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "$totalSelectedCount sel.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Limpiar selección",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(6.dp))

                Box {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { showFilterMenu = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.filter.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = "Filtrar",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showFilterMenu,
                        onDismissRequest = { showFilterMenu = false }
                    ) {
                        ContactFilter.entries.forEach { option ->
                            val selected = state.filter == option
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = if (selected) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else null,
                                onClick = {
                                    onFilterChange(option)
                                    showFilterMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // Content
            when {
                !state.hasContactsPermission -> {
                    EmptyState(
                        title = "Permiso de contactos necesario",
                        subtitle = "Concede acceso para leer tus contactos y actualizar sus fotos de perfil.",
                        actionLabel = "Conceder permiso",
                        onAction = onRequestContactsPermission
                    )
                }
                state.isLoadingContacts -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                filteredItems.isEmpty() -> {
                    EmptyState(
                        title = "Sin contactos en esta vista",
                        subtitle = if (state.items.isEmpty()) {
                            "Asegúrate de tener contactos con número telefónico."
                        } else {
                            "Cambia el filtro o escanea desde WhatsApp o Telegram."
                        },
                        actionLabel = if (state.filter != ContactFilter.ALL) "Ver todos" else null,
                        onAction = { onFilterChange(ContactFilter.ALL) }
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredItems, key = { it.contact.id }) { item ->
                            ContactMatchCard(
                                item = item,
                                onToggleSelect = { onToggleSelect(item.contact.id) },
                                onSelectSource = { source -> onSelectSource(item.contact.id, source) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsBottomSheet(
            settings = state.settings,
            processedCount = state.processedCountHistory,
            savedPhotosCount = state.savedPhotosCount,
            hasContactsPermission = state.hasContactsPermission,
            hasRootAccess = state.hasRootAccess,
            isAccessibilityEnabled = state.isAccessibilityEnabled,
            telegramAuthState = state.telegramAuthState,
            installedWhatsApps = state.installedWhatsApps,
            onRequestContactsPermission = onRequestContactsPermission,
            onCheckRoot = onCheckRoot,
            onOpenAccessibilityGuide = {
                showSettings = false
                onOpenAccessibilityGuide()
            },
            onOpenTelegramDialog = {
                showSettings = false
                onOpenTelegramDialog()
            },
            onUpdateSettings = onUpdateSettings,
            onResetHistory = onResetHistory,
            onClearSavedPhotos = onClearSavedPhotos,
            onDismiss = { showSettings = false }
        )
    }

    if (showLogs) {
        DiagnosticsDialog(
            logs = state.automation.logs,
            isChecking = state.isCheckingDiagnostics,
            onRunDiagnostics = onRunDiagnostics,
            onClearLogs = onClearLogs,
            onDismiss = { showLogs = false }
        )
    }

    if (state.showTelegramDialog) {
        TelegramDialog(
            authState = state.telegramAuthState,
            savedApiId = state.telegramSavedApiId,
            savedApiHash = state.telegramSavedApiHash,
            isLoading = state.telegramActionLoading,
            errorMessage = state.telegramError,
            onConfigure = onConfigureTelegram,
            onResetCredentials = onResetTelegramCredentials,
            onSubmitPhone = onSubmitTelegramPhone,
            onSubmitCode = onSubmitTelegramCode,
            onSubmitPassword = onSubmitTelegramPassword,
            onLogout = onLogoutTelegram,
            onScanNow = onScanTelegram,
            onDismiss = onDismissTelegramDialog
        )
    }

    if (state.showAccessibilityGuide) {
        AlertDialog(
            onDismissRequest = onDismissAccessibilityGuide,
            title = { Text("Activa el servicio de accesibilidad") },
            text = {
                Text(
                    "Para abrir cada contacto en WhatsApp y obtener su foto (por caché con root o por captura de pantalla sin root en Android 11+), activa:\n\n" +
                        "Ajustes → Accesibilidad → Apps descargadas → UpdateContacts - Asistente WhatsApp HD.\n\n" +
                        "En Xiaomi / HyperOS (Android 14+), si aparece gris como 'Configuración restringida', " +
                        "entra antes en Info de la app → Permitir configuración restringida."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissAccessibilityGuide()
                        onOpenAccessibilitySettings()
                    }
                ) {
                    Text("Abrir Ajustes")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAccessibilityGuide) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun TelegramDialog(
    authState: TelegramAuthState,
    savedApiId: String,
    savedApiHash: String,
    isLoading: Boolean,
    errorMessage: String?,
    onConfigure: (String, String) -> Unit,
    onResetCredentials: () -> Unit,
    onSubmitPhone: (String) -> Unit,
    onSubmitCode: (String) -> Unit,
    onSubmitPassword: (String) -> Unit,
    onLogout: () -> Unit,
    onScanNow: () -> Unit,
    onDismiss: () -> Unit
) {
    var apiId by remember(savedApiId) { mutableStateOf(savedApiId) }
    var apiHash by remember(savedApiHash) { mutableStateOf(savedApiHash) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Telegram (TDLib)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (authState) {
                    is TelegramAuthState.NeedsCredentials,
                    is TelegramAuthState.Error -> {
                        Text(
                            "Obtén tus credenciales propias en my.telegram.org → API development tools.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = apiId,
                            onValueChange = { apiId = it },
                            label = { Text("API ID") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiHash,
                            onValueChange = { apiHash = it },
                            label = { Text("API Hash") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is TelegramAuthState.Connecting -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Conectando con Telegram...")
                        }
                    }
                    is TelegramAuthState.WaitPhoneNumber -> {
                        Text(
                            "Introduce tu número con prefijo internacional para iniciar sesión.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Teléfono (ej. +34612345678)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is TelegramAuthState.WaitCode -> {
                        Text(
                            "Introduce el código de verificación enviado a ${authState.phoneNumber}.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("Código") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is TelegramAuthState.WaitPassword -> {
                        Text(
                            if (authState.hint != null) {
                                "Verificación en dos pasos. Pista: ${authState.hint}"
                            } else {
                                "Introduce tu contraseña de verificación en dos pasos."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Contraseña 2FA") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is TelegramAuthState.Ready -> {
                        Text(
                            "Sesión conectada: ${authState.accountLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Se consultarán las fotos de perfil de tus contactos en Telegram en modo solo lectura.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onScanNow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Escanear fotos ahora")
                        }
                        OutlinedButton(
                            onClick = onLogout,
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cerrar sesión")
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (authState !is TelegramAuthState.NeedsCredentials) {
                    TextButton(
                        onClick = onResetCredentials,
                        enabled = !isLoading
                    ) {
                        Text("Cambiar API ID / Hash")
                    }
                }
            }
        },
        confirmButton = {
            when (authState) {
                is TelegramAuthState.NeedsCredentials,
                is TelegramAuthState.Error -> {
                    Button(
                        onClick = { onConfigure(apiId, apiHash) },
                        enabled = !isLoading
                    ) {
                        Text("Conectar")
                    }
                }
                is TelegramAuthState.WaitPhoneNumber -> {
                    Button(
                        onClick = { onSubmitPhone(phone) },
                        enabled = !isLoading && phone.isNotBlank()
                    ) {
                        Text("Enviar código")
                    }
                }
                is TelegramAuthState.WaitCode -> {
                    Button(
                        onClick = { onSubmitCode(code) },
                        enabled = !isLoading && code.isNotBlank()
                    ) {
                        Text("Verificar")
                    }
                }
                is TelegramAuthState.WaitPassword -> {
                    Button(
                        onClick = { onSubmitPassword(password) },
                        enabled = !isLoading && password.isNotEmpty()
                    ) {
                        Text("Entrar")
                    }
                }
                else -> {
                    TextButton(onClick = onDismiss) {
                        Text("Cerrar")
                    }
                }
            }
        },
        dismissButton = {
            if (authState !is TelegramAuthState.Ready && authState !is TelegramAuthState.Connecting) {
                TextButton(onClick = onDismiss) {
                    Text("Cancelar")
                }
            }
        }
    )
}

@Composable
private fun AutomationBanner(
    state: MainUiState,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    val auto = state.automation
    val isActive = auto.state == AutomationState.RUNNING || auto.state == AutomationState.PAUSED
    val progress = if (auto.totalCount > 0) {
        auto.processedCount.toFloat() / auto.totalCount.toFloat()
    } else 0f

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (auto.currentContactName.isNotBlank() && isActive) {
                            "${auto.processedCount}/${auto.totalCount} · ${auto.currentContactName}"
                        } else {
                            "Capturadas: ${auto.foundCount} · Omitidas: ${auto.skippedCount}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = auto.currentStep,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                }
                if (isActive) {
                    IconButton(onClick = onTogglePause) {
                        Icon(
                            imageVector = if (auto.state == AutomationState.PAUSED) {
                                Icons.Default.PlayArrow
                            } else {
                                Icons.Default.Pause
                            },
                            contentDescription = "Pausar o reanudar"
                        )
                    }
                    IconButton(onClick = onStop) {
                        Icon(Icons.Default.Stop, contentDescription = "Detener")
                    }
                }
            }
            if (isActive) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ContactMatchCard(
    item: ContactMatchItem,
    onToggleSelect: () -> Unit,
    onSelectSource: (PhotoSource) -> Unit
) {
    val selectedIsWhatsApp = item.candidate?.source == PhotoSource.WHATSAPP_HD ||
        item.candidate?.source == PhotoSource.WHATSAPP_CACHE
    val selectedIsTelegram = item.candidate?.source == PhotoSource.TELEGRAM

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleSelect),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row: checkbox + name + phone + status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = item.isSelected,
                    onCheckedChange = { onToggleSelect() }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.contact.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.contact.phoneNumbers.firstOrNull().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                when (item.status) {
                    MatchStatus.UPDATED -> SmallBadge("Actualizado", MaterialTheme.colorScheme.primary)
                    MatchStatus.FETCHING_HD -> SmallBadge("Cargando HD...", MaterialTheme.colorScheme.tertiary)
                    MatchStatus.SKIPPED_NO_PHOTO -> SmallBadge(
                        item.errorMessage ?: "Omitido",
                        MaterialTheme.colorScheme.outline
                    )
                    MatchStatus.ERROR -> {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = item.errorMessage,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    else -> {
                        when {
                            item.candidateMatchesCurrent -> SmallBadge("Misma foto", MaterialTheme.colorScheme.outline)
                            item.whatsappCandidate != null && item.telegramCandidate != null ->
                                SmallBadge("Elige foto", MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // 3-slot comparison & picker row: Actual | WhatsApp | Telegram
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PhotoOptionSlot(
                    title = "Actual",
                    subtitle = if (item.contact.hasPhoto) "Guardada" else "Sin foto",
                    imageKey = item.contact.currentPhotoUri,
                    isLocalFile = false,
                    fallbackInitial = item.contact.displayName.firstOrNull()?.uppercase() ?: "?",
                    accentColor = MaterialTheme.colorScheme.outline,
                    isAvailable = item.contact.hasPhoto,
                    isChosen = false,
                    onClick = null,
                    modifier = Modifier.weight(1f)
                )

                val wa = item.whatsappCandidate
                PhotoOptionSlot(
                    title = "WhatsApp",
                    subtitle = when {
                        wa == null -> "No disp."
                        item.whatsappMatchesCurrent -> "= Actual"
                        else -> wa.resolutionLabel
                    },
                    imageKey = wa?.localFilePath,
                    isLocalFile = true,
                    fallbackInitial = "W",
                    accentColor = Color(0xFF128C7E),
                    isAvailable = wa != null,
                    isChosen = wa != null && selectedIsWhatsApp,
                    onClick = wa?.let { { onSelectSource(it.source) } },
                    modifier = Modifier.weight(1f)
                )

                val tg = item.telegramCandidate
                PhotoOptionSlot(
                    title = "Telegram",
                    subtitle = when {
                        tg == null -> "No disp."
                        item.telegramMatchesCurrent -> "= Actual"
                        else -> tg.resolutionLabel
                    },
                    imageKey = tg?.localFilePath,
                    isLocalFile = true,
                    fallbackInitial = "T",
                    accentColor = Color(0xFF0088CC),
                    isAvailable = tg != null,
                    isChosen = tg != null && selectedIsTelegram,
                    onClick = tg?.let { { onSelectSource(PhotoSource.TELEGRAM) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PhotoOptionSlot(
    title: String,
    subtitle: String,
    imageKey: String?,
    isLocalFile: Boolean,
    fallbackInitial: String,
    accentColor: Color,
    isAvailable: Boolean,
    isChosen: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        isChosen -> accentColor
        isAvailable && onClick != null -> MaterialTheme.colorScheme.outlineVariant
        else -> Color.Transparent
    }
    val containerColor = when {
        isChosen -> accentColor.copy(alpha = 0.12f)
        isAvailable -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.22f)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .border(
                width = if (isChosen) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            AvatarThumbnail(
                key = imageKey,
                isLocalFile = isLocalFile,
                fallbackInitial = if (isAvailable) fallbackInitial else "—",
                sizeDp = 56
            )
            if (isChosen) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Seleccionada",
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
            color = if (isChosen) accentColor else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SmallBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        contentColor = color,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun AvatarThumbnail(
    key: String?,
    isLocalFile: Boolean,
    fallbackInitial: String,
    sizeDp: Int = 46
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = key?.let { ThumbnailCache.get(it) }, key, isLocalFile) {
        if (key.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val cached = ThumbnailCache.get(key)
        if (cached != null) {
            value = cached
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val targetSize = 144
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                if (isLocalFile) {
                    BitmapFactory.decodeFile(key, bounds)
                } else {
                    context.contentResolver.openInputStream(key.toUri())?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                var sample = 1
                val maxDim = max(bounds.outWidth, bounds.outHeight)
                while (maxDim / sample > targetSize * 2) sample *= 2

                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = if (isLocalFile) {
                    BitmapFactory.decodeFile(File(key).absolutePath, opts)
                } else {
                    context.contentResolver.openInputStream(key.toUri())?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
                bmp?.also { ThumbnailCache.put(key, it) }
            }.getOrNull()
        }
        value = loaded
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            if (fallbackInitial == "?") {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    fallbackInitial,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyState(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (actionLabel != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsBottomSheet(
    settings: SyncSettings,
    processedCount: Int,
    savedPhotosCount: Int,
    hasContactsPermission: Boolean,
    hasRootAccess: Boolean?,
    isAccessibilityEnabled: Boolean,
    telegramAuthState: TelegramAuthState,
    installedWhatsApps: List<WhatsAppPackageInfo>,
    onRequestContactsPermission: () -> Unit,
    onCheckRoot: () -> Unit,
    onOpenAccessibilityGuide: () -> Unit,
    onOpenTelegramDialog: () -> Unit,
    onUpdateSettings: ((SyncSettings) -> SyncSettings) -> Unit,
    onResetHistory: () -> Unit,
    onClearSavedPhotos: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val dismissSmoothly: () -> Unit = {
        scope.launch {
            sheetState.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Fixed header so dragging/tapping close never fights the scrollable body
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Ajustes y requisitos",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = dismissSmoothly) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar")
                }
            }
            HorizontalDivider()

            // Disable stretch overscroll inside the sheet so swipe-down-to-dismiss feels smooth
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 12.dp,
                        bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text(
                            "Requisitos y conexiones",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RequirementTile(
                                icon = Icons.Default.Contacts,
                                title = "Contactos",
                                status = if (hasContactsPermission) "Concedido" else "Permitir",
                                active = hasContactsPermission,
                                onClick = onRequestContactsPermission,
                                modifier = Modifier.weight(1f)
                            )
                            RequirementTile(
                                icon = Icons.Default.Security,
                                title = if (hasRootAccess == false) "Sin root" else "Root",
                                status = when (hasRootAccess) {
                                    true -> "Activo"
                                    false -> if (isAccessibilityEnabled) "Acc. activa" else "Activar Acc."
                                    null -> "Revisando"
                                },
                                active = hasRootAccess == true || (hasRootAccess == false && isAccessibilityEnabled),
                                onClick = if (hasRootAccess == false && !isAccessibilityEnabled) {
                                    onOpenAccessibilityGuide
                                } else {
                                    onCheckRoot
                                },
                                modifier = Modifier.weight(1f)
                            )
                            RequirementTile(
                                icon = Icons.AutoMirrored.Filled.Send,
                                title = "Telegram",
                                status = when (telegramAuthState) {
                                    is TelegramAuthState.Ready -> "Conectado"
                                    is TelegramAuthState.Connecting -> "Conectando"
                                    is TelegramAuthState.WaitCode -> "Código"
                                    is TelegramAuthState.WaitPassword -> "2FA"
                                    is TelegramAuthState.WaitPhoneNumber -> "Entrar"
                                    is TelegramAuthState.Error -> "Error"
                                    is TelegramAuthState.NeedsCredentials -> "Configurar"
                                },
                                active = telegramAuthState is TelegramAuthState.Ready,
                                onClick = onOpenTelegramDialog,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (installedWhatsApps.size > 1) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "App de WhatsApp objetivo",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    installedWhatsApps.forEach { pkg ->
                                        FilterChip(
                                            selected = settings.targetPackage == pkg.packageName,
                                            onClick = { onUpdateSettings { it.copy(targetPackage = pkg.packageName) } },
                                            label = { Text(pkg.displayName) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { HorizontalDivider() }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    "Abrir perfiles seguidos de forma automática en WhatsApp puede activar límites. Sin root se usa captura de pantalla por Accesibilidad (Android 11+). Usa lotes pequeños y pausas entre contactos. Telegram (TDLib) no requiere root ni abrir la UI.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    item {
                        SettingSwitchRow(
                            title = "Solo contactos sin foto",
                            subtitle = "No sobrescribir contactos que ya tienen imagen",
                            checked = settings.onlyWithoutPhoto,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(onlyWithoutPhoto = checked) } }
                        )
                    }

                    item {
                        SettingSwitchRow(
                            title = "Aplicar automáticamente en modo HD",
                            subtitle = "Guarda cada foto en el contacto al instante tras descargarla",
                            checked = settings.autoApplyOnHdCapture,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(autoApplyOnHdCapture = checked) } }
                        )
                    }

                    item {
                        SettingSwitchRow(
                            title = "Omitir contactos ya procesados",
                            subtitle = "Historial actual: $processedCount contactos",
                            checked = settings.skipAlreadyProcessed,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(skipAlreadyProcessed = checked) } }
                        )
                    }

                    if (processedCount > 0) {
                        item {
                            OutlinedButton(onClick = onResetHistory) {
                                Text("Reiniciar historial")
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Fotos guardadas en la app",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "$savedPhotosCount foto(s) guardadas de WhatsApp y Telegram",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (savedPhotosCount > 0) {
                                TextButton(onClick = onClearSavedPhotos) {
                                    Text("Borrar")
                                }
                            }
                        }
                    }

                    item {
                        Column {
                            Text(
                                "Pausa aleatoria (WhatsApp HD): ${settings.delayMinSeconds}s – ${settings.delayMaxSeconds}s",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Slider(
                                value = settings.delayMinSeconds.toFloat(),
                                onValueChange = { v ->
                                    val minV = v.roundToInt().coerceIn(1, 15)
                                    onUpdateSettings {
                                        it.copy(
                                            delayMinSeconds = minV,
                                            delayMaxSeconds = max(minV, it.delayMaxSeconds)
                                        )
                                    }
                                },
                                valueRange = 1f..15f
                            )
                            Slider(
                                value = settings.delayMaxSeconds.toFloat(),
                                onValueChange = { v ->
                                    val maxV = v.roundToInt().coerceIn(settings.delayMinSeconds, 25)
                                    onUpdateSettings { it.copy(delayMaxSeconds = maxV) }
                                },
                                valueRange = 1f..25f
                            )
                        }
                    }

                    item {
                        Column {
                            Text(
                                "Espera máxima por foto HD: ${settings.hdWaitTimeoutSeconds}s",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Slider(
                                value = settings.hdWaitTimeoutSeconds.toFloat(),
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(hdWaitTimeoutSeconds = v.roundToInt().coerceIn(3, 15)) }
                                },
                                valueRange = 3f..15f
                            )
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Tamaño máximo de lote (WhatsApp)", style = MaterialTheme.typography.bodyMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(10 to "10", 15 to "15", 25 to "25", 50 to "50", 0 to "Todos").forEach { (value, label) ->
                                    FilterChip(
                                        selected = settings.batchSize == value,
                                        onClick = { onUpdateSettings { it.copy(batchSize = value) } },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RequirementTile(
    icon: ImageVector,
    title: String,
    status: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (active) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
    }
    val content = if (active) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (active) Icons.Default.CheckCircle else icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DiagnosticsDialog(
    logs: List<String>,
    isChecking: Boolean,
    onRunDiagnostics: () -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnóstico y logs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onRunDiagnostics,
                        enabled = !isChecking
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Comprobar rutas WA")
                    }
                    TextButton(onClick = onClearLogs) {
                        Text("Limpiar")
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 320.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        text = if (logs.isEmpty()) "Sin registros todavía." else logs.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}
