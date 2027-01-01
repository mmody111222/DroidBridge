package com.droidbridge.app.core

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface

data class DetectedIps(
    val lanIp: String,
    val tailscaleIp: String?
)

object NetworkUtils {
    fun detectIps(): DetectedIps {
        var lanIp: String? = null
        var fallbackIp: String? = null
        var tailscaleIp: String? = null

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                    val ip = addr.hostAddress ?: continue

                    // Tailscale CGNAT range 100.64.0.0/10
                    if (name.contains("tailscale") || name.startsWith("tun") || ip.startsWith("100.")) {
                        val secondOctet = ip.split(".").getOrNull(1)?.toIntOrNull() ?: -1
                        if (ip.startsWith("100.") && secondOctet in 64..127) {
                            tailscaleIp = ip
                            continue
                        }
                    }

                    if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")) {
                        lanIp = ip
                    } else if (fallbackIp == null && !ip.startsWith("127.")) {
                        fallbackIp = ip
                    }
                }
            }
        } catch (_: Exception) {
        }

        return DetectedIps(
            lanIp = lanIp ?: fallbackIp ?: "127.0.0.1",
            tailscaleIp = tailscaleIp
        )
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return try {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bitmap
        } catch (_: Exception) {
            null
        }
    }
}
