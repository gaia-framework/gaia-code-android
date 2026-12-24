package com.gaiaframework.code.android.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.code.android.core.domain.WorkspaceConnections

/** Owns one connection across rotation and resize. Each feature receives only its own actions. */
class WorkbenchViewModel(
    connections: WorkspaceConnections,
) : ViewModel() {
    private val store = SessionStore(viewModelScope)
    val state = store.state
    val editor = EditorActions(store)
    val navigation = NavigationActions(store, editor)
    val linked = LinkedActions(store, navigation)
    val tasks = TaskActions(store, navigation)
    val review = ReviewActions(store)
    val pairing = PairingActions(store, connections, navigation)
}
