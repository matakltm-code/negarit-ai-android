import Foundation
import Combine

struct OfflineRouteAction: Identifiable {
    let id = UUID()
    let timestamp: String
    let command: String
    let result: String
    let blockedBySafety: Bool
}

@MainActor
final class OfflineCommandRouter: ObservableObject {
    @Published var history: [OfflineRouteAction] = []
    @Published var a2aEndpoint: String = "http://127.0.0.1:8765/a2a"
    @Published var a2aToken: String = "local-token"

    private let blockedKeywords = [
        "bank", "upi", "paytm", "phonepe", "gpay", "bitwarden", "1password", "keyguard"
    ]

    func executeOfflineCommand(_ raw: String) -> OfflineRouteAction {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        let ts = DateFormatter.localizedString(from: Date(), dateStyle: .none, timeStyle: .medium)

        if blockedKeywords.contains(where: { lower.contains($0) }) {
            let entry = OfflineRouteAction(
                timestamp: ts,
                command: trimmed,
                result: "Blocked by SensitivePackageGuard (banking/UPI/password vault protected).",
                blockedBySafety: true
            )
            history.insert(entry, at: 0)
            return entry
        }

        let summary: String
        if lower.hasPrefix("note:") || lower.contains("save note") {
            let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            if let fileUrl = docs?.appendingPathComponent("trb_note_\(Int(Date().timeIntervalSince1970)).txt") {
                try? trimmed.write(to: fileUrl, atomically: true, encoding: .utf8)
                summary = "Saved offline note to Documents/\(fileUrl.lastPathComponent)"
            } else {
                summary = "Documents directory unavailable."
            }
        } else if lower.contains("status") || lower.contains("diagnostic") {
            let ramMb = ProcessInfo.processInfo.physicalMemory / (1024 * 1024)
            summary = "iOS Runtime OK • Physical RAM: \(ramMb) MB • Cores: \(ProcessInfo.processInfo.processorCount)"
        } else {
            summary = "Queued offline plan for '\(trimmed)' (connect llama-server or Android A2A for live execution)."
        }

        let entry = OfflineRouteAction(timestamp: ts, command: trimmed, result: summary, blockedBySafety: false)
        history.insert(entry, at: 0)
        return entry
    }

    func delegateToAndroidA2A(goal: String) async -> String {
        guard let url = URL(string: a2aEndpoint) else { return "Invalid A2A endpoint URL" }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 12
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(a2aToken)", forHTTPHeaderField: "Authorization")
        let body: [String: Any] = [
            "jsonrpc": "2.0",
            "id": 1,
            "method": "tasks/send",
            "params": ["mode": "pro", "goal": goal]
        ]
        do {
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
            let (data, _) = try await URLSession.shared.data(for: req)
            return String(data: data, encoding: .utf8) ?? "Sent"
        } catch {
            return "A2A unreachable: \(error.localizedDescription)"
        }
    }
}
