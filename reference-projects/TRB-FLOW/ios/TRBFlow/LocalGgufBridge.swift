import Foundation
import Combine

struct GgufSafetyProfile {
    let deviceRamMb: Int
    let recommendedMaxModelMb: Int
    let contextLength: Int
    let threads: Int
    let gpuLayers: Int
}

@MainActor
final class LocalGgufBridge: ObservableObject {
    @Published var bridgeEndpoint: String = "http://127.0.0.1:11434/v1"
    @Published var activeModelName: String = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"
    @Published var importedFilePath: String?
    @Published var statusMessage: String = "100% Free Offline Router Ready • Zero API Keys"
    @Published var isGenerating: Bool = false

    var safetyProfile: GgufSafetyProfile {
        let totalRamMb = Int(ProcessInfo.processInfo.physicalMemory / (1024 * 1024))
        let maxModel = totalRamMb <= 4096 ? 1200 : 2800
        let ctx = totalRamMb <= 4096 ? 1024 : 2048
        let threads = max(2, min(4, ProcessInfo.processInfo.processorCount / 2))
        return GgufSafetyProfile(
            deviceRamMb: totalRamMb,
            recommendedMaxModelMb: maxModel,
            contextLength: ctx,
            threads: threads,
            gpuLayers: 0
        )
    }

    func validateGgufHeader(at url: URL) -> Bool {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? handle.close() }
        let magic = try? handle.read(upToCount: 4)
        return magic == Data("GGUF".utf8)
    }

    func importGguf(url: URL) {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }

        guard validateGgufHeader(at: url) else {
            statusMessage = "Rejected \(url.lastPathComponent): invalid GGUF magic header."
            return
        }
        let attrs = try? FileManager.default.attributesOfItem(atPath: url.path)
        let bytes = (attrs?[.size] as? NSNumber)?.int64Value ?? 0
        let mb = Int(bytes / (1024 * 1024))
        if mb > safetyProfile.recommendedMaxModelMb {
            statusMessage = "iOS RAM Guard: \(mb) MB exceeds safe \(safetyProfile.recommendedMaxModelMb) MB limit."
            return
        }
        importedFilePath = url.path
        activeModelName = url.lastPathComponent
        statusMessage = "Verified GGUF: \(url.lastPathComponent) (\(mb) MB, ctx=\(safetyProfile.contextLength))"
    }

    func queryLocalBridge(systemPrompt: String, userPrompt: String) async -> Result<String, Error> {
        let base = bridgeEndpoint.trimmingCharacters(in: CharacterSet(charactersIn: "/ "))
        guard let url = URL(string: "\(base)/chat/completions") else {
            return .failure(NSError(domain: "TRBFlow", code: -1, userInfo: [NSLocalizedDescriptionKey: "Invalid bridge URL"]))
        }
        isGenerating = true
        defer { isGenerating = false }

        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 20
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer local-free", forHTTPHeaderField: "Authorization")

        let payload: [String: Any] = [
            "model": activeModelName,
            "messages": [
                ["role": "system", "content": systemPrompt],
                ["role": "user", "content": userPrompt]
            ],
            "temperature": 0.1
        ]
        do {
            req.httpBody = try JSONSerialization.data(withJSONObject: payload)
            let (data, response) = try await URLSession.shared.data(for: req)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            guard (200...299).contains(code) else {
                return .failure(NSError(domain: "TRBFlow", code: code, userInfo: [NSLocalizedDescriptionKey: "Bridge HTTP \(code)"]))
            }
            if let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any],
               let choices = obj["choices"] as? [[String: Any]],
               let msg = choices.first?["message"] as? [String: Any],
               let text = msg["content"] as? String {
                return .success(text)
            }
            return .success(String(data: data, encoding: .utf8) ?? "")
        } catch {
            return .failure(error)
        }
    }
}
