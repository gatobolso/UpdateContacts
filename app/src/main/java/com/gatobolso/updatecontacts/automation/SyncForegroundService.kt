package com.gatobolso.updatecontacts.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentUris
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.gatobolso.updatecontacts.MainActivity
import com.gatobolso.updatecontacts.R
import com.gatobolso.updatecontacts.data.ContactsRepository
import com.gatobolso.updatecontacts.data.RootShellHelper
import com.gatobolso.updatecontacts.data.SavedPhotosStore
import com.gatobolso.updatecontacts.data.WhatsAppRootScanner
import com.gatobolso.updatecontacts.model.AutomationState
import com.gatobolso.updatecontacts.model.ContactEntry
import com.gatobolso.updatecontacts.model.MatchStatus
import com.gatobolso.updatecontacts.model.PhotoCandidate
import com.gatobolso.updatecontacts.model.SyncSettings
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.random.Random

class SyncForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var scanner: WhatsAppRootScanner
    private lateinit var contactsRepo: ContactsRepository
    private lateinit var processedStore: ProcessedContactsStore
    private lateinit var savedPhotosStore: SavedPhotosStore

    override fun onCreate() {
        super.onCreate()
        scanner = WhatsAppRootScanner(this)
        contactsRepo = ContactsRepository(this)
        processedStore = ProcessedContactsStore(this)
        savedPhotosStore = SavedPhotosStore(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                AutomationBus.requestStop()
                val activeJob = workerJob
                if (activeJob == null || !activeJob.isActive) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val queue = AutomationBus.pendingQueue
                val settings = AutomationBus.pendingSettings
                startAsForeground("Iniciando actualización HD (0/${queue.size})...")
                if (queue.isEmpty()) {
                    AutomationBus.finish(AutomationState.COMPLETED, 0, "No hay contactos en la cola.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startWorker(queue, settings)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        workerJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startWorker(queue: List<ContactEntry>, settings: SyncSettings) {
        workerJob?.cancel()
        acquireWakeLock()

        workerJob = serviceScope.launch {
            var processed = 0
            val total = queue.size
            val pkgInfo = WhatsAppPackageInfo.ALL.firstOrNull {
                it.packageName == settings.targetPackage
            } ?: WhatsAppPackageInfo.STANDARD

            // Track remote paths already assigned in this run to guarantee we never reuse a stale photo
            val capturedRemotePaths = mutableSetOf<String>()

            try {
                val hasRoot = RootShellHelper.checkRootAccess()
                if (!hasRoot) {
                    AutomationBus.finish(
                        AutomationState.CANCELLED,
                        0,
                        "No se concedió acceso root."
                    )
                    return@launch
                }

                if (WhatsAppAccessibilityService.instance == null) {
                    AutomationBus.finish(
                        AutomationState.CANCELLED,
                        0,
                        "El servicio de accesibilidad no está activado."
                    )
                    return@launch
                }

                AutomationBus.appendLog("Iniciando lote HD de $total contactos (${pkgInfo.displayName})")

                for ((index, contact) in queue.withIndex()) {
                    while (AutomationBus.paused && !AutomationBus.stopRequested) {
                        delay(400)
                    }
                    if (AutomationBus.stopRequested) break

                    val number = index + 1
                    val label = "$number/$total · ${contact.displayName}"
                    AutomationBus.markContactStatus(contact.id, MatchStatus.FETCHING_HD)
                    AutomationBus.updateStep(contact.displayName, "Abriendo chat ($number/$total)...", processed)
                    updateNotification("Procesando $label")

                    // Snapshot BEFORE opening this contact's chat
                    val beforeSnapshot = scanner.takeSnapshot(pkgInfo.packageName)

                    val launched = launchWhatsAppChat(contact, pkgInfo)
                    if (!launched) {
                        AutomationBus.incrementSkipped(contact.id, MatchStatus.ERROR, "No se pudo abrir chat")
                        AutomationBus.appendLog("ERROR abriendo chat de ${contact.displayName}")
                        processed++
                        continue
                    }

                    // Wait explicitly until WhatsApp is inside a real CONVERSATION screen (NOT Chats list!)
                    var inConversation = false
                    var notOnWhatsApp = false
                    val waitStart = System.currentTimeMillis()
                    while (!AutomationBus.stopRequested && System.currentTimeMillis() - waitStart < 5000L) {
                        val accNow = WhatsAppAccessibilityService.instance ?: break
                        if (accNow.hasNotOnWhatsAppDialog()) {
                            notOnWhatsApp = true
                            break
                        }
                        if (accNow.detectScreen(pkgInfo.packageName) == WhatsAppScreen.CONVERSATION) {
                            inConversation = true
                            break
                        }
                        delay(250L)
                    }

                    if (notOnWhatsApp) {
                        processedStore.markProcessed(contact.id)
                        AutomationBus.incrementSkipped(contact.id, MatchStatus.SKIPPED_NO_PHOTO, "No está en WhatsApp")
                        AutomationBus.appendLog("Omitido: ${contact.displayName} (no está en WhatsApp)")
                        WhatsAppAccessibilityService.instance?.navigateBack()
                        processed++
                        continue
                    }

                    if (!inConversation) {
                        val screenNow = WhatsAppAccessibilityService.instance?.detectScreen(pkgInfo.packageName)
                        AutomationBus.incrementSkipped(
                            contact.id,
                            MatchStatus.SKIPPED_NO_PHOTO,
                            "No abrió el chat ($screenNow)"
                        )
                        AutomationBus.appendLog("Omitido: ${contact.displayName} (pantalla=$screenNow)")
                        processed++
                        continue
                    }

                    delay(450L)
                    if (AutomationBus.stopRequested) break

                    val acc = WhatsAppAccessibilityService.instance
                    if (acc == null) {
                        AutomationBus.finish(AutomationState.CANCELLED, processed, "Accesibilidad desconectada.")
                        return@launch
                    }

                    val headerName = acc.getConversationHeaderText(pkgInfo.packageName)
                    AutomationBus.appendLog("Chat abierto [$number/$total]: esperado='${contact.displayName}' | WA='${headerName ?: "?"}'")

                    // Step 2: Tap chat header to open Contact Info and wait for CONTACT_INFO screen
                    AutomationBus.updateStep(contact.displayName, "Abriendo info del contacto...", processed)
                    acc.clickChatHeader(pkgInfo.packageName)

                    val inContactInfo = waitUntil(timeoutMs = 3500L, stepMs = 250L) {
                        val screen = WhatsAppAccessibilityService.instance?.detectScreen(pkgInfo.packageName)
                        screen == WhatsAppScreen.CONTACT_INFO || screen == WhatsAppScreen.PHOTO_VIEWER
                    }

                    if (!inContactInfo) {
                        AutomationBus.appendLog("No se abrió Info para ${contact.displayName}; probando caché existente...")
                        val existing = scanner.findBestExistingPhotoForContact(contact, pkgInfo.packageName)
                        if (existing != null) {
                            handleCapturedCandidate(contact, existing, settings)
                        } else {
                            AutomationBus.incrementSkipped(contact.id, MatchStatus.SKIPPED_NO_PHOTO, "No se abrió info")
                        }
                        processed++
                        continue
                    }

                    delay(400L)
                    if (AutomationBus.stopRequested) break

                    // Step 3: Tap profile photo to trigger full-resolution download into WhatsApp cache
                    AutomationBus.updateStep(contact.displayName, "Cargando foto en HD...", processed)
                    var clickedPhoto = acc.clickProfilePhoto(pkgInfo.packageName)
                    if (!clickedPhoto) {
                        delay(450L)
                        clickedPhoto = acc.clickProfilePhoto(pkgInfo.packageName)
                    }
                    if (!clickedPhoto) {
                        AutomationBus.appendLog("No se encontró avatar para pulsar en ${contact.displayName}")
                    }

                    // Step 4: Poll WhatsApp's private directories for the newly written/enlarged image
                    val timeoutMs = settings.hdWaitTimeoutSeconds.coerceIn(3, 15) * 1000L
                    val pollStart = System.currentTimeMillis()
                    var capturedPair = scanner.findUpdatedPhotoSince(
                        contact = contact,
                        packageName = pkgInfo.packageName,
                        beforeSnapshot = beforeSnapshot,
                        excludedPaths = capturedRemotePaths
                    )
                    var noPhotoDetected = false
                    var retriedPhotoTap = false

                    while (capturedPair == null &&
                        !AutomationBus.stopRequested &&
                        (System.currentTimeMillis() - pollStart) < timeoutMs
                    ) {
                        if (acc.hasNoPhotoIndicator()) {
                            noPhotoDetected = true
                            break
                        }
                        // If still on CONTACT_INFO after 1.3s, try tapping the profile photo once more
                        if (!retriedPhotoTap &&
                            System.currentTimeMillis() - pollStart > 1300L &&
                            acc.detectScreen(pkgInfo.packageName) == WhatsAppScreen.CONTACT_INFO
                        ) {
                            retriedPhotoTap = true
                            acc.clickProfilePhoto(pkgInfo.packageName)
                        }
                        delay(450L)
                        capturedPair = scanner.findUpdatedPhotoSince(
                            contact = contact,
                            packageName = pkgInfo.packageName,
                            beforeSnapshot = beforeSnapshot,
                            excludedPaths = capturedRemotePaths
                        )
                    }

                    var finalCandidate: PhotoCandidate? = null
                    if (capturedPair != null) {
                        delay(350L)
                        val refreshed = scanner.findUpdatedPhotoSince(
                            contact = contact,
                            packageName = pkgInfo.packageName,
                            beforeSnapshot = beforeSnapshot,
                            excludedPaths = capturedRemotePaths
                        )
                        val chosenPair = if (refreshed != null && refreshed.second.fileSizeBytes > capturedPair.second.fileSizeBytes) {
                            File(capturedPair.second.localFilePath).delete()
                            refreshed
                        } else {
                            capturedPair
                        }
                        capturedRemotePaths.add(chosenPair.first)
                        finalCandidate = chosenPair.second
                    } else if (!noPhotoDetected) {
                        // Fallback: maybe WhatsApp already had this exact contact's HD photo cached!
                        finalCandidate = scanner.findBestExistingPhotoForContact(contact, pkgInfo.packageName)
                    }

                    if (finalCandidate != null) {
                        handleCapturedCandidate(contact, finalCandidate, settings)
                    } else {
                        processedStore.markProcessed(contact.id)
                        val reason = if (noPhotoDetected) "Sin foto visible" else "Sin imagen en caché"
                        AutomationBus.incrementSkipped(contact.id, MatchStatus.SKIPPED_NO_PHOTO, reason)
                        AutomationBus.appendLog("Omitido: ${contact.displayName} ($reason)")
                    }

                    // Step 5: Close viewer gently if open; next contact launches with CLEAR_TASK anyway
                    if (!AutomationBus.stopRequested) {
                        val currentScreen = WhatsAppAccessibilityService.instance?.detectScreen(pkgInfo.packageName)
                        if (currentScreen == WhatsAppScreen.PHOTO_VIEWER) {
                            WhatsAppAccessibilityService.instance?.navigateBack()
                            delay(250L)
                        }
                    }

                    processed++
                    AutomationBus.updateStep(contact.displayName, "Esperando siguiente...", processed)

                    // Randomized pause between contacts (except after last one)
                    if (index < queue.lastIndex && !AutomationBus.stopRequested) {
                        val minSec = settings.delayMinSeconds.coerceAtLeast(1)
                        val maxSec = settings.delayMaxSeconds.coerceAtLeast(minSec)
                        val waitSec = if (maxSec == minSec) minSec else Random.nextInt(minSec, maxSec + 1)
                        updateNotification("Pausa (${waitSec}s) · $processed/$total")
                        var remainingMs = waitSec * 1000L
                        while (remainingMs > 0 && !AutomationBus.stopRequested) {
                            while (AutomationBus.paused && !AutomationBus.stopRequested) {
                                delay(400L)
                            }
                            val chunk = minOf(remainingMs, 500L)
                            delay(chunk)
                            remainingMs -= chunk
                        }
                    }
                }

                val snap = AutomationBus.snapshot.value
                val finalState = if (AutomationBus.stopRequested) AutomationState.CANCELLED else AutomationState.COMPLETED
                val summary = if (finalState == AutomationState.CANCELLED) {
                    "Detenido: ${snap.foundCount} fotos capturadas de $processed procesados."
                } else {
                    "Completado: ${snap.foundCount} fotos capturadas de $processed contactos."
                }

                // Close WhatsApp cleanly (dismiss photo viewer / contact info / chat),
                // return to UpdateContacts, and kill WhatsApp's background process.
                closeWhatsAppCleanly(pkgInfo.packageName)

                AutomationBus.finish(finalState, processed, summary)
            } catch (t: Throwable) {
                AutomationBus.finish(
                    AutomationState.CANCELLED,
                    processed,
                    "Error en la sesión: ${t.message ?: "desconocido"}"
                )
            } finally {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun handleCapturedCandidate(
        contact: ContactEntry,
        candidate: PhotoCandidate,
        settings: SyncSettings
    ) {
        val persisted = savedPhotosStore.savePhoto(candidate, File(candidate.localFilePath)).candidate
        var autoUpdated = false
        if (settings.autoApplyOnHdCapture && contact.writableRawContactId != null) {
            val res = contactsRepo.applyContactPhoto(
                contact.writableRawContactId,
                File(persisted.localFilePath)
            )
            autoUpdated = res.isSuccess
            if (autoUpdated) {
                savedPhotosStore.recordApplied(contact.id, persisted)
            }
        }
        AutomationBus.recordCandidate(contact.id, persisted, autoUpdated)
        processedStore.markProcessed(contact.id)
        AutomationBus.appendLog(
            "Foto [${persisted.source.label}]: ${contact.displayName} → ${persisted.matchedKey} (${persisted.resolutionLabel})" +
                if (autoUpdated) " · aplicada" else ""
        )
    }

    private suspend fun launchWhatsAppChat(contact: ContactEntry, pkgInfo: WhatsAppPackageInfo): Boolean {
        // 1. Best & cleanest: direct root `am start` to `.Conversation` with CLEAR_TASK and exact JID
        val jid = contact.whatsappJid
            ?.takeIf { it.contains("@") }
            ?: contact.normalizedPhones.firstOrNull()?.let { "$it@s.whatsapp.net" }

        if (jid != null) {
            val launchedDirect = RootShellHelper.launchWhatsAppConversationViaRoot(
                packageName = pkgInfo.packageName,
                jid = jid
            )
            if (launchedDirect) return true
        }

        // 2. Fallback: ContactsContract WhatsApp profile MIME URI
        if (contact.whatsappDataId != null) {
            val dataUri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, contact.whatsappDataId)
            val directIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(dataUri, pkgInfo.profileMimeType)
                setPackage(pkgInfo.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            val started = runCatching {
                startActivity(directIntent)
                true
            }.getOrDefault(false)
            if (started) return true
        }

        // 3. Fallback: api.whatsapp.com deep link with normalized digits
        val phone = contact.normalizedPhones.firstOrNull() ?: return false
        val uri: Uri = "https://api.whatsapp.com/send?phone=$phone".toUri()
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(pkgInfo.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        return runCatching {
            startActivity(fallbackIntent)
            true
        }.getOrDefault(false)
    }

    private suspend fun closeWhatsAppCleanly(packageName: String) {
        // 1. Step back out of PHOTO_VIEWER / CONTACT_INFO / CONVERSATION so no photo stays open
        val acc = WhatsAppAccessibilityService.instance
        if (acc != null) {
            repeat(6) {
                val screen = acc.detectScreen(packageName)
                if (screen == WhatsAppScreen.NOT_FOREGROUND) return@repeat
                acc.navigateBack()
                delay(300L)
            }
        }

        // 2. Return user to UpdateContacts
        runCatching {
            startActivity(
                Intent(this@SyncForegroundService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
        }
        delay(350L)

        // 3. Kill WhatsApp's background process via root (keeps push notifications working)
        RootShellHelper.killBackgroundAppViaRoot(packageName)
    }

    private suspend fun waitUntil(timeoutMs: Long, stepMs: Long, condition: () -> Boolean): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (AutomationBus.stopRequested) return false
            if (condition()) return true
            delay(stepMs)
        }
        return false
    }

    private fun startAsForeground(contentText: String) {
        val notification = buildNotification(contentText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SyncForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                0,
                getString(R.string.notification_action_stop),
                stopIntent
            )
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_sync),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_sync_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:WhatsAppHdSync")
            .apply { acquire(15 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.gatobolso.updatecontacts.ACTION_START_HD_SYNC"
        const val ACTION_STOP = "com.gatobolso.updatecontacts.ACTION_STOP_HD_SYNC"
        private const val CHANNEL_ID = "wa_hd_sync_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: android.content.Context) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: android.content.Context) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
