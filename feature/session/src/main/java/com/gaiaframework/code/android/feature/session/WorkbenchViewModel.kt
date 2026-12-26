package com.gaiaframework.code.android.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import java.time.Instant

/** Owns one connection across rotation and resize. Each feature receives only its own actions. */
class WorkbenchViewModel(
    connections: WorkspaceConnections,
    now: () -> Instant = Instant::now,
) : ViewModel() {
    private val store = SessionStore(viewModelScope, now)
    val state = store.state
    val editor = EditorActions(store)
    val navigation = NavigationActions(store, editor)
    val linked = LinkedActions(store, navigation)
    val tasks = TaskActions(store, navigation, editor)
    val review = ReviewActions(store)
    val pairing = PairingActions(store, connections, navigation)
}
