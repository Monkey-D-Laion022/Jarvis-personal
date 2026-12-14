package com.jarvis.android.feature.providers

import com.jarvis.android.core.ai.providers.DataPolicy

data class ProviderModelUi(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
    val dead: Boolean,
    val cooldownUntil: Long,
    val successCount: Int,
    val failureCount: Int,
    val lastError: String?,
    val lastLatencyMs: Long,
    val contextTokens: Int?,
)

data class ProviderUi(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
    val hasKey: Boolean,
    val invalidKey: Boolean,
    val cooldownUntil: Long,
    val lastError: String?,
    val successCount: Int,
    val failureCount: Int,
    val promptTokens: Long,
    val completionTokens: Long,
    val baseUrl: String,
    val apiKeyUrl: String,
    val docsUrl: String,
    val dataPolicy: DataPolicy,
    val supportsModelDiscovery: Boolean,
    val models: List<ProviderModelUi>,
    val seedModelIds: List<String>,
) {
    val isReady: Boolean get() = enabled && hasKey && !invalidKey
}

data class ProvidersUiState(
    val providers: List<ProviderUi> = emptyList(),
    val message: String = "",
    val busy: Boolean = false,
)
