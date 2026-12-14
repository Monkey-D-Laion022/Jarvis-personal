package com.jarvis.android.feature.home

import com.jarvis.android.core.home.HomeEntity

data class HomeUiState(
    val url: String = "",
    val tokenSaved: Boolean = false,
    val configured: Boolean = false,
    val entities: List<HomeEntity> = emptyList(),
    val busy: Boolean = false,
    val message: String = "",
)
