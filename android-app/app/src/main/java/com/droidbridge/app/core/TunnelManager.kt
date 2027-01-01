package com.droidbridge.app.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.regex.Pattern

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

    private var process: Process? = null
    private var readerJob: Job? = null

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

        BridgeState.update { it.copy(tunnelStatus = "Starting Cloudflare Tunnel...", tunnelUrl = null) }

        readerJob = scope.launch(Dispatchers.IO) {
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

                val proc = pb.start()
                process = proc

                if (namedToken.isNotBlank()) {
                    BridgeState.update { it.copy(tunnelStatus = "Connecting (Cloudflare Named Tunnel)...") }
                    BridgeState.log("Tunnel", "NAMED_TUNNEL_STARTING", "Using configured Zero Trust token")
                }

                var lastImportantLine = ""
                proc.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue
                        if (trimmed.contains("ERR", ignoreCase = true) || trimmed.contains("failed", ignoreCase = true) || trimmed.contains("error", ignoreCase = true)) {
                            lastImportantLine = trimmed.take(140)
                            BridgeState.log("Tunnel", "LOG", lastImportantLine)
                        }
                        val matcher = QUICK_TUNNEL_REGEX.matcher(trimmed)
                        if (matcher.find()) {
                            val url = matcher.group()
                            BridgeState.update {
                                it.copy(tunnelUrl = url, tunnelStatus = "Online")
                            }
                            BridgeState.log("Tunnel", "ONLINE", url)
                        } else if (trimmed.contains("Registered tunnel connection", ignoreCase = true)) {
                            BridgeState.update { st ->
                                st.copy(tunnelStatus = if (st.tunnelUrl != null) "Online" else "Online (Named Tunnel)")
                            }
                        }
                    }
                }

                val exitCode = proc.waitFor()
                if (process === proc) {
                    val reason = if (lastImportantLine.isNotBlank()) "Exit $exitCode: $lastImportantLine" else "Stopped (exit $exitCode)"
                    BridgeState.update {
                        it.copy(tunnelUrl = null, tunnelStatus = reason)
                    }
                    BridgeState.log("Tunnel", "EXITED", reason)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Failed"
                BridgeState.update {
                    it.copy(tunnelUrl = null, tunnelStatus = "Error: $msg")
                }
                BridgeState.log("Tunnel", "ERROR", msg)
            }
        }
    }

    fun stop() {
        try {
            process?.destroy()
            process?.destroyForcibly()
        } catch (_: Exception) {
        }
        process = null
        readerJob?.cancel()
        readerJob = null
        BridgeState.update { it.copy(tunnelUrl = null, tunnelStatus = "Stopped") }
    }
}
