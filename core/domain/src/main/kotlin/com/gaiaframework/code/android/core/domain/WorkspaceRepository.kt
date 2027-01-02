package com.gaiaframework.code.android.core.domain

import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.SpeechCatalog
import com.gaiaframework.code.android.core.model.DebugLaunch
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.core.model.Exchange
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.FilePage
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.core.model.GrantValidity
import com.gaiaframework.code.android.core.model.QuestionDraft
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.core.model.TerminalResult

data class SpeechAvailability(
    val catalog: SpeechCatalog,
    val historyEnabled: Boolean,
)

/** A single session-scoped repository. SDK actions share its authenticated transport. */
interface WorkspaceRepository {
    val sessions: CodeSessions
    val speech: CodeSpeech

    suspend fun speechAvailability(): SpeechAvailability

    suspend fun pair(code: String): Grant

    suspend fun renew(): GrantValidity

    suspend fun revoke()

    suspend fun tree(
        s: CodeSession,
        browser: FileBrowser,
    ): FilePage

    suspend fun source(
        s: CodeSession,
        path: String,
    ): Source

    suspend fun save(
        s: CodeSession,
        source: Source,
        text: String,
    ): CodeSession

    suspend fun stage(
        s: CodeSession,
        path: String,
        stage: Boolean,
        hunk: String? = null,
    ): CodeSession

    suspend fun preview(
        s: CodeSession,
        checkpoint: String,
    ): CodeReview

    suspend fun restore(
        s: CodeSession,
        checkpoint: String,
    ): CodeSession

    suspend fun snapshot(s: CodeSession): CodeSession

    suspend fun recover(s: CodeSession): CodeSession

    suspend fun discuss(
        s: CodeSession,
        question: String? = null,
    ): List<Exchange>

    suspend fun run(
        s: CodeSession,
        input: String,
    ): TerminalResult

    suspend fun shell(
        s: CodeSession,
        op: String,
        shell: Shell?,
        line: String? = null,
        debugOnly: Boolean = false,
    ): Shell

    suspend fun close(
        s: CodeSession,
        shell: Shell,
    )

    suspend fun debug(
        s: CodeSession,
        shell: Shell,
        request: DebugRequest,
    ): Shell
}

interface WorkspaceConnections {
    /** The callback runs before a request is sent. An interrupted request must never be replayed. */
    fun trusted(
        server: String,
        access: suspend (write: Boolean) -> Grant,
    ): WorkspaceRepository = error("Trusted sign-in unavailable")

    fun normalize(server: String): String

    fun open(
        server: String,
        grant: Grant? = null,
    ): WorkspaceRepository
}

interface GrantVault {
    val device: DeviceVault? get() = null
    val server: String
    val selected: String?
    val present: Boolean

    fun saveSelection(
        server: String,
        session: String?,
    )

    suspend fun remember(
        server: String,
        grant: Grant,
    )

    suspend fun restore(server: String): Grant

    suspend fun updateValidity(
        server: String,
        validity: GrantValidity,
    ) = Unit

    suspend fun rememberLaunch(
        task: String,
        launch: DebugLaunch,
    ) = Unit

    suspend fun savedLaunch(task: String): DebugLaunch? = null

    suspend fun saveDraft(
        target: DraftTarget,
        path: String,
        draft: EditorDraft?,
    ) = Unit

    suspend fun readDrafts(target: DraftTarget): List<EditorDraft> = emptyList()

    suspend fun saveAnswers(
        target: DraftTarget,
        draft: QuestionDraft?,
    ) = Unit

    suspend fun readAnswers(target: DraftTarget): QuestionDraft? = null

    suspend fun saveFollowUp(
        target: DraftTarget,
        text: String?,
    ) = Unit

    suspend fun readFollowUp(target: DraftTarget): String? = null

    fun forget()
}
