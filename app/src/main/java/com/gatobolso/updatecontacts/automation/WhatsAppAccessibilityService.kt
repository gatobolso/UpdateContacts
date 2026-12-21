package com.gatobolso.updatecontacts.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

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

        // 3. Fullscreen photo viewer: very large ImageView spanning most of screen width
        val metrics = resources.displayMetrics
        var hasFullScreenImage = false
        collectNodes(root) { node ->
            if (hasFullScreenImage) return@collectNodes
            val id = node.viewIdResourceName.orEmpty().lowercase()
            val cls = node.className?.toString().orEmpty()
            if (id.contains("photo_view") || id.contains("profile_photo_image")) {
                hasFullScreenImage = true
                return@collectNodes
            }
            if (cls.contains("ImageView", ignoreCase = true)) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() >= metrics.widthPixels * 0.8f && r.height() >= metrics.widthPixels * 0.7f) {
                    hasFullScreenImage = true
                }
            }
        }
        if (hasFullScreenImage) return WhatsAppScreen.PHOTO_VIEWER

        // 4. Contact Info screen: contact photo/avatar or info action buttons
        val hasContactPhoto = findFirstByViewIds(
            root,
            listOf(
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
     */
    fun clickProfilePhoto(targetPackage: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != targetPackage) return false
        val screen = detectScreen(targetPackage)
        if (screen == WhatsAppScreen.CHATS_LIST || screen == WhatsAppScreen.CONVERSATION) {
            return false
        }

        val target = findProfilePhotoNode(root, targetPackage) ?: return false
        return clickNodeOrTapCenter(target)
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

    private fun findProfilePhotoNode(
        root: AccessibilityNodeInfo,
        targetPackage: String
    ): AccessibilityNodeInfo? {
        val photoIds = listOf(
            "$targetPackage:id/contact_photo",
            "$targetPackage:id/profile_photo",
            "$targetPackage:id/contact_info_photo",
            "$targetPackage:id/avatar",
            "$targetPackage:id/picture"
        )
        for (id in photoIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val target = nodes?.firstOrNull {
                val r = Rect()
                it.getBoundsInScreen(r)
                r.width() >= 100 && r.height() >= 100
            }
            if (target != null) return target
        }

        // Structural fallback: largest roughly-square ImageView in top half of Contact Info screen
        val metrics = resources.displayMetrics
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
