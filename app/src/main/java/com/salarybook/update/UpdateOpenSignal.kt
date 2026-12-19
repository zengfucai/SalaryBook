package com.salarybook.update

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object UpdateOpenSignal {
    private val _events = MutableStateFlow(0L)
    val events: StateFlow<Long> = _events

    fun notifyRequested() {
        _events.value = System.currentTimeMillis()
    }
}