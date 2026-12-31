package com.callguard.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Subscribe before the first read so changes during initial loading are never lost. */
internal fun Context.policyChanges(accept: (String) -> Boolean): Flow<Unit> = callbackFlow {
    val prefs = getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || accept(key)) trySend(Unit)
    }
    prefs.registerOnSharedPreferenceChangeListener(listener)
    trySend(Unit)
    awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
}.conflate()
