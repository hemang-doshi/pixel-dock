import Foundation

/// One second of Metal HUD data, parsed from a full `metal-HUD:` line:
///
///     metal-HUD: <first-frame>,<gpu-mem MB>,<process-mem MB>,<interval ms>,<gpu ms>,<interval ms>,<gpu ms>,…
///
/// The unified log redacts everything after the memory figures, but the game's own stderr (which
/// NXNative and the FH3 launcher write to a log file) carries the whole line, so this gives a
/// present interval and a GPU time for every frame.
struct HudSecond {
    let firstFrame: Int
    let gpuMemMB: Double
    let memMB: Double
    let frameTimes: [Double]
    let gpuTimes: [Double]

    static func parse(_ line: Substring) -> HudSecond? {
        guard let r = line.range(of: "metal-HUD: ") else { return nil }
        let f = line[r.upperBound...].split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        guard f.count >= 5, let first = Int(f[0]), let gm = Double(f[1]), let pm = Double(f[2]) else { return nil }
        var frames: [Double] = []
        var gpus: [Double] = []
        var i = 3
        while i + 1 < f.count {
            guard let ft = Double(f[i]), let gt = Double(f[i + 1]) else { break }
            frames.append(ft)
            gpus.append(gt)
            i += 2
        }
        guard !frames.isEmpty else { return nil }
        return HudSecond(firstFrame: first, gpuMemMB: gm, memMB: pm, frameTimes: frames, gpuTimes: gpus)
    }
}

/// Follows a log file like `tail -F`: starts at the end, survives truncation and rotation.
final class LogTail {
    let url: URL
    private var offset: UInt64 = 0
    private var inode: UInt64 = 0
    private var partial = Data()

    init(_ url: URL) {
        self.url = url
        (inode, offset) = LogTail.stat(url) ?? (0, 0)
    }

    private static func stat(_ url: URL) -> (UInt64, UInt64)? {
        guard let a = try? FileManager.default.attributesOfItem(atPath: url.path),
              let ino = (a[.systemFileNumber] as? NSNumber)?.uint64Value,
              let size = (a[.size] as? NSNumber)?.uint64Value else { return nil }
        return (ino, size)
    }

    /// New complete lines since the last call.
    func read() -> [Substring] {
        guard let (ino, size) = LogTail.stat(url) else { return [] }
        if ino != inode || size < offset { inode = ino; offset = 0; partial.removeAll() } // rotated or truncated
        guard size > offset, let h = try? FileHandle(forReadingFrom: url) else { return [] }
        defer { try? h.close() }
        try? h.seek(toOffset: offset)
        // Never pull more than 2 MB in one go (e.g. a huge backlog right after rotation).
        let want = min(size - offset, 2_000_000)
        guard let data = try? h.read(upToCount: Int(want)), !data.isEmpty else { return [] }
        offset += UInt64(data.count)
        partial.append(data)
        guard let lastNL = partial.lastIndex(of: 0x0A) else { return [] }
        let complete = partial[..<lastNL]
        partial = Data(partial[partial.index(after: lastNL)...])
        let text = String(decoding: complete, as: UTF8.self)
        return text.split(separator: "\n")
    }
}

/// Per-game sources of full HUD lines, keyed by bundle id.
enum HudFiles {
    static func url(for bundleId: String) -> URL? {
        let home = FileManager.default.homeDirectoryForCurrentUser
        switch bundleId {
        case "org.nxnative.0100c49025d3e000": return home.appendingPathComponent("Library/Logs/nxnative/0100C49025D3E000.log")
        case "local.fh3.launcher":
            return home.appendingPathComponent("Library/Application Support/CrossOver/Bottles/fh3/drive_c/Azimuth/data/logs/metal-hud.log")
        case "com.kegworks.FarCry5284682223":
            // Wineskin wrapper with Debug Mode=1: the launcher captures Wine stderr
            // (incl. metal-HUD lines) into LastRunWine.log, truncated on every launch.
            return URL(fileURLWithPath: "/Applications/Far Cry 5.app/Contents/SharedSupport/Logs/LastRunWine.log")
        default: return nil
        }
    }
}
