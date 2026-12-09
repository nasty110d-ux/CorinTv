package com.example.core.sources

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class ProviderRuntimeHealth(
    val providerKey: String,
    val providerName: String,
    val consecutiveFailures: Int = 0,
    val isAutoPaused: Boolean = false,
    val lastError: String? = null,
    val lastSuccessMs: Long = 0L,
    val lastFailureMs: Long = 0L
) {
    val autoPaused: Boolean get() = isAutoPaused
}

/**
 * Per-provider circuit breaker & health tracker.
 * - Isolates failures by canonical provider identity so one failing provider never degrades others.
 * - Automatically pauses providers after [FAILURE_THRESHOLD] consecutive failures.
 * - Exposes explicit reset/retry hooks so users can re-enable paused providers with one tap.
 */
class ProviderHealthTracker(
    private val failureThreshold: Int = FAILURE_THRESHOLD
) {
    companion object {
        const val FAILURE_THRESHOLD = 3

        fun canonicalKey(providerNameOrId: String): String =
            providerNameOrId.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
    }

    private val healthMap = ConcurrentHashMap<String, ProviderRuntimeHealth>()
    private val _healthState = MutableStateFlow<Map<String, ProviderRuntimeHealth>>(emptyMap())
    val healthState: StateFlow<Map<String, ProviderRuntimeHealth>> = _healthState.asStateFlow()

    fun isAutoPaused(providerKey: String): Boolean {
        val key = canonicalKey(providerKey)
        return healthMap[key]?.isAutoPaused == true
    }

    fun getHealth(providerKey: String): ProviderRuntimeHealth? =
        healthMap[canonicalKey(providerKey)]

    fun getAutoPausedProviders(): List<ProviderRuntimeHealth> =
        healthMap.values.filter { it.isAutoPaused }.sortedBy { it.providerName.lowercase() }

    fun recordSuccess(providerKey: String, providerName: String) {
        val key = canonicalKey(providerKey)
        if (key.isBlank()) return
        healthMap[key] = ProviderRuntimeHealth(
            providerKey = key,
            providerName = providerName.ifBlank { key },
            consecutiveFailures = 0,
            isAutoPaused = false,
            lastError = null,
            lastSuccessMs = System.currentTimeMillis(),
            lastFailureMs = healthMap[key]?.lastFailureMs ?: 0L
        )
        publish()
    }

    fun recordFailure(providerKey: String, providerName: String, reason: String): ProviderRuntimeHealth {
        val key = canonicalKey(providerKey)
        if (key.isBlank()) {
            return ProviderRuntimeHealth(
                providerKey = providerKey,
                providerName = providerName,
                consecutiveFailures = 1,
                isAutoPaused = false,
                lastError = reason.take(140)
            )
        }
        val prev = healthMap[key]
        val nextCount = (prev?.consecutiveFailures ?: 0) + 1
        val paused = nextCount >= failureThreshold
        val updated = ProviderRuntimeHealth(
            providerKey = key,
            providerName = providerName.ifBlank { prev?.providerName ?: key },
            consecutiveFailures = nextCount,
            isAutoPaused = paused,
            lastError = reason.take(140),
            lastSuccessMs = prev?.lastSuccessMs ?: 0L,
            lastFailureMs = System.currentTimeMillis()
        )
        healthMap[key] = updated
        publish()
        return updated
    }

    fun resetProvider(providerKey: String) {
        val key = canonicalKey(providerKey)
        val prev = healthMap[key] ?: return
        healthMap[key] = prev.copy(
            consecutiveFailures = 0,
            isAutoPaused = false,
            lastError = null
        )
        publish()
    }

    fun resetAll() {
        healthMap.clear()
        publish()
    }

    private fun publish() {
        _healthState.value = healthMap.toMap()
    }
}
