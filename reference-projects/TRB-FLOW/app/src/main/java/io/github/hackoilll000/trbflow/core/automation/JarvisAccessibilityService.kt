package io.github.hackoilll000.trbflow.core.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import io.github.hackoilll000.trbflow.core.logging.SanitizedLogger
import io.github.hackoilll000.trbflow.core.model.UiNodeInfo
import io.github.hackoilll000.trbflow.core.safety.SensitivePackageGuard
import io.github.hackoilll000.trbflow.platform.applications.InstalledAppsHelper
import io.github.hackoilll000.trbflow.platform.overlay.AgentCursorOverlay
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * JARVIS Accessibility Engine:
 * - Captures compact <800-token pruned UI trees via [UiTreePruner]
 * - Enforces [SensitivePackageGuard] hard-block before reading/tapping banking/UPI/vault/lockscreen apps
 * - Executes ARTEMIS primitives (`tapById`, `tapCoord`, `typeText`, `swipe`, `scroll`, `pressBack`, `pressHome`, `openApp`, `wait`)
 * - Intercepts Volume Down key events across all apps as an instant Emergency Kill Switch.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private var lastObservedPackage: String = ""
    private val nodeBoundsRegistry = ConcurrentHashMap<Int, Rect>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        currentInstance = this
        _isConnected.value = true
        SanitizedLogger.i("JarvisAx", "JARVIS Accessibility Engine connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) lastObservedPackage = pkg
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event != null &&
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            event.action == KeyEvent.ACTION_DOWN
        ) {
            val callback = emergencyKillCallback
            if (callback != null && _automationActive.value) {
                SanitizedLogger.w("JarvisAx", "Volume Down Emergency Kill Switch triggered!")
                callback.invoke()
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onInterrupt() {
        SanitizedLogger.w("JarvisAx", "JARVIS Accessibility Engine interrupted.")
    }

    override fun onDestroy() {
        currentInstance = null
        _isConnected.value = false
        nodeBoundsRegistry.clear()
        super.onDestroy()
    }

    fun activePackageName(): String =
        rootInActiveWindow?.packageName?.toString().orEmpty().ifBlank { lastObservedPackage }

    fun capturePrunedTree(maxTokensBudget: Int = 780): PrunedUiTree {
        val pkg = activePackageName()
        val block = SensitivePackageGuard.isBlocked(pkg)
        if (block.blocked) {
            nodeBoundsRegistry.clear()
            return PrunedUiTree(
                nodes = emptyList(),
                promptText = "[BLOCKED: ${block.reason}]",
                estimatedTokens = 12,
                droppedCount = 0,
            )
        }
        val root = rootInActiveWindow ?: return PrunedUiTree(emptyList(), "", 0, 0)
        val rawNodes = collectRawNodes(root)
        val pruned = UiTreePruner.prune(rawNodes, maxTokensBudget = maxTokensBudget)
        nodeBoundsRegistry.clear()
        pruned.nodes.forEach { node ->
            nodeBoundsRegistry[node.id] = Rect(
                node.boundsLeft,
                node.boundsTop,
                node.boundsRight,
                node.boundsBottom,
            )
        }
        return pruned
    }

    fun captureWindowNodes(): List<UiNodeInfo> {
        val pkg = activePackageName()
        if (SensitivePackageGuard.isBlocked(pkg).blocked) return emptyList()
        val dm = resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(1)
        val h = dm.heightPixels.coerceAtLeast(1)
        val pruned = capturePrunedTree()
        return pruned.nodes.map { n ->
            UiNodeInfo(
                id = n.id,
                label = n.text.ifBlank { n.contentDesc },
                className = n.role,
                isClickable = n.clickable,
                isEditable = n.editable,
                isPassword = n.isPassword,
                packageName = n.packageName.ifBlank { pkg },
                normCenterX = (((n.centerX.toFloat() / w) * 1000f).roundToInt()).coerceIn(0, 1000),
                normCenterY = (((n.centerY.toFloat() / h) * 1000f).roundToInt()).coerceIn(0, 1000),
                boundsLeft = n.boundsLeft,
                boundsTop = n.boundsTop,
                boundsRight = n.boundsRight,
                boundsBottom = n.boundsBottom,
                viewIdName = n.viewIdName,
                contentDesc = n.contentDesc,
            )
        }
    }

    // ---- Required ARTEMIS Primitives ----

    fun tapById(nodeId: Int): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val rect = nodeBoundsRegistry[nodeId] ?: return false
        return dispatchPointGesture(rect.centerX().toFloat(), rect.centerY().toFloat(), 75L)
    }

    fun tapCoord(xPx: Int, yPx: Int): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        return dispatchPointGesture(xPx.toFloat(), yPx.toFloat(), 75L)
    }

    fun typeText(nodeId: Int?, text: String): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        return performTypeText(text, nodeId)
    }

    fun swipe(direction: String): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        return when (direction.lowercase()) {
            "up" -> performSwipeNormalized(500, 780, 500, 240)
            "down" -> performSwipeNormalized(500, 240, 500, 780)
            "left" -> performSwipeNormalized(840, 500, 160, 500)
            "right" -> performSwipeNormalized(160, 500, 840, 500)
            else -> performSwipeNormalized(500, 780, 500, 240)
        }
    }

    fun scroll(direction: String): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val root = rootInActiveWindow
        val scrollable = root?.let { findScrollableNode(it) }
        if (scrollable != null) {
            val act = if (direction.lowercase() in setOf("up", "backward")) {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            if (scrollable.performAction(act)) return true
        }
        return swipe(direction)
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun openApp(packageOrName: String): Boolean {
        if (SensitivePackageGuard.isBlocked(packageOrName).blocked) return false
        val pm = packageManager
        val direct = pm.getLaunchIntentForPackage(packageOrName.trim())
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching { startActivity(direct); true }.getOrDefault(false)
        }
        return InstalledAppsHelper(this).launchBestMatch(packageOrName).isSuccess
    }

    suspend fun wait(ms: Long): Boolean {
        delay(ms.coerceIn(50L, 10_000L))
        return true
    }

    // ---- Normalized Helpers & App Workflows ----

    fun performTapNormalized(normX: Int, normY: Int): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val dm = resources.displayMetrics
        val px = ((normX.coerceIn(0, 1000) / 1000f) * dm.widthPixels)
        val py = ((normY.coerceIn(0, 1000) / 1000f) * dm.heightPixels)
        return dispatchPointGesture(px, py, 75L)
    }

    fun performLongPressNormalized(normX: Int, normY: Int): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val dm = resources.displayMetrics
        val px = ((normX.coerceIn(0, 1000) / 1000f) * dm.widthPixels)
        val py = ((normY.coerceIn(0, 1000) / 1000f) * dm.heightPixels)
        return dispatchPointGesture(px, py, 650L)
    }

    fun performSwipeNormalized(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 320L): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val dm = resources.displayMetrics
        val p1x = (x1.coerceIn(0, 1000) / 1000f) * dm.widthPixels
        val p1y = (y1.coerceIn(0, 1000) / 1000f) * dm.heightPixels
        val p2x = (x2.coerceIn(0, 1000) / 1000f) * dm.widthPixels
        val p2y = (y2.coerceIn(0, 1000) / 1000f) * dm.heightPixels
        val path = Path().apply {
            moveTo(p1x, p1y)
            lineTo(p2x, p2y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 1200L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun performTypeText(text: String, targetNodeId: Int? = null): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val root = rootInActiveWindow ?: return false
        val target = findEditableNode(root, targetNodeId) ?: return false
        if (target.isPassword) return false

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val existing = target.text?.toString().orEmpty()
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) target.hintText?.toString() else null
        val combined = if (existing.isBlank() || existing == hintText) text else "$existing\n$text"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("JARVIS Phone OS", text))
        return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    fun setExactTextInFocusedField(text: String): Boolean {
        if (SensitivePackageGuard.isBlocked(activePackageName()).blocked) return false
        val root = rootInActiveWindow ?: return false
        val target = findEditableNode(root, null) ?: return false
        if (target.isPassword) return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun performInAppFind(query: String, cursorOverlay: AgentCursorOverlay): String {
        val searchTokens = listOf("search", "find", "magnify")
        val nodes = captureWindowNodes()
        val searchBtn = nodes.firstOrNull { n ->
            searchTokens.any { tok ->
                n.label.contains(tok, true) || n.contentDesc.contains(tok, true) || n.viewIdName.contains(tok, true)
            }
        }
        if (searchBtn != null) {
            cursorOverlay.pulseClick(searchBtn.normCenterX, searchBtn.normCenterY, "Tapping Search")
            performTapNormalized(searchBtn.normCenterX, searchBtn.normCenterY)
            delay(650L)
        }
        val typed = setExactTextInFocusedField(query)
        if (typed) {
            cursorOverlay.showLiveHud("Typed \"$query\"", 500, 160)
            delay(450L)
            val updatedNodes = captureWindowNodes()
            val submitBtn = updatedNodes.firstOrNull { n ->
                n.isClickable && (n.label.contains("search", true) || n.contentDesc.contains("search", true) || n.normCenterY > 700)
            }
            if (submitBtn != null) {
                cursorOverlay.pulseClick(submitBtn.normCenterX, submitBtn.normCenterY, "Searching…")
                performTapNormalized(submitBtn.normCenterX, submitBtn.normCenterY)
            }
            return "Searched \"$query\" inside ${activePackageName()}"
        }
        return "Focused ${activePackageName()} (no editable search box visible)"
    }

    suspend fun automateZArchiverCreateAndType(
        fileName: String,
        code: String,
        explorerHint: String,
        cursorOverlay: AgentCursorOverlay,
        appsHelper: InstalledAppsHelper,
    ): String {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(fileName, code))
        }

        val launched = appsHelper.launchBestMatch(explorerHint)
        if (launched.isFailure) {
            return "Saved $fileName in Documents/JARVIS Phone OS/ ($explorerHint not installed; code copied to clipboard)."
        }
        cursorOverlay.showLiveHud("Opening ${launched.getOrNull()?.label ?: explorerHint}…", 500, 480)
        delay(1300L)

        var nodes = captureWindowNodes()
        val addBtn = nodes.firstOrNull { n ->
            n.isClickable && (
                n.viewIdName.contains("fab", true) ||
                    n.viewIdName.contains("add", true) ||
                    n.contentDesc.contains("create", true) ||
                    n.contentDesc.contains("new", true) ||
                    n.contentDesc.contains("add", true) ||
                    n.label == "+"
                )
        }
        if (addBtn != null) {
            cursorOverlay.pulseClick(addBtn.normCenterX, addBtn.normCenterY, "Tap + Create")
            performTapNormalized(addBtn.normCenterX, addBtn.normCenterY)
        } else {
            cursorOverlay.pulseClick(890, 880, "Tap + FAB")
            performTapNormalized(890, 880)
        }
        delay(750L)

        nodes = captureWindowNodes()
        val newFileItem = nodes.firstOrNull { n ->
            n.label.contains("new file", true) ||
                n.label.contains("create file", true) ||
                n.label.equals("file", true) ||
                n.contentDesc.contains("new file", true)
        }
        if (newFileItem != null) {
            cursorOverlay.pulseClick(newFileItem.normCenterX, newFileItem.normCenterY, "Tap New File")
            performTapNormalized(newFileItem.normCenterX, newFileItem.normCenterY)
            delay(700L)
        }

        if (setExactTextInFocusedField(fileName)) {
            cursorOverlay.showLiveHud("Naming $fileName", 500, 420)
            delay(350L)
            nodes = captureWindowNodes()
            val okBtn = nodes.firstOrNull { n ->
                n.isClickable && (n.label.equals("ok", true) || n.label.equals("create", true) || n.label.equals("save", true))
            }
            if (okBtn != null) {
                cursorOverlay.pulseClick(okBtn.normCenterX, okBtn.normCenterY, "Create $fileName")
                performTapNormalized(okBtn.normCenterX, okBtn.normCenterY)
                delay(900L)
            }
        }

        val lines = code.lines()
        val buffer = StringBuilder()
        var typedIntoEditor = false
        for ((i, line) in lines.withIndex()) {
            buffer.append(line)
            if (i < lines.lastIndex) buffer.append('\n')
            if (setExactTextInFocusedField(buffer.toString())) {
                typedIntoEditor = true
                cursorOverlay.showLiveHud("Typing line ${i + 1}/${lines.size}", 480, 360)
                delay(90L)
            } else {
                break
            }
        }

        return if (typedIntoEditor) {
            "Automated $explorerHint: created $fileName & typed ${lines.size} lines!"
        } else {
            "Saved $fileName locally, opened $explorerHint & copied code to clipboard."
        }
    }

    private fun collectRawNodes(root: AccessibilityNodeInfo): List<RawUiNode> {
        val list = mutableListOf<RawUiNode>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || list.size >= 160) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            list.add(
                RawUiNode(
                    className = node.className?.toString().orEmpty(),
                    text = node.text?.toString().orEmpty(),
                    contentDesc = node.contentDescription?.toString().orEmpty(),
                    viewIdName = node.viewIdResourceName.orEmpty(),
                    packageName = node.packageName?.toString().orEmpty(),
                    boundsLeft = rect.left,
                    boundsTop = rect.top,
                    boundsRight = rect.right,
                    boundsBottom = rect.bottom,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    visibleToUser = node.isVisibleToUser,
                    isPassword = node.isPassword,
                )
            )
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }
        walk(root, 0)
        return list
    }

    private fun dispatchPointGesture(px: Float, py: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(px, py) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun findEditableNode(root: AccessibilityNodeInfo, targetId: Int?): AccessibilityNodeInfo? {
        val all = mutableListOf<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isEditable && !n.isPassword) all.add(n)
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        if (all.isEmpty()) return null
        if (targetId != null && targetId in 1..all.size) return all[targetId - 1]
        return all.firstOrNull { it.isFocused } ?: all.first()
    }

    private fun findScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (root.isScrollable) return root
        for (i in 0 until root.childCount) {
            findScrollableNode(root.getChild(i))?.let { return it }
        }
        return null
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _automationActive = MutableStateFlow(false)
        val automationActive: StateFlow<Boolean> = _automationActive.asStateFlow()

        @Volatile
        var currentInstance: JarvisAccessibilityService? = null
            private set

        @Volatile
        var emergencyKillCallback: (() -> Unit)? = null

        fun setAutomationActive(active: Boolean) {
            _automationActive.value = active
        }
    }
}
