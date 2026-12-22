package com.gatobolso.updatecontacts.model

enum class PhotoSource(val label: String) {
    WHATSAPP_CACHE("Caché WA"),
    WHATSAPP_HD("HD WA"),
    TELEGRAM("Telegram")
}

enum class MatchStatus {
    PENDING,
    FETCHING_HD,
    READY,
    UPDATED,
    SKIPPED_NO_PHOTO,
    ERROR
}

enum class AutomationState {
    IDLE,
    RUNNING,
    PAUSED,
    COMPLETED,
    CANCELLED
}

enum class ContactFilter(val label: String) {
    ALL("Todos"),
    WITHOUT_PHOTO("Sin foto"),
    WITH_MATCH("Con foto nueva"),
    DIFFERENT_PHOTO("Foto distinta"),
    UPDATED("Actualizados")
}

data class WhatsAppPackageInfo(
    val packageName: String,
    val displayName: String,
    val profileMimeType: String
) {
    companion object {
        val STANDARD = WhatsAppPackageInfo(
            packageName = "com.whatsapp",
            displayName = "WhatsApp",
            profileMimeType = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
        )
        val BUSINESS = WhatsAppPackageInfo(
            packageName = "com.whatsapp.w4b",
            displayName = "WhatsApp Business",
            profileMimeType = "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile"
        )
        val ALL = listOf(STANDARD, BUSINESS)
    }
}

data class ContactEntry(
    val id: Long,
    val writableRawContactId: Long?,
    val lookupKey: String,
    val displayName: String,
    val phoneNumbers: List<String>,
    val normalizedPhones: Set<String>,
    val suffixKeys: Set<String>,
    val hasPhoto: Boolean,
    val currentPhotoUri: String?,
    val whatsappDataId: Long? = null,
    val whatsappJid: String? = null
)

data class PhotoCandidate(
    val contactId: Long,
    val source: PhotoSource,
    val localFilePath: String,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val matchedKey: String,
    val contentHash: String = "",
    val remoteId: String = "",
    val remoteModifiedEpochSec: Long = 0L,
    val savedAtEpochMs: Long = 0L
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "${fileSizeBytes / 1024} KB"
}

data class ContactMatchItem(
    val contact: ContactEntry,
    val candidate: PhotoCandidate? = null,
    val whatsappCandidate: PhotoCandidate? = null,
    val telegramCandidate: PhotoCandidate? = null,
    val availableCandidates: List<PhotoCandidate> = emptyList(),
    val whatsappMatchesCurrent: Boolean = false,
    val telegramMatchesCurrent: Boolean = false,
    val candidateMatchesCurrent: Boolean = false,
    val isSelected: Boolean = false,
    val status: MatchStatus = MatchStatus.PENDING,
    val errorMessage: String? = null
)

data class SyncSettings(
    val targetPackage: String = WhatsAppPackageInfo.STANDARD.packageName,
    val onlyWithoutPhoto: Boolean = true,
    val autoApplyOnHdCapture: Boolean = false,
    val delayMinSeconds: Int = 3,
    val delayMaxSeconds: Int = 6,
    val batchSize: Int = 15,
    val hdWaitTimeoutSeconds: Int = 6,
    val skipAlreadyProcessed: Boolean = true
)

data class RemoteFileSnapshot(
    val path: String,
    val sizeBytes: Long,
    val modifiedEpochSec: Long
)

data class AutomationSnapshot(
    val state: AutomationState = AutomationState.IDLE,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val foundCount: Int = 0,
    val updatedCount: Int = 0,
    val skippedCount: Int = 0,
    val currentContactName: String = "",
    val currentStep: String = "",
    val capturedCandidates: Map<Long, PhotoCandidate> = emptyMap(),
    val statusOverrides: Map<Long, Pair<MatchStatus, String?>> = emptyMap(),
    val logs: List<String> = emptyList(),
    val completionVersion: Int = 0
)
