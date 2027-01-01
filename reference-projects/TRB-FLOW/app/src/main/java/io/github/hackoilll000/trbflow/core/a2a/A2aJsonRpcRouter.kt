package io.github.hackoilll000.trbflow.core.a2a

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class A2aTaskState(val wireName: String) {
    SUBMITTED("submitted"),
    WORKING("working"),
    COMPLETED("completed"),
    FAILED("failed"),
    CANCELED("canceled"),
}

data class A2aTaskRecord(
    val id: String,
    val goal: String,
    val executionMode: String,
    val state: A2aTaskState,
    val stepCount: Int = 0,
    val summary: String = "",
    val logs: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Pure Kotlin Agent2Agent (A2A) JSON-RPC 2.0 router & task state registry.
 * Handles `GET /.well-known/agent.json` Agent Card generation and `POST /a2a`
 * `tasks/send` and `tasks/get` requests.
 */
class A2aJsonRpcRouter(
    private val localToken: String = DEFAULT_LOCAL_TOKEN,
    private val onDispatchTask: (taskId: String, goal: String, mode: String) -> Unit = { _, _, _ -> },
) {
    private val tasks = ConcurrentHashMap<String, A2aTaskRecord>()

    fun agentCardJson(host: String = "127.0.0.1", port: Int = 8765): String {
        val card = JSONObject().apply {
            put("name", "JARVIS Phone OS")
            put("description", "100% offline autonomous Android agent powered by ARTEMIS UI tree + OCR fallback, ADK Planner/Executor/Verifier, and local llama.cpp GGUF.")
            put("url", "http://$host:$port/a2a")
            put("version", "2.0.0")
            put("protocolVersion", "0.2.2")
            put(
                "capabilities",
                JSONObject()
                    .put("streaming", false)
                    .put("pushNotifications", false)
                    .put("stateTransitionHistory", true),
            )
            put(
                "authentication",
                JSONObject()
                    .put("schemes", JSONArray().put("bearer"))
                    .put("auth", localToken),
            )
            put(
                "skills",
                JSONArray().apply {
                    put(
                        JSONObject()
                            .put("id", "android_ui_automation")
                            .put("name", "Android UI Automation")
                            .put("description", "Navigate apps, tap Accessibility nodes or OCR coordinates, type text, and run cross-app Android tasks."),
                    )
                    put(
                        JSONObject()
                            .put("id", "app_testing")
                            .put("name", "AutoQA App Testing")
                            .put("description", "Inspect UI trees, verify screen transitions, and collect pass/fail execution traces."),
                    )
                    put(
                        JSONObject()
                            .put("id", "device_routine")
                            .put("name", "Device Routine Runner")
                            .put("description", "Execute Morning Focus Mode, DND toggle, and local maintenance workflows."),
                    )
                },
            )
        }
        return card.toString(2)
    }

    fun handleJsonRpc(
        rawBody: String,
        authHeader: String? = null,
        requireToken: Boolean = false,
    ): String {
        if (requireToken && !isAuthorized(authHeader)) {
            return errorResponse(JSONObject.NULL, -32001, "Unauthorized: invalid or missing local-token")
        }

        val req = runCatching { JSONObject(rawBody) }.getOrElse {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: invalid JSON payload")
        }

        val idVal: Any = if (req.has("id") && !req.isNull("id")) req.get("id") else JSONObject.NULL
        val version = req.optString("jsonrpc", "")
        if (version != "2.0") {
            return errorResponse(idVal, -32600, "Invalid Request: jsonrpc must be '2.0'")
        }

        val method = req.optString("method", "").trim()
        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "tasks/send" -> handleTasksSend(idVal, params)
            "tasks/get" -> handleTasksGet(idVal, params)
            "tasks/cancel" -> handleTasksCancel(idVal, params)
            "" -> errorResponse(idVal, -32600, "Invalid Request: missing method")
            else -> errorResponse(idVal, -32601, "Method not found: $method")
        }
    }

    fun updateTaskStatus(
        taskId: String,
        state: A2aTaskState,
        stepCount: Int? = null,
        summary: String? = null,
        logLine: String? = null,
    ) {
        tasks.computeIfPresent(taskId) { _, existing ->
            existing.copy(
                state = state,
                stepCount = stepCount ?: existing.stepCount,
                summary = summary ?: existing.summary,
                logs = if (logLine.isNullOrBlank()) existing.logs else (existing.logs + logLine).takeLast(30),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun getTask(taskId: String): A2aTaskRecord? = tasks[taskId]

    private fun handleTasksSend(idVal: Any, params: JSONObject): String {
        val goal = extractGoal(params).trim()
        if (goal.isEmpty()) {
            return errorResponse(idVal, -32602, "Invalid params: missing task message text or goal")
        }
        val taskId = params.optString("id", "").trim().ifBlank { "a2a-${UUID.randomUUID().toString().take(8)}" }
        val mode = params.optString("mode", "flash").trim().lowercase().let {
            if (it == "pro") "pro" else "flash"
        }

        val record = A2aTaskRecord(
            id = taskId,
            goal = goal,
            executionMode = mode,
            state = A2aTaskState.SUBMITTED,
            summary = "Task accepted ($mode mode)",
            logs = listOf("Submitted via A2A: $goal"),
        )
        tasks[taskId] = record
        runCatching { onDispatchTask(taskId, goal, mode) }
            .onFailure { err ->
                tasks[taskId] = record.copy(
                    state = A2aTaskState.FAILED,
                    summary = err.message ?: "Dispatch error",
                )
            }

        val current = tasks[taskId] ?: record
        return successResponse(idVal, current.toResultJson())
    }

    private fun handleTasksGet(idVal: Any, params: JSONObject): String {
        val taskId = params.optString("id", "").trim()
        if (taskId.isEmpty()) {
            return errorResponse(idVal, -32602, "Invalid params: missing task id")
        }
        val record = tasks[taskId]
            ?: return errorResponse(idVal, -32602, "Task not found: $taskId")
        return successResponse(idVal, record.toResultJson())
    }

    private fun handleTasksCancel(idVal: Any, params: JSONObject): String {
        val taskId = params.optString("id", "").trim()
        if (taskId.isEmpty()) {
            return errorResponse(idVal, -32602, "Invalid params: missing task id")
        }
        val updated = tasks.computeIfPresent(taskId) { _, existing ->
            existing.copy(
                state = A2aTaskState.CANCELED,
                summary = "Canceled via A2A request",
                updatedAtMs = System.currentTimeMillis(),
            )
        } ?: return errorResponse(idVal, -32602, "Task not found: $taskId")
        return successResponse(idVal, updated.toResultJson())
    }

    private fun extractGoal(params: JSONObject): String {
        val directGoal = params.optString("goal", "").trim()
        if (directGoal.isNotEmpty()) return directGoal
        val directText = params.optString("text", "").trim()
        if (directText.isNotEmpty()) return directText
        val msg = params.optJSONObject("message") ?: return ""
        val parts = msg.optJSONArray("parts") ?: return msg.optString("text", "")
        val collected = mutableListOf<String>()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val t = part.optString("text", "").trim()
            if (t.isNotEmpty()) collected.add(t)
        }
        return collected.joinToString(" ")
    }

    private fun isAuthorized(authHeader: String?): Boolean {
        val raw = authHeader?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val stripped = if (raw.startsWith("Bearer ", ignoreCase = true)) {
            raw.substring(7).trim()
        } else {
            raw
        }
        return stripped == localToken
    }

    private fun A2aTaskRecord.toResultJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("goal", goal)
        put("mode", executionMode)
        put("stepCount", stepCount)
        put(
            "status",
            JSONObject()
                .put("state", state.wireName)
                .put("message", summary)
                .put("timestampMs", updatedAtMs),
        )
        put("logs", JSONArray(logs))
    }

    private fun successResponse(idVal: Any, result: JSONObject): String = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", idVal)
        put("result", result)
    }.toString()

    private fun errorResponse(idVal: Any, code: Int, message: String): String = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", idVal)
        put(
            "error",
            JSONObject()
                .put("code", code)
                .put("message", message),
        )
    }.toString()

    companion object {
        const val DEFAULT_LOCAL_TOKEN = "local-token"
    }
}
