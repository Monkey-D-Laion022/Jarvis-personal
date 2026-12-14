package com.jarvis.android.feature.devices

import com.jarvis.android.core.devices.DiscoveredDevice
import com.jarvis.android.core.devices.PairedDevice

data class DevicesUiState(
    val localId: String = "",
    val localName: String = "",
    val pairingCode: String? = null,
    val discovered: List<DiscoveredDevice> = emptyList(),
    val paired: List<PairedDevice> = emptyList(),
    val busy: Boolean = false,
    val message: String = "",
)
