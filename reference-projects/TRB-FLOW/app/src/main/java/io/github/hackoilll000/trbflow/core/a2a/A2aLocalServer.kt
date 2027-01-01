package io.github.hackoilll000.trbflow.core.a2a

import io.github.hackoilll000.trbflow.core.logging.SanitizedLogger
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class A2aServerUiState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 8765,
    val requireAuthToken: Boolean = false,
    val lastRequestSummary: String = "A2A Server idle",
    val errorText: String? = null,
) {
    val baseUrl: String get() = "http://$host:$port"
}

/**
 * Optional local Ktor CIO HTTP server (`127.0.0.1:8765`, toggleable in Settings)
 * exposing JARVIS Phone OS over the Agent2Agent (A2A) JSON-RPC 2.0 protocol.
 */
class A2aLocalServer(
    val router: A2aJsonRpcRouter,
) {
    private val _state = MutableStateFlow(A2aServerUiState())
    val state: StateFlow<A2aServerUiState> = _state.asStateFlow()

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @Synchronized
    fun start(
        host: String = "127.0.0.1",
        port: Int = 8765,
        requireAuthToken: Boolean = false,
    ) {
        if (server != null) return
        runCatching {
            val engine = embeddedServer(CIO, host = host, port = port) {
                routing {
                    get("/.well-known/agent.json") {
                        val card = router.agentCardJson(host = host, port = port)
                        _state.update { it.copy(lastRequestSummary = "GET /.well-known/agent.json") }
                        call.respondText(card, ContentType.Application.Json, HttpStatusCode.OK)
                    }
                    post("/a2a") {
                        val body = call.receiveText()
                        val auth = call.request.header("Authorization")
                            ?: call.request.header("X-Local-Token")
                        val responseJson = router.handleJsonRpc(
                            rawBody = body,
                            authHeader = auth,
                            requireToken = _state.value.requireAuthToken,
                        )
                        _state.update { it.copy(lastRequestSummary = "POST /a2a (${body.length}B)") }
                        call.respondText(responseJson, ContentType.Application.Json, HttpStatusCode.OK)
                    }
                }
            }.start(wait = false)

            server = engine
            _state.value = A2aServerUiState(
                isRunning = true,
                host = host,
                port = port,
                requireAuthToken = requireAuthToken,
                lastRequestSummary = "Listening on http://$host:$port",
                errorText = null,
            )
            SanitizedLogger.i("A2aServer", "Started Ktor A2A server on http://$host:$port")
        }.onFailure { err ->
            _state.update {
                it.copy(
                    isRunning = false,
                    errorText = err.message ?: "Failed to bind port $port",
                )
            }
            SanitizedLogger.e("A2aServer", "Failed to start Ktor A2A server", err)
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.stop(gracePeriodMillis = 200L, timeoutMillis = 500L) }
        server = null
        _state.update {
            it.copy(
                isRunning = false,
                lastRequestSummary = "A2A Server stopped",
                errorText = null,
            )
        }
    }
}
