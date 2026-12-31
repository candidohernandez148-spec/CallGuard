package com.callguard.domain.protection

import kotlinx.coroutines.flow.Flow

internal enum class NumberList { ALLOWED, BLOCKED }

internal data class NumberRows(val rows: List<String>, val index: Map<String, String>)

internal interface NumberListRepository {
    fun observe(list: NumberList): Flow<NumberRows>
    suspend fun add(list: NumberList, number: String): Boolean
    suspend fun remove(list: NumberList, number: String)
}
