package com.notificationmanager.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import com.notificationmanager.app.R
import com.notificationmanager.app.engine.ShizukuBridge
import com.notificationmanager.app.model.AppMeta
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class AppMetaCache(private val context: Context) {

    private val iconsDir = File(context.filesDir, "app_icons").apply { mkdirs() }
    private val labelsFile = File(context.filesDir, "app_labels.json")
    private val lock = Any()
    private val memoryCache = LruCache<String, AppMeta>(32)

    fun resolve(packageName: String): AppMeta {
        if (packageName.isBlank() || packageName == "*") {
            return AppMeta("*", context.getString(R.string.all_apps_label), null)
        }
        val cached = memoryCache.get(packageName)
        if (cached != null && cached.icon != null && cached.label != packageName) return cached

        val fromSystem = loadFromSystemAndCache(packageName)
        if (fromSystem != null) {
            memoryCache.put(packageName, fromSystem)
            return fromSystem
        }

        val fromDisk = loadFromDisk(packageName)
        if (fromDisk.icon != null) {
            memoryCache.put(packageName, fromDisk)
            return fromDisk
        }

        val fromShizuku = loadFromShizukuApkAndCache(packageName)
        if (fromShizuku != null) {
            memoryCache.put(packageName, fromShizuku)
            return fromShizuku
        }

        return fromDisk
    }

    fun refreshFromSbn(privilegedContext: Context, sbn: StatusBarNotification) {
        val packageName = sbn.packageName
        if (packageName.isBlank() || packageName == "*") return
        val cached = memoryCache.get(packageName)
        if (cached != null && cached.icon != null && cached.label != packageName) return

        val pm = privilegedContext.packageManager
        val info = runCatching { pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA) }.getOrNull()
        val substName = sbn.notification?.extras?.getCharSequence("android.substName")?.toString()?.trim().orEmpty()
        val label = if (info != null) {
            pm.getApplicationLabel(info).toString().trim().ifEmpty { substName.ifEmpty { packageName } }
        } else {
            substName.ifEmpty { packageName }
        }
        val icon = (if (info != null) {
            runCatching { pm.getApplicationIcon(info) }.getOrNull()
                ?: runCatching { info.loadIcon(pm) }.getOrNull()
        } else null)
            ?: runCatching { sbn.notification.getLargeIcon()?.loadDrawable(privilegedContext) }.getOrNull()
            ?: runCatching { sbn.notification.smallIcon?.loadDrawable(privilegedContext) }.getOrNull()

        saveToDisk(packageName, label, icon)
        memoryCache.put(packageName, AppMeta(packageName, label, icon))
    }

    private fun loadFromSystemAndCache(packageName: String): AppMeta? = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
        val label = pm.getApplicationLabel(info).toString().trim().ifEmpty { packageName }
        val icon = runCatching { pm.getApplicationIcon(info) }.getOrNull()
            ?: runCatching { info.loadIcon(pm) }.getOrNull()
        saveToDisk(packageName, label, icon)
        AppMeta(packageName, label, icon)
    }.getOrNull()

    private fun loadFromShizukuApkAndCache(packageName: String): AppMeta? {
        if (!ShizukuBridge.isAvailable()) return null
        return runCatching {
            val rawPath = ShizukuBridge.runShell("pm path $packageName")
            val apkPath = rawPath.lines()
                .firstOrNull { it.startsWith("package:") }
                ?.removePrefix("package:")
                ?.trim()
                .orEmpty()
            if (apkPath.isEmpty()) return null

            val pm = context.packageManager
            val pkgInfo = pm.getPackageArchiveInfo(apkPath, PackageManager.GET_META_DATA) ?: return null
            val appInfo = pkgInfo.applicationInfo ?: return null
            appInfo.sourceDir = apkPath
            appInfo.publicSourceDir = apkPath

            val label = pm.getApplicationLabel(appInfo).toString().trim().ifEmpty { packageName }
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
            saveToDisk(packageName, label, icon)
            AppMeta(packageName, label, icon)
        }.getOrNull()
    }

    private fun saveToDisk(packageName: String, label: String, icon: Drawable?) {
        synchronized(lock) {
            runCatching {
                val labels = readLabelsJsonLocked()
                if (labels.optString(packageName) != label) {
                    labels.put(packageName, label)
                    labelsFile.writeText(labels.toString())
                }
            }
            if (icon != null) {
                val iconFile = File(iconsDir, sanitizeFileName(packageName) + ".png")
                if (!iconFile.exists()) {
                    runCatching {
                        val bmp = drawableToScaledBitmap(icon, 96)
                        FileOutputStream(iconFile).use { out ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
                        }
                        bmp.recycle()
                    }
                }
            }
        }
    }

    private fun loadFromDisk(packageName: String): AppMeta = synchronized(lock) {
        val label = runCatching {
            readLabelsJsonLocked().optString(packageName, "")
        }.getOrDefault("").ifEmpty { packageName }

        val iconFile = File(iconsDir, sanitizeFileName(packageName) + ".png")
        val icon = if (iconFile.exists()) {
            runCatching {
                BitmapFactory.decodeFile(iconFile.absolutePath)?.let { BitmapDrawable(context.resources, it) }
            }.getOrNull()
        } else null

        AppMeta(packageName, label, icon)
    }

    private fun readLabelsJsonLocked(): JSONObject {
        if (!labelsFile.exists()) return JSONObject()
        return runCatching { JSONObject(labelsFile.readText()) }.getOrDefault(JSONObject())
    }

    private fun sanitizeFileName(pkg: String): String =
        pkg.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")

    private fun drawableToScaledBitmap(drawable: Drawable, targetSize: Int): Bitmap {
        val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, targetSize, targetSize)
        drawable.draw(canvas)
        return bmp
    }
}