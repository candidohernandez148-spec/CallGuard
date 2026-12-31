package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callguard.domain.PhoneNumbers
import com.callguard.presentation.NumberListModel
import com.callguard.presentation.NumberListUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class NumberListState(
    private val scope: CoroutineScope,
    private val model: NumberListModel,
    private val state: State<NumberListUiState>
) {
    val rows get() = state.value.numbers?.rows.orEmpty()
    val index get() = state.value.numbers?.index.orEmpty()
    val busy get() = state.value.busy
    val loaded get() = state.value.numbers != null
    val error get() = state.value.error

    fun change(value: String, add: Boolean, success: () -> Unit = {}) {
        scope.launch { if (model.change(value, add)) success() }
    }
}

@Composable
internal fun rememberNumberList(model: NumberListModel): NumberListState {
    val scope = rememberCoroutineScope()
    val state = model.uiState.collectAsStateWithLifecycle()
    return remember(model, scope, state) { NumberListState(scope, model, state) }
}

@Composable
internal fun NumberPage(state: NumberListState, masked: Boolean) {
    var page by remember { mutableIntStateOf(0) }
    val last = (state.rows.size - 1).coerceAtLeast(0) / 20
    val current = page.coerceAtMost(last)
    val start = current * 20
    for (value in state.rows.subList(start, minOf(start + 20, state.rows.size))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PhoneNumbers.displayFormat(value).masked(masked),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { state.change(value, false) }, enabled = !state.busy) { Text("Quitar") }
        }
    }
    if (last > 0) {
        Text("Página ${current + 1} de ${last + 1}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { page = current - 1 }, enabled = current > 0) { Text("Anterior") }
            TextButton(onClick = { page = current + 1 }, enabled = current < last) { Text("Siguiente") }
        }
    }
}
