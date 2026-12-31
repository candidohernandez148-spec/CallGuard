package com.callguard.data

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import com.callguard.CallPolicy
import com.callguard.ContactsRepository
import com.callguard.Vault
import com.callguard.domain.protection.ProtectionChange
import com.callguard.domain.protection.ProtectionRepository
import com.callguard.domain.protection.ProtectionSchedule
import com.callguard.domain.protection.ProtectionSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

internal class AndroidProtectionRepository(context: Context) : ProtectionRepository {
    private val app = context.applicationContext

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(): Flow<ProtectionSettings> = app.policyChanges { key ->
        when (key) {
            "changed_blocked_history", "changed_accounts", "changed_spam" -> true
            "latency", "errors" -> false
            else -> !key.startsWith("changed_")
        }
    }.transformLatest {
        // A profile can change at a minute boundary without writing a preference.
        while (true) {
            val now = System.currentTimeMillis()
            val state = read()
            emit(state)
            val nextMinute = now + 60_000L - now % 60_000L
            val next = if (state.pausedUntil > now) minOf(nextMinute, state.pausedUntil) else nextMinute
            delay((next - System.currentTimeMillis()).coerceAtLeast(1L))
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun contactCount() = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        val refresh = Runnable { trySend(Unit) }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(refresh)
                handler.postDelayed(refresh, 400L)
            }
        }
        val registered = runCatching {
            app.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
        }.isSuccess
        trySend(Unit)
        awaitClose {
            handler.removeCallbacks(refresh)
            if (registered) app.contentResolver.unregisterContentObserver(observer)
        }
    }.conflate().map { ContactsRepository.getContactCount(app) }.flowOn(Dispatchers.IO)

    private fun read() = with(CallPolicy(app)) {
        ProtectionSettings(
            status = screeningStatus(),
            mode = allowMode(),
            strictContacts = strictContacts(),
            repeated = repeatedAllowed(),
            allowRecent = recentCallbacksAllowed(),
            pausedUntil = if (isPaused()) pausedUntil() else 0L,
            schedule = ProtectionSchedule(isScheduleEnabled(), scheduleStart(), scheduleEnd()),
            blockForeign = blockForeignEnabled(),
            favoritesOnly = favoritesOnlyEnabled(),
            silenceBlocked = silenceBlockedEnabled(),
            notifyBlocked = notificationsEnabled(),
            contactsRequired = needsContacts(),
            blockedToday = todayBlocked(),
            region = ownRegion,
            masked = mask(),
            privateMode = privateMode(),
            photos = app.getSharedPreferences("callguard_policy", 0).getBoolean("photos", false)
        )
    }

    override fun update(change: ProtectionChange) {
        with(CallPolicy(app)) {
            when (change) {
                is ProtectionChange.Enable -> {
                    setEnabled(change.value)
                    if (!change.value) resume()
                }
                is ProtectionChange.Mode -> setAllowMode(change.value)
                is ProtectionChange.Strict -> setStrictContacts(change.value)
                is ProtectionChange.Repeated -> setRepeatedAllowed(change.value)
                is ProtectionChange.Recent -> setRecentCallbacksAllowed(change.value)
                is ProtectionChange.Pause -> pauseForMinutes(change.minutes)
                ProtectionChange.Resume -> resume()
                is ProtectionChange.Hours -> setSchedule(change.value.enabled, change.value.start, change.value.end)
                is ProtectionChange.Foreign -> setBlockForeignEnabled(change.value)
                is ProtectionChange.Favorites -> setFavoritesOnlyEnabled(change.value)
                is ProtectionChange.Silence -> setSilenceBlockedEnabled(change.value)
                is ProtectionChange.Notify -> setNotificationsEnabled(change.value)
            }
        }
    }

    override suspend fun hasPermissionFor(canonicalNumber: String) = withContext(Dispatchers.IO) {
        val vault = Vault.of(app)
        canonicalNumber in vault.get("allowed_numbers") || canonicalNumber in vault.get("emergency") ||
            AdvancedRules(app).temporary().any { it.startsWith("$canonicalNumber|") }
    }
}
