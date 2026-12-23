package com.anyfilm.app.data

import com.anyfilm.app.data.backend.SharedBackendClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.UIKit.UIApplication
import platform.UIKit.registerForRemoteNotifications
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
    /** APNs device token kept for the account flow to re-send after login. */
    private const val APNS_TOKEN_KEY = "apns_token"

    /** Backend calls are fire-and-forget; the token is stored before they run. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var requested = false
    private var counter = 0

    actual fun requestPermission() {
        if (requested) return
        requested = true
        UNUserNotificationCenter.currentNotificationCenter()
            .requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
            ) { granted, _ ->
                // APNs registration is only useful once the user allowed
                // notifications, and UIKit requires it on the main thread.
                if (granted) {
                    dispatch_async(dispatch_get_main_queue()) {
                        UIApplication.sharedApplication.registerForRemoteNotifications()
                    }
                }
            }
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

    /**
     * Swift entry point for
     * `application(_:didRegisterForRemoteNotificationsWithDeviceToken:)`.
     * [hex] is the token bytes formatted as hex by the AppDelegate.
     */
    actual fun onApnsToken(hex: String) {
        val token = hex.trim().lowercase()
        if (token.isEmpty()) return
        // Keep the newest token even while signed out: the account flow reads
        // it after login to register this device for push.
        AppStorage.putString(APNS_TOKEN_KEY, token)
        if (!SharedBackendClient.isLoggedIn) return
        scope.launch {
            try {
                SharedBackendClient.registerPushToken(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Push registration must never crash the app or block playback.
                println("[Notifications] registerPushToken failed: ${e.message}")
            }
        }
    }
}
