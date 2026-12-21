package com.gatobolso.updatecontacts.automation

import com.gatobolso.updatecontacts.model.AutomationSnapshot
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.SyncSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AutomationBus {

    private val _snapshot = MutableStateFlow(AutomationSnapshot())
    val snapshot: StateFlow<AutomationSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var pendingQueue: List<ContactEntry> = emptyList()

    @Volatile
    var pendingSettings: SyncSettings = SyncSettings()

    @Volatile
    var stopRequested: Boolean = false

    @Volatile
    var paused: Boolean = false

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun prepareStart(queue: List<ContactEntry>, settings: SyncSettings) {
        pendingQueue = queue
        pendingSettings = settings
        stopRequested = false
        paused = false
        _snapshot.update { current ->
            current.copy(
                state = AutomationState.RUNNING,
                processedCount = 0,
                totalCount = queue.size,
                foundCount = 0,
                updatedCount = 0,
                skippedCount = 0,
                currentContactName = "",
                currentStep = "Preparando sesión...",
                statusOverrides = current.statusOverrides.toMutableMap()
            )
        }
    }

    fun requestStop() {
        stopRequested = true
        paused = false
        appendLog("Detención solicitada por el usuario.")
    }

    fun togglePause() {
        if (_snapshot.value.state == AutomationState.RUNNING) {
            paused = true
            _snapshot.update { it.copy(state = AutomationState.PAUSED, currentStep = "En pausa") }
            appendLog("Sesión pausada.")
        } else if (_snapshot.value.state == AutomationState.PAUSED) {
            paused = false
            _snapshot.update { it.copy(state = AutomationState.RUNNING, currentStep = "Reanudando...") }
            appendLog("Sesión reanudada.")
        }
    }

    fun updateStep(contactName: String, step: String, processedCount: Int? = null) {
        _snapshot.update {
            it.copy(
                currentContactName = contactName,
                currentStep = step,
                processedCount = processedCount ?: it.processedCount
            )
        }
    }

    fun markContactStatus(contactId: Long, status: MatchStatus, errorMessage: String? = null) {
        _snapshot.update { current ->
            val updatedMap = current.statusOverrides.toMutableMap()
            updatedMap[contactId] = status to errorMessage
            current.copy(statusOverrides = updatedMap)
        }
    }

    fun recordCandidate(
        contactId: Long,
        candidate: PhotoCandidate,
        autoUpdated: Boolean
    ) {
        _snapshot.update { current ->
            val newCandidates = current.capturedCandidates.toMutableMap()
            newCandidates[contactId] = candidate
            val newStatuses = current.statusOverrides.toMutableMap()
            newStatuses[contactId] = (if (autoUpdated) MatchStatus.UPDATED else MatchStatus.READY) to null
            current.copy(
                foundCount = current.foundCount + 1,
                updatedCount = current.updatedCount + if (autoUpdated) 1 else 0,
                capturedCandidates = newCandidates,
                statusOverrides = newStatuses
            )
        }
    }

    fun incrementSkipped(contactId: Long, status: MatchStatus = MatchStatus.SKIPPED_NO_PHOTO, reason: String? = null) {
        _snapshot.update { current ->
            val newStatuses = current.statusOverrides.toMutableMap()
            newStatuses[contactId] = status to reason
            current.copy(
                skippedCount = current.skippedCount + 1,
                statusOverrides = newStatuses
            )
        }
    }

    fun finish(state: AutomationState, processedCount: Int, summary: String) {
        stopRequested = false
        paused = false
        _snapshot.update {
            it.copy(
                state = state,
                processedCount = processedCount,
                currentStep = summary,
                completionVersion = it.completionVersion + 1
            )
        }
        appendLog(summary)
    }

    fun appendLog(message: String) {
        val entry = "[${timeFormat.format(Date())}] $message"
        _snapshot.update { current ->
            val next = (current.logs + entry).takeLast(120)
            current.copy(logs = next)
        }
    }

    fun clearLogs() {
        _snapshot.update { it.copy(logs = emptyList()) }
    }
}
