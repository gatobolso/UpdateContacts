package com.gatobolso.updatecontacts.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.PhotoSource
import com.gatobolso.updatecontacts.model.RemoteFileSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

class WhatsAppRootScanner(private val context: Context) {

    fun candidateDirectories(packageName: String): List<String> {
        val basePaths = listOf(
            "/data/data/$packageName",
            "/data/user/0/$packageName"
        )
        val relativeDirs = listOf(
            "files/Avatars",
            "files/Profile Pictures",
            "cache/Profile Pictures",
            "cache/avatars",
            "files/avatars"
        )
        val mediaDirs = listOf(
            "/sdcard/Android/media/$packageName/WhatsApp/Media/WhatsApp Profile Photos",
            "/sdcard/Android/media/$packageName/WhatsApp Business/Media/WhatsApp Business Profile Photos"
        )
        return buildList {
            for (base in basePaths) {
                for (rel in relativeDirs) {
                    add("$base/$rel")
                }
            }
            addAll(mediaDirs)
        }
    }

    suspend fun diagnosticSummary(packageName: String): List<String> {
        return RootShellHelper.inspectDirectories(candidateDirectories(packageName))
    }

    /**
     * Scans WhatsApp's private cached avatar/profile folders via root (read-only)
     * and matches files to contacts by normalized phone number or suffix.
     */
    suspend fun scanCachedAvatars(
        contacts: List<ContactEntry>,
        packageName: String,
        onLog: (String) -> Unit = {}
    ): Map<Long, PhotoCandidate> = withContext(Dispatchers.IO) {
        val dirs = candidateDirectories(packageName)
        onLog("Buscando imágenes cacheadas en $packageName...")
        val files = RootShellHelper.listImageFiles(dirs)
        onLog("Archivos de imagen encontrados: ${files.size}")
        if (files.isEmpty()) return@withContext emptyMap()

        // Deduplicate identical logical files between /data/data and /data/user/0
        val deduped = LinkedHashMap<String, RemoteFileSnapshot>()
        for (entry in files) {
            val logicalKey = entry.path
                .replaceFirst("/data/user/0/", "/data/data/")
            val existing = deduped[logicalKey]
            if (existing == null || entry.sizeBytes > existing.sizeBytes) {
                deduped[logicalKey] = entry
            }
        }

        // Build fast lookup indexes for contacts
        val exactIndex = HashMap<String, MutableList<ContactEntry>>()
        val suffixIndex = HashMap<String, MutableList<ContactEntry>>()
        val jidIndex = HashMap<String, MutableList<ContactEntry>>()

        for (contact in contacts) {
            for (phone in contact.normalizedPhones) {
                exactIndex.getOrPut(phone) { mutableListOf() }.add(contact)
            }
            for (suffix in contact.suffixKeys) {
                suffixIndex.getOrPut(suffix) { mutableListOf() }.add(contact)
            }
            contact.whatsappJid?.let { jid ->
                val base = PhoneNormalizer.extractJidBase(jid)
                if (base.isNotBlank()) {
                    jidIndex.getOrPut(base) { mutableListOf() }.add(contact)
                }
            }
        }

        // Optional best-effort read-only @lid -> phone mapping from wa.db
        val hasLidFiles = deduped.values.any { it.path.contains("@lid", ignoreCase = true) }
        val lidToPhone = if (hasLidFiles) {
            readLidMappingBestEffort(packageName, onLog)
        } else {
            emptyMap()
        }

        val cacheDir = File(context.cacheDir, "wa_cache").apply { mkdirs() }
        val bestByContact = HashMap<Long, PhotoCandidate>()

        for (remote in deduped.values) {
            val filename = remote.path.substringAfterLast('/')
            val phoneFromName = PhoneNormalizer.extractPhoneFromWhatsAppFilename(filename)
            val lidPhone = if (phoneFromName == null && filename.contains("@lid", ignoreCase = true)) {
                val lidKey = filename.substringBefore('.').substringBefore('@')
                lidToPhone[lidKey] ?: lidToPhone["$lidKey@lid"]
            } else {
                null
            }
            val matchedPhone = phoneFromName ?: lidPhone
            val matchedContacts = LinkedHashSet<ContactEntry>()

            if (matchedPhone != null) {
                exactIndex[matchedPhone]?.let { matchedContacts.addAll(it) }
                if (matchedContacts.isEmpty()) {
                    PhoneNormalizer.suffixKey(matchedPhone)?.let { suffix ->
                        suffixIndex[suffix]?.let { matchedContacts.addAll(it) }
                    }
                }
            } else {
                val jidBase = PhoneNormalizer.extractJidBase(filename)
                jidIndex[jidBase]?.let { matchedContacts.addAll(it) }
            }

            if (matchedContacts.isEmpty()) continue

            // Copy once per candidate remote file
            val safeName = "${filename.hashCode().toUInt()}_${remote.sizeBytes}.img"
            val localFile = File(cacheDir, safeName)
            val shouldCopy = !localFile.exists() || localFile.length() != remote.sizeBytes
            val copied = if (shouldCopy) {
                RootShellHelper.copyRemoteFileToLocal(remote.path, localFile)
            } else {
                true
            }
            if (!copied) continue

            val (w, h) = readImageBounds(localFile)
            if (w <= 0 || h <= 0) {
                localFile.delete()
                continue
            }

            val pixels = w.toLong() * h.toLong()
            for (contact in matchedContacts) {
                val prev = bestByContact[contact.id]
                val prevPixels = prev?.let { it.width.toLong() * it.height.toLong() } ?: -1L
                val isBetter = pixels > prevPixels ||
                    (pixels == prevPixels && remote.sizeBytes > (prev?.fileSizeBytes ?: 0L))

                if (isBetter) {
                    bestByContact[contact.id] = PhotoCandidate(
                        contactId = contact.id,
                        source = PhotoSource.WHATSAPP_CACHE,
                        localFilePath = localFile.absolutePath,
                        width = w,
                        height = h,
                        fileSizeBytes = remote.sizeBytes,
                        matchedKey = matchedPhone ?: filename,
                        remoteId = remote.path.substringAfterLast('/'),
                        remoteModifiedEpochSec = remote.modifiedEpochSec
                    )
                }
            }
        }

        onLog("Coincidencias encontradas en caché: ${bestByContact.size}")
        bestByContact
    }

    suspend fun takeSnapshot(packageName: String): Map<String, RemoteFileSnapshot> {
        val list = RootShellHelper.listImageFiles(candidateDirectories(packageName))
        val map = LinkedHashMap<String, RemoteFileSnapshot>(list.size)
        for (item in list) {
            val logicalKey = item.path.replaceFirst("/data/user/0/", "/data/data/")
            val prev = map[logicalKey]
            if (prev == null || item.sizeBytes > prev.sizeBytes || item.modifiedEpochSec > prev.modifiedEpochSec) {
                map[logicalKey] = item
            }
        }
        return map
    }

    /**
     * Detects a profile photo file that was newly created or updated (larger/newer)
     * compared to [beforeSnapshot]. Excludes [excludedPaths] so the same file
     * is never assigned to two different contacts during one HD run.
     */
    suspend fun findUpdatedPhotoSince(
        contact: ContactEntry,
        packageName: String,
        beforeSnapshot: Map<String, RemoteFileSnapshot>,
        excludedPaths: Set<String> = emptySet(),
        minDimensionPx: Int = 120
    ): Pair<String, PhotoCandidate>? = withContext(Dispatchers.IO) {
        val current = takeSnapshot(packageName)
        val changed = mutableListOf<Pair<String, RemoteFileSnapshot>>()

        for ((logicalKey, now) in current) {
            if (logicalKey in excludedPaths) continue
            val prev = beforeSnapshot[logicalKey]
            if (prev == null ||
                now.sizeBytes > prev.sizeBytes ||
                now.modifiedEpochSec > prev.modifiedEpochSec
            ) {
                changed.add(logicalKey to now)
            }
        }

        if (changed.isEmpty()) return@withContext null

        // Prefer larger files (HD full-screen images are much bigger than small Avatars thumbnails)
        val sorted = changed.sortedWith(
            compareByDescending<Pair<String, RemoteFileSnapshot>> { it.second.sizeBytes }
                .thenByDescending { it.second.modifiedEpochSec }
        )
        val hdDir = File(context.cacheDir, "wa_hd").apply { mkdirs() }

        for ((logicalKey, remote) in sorted) {
            val dest = File(hdDir, "wa_${contact.id}_${System.currentTimeMillis()}.jpg")
            if (!RootShellHelper.copyRemoteFileToLocal(remote.path, dest)) continue
            val (w, h) = readImageBounds(dest)
            if (w <= 0 || h <= 0 || min(w, h) < minDimensionPx) {
                dest.delete()
                continue
            }
            return@withContext logicalKey to PhotoCandidate(
                contactId = contact.id,
                source = PhotoSource.WHATSAPP_HD,
                localFilePath = dest.absolutePath,
                width = w,
                height = h,
                fileSizeBytes = dest.length(),
                matchedKey = remote.path.substringAfterLast('/'),
                remoteId = remote.path.substringAfterLast('/'),
                remoteModifiedEpochSec = remote.modifiedEpochSec
            )
        }
        null
    }

    /**
     * Checks whether WhatsApp already has a matching cached photo for [contact]
     * (useful when WhatsApp did not rewrite the file because it was already cached in HD).
     */
    suspend fun findBestExistingPhotoForContact(
        contact: ContactEntry,
        packageName: String
    ): PhotoCandidate? = withContext(Dispatchers.IO) {
        val map = scanCachedAvatars(listOf(contact), packageName)
        map[contact.id]
    }

    fun clearTemporaryCache() {
        runCatching {
            File(context.cacheDir, "wa_cache").deleteRecursively()
            File(context.cacheDir, "wa_hd").deleteRecursively()
        }
    }

    /**
     * Best-effort read-only copy of WhatsApp's wa.db (+ wal/shm) to resolve @lid JIDs to phone numbers.
     * Never opens or writes to the live database directly.
     */
    private suspend fun readLidMappingBestEffort(
        packageName: String,
        onLog: (String) -> Unit
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "wa_db_tmp").apply {
            deleteRecursively()
            mkdirs()
        }
        val dbRemote = "/data/data/$packageName/databases/wa.db"
        val dbLocal = File(tempDir, "wa.db")
        val map = HashMap<String, String>()
        try {
            if (!RootShellHelper.copyRemoteFileToLocal(dbRemote, dbLocal)) {
                return@withContext emptyMap()
            }
            RootShellHelper.copyRemoteFileToLocal("$dbRemote-wal", File(tempDir, "wa.db-wal"))
            RootShellHelper.copyRemoteFileToLocal("$dbRemote-shm", File(tempDir, "wa.db-shm"))

            SQLiteDatabase.openDatabase(
                dbLocal.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                // Check if wa_contacts has lid + jid columns (schema varies by WA version)
                val cols = mutableSetOf<String>()
                db.rawQuery("PRAGMA table_info(wa_contacts)", null).use { c ->
                    while (c.moveToNext()) {
                        cols.add(c.getString(1).lowercase())
                    }
                }
                if ("jid" in cols && "lid" in cols) {
                    db.rawQuery(
                        "SELECT lid, jid, number FROM wa_contacts WHERE lid IS NOT NULL AND lid != ''",
                        null
                    ).use { c ->
                        while (c.moveToNext()) {
                            val lid = c.getString(0) ?: continue
                            val jid = c.getString(1).orEmpty()
                            val number = if ("number" in cols) c.getString(2).orEmpty() else ""
                            val phone = PhoneNormalizer.normalizeDigits(
                                number.ifBlank { jid.substringBefore('@') }
                            )
                            if (phone.length in 7..15) {
                                map[lid] = phone
                                map[lid.substringBefore('@')] = phone
                            }
                        }
                    }
                }
            }
            if (map.isNotEmpty()) {
                onLog("Mapeos @lid resueltos: ${map.size / 2}")
            }
        } catch (t: Throwable) {
            onLog("No se pudo leer wa.db para @lid: ${t.message ?: "error"}")
        } finally {
            tempDir.deleteRecursively()
        }
        map
    }

    private fun readImageBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return options.outWidth to options.outHeight
    }
}
