package com.callguard.domain.history

import kotlinx.coroutines.flow.Flow

internal interface HistoryRepository {
    fun observe(): Flow<List<CallHistoryEntry>>
    suspend fun delete(entries: Set<CallHistoryEntry>)
    suspend fun clear()
    suspend fun allowHour(number: String)
}
