package com.skipnet.mobile.core

enum class EngineState { STOPPED, STARTING, RUNNING, ERROR }

data class EngineStatus(
    val state: EngineState = EngineState.STOPPED,
    val detail: String = "Прокси остановлен",
    val changedAt: Long = System.currentTimeMillis(),
)
