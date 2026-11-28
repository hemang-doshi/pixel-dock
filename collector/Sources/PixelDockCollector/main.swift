import AppKit
import Foundation

// Pixel Dock collector: tells the phone which game the Mac is playing, and how it's running.
//
//   swift run -c release            (from collector/), or install-agent.sh for a login agent
//   PixelDockCollector --hud-probe  print FPS from Metal HUD log lines, per process
//   PixelDockCollector --demo       stream a synthetic game (for designing the phone view)
//
// Publishes one JSON frame per second on ws://<mac>:8765, advertised as _pixeldock._tcp:
//   {"game":"Forza Horizon 3","bundleId":"local.fh3.launcher","state":"playing","fps":59.8,
//    "frameTimes":[16.7,16.6,…],"gpuFrameMs":9.1,"gpuMemMB":812,"memMB":2310,"thermal":"nominal",
//    "cpu":31.2,"gpu":44,"sessionSeconds":412,"iconPngBase64":"..."}
// "state" is "paused" while the game runs but another app is in front; the session timer only
// counts playing time. "frameTimes" are this second's present intervals in ms, from the game's
// log file (full Metal HUD lines); without that, "fps" falls back to the system log's counter.
// With no game running it sends {"game":null}.

func thermal() -> String {
    switch ProcessInfo.processInfo.thermalState {
    case .nominal: return "nominal"
    case .fair: return "fair"
    case .serious: return "serious"
    case .critical: return "critical"
    @unknown default: return "unknown"
    }
}

func send(_ server: Server, _ frame: [String: Any]) {
    if let data = try? JSONSerialization.data(withJSONObject: frame), let text = String(data: data, encoding: .utf8) {
        server.broadcast(text)
    }
}

func round2(_ xs: [Double]) -> [Double] { xs.map { ($0 * 100).rounded() / 100 } }

// ---------------------------------------------------------------------------- diagnostics

if CommandLine.arguments.contains("--hud-probe") {
    let probe = HudLog()
    probe.start()
    Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in
        let all = probe.all()
        print(all.isEmpty ? "no Metal HUD logs yet" : all.map { "pid \($0.key): \(String(format: "%.1f", $0.value)) fps" }.joined(separator: "  "))
        fflush(stdout)
    }
    RunLoop.main.run()
}

let server: Server
do { server = try Server() } catch {
    log("could not open port 8765: \(error)")
    exit(1)
}
server.start()

if CommandLine.arguments.contains("--demo") {
    log("demo mode: streaming a synthetic game")
    var t = 0
    let timer = Timer(timeInterval: 1.0, repeats: true) { _ in
        t += 1
        // ~60 fps with jitter, a hitch every few seconds, and a heavier patch every 20 s.
        let heavy = (t / 10) % 2 == 1
        let base = heavy ? 18.5 : 16.67
        var frames: [Double] = []
        var gpus: [Double] = []
        var acc = 0.0
        while acc < 1000 {
            var ft = base + Double.random(in: -0.6...0.6)
            var gt = (heavy ? 14.2 : 9.6) + Double.random(in: -1.2...1.2)
            if Int.random(in: 0..<90) == 0 { ft = Double.random(in: 33...58); gt = ft * 0.8 }
            frames.append(ft); gpus.append(gt); acc += ft
        }
        send(server, [
            "game": "Far Cry 5", "bundleId": "com.kegworks.FarCry5284682223",
            "state": CommandLine.arguments.contains("--demo-paused") ? "paused" : "playing",
            "fps": 1000.0 * Double(frames.count) / acc, "frameTimes": round2(frames), "gpuTimes": round2(gpus),
            "gpuFrameMs": (heavy ? 14.2 : 9.6) + Double.random(in: -0.8...0.8),
            "gpuMemMB": 1830.0, "memMB": 4120.0 + Double(t % 7) * 3, "thermal": thermal(),
            "cpu": 38 + Double.random(in: -4...4), "gpu": (heavy ? 88 : 64) + Double.random(in: -5...5),
            "sessionSeconds": 1520 + t,
        ])
    }
    RunLoop.main.add(timer, forMode: .common)
    RunLoop.main.run()
}

// ---------------------------------------------------------------------------- live

log("Pixel Dock collector running — waiting for the phone")
let hud = HudLog()
hud.start()

let watcher = GameWatcher()
let pads = ControllerActivity()
pads.start()
var iconCache: [String: String] = [:]
var tails: [String: LogTail] = [:]
var lastKey: String?
var lastMem: (gpu: Double, proc: Double)?
var tick = 0

let timer = Timer(timeInterval: 1.0, repeats: true) { _ in
    tick += 1
    let table = Stats.processes()
    // Running but not frontmost: still "playing" if its window is on screen and the controller
    // was used in the last 30 s (another app such as Spotify can hold focus mid-game).
    guard let snap = watcher.poll(processes: table, stillInGame: { pids, _ in
        guard pads.recent(within: 30) else { return false }
        return Windows.onScreen(pids)
    }) else {
        if lastKey != nil { log("no game running"); lastKey = nil }
        send(server, ["game": NSNull(), "thermal": thermal()])
        return
    }
    let key = "\(snap.bundleId):\(snap.state.rawValue)"
    if lastKey != key { log("\(snap.state.rawValue): \(snap.game) [\(snap.bundleId)]"); lastKey = key }

    if iconCache[snap.bundleId] == nil { iconCache[snap.bundleId] = Stats.iconBase64(snap.bundleURL) ?? "" }
    let pids = Stats.gamePids(root: snap.rootPid, translated: snap.translated, in: table)

    // Full per-frame data from the game's own log, when it has one.
    if tails[snap.bundleId] == nil, let url = HudFiles.url(for: snap.bundleId) { tails[snap.bundleId] = LogTail(url) }
    let seconds = (tails[snap.bundleId]?.read() ?? []).compactMap { HudSecond.parse($0) }
    let frames = seconds.flatMap(\.frameTimes)
    let gpuTimes = seconds.flatMap(\.gpuTimes)
    if let s = seconds.last { lastMem = (s.gpuMemMB, s.memMB) }

    var frame: [String: Any] = [
        "game": snap.game,
        "bundleId": snap.bundleId,
        "state": snap.state.rawValue,
        "sessionSeconds": snap.activeSeconds,
        "cpu": Stats.cpu(of: pids, in: table),
        "gpu": Stats.gpu() as Any? ?? NSNull(),
        "thermal": thermal(),
    ]
    if !frames.isEmpty {
        frame["frameTimes"] = round2(frames)
        frame["gpuTimes"] = round2(gpuTimes)
        frame["fps"] = 1000.0 * Double(frames.count) / max(frames.reduce(0, +), 1)
        frame["gpuFrameMs"] = gpuTimes.reduce(0, +) / Double(max(gpuTimes.count, 1))
    } else {
        frame["fps"] = hud.fps(for: pids) as Any? ?? NSNull()
    }
    if let m = lastMem { frame["gpuMemMB"] = m.gpu; frame["memMB"] = m.proc }
    // The icon rides every batch: the phone rebuilds its state each second, so a periodic
    // send makes the logo blink out between sends (the "flaky logo" bug).
    if let icon = iconCache[snap.bundleId], !icon.isEmpty { frame["iconPngBase64"] = icon }
    send(server, frame)
}
RunLoop.main.add(timer, forMode: .common)
NSApplication.shared.setActivationPolicy(.prohibited)
RunLoop.main.run()
