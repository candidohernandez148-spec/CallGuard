package com.callguard.data

import android.content.Context
import com.callguard.CallGuardPreferences
import com.callguard.CountryCode
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.protection.NumberList
import com.callguard.domain.protection.NumberListRepository
import com.callguard.domain.protection.NumberRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class AndroidNumberListRepository(context: Context) : NumberListRepository {
    private val app = context.applicationContext
    private val lists = CallGuardPreferences(app)

    override fun observe(list: NumberList) = app.policyChanges { key ->
        key == when (list) {
            NumberList.ALLOWED -> "changed_allowed_numbers"
            NumberList.BLOCKED -> "changed_blocked_numbers"
        }
    }.map {
        val rows = when (list) {
            NumberList.ALLOWED -> lists.getAllowedNumbers()
            NumberList.BLOCKED -> lists.getBlockedNumbers()
        }
        val region = CountryCode.ownRegion(app)
        val index = buildMap {
            for (row in rows) {
                val canonical = PhoneNumbers.toE164(row, region) ?: continue
                put(canonical, row)
            }
        }
        NumberRows(rows, index)
    }.flowOn(Dispatchers.IO)

    override suspend fun add(list: NumberList, number: String) = withContext(Dispatchers.IO) {
        when (list) {
            NumberList.ALLOWED -> lists.addAllowedNumber(number)
            NumberList.BLOCKED -> lists.addBlockedNumber(number)
        }
    }

    override suspend fun remove(list: NumberList, number: String) {
        withContext(Dispatchers.IO) {
            when (list) {
                NumberList.ALLOWED -> lists.removeAllowedNumber(number)
                NumberList.BLOCKED -> lists.removeBlockedNumber(number)
            }
        }
    }
}
