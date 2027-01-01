package io.github.hackoilll000.trbflow

import io.github.hackoilll000.trbflow.core.automation.RawUiNode
import io.github.hackoilll000.trbflow.core.automation.UiTreePruner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreePrunerTest {

    @Test
    fun `prune drops invisible, zero-area, and unlabeled layout nodes while indexing interactive nodes`() {
        val raw = listOf(
            RawUiNode(
                className = "android.widget.FrameLayout",
                boundsLeft = 0,
                boundsTop = 0,
                boundsRight = 1080,
                boundsBottom = 2400,
                visibleToUser = true,
            ),
            RawUiNode(
                className = "android.widget.TextView",
                text = "Hidden label",
                boundsLeft = 10,
                boundsTop = 10,
                boundsRight = 200,
                boundsBottom = 60,
                visibleToUser = false,
            ),
            RawUiNode(
                className = "android.widget.Button",
                text = "Zero size",
                boundsLeft = 50,
                boundsTop = 50,
                boundsRight = 50,
                boundsBottom = 50,
                clickable = true,
                visibleToUser = true,
            ),
            RawUiNode(
                className = "android.widget.Button",
                text = "Connect Wi-Fi",
                contentDesc = "Connect Wi-Fi",
                boundsLeft = 40,
                boundsTop = 300,
                boundsRight = 500,
                boundsBottom = 420,
                clickable = true,
                visibleToUser = true,
            ),
            RawUiNode(
                className = "android.widget.EditText",
                text = "MySecret123",
                boundsLeft = 40,
                boundsTop = 500,
                boundsRight = 900,
                boundsBottom = 620,
                editable = true,
                isPassword = true,
                visibleToUser = true,
            ),
        )

        val pruned = UiTreePruner.prune(raw)
        assertEquals(2, pruned.nodes.size)
        assertEquals(3, pruned.droppedCount)

        val first = pruned.nodes[0]
        assertEquals(1, first.id)
        assertEquals("Btn", first.role)
        assertEquals("Connect Wi-Fi", first.text)
        assertTrue(first.clickable)

        val second = pruned.nodes[1]
        assertEquals(2, second.id)
        assertEquals("••••", second.text)
        assertFalse("Password field must not expose editable flag", second.editable)
        assertFalse(pruned.promptText.contains("MySecret123"))
    }

    @Test
    fun `prune caps output strictly below 800 tokens on massive screen trees`() {
        val massive = (1..120).map { i ->
            RawUiNode(
                className = "android.widget.Button",
                text = "Action Item Number $i With Descriptive Label",
                boundsLeft = 10,
                boundsTop = i * 20,
                boundsRight = 900,
                boundsBottom = i * 20 + 18,
                clickable = true,
                visibleToUser = true,
            )
        }

        val pruned = UiTreePruner.prune(massive, maxNodes = 45, maxTokensBudget = 780)
        assertTrue("Expected estimated tokens < 800, got ${pruned.estimatedTokens}", pruned.estimatedTokens < 800)
        assertTrue(pruned.nodes.isNotEmpty())
        assertTrue(pruned.droppedCount > 0)
    }
}
