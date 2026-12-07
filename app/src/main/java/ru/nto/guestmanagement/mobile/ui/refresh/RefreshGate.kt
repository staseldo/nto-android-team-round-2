package ru.nto.guestmanagement.mobile.ui.refresh

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RefreshGate {
    private var job: Job? = null

    @Synchronized
    fun launch(scope: CoroutineScope, block: suspend () -> Unit): Job? {
        if (job?.isCompleted == false) return null
        return scope.launch(start = CoroutineStart.LAZY) { block() }.also {
            job = it
            it.start()
        }
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
        job = null
    }
}
