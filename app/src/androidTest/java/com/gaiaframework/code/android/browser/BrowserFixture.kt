package com.gaiaframework.code.android.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import com.gaiaframework.code.CodeReply
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

internal class BrowserFixture(
    private val available: Boolean = true,
    private val hasReview: Boolean = true,
    private val chromeGroup: Boolean = false,
    private val chromeViewport: Pair<Int, Int> = 360 to 500,
) {
    val ops = CopyOnWriteArrayList<String>()
    val clicks = CopyOnWriteArrayList<Pair<Int, Int>>()
    val inputFailure = AtomicInteger()
    private val targets =
        JSONArray(
            """[
        {"id":"workspace","kind":"workspace","label":"Workspace"},
        {"id":"private","kind":"private","label":"Private browser","origins":["https://preview.example"]},
        {"id":"chrome","kind":"chrome","label":"Connected Chrome"},
        {"id":"computer","kind":"computer","label":"Desktop"}
        ]""",
        )
    private val task =
        """
        "id":"demo","title":"Check onboarding","repository":"Example App","branch":"main","host":"Managed Docker",
        "model":"Mini","state":"review","version":4,"updatedAt":"now","targetId":"repo"
        """.trimIndent()

    private var open = false
    private var version = 1
    private var owner = "human"
    private var target = targets.getJSONObject(0)
    private var address = "index.html"
    private var secondTab = false
    private var clicked = false
    private val normal by lazy { frame("Start exploring") }
    private val selected by lazy { frame("You’re all set") }

    fun request(
        route: String,
        body: String?,
    ): CodeReply {
        val json =
            when (route) {
                "code/capabilities" ->
                    """
                {"version":1,"enabled":true,"canReview":true,"interactive":true,"browserSessions":$available,
                "targets":[{"id":"repo","name":"Example App","branch":"main","host":"Managed Docker","interactive":true}]}
            """
                "code/sessions" -> """{"sessions":[{$task}]}"""
                "code/sessions/demo" -> {
                    val review = if (hasReview) ""","review":{"revision":"r","diff":""}""" else ""
                    """{$task$review,"history":[{"prompt":"Check onboarding","summary":"The page is ready."}]}"""
                }
                "code/sessions/demo/browser" -> return action(JSONObject(requireNotNull(body)))
                else -> error("Unexpected route $route")
            }
        return CodeReply(200, json)
    }

    @Synchronized
    fun changeAddress(next: String) {
        address = next
    }

    @Synchronized
    private fun action(body: JSONObject): CodeReply {
        check(available)
        val op = body.getString("op")
        ops.add(op)
        if (op !in listOf("read", "open", "list")) {
            val error = inputFailure.getAndSet(0)
            if (error != 0) {
                if (error == 409) {
                    owner = "agent"
                    version++
                }
                if (error == 410) open = false
                return CodeReply(error, "{}")
            }
        }

        when (op) {
            "list" -> {
                val catalog = JSONObject().put("targets", targets)
                if (open) catalog.put("session", session())
                return CodeReply(200, catalog.toString())
            }
            "open" -> {
                target =
                    (0 until targets.length())
                        .map { targets.getJSONObject(it) }
                        .single { it.getString("id") == body.getString("targetId") }
                address = body.optString("address", "Connected view")
                open = true
                owner = "human"
                clicked = false
                secondTab = false
            }
            "release", "takeover" -> {
                owner = if (op == "release") "agent" else "human"
                version++
            }
            "click" -> {
                clicks.add(body.getInt("x") to body.getInt("y"))
                clicked = true
            }
            "navigate" -> address = body.getString("address")
            "newTab" -> secondTab = true
            "selectTab" -> secondTab = body.getString("tabId") == "new"
            "closeTab" -> secondTab = false
            "close" -> {
                open = false
                return CodeReply(200, """{"closed":true}""")
            }
        }
        return CodeReply(200, session().toString())
    }

    private fun session(): JSONObject {
        val tabs = JSONArray().put(JSONObject("""{"id":"tab","active":${!secondTab},"title":"Welcome"}"""))
        val chrome = target.getString("kind") == "chrome"
        if (secondTab || chrome && chromeGroup) {
            tabs.put(JSONObject("""{"id":"new","active":$secondTab,"title":"Guide"}"""))
        }
        val commands =
            listOf(
                "takeover",
                "release",
                "close",
                "click",
                "scroll",
                "text",
                "key",
                "newTab",
                "selectTab",
                "closeTab",
                "navigate",
                "back",
                "forward",
                "reload",
                "resize",
            )
        return JSONObject()
            .put("id", "demo-browser")
            .put("version", version)
            .put("label", target.getString("label"))
            .put("targetId", target.getString("id"))
            .put("kind", target.getString("kind"))
            .put("address", address)
            .put("controller", owner)
            .put("agentAllowed", target.getString("kind") != "computer")
            .put("width", if (chrome) chromeViewport.first else 360)
            .put("height", if (chrome) chromeViewport.second else 500)
            .put("jpeg", if (clicked) selected else normal)
            .put("tabs", tabs)
            .put("actions", JSONArray(if (chrome) listOf("selectTab", "click", "takeover", "release", "close") else commands))
            .put("events", JSONArray("""[{"id":"a","at":"2026-12-27T20:00:00Z","actor":"human","title":"Opened Welcome"}]"""))
    }

    private fun frame(button: String): String {
        val bitmap = Bitmap.createBitmap(360, 500, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(240, 246, 254))
            paint.color = Color.rgb(22, 69, 93)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 25f
            drawText("Welcome to Atlas", 180f, 165f, paint)
            paint.textSize = 15f
            drawText("Your travel guide is ready.", 180f, 195f, paint)
            drawRoundRect(56f, 226f, 304f, 274f, 12f, 12f, paint)
            paint.color = Color.WHITE
            drawText(button, 180f, 256f, paint)
        }
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 93, it)
            bitmap.recycle()
            Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
        }
    }
}
