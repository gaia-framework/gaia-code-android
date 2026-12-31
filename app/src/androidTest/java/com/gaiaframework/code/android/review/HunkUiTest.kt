package com.gaiaframework.code.android.review

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.review.Changes
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

class HunkUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun splitWrappedRowsKeepGuttersAlignedAndFiltersPreserveActions() {
        val diff = """diff --git a/test.kt b/test.kt
@@ -98,4 +98,4 @@
-import library.one
-val a=1
-val oldValue = fetchCalendarForCurrentTimeZoneAndAdjustForDaylightSavingRules()
+import library.two
+val a = 1
+val value = 2
 return a"""
        val task = """{"id":"demo","title":"Review","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":1,"updatedAt":"now","targetId":"pc",
            "review":{"revision":"branch","diff":${JSONObject.quote(diff)},
            "files":[{"path":"test.kt","status":"M"}]}}"""
        val client =
            HttpWorkspace { path, _ ->
                CodeReply(
                    200,
                    when (path) {
                        "code/capabilities" -> """{"version":1,"enabled":true,"canReview":true,"actions":["comment"]}"""
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        else -> error(path)
                    },
                )
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(client, "local", "demo") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Changes(ui, model.review, checkNotNull(ui.selected)) }
        }

        fun click(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        compose.onAllNodesWithText("100\n", substring = true).assertCountEquals(1)
        click("Diff options")
        click("Side by side")
        click("Hide whitespace-only edits")
        click("Hide import lines")
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Hidden lines: 4").assertExists()
        val left = compose.onNodeWithText("-val oldValue", substring = true).fetchSemanticsNode()
        val right = compose.onNodeWithText("+val value", substring = true).fetchSemanticsNode()
        assertEquals(left.size.height, right.size.height)
        assertEquals(left.positionInRoot.y, right.positionInRoot.y)
        val gutters = compose.onAllNodesWithText("100\n", substring = true).fetchSemanticsNodes()
        assertEquals(2, gutters.size)
        gutters.forEach { assertEquals(left.size.height, it.size.height) }
        click("Show all lines")
        compose.onNodeWithText("+import library.two", substring = true).assertExists()
    }

    @Test fun filteringAndFoldingPreserveOtherFiles() {
        val diff =
            listOf("one.kt", "two.kt").joinToString("\n") { path ->
                "diff --git a/$path b/$path\n--- a/$path\n+++ b/$path\n@@ -1 +1 @@\n-old\n+new"
            }
        val task = """{"id":"demo","title":"Review","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":1,"updatedAt":"now","targetId":"pc",
            "review":{"revision":"branch","diff":${JSONObject.quote(diff)},
            "files":[{"path":"one.kt","status":"M"},{"path":"two.kt","status":"M"}]}}"""
        val client =
            HttpWorkspace { path, _ ->
                val result =
                    when (path) {
                        "code/capabilities" -> """{"version":1,"enabled":true,"canReview":true,"actions":[]}"""
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        else -> error(path)
                    }
                CodeReply(200, result)
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(client, "local", "demo") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Changes(ui, model.review, checkNotNull(ui.selected)) }
        }
        compose.onNodeWithText("Collapse all").performScrollTo().performClick()
        compose.onNodeWithText("Filter changed files").performTextInput("TWO")
        compose.onNodeWithText("Expand all").performScrollTo().performClick()
        compose.onNodeWithText("Clear filter").performScrollTo().performClick()
        compose.onNodeWithText("Filter changed files").assertIsNotFocused()
        compose.onNodeWithContentDescription("Expand file").assertExists()
        compose.onNodeWithContentDescription("Fold file").assertExists()
    }

    @Test fun stagesOnlySecondHunkAndReversesItInStagedComparison() {
        val caps = """{"version":1,"enabled":true,"canReview":true,"reviewScopes":true,"interactive":true,
        "actions":["stage","unstage","stageHunk","unstageHunk","commit"],
        "targets":[{"id":"pc","name":"Calendar","host":"Lab","branch":"main","interactive":true}]}"""
        val diff = """diff --git a/app.kt b/app.kt
--- a/app.kt
+++ b/app.kt
@@ -1 +1 @@
-red
+blue
@@ -20 +20 @@ fun update()
-clean
+updated"""

        fun review(
            base: String,
            revision: String,
            text: String,
        ): String = """{"base":"$base","revision":"$revision","diff":${JSONObject.quote(text)},"files":[{"path":"app.kt","status":"M"}]}"""
        val writes = mutableListOf<JSONObject>()

        fun task() =
            """{"id":"demo","title":"Check results","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":${4 + writes.size},"updatedAt":"now","targetId":"pc","review":${review("head","branch",diff)}}"""
        val client =
            HttpWorkspace { path, body ->
                val result =
                    when (path) {
                        "code/capabilities" -> caps
                        "code/sessions" -> """{"sessions":[${task()}]}"""
                        "code/sessions/demo" -> task()
                        "code/sessions/demo/diff?scope=unstaged" ->
                            review(
                                "index",
                                "work",
                                if (writes.size ==
                                    1
                                ) {
                                    diff.substringBefore("@@ -20")
                                } else {
                                    diff
                                },
                            )
                        "code/sessions/demo/diff?scope=staged" ->
                            review(
                                "head",
                                "index2",
                                if (writes.size ==
                                    1
                                ) {
                                    diff.replace("@@ -1 +1 @@\n-red\n+blue\n", "")
                                } else {
                                    ""
                                },
                            )
                        "code/sessions/demo/actions" -> {
                            writes += JSONObject(checkNotNull(body))
                            task()
                        }
                        else -> error(path)
                    }
                CodeReply(200, result)
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(client, "local", "demo") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Changes(ui, model.review, checkNotNull(ui.selected)) }
        }
        compose.runOnIdle { model.editor.panel(Panel.CHANGES) }
        compose.onAllNodesWithText("Stage hunk").assertCountEquals(0)
        compose.onNodeWithText("Unstaged").performClick()
        compose.onAllNodesWithText("Stage hunk").assertCountEquals(2)
        compose.onNodeWithText("Diff options").performScrollTo().performClick()
        compose.onNodeWithText("Hide import lines").performScrollTo().performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithContentDescription("Stage hunk 2 of 2 in app.kt").assertIsNotEnabled()
        compose.onNodeWithText("Show all lines").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Stage hunk 2 of 2 in app.kt").performScrollTo().performClick()
        compose.onAllNodesWithText("Stage hunk").assertCountEquals(1)
        compose.onNodeWithText("Staged").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Unstage hunk 1 of 1 in app.kt").performScrollTo().performClick()
        compose.onAllNodesWithText("Unstage hunk").assertCountEquals(0)
        assertEquals(listOf("stageHunk", "unstageHunk"), writes.map { it.getString("action") })
        assertEquals(listOf(4, 5), writes.map { it.getInt("version") })
        assertEquals(listOf("index:work:@@ -20 +20 @@", "head:index2:@@ -20 +20 @@"), writes.map { it.getString("hunk") })
        writes.forEach {
            assertEquals("branch", it.getString("revision"))
            assertEquals("app.kt", it.getString("path"))
        }
        assertNotEquals(writes[0].getString("requestId"), writes[1].getString("requestId"))
    }
}
