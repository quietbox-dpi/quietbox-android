package org.quietbox.android.ui.screens.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import uniffi.quietbox_android.ScanCallback
import uniffi.quietbox_android.UiBenchResult
import uniffi.quietbox_android.UiProfile
import uniffi.quietbox_android.UiScanReport
import uniffi.quietbox_android.UiSiteStatus

enum class SetupPhase {
    IDLE,
    DNS,
    SITES,
    STRATEGIES,
    DONE,
}

enum class SiteCheckSeverity {
    PENDING,
    OK,
    BLOCKED,
    UNFIXABLE,
}

data class SiteCheckBadge(
    val label: String,
    val severity: SiteCheckSeverity,
)

data class SetupUiState(
    val phase: SetupPhase = SetupPhase.IDLE,
    val progress: Float = 0f,
    val tryingText: String = "",
    val resultText: String = "",
    val resultStrategy: String = "",
    val checks: Map<String, SiteCheckBadge> = emptyMap(),
) {
    val isRunning: Boolean
        get() = phase == SetupPhase.DNS || phase == SetupPhase.SITES || phase == SetupPhase.STRATEGIES
}

class SetupViewModel(
    private val repository: QuietboxRepository,
    private val preferences: PreferencesRepository,
    private val stopVpnBeforeScan: () -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    private val blockedDomains = mutableListOf<String>()

    fun startScan() {
        if (_uiState.value.isRunning) return
        val sites = repository.activeProbeDomains()
        if (sites.isEmpty()) {
            repository.showNotice(repository.text(R.string.setup_no_sites))
            return
        }

        stopVpnBeforeScan()
        blockedDomains.clear()
        _uiState.value = SetupUiState(
            phase = SetupPhase.DNS,
            checks = sites.associateWith { SiteCheckBadge(repository.text(R.string.site_waiting), SiteCheckSeverity.PENDING) },
        )

        repository.startScan(
            domains = sites,
            callback = object : ScanCallback {
                override fun onDnsResults(results: List<UiBenchResult>, recommendedSpec: String?) {
                    repository.setBenchResults(results)
                    if (recommendedSpec != null) {
                        viewModelScope.launch {
                            repository.updateConfig(reloadVpn = false) { it.copy(dnsServer = recommendedSpec) }
                        }
                    }
                    _uiState.update { state ->
                        state.copy(
                            phase = SetupPhase.SITES,
                            checks = state.checks.keys.associateWith {
                                SiteCheckBadge(repository.text(R.string.site_checking), SiteCheckSeverity.PENDING)
                            },
                        )
                    }
                }

                override fun onBaseline(domain: String, status: UiSiteStatus, isDpiBlocked: Boolean) {
                    if (isDpiBlocked) {
                        synchronized(blockedDomains) {
                            if (!blockedDomains.contains(domain)) blockedDomains.add(domain)
                        }
                    }
                    updateSite(domain, status, isDpiBlocked)
                }

                override fun onTrying(index: Int, total: Int, strategy: String) {
                    val snapshot = synchronized(blockedDomains) { blockedDomains.toList() }
                    _uiState.update { state ->
                        val nextChecks = state.checks.toMutableMap()
                        for (d in snapshot) {
                            nextChecks[d] = SiteCheckBadge(repository.text(R.string.site_checking), SiteCheckSeverity.PENDING)
                        }
                        state.copy(
                            phase = SetupPhase.STRATEGIES,
                            progress = if (total > 0) index.toFloat() / total.toFloat() else 0f,
                            tryingText = repository.text(R.string.setup_trying, index + 1, total),
                            checks = nextChecks,
                        )
                    }
                }

                override fun onProbe(domain: String, status: UiSiteStatus, isDpiBlocked: Boolean) {
                    updateSite(domain, status, isDpiBlocked)
                }

                override fun onComplete(report: UiScanReport) {
                    viewModelScope.launch { handleComplete(report) }
                }

                override fun onError(message: String) {
                    _uiState.update { it.copy(phase = SetupPhase.IDLE, progress = 0f, tryingText = "") }
                    repository.showNotice(repository.text(R.string.setup_stopped, CoreText.error(message) { repository.text(it) }))
                }
            },
        )
    }

    fun cancelScan() {
        repository.cancelScan()
        _uiState.value = SetupUiState(phase = SetupPhase.IDLE)
    }

    fun resetToIdle() {
        if (!_uiState.value.isRunning) {
            _uiState.value = SetupUiState(phase = SetupPhase.IDLE)
        }
    }

    private fun updateSite(domain: String, status: UiSiteStatus, isDpiBlocked: Boolean) {
        val badge = siteBadge(status, isDpiBlocked)
        _uiState.update { state ->
            state.copy(checks = state.checks + (domain to badge))
        }
    }

    private suspend fun handleComplete(report: UiScanReport) {
        val opened = report.openedDomains.toSet()
        val finalChecks = report.baseline.associate { item ->
            val effectiveStatus = if (opened.contains(item.domain)) UiSiteStatus.OK else item.status
            val effectiveDpi = if (opened.contains(item.domain)) false else item.isDpiBlocked
            item.domain to siteBadge(effectiveStatus, effectiveDpi)
        }

        val blocked = report.blockedCount
        val unfixable = report.baseline.count { it.status != UiSiteStatus.OK && !it.isDpiBlocked }
        val winnerStrategy = report.winnerStrategy

        val sb = StringBuilder()
        if (winnerStrategy != null) {
            val newProfile = UiProfile(
                name = CoreText.SCAN_PROFILE,
                strategy = winnerStrategy,
                // Probe domains only verify bypass; saved Automatic profile applies to all sites.
                domains = emptyList(),
            )
            repository.updateConfig(reloadVpn = false) { cfg ->
                val list = cfg.profiles.toMutableList()
                val existing = list.indexOfFirst { it.name == CoreText.SCAN_PROFILE }
                if (existing >= 0) list[existing] = newProfile else list.add(newProfile)
                cfg.copy(
                    dnsServer = report.recommendedDns,
                    udpTtl = report.udpTtl,
                    active = CoreText.SCAN_PROFILE,
                    profiles = list,
                )
            }
            sb.append(
                repository.text(
                    R.string.setup_result_opened,
                    report.openedDomains.size,
                    blocked,
                    repository.text(R.string.profile_automatic),
                ),
            )
        } else {
            repository.updateConfig(reloadVpn = false) { it.copy(dnsServer = report.recommendedDns, udpTtl = report.udpTtl) }
            if (blocked == 0) {
                sb.append(repository.text(R.string.setup_result_none_blocked))
            } else {
                sb.append(repository.text(R.string.setup_result_none_opened, blocked))
            }
        }
        if (unfixable > 0) {
            sb.append('\n').append(repository.text(R.string.setup_result_unfixable, unfixable))
        }

        if (report.ipBlocked.isNotEmpty()) {
            repository.updateConfig(reloadVpn = false) { cfg ->
                cfg.copy(categories = cfg.categories.map { cat ->
                    cat.copy(probes = cat.probes.map { if (it.domain in report.ipBlocked) it.copy(enabled = false) else it })
                })
            }
            sb.append('\n').append(repository.text(R.string.setup_result_ip_blocked, report.ipBlocked.joinToString()))
        }
        if (report.udpBlocked.isNotEmpty()) {
            sb.append('\n').append(repository.text(R.string.setup_result_udp_blocked, report.udpBlocked.joinToString()))
        }

        preferences.setSetupCompleted(true)
        _uiState.value = SetupUiState(
            phase = SetupPhase.DONE,
            progress = 1f,
            resultText = sb.toString(),
            resultStrategy = winnerStrategy.orEmpty(),
            checks = finalChecks,
        )
    }

    private fun siteBadge(status: UiSiteStatus, isDpiBlocked: Boolean): SiteCheckBadge = when {
        status == UiSiteStatus.OK -> SiteCheckBadge(repository.text(R.string.site_ok), SiteCheckSeverity.OK)
        isDpiBlocked -> SiteCheckBadge(repository.text(R.string.site_blocked), SiteCheckSeverity.BLOCKED)
        status == UiSiteStatus.DNS_FAILED -> SiteCheckBadge(repository.text(R.string.site_dns_failed), SiteCheckSeverity.UNFIXABLE)
        else -> SiteCheckBadge(repository.text(R.string.site_ip_blocked), SiteCheckSeverity.UNFIXABLE)
    }

    override fun onCleared() {
        repository.cancelScan()
        super.onCleared()
    }
}
