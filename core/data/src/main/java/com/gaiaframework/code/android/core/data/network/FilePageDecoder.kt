package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.FilePage
import com.gaiaframework.code.android.core.model.LegacyFiles
import com.gaiaframework.code.android.core.model.PAGE_SIZE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class FileResponse(
    val files: List<String>,
    val next: String? = null,
)

suspend fun decodePage(
    format: Json,
    data: String,
    browser: FileBrowser,
    legacyResponse: Boolean = false,
): FilePage {
    val result =
        if (data.length > 16_384) {
            withContext(Dispatchers.Default) { format.decodeFromString<FileResponse>(data) }
        } else {
            format.decodeFromString<FileResponse>(data)
        }
    val cursor = result.next?.takeIf { it.isNotEmpty() }
    if (result.files.size > PAGE_SIZE || legacyResponse) {
        if (cursor != null || browser.cursor != null) throw CodeFailure(409)
        return withContext(Dispatchers.Default) {
            LegacyFiles(result.files.distinct(), if (legacyResponse) "" else browser.query.trim()).window(browser)
        }
    }
    val query = browser.query.trim()
    val matching = result.files.filter { it.contains(query, ignoreCase = true) }.distinct()
    return FilePage(matching, cursor)
}
