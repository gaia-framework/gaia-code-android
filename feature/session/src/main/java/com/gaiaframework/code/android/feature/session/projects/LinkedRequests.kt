package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Settle each worktree separately. A lost response must keep the original command for an explicit retry. */
internal class LinkedRequests(
    private val api: CodeSessions,
    private val access: CodeCapabilities,
) {
    suspend fun load(rows: List<CodeSession>) =
        coroutineScope {
            rows
                .map { row ->
                    async {
                        val result =
                            safely {
                                val task = api.detail(row.id)
                                if (task.id != row.id || task.targetId != row.targetId) return@safely LinkedTask(result = LinkResult.DENIED)
                                if (task.version < row.version) return@safely LinkedTask(result = LinkResult.OUTDATED)
                                LinkedTask(task, api.checkout(task, access))
                            }
                        row.id to result
                    }
                }.awaitAll()
                .toMap()
        }

    suspend fun submitChecks(
        commands: Map<String, CodeCommand.Review>,
        details: Map<String, LinkedTask>,
    ): Map<String, LinkedTask> = dispatch(commands, details)

    suspend fun submit(
        commands: Map<String, CodeCommand>,
        pair: LinkedTasks,
    ): Map<String, LinkedTask> {
        require(commands.keys.all { it in pair.ids })
        return dispatch(commands, pair.details)
    }

    private suspend fun dispatch(
        commands: Map<String, CodeCommand>,
        details: Map<String, LinkedTask>,
    ): Map<String, LinkedTask> =
        coroutineScope {
            require(commands.size in 1..2)
            require(commands.size == 1 || commands.values.all { it is CodeCommand.Review })
            commands
                .map { (id, command) ->
                    async {
                        val previous = details.getValue(id)
                        val task = requireNotNull(previous.session)
                        when (command) {
                            is CodeCommand.Turn -> require(command.session == task)
                            is CodeCommand.Review ->
                                require(
                                    command.decision.session == task && command.decision.action == CodeAction.RERUN,
                                )
                            else -> error("Only checks and a reviewed turn are supported")
                        }
                        id to
                            safely(previous, command) {
                                val fresh = api.checkout(task, access)
                                if (fresh != Checkout.CURRENT && !(command is CodeCommand.Review && fresh.allows(CodeAction.RERUN))) {
                                    return@safely previous.copy(checkout = fresh)
                                }
                                val next = api.submit(command)
                                if (next.id != id || next.targetId != task.targetId) return@safely LinkedTask(result = LinkResult.DENIED)
                                if (next.version < task.version) return@safely LinkedTask(result = LinkResult.OUTDATED)
                                val local = access.targets.any { it.id == task.targetId && it.local }
                                LinkedTask(next, if (local) Checkout.UNVERIFIED else Checkout.CURRENT, LinkResult.ACCEPTED)
                            }
                    }
                }.awaitAll()
                .toMap()
        }

    private suspend fun safely(
        previous: LinkedTask = LinkedTask(),
        command: CodeCommand? = null,
        execute: suspend () -> LinkedTask,
    ): LinkedTask =
        try {
            execute()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val code = (error as? CodeFailure)?.status
            when {
                code == 401 -> throw error
                code == 403 || code == 404 || error is IllegalArgumentException -> LinkedTask(result = LinkResult.DENIED)
                code == 409 -> LinkedTask(result = LinkResult.OUTDATED)
                command == null -> LinkedTask(result = LinkResult.UNAVAILABLE)
                code == null || code >= 500 || code == 408 || code == 429 ->
                    previous.copy(result = LinkResult.UNCERTAIN, retry = command)
                else -> LinkedTask(result = LinkResult.REJECTED)
            }
        }
}
