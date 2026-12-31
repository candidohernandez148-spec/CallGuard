package com.callguard.data

import android.content.Context
import com.callguard.CallPolicy
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.HistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class AndroidHistoryRepository(context: Context) : HistoryRepository {
    private val app = context.applicationContext

    override fun observe() = app.policyChanges { it == "changed_call_history" }
        .map { CallPolicy(app).callHistory() }
        .flowOn(Dispatchers.IO)

    override suspend fun delete(entries: Set<CallHistoryEntry>) {
        withContext(Dispatchers.IO) { CallPolicy(app).deleteEvents(entries) }
    }

    override suspend fun clear() {
        withContext(Dispatchers.IO) { CallPolicy(app).clearHistory() }
    }

    override suspend fun allowHour(number: String) {
        withContext(Dispatchers.IO) { AdvancedRules(app).allowHour(number) }
    }
}
