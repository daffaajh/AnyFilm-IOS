package com.anyfilm.app.data

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@OptIn(ExperimentalForeignApi::class)
actual object Notifications {
    private var requested = false
    private var counter = 0

    actual fun requestPermission() {
        if (requested) return
        requested = true
        UNUserNotificationCenter.currentNotificationCenter()
            .requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
            ) { _, _ -> }
    }

    actual fun notify(title: String, body: String) {
        val content = UNMutableNotificationContent()
        content.setTitle(title)
        content.setBody(body)
        content.setSound(UNNotificationSound.defaultSound)
        counter += 1
        val request = UNNotificationRequest.requestWithIdentifier("anyfilm-$counter", content, null)
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request, null)
    }

    actual fun authorizationStatus(onResult: (String) -> Unit) {
        UNUserNotificationCenter.currentNotificationCenter()
            .getNotificationSettingsWithCompletionHandler { settings ->
                val label = when (settings?.authorizationStatus) {
                    UNAuthorizationStatusAuthorized -> "Diizinkan"
                    UNAuthorizationStatusDenied -> "Ditolak"
                    UNAuthorizationStatusProvisional -> "Provisional"
                    UNAuthorizationStatusEphemeral -> "Diizinkan"
                    UNAuthorizationStatusNotDetermined -> "Belum diminta"
                    else -> "Tidak diketahui"
                }
                // The callback feeds Compose state: always land on the main queue.
                dispatch_async(dispatch_get_main_queue()) { onResult(label) }
            }
    }
}
