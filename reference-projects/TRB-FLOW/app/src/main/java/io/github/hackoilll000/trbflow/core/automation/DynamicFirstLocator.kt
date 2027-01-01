package io.github.hackoilll000.trbflow.core.automation

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed class LocatorMatch {
    data class AccessibilityNodeMatch(
        val node: CompactUiNode,
    ) : LocatorMatch()

    data class OcrCoordinateMatch(
        val matchedText: String,
        val pixelX: Int,
        val pixelY: Int,
        val confidenceLabel: String = "ML Kit OCR",
    ) : LocatorMatch()

    data class HeuristicCoordinateFallback(
        val normX: Int,
        val normY: Int,
        val reason: String,
    ) : LocatorMatch()

    data object NotFound : LocatorMatch()
}

/**
 * Implements ARTEMIS's "Dynamic-First, Coordinate-Fallback" pattern:
 * 1. Match by pruned Accessibility node ID, viewId, text, or contentDescription first.
 * 2. If the app uses custom Canvas / Flutter / WebView without accessibility labels,
 *    fall back to free on-device ML Kit Text Recognition (OCR) + bounding-box coordinate tap.
 */
class DynamicFirstLocator {

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun findInAccessibilityTree(
        tree: PrunedUiTree,
        nodeId: Int? = null,
        targetQuery: String = "",
    ): LocatorMatch.AccessibilityNodeMatch? {
        if (nodeId != null && nodeId > 0) {
            tree.nodes.firstOrNull { it.id == nodeId }?.let {
                return LocatorMatch.AccessibilityNodeMatch(it)
            }
        }
        val clean = targetQuery.trim()
        if (clean.isEmpty()) return null

        val exact = tree.nodes.firstOrNull { n ->
            n.text.equals(clean, ignoreCase = true) ||
                n.contentDesc.equals(clean, ignoreCase = true)
        }
        if (exact != null) return LocatorMatch.AccessibilityNodeMatch(exact)

        val contains = tree.nodes.firstOrNull { n ->
            (n.clickable || n.editable) && (
                n.text.contains(clean, ignoreCase = true) ||
                    n.contentDesc.contains(clean, ignoreCase = true) ||
                    n.viewIdName.contains(clean, ignoreCase = true)
                )
        } ?: tree.nodes.firstOrNull { n ->
            n.text.contains(clean, ignoreCase = true) ||
                n.contentDesc.contains(clean, ignoreCase = true)
        }
        return contains?.let { LocatorMatch.AccessibilityNodeMatch(it) }
    }

    suspend fun locateTarget(
        tree: PrunedUiTree,
        targetQuery: String,
        nodeId: Int? = null,
        screenBitmap: Bitmap? = null,
        fallbackNormX: Int? = null,
        fallbackNormY: Int? = null,
    ): LocatorMatch {
        findInAccessibilityTree(tree, nodeId, targetQuery)?.let { return it }

        if (screenBitmap != null && targetQuery.isNotBlank()) {
            val ocrMatch = findViaOfflineOcr(screenBitmap, targetQuery)
            if (ocrMatch != null) return ocrMatch
        }

        if (fallbackNormX != null && fallbackNormY != null) {
            return LocatorMatch.HeuristicCoordinateFallback(
                normX = fallbackNormX.coerceIn(0, 1000),
                normY = fallbackNormY.coerceIn(0, 1000),
                reason = "Explicit coordinate fallback",
            )
        }

        return LocatorMatch.NotFound
    }

    suspend fun findViaOfflineOcr(bitmap: Bitmap, query: String): LocatorMatch.OcrCoordinateMatch? {
        val clean = query.trim()
        if (clean.isEmpty()) return null
        val visionText = recognizeBitmapText(bitmap) ?: return null

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val lineText = line.text.trim()
                if (lineText.equals(clean, ignoreCase = true) || lineText.contains(clean, ignoreCase = true)) {
                    val box = line.boundingBox ?: block.boundingBox
                    if (box != null && !box.isEmpty) {
                        return LocatorMatch.OcrCoordinateMatch(
                            matchedText = lineText,
                            pixelX = box.centerX(),
                            pixelY = box.centerY(),
                        )
                    }
                }
            }
        }
        return null
    }

    suspend fun extractAllOcrLines(bitmap: Bitmap): List<String> {
        val result = recognizeBitmapText(bitmap) ?: return emptyList()
        return result.textBlocks.flatMap { block ->
            block.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
        }.take(30)
    }

    private suspend fun recognizeBitmapText(bitmap: Bitmap): com.google.mlkit.vision.text.Text? =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            textRecognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }
}
