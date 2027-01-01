import SwiftUI
import UniformTypeIdentifiers

struct ContentView: View {
    @EnvironmentObject var bridge: LocalGgufBridge
    @EnvironmentObject var router: OfflineCommandRouter
    @State private var goalText: String = ""
    @State private var showGgufImporter: Bool = false

    private let bg = Color(red: 0.094, green: 0.106, blue: 0.125)
    private let card = Color(red: 0.129, green: 0.149, blue: 0.180)
    private let cyan = Color(red: 0.361, green: 0.882, blue: 0.902)
    private let green = Color(red: 0.133, green: 0.773, blue: 0.369)

    var body: some View {
        TabView {
            consoleTab
                .tabItem { Label("Console", systemImage: "bolt.fill") }
            modelsTab
                .tabItem { Label("Models", systemImage: "cpu") }
            diagnosticsTab
                .tabItem { Label("Diagnostics", systemImage: "shield.checkered") }
        }
        .tint(cyan)
        .background(bg)
        .fileImporter(
            isPresented: $showGgufImporter,
            allowedContentTypes: [.data],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let first = urls.first {
                bridge.importGguf(url: first)
            }
        }
    }

    private var consoleTab: some View {
        NavigationStack {
            VStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("JARVIS OS • iOS")
                        .font(.title2.bold())
                        .foregroundColor(.white)
                    Text("100% Free • Offline Router, GGUF Bridge & A2A Client")
                        .font(.caption)
                        .foregroundColor(cyan)
                    Text(bridge.statusMessage)
                        .font(.caption2)
                        .foregroundColor(green)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
                .background(card)
                .cornerRadius(14)

                HStack(spacing: 8) {
                    TextField("Enter command or goal...", text: $goalText)
                        .textFieldStyle(.roundedBorder)
                    Button("Run") {
                        let cmd = goalText
                        goalText = ""
                        _ = router.executeOfflineCommand(cmd)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(cyan)
                }

                List(router.history) { item in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(item.command).bold().foregroundColor(.white)
                            Spacer()
                            Text(item.timestamp).font(.caption2).foregroundColor(.secondary)
                        }
                        Text(item.result)
                            .font(.caption)
                            .foregroundColor(item.blockedBySafety ? .red : green)
                    }
                    .listRowBackground(card)
                }
                .scrollContentBackground(.hidden)
            }
            .padding()
            .background(bg)
            .navigationTitle("TRB Flow v2.0.0")
        }
    }

    private var modelsTab: some View {
        NavigationStack {
            Form {
                Section("Embedded GGUF Inspector") {
                    Text("Active: \(bridge.activeModelName)")
                    Button("Import .gguf Model") { showGgufImporter = true }
                        .foregroundColor(cyan)
                }
                Section("Local OpenAI-Compatible Bridge") {
                    TextField("Endpoint", text: $bridge.bridgeEndpoint)
                    TextField("Model ID", text: $bridge.activeModelName)
                }
                Section("A2A Android Bridge") {
                    TextField("Android A2A URL", text: $router.a2aEndpoint)
                }
            }
            .scrollContentBackground(.hidden)
            .background(bg)
            .navigationTitle("Local Models & A2A")
        }
    }

    private var diagnosticsTab: some View {
        NavigationStack {
            let prof = bridge.safetyProfile
            List {
                Section("iOS Hardware Safety Profile") {
                    Text("Physical RAM: \(prof.deviceRamMb) MB")
                    Text("Max Safe GGUF Size: \(prof.recommendedMaxModelMb) MB")
                    Text("Safe Context Window: \(prof.contextLength) tokens")
                    Text("Threads: \(prof.threads) • GPU Layers: \(prof.gpuLayers)")
                }
                Section("Privacy & Compliance") {
                    Text("Zero Cloud API Keys • Zero Telemetry • MIT License")
                    Text("Bundle ID: io.github.hackoilll000.trbflow.ios")
                }
            }
            .scrollContentBackground(.hidden)
            .background(bg)
            .navigationTitle("Diagnostics")
        }
    }
}
