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

    fun start(scope: CoroutineScope, port: Int, namedToken: String = "") {
        stop()
        val bin = getBinaryFile(context)
        if (bin == null) {
            BridgeState.update {
                it.copy(
                    tunnelUrl = null,
                    tunnelStatus = "Binary unavailable in local debug build (auto-bundled in GitHub Release APK)"
                )
            }
            BridgeState.log("Tunnel", "UNAVAILABLE", "Use GitHub Release APK for built-in cloudflared, or Tailscale/LAN")
            return
        }

        BridgeState.update { it.copy(tunnelStatus = "Starting tunnel...", tunnelUrl = null) }

        readerJob = scope.launch(Dispatchers.IO) {
            try {
                val cmd = if (namedToken.isNotBlank()) {
                    listOf(
                        bin.absolutePath,
                        "tunnel",
                        "--no-autoupdate",
                        "--protocol", "http2",
                        "run",
                        "--token", namedToken.trim()
                    )
                } else {
                    listOf(
                        bin.absolutePath,
                        "tunnel",
                        "--no-autoupdate",
                        "--protocol", "http2",
                        "--url", "http://127.0.0.1:$port"
                    )
                }

                val pb = ProcessBuilder(cmd)
                pb.redirectErrorStream(true)
                pb.directory(context.filesDir)
                val env = pb.environment()
                env["HOME"] = context.filesDir.absolutePath
                env["TMPDIR"] = context.cacheDir.absolutePath

                val proc = pb.start()
                process = proc

                if (namedToken.isNotBlank()) {
                    BridgeState.update { it.copy(tunnelStatus = "Connected (Cloudflare Named Tunnel)") }
                    BridgeState.log("Tunnel", "NAMED_TUNNEL_STARTED", "Using configured Cloudflare Zero Trust token")
                }

                proc.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val matcher = QUICK_TUNNEL_REGEX.matcher(line)
                        if (matcher.find()) {
                            val url = matcher.group()
                            BridgeState.update {
                                it.copy(tunnelUrl = url, tunnelStatus = "Online")
                            }
                            BridgeState.log("Tunnel", "ONLINE", url)
                        } else if (line.contains("Registered tunnel connection", ignoreCase = true)) {
                            BridgeState.update { st ->
                                st.copy(tunnelStatus = if (st.tunnelUrl != null) "Online" else "Connected (Named Tunnel)")
                            }
                        }
                    }
                }

                val exitCode = proc.waitFor()
                if (process === proc) {
                    BridgeState.update {
                        it.copy(tunnelUrl = null, tunnelStatus = "Stopped (exit $exitCode)")
                    }
                }
            } catch (e: Exception) {
                BridgeState.update {
                    it.copy(tunnelUrl = null, tunnelStatus = "Error: ${e.message}")
                }
                BridgeState.log("Tunnel", "ERROR", e.message ?: "Failed")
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
