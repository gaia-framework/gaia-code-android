package com.gaiaframework.code.android.media

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.canSteer
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.invalidFor
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import com.gaiaframework.code.media.CodeAttachment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AttachmentTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val actions get() = model.tasks.media
    private val capabilities get() =
        permissions.dropLast(1) +
            ""","canCreate":true,"turnModels":true,"model":"sample","models":["sample","text"],"steering":true,
                "mediaInputs":{"sample":["image","audio","video"]}}"""
    private var snapshot = task
    private var uploadStatus = 200
    private var submitStatus = 202
    private var uploads = 0
    private var holdUpload: CompletableDeferred<Unit>? = null
    private val posts = mutableListOf<String>()

    private val api =
        HttpWorkspace { route, body ->
            when {
                route == "code/attachments" -> {
                    uploads++
                    holdUpload?.let {
                        it.complete(Unit)
                        awaitCancellation()
                    }
                    val file = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    val id = file.getValue("id").jsonPrimitive.content
                    CodeReply(uploadStatus, """{"offset":3,"attachment":{"id":"$id","name":"one.png","mimeType":"image/png","size":3}}""")
                }
                body != null -> {
                    posts += body
                    CodeReply(submitStatus, snapshot)
                }
                route == "code/capabilities" -> CodeReply(200, capabilities)
                route == "code/sessions" -> CodeReply(200, """{"sessions":[$snapshot]}""")
                route == "code/sessions/demo" -> CodeReply(200, snapshot)
                else -> error(route)
            }
        }

    private fun draft() =
        AttachmentDraft(CodeAttachment(UUID.randomUUID().toString(), "one.png", "image/png", 3)) {
            byteArrayOf(1, 2, 3).inputStream()
        }

    private suspend fun idle() {
        withTimeout(5000) { model.state.first { !it.busy } }
    }

    private suspend fun attach(): AttachmentDraft {
        val image = draft()
        actions.add(actions.target) { listOf(image) }
        idle()
        return image
    }

    private fun assertSent(file: CodeAttachment) {
        val request = Json.parseToJsonElement(posts.last()).jsonObject
        assertEquals(
            file.id,
            request
                .getValue("attachmentIds")
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        assertFalse("data" in request)
    }

    @Test fun newTaskOwnsItsSelectionAndOldPickerCannotAttachToAReplacement() =
        runBlocking {
            model.pairing.signIn(api, "local", null)
            model.tasks.compose()
            val old = actions.target
            actions.beginPicker(old)
            model.tasks.draft(null)
            model.tasks.compose()
            assertFalse(actions.finishPicker(actions.target))
            actions.add(old) { error("Stale picker") }
            val selected = attach()
            assertEquals(selected, requireNotNull(ui.newTask).attachments.single())
            model.tasks.draft(requireNotNull(ui.newTask).copy(prompt = "Review"))
            model.tasks.start()
            idle()
            assertSent(selected.file)
            assertTrue(ui.attachments.isEmpty())
        }

    @Test fun rejectedModelsFailedUploadsAndLostAcknowledgementsPreserveOneDraft() =
        runBlocking {
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Inspect")
            val image = attach()
            model.tasks.chooseModel("text")
            model.tasks.task()
            idle()
            assertEquals(0, uploads)
            assertTrue(ui.error.orEmpty().contains("Switch models"))

            model.tasks.chooseModel("sample")
            uploadStatus = 413
            model.tasks.task()
            idle()
            assertTrue(posts.isEmpty())
            assertEquals(image, ui.attachments.single())
            assertEquals("Inspect", ui.taskDraft)
            assertTrue(ui.error.orEmpty().contains("smaller"))

            uploadStatus = 200
            submitStatus = 503
            model.tasks.task()
            idle()
            assertEquals(image, ui.attachments.single())
            assertSent(image.file)

            submitStatus = 202
            model.tasks.task()
            idle()
            assertEquals(2, uploads)
            assertEquals(2, posts.size)
            assertEquals(posts.first(), posts.last())
            assertTrue(ui.attachments.isEmpty())
            assertTrue(ui.taskDraft.isEmpty())
        }

    @Test fun cancellingAnUploadRestoresTheDraftWithoutSubmitting() =
        runBlocking {
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Check image")
            val image = attach()
            val started = CompletableDeferred<Unit>()
            holdUpload = started
            model.tasks.task()
            withTimeout(5000) { started.await() }
            assertTrue(ui.busy && ui.upload != null)
            actions.cancelUpload()
            idle()
            assertTrue(posts.isEmpty() && ui.upload == null)
            assertEquals(image, ui.attachments.single())
            assertEquals("Check image", ui.taskDraft)

            holdUpload = null
            model.tasks.task()
            idle()
            assertSent(image.file)
        }

    @Test fun aRunningTaskQueuesMediaInsteadOfSteering() =
        runBlocking {
            snapshot = task.replace("\"review\",\"version\":4", "\"running\",\"attempt\":\"a\",\"version\":5")
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Next")
            val image = attach()
            assertFalse(ui.canSteer)
            model.tasks.queue("a")
            idle()
            assertSent(image.file)
            assertTrue(ui.attachments.isEmpty())
        }

    @Test fun scopeIsConversationSpecificAndQuotaRejectionIsAtomic() =
        runBlocking {
            model.pairing.signIn(api, "local", "demo")
            val image = attach()
            actions.add(actions.target) { List(20) { draft() } }
            idle()
            assertEquals(image, ui.attachments.single())
            assertNotNull(ui.error)
            val big = image.file.copy(mimeType = "video/mp4", size = CodeAttachment.MAX_BYTES)
            val files = listOf(image, AttachmentDraft(big, image.open))
            assertNotNull(files.invalidFor(setOf("video", "image")))

            model.navigation.selectId(null)
            idle()
            assertTrue(ui.attachments.isEmpty())
            model.navigation.selectId("demo")
            idle()
            assertEquals(image, ui.attachments.single())
            actions.remove(actions.target, image.file.id)
            assertTrue(ui.attachments.isEmpty())
        }
}
