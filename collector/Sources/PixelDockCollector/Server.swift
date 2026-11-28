import Foundation
import Network

/// WebSocket server on :8765, advertised over Bonjour as `_pixeldock._tcp` so the phone finds it
/// without configuration. Every connected client receives the latest frame once per second.
final class Server {
    private let listener: NWListener
    private var clients: [ObjectIdentifier: NWConnection] = [:]
    private let queue = DispatchQueue(label: "pixeldock.server")
    var onClientCountChange: ((Int) -> Void)?

    init(port: UInt16 = 8765) throws {
        let ws = NWProtocolWebSocket.Options()
        ws.autoReplyPing = true
        let params = NWParameters.tcp
        params.defaultProtocolStack.applicationProtocols.insert(ws, at: 0)
        params.allowLocalEndpointReuse = true
        listener = try NWListener(using: params, on: NWEndpoint.Port(rawValue: port)!)
        listener.service = NWListener.Service(name: Host.current().localizedName ?? "Mac", type: "_pixeldock._tcp")
        listener.newConnectionHandler = { [weak self] c in self?.accept(c) }
        listener.stateUpdateHandler = { state in log("listener: \(state)") }
    }

    func start() { listener.start(queue: queue) }

    private func accept(_ c: NWConnection) {
        let id = ObjectIdentifier(c)
        c.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.clients[id] = c
                log("phone connected (\(self.clients.count))")
                self.onClientCountChange?(self.clients.count)
                self.receive(c)
            case .failed, .cancelled:
                self.clients[id] = nil
                self.onClientCountChange?(self.clients.count)
            default: break
            }
        }
        c.start(queue: queue)
    }

    /// Drain incoming frames (pings/close) so the connection stays healthy.
    private func receive(_ c: NWConnection) {
        c.receiveMessage { [weak self] _, _, _, error in
            if error == nil { self?.receive(c) } else { c.cancel() }
        }
    }

    func broadcast(_ text: String) {
        queue.async {
            let meta = NWProtocolWebSocket.Metadata(opcode: .text)
            let ctx = NWConnection.ContentContext(identifier: "frame", metadata: [meta])
            let data = Data(text.utf8)
            for c in self.clients.values {
                c.send(content: data, contentContext: ctx, isComplete: true, completion: .contentProcessed { _ in })
            }
        }
    }
}

func log(_ s: String) {
    let f = DateFormatter()
    f.dateFormat = "HH:mm:ss"
    print("[\(f.string(from: Date()))] \(s)")
    fflush(stdout)
}
