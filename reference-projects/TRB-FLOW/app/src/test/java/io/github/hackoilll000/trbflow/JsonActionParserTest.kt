package io.github.hackoilll000.trbflow

import io.github.hackoilll000.trbflow.core.automation.JarvisAction
import io.github.hackoilll000.trbflow.core.automation.JsonActionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JsonActionParserTest {

    @Test
    fun `parses markdown-fenced single action JSON cleanly`() {
        val raw = """
            ```json
            {"thought":"Tap Wi-Fi toggle","action":"tapById","nodeId":3}
            ```
        """.trimIndent()

        val res = JsonActionParser.parse(raw)
        assertTrue(res.isSuccess)
        val plan = res.getOrThrow()
        assertEquals("Tap Wi-Fi toggle", plan.thought)
        assertEquals(1, plan.actions.size)
        assertEquals(JarvisAction.TapById(3), plan.actions.first())
    }

    @Test
    fun `parses multi-step ADK action array supporting all ARTEMIS primitives`() {
        val raw = """
            {
              "thought": "Open Settings and search Wi-Fi",
              "actions": [
                {"action": "openApp", "packageName": "com.android.settings"},
                {"action": "wait", "ms": 700},
                {"action": "tapCoord", "x": 540, "y": 240, "label": "Search"},
                {"action": "typeText", "nodeId": 2, "text": "Wi-Fi"},
                {"action": "scroll", "direction": "down"},
                {"action": "swipe", "dir": "up"},
                {"action": "pressBack"},
                {"action": "pressHome"},
                {"action": "done", "summary": "Checked Wi-Fi"}
              ]
            }
        """.trimIndent()

        val plan = JsonActionParser.parse(raw).getOrThrow()
        assertEquals(9, plan.actions.size)
        assertEquals(JarvisAction.OpenApp("com.android.settings"), plan.actions[0])
        assertEquals(JarvisAction.Wait(700L), plan.actions[1])
        assertEquals(JarvisAction.TapCoord(540, 240, "Search"), plan.actions[2])
        assertEquals(JarvisAction.TypeText(2, "Wi-Fi"), plan.actions[3])
        assertEquals(JarvisAction.Scroll("down"), plan.actions[4])
        assertEquals(JarvisAction.Swipe("up"), plan.actions[5])
        assertEquals(JarvisAction.PressBack, plan.actions[6])
        assertEquals(JarvisAction.PressHome, plan.actions[7])
        assertEquals(JarvisAction.Done("Checked Wi-Fi"), plan.actions[8])
    }

    @Test
    fun `rejects empty or invalid action types`() {
        assertTrue(JsonActionParser.parse("not json at all").isFailure)
        assertTrue(JsonActionParser.parse("""{"action":"rm_rf"}""").isFailure)
        assertTrue(JsonActionParser.parse("""{"action":"typeText","nodeId":1,"text":""}""").isFailure)
    }
}
