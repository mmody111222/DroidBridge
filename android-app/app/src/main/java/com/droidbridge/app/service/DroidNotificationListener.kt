package com.droidbridge.app.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.droidbridge.app.core.BridgeState
import org.json.JSONArray
import org.json.JSONObject

class DroidNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: DroidNotificationListener? = null
            private set

        fun getActiveNotificationsJson(): JSONArray {
            val arr = JSONArray()
            val svc = instance ?: return arr
            try {
                val list: Array<StatusBarNotification> = svc.activeNotifications ?: return arr
                for (sbn in list) {
                    val extras = sbn.notification?.extras
                    val obj = JSONObject()
                    obj.put("id", sbn.id)
                    obj.put("packageName", sbn.packageName)
                    obj.put("postTime", sbn.postTime)
                    obj.put("title", extras?.getCharSequence("android.title")?.toString() ?: "")
                    obj.put("text", extras?.getCharSequence("android.text")?.toString() ?: "")
                    obj.put("subText", extras?.getCharSequence("android.subText")?.toString() ?: "")
                    arr.put(obj)
                }
            } catch (_: Exception) {
            }
            return arr
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        BridgeState.update { it.copy(notificationAccessEnabled = true) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        BridgeState.update { it.copy(notificationAccessEnabled = false) }
    }
}
