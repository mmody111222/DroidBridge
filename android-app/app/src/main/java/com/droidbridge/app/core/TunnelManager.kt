package com.droidbridge.app.core

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.Inet4Address
import java.util.regex.Pattern

/**
 * Manages embedded Android-native cloudflared with automatic session continuity
 * (exponential backoff reconnect when network drops or phone locks/wakes).
 */
class TunnelManager(private val context: Context) {

    companion object {
        private val QUICK_TUNNEL_REGEX = Pattern.compile("https://[a-zA-Z0-9-]+\\.trycloudflare\\.com")

        fun getBinaryFile(context: Context): File? {
            val nativeDir = context.applicationInfo.nativeLibraryDir ?: return null
            val candidate = File(nativeDir, "libcloudflared.so")
            if (candidate.exists() && candidate.canExecute()) return candidate
            val filesCandidate = File(context.filesDir, "cloudflared")
            if (filesCandidate.exists() && filesCandidate.canExecute()) return filesCandidate
            return null
        }

        fun hasCloudflaredBinary(context: Context): Boolean = getBinaryFile(context) != null
    }

    @Volatile
    private var process: Process? = null
    private var supervisorJob: Job? = null
    @Volatile
    private var shouldRun: Boolean = false

    private fun ensureCaBundle(): File? {
        return try {
            val dest = File(context.filesDir, "cacert.pem")
            if (!dest.exists() || dest.length() < 10_000) {
                context.assets.open("cacert.pem").use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
            dest
        } catch (_: Exception) {
            null
        }
    }

    fun start(scope: CoroutineScope, port: Int, namedToken: String = "") {
        stop()
        val bin = getBinaryFile(context)
        if (bin == null) {
            BridgeState.update {
                it.copy(
                    tunnelUrl = null,
                    tunnelStatus = "Binary unavailable in local debug build (use GitHub Release APK)"
                )
            }
            BridgeState.log("Tunnel", "UNAVAILABLE", "Use GitHub Release APK for built-in cloudflared")
            return
        }

        shouldRun = true
        supervisorJob = scope.launch(Dispatchers.IO) {
            var attempt = 0
            while (isActive && shouldRun) {
                attempt++
                val statusPrefix = if (attempt == 1) "Connecting tunnel..." else "Reconnecting tunnel (attempt $attempt)..."
                BridgeState.update { it.copy(tunnelStatus = statusPrefix) }

                val connectedAtLeastOnce = runSingleTunnelProcess(bin, port, namedToken)
                if (!shouldRun || !isActive) break

                if (connectedAtLeastOnce) {
                    attempt = 0
                }
                val backoffMs = when {
                    attempt <= 1 -> 3000L
                    attempt == 2 -> 6000L
                    attempt == 3 -> 12000L
                    else -> 20000L
                }
                BridgeState.log("Tunnel", "RETRY", "Reconnecting in ${backoffMs / 1000}s")
                delay(backoffMs)
            }
        }
    }

    private fun runSingleTunnelProcess(bin: File, port: Int, namedToken: String): Boolean {
        var connected = false
        try {
            val caFile = ensureCaBundle()
            val cmd = if (namedToken.isNotBlank()) {
                listOf(
                    bin.absolutePath,
                    "tunnel",
                    "--no-autoupdate",
                    "--edge-ip-version", "4",
                    "--protocol", "http2",
                    "--metrics", "127.0.0.1:0",
                    "run",
                    "--token", namedToken.trim()
                )
            } else {
                listOf(
                    bin.absolutePath,
                    "tunnel",
                    "--no-autoupdate",
                    "--edge-ip-version", "4",
                    "--protocol", "http2",
                    "--metrics", "127.0.0.1:0",
                    "--url", "http://127.0.0.1:$port"
                )
            }

            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            pb.directory(context.filesDir)
            val env = pb.environment()
            env["HOME"] = context.filesDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            env["SSL_CERT_DIR"] = "/system/etc/security/cacerts:/apex/com.android.conscrypt/cacerts"
            if (caFile != null && caFile.exists()) {
                env["SSL_CERT_FILE"] = caFile.absolutePath
            }
            val sysDns = detectSystemDns()
            if (sysDns.isNotBlank()) {
                env["DROIDBRIDGE_DNS"] = sysDns
            }

            val proc = pb.start()
            process = proc

            var lastErrLine = ""
            proc.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.contains(" ERR ") || trimmed.contains("FTL ") || trimmed.contains("failed to request quick Tunnel", ignoreCase = true)) {
                        lastErrLine = trimmed.take(150)
                        BridgeState.log("Tunnel", "ERR", lastErrLine)
                    }
                    val matcher = QUICK_TUNNEL_REGEX.matcher(trimmed)
                    if (matcher.find()) {
                        val url = matcher.group()
                        connected = true
                        BridgeState.update {
                            it.copy(tunnelUrl = url, tunnelStatus = "Online")
                        }
                        BridgeState.log("Tunnel", "ONLINE", url)
                    } else if (trimmed.contains("Registered tunnel connection", ignoreCase = true)) {
                        connected = true
                        val fixedUrl = BridgeState.state.value.customTunnelUrl.takeIf { it.startsWith("http") }
                        BridgeState.update { st ->
                            st.copy(
                                tunnelUrl = st.tunnelUrl ?: fixedUrl,
                                tunnelStatus = if (st.tunnelUrl != null || fixedUrl != null) "Online" else "Online (Named Tunnel)"
                            )
                        }
                    }
                }
            }

            val exitCode = proc.waitFor()
            if (process === proc && shouldRun) {
                val reason = if (lastErrLine.isNotBlank()) "Dropped ($exitCode): $lastErrLine" else "Disconnected (exit $exitCode)"
                BridgeState.update { it.copy(tunnelUrl = null, tunnelStatus = reason) }
                BridgeState.log("Tunnel", "EXITED", reason)
            }
        } catch (e: Exception) {
            if (shouldRun) {
                val msg = e.message ?: "Failed"
                BridgeState.update { it.copy(tunnelUrl = null, tunnelStatus = "Error: $msg") }
                BridgeState.log("Tunnel", "ERROR", msg)
            }
        }
        return connected
    }

    private fun detectSystemDns(): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return ""
            val lp = cm.getLinkProperties(network) ?: return ""
            lp.dnsServers
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
                .distinct()
                .joinToString(",")
        } catch (_: Exception) {
            ""
        }
    }

    fun stop() {
        shouldRun = false
        try {
            process?.destroy()
            process?.destroyForcibly()
        } catch (_: Exception) {
        }
        process = null
        supervisorJob?.cancel()
        supervisorJob = null
        BridgeState.update { it.copy(tunnelUrl = null, tunnelStatus = "Stopped") }
    }
}
