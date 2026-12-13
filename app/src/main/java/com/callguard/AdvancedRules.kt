package com.callguard

import android.content.Context
import android.os.CancellationSignal
import android.telecom.PhoneAccountHandle
import java.security.MessageDigest

internal data class Verdict(val allowed: Boolean, val reason: String, val caller: ContactsRepository.Caller? = null)

internal class AdvancedRules(context: Context) {
    private val vault = Vault.of(context)
    private val prefs = context.getSharedPreferences("callguard_policy", 0)
    fun prefixes() = vault.get("prefixes")
    fun temporary() = vault.get("temporary").filter { active(it, System.currentTimeMillis()) }
    fun replace(key: String, values: Set<String>) = vault.put(key to values)
    fun accounts() = vault.get("accounts").sorted()
    fun mode(id: String) = CallPolicy.AllowMode.entries.find { it.name == prefs.getString("line_$id", null) }
    fun setMode(id: String, mode: CallPolicy.AllowMode?) {
        prefs.edit().putString("line_$id", mode?.name).apply()
    }
    fun line(account: PhoneAccountHandle?, remember: Boolean): String? {
        val raw = account?.id?.takeIf { it.isNotBlank() } ?: return null
        val id = MessageDigest.getInstance("SHA-256").digest((account.componentName.flattenToString()+raw).toByteArray())
            .take(6).joinToString("") { "%02x".format(it) }
        if (remember) synchronized(vault) {
            if (id !in accounts() && accounts().size < 8) replace("accounts", accounts().toSet() + id)
        }
        return id
    }

    private fun burst(number: String, preview: Boolean): Boolean = synchronized(vault) {
        if (!prefs.getBoolean("anti_burst", false) || prefs.getBoolean("private_mode", false)) return false
        val now = System.currentTimeMillis()
        val events = vault.get("bursts").filter {
            val time = it.substringAfterLast('|').toLongOrNull() ?: return@filter false
            CallDecision.isTimestampWithinWindow(time, now, 180000L)
        }
        val repeated = events.any { it.substringBefore('|') == number }
        if (!preview && !repeated) replace("bursts", (events.sortedBy { it.substringAfterLast('|') }.takeLast(99) + "$number|$now").toSet())
        repeated
    }

    fun decide(ctx: Context, policy: CallPolicy, number: String?, signal: CancellationSignal,
               lineId: String?, preview: Boolean = false): Verdict {
        if (!policy.isFilteringNow()) return Verdict(true, when {
            !policy.isEnabled() -> "Protección desactivada"
            policy.isPaused() -> "Pausa temporal"
            else -> "Fuera de horario"
        })
        val mode = lineId?.let(::mode) ?: policy.allowMode()
        if (mode == CallPolicy.AllowMode.NOBODY) return Verdict(false, "Modo Nadie")
        if (number == null) return Verdict(false, "Número oculto")
        val region = policy.ownRegion
        val normalized = PhoneNumbers.toE164(number, region)
        val lists = CallGuardPreferences(ctx)
        if (lists.isBlockedNumber(number, matcher, region)) return Verdict(false, "Lista negra")
        if (normalized != null && prefixes().any { normalized.startsWith(it) }) return Verdict(false, "Prefijo bloqueado")
        if (normalized != null && temporary().any { it.substringBefore('|') == normalized }) return Verdict(true, "Permiso temporal")
        val exceptions = CallDecision.exceptionsEnabled(mode, policy.strictContacts())
        if (exceptions && lists.isAllowedNumber(number, matcher, region)) return Verdict(true, "Mi lista")
        val permission = ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val favorites = policy.favoritesOnlyEnabled() && permission
        val check = CallDecision.requiresContactsPermission(mode, policy.blockForeignEnabled(), favorites)
        val caller = if (permission && check) ContactsRepository.lookupMatch(ctx, number, signal) else null
        signal.throwIfCanceled()
        val contact = caller != null && caller.match != ContactMatch.NONE
        val favorite = caller?.match == ContactMatch.FAVORITE
        val recent = exceptions && policy.wasRecentlyCalled(number)
        val foreign = !contact && !recent && policy.blockForeignEnabled() && region != null && CountryCode.isForeign(number, region)
        val burst = !contact && normalized != null && burst(normalized, preview)
        val repeated = !burst && !foreign && (!favorites || favorite) && exceptions &&
            CallDecision.isRepeatExceptionApplicable(mode,true,true,false,contact,recent) && policy.isRepeated(number,preview)
        val allowed = !burst && CallDecision.shouldAllowWithLists(mode,true,true,false,false,
            favorites && !favorite,foreign,contact,recent,repeated)
        val why = when {
            burst -> "Llamada insistente"
            favorites && !favorite -> "No es favorito"
            foreign -> "Internacional desconocido"
            !allowed && mode == CallPolicy.AllowMode.SAVED_LIST -> "Fuera de Mi lista"
            !allowed && !permission -> "Sin acceso a contactos"
            !allowed -> "Fuera de contactos"
            repeated -> "Repetición permitida"
            recent -> "Devolución reciente"
            favorite -> "Favorito"
            else -> "Contacto"
        }
        return Verdict(allowed, why, caller)
    }

    companion object {
        private val matcher = NumberMatcher()
        fun active(entry: String, now: Long): Boolean {
            val until = entry.substringAfterLast('|').toLongOrNull() ?: return false
            return until > now && until - now in 1..86400000L
        }
    }
}
