package com.noqte.installer.install

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface InstallEvent {
    data class Pending(val sessionId: Int) : InstallEvent
    data class Success(val sessionId: Int) : InstallEvent
    data class Failure(val sessionId: Int, val message: String?) : InstallEvent
}

/** کانال ساده برای رساندن نتیجهٔ نصب از گیرندهٔ سیستمی به صفحهٔ اصلی. */
object InstallEvents {

    private val _events = MutableSharedFlow<InstallEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val events: SharedFlow<InstallEvent> = _events.asSharedFlow()

    var last: InstallEvent? = null
        private set

    fun emit(event: InstallEvent) {
        last = event
        _events.tryEmit(event)
    }
}
