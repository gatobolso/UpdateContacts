package com.gatobolso.updatecontacts.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AutoAwesome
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactFilter
import com.gatobolso.updatecontacts.model.ContactMatchItem
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoSource
import com.gatobolso.updatecontacts.model.SyncSettings
import kotlinx.coroutines.Dispatchers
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
    onRefresh: () -> Unit,
    onScanCache: () -> Unit,
    onStartHd: () -> Unit,
    onTogglePause: () -> Unit,
    onStopHd: () -> Unit,
    onApplySelected: () -> Unit,
    onToggleSelect: (Long) -> Unit,
    onSelectAllVisible: (List<ContactMatchItem>) -> Unit,
    onClearSelection: () -> Unit,
    onDismissAccessibilityGuide: () -> Unit,
    onFilterChange: (ContactFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onUpdateSettings: ((SyncSettings) -> SyncSettings) -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearLogs: () -> Unit,
    onResetHistory: () -> Unit,
    onConsumeMessage: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettings by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }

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
                    Column {
                        Text("UpdateContacts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "WhatsApp (Root) · Telegram próximamente",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recargar")
                    }
                    IconButton(onClick = { showLogs = true }) {
                        Icon(Icons.Default.Terminal, contentDescription = "Logs y diagnóstico")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Ajustes")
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
            // Compact status badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    icon = Icons.Default.Contacts,
                    label = if (state.hasContactsPermission) "Contactos OK" else "Permiso contactos",
                    active = state.hasContactsPermission,
                    onClick = onRequestContactsPermission
                )
                StatusPill(
                    icon = Icons.Default.Security,
                    label = when (state.hasRootAccess) {
                        true -> "Root OK"
                        false -> "Sin Root"
                        null -> "Comprobando root..."
                    },
                    active = state.hasRootAccess == true,
                    onClick = onCheckRoot
                )
                StatusPill(
                    icon = Icons.Default.AccessibilityNew,
                    label = when {
                        state.isAccessibilityEnabled -> "Accesibilidad OK"
                        state.isAccessibilityEnabledInSettings -> "Conectando accesibilidad..."
                        else -> "Activar accesibilidad"
                    },
                    active = state.isAccessibilityEnabled,
                    onClick = onOpenAccessibilitySettings
                )
            }

            // WhatsApp package selector if both standard & Business exist
            if (state.installedWhatsApps.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.installedWhatsApps.forEach { pkg ->
                        FilterChip(
                            selected = state.settings.targetPackage == pkg.packageName,
                            onClick = { onUpdateSettings { it.copy(targetPackage = pkg.packageName) } },
                            label = { Text(pkg.displayName) }
                        )
                    }
                }
            }

            // Main action buttons
            val isAutomating = state.automation.state == AutomationState.RUNNING ||
                state.automation.state == AutomationState.PAUSED
            val missingHdRequirements = remember(
                state.hasContactsPermission,
                state.hasRootAccess,
                state.isAccessibilityEnabled
            ) {
                buildList {
                    if (!state.hasContactsPermission) add("Contactos")
                    if (state.hasRootAccess != true) add("Root")
                    if (!state.isAccessibilityEnabled) add("Accesibilidad")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanCache,
                    enabled = !state.isScanningCache && state.hasContactsPermission,
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isScanningCache) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Escanear caché", maxLines = 1)
                }

                Button(
                    onClick = {
                        if (!state.hasContactsPermission) {
                            onRequestContactsPermission()
                        } else {
                            onStartHd()
                        }
                    },
                    enabled = !isAutomating,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Descargar HD", maxLines = 1)
                }
            }

            if (missingHdRequirements.isNotEmpty() && !isAutomating) {
                Text(
                    text = "Para Descargar HD falta activar: ${missingHdRequirements.joinToString(", ")} (pulsa el botón para abrirlo)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // Live HD automation banner
            if (state.automation.state != AutomationState.IDLE) {
                AutomationBanner(
                    state = state,
                    onTogglePause = onTogglePause,
                    onStop = onStopHd
                )
            }

            // Search + filter row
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContactFilter.entries.forEach { chip ->
                    FilterChip(
                        selected = state.filter == chip,
                        onClick = { onFilterChange(chip) },
                        label = { Text(chip.label) }
                    )
                }
            }

            // Always-visible "Seleccionar todos" bar
            if (filteredItems.isNotEmpty() || totalSelectedCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable(enabled = filteredItems.isNotEmpty()) {
                            onSelectAllVisible(filteredItems)
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = allVisibleSelected,
                        onCheckedChange = { onSelectAllVisible(filteredItems) },
                        enabled = filteredItems.isNotEmpty()
                    )
                    Text(
                        text = if (allVisibleSelected) {
                            "Deseleccionar todos (${filteredItems.size})"
                        } else {
                            "Seleccionar todos (${filteredItems.size})"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (totalSelectedCount > 0) {
                        Text(
                            text = "$totalSelectedCount sel.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Limpiar selección",
                                modifier = Modifier.size(16.dp)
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
                            "Cambia el filtro o pulsa Escanear caché / Descargar HD."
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
                                onToggleSelect = { onToggleSelect(item.contact.id) }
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
            onUpdateSettings = onUpdateSettings,
            onResetHistory = onResetHistory,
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

    if (state.showAccessibilityGuide) {
        AlertDialog(
            onDismissRequest = onDismissAccessibilityGuide,
            title = { Text("Activa el servicio de accesibilidad") },
            text = {
                Text(
                    "Para abrir cada contacto en WhatsApp y cargar su foto en HD, activa:\n\n" +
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
private fun StatusPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val container = if (active) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val content = if (active) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (active) Icons.Default.CheckCircle else icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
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
    onToggleSelect: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleSelect),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = item.isSelected,
                onCheckedChange = { onToggleSelect() }
            )

            AvatarThumbnail(
                key = item.contact.currentPhotoUri,
                isLocalFile = false,
                fallbackInitial = item.contact.displayName.firstOrNull()?.uppercase() ?: "?"
            )

            if (item.candidate != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                AvatarThumbnail(
                    key = item.candidate.localFilePath,
                    isLocalFile = true,
                    fallbackInitial = "W"
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.contact.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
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
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.candidate != null) {
                        val badgeColor = if (item.candidate.source == PhotoSource.WHATSAPP_HD) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                        SmallBadge(
                            text = "${item.candidate.source.label} · ${item.candidate.resolutionLabel}",
                            color = badgeColor
                        )
                    } else if (!item.contact.hasPhoto) {
                        SmallBadge(
                            text = "Sin foto",
                            color = MaterialTheme.colorScheme.outline
                        )
                    }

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
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallBadge(text: String, color: androidx.compose.ui.graphics.Color) {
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
    fallbackInitial: String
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
            .size(46.dp)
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
    onUpdateSettings: ((SyncSettings) -> SyncSettings) -> Unit,
    onResetHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Ajustes de actualización", style = MaterialTheme.typography.titleLarge)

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
                        "Abrir perfiles seguidos de forma automática puede activar límites de WhatsApp. Usa lotes pequeños y pausas entre contactos.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            SettingSwitchRow(
                title = "Solo contactos sin foto",
                subtitle = "No sobrescribir contactos que ya tienen imagen",
                checked = settings.onlyWithoutPhoto,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(onlyWithoutPhoto = checked) } }
            )

            SettingSwitchRow(
                title = "Aplicar automáticamente en modo HD",
                subtitle = "Guarda cada foto en el contacto al instante tras descargarla",
                checked = settings.autoApplyOnHdCapture,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(autoApplyOnHdCapture = checked) } }
            )

            SettingSwitchRow(
                title = "Omitir contactos ya procesados",
                subtitle = "Historial actual: $processedCount contactos",
                checked = settings.skipAlreadyProcessed,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(skipAlreadyProcessed = checked) } }
            )

            if (processedCount > 0) {
                OutlinedButton(onClick = onResetHistory) {
                    Text("Reiniciar historial")
                }
            }

            Column {
                Text(
                    "Pausa aleatoria: ${settings.delayMinSeconds}s – ${settings.delayMaxSeconds}s",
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

            Text("Tamaño máximo de lote", style = MaterialTheme.typography.bodyMedium)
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
