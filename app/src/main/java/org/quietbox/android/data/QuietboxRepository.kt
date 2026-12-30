package org.quietbox.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.quietbox.android.R
import org.quietbox.android.vpn.QuietboxVpnService
import org.quietbox.android.vpn.userReason
import uniffi.quietbox_android.QuietboxException
import uniffi.quietbox_android.ScanCallback
import uniffi.quietbox_android.UiBenchResult
import uniffi.quietbox_android.UiCategory
import uniffi.quietbox_android.UiConfig
import uniffi.quietbox_android.UiProbe
import uniffi.quietbox_android.UiProfile
import uniffi.quietbox_android.benchmarkDns
import uniffi.quietbox_android.cancelBlockcheckScan
import uniffi.quietbox_android.cleanDomainName
import uniffi.quietbox_android.describeStreamMode
import uniffi.quietbox_android.loadConfig
import uniffi.quietbox_android.presetDnsSpecs
import uniffi.quietbox_android.recommendDns
import uniffi.quietbox_android.saveConfig
import uniffi.quietbox_android.startBlockcheckScan
import uniffi.quietbox_android.validateDnsServer
import uniffi.quietbox_android.validateStreamStrategy
import java.io.File

class QuietboxRepository(
    private val context: Context,
    private val configFile: File,
) {
    private val _config = MutableStateFlow(loadInitialConfig())
    val config: StateFlow<UiConfig> = _config.asStateFlow()

    private val _benchResults = MutableStateFlow<List<UiBenchResult>>(emptyList())
    val benchResults: StateFlow<List<UiBenchResult>> = _benchResults.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private fun loadInitialConfig(): UiConfig = try {
        loadConfig(configFile.absolutePath)
    } catch (_: Exception) {
        UiConfig(
            enabled = false,
            dnsServer = "https://1.1.1.1/dns-query",
            dnsCustom = emptyList(),
            udpTtl = 5u,
            accent = "#9BD48A",
            active = "",
            categories = emptyList(),
            profiles = emptyList(),
        )
    }

    fun text(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun error(message: String): String = CoreText.error(message) { text(it) }

    fun showNotice(message: String) {
        _notice.value = message
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun presetSpecs(): List<String> = presetDnsSpecs()

    fun allDnsSpecs(): List<String> = presetDnsSpecs() + _config.value.dnsCustom

    fun streamModeDescription(strategy: String): String = describeStreamMode(strategy)

    fun cleanDomain(raw: String): String? = cleanDomainName(raw)

    fun activeProbeDomains(): List<String> = _config.value.categories
        .filter { it.enabled }
        .flatMap { cat -> cat.probes.filter { it.enabled }.map { it.domain } }

    fun setBenchResults(results: List<UiBenchResult>) {
        _benchResults.value = results
    }

    fun recommendedDnsSpec(results: List<UiBenchResult> = _benchResults.value): String? =
        recommendDns(results)

    suspend fun updateConfig(
        reloadVpn: Boolean = true,
        transform: (UiConfig) -> UiConfig,
    ): Boolean = withContext(Dispatchers.IO) {
        val next = transform(_config.value)
        try {
            saveConfig(configFile.absolutePath, next)
            _config.value = next
            if (reloadVpn) {
                QuietboxVpnService.reload(context)
            }
            true
        } catch (e: QuietboxException) {
            _notice.value = text(R.string.notice_save_failed, error(e.userReason()))
            false
        } catch (e: Exception) {
            _notice.value = text(R.string.notice_save_failed, error(e.message.orEmpty()))
            false
        }
    }

    suspend fun selectProfile(index: Int) {
        val target = _config.value.profiles.getOrNull(index) ?: return
        updateConfig { it.copy(active = target.name) }
    }

    suspend fun saveProfile(
        index: Int?,
        rawName: String,
        rawStrategy: String,
        domainsInput: List<String>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val storedName = CoreText.storedProfile(rawName.trim()) { text(it) }
        if (storedName.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException(text(R.string.notice_name_missing)))
        }
        val normalizedStrategy = try {
            validateStreamStrategy(rawStrategy)
        } catch (e: QuietboxException) {
            return@withContext Result.failure(
                IllegalArgumentException(text(R.string.notice_strategy, error(e.userReason()))),
            )
        }

        val cleanedDomains = mutableListOf<String>()
        for (raw in domainsInput) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val clean = cleanDomainName(trimmed)
                ?: return@withContext Result.failure(
                    IllegalArgumentException(text(R.string.notice_invalid_domain, trimmed)),
                )
            if (!cleanedDomains.contains(clean)) {
                cleanedDomains.add(clean)
            }
        }

        val current = _config.value
        val duplicate = current.profiles.withIndex().any { (i, p) -> p.name == storedName && i != index }
        if (duplicate) {
            return@withContext Result.failure(
                IllegalArgumentException(text(R.string.notice_profile_exists, CoreText.shownProfile(storedName) { text(it) })),
            )
        }

        val newProfile = UiProfile(name = storedName, strategy = normalizedStrategy, domains = cleanedDomains)
        val ok = updateConfig { cfg ->
            val list = cfg.profiles.toMutableList()
            var nextActive = cfg.active
            if (index != null && index in list.indices) {
                if (list[index].name == cfg.active) {
                    nextActive = newProfile.name
                }
                list[index] = newProfile
            } else {
                if (cfg.profiles.none { it.name == cfg.active }) {
                    nextActive = newProfile.name
                }
                list.add(newProfile)
            }
            cfg.copy(active = nextActive, profiles = list)
        }
        if (ok) Result.success(Unit) else Result.failure(IllegalStateException(text(R.string.notice_not_saved)))
    }

    suspend fun deleteProfile(index: Int) {
        updateConfig { cfg ->
            if (index !in cfg.profiles.indices) return@updateConfig cfg
            val list = cfg.profiles.toMutableList()
            val removed = list.removeAt(index)
            val nextActive = if (removed.name == cfg.active) list.firstOrNull()?.name.orEmpty() else cfg.active
            cfg.copy(active = nextActive, profiles = list)
        }
    }

    suspend fun setDnsServer(spec: String) {
        updateConfig { it.copy(dnsServer = spec) }
    }

    suspend fun addCustomDns(rawSpec: String): Result<Unit> = withContext(Dispatchers.IO) {
        val valid = try {
            validateDnsServer(rawSpec)
        } catch (e: QuietboxException) {
            return@withContext Result.failure(IllegalArgumentException(error(e.userReason())))
        }
        if (allDnsSpecs().contains(valid)) {
            return@withContext Result.failure(IllegalArgumentException(text(R.string.notice_server_exists)))
        }
        updateConfig(reloadVpn = false) { it.copy(dnsCustom = it.dnsCustom + valid) }
        Result.success(Unit)
    }

    suspend fun removeCustomDns(spec: String) {
        updateConfig { cfg ->
            val updatedCustom = cfg.dnsCustom.filterNot { it == spec }
            val nextDns = if (cfg.dnsServer == spec) "https://1.1.1.1/dns-query" else cfg.dnsServer
            cfg.copy(dnsCustom = updatedCustom, dnsServer = nextDns)
        }
    }

    suspend fun runDnsBenchmark(): List<UiBenchResult> = withContext(Dispatchers.IO) {
        val specs = allDnsSpecs()
        val domains = activeProbeDomains().ifEmpty { listOf("example.com") }
        val results = benchmarkDns(specs, domains)
        _benchResults.value = results
        results
    }

    suspend fun toggleCategory(index: Int) {
        updateConfig(reloadVpn = false) { cfg ->
            val cats = cfg.categories.mapIndexed { i, cat ->
                if (i == index) cat.copy(enabled = !cat.enabled) else cat
            }
            cfg.copy(categories = cats)
        }
    }

    suspend fun toggleProbe(domain: String) {
        updateConfig(reloadVpn = false) { cfg ->
            val cats = cfg.categories.map { cat ->
                cat.copy(
                    probes = cat.probes.map { probe ->
                        if (probe.domain == domain) probe.copy(enabled = !probe.enabled) else probe
                    },
                )
            }
            cfg.copy(categories = cats)
        }
    }

    suspend fun addCustomProbe(rawDomain: String): Result<Unit> = withContext(Dispatchers.IO) {
        val domain = cleanDomainName(rawDomain)
            ?: return@withContext Result.failure(IllegalArgumentException(text(R.string.notice_invalid_domain, rawDomain)))
        val exists = _config.value.categories.any { cat -> cat.probes.any { it.domain == domain } }
        if (exists) {
            return@withContext Result.failure(IllegalArgumentException(text(R.string.notice_site_exists, domain)))
        }
        updateConfig(reloadVpn = false) { cfg ->
            val cats = cfg.categories.toMutableList()
            val idx = cats.indexOfFirst { it.name == CoreText.CUSTOM_CATEGORY }
            val newProbe = UiProbe(domain = domain, enabled = true)
            if (idx >= 0) {
                cats[idx] = cats[idx].copy(probes = cats[idx].probes + newProbe)
            } else {
                cats.add(UiCategory(name = CoreText.CUSTOM_CATEGORY, enabled = true, probes = listOf(newProbe)))
            }
            cfg.copy(categories = cats)
        }
        Result.success(Unit)
    }

    suspend fun removeCustomProbe(domain: String) {
        updateConfig(reloadVpn = false) { cfg ->
            val cats = cfg.categories.map { cat ->
                if (cat.name == CoreText.CUSTOM_CATEGORY) {
                    cat.copy(probes = cat.probes.filterNot { it.domain == domain })
                } else {
                    cat
                }
            }
            cfg.copy(categories = cats)
        }
    }

    suspend fun setAccentHex(hex: String) {
        updateConfig(reloadVpn = false) { it.copy(accent = hex) }
    }

    fun startScan(domains: List<String>, callback: ScanCallback) {
        startBlockcheckScan(domains, allDnsSpecs(), _config.value.udpTtl, callback)
    }

    fun cancelScan() {
        cancelBlockcheckScan()
    }
}
