package com.komuta.merkezi.data.notify

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PhoneNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val time: Long,
    val ongoing: Boolean,
)

/**
 * Telefondaki etkin bildirimler. Yalnız bellekte tutulur: diske, günlüğe ya da hata raporuna yazılmaz.
 */
object NotificationStore {
    private val _items = MutableStateFlow<List<PhoneNotification>>(emptyList())
    val items: StateFlow<List<PhoneNotification>> = _items.asStateFlow()

    fun replaceAll(list: List<PhoneNotification>) { _items.value = list.sortedByDescending { it.time } }
    fun put(n: PhoneNotification) { replaceAll(_items.value.filter { it.key != n.key } + n) }
    fun remove(key: String) { _items.value = _items.value.filter { it.key != key } }
    fun clear() { _items.value = emptyList() }

    /** Saat ekranında gösterilecekler: filtrelenen uygulamalar ve (istenmedikçe) süren bildirimler hariç. */
    fun visible(list: List<PhoneNotification>, hidden: Set<String>, includeOngoing: Boolean) =
        list.filter { it.packageName !in hidden && (includeOngoing || !it.ongoing) }

    fun accessGranted(context: Context): Boolean {
        val me = ComponentName(context, KomutaNotificationService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return enabled.split(':').any { it == me }
    }
}

/** Kullanıcı "Bildirim erişimi" iznini verirse sistem bu hizmeti bağlar. */
class KomutaNotificationService : NotificationListenerService() {
    override fun onListenerConnected() {
        NotificationStore.replaceAll(runCatching { activeNotifications.orEmpty().mapNotNull(::convert) }.getOrDefault(emptyList()))
    }

    override fun onListenerDisconnected() = NotificationStore.clear()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        convert(sbn)?.let(NotificationStore::put) ?: NotificationStore.remove(sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = NotificationStore.remove(sbn.key)

    private fun convert(sbn: StatusBarNotification): PhoneNotification? {
        val n = sbn.notification ?: return null
        // Gönderenin "gizli" işaretledikleri ve grup özetleri alınmaz
        if (n.visibility == Notification.VISIBILITY_SECRET) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        return PhoneNotification(
            sbn.key, sbn.packageName, app,
            n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            sbn.postTime, sbn.isOngoing,
        )
    }
}
