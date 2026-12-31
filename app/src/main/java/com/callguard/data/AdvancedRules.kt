package com.callguard.data

import android.content.Context
import android.os.CancellationSignal
import android.telecom.PhoneAccountHandle
import com.callguard.CallGuardPreferences
import com.callguard.CallPolicy
import com.callguard.ContactsRepository
import com.callguard.CountryCode
import com.callguard.LocalRisk
import com.callguard.NumberMatcher
import com.callguard.Vault
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import com.callguard.domain.screening.ContactMatch
import com.callguard.domain.screening.EvaluateCall
import com.callguard.domain.screening.NumberRule
import com.callguard.domain.screening.ScreeningOptions
import com.callguard.domain.screening.ScreeningSession
import java.security.MessageDigest

internal data class Verdict(val allowed: Boolean, val reason: String, val caller: ContactsRepository.Caller? = null,
                            val silence: Boolean = false) {
    fun silencedBy(policy: CallPolicy) = !allowed && (silence || policy.silenceBlockedEnabled())
}

internal class AdvancedRules(
    context: Context,
    private val lookup: (Context, String, CancellationSignal) -> ContactsRepository.Caller = ContactsRepository::lookupMatch
) {
    private val vault = Vault.of(context)
    private val prefs = context.getSharedPreferences("callguard_policy", 0)
    fun prefixes() = vault.get("prefixes")
    fun temporary() = vault.get("temporary").filter { active(it, System.currentTimeMillis()) }
    fun replace(key: String, values: Set<String>) = vault.put(key to values)
    fun allowHour(number: String) = synchronized(vault) {
        require(PhoneNumbers.toE164(number) == number)
        val current = temporary()
        val until = System.currentTimeMillis() + 3600000
        if (current.none { it.startsWith("$number|") && it.substringAfterLast('|').toLong() >= until }) {
            replace("temporary", (current.filterNot { it.startsWith("$number|") } + "$number|$until").toSet())
        }
    }
    fun accounts() = vault.get("accounts").sorted()
    fun mode(id: String) = AllowMode.entries.find { it.name == prefs.getString("line_$id", null) }
    fun setMode(id: String, mode: AllowMode?) {
        prefs.edit().putString("line_$id", mode?.name).apply()
    }
    fun line(account: PhoneAccountHandle?, remember: Boolean): String? {
        val raw = account?.id?.takeIf { it.isNotBlank() } ?: return null
        val id = MessageDigest.getInstance("SHA-256").digest((account.componentName.flattenToString()+raw).toByteArray())
            .take(6).joinToString("") { "%02x".format(it) }
        if (remember) rememberLine(id)
        return id
    }

    fun rememberLine(id: String) = synchronized(vault) {
        val lines = vault.get("accounts")
        if (id !in lines && lines.size < 8) replace("accounts", lines + id)
    }

    private fun burst(number: String, preview: Boolean, rotating: Boolean, campaign: Boolean, scope: String): String? = synchronized(vault) {
        val same = prefs.getBoolean("anti_burst", false)
        if ((!same && !rotating && !campaign) || prefs.getBoolean("private_mode", false)) return null
        val now = System.currentTimeMillis()
        val events = vault.get("bursts").filter {
            val time = it.substringAfterLast('|').toLongOrNull() ?: return@filter false
            CallDecision.isTimestampWithinWindow(time, now, 180000L)
        }
        val scoped = events.filter { it.startsWith(scope) }
        val prefix = "$scope$number|"
        val repeated = scoped.any { it.startsWith(prefix) }
        if (!preview && (!repeated || rotating || campaign)) {
            val remaining = events.filterNot { it.startsWith(prefix) }
            replace("bursts", (remaining.sortedBy { it.substringAfterLast('|') }.takeLast(99) + "$prefix$now").toSet())
        }
        val others = scoped.filter {
            CallDecision.isTimestampWithinWindow(it.substringAfterLast('|').toLong(), now, 90000L)
        }.map { it.removePrefix(scope).substringBefore('|') }.toSet() - number
        when {
            campaign && LocalRisk.campaign(number, others) -> "Serie de números similares"
            rotating && others.size >= 2 -> "Ráfaga de números distintos"
            same && repeated -> "Llamada insistente"
            else -> null
        }
    }

    fun decide(
        ctx: Context, policy: CallPolicy, number: String?, signal: CancellationSignal,
        lineId: String?, preview: Boolean = false
    ): Verdict {
        val session = AndroidSession(ctx, policy, number, signal, lineId)
        val result = EvaluateCall(session, preview)
        return Verdict(result.allowed, result.reason, session.caller, result.silence)
    }

    private inner class AndroidSession(
        private val context: Context,
        private val policy: CallPolicy,
        private val raw: String?,
        private val signal: CancellationSignal,
        private val lineId: String?
    ) : ScreeningSession {
        override val status get() = policy.screeningStatus()
        override val mode get() = lineId?.let { mode(it) } ?: policy.allowMode()
        override val hasNumber get() = raw != null
        override val strictContacts get() = policy.strictContacts()

        // Sessions never cross threads. Avoid normalization and list reads on early exits.
        private val number get() = checkNotNull(raw)
        private val normalized by lazy(LazyThreadSafetyMode.NONE) { PhoneNumbers.toE164(number, policy.ownRegion) }
        private val lists by lazy(LazyThreadSafetyMode.NONE) { CallGuardPreferences(context) }
        private val campaign by lazy(LazyThreadSafetyMode.NONE) { prefs.getBoolean("campaign", false) }
        override val options get() = ScreeningOptions(
            contactsPermission = context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
            favoritesOnly = policy.favoritesOnlyEnabled(),
            blockForeign = policy.blockForeignEnabled(),
            meeting = policy.meeting(),
            trackBursts = campaign || prefs.getBoolean("anti_burst", false) || policy.rotatingProtection()
        )
        var caller: ContactsRepository.Caller? = null
            private set

        override fun blocked() = lists.isBlockedNumber(number, matcher, policy.ownRegion, normalized)
        override fun emergency() = normalized?.let { it in vault.get("emergency") } == true
        override fun blockedCountry() = normalized?.let { n ->
            val countries = vault.get("countries")
            countries.isNotEmpty() && LocalRisk.region(n) in countries
        } == true
        override fun blockedPattern() = normalized?.let { n ->
            vault.get("patterns").any { NumberRule.matches(it, n) }
        } == true
        override fun blockedPrefix() = normalized?.let { n -> prefixes().any { n.startsWith(it) } } == true
        override fun temporary() = normalized?.let { n ->
            vault.get("temporary").any { it.startsWith("$n|") && active(it, System.currentTimeMillis()) }
        } == true
        override fun allowed() = lists.isAllowedNumber(number, matcher, policy.ownRegion, normalized)
        override fun spam() = normalized?.let { it in vault.get("spam") } == true
        override fun contact(lookup: Boolean): ContactMatch {
            if (lookup) caller = this@AdvancedRules.lookup(context, number, signal)
            signal.throwIfCanceled()
            return caller?.match ?: ContactMatch.NONE
        }
        override fun recent() = policy.wasRecentlyCalled(number, lineId)
        override fun foreign() = policy.ownRegion?.let { CountryCode.isForeign(number, it) } == true
        override fun burstReason(preview: Boolean) = normalized?.let {
            burst(it, preview, policy.rotatingProtection(), campaign, policy.scope(lineId))
        }
        override fun repeated(preview: Boolean) = policy.isRepeated(number, preview, lineId)
    }

    companion object {
        private val matcher = NumberMatcher()
        fun active(entry: String, now: Long): Boolean {
            val until = entry.substringAfterLast('|').toLongOrNull() ?: return false
            return until > now && until - now in 1..86400000L
        }
    }
}
