package org.quietbox.android.ui.screens.dns

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.QuietboxRepository
import uniffi.quietbox_android.UiBenchResult
import uniffi.quietbox_android.UiConfig
import uniffi.quietbox_android.UiDnsProtocol

data class DnsOptionItem(
    val spec: String,
    val protocolLabel: String,
    val latencyMs: Long?,
    val poisoned: Boolean,
    val failed: Boolean,
    val selected: Boolean,
)

data class DnsProviderItem(
    val name: String,
    val shownSpec: String,
    val detail: String,
    val latencyLabel: String,
    val barProgress: Float,
    val poisoned: Boolean,
    val failed: Boolean,
    val selected: Boolean,
    val best: Boolean,
    val custom: Boolean,
    val options: List<DnsOptionItem>,
)

data class DnsUiState(
    val benchmarking: Boolean = false,
    val providers: List<DnsProviderItem> = emptyList(),
)

class DnsViewModel(
    private val repository: QuietboxRepository,
) : ViewModel() {

    private val benchmarking = MutableStateFlow(false)

    val uiState: StateFlow<DnsUiState> = combine(
        repository.config,
        repository.benchResults,
        benchmarking,
    ) { cfg, results, isBusy ->
        DnsUiState(
            benchmarking = isBusy,
            providers = buildProviderRows(
                config = cfg,
                presetSpecs = repository.presetSpecs(),
                results = results,
                bestSpec = repository.recommendedDnsSpec(results),
                text = { repository.text(it) },
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DnsUiState())

    fun runBenchmark() {
        if (benchmarking.value) return
        viewModelScope.launch {
            benchmarking.value = true
            try {
                repository.runDnsBenchmark()
            } finally {
                benchmarking.value = false
            }
        }
    }

    fun selectDns(spec: String) {
        viewModelScope.launch { repository.setDnsServer(spec) }
    }

    fun addCustomDns(spec: String, onAdded: () -> Unit) {
        viewModelScope.launch {
            repository.addCustomDns(spec)
                .onSuccess { onAdded() }
                .onFailure { repository.showNotice(it.message.orEmpty()) }
        }
    }

    fun removeCustomDns(spec: String) {
        viewModelScope.launch { repository.removeCustomDns(spec) }
    }
}

internal fun buildProviderRows(
    config: UiConfig,
    presetSpecs: List<String>,
    results: List<UiBenchResult>,
    bestSpec: String?,
    text: (Int) -> String,
): List<DnsProviderItem> {
    val allSpecs = presetSpecs + config.dnsCustom
    val resultsBySpec = results.associateBy { it.spec }
    val slowest = results.mapNotNull { it.latencyMs }.maxOrNull()?.toFloat()?.coerceAtLeast(1f) ?: 1f

    val groups = LinkedHashMap<String, MutableList<DnsOptionItem>>()
    for (spec in allSpecs) {
        val r = resultsBySpec[spec]
        val isCustom = config.dnsCustom.contains(spec)
        val name = if (isCustom) spec else presetProviderName(spec)
        val protoLabel = protocolLabel(r?.protocol ?: inferProtocol(spec), text(R.string.dns_plain))
        val option = DnsOptionItem(
            spec = spec,
            protocolLabel = protoLabel,
            latencyMs = r?.latencyMs,
            poisoned = r?.poisoned == true,
            failed = r != null && r.latencyMs == null,
            selected = config.dnsServer == spec,
        )
        groups.getOrPut(name) { mutableListOf() }.add(option)
    }

    fun rank(o: DnsOptionItem): Pair<Int, Long> {
        val unusable = if (o.poisoned || o.latencyMs == null) 1 else 0
        return unusable to (o.latencyMs ?: Long.MAX_VALUE)
    }

    val ranked = groups.mapNotNull { (name, options) ->
        val shown = options.firstOrNull { it.selected }
            ?: options.minWithOrNull(compareBy<DnsOptionItem>({ rank(it).first }, { rank(it).second }))
            ?: return@mapNotNull null

        val detail = options.mapNotNull { o ->
            when {
                o.poisoned -> "${o.protocolLabel}: ${text(R.string.dns_detail_poisoned)}"
                o.failed -> "${o.protocolLabel}: ${text(R.string.dns_detail_failed)}"
                o.latencyMs != null -> "${o.protocolLabel} ${o.latencyMs} ms"
                else -> null
            }
        }.joinToString(" · ")

        val row = DnsProviderItem(
            name = name,
            shownSpec = shown.spec,
            detail = detail,
            latencyLabel = when {
                shown.failed -> text(R.string.dns_failed)
                shown.latencyMs == null -> "–"
                else -> "${shown.latencyMs} ms"
            },
            barProgress = shown.latencyMs?.let { (it.toFloat() / slowest).coerceIn(0f, 1f) } ?: 0f,
            poisoned = shown.poisoned,
            failed = shown.failed,
            selected = shown.selected,
            best = bestSpec != null && options.any { it.spec == bestSpec },
            custom = config.dnsCustom.contains(shown.spec),
            options = options,
        )
        rank(shown) to row
    }

    return if (results.isNotEmpty()) {
        ranked.sortedWith(compareBy({ it.first.first }, { it.first.second })).map { it.second }
    } else {
        ranked.map { it.second }
    }
}

private fun inferProtocol(spec: String): UiDnsProtocol = when {
    spec.startsWith("https://") -> UiDnsProtocol.DO_H
    spec.startsWith("tls://") -> UiDnsProtocol.DO_T
    else -> UiDnsProtocol.PLAIN
}

private fun protocolLabel(protocol: UiDnsProtocol, plain: String): String = when (protocol) {
    UiDnsProtocol.DO_H -> "DoH"
    UiDnsProtocol.DO_T -> "DoT"
    UiDnsProtocol.PLAIN -> plain
}

private fun presetProviderName(spec: String): String {
    val host = spec.substringAfter("://", spec).substringBefore("/")
    return when (host) {
        "1.1.1.1" -> "Cloudflare"
        "9.9.9.9" -> "Quad9"
        "94.140.14.14" -> "AdGuard"
        "8.8.8.8" -> "Google"
        else -> host
    }
}
