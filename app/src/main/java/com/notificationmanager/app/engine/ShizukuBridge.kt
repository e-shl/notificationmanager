package com.notificationmanager.app.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

data class NotificationListenerEntry(
    val packageName: String,
    val className: String,
    val sources: String,
    val flags: String,
    val isSystem: Boolean
) {
    fun formatDisplay(): String {
        val base = if (className.isNotEmpty()) "$packageName ($className)" else packageName
        return "$base [$sources | $flags]"
    }
}

object ShizukuBridge {

    private val FALLBACK_SYSTEM_PACKAGES = setOf("android", "com.google.android.ext.services", "a2")

    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun runShell(command: String): String = try {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        process.waitFor()
        output
    } catch (_: Throwable) {
        ""
    }

    private fun inspectPackage(context: Context, pkg: String): Pair<Boolean, String> {
        if (pkg in FALLBACK_SYSTEM_PACKAGES || pkg.startsWith("com.android.")) {
            val sysFlags = try {
                val info = context.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                buildFlagsList(info)
            } catch (_: Throwable) {
                "SYSTEM_CORE"
            }
            return Pair(true, sysFlags)
        }
        return try {
            val info = context.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            val isSys = (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            Pair(isSys, buildFlagsList(info))
        } catch (_: Throwable) {
            if (isAvailable()) {
                val pkgDump = runShell("dumpsys package $pkg")
                val flagsLine = pkgDump.lines().firstOrNull { it.trim().startsWith("flags=[") }?.trim().orEmpty()
                if (flagsLine.isNotEmpty()) {
                    val isSys = flagsLine.contains("SYSTEM") || flagsLine.contains("UPDATED_SYSTEM_APP")
                    val rawTokens = flagsLine.substringAfter("[").substringBefore("]").trim().split(Regex("""\s+"""))
                        .filter { it.isNotEmpty() }
                    val label = if (isSys) rawTokens.joinToString(", ") else (listOf("USER_APP") + rawTokens).joinToString(", ")
                    return Pair(isSys, label)
                }
            }
            Pair(false, "USER_APP (restricted)")
        }
    }

    private fun buildFlagsList(info: ApplicationInfo): String {
        val tags = mutableListOf<String>()
        if ((info.flags and ApplicationInfo.FLAG_SYSTEM) != 0) tags.add("FLAG_SYSTEM")
        if ((info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) tags.add("FLAG_UPDATED_SYSTEM_APP")
        if (tags.isEmpty()) tags.add("USER_APP")
        if ((info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0) tags.add("FLAG_PERSISTENT")
        if ((info.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) tags.add("FLAG_DEBUGGABLE")
        if ((info.flags and ApplicationInfo.FLAG_STOPPED) != 0) tags.add("FLAG_STOPPED")
        return tags.joinToString(", ")
    }

    fun getAllListeners(context: Context): List<NotificationListenerEntry> {
        val sourcesByPkg = linkedMapOf<String, MutableSet<String>>()
        val classByPkg = linkedMapOf<String, String>()

        if (isAvailable()) {
            val dump = runShell("dumpsys notification --noredact")
            var currentSection = ""
            for (rawLine in dump.lines()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("Live notification listeners") -> {
                        currentSection = "LiveListener"
                        continue
                    }
                    line.startsWith("Notification assistants") -> {
                        currentSection = "Assistant"
                        continue
                    }
                    line.startsWith("Snoozed notifications") ||
                        line.startsWith("Notification listeners") ||
                        line.isEmpty() -> {
                        currentSection = ""
                        continue
                    }
                }
                if (currentSection.isNotEmpty()) {
                    val m = Regex("""ComponentInfo\{([^/]+)/([^}]+)\}""").find(line)
                    val pkg = m?.groupValues?.getOrNull(1).orEmpty()
                    val cls = m?.groupValues?.getOrNull(2).orEmpty()
                    if (pkg.isNotBlank() && pkg != context.packageName) {
                        sourcesByPkg.getOrPut(pkg) { linkedSetOf() }.add(currentSection)
                        if (cls.isNotEmpty()) classByPkg[pkg] = cls
                    }
                }
            }
        }

        val raw = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        if (raw.isNotBlank()) {
            raw.split(":").forEach { entry ->
                val pkg = entry.substringBefore("/").trim()
                val cls = entry.substringAfter("/", "").trim()
                if (pkg.isNotBlank() && pkg != context.packageName) {
                    sourcesByPkg.getOrPut(pkg) { linkedSetOf() }.add("Settings")
                    if (cls.isNotEmpty() && pkg !in classByPkg) classByPkg[pkg] = cls
                }
            }
        }

        return sourcesByPkg.map { (pkg, sources) ->
            val cls = classByPkg[pkg].orEmpty()
            val (isSys, flags) = inspectPackage(context, pkg)
            NotificationListenerEntry(
                packageName = pkg,
                className = cls,
                sources = sources.joinToString("+"),
                flags = flags,
                isSystem = isSys
            )
        }
    }
}