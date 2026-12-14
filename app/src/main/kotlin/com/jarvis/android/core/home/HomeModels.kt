package com.jarvis.android.core.home

/** Una entidad de Home Assistant tal como la devuelve `GET /api/states`. */
data class HomeEntity(
    val entityId: String,
    val name: String,
    val domain: String,
    val state: String,
    val unit: String? = null,
) {
    val friendlyState: String
        get() = if (unit.isNullOrBlank() || state.isBlank()) state else "$state $unit"

    val isOn: Boolean
        get() = state == "on" || state == "open" || state == "playing" || state == "unlocked"

    val canToggle: Boolean
        get() = domain in TOGGLE_DOMAINS

    val canActivate: Boolean
        get() = domain in ACTIVATE_DOMAINS

    companion object {
        val TOGGLE_DOMAINS = setOf(
            "light", "switch", "fan", "input_boolean", "automation",
            "media_player", "cover", "climate", "humidifier",
        )
        val ACTIVATE_DOMAINS = setOf("scene", "script")
    }
}

sealed interface HomeListOutcome {
    data class Success(val entities: List<HomeEntity>) : HomeListOutcome
    data class Failure(val message: String) : HomeListOutcome
}

sealed interface HomeActionResult {
    data class Success(val message: String) : HomeActionResult
    data class Failure(val message: String) : HomeActionResult
}
