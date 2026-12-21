package com.gatobolso.updatecontacts.data.telegram

import android.content.Context
import android.graphics.BitmapFactory
import com.gatobolso.updatecontacts.data.PhoneNormalizer
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.PhotoSource
import io.github.tdlibandroid.ktx.TdClient
import io.github.tdlibandroid.ktx.TdException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

sealed interface TelegramAuthState {
    data object NeedsCredentials : TelegramAuthState
    data object Connecting : TelegramAuthState
    data object WaitPhoneNumber : TelegramAuthState
    data class WaitCode(val phoneNumber: String) : TelegramAuthState
    data class WaitPassword(val hint: String?) : TelegramAuthState
    data class Ready(val accountLabel: String) : TelegramAuthState
    data class Error(val message: String) : TelegramAuthState
}

class TelegramManager(private val context: Context) {

    private val credentialsStore = TelegramCredentialsStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var client: TdClient? = null
    private var updatesJob: Job? = null
    private var errorsJob: Job? = null
    private var lastPhoneNumber: String = ""

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.NeedsCredentials)
    val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    val savedCredentials: TelegramCredentials?
        get() = credentialsStore.load()

    fun startIfConfigured() {
        if (client != null) return
        val creds = credentialsStore.load()
        if (creds != null) {
            initializeClient(creds.apiId, creds.apiHash)
        } else {
            _authState.value = TelegramAuthState.NeedsCredentials
        }
    }

    fun configureAndConnect(apiId: Int, apiHash: String) {
        val cleanHash = apiHash.trim()
        if (apiId <= 0 || cleanHash.length < 16) {
            _authState.value = TelegramAuthState.Error(
                "Introduce un api_id numérico válido y un api_hash de my.telegram.org."
            )
            return
        }
        credentialsStore.save(apiId, cleanHash)
        closeClient()
        initializeClient(apiId, cleanHash)
    }

    fun resetCredentials() {
        closeClient()
        credentialsStore.clear()
        runCatching { File(context.filesDir, "tdlib").deleteRecursively() }
        _authState.value = TelegramAuthState.NeedsCredentials
    }

    suspend fun submitPhoneNumber(phone: String): Result<Unit> = runCatching {
        val td = requireClient()
        val formatted = phone.trim().let { raw ->
            val digits = raw.filter { it.isDigit() }
            if (raw.startsWith("+")) "+$digits" else "+$digits"
        }
        require(formatted.length >= 8) { "Introduce el teléfono con prefijo de país (ej. +34612345678)." }
        lastPhoneNumber = formatted
        td.send(TdApi.SetAuthenticationPhoneNumber(formatted, null))
        Unit
    }.mapErrorReadable()

    suspend fun submitCode(code: String): Result<Unit> = runCatching {
        val td = requireClient()
        val clean = code.trim()
        require(clean.isNotEmpty()) { "Introduce el código recibido en Telegram." }
        td.send(TdApi.CheckAuthenticationCode(clean))
        Unit
    }.mapErrorReadable()

    suspend fun submitPassword(password: String): Result<Unit> = runCatching {
        val td = requireClient()
        require(password.isNotEmpty()) { "Introduce tu contraseña de verificación en dos pasos." }
        td.send(TdApi.CheckAuthenticationPassword(password))
        Unit
    }.mapErrorReadable()

    suspend fun logOut(): Result<Unit> = runCatching {
        val td = client ?: return@runCatching
        td.send(TdApi.LogOut())
        Unit
    }.mapErrorReadable()

    /**
     * Fetches profile photos for Telegram contacts and matches them against device [contacts]
     * by normalized phone number (and suffix fallback). Read-only: never modifies Telegram contacts.
     */
    suspend fun fetchContactPhotos(
        contacts: List<ContactEntry>,
        existingSaved: Map<Long, PhotoCandidate> = emptyMap(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onLog: (String) -> Unit = {}
    ): Result<Map<Long, PhotoCandidate>> = withContext(Dispatchers.IO) {
        runCatching {
            val td = requireClient()
            check(_authState.value is TelegramAuthState.Ready) {
                "Inicia sesión en Telegram antes de escanear."
            }

            // Build lookup indexes for device contacts
            val exactIndex = HashMap<String, MutableList<ContactEntry>>()
            val suffixIndex = HashMap<String, MutableList<ContactEntry>>()
            for (contact in contacts) {
                for (phone in contact.normalizedPhones) {
                    exactIndex.getOrPut(phone) { mutableListOf() }.add(contact)
                }
                for (suffix in contact.suffixKeys) {
                    suffixIndex.getOrPut(suffix) { mutableListOf() }.add(contact)
                }
            }

            onLog("Consultando contactos en Telegram (TDLib)...")
            val usersResult = td.send(TdApi.GetContacts())
            val userIds = usersResult.userIds
            onLog("Contactos en Telegram encontrados: ${userIds.size}")

            if (userIds.isEmpty()) {
                return@runCatching emptyMap()
            }

            val outDir = File(context.cacheDir, "tg_photos").apply { mkdirs() }
            val result = HashMap<Long, PhotoCandidate>()
            var reusedCount = 0

            userIds.forEachIndexed { index, userId ->
                onProgress(index + 1, userIds.size)

                val user = runCatching { td.send(TdApi.GetUser(userId)) }.getOrNull()
                    ?: return@forEachIndexed

                val rawPhone = user.phoneNumber.orEmpty()
                if (rawPhone.isBlank()) return@forEachIndexed

                val normalized = PhoneNormalizer.normalizeDigits(rawPhone)
                val matched = LinkedHashSet<ContactEntry>()
                exactIndex[normalized]?.let { matched.addAll(it) }
                if (matched.isEmpty()) {
                    PhoneNormalizer.suffixKey(normalized)?.let { suffix ->
                        suffixIndex[suffix]?.let { matched.addAll(it) }
                    }
                }
                if (matched.isEmpty()) return@forEachIndexed

                val photo = user.profilePhoto ?: return@forEachIndexed
                val remotePhotoId = photo.id.toString()

                // Reuse already-saved photos when Telegram photo.id has not changed
                val needsDownloadContacts = matched.filter { contact ->
                    val saved = existingSaved[contact.id]
                    val validLocal = saved != null && File(saved.localFilePath).let { it.exists() && it.length() > 0L }
                    if (saved != null && validLocal && saved.remoteId == remotePhotoId) {
                        result[contact.id] = saved
                        reusedCount++
                        false
                    } else {
                        true
                    }
                }
                if (needsDownloadContacts.isEmpty()) return@forEachIndexed

                val remoteFile = photo.big ?: photo.small ?: return@forEachIndexed

                val downloaded = runCatching {
                    td.send(TdApi.DownloadFile(remoteFile.id, 32, 0L, 0L, true))
                }.getOrNull() ?: return@forEachIndexed

                val sourcePath = downloaded.local?.path.orEmpty()
                if (sourcePath.isBlank()) return@forEachIndexed
                val sourceFile = File(sourcePath)
                if (!sourceFile.exists() || sourceFile.length() == 0L) return@forEachIndexed

                val destFile = File(outDir, "tg_${userId}_${photo.id}.jpg")
                if (!destFile.exists() || destFile.length() != sourceFile.length()) {
                    runCatching { sourceFile.copyTo(destFile, overwrite = true) }.getOrNull()
                        ?: return@forEachIndexed
                }

                val (w, h) = readImageBounds(destFile)
                if (w <= 0 || h <= 0) {
                    destFile.delete()
                    return@forEachIndexed
                }

                for (contact in needsDownloadContacts) {
                    result[contact.id] = PhotoCandidate(
                        contactId = contact.id,
                        source = PhotoSource.TELEGRAM,
                        localFilePath = destFile.absolutePath,
                        width = w,
                        height = h,
                        fileSizeBytes = destFile.length(),
                        matchedKey = "+$normalized",
                        remoteId = remotePhotoId
                    )
                }
            }

            onLog("Telegram: ${result.size} fotos (${result.size - reusedCount} nuevas/actualizadas, $reusedCount sin cambios)")
            result
        }.mapErrorReadable()
    }

    fun closeClient() {
        updatesJob?.cancel()
        errorsJob?.cancel()
        updatesJob = null
        errorsJob = null
        client?.close()
        client = null
    }

    private fun initializeClient(apiId: Int, apiHash: String) {
        _authState.value = TelegramAuthState.Connecting
        val tdDir = File(context.filesDir, "tdlib").apply { mkdirs() }
        val td = TdClient(
            filesDir = tdDir.absolutePath,
            verbosityLevel = 1,
            apiId = apiId,
            apiHash = apiHash
        )
        client = td

        updatesJob = scope.launch {
            td.updates.collect { update ->
                if (update is TdApi.UpdateAuthorizationState) {
                    handleAuthState(td, update.authorizationState)
                }
            }
        }
        errorsJob = scope.launch {
            td.errors.collect { err ->
                _authState.value = TelegramAuthState.Error(
                    err.message ?: "Error al inicializar TDLib."
                )
            }
        }

        td.init()
    }

    private suspend fun handleAuthState(td: TdClient, state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                _authState.value = TelegramAuthState.Connecting
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TelegramAuthState.WaitPhoneNumber
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val phone = state.codeInfo?.phoneNumber?.takeIf { it.isNotBlank() } ?: lastPhoneNumber
                _authState.value = TelegramAuthState.WaitCode(phone)
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                val hint = state.passwordHint?.takeIf { it.isNotBlank() }
                _authState.value = TelegramAuthState.WaitPassword(hint)
            }
            is TdApi.AuthorizationStateReady -> {
                val me = runCatching { td.send(TdApi.GetMe()) }.getOrNull()
                val label = listOfNotNull(
                    me?.firstName?.takeIf { it.isNotBlank() },
                    me?.lastName?.takeIf { it.isNotBlank() }
                ).joinToString(" ").ifBlank {
                    me?.phoneNumber?.takeIf { it.isNotBlank() }?.let { "+$it" } ?: "Sesión activa"
                }
                _authState.value = TelegramAuthState.Ready(label)
            }
            is TdApi.AuthorizationStateClosing,
            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = TelegramAuthState.Connecting
            }
            is TdApi.AuthorizationStateClosed -> {
                closeClient()
                // Reinitialize cleanly if credentials are still stored (e.g., after logout)
                val creds = credentialsStore.load()
                if (creds != null) {
                    initializeClient(creds.apiId, creds.apiHash)
                } else {
                    _authState.value = TelegramAuthState.NeedsCredentials
                }
            }
            else -> Unit
        }
    }

    private fun requireClient(): TdClient {
        return client ?: error("Cliente de Telegram no inicializado.")
    }

    private fun readImageBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return options.outWidth to options.outHeight
    }

    private fun <T> Result<T>.mapErrorReadable(): Result<T> {
        val ex = exceptionOrNull() ?: return this
        val readable = when (ex) {
            is TdException -> if (ex.isFloodWait) {
                "Límite temporal de Telegram. Espera ${ex.floodWaitSeconds}s."
            } else {
                ex.message.ifBlank { "Error de Telegram (${ex.code})" }
            }
            else -> ex.message ?: "Error desconocido"
        }
        return Result.failure(Exception(readable, ex))
    }
}
