import SwiftUI
import UserNotifications
import ComposeApp

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    // APNs registration succeeded: hand the device token (hex) to Kotlin, which
    // stores it in AppStorage and registers it with the backend when logged in.
    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        let hex = deviceToken.map { String(format: "%02x", $0) }.joined()
        Notifications.shared.onApnsToken(hex: hex)
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        NSLog("[AnyFilm] APNs registration failed: %@", error.localizedDescription)
    }

    // Show download-complete banners even while the app is in the foreground.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .list, .sound])
    }

    // iOS relaunches the app in the background when a download finishes.
    // Kotlin keeps the completion handler until every NSURLSession event has
    // been handled by its download event pump.
    func application(
        _ application: UIApplication,
        handleEventsForBackgroundURLSession identifier: String,
        completionHandler: @escaping () -> Void
    ) {
        PlatformTransferBridge.shared.handleEventsForBackgroundURLSession(
            identifier: identifier,
            completionHandler: completionHandler
        )
    }

    // Process is terminating while still in the foreground: tell the backend
    // this device is offline so the admin dashboard and playback lock follow.
    func applicationWillTerminate(_ application: UIApplication) {
        AppLifecycleKt.onAppBackgrounded()
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.keyboard) // Compose has its own keyboard handler
        }
        .onChange(of: scenePhase) { phase in
            switch phase {
            case .background:
                AppLifecycleKt.onAppBackgrounded()
            case .active:
                AppLifecycleKt.onAppForegrounded()
            default:
                break
            }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
