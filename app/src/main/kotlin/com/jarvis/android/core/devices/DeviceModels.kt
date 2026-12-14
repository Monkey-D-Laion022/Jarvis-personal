package com.jarvis.android.core.devices

/** Un dispositivo ya emparejado en la red local. */
data class PairedDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val pairedAt: Long,
    val lastSeenAt: Long = 0L,
)

/** Un dispositivo anunciado por UDP durante el emparejamiento. */
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val pairing: Boolean,
    val lastSeenAt: Long,
)

sealed interface DevicePairResult {
    data class Success(val device: PairedDevice) : DevicePairResult
    data class Failure(val message: String) : DevicePairResult
}

sealed interface DeviceSendResult {
    data class Success(val message: String) : DeviceSendResult
    data class Failure(val message: String) : DeviceSendResult
}
