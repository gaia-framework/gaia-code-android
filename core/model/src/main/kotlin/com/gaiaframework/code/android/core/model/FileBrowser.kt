package com.gaiaframework.code.android.core.model

import com.gaiaframework.code.CodeFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

const val FILE_QUERY_LIMIT = 512
const val PAGE_SIZE = 250

/** Keep one rendered page and only the opaque cursors needed to navigate back. */
data class FileBrowser(
    val query: String = "",
    val cursors: List<String> = emptyList(),
    val page: FilePage? = null,
    val legacy: LegacyFiles? = null,
    val loading: Boolean = false,
    val error: String? = null,
) {
    val files get() = page?.files.orEmpty()
    val needsLoad get() = !loading && page == null && error == null
    val pageNumber get() = cursors.size + 1
    val cursor get() = cursors.lastOrNull()

    fun search(value: String): FileBrowser = FileBrowser(query = value, legacy = legacy?.takeIf { it.matches(value) })

    fun move(forward: Boolean): FileBrowser? {
        if (loading || page == null) return null
        val stack =
            when {
                forward -> cursors + (page.next ?: return null)
                cursors.isNotEmpty() -> cursors.dropLast(1)
                else -> return null
            }
        return copy(cursors = stack, page = null)
    }

    fun received(incoming: FilePage): FileBrowser {
        if (incoming.next in cursors) throw CodeFailure(409)
        return copy(page = incoming, legacy = incoming.legacy, loading = false, error = null)
    }
}

class FilePage(
    val files: List<String>,
    val next: String? = null,
    val legacy: LegacyFiles? = null,
)

/** A server without pagination can return the entire checkout. Filter a single cached response off Main. */
class LegacyFiles(
    private val paths: List<String>,
    private val originalQuery: String,
) {
    fun matches(value: String) = originalQuery.isBlank() || value.trim() == originalQuery

    suspend fun window(browser: FileBrowser): FilePage =
        withContext(Dispatchers.Default) {
            val query = browser.query.trim()
            val offset = browser.cursor?.toIntOrNull() ?: 0
            val page = ArrayList<String>(PAGE_SIZE)
            val context = currentCoroutineContext()
            for (i in offset until paths.size) {
                if (i % 256 == 0) context.ensureActive()
                val path = paths[i]
                if (!path.contains(query, ignoreCase = true)) continue
                if (page.size == PAGE_SIZE) return@withContext FilePage(page, i.toString(), this@LegacyFiles)
                page.add(path)
            }
            FilePage(page, legacy = this@LegacyFiles)
        }
}
