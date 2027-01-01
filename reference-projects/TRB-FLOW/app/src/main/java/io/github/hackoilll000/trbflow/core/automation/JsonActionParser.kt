package io.github.hackoilll000.trbflow.core.automation

import org.json.JSONArray
import org.json.JSONObject

sealed class JarvisAction(val wireName: String) {
    data class TapById(val nodeId: Int) : JarvisAction("tapById")
    data class TapCoord(val x: Int, val y: Int, val label: String = "") : JarvisAction("tapCoord")
    data class TypeText(val nodeId: Int, val text: String) : JarvisAction("typeText")
    data class Swipe(val direction: String) : JarvisAction("swipe")
    data class Scroll(val direction: String) : JarvisAction("scroll")
    data object PressBack : JarvisAction("pressBack")
    data object PressHome : JarvisAction("pressHome")
    data class OpenApp(val packageName: String) : JarvisAction("openApp")
    data class Wait(val ms: Long) : JarvisAction("wait")
    data class Done(val summary: String) : JarvisAction("done")
}

data class ParsedActionPlan(
    val thought: String = "",
    val expectedNext: String = "",
    val actions: List<JarvisAction>,
)

/**
 * Strict JSON parser for ARTEMIS / ADK structured tool calls produced by GBNF-constrained
 * llama.cpp models or local OpenAI-compatible servers.
 */
object JsonActionParser {

    fun parse(rawOutput: String): Result<ParsedActionPlan> {
        val cleaned = stripMarkdownFences(rawOutput).trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty model output"))
        }

        val jsonStr = extractBalancedJson(cleaned)
            ?: return Result.failure(IllegalArgumentException("No JSON object or array found in output"))

        return runCatching {
            if (jsonStr.startsWith("[")) {
                val arr = JSONArray(jsonStr)
                val actions = parseActionsArray(arr)
                require(actions.isNotEmpty()) { "Action array is empty" }
                ParsedActionPlan(actions = actions)
            } else {
                val obj = JSONObject(jsonStr)
                val thought = obj.optString("thought", obj.optString("plan", "")).trim()
                val expectedNext = obj.optString("expectedNext", obj.optString("verify", "")).trim()
                val arr = obj.optJSONArray("actions")
                val actions = if (arr != null) {
                    parseActionsArray(arr)
                } else {
                    listOf(parseSingleActionObject(obj))
                }
                require(actions.isNotEmpty()) { "No valid actions parsed" }
                ParsedActionPlan(
                    thought = thought,
                    expectedNext = expectedNext,
                    actions = actions,
                )
            }
        }
    }

    private fun parseActionsArray(arr: JSONArray): List<JarvisAction> = buildList {
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            add(parseSingleActionObject(item))
        }
    }

    private fun parseSingleActionObject(obj: JSONObject): JarvisAction {
        val actionRaw = obj.optString("action", obj.optString("tool", obj.optString("type", "")))
            .trim()
        val normalized = actionRaw.lowercase().replace("_", "")

        return when (normalized) {
            "tapbyid", "tapnode", "clicknode", "tap" -> {
                val nodeId = obj.optInt("nodeId", obj.optInt("node_id", obj.optInt("id", -1)))
                if (nodeId > 0) {
                    JarvisAction.TapById(nodeId)
                } else if (obj.has("x") && obj.has("y")) {
                    JarvisAction.TapCoord(obj.getInt("x"), obj.getInt("y"), obj.optString("label", ""))
                } else {
                    throw IllegalArgumentException("tapById requires valid positive nodeId")
                }
            }
            "tapcoord", "clickcoord", "clickxy" -> {
                require(obj.has("x") && obj.has("y")) { "tapCoord requires x and y coordinates" }
                JarvisAction.TapCoord(
                    x = obj.getInt("x"),
                    y = obj.getInt("y"),
                    label = obj.optString("label", ""),
                )
            }
            "typetext", "type", "inputtext", "settext" -> {
                val nodeId = obj.optInt("nodeId", obj.optInt("node_id", -1))
                val text = obj.optString("text", obj.optString("value", ""))
                require(text.isNotEmpty()) { "typeText requires non-empty text" }
                JarvisAction.TypeText(nodeId = nodeId, text = text)
            }
            "swipe" -> {
                val dir = obj.optString("dir", obj.optString("direction", "up")).lowercase()
                require(dir in setOf("up", "down", "left", "right")) { "Invalid swipe direction: $dir" }
                JarvisAction.Swipe(dir)
            }
            "scroll" -> {
                val dir = obj.optString("dir", obj.optString("direction", "down")).lowercase()
                require(dir in setOf("up", "down", "left", "right", "forward", "backward")) { "Invalid scroll direction: $dir" }
                JarvisAction.Scroll(dir)
            }
            "pressback", "back" -> JarvisAction.PressBack
            "presshome", "home" -> JarvisAction.PressHome
            "openapp", "launchapp", "open" -> {
                val pkg = obj.optString("packageName", obj.optString("package", obj.optString("app", ""))).trim()
                require(pkg.isNotEmpty()) { "openApp requires packageName" }
                JarvisAction.OpenApp(pkg)
            }
            "wait", "sleep" -> {
                val ms = obj.optLong("ms", obj.optLong("durationMs", 600L)).coerceIn(50L, 10_000L)
                JarvisAction.Wait(ms)
            }
            "done", "finish", "complete" -> {
                val summary = obj.optString("summary", obj.optString("text", "Task completed")).trim()
                JarvisAction.Done(summary.ifEmpty { "Task completed" })
            }
            else -> throw IllegalArgumentException("Unsupported action: '$actionRaw'")
        }
    }

    internal fun stripMarkdownFences(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            val endFence = s.lastIndexOf("```")
            if (endFence >= 0) s = s.substring(0, endFence)
        }
        return s.trim()
    }

    private fun extractBalancedJson(text: String): String? {
        val firstObj = text.indexOf('{')
        val firstArr = text.indexOf('[')
        val start = when {
            firstObj == -1 && firstArr == -1 -> return null
            firstObj == -1 -> firstArr
            firstArr == -1 -> firstObj
            else -> minOf(firstObj, firstArr)
        }
        val openChar = text[start]
        val closeChar = if (openChar == '{') '}' else ']'
        var depth = 0
        var inString = false
        var escaped = false

        for (i in start until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == openChar) depth++
                else if (ch == closeChar) {
                    depth--
                    if (depth == 0) {
                        return text.substring(start, i + 1)
                    }
                }
            }
        }
        return text.substring(start)
    }
}
