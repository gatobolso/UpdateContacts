package com.gatobolso.updatecontacts.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

sealed class ScreenshotCaptureResult {
    data class Success(val file: File, val width: Int, val height: Int) : ScreenshotCaptureResult()
    data class NoPhoto(val reason: String) : ScreenshotCaptureResult()
    data class Retry(val reason: String) : ScreenshotCaptureResult()
    data class Failed(val reason: String) : ScreenshotCaptureResult()
}

enum class WhatsAppScreen {
    NOT_FOREGROUND,
    CONVERSATION,
    CONTACT_INFO,
    PHOTO_VIEWER,
    CHATS_LIST,
    DIALOG_OR_OTHER
}

class WhatsAppAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Active inspection is driven on demand by SyncForegroundService.
    }

    override fun onInterrupt() {
        // Nothing to release.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
            _isConnected.value = false
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            _isConnected.value = false
        }
        super.onDestroy()
    }

    fun isPackageInForeground(targetPackage: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return root.packageName?.toString() == targetPackage
    }

    fun detectScreen(targetPackage: String): WhatsAppScreen {
        val root = rootInActiveWindow ?: return WhatsAppScreen.NOT_FOREGROUND
        if (root.packageName?.toString() != targetPackage) return WhatsAppScreen.NOT_FOREGROUND

        // 1. Conversation screen: message input box or conversation contact name header
        val hasEntry = findFirstByViewIds(
            root,
            listOf(
                "$targetPackage:id/entry",
                "$targetPackage:id/conversation_contact_name",
                "$targetPackage:id/conversation_contact_name_tv",
                "$targetPackage:id/conversation_toolbar_name",
                "$targetPackage:id/conversation_contact"
            )
        ) != null
        if (hasEntry) return WhatsAppScreen.CONVERSATION

        // 2. Chats list screen: fab + conversations list / pager / search bar (never tap header here!)
        val hasHomeIndicator = findFirstByViewIds(
            root,
            listOf(
                "$targetPackage:id/conversations_row_contact_name",
                "$targetPackage:id/conversations_list",
                "$targetPackage:id/pager",
                "$targetPackage:id/fab"
            )
        ) != null
        if (hasHomeIndicator) return WhatsAppScreen.CHATS_LIST

        // 3. Fullscreen photo viewer: very large photo node (photo_view / profile_photo_image / picture)
        //    regardless of custom class name, or any large ImageView / PhotoView spanning most of screen width
        val metrics = resources.displayMetrics
        var hasFullScreenImage = false
        collectNodes(root) { node ->
            if (hasFullScreenImage) return@collectNodes
            val id = node.viewIdResourceName.orEmpty().lowercase()
            val cls = node.className?.toString().orEmpty()
            val r = Rect()
            node.getBoundsInScreen(r)
            val isFullscreenPhotoId = id.contains("photo_view") ||
                id.contains("profile_photo_image") ||
                id.endsWith(":id/picture")
            if (isFullscreenPhotoId &&
                r.width() >= metrics.widthPixels * 0.7f &&
                r.height() >= metrics.widthPixels * 0.7f
            ) {
                hasFullScreenImage = true
                return@collectNodes
            }
            if ((cls.contains("ImageView", ignoreCase = true) || cls.contains("PhotoView", ignoreCase = true)) &&
                r.width() >= metrics.widthPixels * 0.8f &&
                r.height() >= metrics.widthPixels * 0.7f
            ) {
                hasFullScreenImage = true
            }
        }
        if (hasFullScreenImage) return WhatsAppScreen.PHOTO_VIEWER

        // 4. Contact Info screen: contact photo/avatar or info action buttons
        val hasContactPhoto = findFirstByViewIds(
            root,
            listOf(
                "$targetPackage:id/wds_profile_picture",
                "$targetPackage:id/contact_photo",
                "$targetPackage:id/profile_photo",
                "$targetPackage:id/contact_info_photo",
                "$targetPackage:id/avatar",
                "$targetPackage:id/contact_info_scroll"
            )
        ) != null || findProfilePhotoNode(root, targetPackage) != null
        if (hasContactPhoto) return WhatsAppScreen.CONTACT_INFO

        return WhatsAppScreen.DIALOG_OR_OTHER
    }

    fun getConversationHeaderText(targetPackage: String): String? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetPackage) return null
        val node = findFirstByViewIds(
            root,
            listOf(
                "$targetPackage:id/conversation_contact_name",
                "$targetPackage:id/conversation_contact_name_tv",
                "$targetPackage:id/conversation_toolbar_name"
            )
        )
        return node?.text?.toString()?.takeIf { it.isNotBlank() }
    }

    /**
     * Taps the conversation header ONLY when we are actually inside a chat conversation
     * (never on the Chats list, which previously caused tapping the first chat!).
     */
    fun clickChatHeader(targetPackage: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != targetPackage) return false
        if (detectScreen(targetPackage) != WhatsAppScreen.CONVERSATION) return false

        val headerIds = listOf(
            "$targetPackage:id/conversation_contact_name",
            "$targetPackage:id/conversation_contact_name_tv",
            "$targetPackage:id/conversation_contact",
            "$targetPackage:id/conversation_toolbar_name",
            "$targetPackage:id/contact_name"
        )
        val byId = findFirstByViewIds(root, headerIds)
        if (byId != null && clickNodeOrParent(byId)) {
            return true
        }

        // Structural fallback strictly inside CONVERSATION screen top bar
        val metrics = resources.displayMetrics
        val maxTop = (metrics.heightPixels * 0.14f).toInt()
        val minX = (metrics.widthPixels * 0.16f).toInt()
        val maxX = (metrics.widthPixels * 0.72f).toInt()

        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root) { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val inHeader = rect.top in 0..maxTop &&
                rect.bottom > rect.top &&
                rect.centerX() in minX..maxX &&
                rect.width() > metrics.widthPixels * 0.12f
            if (inHeader && (node.isClickable || !node.text.isNullOrBlank())) {
                candidates.add(node)
            }
        }

        val best = candidates.firstOrNull { !it.text.isNullOrBlank() } ?: candidates.firstOrNull()
        if (best != null && clickNodeOrParent(best)) {
            return true
        }

        // Safe fallback only because we already confirmed we are inside CONVERSATION
        val tapX = metrics.widthPixels * 0.42f
        val tapY = metrics.heightPixels * 0.085f
        return dispatchTap(tapX, tapY)
    }

    /**
     * Taps the profile picture on the Contact Info screen so WhatsApp loads it in full resolution.
     * Pass forceGesture = true on retry to bypass nodes that swallow Accessibility ACTION_CLICK.
     */
    fun clickProfilePhoto(targetPackage: String, forceGesture: Boolean = false): String {
        val root = rootInActiveWindow ?: return "sin root"
        if (root.packageName?.toString() != targetPackage) return "otro pkg (${root.packageName})"
        val screen = detectScreen(targetPackage)
        if (screen == WhatsAppScreen.CHATS_LIST || screen == WhatsAppScreen.CONVERSATION) {
            return "pantalla=$screen"
        }

        val target = findProfilePhotoNode(root, targetPackage) ?: return "avatar no encontrado"
        val r = Rect()
        target.getBoundsInScreen(r)
        val id = target.viewIdResourceName?.substringAfterLast('/') ?: target.className?.toString()?.substringAfterLast('.').orEmpty()
        val ok = if (forceGesture) {
            if (!r.isEmpty) dispatchTap(r.exactCenterX(), r.exactCenterY()) else false
        } else {
            clickNodeOrTapCenter(target)
        }
        val mode = if (forceGesture) "tap" else "click"
        return "$mode($id ${r.width()}x${r.height()} @${r.centerX()},${r.centerY()})=$ok"
    }

    fun hasNoPhotoIndicator(): Boolean {
        val root = rootInActiveWindow ?: return false
        val phrases = listOf(
            "sin foto",
            "no profile photo",
            "no hay foto",
            "sin imagen"
        )
        return containsAnyPhrase(root, phrases)
    }

    fun hasNotOnWhatsAppDialog(): Boolean {
        val root = rootInActiveWindow ?: return false
        val phrases = listOf(
            "no está en whatsapp",
            "no esta en whatsapp",
            "isn't on whatsapp",
            "is not on whatsapp",
            "no es válido",
            "invalid phone"
        )
        return containsAnyPhrase(root, phrases)
    }

    fun navigateBack(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    /**
     * Captures the small circular profile avatar directly from the CONVERSATION top toolbar
     * via AccessibilityService.takeScreenshot (Android 11+ / API 30+).
     * Regular chat screens normally do NOT set FLAG_SECURE, unlike Contact Info / ViewProfilePhoto.
     */
    suspend fun captureAvatarFromConversation(
        targetPackage: String,
        outputFile: File
    ): ScreenshotCaptureResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ScreenshotCaptureResult.Failed("Requiere Android 11 o superior")
        }
        val root = rootInActiveWindow ?: return ScreenshotCaptureResult.Retry("Ventana no disponible")
        if (root.packageName?.toString() != targetPackage) {
            return ScreenshotCaptureResult.Retry("WhatsApp no está en primer plano")
        }
        val screen = detectScreen(targetPackage)
        if (screen != WhatsAppScreen.CONVERSATION) {
            return ScreenshotCaptureResult.Retry("No está en el chat (pantalla=$screen)")
        }
        val avatarNode = findConversationAvatarNode(root, targetPackage)
            ?: return ScreenshotCaptureResult.Retry("Avatar no encontrado en barra de chat")
        val avatarRect = Rect()
        avatarNode.getBoundsInScreen(avatarRect)
        if (avatarRect.isEmpty || avatarRect.width() < 48 || avatarRect.height() < 48) {
            return ScreenshotCaptureResult.Retry("Dimensiones de avatar inválidas")
        }

        val (rawBitmap, errorCode) = takeScreenshotBitmap()
        if (rawBitmap == null) {
            val reason = screenshotErrorReason(errorCode)
            return if (errorCode == ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ||
                errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
            ) {
                ScreenshotCaptureResult.Failed(reason)
            } else {
                ScreenshotCaptureResult.Retry(reason)
            }
        }

        return withContext(Dispatchers.Default) {
            var cropped: Bitmap? = null
            try {
                val (rawNonBlack, _, _) = analyzeBitmapStats(rawBitmap)
                if (rawNonBlack <= 0) {
                    return@withContext ScreenshotCaptureResult.Failed("Chat protegido (FLAG_SECURE)")
                }

                val left = avatarRect.left.coerceIn(0, rawBitmap.width - 1)
                val top = avatarRect.top.coerceIn(0, rawBitmap.height - 1)
                val width = avatarRect.width().coerceAtMost(rawBitmap.width - left)
                val height = avatarRect.height().coerceAtMost(rawBitmap.height - top)
                if (width < 48 || height < 48) {
                    return@withContext ScreenshotCaptureResult.Retry("Recorte inválido")
                }

                val crop = Bitmap.createBitmap(rawBitmap, left, top, width, height)
                cropped = crop
                val (cropNonBlack, cropVar, _) = analyzeBitmapStats(crop)
                if (cropNonBlack < 5 || cropVar < 12) {
                    return@withContext ScreenshotCaptureResult.Retry("Avatar vacío/cargando")
                }

                if (isDefaultPlaceholderAvatar(crop)) {
                    return@withContext ScreenshotCaptureResult.NoPhoto("Sin foto visible")
                }

                val saved = withContext(Dispatchers.IO) {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { out ->
                        crop.compress(Bitmap.CompressFormat.JPEG, 95, out)
                    }
                }
                if (!saved) {
                    return@withContext ScreenshotCaptureResult.Retry("No se pudo guardar JPEG")
                }
                if (!outputFile.exists() || outputFile.length() < 512L) {
                    outputFile.delete()
                    return@withContext ScreenshotCaptureResult.Retry("Archivo vacío")
                }

                ScreenshotCaptureResult.Success(
                    file = outputFile,
                    width = crop.width,
                    height = crop.height
                )
            } finally {
                if (cropped != null && cropped !== rawBitmap) {
                    cropped.recycle()
                }
                rawBitmap.recycle()
            }
        }
    }

    /**
     * Detects WhatsApp's default "no profile photo" circular silhouette in a theme- and
     * color-independent way: flat uniform outer ring + low foreground fraction + high
     * left-right mirror symmetry.
     */
    private fun isDefaultPlaceholderAvatar(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val cx = (w - 1) / 2f
        val cy = (h - 1) / 2f
        val radius = min(w, h) / 2f
        if (radius < 16f) return false

        val step = if (min(w, h) > 180) 3 else 2
        val ringR = ArrayList<Int>(512)
        val ringG = ArrayList<Int>(512)
        val ringB = ArrayList<Int>(512)
        val ringPixels = ArrayList<Int>(512)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val dx = (x - cx) / radius
                val dy = (y - cy) / radius
                val dSq = dx * dx + dy * dy
                if (dSq in 0.36f..0.7744f) { // 0.60..0.88
                    val p = bitmap.getPixel(x, y)
                    ringR.add(Color.red(p))
                    ringG.add(Color.green(p))
                    ringB.add(Color.blue(p))
                    ringPixels.add(p)
                }
                x += step
            }
            y += step
        }

        if (ringPixels.isEmpty()) return false
        ringR.sort()
        ringG.sort()
        ringB.sort()
        val medR = ringR[ringR.size / 2]
        val medG = ringG[ringG.size / 2]
        val medB = ringB[ringB.size / 2]

        var ringMatch = 0
        for (p in ringPixels) {
            if (isNearColor(p, medR, medG, medB, 18)) ringMatch++
        }
        val ringPct = (ringMatch * 100) / ringPixels.size

        var inCount = 0
        var fgCount = 0
        var symMatch = 0
        y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val dx = (x - cx) / radius
                val dy = (y - cy) / radius
                if ((dx * dx + dy * dy) <= 0.7225f) { // <= 0.85
                    inCount++
                    val p = bitmap.getPixel(x, y)
                    if (!isNearColor(p, medR, medG, medB, 22)) fgCount++
                    val mx = (w - 1 - x).coerceIn(0, w - 1)
                    val mp = bitmap.getPixel(mx, y)
                    if (isNearColor(p, Color.red(mp), Color.green(mp), Color.blue(mp), 20)) {
                        symMatch++
                    }
                }
                x += step
            }
            y += step
        }
        if (inCount == 0) return false
        val fgPct = (fgCount * 100) / inCount
        val symPct = (symMatch * 100) / inCount
        return ringPct >= 92 && fgPct <= 38 && symPct >= 85
    }

    private fun findConversationAvatarNode(
        root: AccessibilityNodeInfo,
        targetPackage: String
    ): AccessibilityNodeInfo? {
        val metrics = resources.displayMetrics
        val maxBottom = (metrics.heightPixels * 0.16f).toInt()
        val maxRight = (metrics.widthPixels * 0.45f).toInt()
        val minSize = 48
        val maxSize = 260

        val avatarIds = listOf(
            "$targetPackage:id/contact_photo",
            "$targetPackage:id/conversation_contact_photo",
            "$targetPackage:id/toolbar_profile_picture",
            "$targetPackage:id/wds_profile_picture",
            "$targetPackage:id/profile_photo",
            "$targetPackage:id/avatar"
        )
        for (id in avatarIds) {
            val found = root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull { node ->
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.top < 0 || r.bottom > maxBottom || r.centerX() > maxRight) return@firstOrNull false
                if (r.width() !in minSize..maxSize || r.height() !in minSize..maxSize) return@firstOrNull false
                val ratio = r.width().toFloat() / r.height().toFloat()
                abs(ratio - 1f) <= 0.45f
            }
            if (found != null) return found
        }

        // Structural fallback: look immediately left of the conversation header name
        val headerNode = findFirstByViewIds(
            root,
            listOf(
                "$targetPackage:id/conversation_contact_name",
                "$targetPackage:id/conversation_contact_name_tv",
                "$targetPackage:id/conversation_toolbar_name"
            )
        )
        val headerRect = Rect().also { r -> headerNode?.getBoundsInScreen(r) }
        val backPhrases = listOf("atrás", "atras", "back", "navigate up", "desplazarse hacia arriba", "volver")

        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()
        collectNodes(root) { node ->
            val cls = node.className?.toString().orEmpty()
            val id = node.viewIdResourceName.orEmpty().lowercase()
            val isImageLike = cls.contains("ImageView", ignoreCase = true) ||
                cls.contains("ImageButton", ignoreCase = true) ||
                id.contains("photo") ||
                id.contains("avatar")
            if (!isImageLike) return@collectNodes

            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            if (backPhrases.any { desc.contains(it) }) return@collectNodes

            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.top < 0 || r.bottom > maxBottom || r.centerX() > maxRight) return@collectNodes
            if (r.width() !in minSize..maxSize || r.height() !in minSize..maxSize) return@collectNodes
            val ratio = r.width().toFloat() / r.height().toFloat()
            if (abs(ratio - 1f) > 0.45f) return@collectNodes
            if (!headerRect.isEmpty && r.left >= headerRect.left) return@collectNodes
            // Skip very far-left back button when header bounds aren't known
            if (headerRect.isEmpty && r.left < (metrics.widthPixels * 0.06f).toInt()) return@collectNodes

            candidates.add(node to r)
        }

        // Prefer the candidate closest to (just left of) the contact name header, then largest area
        return candidates
            .sortedWith(
                compareByDescending<Pair<AccessibilityNodeInfo, Rect>> { it.second.right }
                    .thenByDescending { it.second.width().toLong() * it.second.height().toLong() }
            )
            .firstOrNull()
            ?.first
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeScreenshotBitmap(): Pair<Bitmap?, Int> =
        suspendCancellableCoroutine { cont ->
            val executor = ContextCompat.getMainExecutor(this)
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        val bmp = runCatching {
                            val wrapped = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            wrapped?.copy(Bitmap.Config.ARGB_8888, false).also {
                                wrapped?.recycle()
                            }
                        }.getOrNull()
                        hwBuffer.close()
                        if (cont.isActive) {
                            cont.resume(bmp to if (bmp != null) 0 else -1)
                        } else {
                            bmp?.recycle()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null to errorCode)
                    }
                }
            )
        }

    private fun screenshotErrorReason(errorCode: Int): String = when (errorCode) {
        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Límite temporal de captura"
        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "Sin permiso de captura"
        ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "Error interno de captura"
        ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "Pantalla inválida"
        ERROR_TAKE_SCREENSHOT_INVALID_WINDOW -> "Ventana inválida"
        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "Ventana protegida (FLAG_SECURE)"
        else -> "Captura fallida ($errorCode)"
    }

    private fun analyzeBitmapStats(bitmap: Bitmap): Triple<Int, Int, String> {
        val grid = 12
        var nonBlack = 0
        var sumLuma = 0L
        var sumSqLuma = 0L
        val total = grid * grid
        for (gy in 0 until grid) {
            val py = ((gy + 0.5f) * bitmap.height / grid).toInt().coerceIn(0, bitmap.height - 1)
            for (gx in 0 until grid) {
                val px = ((gx + 0.5f) * bitmap.width / grid).toInt().coerceIn(0, bitmap.width - 1)
                val p = bitmap.getPixel(px, py)
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                if (!isNearColor(p, 0, 0, 0, 18)) {
                    nonBlack++
                }
                val luma = (299 * r + 587 * g + 114 * b) / 1000
                sumLuma += luma
                sumSqLuma += luma.toLong() * luma.toLong()
            }
        }
        val nonBlackPct = (nonBlack * 100) / total
        val mean = sumLuma.toFloat() / total
        val variance = max(0f, (sumSqLuma.toFloat() / total) - (mean * mean)).toInt()
        return Triple(nonBlackPct, variance, "nonBlack=${nonBlackPct}%, var=$variance")
    }

    private fun isNearColor(pixel: Int, r: Int, g: Int, b: Int, tolerance: Int): Boolean {
        return abs(Color.red(pixel) - r) <= tolerance &&
            abs(Color.green(pixel) - g) <= tolerance &&
            abs(Color.blue(pixel) - b) <= tolerance
    }

    private fun findProfilePhotoNode(
        root: AccessibilityNodeInfo,
        targetPackage: String
    ): AccessibilityNodeInfo? {
        val metrics = resources.displayMetrics
        val maxContactInfoHeight = (metrics.heightPixels * 0.55f).toInt()
        val photoIds = listOf(
            "$targetPackage:id/wds_profile_picture",
            "$targetPackage:id/contact_photo",
            "$targetPackage:id/profile_photo",
            "$targetPackage:id/contact_info_photo",
            "$targetPackage:id/avatar",
            "$targetPackage:id/picture"
        )
        for (id in photoIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
            val squareNodes = nodes.filter {
                val r = Rect()
                it.getBoundsInScreen(r)
                if (r.width() < 100 || r.height() < 100) return@filter false
                // Never treat a fullscreen photo viewer node (e.g. 1080x1995) as a Contact Info avatar!
                if (r.height() > maxContactInfoHeight) return@filter false
                val ratio = r.width().toFloat() / r.height().toFloat()
                // Skip wide business cover banners (e.g. 1080x497)
                abs(ratio - 1f) <= 0.55f
            }
            val target = squareNodes.firstOrNull { it.isClickable } ?: squareNodes.firstOrNull()
            if (target != null) return target
        }

        // Structural fallback: largest roughly-square ImageView in top half of Contact Info screen
        val maxBottom = (metrics.heightPixels * 0.52f).toInt()
        val minSize = (metrics.widthPixels * 0.16f).toInt()

        var bestNode: AccessibilityNodeInfo? = null
        var bestArea = 0L

        collectNodes(root) { node ->
            val cls = node.className?.toString().orEmpty()
            if (!cls.contains("ImageView", ignoreCase = true) &&
                !cls.contains("ImageButton", ignoreCase = true)
            ) return@collectNodes

            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.top < 0 || r.bottom > maxBottom) return@collectNodes
            if (r.width() < minSize || r.height() < minSize) return@collectNodes

            val ratio = r.width().toFloat() / r.height().toFloat()
            if (abs(ratio - 1f) > 0.55f) return@collectNodes

            val area = r.width().toLong() * r.height().toLong()
            if (area > bestArea) {
                bestArea = area
                bestNode = node
            }
        }
        return bestNode
    }

    private fun findFirstByViewIds(
        root: AccessibilityNodeInfo,
        ids: List<String>
    ): AccessibilityNodeInfo? {
        for (id in ids) {
            val found = root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun containsAnyPhrase(root: AccessibilityNodeInfo, phrases: List<String>): Boolean {
        var found = false
        collectNodes(root) { node ->
            if (found) return@collectNodes
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            if (phrases.any { text.contains(it) || desc.contains(it) }) {
                found = true
            }
        }
        return found
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        val r = Rect()
        node.getBoundsInScreen(r)
        return if (!r.isEmpty) dispatchTap(r.exactCenterX(), r.exactCenterY()) else false
    }

    private fun clickNodeOrTapCenter(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val r = Rect()
        node.getBoundsInScreen(r)
        return if (!r.isEmpty) dispatchTap(r.exactCenterX(), r.exactCenterY()) else false
    }

    private fun dispatchTap(x: Float, y: Float): Boolean {
        if (x <= 0f || y <= 0f) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Unit
    ) {
        if (node == null) return
        predicate(node)
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), predicate)
        }
    }

    companion object {
        @Volatile
        var instance: WhatsAppAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
