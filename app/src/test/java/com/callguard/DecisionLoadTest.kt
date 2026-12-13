package com.callguard

import org.junit.Assert.*
import org.junit.Test

class DecisionLoadTest {
    @Test fun hundredThousandSyntheticDecisions() {
        val agenda = (0 until 10000).mapTo(HashSet()) { "+52998" + (1000000 + it) }
        var allowed = 0
        repeat(100000) { index ->
            val known = "+52998" + (1000000 + index % 20000) in agenda
            val result = CallDecision.shouldAllowWithLists(CallPolicy.AllowMode.CONTACTS,true,true,
                false,false,false,false,known,false,false)
            assertEquals(known,result)
            if (result) allowed++
        }
        assertEquals(50000,allowed)
    }
}
