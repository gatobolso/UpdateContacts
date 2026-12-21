package com.gatobolso.updatecontacts.data

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.ContactsContract
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class ContactsRepository(private val context: Context) {

    suspend fun loadContacts(whatsappPackage: WhatsAppPackageInfo): List<ContactEntry> =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver

            // 1. Load basic contact metadata
            data class MutableContact(
                val id: Long,
                val lookupKey: String,
                val displayName: String,
                val photoUri: String?,
                val phoneNumbers: MutableList<String> = mutableListOf(),
                val normalizedPhones: MutableSet<String> = mutableSetOf(),
                val suffixKeys: MutableSet<String> = mutableSetOf(),
                var writableRawContactId: Long? = null,
                var whatsappDataId: Long? = null,
                var whatsappJid: String? = null
            )

            val contactsMap = LinkedHashMap<Long, MutableContact>()

            resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.LOOKUP_KEY,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.PHOTO_URI,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER
                ),
                "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 1",
                null,
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                val lookupCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.LOOKUP_KEY)
                val nameCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                val photoCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.PHOTO_URI)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val lookupKey = cursor.getString(lookupCol) ?: ""
                    val name = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: "Sin nombre"
                    val photoUri = cursor.getString(photoCol)
                    contactsMap[id] = MutableContact(
                        id = id,
                        lookupKey = lookupKey,
                        displayName = name,
                        photoUri = photoUri
                    )
                }
            }

            if (contactsMap.isEmpty()) return@withContext emptyList()

            // 2. Load phone numbers
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val contactIdCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numberCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext()) {
                    val contactId = cursor.getLong(contactIdCol)
                    val target = contactsMap[contactId] ?: continue
                    val rawNumber = cursor.getString(numberCol)?.trim().orEmpty()
                    if (rawNumber.isEmpty()) continue
                    if (rawNumber !in target.phoneNumbers) {
                        target.phoneNumbers.add(rawNumber)
                    }
                    val normalized = PhoneNormalizer.normalizeDigits(rawNumber)
                    if (normalized.length >= 7) {
                        target.normalizedPhones.add(normalized)
                        PhoneNormalizer.suffixKey(normalized)?.let { target.suffixKeys.add(it) }
                    }
                }
            }

            // 3. Pick the best writable raw_contact_id (prefer Google/local accounts over read-only WA accounts)
            data class RawCandidate(val rawId: Long, val accountType: String)
            val rawCandidates = HashMap<Long, MutableList<RawCandidate>>()

            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.CONTACT_ID,
                    ContactsContract.RawContacts.ACCOUNT_TYPE,
                    ContactsContract.RawContacts.DELETED
                ),
                "${ContactsContract.RawContacts.DELETED} = 0",
                null,
                null
            )?.use { cursor ->
                val rawIdCol = cursor.getColumnIndexOrThrow(ContactsContract.RawContacts._ID)
                val contactIdCol = cursor.getColumnIndexOrThrow(ContactsContract.RawContacts.CONTACT_ID)
                val accountTypeCol = cursor.getColumnIndexOrThrow(ContactsContract.RawContacts.ACCOUNT_TYPE)

                while (cursor.moveToNext()) {
                    val contactId = cursor.getLong(contactIdCol)
                    if (!contactsMap.containsKey(contactId)) continue
                    val rawId = cursor.getLong(rawIdCol)
                    val accountType = cursor.getString(accountTypeCol).orEmpty()
                    rawCandidates.getOrPut(contactId) { mutableListOf() }
                        .add(RawCandidate(rawId, accountType))
                }
            }

            for ((contactId, candidates) in rawCandidates) {
                val chosen = candidates
                    .sortedBy { candidatePriority(it.accountType) }
                    .firstOrNull()
                if (chosen != null && !isReadOnlyAccount(chosen.accountType)) {
                    contactsMap[contactId]?.writableRawContactId = chosen.rawId
                } else {
                    // Fallback to first candidate if none is explicitly prioritized
                    contactsMap[contactId]?.writableRawContactId = chosen?.rawId
                }
            }

            // 4. Grab WhatsApp profile data row IDs so we can open chats reliably
            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.Data.DATA1,
                    ContactsContract.Data.MIMETYPE
                ),
                "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(whatsappPackage.profileMimeType),
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(ContactsContract.Data._ID)
                val contactIdCol = cursor.getColumnIndexOrThrow(ContactsContract.Data.CONTACT_ID)
                val data1Col = cursor.getColumnIndexOrThrow(ContactsContract.Data.DATA1)

                while (cursor.moveToNext()) {
                    val contactId = cursor.getLong(contactIdCol)
                    val target = contactsMap[contactId] ?: continue
                    if (target.whatsappDataId == null) {
                        target.whatsappDataId = cursor.getLong(idCol)
                        target.whatsappJid = cursor.getString(data1Col)
                    }
                }
            }

            contactsMap.values
                .filter { it.normalizedPhones.isNotEmpty() }
                .map {
                    ContactEntry(
                        id = it.id,
                        writableRawContactId = it.writableRawContactId,
                        lookupKey = it.lookupKey,
                        displayName = it.displayName,
                        phoneNumbers = it.phoneNumbers.toList(),
                        normalizedPhones = it.normalizedPhones.toSet(),
                        suffixKeys = it.suffixKeys.toSet(),
                        hasPhoto = !it.photoUri.isNullOrBlank(),
                        currentPhotoUri = it.photoUri,
                        whatsappDataId = it.whatsappDataId,
                        whatsappJid = it.whatsappJid
                    )
                }
        }

    suspend fun applyContactPhoto(
        rawContactId: Long,
        imageFile: File,
        maxDimensionPx: Int = 720
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFile.exists() && imageFile.length() > 0L) {
                "El archivo de imagen no existe o está vacío"
            }

            val photoBytes = encodeOptimizedJpeg(imageFile, maxDimensionPx)
            val resolver = context.contentResolver

            val existingPhotoDataId = resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    rawContactId.toString(),
                    ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                ),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }

            val ops = ArrayList<ContentProviderOperation>(1)
            if (existingPhotoDataId != null) {
                ops.add(
                    ContentProviderOperation.newUpdate(
                        ContentUris.withAppendedId(
                            ContactsContract.Data.CONTENT_URI,
                            existingPhotoDataId
                        )
                    )
                        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                        .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                        .withValue(ContactsContract.Data.IS_PRIMARY, 1)
                        .build()
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                        .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                        .withValue(ContactsContract.Data.IS_PRIMARY, 1)
                        .build()
                )
            }

            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Unit
        }
    }

    private fun encodeOptimizedJpeg(imageFile: File, maxDimensionPx: Int): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "No se pudo decodificar la imagen"
        }

        var inSampleSize = 1
        val largestSide = max(bounds.outWidth, bounds.outHeight)
        while ((largestSide / inSampleSize) > maxDimensionPx * 2) {
            inSampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(imageFile.absolutePath, decodeOptions)
            ?: error("No se pudo abrir la imagen")

        val scaled = try {
            val maxCurrent = max(decoded.width, decoded.height)
            if (maxCurrent > maxDimensionPx) {
                val ratio = maxDimensionPx.toFloat() / maxCurrent.toFloat()
                val targetW = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
        } catch (t: Throwable) {
            decoded.recycle()
            throw t
        }

        return try {
            val stream = ByteArrayOutputStream()
            var quality = 90
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            // Keep safely below Binder transaction limit (~500 KB)
            while (stream.size() > 450 * 1024 && quality > 55) {
                stream.reset()
                quality -= 10
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            }
            stream.toByteArray()
        } finally {
            scaled.recycle()
        }
    }

    private fun candidatePriority(accountType: String): Int {
        return when {
            accountType.equals("com.google", ignoreCase = true) -> 0
            accountType.isBlank() -> 1
            !isReadOnlyAccount(accountType) -> 2
            else -> 10
        }
    }

    private fun isReadOnlyAccount(accountType: String): Boolean {
        val lower = accountType.lowercase()
        return lower.contains("whatsapp") ||
            lower.contains("telegram") ||
            lower.contains("signal") ||
            lower.contains("viber")
    }
}
