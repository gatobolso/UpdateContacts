package com.gatobolso.updatecontacts.ui

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gatobolso.updatecontacts.automation.AutomationBus
import com.gatobolso.updatecontacts.automation.ProcessedContactsStore
import com.gatobolso.updatecontacts.automation.SyncForegroundService
import com.gatobolso.updatecontacts.automation.WhatsAppAccessibilityService
import com.gatobolso.updatecontacts.data.AppliedPhotoRecord
import com.gatobolso.updatecontacts.data.ContactsRepository
import com.gatobolso.updatecontacts.data.ImageSimilarityHelper
import com.gatobolso.updatecontacts.data.RootShellHelper
import com.gatobolso.updatecontacts.data.SavedPhotosStore
import com.gatobolso.updatecontacts.data.WhatsAppRootScanner
import com.gatobolso.updatecontacts.data.telegram.TelegramAuthState
import com.gatobolso.updatecontacts.data.telegram.TelegramManager
import com.gatobolso.updatecontacts.model.AutomationSnapshot
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.ContactFilter
import com.gatobolso.updatecontacts.model.ContactMatchItem
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.PhotoSource
import com.gatobolso.updatecontacts.model.SyncSettings
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class MainUiState(
    val hasContactsPermission: Boolean = false,
    val hasRootAccess: Boolean? = null,
    val isAccessibilityEnabled: Boolean = false,
    val isAccessibilityEnabledInSettings: Boolean = false,
    val showAccessibilityGuide: Boolean = false,
    val telegramAuthState: TelegramAuthState = TelegramAuthState.NeedsCredentials,
    val telegramSavedApiId: String = "",
    val telegramSavedApiHash: String = "",
    val isScanningTelegram: Boolean = false,
    val telegramScanProgress: Pair<Int, Int>? = null,
    val telegramActionLoading: Boolean = false,
    val telegramError: String? = null,
    val showTelegramDialog: Boolean = false,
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
    val savedPhotosCount: Int = 0,
    val message: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val contactsRepo = ContactsRepository(application)
    private val scanner = WhatsAppRootScanner(application)
    private val processedStore = ProcessedContactsStore(application)
    private val savedPhotosStore = SavedPhotosStore(application)
    private val telegramManager = TelegramManager(application)

    private val cachedCandidates = mutableMapOf<Long, PhotoCandidate>()
    private val persistedHdCandidates = mutableMapOf<Long, PhotoCandidate>()
    private val telegramCandidates = mutableMapOf<Long, PhotoCandidate>()
    private val appliedRecords = mutableMapOf<Long, AppliedPhotoRecord>()
    private val currentPhotoDHashCache = mutableMapOf<Long, Pair<String, Long>>()
    private val candidateDHashCache = mutableMapOf<String, Long>()
    private val preferredSourceByContact = mutableMapOf<Long, PhotoSource>()
    private val selectedIds = mutableSetOf<Long>()
    private val localStatuses = mutableMapOf<Long, Pair<MatchStatus, String?>>()
    private var autoCacheScanDone = false

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        val installed = RootShellHelper.detectInstalledWhatsAppPackages(application)
        val initialPkg = installed.firstOrNull()?.packageName ?: WhatsAppPackageInfo.STANDARD.packageName
        val savedCreds = telegramManager.savedCredentials

        _uiState.update {
            it.copy(
                installedWhatsApps = installed,
                settings = it.settings.copy(targetPackage = initialPkg),
                processedCountHistory = processedStore.getProcessedIds().size,
                telegramSavedApiId = savedCreds?.apiId?.toString().orEmpty(),
                telegramSavedApiHash = savedCreds?.apiHash.orEmpty()
            )
        }

        viewModelScope.launch {
            WhatsAppAccessibilityService.isConnected.collect { connected ->
                _uiState.update { it.copy(isAccessibilityEnabled = connected) }
            }
        }

        viewModelScope.launch {
            telegramManager.authState.collect { tgState ->
                _uiState.update {
                    it.copy(
                        telegramAuthState = tgState,
                        telegramActionLoading = false,
                        telegramError = if (tgState is TelegramAuthState.Error) tgState.message else null
                    )
                }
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
                    if (_uiState.value.hasRootAccess == true) {
                        // Re-scan WhatsApp cache automatically so every photo WhatsApp just loaded is picked up
                        scanWhatsAppCache()
                    } else {
                        // Refresh persisted captures & duplicate detection hashes without showing a root error
                        loadSavedPhotos()
                    }
                }
            }
        }

        loadSavedPhotos()
        refreshEnvironment()
        telegramManager.startIfConfigured()
    }

    private fun loadSavedPhotos() {
        viewModelScope.launch {
            val grouped = savedPhotosStore.loadAll()
            val applied = savedPhotosStore.loadAppliedRecords()
            cachedCandidates.clear()
            grouped[PhotoSource.WHATSAPP_CACHE]?.let { cachedCandidates.putAll(it) }
            persistedHdCandidates.clear()
            grouped[PhotoSource.WHATSAPP_HD]?.let { persistedHdCandidates.putAll(it) }
            telegramCandidates.clear()
            grouped[PhotoSource.TELEGRAM]?.let { telegramCandidates.putAll(it) }
            appliedRecords.clear()
            appliedRecords.putAll(applied)

            val currentContacts = _uiState.value.contacts
            if (currentContacts.isNotEmpty()) {
                recomputePhotoHashes(currentContacts)
            }

            val total = savedPhotosStore.count()
            _uiState.update { state ->
                state.copy(
                    savedPhotosCount = total,
                    items = buildItems(
                        contacts = state.contacts,
                        hdCandidates = state.automation.capturedCandidates,
                        hdStatuses = state.automation.statusOverrides
                    )
                )
            }
            if (total > 0) {
                AutomationBus.appendLog("Fotos recuperadas del almacenamiento local: $total")
            }
        }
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
            autoCacheScanDone = false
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
            autoCacheScanDone = false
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
                if (_uiState.value.hasContactsPermission &&
                    _uiState.value.contacts.isNotEmpty() &&
                    !autoCacheScanDone
                ) {
                    autoCacheScanDone = true
                    scanWhatsAppCache(silent = true)
                }
            } else {
                AutomationBus.appendLog("Acceso root no disponible o denegado.")
            }
        }
    }

    private suspend fun waitForAccessibilityConnection(timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (WhatsAppAccessibilityService.isConnected.value) return true
            delay(150L)
        }
        return WhatsAppAccessibilityService.isConnected.value
    }

    fun loadContacts() {
        if (!_uiState.value.hasContactsPermission) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingContacts = true) }
            val pkg = currentWhatsAppPackage()
            val list = runCatching { contactsRepo.loadContacts(pkg) }
                .onFailure { showMessage("Error cargando contactos: ${it.message}") }
                .getOrDefault(emptyList())

            recomputePhotoHashes(list)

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

            if (list.isNotEmpty() && _uiState.value.hasRootAccess == true && !autoCacheScanDone) {
                autoCacheScanDone = true
                scanWhatsAppCache(silent = true)
            }
        }
    }

    fun scanWhatsAppCache(silent: Boolean = false) {
        val state = _uiState.value
        if (!state.hasContactsPermission) {
            if (!silent) showMessage("Concede primero permiso de contactos.")
            return
        }
        if (state.isScanningCache) return

        viewModelScope.launch {
            _uiState.update { it.copy(isScanningCache = true) }
            val hasRoot = RootShellHelper.checkRootAccess()
            _uiState.update { it.copy(hasRootAccess = hasRoot) }
            if (!hasRoot) {
                _uiState.update { it.copy(isScanningCache = false) }
                if (!silent) showMessage("No hay acceso root para leer la caché de WhatsApp.")
                return@launch
            }

            val found = scanner.scanCachedAvatars(
                contacts = state.contacts,
                packageName = state.settings.targetPackage,
                onLog = { AutomationBus.appendLog(it) }
            )

            var newCount = 0
            var updatedCount = 0

            for ((contactId, candidate) in found) {
                val res = savedPhotosStore.savePhoto(candidate, File(candidate.localFilePath))
                cachedCandidates[contactId] = res.candidate
                when {
                    res.isNew -> newCount++
                    res.isUpdated -> {
                        updatedCount++
                        localStatuses[contactId] = MatchStatus.READY to null
                    }
                }
            }

            recomputePhotoHashes(state.contacts)

            for ((contactId, _) in found) {
                val resCandidate = cachedCandidates[contactId] ?: continue
                val contact = state.contacts.firstOrNull { it.id == contactId } ?: continue
                val alreadyMatches = matchesCurrentPhoto(contact, resCandidate)
                if (!alreadyMatches && (!state.settings.onlyWithoutPhoto || !contact.hasPhoto)) {
                    selectedIds.add(contactId)
                } else if (alreadyMatches) {
                    selectedIds.remove(contactId)
                }
            }

            val totalSaved = savedPhotosStore.count()
            AutomationBus.appendLog(
                "WhatsApp caché guardadas: ${cachedCandidates.size} ($newCount nuevas, $updatedCount actualizadas)"
            )

            _uiState.update { current ->
                current.copy(
                    isScanningCache = false,
                    savedPhotosCount = totalSaved,
                    items = buildItems(
                        contacts = current.contacts,
                        hdCandidates = current.automation.capturedCandidates,
                        hdStatuses = current.automation.statusOverrides
                    ),
                    filter = if (!silent && (found.isNotEmpty() || cachedCandidates.isNotEmpty())) {
                        ContactFilter.WITH_MATCH
                    } else {
                        current.filter
                    }
                )
            }

            if (found.isEmpty()) {
                if (!silent) {
                    showMessage("No se encontraron fotos nuevas en caché. Pulsa WhatsApp o revisa el diagnóstico.")
                }
            } else if (!silent || newCount > 0 || updatedCount > 0) {
                showMessage("WhatsApp caché: ${found.size} fotos ($newCount nuevas, $updatedCount actualizadas).")
            }
        }
    }

    // region Telegram (TDLib)

    fun openTelegramDialog() {
        telegramManager.startIfConfigured()
        _uiState.update { it.copy(showTelegramDialog = true, telegramError = null) }
    }

    fun dismissTelegramDialog() {
        _uiState.update { it.copy(showTelegramDialog = false, telegramError = null) }
    }

    fun configureTelegram(apiIdRaw: String, apiHash: String) {
        val apiId = apiIdRaw.trim().toIntOrNull() ?: 0
        if (apiId <= 0 || apiHash.trim().length < 16) {
            _uiState.update {
                it.copy(telegramError = "Introduce un api_id numérico y un api_hash válidos de my.telegram.org.")
            }
            return
        }
        _uiState.update {
            it.copy(
                telegramSavedApiId = apiId.toString(),
                telegramSavedApiHash = apiHash.trim(),
                telegramActionLoading = true,
                telegramError = null
            )
        }
        telegramManager.configureAndConnect(apiId, apiHash.trim())
    }

    fun resetTelegramCredentials() {
        telegramManager.resetCredentials()
        _uiState.update {
            it.copy(
                telegramSavedApiId = "",
                telegramSavedApiHash = "",
                telegramActionLoading = false,
                telegramError = null
            )
        }
    }

    fun submitTelegramPhone(phone: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(telegramActionLoading = true, telegramError = null) }
            telegramManager.submitPhoneNumber(phone)
                .onFailure { err ->
                    _uiState.update {
                        it.copy(telegramActionLoading = false, telegramError = err.message)
                    }
                }
        }
    }

    fun submitTelegramCode(code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(telegramActionLoading = true, telegramError = null) }
            telegramManager.submitCode(code)
                .onFailure { err ->
                    _uiState.update {
                        it.copy(telegramActionLoading = false, telegramError = err.message)
                    }
                }
        }
    }

    fun submitTelegramPassword(password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(telegramActionLoading = true, telegramError = null) }
            telegramManager.submitPassword(password)
                .onFailure { err ->
                    _uiState.update {
                        it.copy(telegramActionLoading = false, telegramError = err.message)
                    }
                }
        }
    }

    fun logoutTelegram() {
        viewModelScope.launch {
            _uiState.update { it.copy(telegramActionLoading = true, telegramError = null) }
            telegramManager.logOut()
                .onFailure { err ->
                    _uiState.update {
                        it.copy(telegramActionLoading = false, telegramError = err.message)
                    }
                }
        }
    }

    fun scanTelegramPhotos() {
        val state = _uiState.value
        if (!state.hasContactsPermission) {
            showMessage("Concede primero permiso de contactos.")
            return
        }
        if (state.telegramAuthState !is TelegramAuthState.Ready) {
            openTelegramDialog()
            return
        }
        if (state.isScanningTelegram) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningTelegram = true,
                    telegramScanProgress = 0 to 0,
                    showTelegramDialog = false
                )
            }

            val result = telegramManager.fetchContactPhotos(
                contacts = state.contacts,
                existingSaved = telegramCandidates.toMap(),
                onProgress = { done, total ->
                    _uiState.update { it.copy(telegramScanProgress = done to total) }
                },
                onLog = { AutomationBus.appendLog(it) }
            )

            result.onSuccess { found ->
                var newCount = 0
                var updatedCount = 0

                for ((contactId, candidate) in found) {
                    val res = savedPhotosStore.savePhoto(candidate, File(candidate.localFilePath))
                    telegramCandidates[contactId] = res.candidate
                    when {
                        res.isNew -> newCount++
                        res.isUpdated -> {
                            updatedCount++
                            localStatuses[contactId] = MatchStatus.READY to null
                        }
                    }
                }

                recomputePhotoHashes(state.contacts)

                for ((contactId, _) in found) {
                    val resCandidate = telegramCandidates[contactId] ?: continue
                    val contact = state.contacts.firstOrNull { it.id == contactId } ?: continue
                    val alreadyMatches = matchesCurrentPhoto(contact, resCandidate)
                    if (!alreadyMatches && (!state.settings.onlyWithoutPhoto || !contact.hasPhoto)) {
                        selectedIds.add(contactId)
                    } else if (alreadyMatches) {
                        selectedIds.remove(contactId)
                    }
                }

                val totalSaved = savedPhotosStore.count()

                _uiState.update { current ->
                    current.copy(
                        isScanningTelegram = false,
                        telegramScanProgress = null,
                        savedPhotosCount = totalSaved,
                        items = buildItems(
                            contacts = current.contacts,
                            hdCandidates = current.automation.capturedCandidates,
                            hdStatuses = current.automation.statusOverrides
                        ),
                        filter = if (found.isNotEmpty() || telegramCandidates.isNotEmpty()) ContactFilter.WITH_MATCH else current.filter
                    )
                }

                if (found.isEmpty()) {
                    showMessage("No se encontraron fotos en tus contactos de Telegram.")
                } else {
                    showMessage("Telegram: ${found.size} fotos ($newCount nuevas, $updatedCount actualizadas).")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isScanningTelegram = false, telegramScanProgress = null)
                }
                AutomationBus.appendLog("Error Telegram: ${err.message}")
                showMessage("Error escaneando Telegram: ${err.message}")
            }
        }
    }

    fun selectCandidateSource(contactId: Long, source: PhotoSource) {
        preferredSourceByContact[contactId] = source
        selectedIds.add(contactId)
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

    // endregion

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
        if (state.hasRootAccess != true && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            showMessage("Sin root se requiere Android 11+ para capturar fotos de WhatsApp.")
            return
        }
        if (!state.isAccessibilityEnabled) {
            if (state.hasRootAccess == true) {
                viewModelScope.launch {
                    val app = getApplication<Application>()
                    val enabled = RootShellHelper.enableAccessibilityServiceViaRoot(
                        packageName = app.packageName,
                        serviceClassName = WhatsAppAccessibilityService::class.java.name
                    )
                    val connected = if (enabled) waitForAccessibilityConnection(timeoutMs = 2500L) else false
                    val inSettings = isAccessibilityServiceEnabledInSettings(app)
                    _uiState.update {
                        it.copy(
                            isAccessibilityEnabled = connected,
                            isAccessibilityEnabledInSettings = inSettings
                        )
                    }
                    if (connected) {
                        AutomationBus.appendLog("Servicio de accesibilidad activado automáticamente vía root.")
                        launchHdBatch(_uiState.value)
                    } else {
                        _uiState.update { it.copy(showAccessibilityGuide = true) }
                    }
                }
            } else {
                _uiState.update { it.copy(showAccessibilityGuide = true) }
            }
            return
        }

        launchHdBatch(state)
    }

    private fun launchHdBatch(state: MainUiState) {
        if (state.installedWhatsApps.none { it.packageName == state.settings.targetPackage }) {
            showMessage("WhatsApp no está instalado en este dispositivo.")
            return
        }

        val processedIds = if (state.settings.skipAlreadyProcessed) {
            processedStore.getProcessedIds()
        } else {
            emptySet()
        }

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
                val appliedCandidate = item.candidate!!
                val file = File(appliedCandidate.localFilePath)
                val res = contactsRepo.applyContactPhoto(rawId, file)
                if (res.isSuccess) {
                    updated++
                    val dHash = candidateDHashCache[appliedCandidate.localFilePath]
                        ?: ImageSimilarityHelper.computeDHashForFile(appliedCandidate.localFilePath)
                            ?.also { candidateDHashCache[appliedCandidate.localFilePath] = it }
                    appliedRecords[item.contact.id] = savedPhotosStore.recordApplied(
                        contactId = item.contact.id,
                        candidate = appliedCandidate,
                        dHash = dHash
                    )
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

    fun openAccessibilityGuide() {
        _uiState.update { it.copy(showAccessibilityGuide = true) }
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

    fun clearSavedPhotos() {
        viewModelScope.launch {
            savedPhotosStore.clearAll()
            cachedCandidates.clear()
            persistedHdCandidates.clear()
            telegramCandidates.clear()
            appliedRecords.clear()
            currentPhotoDHashCache.clear()
            candidateDHashCache.clear()
            preferredSourceByContact.clear()
            selectedIds.clear()
            _uiState.update { state ->
                state.copy(
                    savedPhotosCount = 0,
                    items = buildItems(
                        contacts = state.contacts,
                        hdCandidates = state.automation.capturedCandidates,
                        hdStatuses = state.automation.statusOverrides
                    )
                )
            }
            showMessage("Fotos guardadas localmente eliminadas.")
        }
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
            val waHd = hdCandidates[contact.id] ?: persistedHdCandidates[contact.id]
            val waCache = cachedCandidates[contact.id]
            // Prefer WhatsApp HD unless waCache clearly reflects a newer profile picture update
            val bestWhatsApp = when {
                waHd != null && waCache != null -> {
                    val cacheIsClearlyNewer = waCache.remoteModifiedEpochSec > 0L &&
                        waHd.remoteModifiedEpochSec > 0L &&
                        waCache.remoteModifiedEpochSec > waHd.remoteModifiedEpochSec + 60L &&
                        waCache.contentHash.isNotBlank() &&
                        waCache.contentHash != waHd.contentHash
                    if (cacheIsClearlyNewer) waCache else waHd
                }
                waHd != null -> waHd
                else -> waCache
            }
            val tg = telegramCandidates[contact.id]

            val available = listOfNotNull(waHd, tg, waCache)
            val preferredSource = preferredSourceByContact[contact.id]
            val bestCandidate = when (preferredSource) {
                PhotoSource.TELEGRAM -> tg
                PhotoSource.WHATSAPP_HD -> bestWhatsApp
                PhotoSource.WHATSAPP_CACHE -> waCache ?: waHd
                null -> null
            } ?: listOfNotNull(bestWhatsApp, tg).maxByOrNull { candidate ->
                val pixels = candidate.width.toLong() * candidate.height.toLong()
                val bonus = when (candidate.source) {
                    PhotoSource.WHATSAPP_HD -> 2L
                    PhotoSource.TELEGRAM -> 1L
                    PhotoSource.WHATSAPP_CACHE -> 0L
                }
                pixels * 10L + bonus
            }

            val overrideStatus = hdStatuses[contact.id] ?: localStatuses[contact.id]
            val status = overrideStatus?.first
                ?: if (bestCandidate != null) MatchStatus.READY else MatchStatus.PENDING

            val waMatches = matchesCurrentPhoto(contact, bestWhatsApp)
            val tgMatches = matchesCurrentPhoto(contact, tg)
            val bestMatches = when {
                bestCandidate == null -> false
                bestCandidate === bestWhatsApp -> waMatches
                bestCandidate === tg -> tgMatches
                else -> matchesCurrentPhoto(contact, bestCandidate)
            }

            ContactMatchItem(
                contact = contact,
                candidate = bestCandidate,
                whatsappCandidate = bestWhatsApp,
                telegramCandidate = tg,
                availableCandidates = available,
                whatsappMatchesCurrent = waMatches,
                telegramMatchesCurrent = tgMatches,
                candidateMatchesCurrent = bestMatches,
                isSelected = contact.id in selectedIds,
                status = status,
                errorMessage = overrideStatus?.second
            )
        }
    }

    private suspend fun recomputePhotoHashes(contacts: List<ContactEntry>) {
        val app = getApplication<Application>()
        val hdSnapshot = _uiState.value.automation.capturedCandidates
        val candidatePaths = mutableListOf<String>()
        val contactsToHash = mutableListOf<ContactEntry>()

        for (contact in contacts) {
            val waHd = hdSnapshot[contact.id] ?: persistedHdCandidates[contact.id]
            val waCache = cachedCandidates[contact.id]
            val tg = telegramCandidates[contact.id]
            val hasAnyCandidate = waHd != null || waCache != null || tg != null
            if (!hasAnyCandidate) continue

            if (contact.hasPhoto && !contact.currentPhotoUri.isNullOrBlank()) {
                val cached = currentPhotoDHashCache[contact.id]
                if (cached == null || cached.first != contact.currentPhotoUri) {
                    contactsToHash.add(contact)
                }
            }
            listOfNotNull(waHd, waCache, tg).forEach { cand ->
                if (!candidateDHashCache.containsKey(cand.localFilePath)) {
                    candidatePaths.add(cand.localFilePath)
                }
            }
        }

        if (contactsToHash.isEmpty() && candidatePaths.isEmpty()) return

        withContext(Dispatchers.Default) {
            for (path in candidatePaths.distinct()) {
                ImageSimilarityHelper.computeDHashForFile(path)?.let {
                    candidateDHashCache[path] = it
                }
            }
            for (contact in contactsToHash) {
                val uri = contact.currentPhotoUri ?: continue
                ImageSimilarityHelper.computeDHashForUri(app, uri)?.let {
                    currentPhotoDHashCache[contact.id] = uri to it
                }
            }
        }
    }

    private fun matchesCurrentPhoto(contact: ContactEntry, candidate: PhotoCandidate?): Boolean {
        if (candidate == null || !contact.hasPhoto) return false
        if (SavedPhotosStore.isSameAsApplied(appliedRecords[contact.id], candidate)) {
            return true
        }
        val currentHashEntry = currentPhotoDHashCache[contact.id]
        val currentHash = if (currentHashEntry != null && currentHashEntry.first == contact.currentPhotoUri) {
            currentHashEntry.second
        } else {
            null
        }
        val candHash = candidateDHashCache[candidate.localFilePath]
        return ImageSimilarityHelper.areSimilar(currentHash, candHash)
    }

    override fun onCleared() {
        super.onCleared()
        telegramManager.closeClient()
    }
}
