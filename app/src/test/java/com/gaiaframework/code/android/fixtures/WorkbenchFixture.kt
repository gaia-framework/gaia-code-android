package com.gaiaframework.code.android.fixtures

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before

@OptIn(ExperimentalCoroutinesApi::class)
abstract class WorkbenchFixture {
    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun stop() {
        Dispatchers.resetMain()
    }

    protected val task = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab",
"model":"sample","state":"review","version":4,"updatedAt":"now","targetId":"one","review":{"revision":"r","diff":"ok"}}"""
    protected val permissions = """{"version":1,"enabled":true,"interactive":true,"canReview":true,
"targets":[{"id":"one","name":"Lab","branch":"topic","host":"Lab","interactive":true,"shell":true}]}"""

    protected fun service(other: suspend (String, String?) -> CodeReply) =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions)
                "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                "code/sessions/demo" -> CodeReply(200, task)
                "code/sessions/demo/tree?limit=250" -> CodeReply(200, """{"files":["a b"]}""")
                "code/sessions/demo/file?path=a%20b" -> CodeReply(200, """{"path":"a b","content":"original","revision":"digest"}""")
                else -> other(path, body)
            }
        }
}
