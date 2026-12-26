import Foundation
import UIKit
import UserNotifications

/// Turns push messages on and off, and receives those the app hears of: every message while it is open, and
/// silent ones that wake it. iOS shows the others itself, and taps arrive in the Notifications plugin.
final class PushNotificationPlugin: WefterPlugin {
    private static let timeout: TimeInterval = 30
    private static let settings = UserDefaults(suiteName: "dev.wefter.plugins.push-notification")!

    /// Calls that wait for the address, by a number of their own. Used on the main thread only.
    private var waiting: [Int: (Result<Any, Error>) -> Void] = [:]
    private var lastCall = 0

    /// Asks Apple for the phone's address.
    // @WefterMethod
    func register(payload: [String: Any], callback: @escaping (Result<Any, Error>) -> Void) throws {
        Self.settings.set(payload["foreground"] as? String == "silent", forKey: "silentWhenOpen")
        DispatchQueue.main.async {
            self.lastCall += 1
            let call = self.lastCall
            self.waiting[call] = callback
            UIApplication.shared.registerForRemoteNotifications()
            // iOS says nothing at all while the phone is offline.
            DispatchQueue.main.asyncAfter(deadline: .now() + Self.timeout) { [weak self] in
                self?.waiting.removeValue(forKey: call)?(.failure(WefterError(
                    code: "PUSH_UNAVAILABLE", message: "Apple didn't answer in time. Is the phone online?")))
            }
        }
    }

    /// Turns push off again; Apple stops accepting the address.
    // @WefterMethod
    func unregister(payload: [String: Any], callback: @escaping (Result<Any, Error>) -> Void) throws {
        DispatchQueue.main.async {
            Self.settings.removeObject(forKey: "registered")
            Self.settings.removeObject(forKey: "target")
            _ = EventInbox.shared.take("push-notification:target")
            UIApplication.shared.unregisterForRemoteNotifications()
            self.resolve(callback)
        }
    }

    private func settle(_ result: Result<Any, Error>) {
        let calls = waiting
        waiting = [:]
        calls.values.forEach { $0(result) }
    }

    // MARK: The address

    /// Apple wants apps to register at every launch, as the address can change.
    override class func appDidFinishLaunching(options: [UIApplication.LaunchOptionsKey: Any]?) throws {
        if settings.bool(forKey: "registered") { UIApplication.shared.registerForRemoteNotifications() }
    }

    override func didRegisterForRemoteNotifications(deviceToken: Data) {
        let token = deviceToken.map { String(format: "%02x", $0) }.joined()
        let target = ["provider": "apns", "target": token, "environment": Self.environment]
        let known = Self.settings.string(forKey: "target")
        Self.settings.set(true, forKey: "registered")
        // Kept only to notice a new one.
        Self.settings.set(token, forKey: "target")
        if waiting.isEmpty {
            if let known, known != token { emit("push-notification:target", target, hold: true, persist: true) }
        } else {
            settle(.success(target))
        }
    }

    override func didFailToRegisterForRemoteNotifications(error: Error) {
        // 3000: the app isn't signed for push.
        let isUnsigned = (error as NSError).code == 3000
        settle(.failure(WefterError(
            code: isUnsigned ? "PUSH_NOT_CONFIGURED" : "PUSH_UNAVAILABLE", message: error.localizedDescription)))
    }

    /// Which of Apple's servers accepts the address: the one the app is signed for. Apps from the App Store have no
    /// profile inside.
    private static let environment: String = {
        #if targetEnvironment(simulator)
        return "sandbox"
        #else
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
            let profile = try? Data(contentsOf: url),
            let start = profile.range(of: Data("<?xml".utf8)),
            let end = profile.range(of: Data("</plist>".utf8), in: start.lowerBound..<profile.endIndex),
            let plist = try? PropertyListSerialization.propertyList(
                from: profile.subdata(in: start.lowerBound..<end.upperBound), format: nil) as? [String: Any],
            let entitlements = plist["Entitlements"] as? [String: Any]
        else { return "production" }
        return entitlements["aps-environment"] as? String == "development" ? "sandbox" : "production"
        #endif
    }()

    // MARK: Messages

    /// A message with text that arrived while the app is open.
    override func presentationOptions(for notification: UNNotification) -> UNNotificationPresentationOptions? {
        guard NotificationsCenter.isPush(notification) else { return nil }
        let content = notification.request.content
        var message = NotificationsCenter.message(content.userInfo)
        message["title"] = content.title
        message["body"] = content.body
        message["silent"] = false
        emit("push-notification:message", message)
        return Self.settings.bool(forKey: "silentWhenOpen") ? [] : [.banner, .list, .sound, .badge]
    }

    /// A message without text: starts the jobs that wait for `push`, and tells the page while the app is open.
    override class func didReceiveRemoteNotification(
        _ userInfo: [AnyHashable: Any],
        completion: @escaping (UIBackgroundFetchResult) -> Void
    ) throws -> Bool {
        let aps = userInfo["aps"] as? [String: Any] ?? [:]
        guard aps["alert"] == nil else { return false }
        var message = NotificationsCenter.message(userInfo)
        message["silent"] = true
        if UIApplication.shared.applicationState != .background {
            var event = message
            event["title"] = ""
            event["body"] = ""
            (WefterBridge.plugin(withId: "push-notification") as? PushNotificationPlugin)?.emit("push-notification:message", event)
        }
        guard BackgroundBridge.supports("background", "trigger") else { return false }
        // The Background plugin keeps the app awake until its jobs are done.
        BackgroundBridge.call("background", "trigger", payload: ["event": "push", "data": message]) { result in
            let jobs = ((try? result.get()) as? [String: Any])?["jobs"] as? [String] ?? []
            completion(jobs.isEmpty ? .noData : .newData)
        }
        return true
    }
}
