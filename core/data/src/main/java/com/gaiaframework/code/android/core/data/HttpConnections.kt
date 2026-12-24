package com.gaiaframework.code.android.core.data

import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.Grant

object HttpConnections : WorkspaceConnections {
    override fun normalize(server: String): String = endpoint(server).toString()

    override fun open(
        server: String,
        grant: Grant?,
    ): WorkspaceRepository = HttpWorkspace(CodeHttp(endpoint(server), grant?.token))
}
