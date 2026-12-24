package org.quietbox.android.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LinkState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    BYPASSING,
}

object VpnStateHolder {
    private val _linkState = MutableStateFlow(LinkState.DISCONNECTED)
    val linkState: StateFlow<LinkState> = _linkState.asStateFlow()

    private val _dnsLatencyMs = MutableStateFlow<Long?>(null)
    val dnsLatencyMs: StateFlow<Long?> = _dnsLatencyMs.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun setLinkState(state: LinkState) {
        _linkState.value = state
        if (state == LinkState.DISCONNECTED) {
            _dnsLatencyMs.value = null
        }
    }

    fun setHealth(latencyMs: Long?, bypassOpen: Boolean) {
        _dnsLatencyMs.value = latencyMs
        if (_linkState.value == LinkState.CONNECTED || _linkState.value == LinkState.BYPASSING) {
            _linkState.value = if (bypassOpen) LinkState.BYPASSING else LinkState.CONNECTED
        }
    }

    fun setError(message: String?) {
        _lastError.value = message
    }
}
