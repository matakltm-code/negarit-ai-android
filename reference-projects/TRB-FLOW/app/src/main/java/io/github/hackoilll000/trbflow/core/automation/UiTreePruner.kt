package io.github.hackoilll000.trbflow.core.automation

import kotlin.math.ceil

data class RawUiNode(
    val className: String = "",
    val text: String = "",
    val contentDesc: String = "",
    val viewIdName: String = "",
    val packageName: String = "",
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val visibleToUser: Boolean = true,
    val isPassword: Boolean = false,
) {
    val width: Int get() = boundsRight - boundsLeft
    val height: Int get() = boundsBottom - boundsTop
    val centerX: Int get() = (boundsLeft + boundsRight) / 2
    val centerY: Int get() = (boundsTop + boundsBottom) / 2
}

data class CompactUiNode(
    val id: Int,
    val role: String,
    val text: String,
    val contentDesc: String,
    val bounds: String,
    val clickable: Boolean,
    val editable: Boolean,
    val boundsLeft: Int,
    val boundsTop: Int,
    val boundsRight: Int,
    val boundsBottom: Int,
    val centerX: Int,
    val centerY: Int,
    val viewIdName: String = "",
    val packageName: String = "",
    val isPassword: Boolean = false,
) {
    fun toPromptLine(): String = buildString {
        append("[").append(id).append("] ")
        append(role)
        if (text.isNotBlank()) append(" \"").append(text).append("\"")
        if (contentDesc.isNotBlank() && contentDesc != text) append(" desc=\"").append(contentDesc).append("\"")
        append(" ").append(bounds)
        val flags = mutableListOf<String>()
        if (clickable) flags.add("tap")
        if (editable) flags.add("edit")
        if (isPassword) flags.add("masked")
        if (flags.isNotEmpty()) append(" [").append(flags.joinToString(",")).append("]")
    }
}

data class PrunedUiTree(
    val nodes: List<CompactUiNode>,
    val promptText: String,
    val estimatedTokens: Int,
    val droppedCount: Int,
)

/**
 * Extracts a compact, indexed UI tree ([id, role, text, contentDesc, bounds, clickable, editable])
 * pruned of invisible, zero-area, and layout-only container nodes to keep prompts < 800 tokens
 * for fast 3B/4B on-device GGUF models.
 */
object UiTreePruner {

    private val layoutContainerClasses = setOf(
        "android.widget.FrameLayout",
        "android.widget.LinearLayout",
        "android.widget.RelativeLayout",
        "android.view.ViewGroup",
        "android.view.View",
        "androidx.constraintlayout.widget.ConstraintLayout",
        "androidx.coordinatorlayout.widget.CoordinatorLayout",
        "androidx.compose.ui.platform.ComposeView",
    )

    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        return ceil(text.length / 3.8).toInt().coerceAtLeast(1)
    }

    fun shortRole(className: String): String {
        val simple = className.substringAfterLast('.').trim()
        return when {
            simple.isBlank() -> "Node"
            simple.contains("EditText", ignoreCase = true) -> "Input"
            simple.contains("ImageButton", ignoreCase = true) -> "IconBtn"
            simple.contains("Button", ignoreCase = true) -> "Btn"
            simple.contains("TextView", ignoreCase = true) -> "Text"
            simple.contains("Switch", ignoreCase = true) || simple.contains("CheckBox", ignoreCase = true) -> "Toggle"
            simple.contains("ImageView", ignoreCase = true) -> "Icon"
            simple.contains("RecyclerView", ignoreCase = true) || simple.contains("ScrollView", ignoreCase = true) -> "List"
            else -> simple.take(14)
        }
    }

    fun prune(
        rawNodes: List<RawUiNode>,
        maxNodes: Int = 45,
        maxTokensBudget: Int = 780,
    ): PrunedUiTree {
        val compact = mutableListOf<CompactUiNode>()
        val seenKeys = HashSet<String>()
        var dropped = 0
        var nextId = 1

        val charBudget = (maxTokensBudget * 3.6).toInt().coerceAtLeast(240)
        val lines = mutableListOf<String>()
        var totalChars = 0

        for (raw in rawNodes) {
            if (compact.size >= maxNodes) {
                dropped++
                continue
            }
            if (!raw.visibleToUser || raw.width <= 0 || raw.height <= 0) {
                dropped++
                continue
            }
            val safeText = if (raw.isPassword) "••••" else raw.text.replace('\n', ' ').trim().take(52)
            val safeDesc = if (raw.isPassword) "" else raw.contentDesc.replace('\n', ' ').trim().take(48)
            val hasLabel = safeText.isNotBlank() || safeDesc.isNotBlank()
            val isInteractive = raw.clickable || raw.editable || raw.scrollable

            val isPureLayout = raw.className in layoutContainerClasses ||
                raw.className.endsWith("Layout") ||
                raw.className.endsWith("ViewGroup")

            if (!isInteractive && !hasLabel) {
                dropped++
                continue
            }
            if (isPureLayout && !isInteractive && !hasLabel) {
                dropped++
                continue
            }

            val dedupKey = "${raw.className}|$safeText|$safeDesc|${raw.boundsLeft},${raw.boundsTop},${raw.boundsRight},${raw.boundsBottom}"
            if (!seenKeys.add(dedupKey)) {
                dropped++
                continue
            }

            val node = CompactUiNode(
                id = nextId,
                role = shortRole(raw.className),
                text = safeText,
                contentDesc = safeDesc,
                bounds = "(${raw.boundsLeft},${raw.boundsTop},${raw.boundsRight},${raw.boundsBottom})",
                clickable = raw.clickable,
                editable = raw.editable && !raw.isPassword,
                boundsLeft = raw.boundsLeft,
                boundsTop = raw.boundsTop,
                boundsRight = raw.boundsRight,
                boundsBottom = raw.boundsBottom,
                centerX = raw.centerX,
                centerY = raw.centerY,
                viewIdName = raw.viewIdName,
                packageName = raw.packageName,
                isPassword = raw.isPassword,
            )

            val line = node.toPromptLine()
            if (totalChars + line.length + 1 > charBudget && compact.isNotEmpty()) {
                dropped++
                continue
            }

            compact.add(node)
            lines.add(line)
            totalChars += line.length + 1
            nextId++
        }

        val prompt = lines.joinToString("\n")
        return PrunedUiTree(
            nodes = compact,
            promptText = prompt,
            estimatedTokens = estimateTokens(prompt),
            droppedCount = dropped,
        )
    }
}
