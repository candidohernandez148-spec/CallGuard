package com.callguard.presentation

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.CallHistoryOutcome
import com.callguard.domain.history.HistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val entry = CallHistoryEntry(
        10, null, "+529981234567", CallHistoryDirection.INCOMING, CallHistoryOutcome.BLOCKED
    )
    private val store = ViewModelStore()
    private val entries = MutableStateFlow(listOf(entry))
    private var unavailable = false
    private val repository = object : HistoryRepository {
        override fun observe() = flow {
            check(!unavailable)
            emitAll(entries)
        }

        override suspend fun delete(entries: Set<CallHistoryEntry>) {
            this@HistoryViewModelTest.entries.value -= entries
        }

        override suspend fun clear() {
            check(!unavailable)
            entries.value = emptyList()
        }

        override suspend fun allowHour(number: String) = Unit
    }

    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun close() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun model() = ViewModelProvider(
        store, viewModelFactory { initializer { HistoryViewModel(repository) } }
    )[HistoryViewModel::class.java]

    @Test fun stopsObservingAndDropsNumbersWhenScreenCloses() = runTest {
        val vm = model()
        val collection = launch { vm.uiState.collect {} }
        runCurrent()
        assertEquals(listOf(entry), vm.uiState.value.data)
        assertEquals(1, entries.subscriptionCount.value)
        collection.cancel()
        runCurrent()
        assertNull(vm.uiState.value.data)
        assertEquals(0, entries.subscriptionCount.value)
    }

    @Test fun failedReadIsDistinctFromEmptyHistoryAndCanBeRetried() = runTest {
        unavailable = true
        val vm = model()
        backgroundScope.launch { vm.uiState.collect {} }
        runCurrent()
        assertTrue(vm.uiState.value.failed)
        unavailable = false
        vm.retry()
        runCurrent()
        assertEquals(listOf(entry), vm.uiState.value.data)
        vm.delete(setOf(entry))
        runCurrent()
        assertEquals(emptyList<CallHistoryEntry>(), vm.uiState.value.data)
        assertFalse(vm.uiState.value.failed)
        assertEquals("Selección eliminada", vm.feedback.value)
    }

    @Test fun failedWriteDoesNotClearVisibleHistory() = runTest {
        val vm = model()
        backgroundScope.launch { vm.uiState.collect {} }
        runCurrent()
        unavailable = true
        vm.clear()
        runCurrent()
        assertEquals(listOf(entry), vm.uiState.value.data)
        assertEquals("No se pudo guardar el cambio", vm.feedback.value)
    }
}
