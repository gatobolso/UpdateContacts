package com.gatobolso.updatecontacts.ui

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gatobolso.updatecontacts.automation.AutomationBus
import com.gatobolso.updatecontacts.automation.ProcessedContactsStore
import com.gatobolso.updatecontacts.automation.SyncForegroundService
import com.gatobolso.updatecontacts.automation.WhatsAppAccessibilityService
import com.gatobolso.updatecontacts.data.ContactsRepository
import com.gatobolso.updatecontacts.data.RootShellHelper
import com.gatobolso.updatecontacts.data.WhatsAppRootScanner
import com.gatobolso.updatecontacts.model.AutomationSnapshot
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.ContactFilter
import com.gatobolso.updatecontacts.model.ContactMatchItem
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.SyncSettings
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class MainUiState(
    val hasContactsPermission: Boolean = false,
    val hasRootAccess: Boolean? = null,
    val isAccessibilityEnabled: Boolean = false,
    val isAccessibilityEnabledInSettings: Boolean = false,
    val showAccessibilityGuide: Boolean = false,
    val installedWhatsApps: List<WhatsAppPackageInfo> = emptyList(),
    val contacts: List<ContactEntry> = emptyList(),
    val items: List<ContactMatchItem> = emptyList(),
    val filter: ContactFilter = ContactFilter.ALL,
    val searchQuery: String = "",
    val settings: SyncSettings = SyncSettings(),
    val isLoadingContacts: Boolean = false,
    val isScanningCache: Boolean = false,
    val isApplyingBatch: Boolean = false,
    val isCheckingDiagnostics: Boolean = false,
    val applyProgress: Pair<Int, Int>? = null,
    val automation: AutomationSnapshot = AutomationSnapshot(),
    val processedCountHistory: Int = 0,
    val message: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val contactsRepo = ContactsRepository(application)
    private val scanner = WhatsAppRootScanner(application)
    private val processedStore = ProcessedContactsStore(application)

    private val cachedCandidates = mutableMapOf<Long, PhotoCandidate>()
    private val selectedIds = mutableSetOf<Long>()
    private val localStatuses = mutableMapOf<Long, Pair<MatchStatus, String?>>()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        val installed = RootShellHelper.detectInstalledWhatsAppPackages(application)
        val initialPkg = installed.firstOrNull()?.packageName ?: WhatsAppPackageInfo.STANDARD.packageName
        _uiState.update {
            it.copy(
                installedWhatsApps = installed,
                settings = it.settings.copy(targetPackage = initialPkg),
                processedCountHistory = processedStore.getProcessedIds().size
            )
        }

        viewModelScope.launch {
            WhatsAppAccessibilityService.isConnected.collect { connected ->
                _uiState.update { it.copy(isAccessibilityEnabled = connected) }
            }
        }

        var lastCompletionVersion = 0
        viewModelScope.launch {
            AutomationBus.snapshot.collect { snap ->
                _uiState.update { state ->
                    val mergedItems = buildItems(
                        contacts = state.contacts,
                        hdCandidates = snap.capturedCandidates,
                        hdStatuses = snap.statusOverrides
                    )
                    state.copy(
                        automation = snap,
                        items = mergedItems,
                        processedCountHistory = processedStore.getProcessedIds().size
                    )
                }
                if (snap.completionVersion > lastCompletionVersion) {
                    lastCompletionVersion = snap.completionVersion
                    // Re-scan WhatsApp cache automatically so every photo WhatsApp just loaded is picked up
                    scanWhatsAppCache()
                }
            }
        }

        refreshEnvironment()
    }

    fun refreshEnvironment() {
        val app = getApplication<Application>()
        val hasRead = ContextCompat.checkSelfPermission(
            app, android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val hasWrite = ContextCompat.checkSelfPermission(
            app, android.Manifest.permission.WRITE_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val hasContacts = hasRead && hasWrite
        val installed = RootShellHelper.detectInstalledWhatsAppPackages(app)
        val accInSettings = isAccessibilityServiceEnabledInSettings(app)

        _uiState.update {
            it.copy(
                hasContactsPermission = hasContacts,
                installedWhatsApps = installed,
                isAccessibilityEnabled = WhatsAppAccessibilityService.isConnected.value,
                isAccessibilityEnabledInSettings = accInSettings,
                processedCountHistory = processedStore.getProcessedIds().size
            )
        }

        if (hasContacts) {
            loadContacts()
        }
        checkRoot()
    }

    private fun isAccessibilityServiceEnabledInSettings(app: Application): Boolean {
        val enabled = Settings.Secure.getString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(app, WhatsAppAccessibilityService::class.java)
        return enabled.split(':').any { token ->
            token.equals(expected.flattenToString(), ignoreCase = true) ||
                token.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }

    fun onContactsPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasContactsPermission = granted) }
        if (granted) {
            loadContacts()
        } else {
            showMessage("Se necesitan permisos de lectura y escritura de contactos.")
        }
    }

    fun checkRoot() {
        viewModelScope.launch {
            val granted = RootShellHelper.checkRootAccess()
            _uiState.update { it.copy(hasRootAccess = granted) }
            if (granted) {
                AutomationBus.appendLog("Acceso root confirmado.")
            } else {
                AutomationBus.appendLog("Acceso root no disponible o denegado.")
            }
        }
    }

    fun loadContacts() {
        if (!_uiState.value.hasContactsPermission) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingContacts = true) }
            val pkg = currentWhatsAppPackage()
            val list = runCatching { contactsRepo.loadContacts(pkg) }
                .onFailure { showMessage("Error cargando contactos: ${it.message}") }
                .getOrDefault(emptyList())

            _uiState.update { state ->
                state.copy(
                    contacts = list,
                    isLoadingContacts = false,
                    items = buildItems(
                        contacts = list,
                        hdCandidates = state.automation.capturedCandidates,
                        hdStatuses = state.automation.statusOverrides
                    )
                )
            }
        }
    }

    fun scanWhatsAppCache() {
        val state = _uiState.value
        if (!state.hasContactsPermission) {
            showMessage("Concede primero permiso de contactos.")
            return
        }
        if (state.isScanningCache) return

        viewModelScope.launch {
            _uiState.update { it.copy(isScanningCache = true) }
            val hasRoot = RootShellHelper.checkRootAccess()
            _uiState.update { it.copy(hasRootAccess = hasRoot) }
            if (!hasRoot) {
                _uiState.update { it.copy(isScanningCache = false) }
                showMessage("No hay acceso root para leer la caché de WhatsApp.")
                return@launch
            }

            val found = scanner.scanCachedAvatars(
                contacts = state.contacts,
                packageName = state.settings.targetPackage,
                onLog = { AutomationBus.appendLog(it) }
            )

            cachedCandidates.clear()
            cachedCandidates.putAll(found)

            // Auto-select found matches according to onlyWithoutPhoto setting
            for ((contactId, _) in found) {
                val contact = state.contacts.firstOrNull { it.id == contactId } ?: continue
                if (!state.settings.onlyWithoutPhoto || !contact.hasPhoto) {
                    selectedIds.add(contactId)
                }
            }

            _uiState.update { current ->
                current.copy(
                    isScanningCache = false,
                    items = buildItems(
                        contacts = current.contacts,
                        hdCandidates = current.automation.capturedCandidates,
                        hdStatuses = current.automation.statusOverrides
                    ),
                    filter = if (found.isNotEmpty()) ContactFilter.WITH_MATCH else current.filter
                )
            }

            if (found.isEmpty()) {
                showMessage("No se encontraron fotos en caché. Prueba el modo Descargar HD o revisa el diagnóstico.")
            } else {
                showMessage("Encontradas ${found.size} fotos en la caché de WhatsApp.")
            }
        }
    }

    fun startHdAutomation() {
        val state = _uiState.value
        if (state.automation.state == AutomationState.RUNNING ||
            state.automation.state == AutomationState.PAUSED
        ) {
            return
        }
        if (!state.hasContactsPermission) {
            showMessage("Concede permiso de contactos antes de empezar.")
            return
        }
        if (state.hasRootAccess != true) {
            checkRoot()
            showMessage("Falta acceso Root: actívalo para UpdateContacts en KernelSU Next / Magisk.")
            return
        }
        if (!state.isAccessibilityEnabled) {
            _uiState.update { it.copy(showAccessibilityGuide = true) }
            return
        }
        if (state.installedWhatsApps.none { it.packageName == state.settings.targetPackage }) {
            showMessage("WhatsApp no está instalado en este dispositivo.")
            return
        }

        val processedIds = if (state.settings.skipAlreadyProcessed) {
            processedStore.getProcessedIds()
        } else {
            emptySet()
        }

        // If the user explicitly selected contacts, prioritize those; otherwise pick WhatsApp contacts first
        val explicitSelection = state.contacts.filter { it.id in selectedIds }
        val pool = if (explicitSelection.isNotEmpty()) {
            explicitSelection
        } else {
            val eligible = state.contacts.filter { contact ->
                (!state.settings.onlyWithoutPhoto || !contact.hasPhoto) &&
                    contact.id !in processedIds
            }
            val waOnly = eligible.filter { it.whatsappDataId != null || it.whatsappJid != null }
            waOnly.ifEmpty { eligible }
        }

        val queue = if (state.settings.batchSize > 0) {
            pool.take(state.settings.batchSize)
        } else {
            pool
        }

        if (queue.isEmpty()) {
            showMessage("No hay contactos pendientes para este lote.")
            return
        }

        if (pool.size > queue.size) {
            showMessage("Procesando lote de ${queue.size} de ${pool.size} contactos (límite en Ajustes).")
        }

        AutomationBus.prepareStart(queue, state.settings)
        SyncForegroundService.start(getApplication())
    }

    fun togglePauseAutomation() {
        AutomationBus.togglePause()
    }

    fun stopAutomation() {
        SyncForegroundService.stop(getApplication())
    }

    fun applySelectedPhotos() {
        val state = _uiState.value
        if (state.isApplyingBatch) return

        val targets = state.items.filter {
            it.isSelected && it.candidate != null && it.contact.writableRawContactId != null
        }
        if (targets.isEmpty()) {
            showMessage("Selecciona al menos un contacto con foto nueva.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isApplyingBatch = true, applyProgress = 0 to targets.size)
            }
            var updated = 0
            var failed = 0

            targets.forEachIndexed { index, item ->
                val rawId = item.contact.writableRawContactId ?: return@forEachIndexed
                val file = File(item.candidate!!.localFilePath)
                val res = contactsRepo.applyContactPhoto(rawId, file)
                if (res.isSuccess) {
                    updated++
                    localStatuses[item.contact.id] = MatchStatus.UPDATED to null
                    selectedIds.remove(item.contact.id)
                } else {
                    failed++
                    localStatuses[item.contact.id] = MatchStatus.ERROR to res.exceptionOrNull()?.message
                }
                _uiState.update {
                    it.copy(
                        applyProgress = (index + 1) to targets.size,
                        items = buildItems(
                            contacts = it.contacts,
                            hdCandidates = it.automation.capturedCandidates,
                            hdStatuses = it.automation.statusOverrides
                        )
                    )
                }
            }

            AutomationBus.appendLog("Actualización por lotes: $updated actualizados, $failed errores.")
            _uiState.update {
                it.copy(isApplyingBatch = false, applyProgress = null)
            }
            loadContacts()
            showMessage(
                if (failed == 0) "$updated contactos actualizados."
                else "$updated actualizados, $failed con error."
            )
        }
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingDiagnostics = true) }
            val hasRoot = RootShellHelper.checkRootAccess()
            _uiState.update { it.copy(hasRootAccess = hasRoot) }
            if (!hasRoot) {
                AutomationBus.appendLog("Diagnóstico: acceso root denegado.")
            } else {
                val pkg = _uiState.value.settings.targetPackage
                AutomationBus.appendLog("=== Diagnóstico rutas $pkg ===")
                val lines = scanner.diagnosticSummary(pkg)
                lines.forEach { AutomationBus.appendLog(it) }
            }
            _uiState.update { it.copy(isCheckingDiagnostics = false) }
        }
    }

    fun toggleContactSelection(contactId: Long) {
        if (!selectedIds.add(contactId)) {
            selectedIds.remove(contactId)
        }
        _uiState.update { state ->
            state.copy(
                items = buildItems(
                    contacts = state.contacts,
                    hdCandidates = state.automation.capturedCandidates,
                    hdStatuses = state.automation.statusOverrides
                )
            )
        }
    }

    fun selectAllVisible(visibleItems: List<ContactMatchItem>) {
        val allSelected = visibleItems.isNotEmpty() && visibleItems.all { it.isSelected }
        if (allSelected) {
            visibleItems.forEach { selectedIds.remove(it.contact.id) }
        } else {
            visibleItems.forEach { selectedIds.add(it.contact.id) }
        }
        _uiState.update { state ->
            state.copy(
                items = buildItems(
                    contacts = state.contacts,
                    hdCandidates = state.automation.capturedCandidates,
                    hdStatuses = state.automation.statusOverrides
                )
            )
        }
    }

    fun clearSelection() {
        selectedIds.clear()
        _uiState.update { state ->
            state.copy(
                items = buildItems(
                    contacts = state.contacts,
                    hdCandidates = state.automation.capturedCandidates,
                    hdStatuses = state.automation.statusOverrides
                )
            )
        }
    }

    fun dismissAccessibilityGuide() {
        _uiState.update { it.copy(showAccessibilityGuide = false) }
    }

    fun updateFilter(filter: ContactFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateSettings(transform: (SyncSettings) -> SyncSettings) {
        val oldPkg = _uiState.value.settings.targetPackage
        _uiState.update { it.copy(settings = transform(it.settings)) }
        val newPkg = _uiState.value.settings.targetPackage
        if (oldPkg != newPkg && _uiState.value.hasContactsPermission) {
            loadContacts()
        }
    }

    fun resetProcessedHistory() {
        processedStore.clearAll()
        _uiState.update { it.copy(processedCountHistory = 0) }
        showMessage("Historial de contactos procesados reiniciado.")
    }

    fun clearLogs() {
        AutomationBus.clearLogs()
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun showMessage(msg: String) {
        _uiState.update { it.copy(message = msg) }
    }

    private fun currentWhatsAppPackage(): WhatsAppPackageInfo {
        val target = _uiState.value.settings.targetPackage
        return WhatsAppPackageInfo.ALL.firstOrNull { it.packageName == target }
            ?: WhatsAppPackageInfo.STANDARD
    }

    private fun buildItems(
        contacts: List<ContactEntry>,
        hdCandidates: Map<Long, PhotoCandidate>,
        hdStatuses: Map<Long, Pair<MatchStatus, String?>>
    ): List<ContactMatchItem> {
        return contacts.map { contact ->
            val hd = hdCandidates[contact.id]
            val cached = cachedCandidates[contact.id]
            // Prefer HD capture over cached thumbnail when available
            val bestCandidate = when {
                hd != null && cached != null -> {
                    val hdPixels = hd.width.toLong() * hd.height.toLong()
                    val cachePixels = cached.width.toLong() * cached.height.toLong()
                    if (hdPixels >= cachePixels) hd else cached
                }
                hd != null -> hd
                else -> cached
            }

            val overrideStatus = hdStatuses[contact.id] ?: localStatuses[contact.id]
            val status = overrideStatus?.first
                ?: if (bestCandidate != null) MatchStatus.READY else MatchStatus.PENDING

            ContactMatchItem(
                contact = contact,
                candidate = bestCandidate,
                isSelected = contact.id in selectedIds,
                status = status,
                errorMessage = overrideStatus?.second
            )
        }
    }
}
