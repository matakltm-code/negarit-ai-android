package io.github.hackoilll000.trbflow

import io.github.hackoilll000.trbflow.core.a2a.A2aJsonRpcRouter
import io.github.hackoilll000.trbflow.core.a2a.A2aTaskState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A2aJsonRpcRouterTest {

    @Test
    fun `agent card exposes required JARVIS skills and endpoint`() {
        val router = A2aJsonRpcRouter()
        val card = JSONObject(router.agentCardJson("127.0.0.1", 8765))
        assertEquals("JARVIS Phone OS", card.getString("name"))
        assertEquals("http://127.0.0.1:8765/a2a", card.getString("url"))
        val skills = card.getJSONArray("skills")
        val ids = (0 until skills.length()).map { skills.getJSONObject(it).getString("id") }
        assertTrue("android_ui_automation" in ids)
        assertTrue("app_testing" in ids)
        assertTrue("device_routine" in ids)
    }

    @Test
    fun `tasks send and tasks get transition task lifecycle over JSON-RPC 2_0`() {
        var dispatchedGoal = ""
        val router = A2aJsonRpcRouter(localToken = "local-token") { _, goal, _ ->
            dispatchedGoal = goal
        }

        val sendReq = """
            {"jsonrpc":"2.0","id":42,"method":"tasks/send","params":{"id":"t-100","mode":"pro","goal":"Open Settings"}}
        """.trimIndent()
        val sendResp = JSONObject(router.handleJsonRpc(sendReq, authHeader = "Bearer local-token", requireToken = true))
        assertEquals("2.0", sendResp.getString("jsonrpc"))
        assertEquals(42, sendResp.getInt("id"))
        assertEquals("Open Settings", dispatchedGoal)
        assertEquals("submitted", sendResp.getJSONObject("result").getJSONObject("status").getString("state"))

        router.updateTaskStatus("t-100", A2aTaskState.COMPLETED, stepCount = 3, summary = "Opened Settings")

        val getReq = """{"jsonrpc":"2.0","id":43,"method":"tasks/get","params":{"id":"t-100"}}"""
        val getResp = JSONObject(router.handleJsonRpc(getReq, authHeader = "Bearer local-token", requireToken = true))
        val res = getResp.getJSONObject("result")
        assertEquals("completed", res.getJSONObject("status").getString("state"))
        assertEquals(3, res.getInt("stepCount"))
        assertEquals("Opened Settings", res.getJSONObject("status").getString("message"))
    }

    @Test
    fun `rejects unauthorized requests when token enforcement is enabled`() {
        val router = A2aJsonRpcRouter(localToken = "local-token")
        val req = """{"jsonrpc":"2.0","id":1,"method":"tasks/send","params":{"goal":"Open Settings"}}"""
        val resp = JSONObject(router.handleJsonRpc(req, authHeader = "Bearer wrong", requireToken = true))
        assertTrue(resp.has("error"))
        assertEquals(-32001, resp.getJSONObject("error").getInt("code"))
    }
}
