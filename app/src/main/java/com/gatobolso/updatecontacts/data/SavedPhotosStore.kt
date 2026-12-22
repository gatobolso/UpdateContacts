package com.gatobolso.updatecontacts.data

import android.content.Context
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.PhotoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class SaveResult(
    val candidate: PhotoCandidate,
    val isNew: Boolean,
    val isUpdated: Boolean
)

/**
 * Records the exact candidate last applied by UpdateContacts to a contact so we
 * can tell with 100% certainty whether a subsequent WhatsApp/Telegram photo is already set.
 */
data class AppliedPhotoRecord(
    val contactId: Long,
    val source: PhotoSource,
    val contentHash: String,
    val remoteId: String,
    val dHash: Long?,
    val appliedAtEpochMs: Long
)

/**
 * Persists collected WhatsApp and Telegram profile photos in app-internal storage
 * (`filesDir/saved_photos/`) with a SHA-256 + remoteId JSON index so photos survive
 * app restarts/cache cleanups and update automatically when changed in those apps.
 */
class SavedPhotosStore(private val context: Context) {

    private val mutex = Mutex()
    private val baseDir = File(context.filesDir, "saved_photos").apply { mkdirs() }
    private val indexFile = File(baseDir, "index.json")
    private val appliedFile = File(baseDir, "applied.json")

    private val cacheByKey = LinkedHashMap<String, PhotoCandidate>()
    private val appliedByContact = LinkedHashMap<Long, AppliedPhotoRecord>()
    private var loaded = false
    private var appliedLoaded = false

    private fun slotKey(contactId: Long, source: PhotoSource): String = "${contactId}_${source.name}"

    private fun dirForSource(source: PhotoSource): File {
        val sub = when (source) {
            PhotoSource.WHATSAPP_CACHE -> "wa_cache"
            PhotoSource.WHATSAPP_HD -> "wa_hd"
            PhotoSource.TELEGRAM -> "telegram"
        }
        return File(baseDir, sub).apply { mkdirs() }
    }

    suspend fun loadAll(): Map<PhotoSource, Map<Long, PhotoCandidate>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            val grouped = mutableMapOf<PhotoSource, MutableMap<Long, PhotoCandidate>>()
            for (item in cacheByKey.values) {
                grouped.getOrPut(item.source) { mutableMapOf() }[item.contactId] = item
            }
            grouped
        }
    }

    suspend fun getBySource(source: PhotoSource): Map<Long, PhotoCandidate> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            cacheByKey.values
                .filter { it.source == source }
                .associateBy { it.contactId }
        }
    }

    suspend fun count(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            cacheByKey.size
        }
    }

    /**
     * Persists [sourceFile] into `filesDir/saved_photos/<source>/` for [candidate].
     * Detects whether the entry is brand-new, updated (hash or remoteId changed), or unchanged.
     */
    suspend fun savePhoto(
        candidate: PhotoCandidate,
        sourceFile: File
    ): SaveResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            val key = slotKey(candidate.contactId, candidate.source)
            val existing = cacheByKey[key]
            val newHash = sha256Of(sourceFile)

            val existingFileValid = existing != null &&
                File(existing.localFilePath).let { it.exists() && it.length() > 0L }

            val sameRemoteId = existing != null &&
                candidate.remoteId.isNotBlank() &&
                existing.remoteId == candidate.remoteId

            val sameHash = existing != null &&
                newHash.isNotBlank() &&
                existing.contentHash == newHash

            if (existing != null && existingFileValid && (sameHash || sameRemoteId)) {
                // Already saved and unchanged; keep existing file, refresh remote timestamp if newer
                val updatedMeta = if (candidate.remoteModifiedEpochSec > existing.remoteModifiedEpochSec) {
                    existing.copy(remoteModifiedEpochSec = candidate.remoteModifiedEpochSec).also {
                        cacheByKey[key] = it
                        persistIndexLocked()
                    }
                } else {
                    existing
                }
                return@withLock SaveResult(updatedMeta, isNew = false, isUpdated = false)
            }

            val destDir = dirForSource(candidate.source)
            val ext = sourceFile.extension.lowercase().takeIf { it in listOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
            val destFile = File(destDir, "c_${candidate.contactId}_${System.currentTimeMillis()}.$ext")

            if (sourceFile.canonicalPath != destFile.canonicalPath) {
                sourceFile.copyTo(destFile, overwrite = true)
            }

            // Delete previous file for this contact+source slot to avoid piling up old images
            if (existing != null && existing.localFilePath != destFile.absolutePath) {
                runCatching { File(existing.localFilePath).delete() }
            }

            val saved = candidate.copy(
                localFilePath = destFile.absolutePath,
                fileSizeBytes = destFile.length(),
                contentHash = newHash,
                savedAtEpochMs = System.currentTimeMillis()
            )
            cacheByKey[key] = saved
            persistIndexLocked()

            SaveResult(
                candidate = saved,
                isNew = existing == null,
                isUpdated = existing != null
            )
        }
    }

    suspend fun loadAppliedRecords(): Map<Long, AppliedPhotoRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureAppliedLoadedLocked()
            appliedByContact.toMap()
        }
    }

    suspend fun recordApplied(
        contactId: Long,
        candidate: PhotoCandidate,
        dHash: Long? = null
    ): AppliedPhotoRecord = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureAppliedLoadedLocked()
            val record = AppliedPhotoRecord(
                contactId = contactId,
                source = candidate.source,
                contentHash = candidate.contentHash,
                remoteId = candidate.remoteId,
                dHash = dHash,
                appliedAtEpochMs = System.currentTimeMillis()
            )
            appliedByContact[contactId] = record
            persistAppliedLocked()
            record
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            cacheByKey.clear()
            appliedByContact.clear()
            runCatching { baseDir.deleteRecursively() }
            baseDir.mkdirs()
            loaded = true
            appliedLoaded = true
        }
    }

    private fun ensureAppliedLoadedLocked() {
        if (appliedLoaded) return
        appliedLoaded = true
        appliedByContact.clear()
        if (!appliedFile.exists()) return
        runCatching {
            val array = JSONArray(appliedFile.readText())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val source = runCatching {
                    PhotoSource.valueOf(obj.getString("source"))
                }.getOrNull() ?: continue
                val dHash = if (obj.has("dHash") && !obj.isNull("dHash")) obj.getLong("dHash") else null
                val record = AppliedPhotoRecord(
                    contactId = obj.getLong("contactId"),
                    source = source,
                    contentHash = obj.optString("contentHash", ""),
                    remoteId = obj.optString("remoteId", ""),
                    dHash = dHash,
                    appliedAtEpochMs = obj.optLong("appliedAtEpochMs", 0L)
                )
                appliedByContact[record.contactId] = record
            }
        }
    }

    private fun persistAppliedLocked() {
        runCatching {
            val array = JSONArray()
            for (record in appliedByContact.values) {
                array.put(
                    JSONObject().apply {
                        put("contactId", record.contactId)
                        put("source", record.source.name)
                        put("contentHash", record.contentHash)
                        put("remoteId", record.remoteId)
                        if (record.dHash != null) put("dHash", record.dHash)
                        put("appliedAtEpochMs", record.appliedAtEpochMs)
                    }
                )
            }
            val tmp = File(baseDir, "applied.json.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(appliedFile)) {
                tmp.copyTo(appliedFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        cacheByKey.clear()
        if (!indexFile.exists()) return

        var pruned = false
        runCatching {
            val array = JSONArray(indexFile.readText())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val source = runCatching {
                    PhotoSource.valueOf(obj.getString("source"))
                }.getOrNull() ?: continue
                val localPath = obj.getString("localFilePath")
                val file = File(localPath)
                if (!file.exists() || file.length() == 0L) {
                    pruned = true
                    continue
                }
                val candidate = PhotoCandidate(
                    contactId = obj.getLong("contactId"),
                    source = source,
                    localFilePath = localPath,
                    width = obj.optInt("width", 0),
                    height = obj.optInt("height", 0),
                    fileSizeBytes = obj.optLong("fileSizeBytes", file.length()),
                    matchedKey = obj.optString("matchedKey", ""),
                    contentHash = obj.optString("contentHash", ""),
                    remoteId = obj.optString("remoteId", ""),
                    remoteModifiedEpochSec = obj.optLong("remoteModifiedEpochSec", 0L),
                    savedAtEpochMs = obj.optLong("savedAtEpochMs", 0L)
                )
                cacheByKey[slotKey(candidate.contactId, candidate.source)] = candidate
            }
        }
        if (pruned) {
            persistIndexLocked()
        }
    }

    private fun persistIndexLocked() {
        runCatching {
            val array = JSONArray()
            for (item in cacheByKey.values) {
                array.put(
                    JSONObject().apply {
                        put("contactId", item.contactId)
                        put("source", item.source.name)
                        put("localFilePath", item.localFilePath)
                        put("width", item.width)
                        put("height", item.height)
                        put("fileSizeBytes", item.fileSizeBytes)
                        put("matchedKey", item.matchedKey)
                        put("contentHash", item.contentHash)
                        put("remoteId", item.remoteId)
                        put("remoteModifiedEpochSec", item.remoteModifiedEpochSec)
                        put("savedAtEpochMs", item.savedAtEpochMs)
                    }
                )
            }
            val tmp = File(baseDir, "index.json.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(indexFile)) {
                tmp.copyTo(indexFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        fun isSameAsApplied(record: AppliedPhotoRecord?, candidate: PhotoCandidate): Boolean {
            if (record == null) return false
            if (candidate.contentHash.isNotBlank() && record.contentHash == candidate.contentHash) {
                return true
            }
            if (candidate.remoteId.isNotBlank() &&
                record.source == candidate.source &&
                record.remoteId == candidate.remoteId
            ) {
                return true
            }
            return false
        }

        fun sha256Of(file: File): String {
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var read = input.read(buffer)
                    while (read != -1) {
                        digest.update(buffer, 0, read)
                        read = input.read(buffer)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }.getOrDefault("")
        }
    }
}
