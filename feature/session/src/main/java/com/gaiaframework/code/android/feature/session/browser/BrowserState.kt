package com.gaiaframework.code.android.feature.session.browser

import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.browser.BrowserCatalog
import com.gaiaframework.code.browser.BrowserSession

data class BrowserState(
    val catalog: BrowserCatalog? = null,
    val busy: Boolean = false,
    val paused: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
    val page get() = catalog?.session
    val target get() = catalog?.targets?.firstOrNull { it.id == page?.targetId }
    val ready get() = !busy && !paused && error == null
    val canManage get() = !busy && error == null
}

/** A new frame alone should not dismiss the keyboard. A change of input destination must. */
data class BrowserInputTarget(
    val id: String,
    val version: Long,
    val owner: String,
    val tab: String?,
    val address: String,
    val viewport: BrowserViewport,
    val sharedTabs: List<String>,
)

val BrowserSession.inputTarget: BrowserInputTarget
    get() =
        BrowserInputTarget(
            id,
            version,
            controller,
            activeTab?.id,
            address,
            viewport,
            if (kind == "chrome") tabs.map { it.id } else emptyList(),
        )
