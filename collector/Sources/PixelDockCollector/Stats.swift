import AppKit
import Foundation

/// CPU and GPU readings that need no root and no entitlements.
enum Stats {
    struct Proc { let pid: pid_t; let ppid: pid_t; let cpu: Double; let comm: String }

    /// One `ps` snapshot of every process, shared by CPU and FPS attribution.
    static func processes() -> [Proc] {
        guard let out = run("/bin/ps", ["-A", "-o", "pid=,ppid=,%cpu=,comm="]) else { return [] }
        return out.split(separator: "\n").compactMap { line in
            let parts = line.split(separator: " ", maxSplits: 3, omittingEmptySubsequences: true)
            guard parts.count >= 3, let p = pid_t(parts[0]), let pp = pid_t(parts[1]), let c = Double(parts[2]) else { return nil }
            return Proc(pid: p, ppid: pp, cpu: c, comm: parts.count == 4 ? String(parts[3]) : "")
        }
    }

    /// `root` and all its descendants; for a translated game, also every CrossOver/Wine process
    /// (they appear as `wine*` binaries or Windows paths like `C:\\…`).
    static func gamePids(root: pid_t, translated: Bool, in table: [Proc]) -> Set<pid_t> {
        var children: [pid_t: [pid_t]] = [:]
        for p in table { children[p.ppid, default: []].append(p.pid) }
        var out = Set<pid_t>()
        var stack = [root]
        while let p = stack.popLast(), out.insert(p).inserted { stack.append(contentsOf: children[p] ?? []) }
        if translated {
            for p in table {
                let c = p.comm.lowercased()
                if c.contains("wine") || c.hasPrefix("c:\\") || c.contains("crossover") { out.insert(p.pid) }
            }
        }
        return out
    }

    /// Whole-machine CPU share (0–100) of a set of processes.
    static func cpu(of pids: Set<pid_t>, in table: [Proc]) -> Double {
        let total = table.filter { pids.contains($0.pid) }.reduce(0) { $0 + $1.cpu }
        return min(100, total / Double(ProcessInfo.processInfo.activeProcessorCount))
    }

    /// Apple Silicon reports GPU utilisation in the IOAccelerator's PerformanceStatistics.
    static func gpu() -> Double? {
        guard let out = run("/usr/sbin/ioreg", ["-r", "-d", "1", "-c", "IOAccelerator"]) else { return nil }
        guard let r = out.range(of: #""Device Utilization %"=(\d+)"#, options: .regularExpression) else { return nil }
        let digits = out[r].split(separator: "=").last.map(String.init) ?? ""
        return Double(digits)
    }

    static func iconBase64(_ url: URL?) -> String? {
        guard let url else { return nil }
        let icon = NSWorkspace.shared.icon(forFile: url.path)
        let size = NSSize(width: 256, height: 256)
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 256, pixelsHigh: 256, bitsPerSample: 8,
                                         samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB,
                                         bytesPerRow: 0, bitsPerPixel: 0) else { return nil }
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        icon.draw(in: NSRect(origin: .zero, size: size))
        NSGraphicsContext.restoreGraphicsState()
        return rep.representation(using: .png, properties: [:])?.base64EncodedString()
    }

    private static func run(_ path: String, _ args: [String]) -> String? {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: path)
        p.arguments = args
        let pipe = Pipe()
        p.standardOutput = pipe
        p.standardError = FileHandle.nullDevice
        do { try p.run() } catch { return nil }
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit()
        return String(data: data, encoding: .utf8)
    }
}
