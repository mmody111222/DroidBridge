package com.droidbridge.app.core

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import com.droidbridge.app.service.DroidAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class SystemController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun getScreenMetrics(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Pair(bounds.width(), bounds.height())
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    fun getDeviceInfo(): JSONObject {
        val (w, h) = getScreenMetrics()
        val state = BridgeState.state.value
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeStorageMb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024 * 1024)
        val totalStorageMb = (statFs.blockCountLong * statFs.blockSizeLong) / (1024 * 1024)

        return JSONObject().apply {
            put("app", "AndroDive")
            put("version", "2.0.0")
            put("cursorEnabled", state.cursorEnabled)
            put("isPausedByUser", state.isPausedByUser)
            put("model", Build.MODEL)
            put("manufacturer", Build.MANUFACTURER)
            put("device", Build.DEVICE)
            put("androidVersion", Build.VERSION.RELEASE)
            put("sdkInt", Build.VERSION.SDK_INT)
            put("screenWidth", w)
            put("screenHeight", h)
            put("densityDpi", context.resources.displayMetrics.densityDpi)
            put("batteryPercent", batteryPct)
            put("isCharging", charging)
            put("ramAvailableMb", memInfo.availMem / (1024 * 1024))
            put("ramTotalMb", memInfo.totalMem / (1024 * 1024))
            put("storageFreeMb", freeStorageMb)
            put("storageTotalMb", totalStorageMb)
            put("lanIp", state.lanIp)
            put("port", state.port)
            put("tailscaleIp", state.tailscaleIp ?: JSONObject.NULL)
            put("tunnelUrl", state.tunnelUrl ?: JSONObject.NULL)
            put("accessibilityEnabled", DroidAccessibilityService.isConnected())
            put("screenCaptureActive", state.screenCaptureActive)
            put("isRecording", state.isRecording)
            put("activePackage", DroidAccessibilityService.currentPackageName)
            put("uptimeSec", if (BridgeState.serverStartedAtMs > 0) (System.currentTimeMillis() - BridgeState.serverStartedAtMs) / 1000 else 0)
        }
    }

    fun listLaunchableApps(includeSystem: Boolean = true): JSONArray {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(intent, 0)
        val seen = HashSet<String>()
        val list = mutableListOf<JSONObject>()

        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val appInfo = ri.activityInfo.applicationInfo
            val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!includeSystem && isSys) continue
            val label = ri.loadLabel(pm)?.toString() ?: pkg
            list.add(
                JSONObject().apply {
                    put("name", label)
                    put("packageName", pkg)
                    put("isSystem", isSys)
                }
            )
        }
        list.sortBy { it.optString("name").lowercase() }
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        return arr
    }

    fun launchApp(packageName: String?, appName: String?): Pair<Boolean, String> {
        val pm = context.packageManager
        var targetPkg = packageName?.trim().orEmpty()

        if (targetPkg.isEmpty() && !appName.isNullOrBlank()) {
            val apps = listLaunchableApps(true)
            val needle = appName.trim().lowercase()
            for (i in 0 until apps.length()) {
                val obj = apps.getJSONObject(i)
                val name = obj.optString("name").lowercase()
                val pkg = obj.optString("packageName")
                if (name == needle || name.contains(needle) || pkg.lowercase().contains(needle)) {
                    targetPkg = pkg
                    break
                }
            }
        }
        if (targetPkg.isEmpty()) {
            return Pair(false, "App not found")
        }

        val launchIntent = pm.getLaunchIntentForPackage(targetPkg)
            ?: return Pair(false, "No launch intent for $targetPkg")
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        context.startActivity(launchIntent)
        return Pair(true, "Launched $targetPkg")
    }

    fun openSettingsScreen(screen: String, packageName: String? = null): Pair<Boolean, String> {
        val intent = when (screen.lowercase()) {
            "main", "settings" -> Intent(Settings.ACTION_SETTINGS)
            "wifi", "wi-fi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "apps", "applications" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "developer", "dev" -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            "language", "locale" -> Intent(Settings.ACTION_LOCALE_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "date", "time" -> Intent(Settings.ACTION_DATE_SETTINGS)
            "vpn" -> Intent(Settings.ACTION_VPN_SETTINGS)
            "app_details" -> {
                val pkg = packageName ?: context.packageName
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            }
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Pair(true, "Opened settings: $screen")
        } catch (e: Exception) {
            Pair(false, "Failed to open settings $screen: ${e.message}")
        }
    }

    fun openIntent(action: String?, uri: String?, packageName: String?): Pair<Boolean, String> {
        return try {
            val intent = Intent(action?.ifBlank { Intent.ACTION_VIEW } ?: Intent.ACTION_VIEW)
            if (!uri.isNullOrBlank()) intent.data = Uri.parse(uri)
            if (!packageName.isNullOrBlank()) intent.setPackage(packageName)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            Pair(true, "Intent started")
        } catch (e: Exception) {
            Pair(false, "Intent failed: ${e.message}")
        }
    }

    fun adjustVolume(direction: String): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return when (direction.lowercase()) {
            "volume_up" -> {
                am.adjustSuggestedStreamVolume(AudioManager.ADJUST_RAISE, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
                true
            }
            "volume_down" -> {
                am.adjustSuggestedStreamVolume(AudioManager.ADJUST_LOWER, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
                true
            }
            "mute" -> {
                am.adjustSuggestedStreamVolume(AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
                true
            }
            else -> false
        }
    }

    fun getClipboard(): String {
        var result = ""
        val latch = java.util.concurrent.CountDownLatch(1)
        mainHandler.post {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    result = clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
                }
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }
        latch.await(1500, TimeUnit.MILLISECONDS)
        return result
    }

    fun setClipboard(text: String): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        mainHandler.post {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("DroidBridge", text))
                ok = true
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }
        latch.await(1500, TimeUnit.MILLISECONDS)
        return ok
    }

    suspend fun runShell(command: String, timeoutMs: Long = 15000L): JSONObject = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val res = JSONObject()
        try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", command)
            pb.directory(context.filesDir)
            val proc = pb.start()

            val stdoutBuf = StringBuilder()
            val stderrBuf = StringBuilder()

            val outThread = Thread {
                proc.inputStream.bufferedReader().use { r ->
                    val chunk = CharArray(4096)
                    var n: Int
                    while (r.read(chunk).also { n = it } != -1 && stdoutBuf.length < 256_000) {
                        stdoutBuf.append(chunk, 0, n)
                    }
                }
            }
            val errThread = Thread {
                proc.errorStream.bufferedReader().use { r ->
                    val chunk = CharArray(4096)
                    var n: Int
                    while (r.read(chunk).also { n = it } != -1 && stderrBuf.length < 128_000) {
                        stderrBuf.append(chunk, 0, n)
                    }
                }
            }
            outThread.start()
            errThread.start()

            val finished = proc.waitFor(timeoutMs.coerceIn(500L, 60000L), TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                res.put("timedOut", true)
                res.put("exitCode", -1)
            } else {
                res.put("timedOut", false)
                res.put("exitCode", proc.exitValue())
            }
            outThread.join(1000)
            errThread.join(1000)

            res.put("stdout", stdoutBuf.toString())
            res.put("stderr", stderrBuf.toString())
            res.put("durationMs", System.currentTimeMillis() - started)
        } catch (e: Exception) {
            res.put("exitCode", -1)
            res.put("stdout", "")
            res.put("stderr", e.message ?: "Shell error")
            res.put("durationMs", System.currentTimeMillis() - started)
        }
        res
    }

    fun listFiles(path: String?): JSONObject {
        val defaultRoot = Environment.getExternalStorageDirectory()?.absolutePath ?: context.filesDir.absolutePath
        val targetPath = if (path.isNullOrBlank()) defaultRoot else path
        val dir = File(targetPath)
        val result = JSONObject()
        result.put("path", dir.absolutePath)
        result.put("parent", dir.parent ?: "")

        if (!dir.exists()) {
            result.put("error", "Path does not exist")
            result.put("entries", JSONArray())
            return result
        }
        if (!dir.canRead()) {
            result.put("error", "Permission denied (enable All Files access in DroidBridge app)")
            result.put("entries", JSONArray())
            return result
        }

        val entries = JSONArray()
        val children = dir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
        for (f in children) {
            entries.put(
                JSONObject().apply {
                    put("name", f.name)
                    put("path", f.absolutePath)
                    put("isDir", f.isDirectory)
                    put("size", if (f.isFile) f.length() else 0L)
                    put("lastModified", f.lastModified())
                }
            )
        }
        result.put("entries", entries)
        return result
    }
}
