package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.Grant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object HttpConnections : WorkspaceConnections {
    override fun normalize(server: String): String = endpoint(server).toString()

    override fun open(
        server: String,
        grant: Grant?,
    ): WorkspaceRepository = wrap(HttpWorkspace(CodeHttp(endpoint(server), grant?.token)))

    override fun trusted(
        server: String,
        access: suspend (Boolean) -> Grant,
    ): WorkspaceRepository {
        val root = endpoint(server)
        val transport =
            CodeTransport { path, body ->
                val grant = access(body != null)
                CodeHttp(root, grant.token).exchange(path, body)
            }
        return wrap(HttpWorkspace(transport))
    }

    private fun wrap(workspace: HttpWorkspace): WorkspaceRepository =
        object : WorkspaceRepository by workspace {
            override val sessions = SessionReads(workspace.sessions)

            override suspend fun speechAvailability() = withContext(Dispatchers.Default) { workspace.speechAvailability() }
        }
}

/** OkHttp reads bytes asynchronously. The SDK then decodes JSON and assembles pages in the caller's context. */
internal class SessionReads(
    private val client: CodeSessions,
) : CodeSessions by client {
    override suspend fun sessions() = withContext(Dispatchers.Default) { client.sessions() }

    override suspend fun sessions(origin: String) = withContext(Dispatchers.Default) { client.sessions(origin) }

    override suspend fun projects() = withContext(Dispatchers.Default) { client.projects() }

    override suspend fun detail(id: String) = withContext(Dispatchers.Default) { client.detail(id) }
}
