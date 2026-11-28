import Foundation

/// Frame rate from Apple's Metal Performance HUD, read from the unified log — no screen capture,
/// nothing drawn in the game.
///
/// A game launched with `MTL_HUD_ENABLED=1 MTL_HUD_LOG_ENABLED=1 MTL_HUD_OPACITY=0.0` renders no
/// HUD pixels (verified: identical to no HUD) yet logs once a second:
///
///     metal-HUD: <first-frame-number>,<gpu-mem>,<proc-mem>,<per-frame data…>
///
/// The per-frame data is `<private>` in the system log, but the first-frame number is public, so
/// FPS = Δframe-number / Δtime between consecutive lines of the same process.
final class HudLog {
    struct Reading { let fps: Double; let at: Date }

    private var last: [pid_t: (frame: Int, time: Date)] = [:]
    private var readings: [pid_t: Reading] = [:]
    private let lock = NSLock()
    private var process: Process?

    func start() {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/usr/bin/log")
        p.arguments = ["stream", "--style", "ndjson", "--level", "default",
                       "--predicate", #"eventMessage BEGINSWITH "metal-HUD:""#]
        let pipe = Pipe()
        p.standardOutput = pipe
        p.standardError = FileHandle.nullDevice
        var buffer = Data()
        pipe.fileHandleForReading.readabilityHandler = { [weak self] h in
            let chunk = h.availableData
            if chunk.isEmpty { return }
            buffer.append(chunk)
            while let nl = buffer.firstIndex(of: 0x0A) {
                let line = buffer.subdata(in: buffer.startIndex..<nl)
                buffer.removeSubrange(buffer.startIndex...nl)
                self?.ingest(line)
            }
        }
        p.terminationHandler = { [weak self] _ in
            // `log stream` should run forever; if it dies, restart it after a moment.
            DispatchQueue.main.asyncAfter(deadline: .now() + 3) { self?.start() }
        }
        do { try p.run(); process = p; log("reading Metal HUD frame counters from the system log") }
        catch { log("could not start log stream: \(error)") }
    }

    private func ingest(_ line: Data) {
        guard let o = try? JSONSerialization.jsonObject(with: line) as? [String: Any],
              let msg = o["eventMessage"] as? String,
              let pidNum = o["processID"] as? Int,
              let r = msg.range(of: "metal-HUD: ") else { return }
        let fields = msg[r.upperBound...].split(separator: ",", maxSplits: 1)
        guard let first = fields.first, let frame = Int(first.trimmingCharacters(in: .whitespaces)) else { return }
        let pid = pid_t(pidNum)
        let now = Date()
        lock.lock(); defer { lock.unlock() }
        if let prev = last[pid] {
            let dt = now.timeIntervalSince(prev.time)
            let df = frame - prev.frame
            if dt > 0.3, dt < 5, df >= 0 {
                let fps = Double(df) / dt
                // Light smoothing so a single late log line doesn't spike the readout.
                let smoothed = readings[pid].map { 0.6 * fps + 0.4 * $0.fps } ?? fps
                readings[pid] = Reading(fps: smoothed, at: now)
            }
        }
        last[pid] = (frame, now)
    }

    func all() -> [pid_t: Double] {
        lock.lock(); defer { lock.unlock() }
        return readings.filter { Date().timeIntervalSince($0.value.at) < 3 }.mapValues(\.fps)
    }

    /// The freshest FPS among `pids` (a game and its children), if any logged in the last 3 s.
    func fps(for pids: Set<pid_t>) -> Double? {
        lock.lock(); defer { lock.unlock() }
        let fresh = readings.filter { pids.contains($0.key) && Date().timeIntervalSince($0.value.at) < 3 }
        return fresh.values.max(by: { $0.fps < $1.fps })?.fps
    }
}
