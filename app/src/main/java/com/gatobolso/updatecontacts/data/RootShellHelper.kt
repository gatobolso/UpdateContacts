package com.gatobolso.updatecontacts.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.gatobolso.updatecontacts.model.RemoteFileSnapshot
import com.gatobolso.updatecontacts.model.WhatsAppPackageInfo
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.io.SuFile
import com.topjohnwu.superuser.io.SuFileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object RootShellHelper {

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val cached = Shell.getCachedShell()
            if (cached != null && !cached.isRoot) {
                runCatching { cached.close() }
            }
            val shell = Shell.getShell()
            shell.isRoot
        }.getOrDefault(false)
    }

    fun detectInstalledWhatsAppPackages(context: Context): List<WhatsAppPackageInfo> {
        val pm = context.packageManager
        return WhatsAppPackageInfo.ALL.filter { info ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(info.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(info.packageName, 0)
                }
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Lists image files in the provided directories using a single root shell call.
     * Supports standard toybox find/stat output on Android.
     */
    suspend fun listImageFiles(directories: List<String>): List<RemoteFileSnapshot> =
        withContext(Dispatchers.IO) {
            if (directories.isEmpty()) return@withContext emptyList()
            val validDirs = directories
                .distinct()
                .filter { it.startsWith("/") && !it.contains("'") }
            if (validDirs.isEmpty()) return@withContext emptyList()

            val results = LinkedHashMap<String, RemoteFileSnapshot>()
            val existingDirs = validDirs.joinToString(" ") { "'$it'" }

            val command = buildString {
                append("for d in ")
                append(existingDirs)
                append("; do [ -d \"\$d\" ] && find \"\$d\" -maxdepth 2 -type f ")
                append("\\( -name '*.j' -o -name '*.jpg' -o -name '*.jpeg' -o -name '*.png' -o -name '*.webp' \\) ")
                append("-exec stat -c '%s|%Y|%n' {} + 2>/dev/null; done")
            }

            val output = runCatching { Shell.cmd(command).exec() }.getOrNull() ?: return@withContext emptyList()
            for (line in output.out) {
                val parts = line.split('|', limit = 3)
                if (parts.size != 3) continue
                val size = parts[0].trim().toLongOrNull() ?: continue
                val mtime = parts[1].trim().toLongOrNull() ?: 0L
                val path = parts[2].trim()
                if (size > 0L && path.startsWith("/")) {
                    results[path] = RemoteFileSnapshot(path, size, mtime)
                }
            }
            results.values.toList()
        }

    suspend fun inspectDirectories(directories: List<String>): List<String> =
        withContext(Dispatchers.IO) {
            val lines = mutableListOf<String>()
            for (dir in directories.distinct()) {
                if (dir.contains("'")) continue
                val res = Shell.cmd(
                    "if [ -d '$dir' ]; then echo \"OK|$(find '$dir' -maxdepth 2 -type f 2>/dev/null | wc -l)\"; else echo \"MISSING|0\"; fi"
                ).exec()
                val raw = res.out.firstOrNull() ?: "ERR|0"
                lines.add("$dir -> $raw")
            }
            lines
        }

    suspend fun copyRemoteFileToLocal(remotePath: String, destFile: File): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                destFile.parentFile?.mkdirs()
                val remote = SuFile(remotePath)
                if (!remote.exists() || !remote.isFile) return@runCatching false

                SuFileInputStream.open(remote).use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    }
                }
                destFile.exists() && destFile.length() > 0L
            }.getOrDefault(false)
        }

    suspend fun launchWhatsAppConversationViaRoot(
        packageName: String,
        jid: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (packageName.contains("'") || jid.contains("'") || jid.isBlank()) {
            return@withContext false
        }
        // FLAG_ACTIVITY_NEW_TASK (0x10000000) | FLAG_ACTIVITY_CLEAR_TASK (0x00008000)
        // Ensures WhatsApp discards any previous chat/profile viewer and opens this exact JID fresh.
        val cmd = "am start -n '$packageName/.Conversation' --es jid '$jid' -f 0x10008000"
        runCatching {
            val res = Shell.cmd(cmd).exec()
            val combined = (res.out + res.err).joinToString(" ")
            res.isSuccess &&
                !combined.contains("Error", ignoreCase = true) &&
                !combined.contains("Exception", ignoreCase = true)
        }.getOrDefault(false)
    }

    suspend fun pressBackKey(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Shell.cmd("input keyevent KEYCODE_BACK").exec().isSuccess
        }.getOrDefault(false)
    }

    /**
     * Kills an app's background process via root without setting Android's stopped flag,
     * so push notifications keep working normally.
     */
    suspend fun killBackgroundAppViaRoot(packageName: String): Boolean = withContext(Dispatchers.IO) {
        if (packageName.isBlank() || packageName.contains("'")) return@withContext false
        runCatching {
            Shell.cmd("am kill '$packageName'").exec().isSuccess
        }.getOrDefault(false)
    }

    /**
     * Unlocks restricted settings (Android 13+/HyperOS) and enables the given
     * AccessibilityService via root while preserving all other enabled services.
     */
    suspend fun enableAccessibilityServiceViaRoot(
        packageName: String,
        serviceClassName: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (packageName.isBlank() || serviceClassName.isBlank() ||
            packageName.contains("'") || serviceClassName.contains("'")
        ) {
            return@withContext false
        }
        val fullComponent = "$packageName/$serviceClassName"
        val shortComponent = if (serviceClassName.startsWith("$packageName.")) {
            "$packageName/${serviceClassName.removePrefix(packageName)}"
        } else {
            fullComponent
        }

        runCatching {
            // Allow restricted settings on Android 13–16 / HyperOS (may fail harmlessly on older APIs)
            Shell.cmd("appops set '$packageName' ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null").exec()

            val currentOut = Shell.cmd("settings get secure enabled_accessibility_services").exec()
            val raw = currentOut.out.firstOrNull()?.trim().orEmpty()
            val existing = raw
                .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?.split(':')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?.toMutableList()
                ?: mutableListOf()

            val alreadyPresent = existing.any {
                it.equals(fullComponent, ignoreCase = true) ||
                    it.equals(shortComponent, ignoreCase = true)
            }
            if (!alreadyPresent) {
                existing.add(fullComponent)
            }

            val updatedList = existing.joinToString(":")
            val putServices = Shell.cmd(
                "settings put secure enabled_accessibility_services '$updatedList'"
            ).exec()
            val enableMaster = Shell.cmd(
                "settings put secure accessibility_enabled 1"
            ).exec()
            putServices.isSuccess && enableMaster.isSuccess
        }.getOrDefault(false)
    }

    suspend fun tapCoordinates(x: Int, y: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Shell.cmd("input tap $x $y").exec().isSuccess
        }.getOrDefault(false)
    }
}
