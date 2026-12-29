package org.quietbox.android.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LinkState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

object VpnStateHolder {
    private val _linkState = MutableStateFlow(LinkState.DISCONNECTED)
    val linkState: StateFlow<LinkState> = _linkState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun setLinkState(state: LinkState) {
        _linkState.value = state
    }

    fun setError(message: String?) {
        _lastError.value = message
    }
}
