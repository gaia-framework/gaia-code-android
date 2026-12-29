package com.gaiaframework.code.android.editor

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.DebugSnapshot
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugActionsTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val operations = mutableListOf<String>()
    private val start = DebugRequest(DebugAction.START, DebugRuntime.PYTHON, "src/main.py", listOf(3))

    @Test fun ambiguousTapReadsOnceAndCannotBeRepeatedOnAStaleImage() =
        runTest {
            val running = """
                "id":"one","revision":"r","output":"","debugOnly":true,"dap":true,
                "adapters":[{"id":"browser","label":"Web","extensions":[".html"],"features":["browser"]}],
                "debug":{"runtime":"browser","path":"index.html","state":"running","screenshot":"frame"}
            """
            val browser =
                service { _, body ->
                    val request = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    val action = (request["action"] ?: request.getValue("op")).jsonPrimitive.content
                    operations += action
                    when (action) {
                        "open" -> CodeReply(200, """{$running,"sequence":1}""")
                        "click" -> CodeReply(503, "")
                        "read" -> CodeReply(200, """{$running,"sequence":2}""")
                        "capture" -> CodeReply(200, """{$running,"sequence":3}""")
                        else -> error("Unexpected action")
                    }
                }
            model.pairing.signIn(browser, "local", "demo")
            model.editor.panel(Panel.LIVE)
            model.editor.terminal("open")
            val tap = DebugRequest(DebugAction.CLICK, x = 9, y = 19)
            model.editor.debugger.send(requireNotNull(ui.shell), tap)
            assertTrue(ui.browserNeedsCapture)
            model.navigation.dismiss()
            model.editor.panel(Panel.TERMINAL)
            val stale = requireNotNull(ui.shell)
            model.editor.debugger.send(stale, tap)
            model.editor.panel(Panel.LIVE)
            model.editor.debugger.refreshBrowser(stale)
            assertNull(ui.refreshableBrowser)
            assertEquals(listOf("open", "click", "read"), operations)
            model.editor.debugger.send(stale, DebugRequest(DebugAction.CAPTURE))
            assertFalse(ui.browserNeedsCapture)
            assertEquals(listOf("open", "click", "read", "capture"), operations)
        }

    @Test fun automaticFramesUseOneCurrentLeaseAndStopAfterAnError() =
        runTest {
            val release = CompletableDeferred<Unit>()
            val running = """
                "id":"one","revision":"r","output":"","debugOnly":true,"dap":true,
                "adapters":[{"id":"browser","label":"Web","extensions":[".html"],"features":["browser"]}],
                "debug":{"runtime":"browser","path":"index.html","state":"running","screenshot":"frame"}
            """
            val browser =
                service { path, body ->
                    check(path.endsWith("/shell"))
                    val request = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    when (request.getValue("op").jsonPrimitive.content) {
                        "open" -> {
                            check(request.getValue("debugOnly").jsonPrimitive.content == "true")
                            CodeReply(200, """{$running,"sequence":1}""")
                        }
                        "debug" -> {
                            check(request.getValue("action").jsonPrimitive.content == "capture")
                            operations += request.getValue("sequence").jsonPrimitive.content
                            release.await()
                            if (operations.size == 1) CodeReply(200, """{$running,"sequence":2}""") else CodeReply(503, "")
                        }
                        "read" -> CodeReply(200, """{$running,"sequence":3}""")
                        else -> error("Unexpected command")
                    }
                }
            model.pairing.signIn(browser, "local", "demo")
            model.editor.panel(Panel.LIVE)
            model.editor.terminal("open")
            val lease = requireNotNull(ui.refreshableBrowser)
            model.editor.debugger.refreshBrowser(lease)
            assertTrue(ui.busy)
            assertNull(ui.refreshableBrowser)
            model.editor.debugger.refreshBrowser(lease)
            release.complete(Unit)
            model.editor.debugger.refreshBrowser(lease)
            val current = requireNotNull(ui.refreshableBrowser)
            model.editor.panel(Panel.TERMINAL)
            model.editor.debugger.refreshBrowser(current)
            assertEquals(listOf("1"), operations)
            model.editor.panel(Panel.LIVE)
            model.editor.debugger.refreshBrowser(current)
            assertTrue(ui.error != null)
            assertNull(ui.refreshableBrowser)
            model.editor.debugger.refreshBrowser(requireNotNull(ui.shell))
            assertEquals(listOf("1", "2"), operations)
        }

    private suspend fun connect(
        dap: Boolean = true,
        expire: Boolean = false,
        rejected: Boolean = false,
    ) {
        val client =
            service { path, body ->
                check(path.endsWith("/shell"))
                val request = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                val op = request.getValue("op").jsonPrimitive.content
                operations += op
                when (op) {
                    "open" -> CodeReply(200, """{"id":"one","sequence":1,"output":"paused","revision":"r","dap":$dap}""")
                    "debug" -> {
                        check(request.getValue("sequence").jsonPrimitive.content == "1" && "line" !in request)
                        CodeReply(503, "")
                    }
                    "read" -> {
                        if (rejected) {
                            CodeReply(200, """{"id":"one","sequence":2,"output":"","revision":"r","dap":true}""")
                        } else if (expire) {
                            CodeReply(409, "")
                        } else {
                            CodeReply(
                                200,
                                """{"id":"one","sequence":2,"output":"unrelated","revision":"r","dap":true,
                        "debug":{"runtime":"python","state":"paused","path":"src/main.py","line":3,"breakpoints":[3],
                        "frames":[{"name":"main","path":"src/main.py","line":3}],"variables":[{"name":"x","value":"2"}]}}""",
                            )
                        }
                    }
                    else -> error("Unrequested shell operation")
                }
            }
        model.pairing.signIn(client, "local", "demo")
        model.editor.panel(Panel.TERMINAL)
        model.editor.terminal("open")
    }

    @Test fun debugOnlyLocalGrantNeverEnablesTerminalCommands() =
        runTest {
            val caps = permissions.replace(""""shell":true""", """"local":true,"shell":true""")
            val client =
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        "code/sessions/demo/shell" -> {
                            operations +=
                                Json
                                    .parseToJsonElement(requireNotNull(body))
                                    .jsonObject
                                    .getValue("op")
                                    .jsonPrimitive.content
                            CodeReply(200, """{"id":"one","sequence":1,"output":"","revision":"r","dap":true,"debugOnly":true}""")
                        }
                        else -> error("Unexpected operation")
                    }
                }
            model.pairing.signIn(client, "local", "demo")
            model.editor.panel(Panel.TERMINAL)
            assertTrue(ui.debugOnly && !ui.canDebug)
            model.editor.input("pwd")
            model.editor.terminal("run")
            model.editor.terminal("open")
            assertTrue(ui.canDebug)
            model.editor.terminal("line")
            model.editor.terminal("interrupt")
            assertEquals(listOf("open"), operations)
        }

    @Test fun approvalIsBoundToOneTurnAndNeverReusedByDefault() =
        runTest {
            val caps = permissions.replace(""""shell":true""", """"agentDebug":true,"shell":true""")
            val client =
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        "code/sessions/demo/turns" -> {
                            operations += requireNotNull(body)
                            CodeReply(200, task)
                        }
                        else -> error("Unexpected operation")
                    }
                }
            model.pairing.signIn(client, "local", "demo")
            assertTrue(ui.canApproveDebug && !ui.allowDebug)
            model.tasks.draft("Inspect")
            model.tasks.approveDebug(true)
            model.tasks.task()
            assertFalse(ui.allowDebug)
            model.tasks.draft("Next")
            model.tasks.task()
            assertTrue(operations.first().contains(""""allowDebug":true"""))
            assertFalse(operations.last().contains("allowDebug"))
        }

    @Test fun lostResponseReadsActualStateAndDoesNotRepeatStart() =
        runTest {
            connect()
            val lease = requireNotNull(ui.shell)
            assertTrue(ui.canDebug)
            assertNull(lease.debug)
            model.editor.debugger.send(lease, start)
            val result = requireNotNull(ui.shell)
            assertEquals(2L, result.sequence)
            assertEquals(3, result.debug?.line)
            assertEquals(
                "x",
                result.debug
                    ?.variables
                    ?.single()
                    ?.name,
            )
            model.editor.debugger.send(lease, start)
            model.editor.debugger.send(result, start)
            model.editor.terminal("interrupt")
            assertEquals(listOf("open", "debug", "read"), operations)
            assertNull(ui.error)
        }

    @Test fun incompletePauseCannotTriggerAnotherStep() =
        runTest {
            connect()
            val lease = requireNotNull(ui.shell)
            val pending = lease.copy(debug = DebugSnapshot("paused", "python", "src/main.py"))
            assertFalse(ui.copy(shell = pending).canDebug)
            val ready = pending.copy(debug = requireNotNull(pending.debug).copy(threadId = 1, line = 3))
            assertTrue(ui.copy(shell = ready).canDebug)
        }

    @Test fun advancedSequenceAloneDoesNotHideARejectedLaunch() =
        runTest {
            connect(rejected = true)
            model.editor.debugger.send(requireNotNull(ui.shell), start)
            assertEquals(listOf("open", "debug", "read"), operations)
            assertEquals(2L, ui.shell?.sequence)
            assertNull(ui.shell?.debug)
            assertTrue(ui.error != null)
        }

    @Test fun unsupportedLeaseNeverSendsDebuggerTraffic() =
        runTest {
            connect(dap = false)
            assertFalse(ui.canDebug)
            model.editor.debugger.send(requireNotNull(ui.shell), start)
            assertEquals(listOf("open"), operations)
        }

    @Test fun missingLeaseAfterFailedRequestRequiresManualReconnect() =
        runTest {
            connect(expire = true)
            model.editor.debugger.send(requireNotNull(ui.shell), start)
            assertNull(ui.shell)
            assertTrue(ui.reconnect)
            assertEquals(listOf("open", "debug", "read"), operations)
        }
}
