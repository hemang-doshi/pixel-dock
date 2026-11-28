import CoreGraphics
import Foundation
import GameController
import IOKit
import IOKit.hid

/// Set in [ControllerActivity.start] so the raw-HID C callback (which cannot capture context)
/// can reach the live instance.
private weak var liveActivity: ControllerActivity?

/// Watches every game controller from the background. Controller games keep playing while
/// another app (e.g. Spotify after a click) holds keyboard focus, so "frontmost" alone is the
/// wrong signal; recent controller input says the player is still in the game.
final class ControllerActivity {
    private(set) var lastInput: Date?
    private var hooked = Set<ObjectIdentifier>()
    private var hidManager: IOHIDManager?

    func start() {
        liveActivity = self
        GCController.shouldMonitorBackgroundEvents = true
        NotificationCenter.default.addObserver(forName: .GCControllerDidConnect, object: nil, queue: .main) { [weak self] n in
            if let c = n.object as? GCController { self?.hook(c) }
        }
        GCController.controllers().forEach(hook)
        watchRawHID()
    }

    private func hook(_ c: GCController) {
        guard hooked.insert(ObjectIdentifier(c)).inserted else { return }
        log("controller: \(c.vendorName ?? "unknown")")
        c.physicalInputProfile.valueDidChangeHandler = { [weak self] _, _ in self?.stamp() }
    }

    /**
     * GameController only reports devices it understands (MFi, Xbox, DualSense); most racing
     * wheels are plain HID, so their input never arrives through it. Watch the HID layer directly
     * for joystick / game-pad / multi-axis / simulation devices — the things a player holds, and
     * never a keyboard or mouse.
     */
    private func watchRawHID() {
        let manager = IOHIDManagerCreate(kCFAllocatorDefault, IOOptionBits(kIOHIDOptionsTypeNone))
        hidManager = manager
        let generic = 0x01 // kHIDPage_GenericDesktop
        let simulation = 0x02 // kHIDPage_Simulation
        let matches: [[String: Int]] = [
            [kIOHIDDeviceUsagePageKey: generic, kIOHIDDeviceUsageKey: 0x04], // joystick
            [kIOHIDDeviceUsagePageKey: generic, kIOHIDDeviceUsageKey: 0x05], // game pad
            [kIOHIDDeviceUsagePageKey: generic, kIOHIDDeviceUsageKey: 0x08], // multi-axis controller
            [kIOHIDDeviceUsagePageKey: simulation], // any simulation device: wheels, pedals, shifters
        ]
        IOHIDManagerSetDeviceMatchingMultiple(manager, matches as CFArray)
        IOHIDManagerRegisterInputValueCallback(manager, { _, _, _, _ in
            liveActivity?.stamp()
        }, nil)
        IOHIDManagerScheduleWithRunLoop(manager, CFRunLoopGetMain(), CFRunLoopMode.commonModes.rawValue)
        IOHIDManagerOpen(manager, IOOptionBits(kIOHIDOptionsTypeNone))
    }

    func stamp() { lastInput = Date() }

    /// Seconds since the last controller event, or nil if none has arrived yet.
    func ageSeconds() -> Double? {
        lastInput.map { Date().timeIntervalSince($0) }
    }

    func recent(within seconds: TimeInterval) -> Bool {
        guard let t = lastInput else { return false }
        return Date().timeIntervalSince(t) < seconds
    }
}

enum Windows {
    /// True if any of `pids` owns a normal window that is on screen right now (any display).
    /// Needs no Screen Recording permission: only owner PIDs and layers are read.
    static func onScreen(_ pids: Set<pid_t>) -> Bool {
        guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] else { return false }
        return list.contains { w in
            guard let pid = w[kCGWindowOwnerPID as String] as? pid_t, pids.contains(pid),
                  (w[kCGWindowLayer as String] as? Int) == 0,
                  let b = w[kCGWindowBounds as String] as? [String: CGFloat] else { return false }
            return (b["Width"] ?? 0) > 200 && (b["Height"] ?? 0) > 200
        }
    }
}
