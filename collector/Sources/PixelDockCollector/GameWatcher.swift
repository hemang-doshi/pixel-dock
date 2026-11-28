import AppKit
import Foundation

/// A game the collector recognises.
struct KnownGame {
    let bundleId: String
    let name: String
    /// For games that run inside a translation layer (CrossOver/Wine), the frontmost process is
    /// the wine host, not the launcher. These substrings identify it.
    let hostProcessHints: [String]
    var translated: Bool { !hostProcessHints.isEmpty }
}

let knownGames: [KnownGame] = [
    KnownGame(bundleId: "org.nxnative.0100c49025d3e000", name: "EA Sports FC 27", hostProcessHints: []),
    KnownGame(bundleId: "local.fh3.launcher", name: "Forza Horizon 3", hostProcessHints: ["azimuth", "forzahorizon3", "fh3", "CrossOver"]),
    // Far Cry 5: Kegworks/Wineskin wrapper; wine host runs FarCry5.exe from a winetemp dir,
    // and the wrapper path carries "Far Cry 5" (no space in the exe name, hence both hints).
    KnownGame(bundleId: "com.kegworks.FarCry5284682223", name: "Far Cry 5", hostProcessHints: ["farcry5", "far cry 5"]),
]

enum PlayState: String { case playing, paused }

struct Snapshot {
    let game: String
    let bundleId: String
    let rootPid: pid_t
    let bundleURL: URL?
    let translated: Bool
    let state: PlayState
    /// Seconds actually spent in the game (frontmost); frozen while paused.
    let activeSeconds: Int
}

/// Decides which game (if any) is running, and whether you are in it right now.
///
/// A game you switch away from stays the session, marked `paused`, and its timer stops; it
/// resumes when the game is frontmost again. The session ends only when the game quits.
final class GameWatcher {
    private var session: (id: String, active: TimeInterval, lastTick: Date)?
    private var lastPlaying: Date?

    /// `stillInGame` is asked when the game is running but not frontmost: true when the player is
    /// evidently still playing it (window on screen + recent controller input).
    func poll(processes: [Stats.Proc] = Stats.processes(),
              stillInGame: (Set<pid_t>, KnownGame?) -> Bool = { _, _ in false }) -> Snapshot? {
        let running = NSWorkspace.shared.runningApplications
        let front = NSWorkspace.shared.frontmostApplication

        let candidate: (KnownGame?, NSRunningApplication?, pid_t, PlayState)?
        if let app = front, let (k, owner) = identify(app, running: running) {
            candidate = (k, owner, owner.processIdentifier, .playing)
        } else if let (k, app) = runningGame(running) {
            let pids = Stats.gamePids(root: app.processIdentifier, translated: k?.translated ?? false, in: processes)
            candidate = (k, app, app.processIdentifier, stillInGame(pids, k) ? .playing : .paused)
        } else if let (k, pid) = translatedHost(processes) {
            // The launcher quits once the game is up; the translation host keeps running, so the
            // session continues on the process even though no application has that bundle id.
            // The host itself becomes the frontmost "app" while you play, so its PID is the signal.
            let pids = Stats.gamePids(root: pid, translated: true, in: processes)
            let frontIsGame = front.map { pids.contains($0.processIdentifier) } ?? false
            let playing = frontIsGame || stillInGame(pids, k)
            candidate = (k, nil, pid, playing ? .playing : .paused)
        } else {
            candidate = nil
        }

        guard let (known, app, rootPid, rawState) = candidate else { session = nil; lastPlaying = nil; return nil }
        let id = known?.bundleId ?? app?.bundleIdentifier ?? "unknown"
        let now = Date()
        if session?.id != id { session = (id, 0, now); lastPlaying = nil }
        // Debounce: only call it paused after 3 s without play, so a focus blip never flickers.
        var state = rawState
        if state == .paused, let lp = lastPlaying, now.timeIntervalSince(lp) < 3 { state = .playing }
        if rawState == .playing { lastPlaying = now }
        if state == .playing, let s = session {
            // Cap the step so a sleeping Mac doesn't add the whole nap to the session.
            session!.active += min(now.timeIntervalSince(s.lastTick), 2.5)
        }
        session!.lastTick = now

        let launcher = running.first(where: { $0.bundleIdentifier == id }) ?? app
        let bundleURL = launcher?.bundleURL
            ?? NSWorkspace.shared.urlForApplication(withBundleIdentifier: id)
        return Snapshot(
            game: known?.name ?? app?.localizedName ?? "Game",
            bundleId: id,
            rootPid: launcher?.processIdentifier ?? rootPid,
            bundleURL: bundleURL,
            translated: known?.translated ?? false,
            state: state,
            activeSeconds: Int(session!.active)
        )
    }

    /// A translation host (Wine running the game's exe) whose launcher has already exited.
    private func translatedHost(_ processes: [Stats.Proc]) -> (KnownGame, pid_t)? {
        for k in knownGames where k.translated {
            for p in processes {
                let c = p.comm.lowercased()
                if k.hostProcessHints.contains(where: { c.contains($0.lowercased()) }) { return (k, p.pid) }
            }
        }
        return nil
    }

    /// Is this (frontmost) app one of our games?
    private func identify(_ app: NSRunningApplication, running: [NSRunningApplication]) -> (KnownGame?, NSRunningApplication)? {
        let appId = app.bundleIdentifier ?? ""
        let path = app.bundleURL?.path ?? app.executableURL?.path ?? ""
        let name = app.localizedName ?? ""

        if let k = knownGames.first(where: { $0.bundleId == appId }) { return (k, app) }
        // A helper inside a known game's bundle (e.g. NXNative's dmhost renderer).
        for k in knownGames {
            if let r = running.first(where: { $0.bundleIdentifier == k.bundleId }), let base = r.bundleURL?.path, path.hasPrefix(base) {
                return (k, r)
            }
        }
        // A translated game: the wine host is in front while its launcher is running.
        for k in knownGames where k.translated {
            let hostInFront = k.hostProcessHints.contains { path.localizedCaseInsensitiveContains($0) || name.localizedCaseInsensitiveContains($0) }
            if hostInFront, let r = running.first(where: { $0.bundleIdentifier == k.bundleId }) { return (k, r) }
        }
        if path.hasPrefix("/Volumes/GameVault/") { return (nil, app) }
        return nil
    }

    /// A game that is running but not in front — prefer the current session's.
    private func runningGame(_ running: [NSRunningApplication]) -> (KnownGame?, NSRunningApplication)? {
        let games: [(KnownGame?, NSRunningApplication)] = running.compactMap { r in
            if let k = knownGames.first(where: { $0.bundleId == r.bundleIdentifier }) { return (k, r) }
            if (r.bundleURL?.path ?? "").hasPrefix("/Volumes/GameVault/") { return (nil, r) }
            return nil
        }
        return games.first(where: { ($0.0?.bundleId ?? $0.1.bundleIdentifier) == session?.id }) ?? games.first
    }
}
