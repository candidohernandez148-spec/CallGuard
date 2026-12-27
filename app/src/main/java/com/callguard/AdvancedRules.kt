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
        if (remember) rememberLine(id)
        return id
    }

    fun rememberLine(id: String) = synchronized(vault) {
        val lines = vault.get("accounts")
        if (id !in lines && lines.size < 8) replace("accounts", lines + id)
    }

    private fun burst(number: String, preview: Boolean, rotating: Boolean, scope: String): String? = synchronized(vault) {
        val same = prefs.getBoolean("anti_burst", false)
        if ((!same && !rotating) || prefs.getBoolean("private_mode", false)) return null
        val now = System.currentTimeMillis()
        val events = vault.get("bursts").filter {
            val time = it.substringAfterLast('|').toLongOrNull() ?: return@filter false
            CallDecision.isTimestampWithinWindow(time, now, 180000L)
        }
        val scoped = events.filter { it.startsWith(scope) }
        val prefix = "$scope$number|"
        val repeated = scoped.any { it.startsWith(prefix) }
        if (!preview && (!repeated || rotating)) {
            val remaining = events.filterNot { it.startsWith(prefix) }
            replace("bursts", (remaining.sortedBy { it.substringAfterLast('|') }.takeLast(99) + "$prefix$now").toSet())
        }
        val others = scoped.filter {
            CallDecision.isTimestampWithinWindow(it.substringAfterLast('|').toLong(), now, 90000L)
        }.map { it.removePrefix(scope).substringBefore('|') }.toSet() - number
        when {
            rotating && others.size >= 2 -> "Ráfaga de números distintos"
            same && repeated -> "Llamada insistente"
            else -> null
        }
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
        if (lists.isBlockedNumber(number, matcher, region, normalized)) return Verdict(false, "Lista negra")
        if (normalized != null && normalized in vault.get("emergency")) return Verdict(true, "Contacto de emergencia")
        if (normalized != null && vault.get("patterns").any { NumberRule.matches(it, normalized) })
            return Verdict(false, "Patrón o rango")
        if (normalized != null && prefixes().any { normalized.startsWith(it) }) return Verdict(false, "Prefijo bloqueado")
        if (normalized != null && vault.get("temporary").any { it.startsWith("$normalized|") && active(it,System.currentTimeMillis()) }) return Verdict(true, "Permiso temporal")
        val exceptions = CallDecision.exceptionsEnabled(mode, policy.strictContacts())
        if (exceptions && lists.isAllowedNumber(number, matcher, region, normalized)) return Verdict(true, "Mi lista")
        val permission = ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val favorites = policy.favoritesOnlyEnabled()
        val check = prefs.getBoolean("anti_burst",false) || policy.rotatingProtection() || CallDecision.requiresContactsPermission(mode, policy.blockForeignEnabled(), favorites)
        val caller = if (permission && check) ContactsRepository.lookupMatch(ctx, number, signal) else null
        signal.throwIfCanceled()
        val contact = caller != null && caller.match != ContactMatch.NONE
        val favorite = caller?.match == ContactMatch.FAVORITE
        val recent = exceptions && policy.wasRecentlyCalled(number, lineId)
        val foreign = !contact && !recent && policy.blockForeignEnabled() && region != null && CountryCode.isForeign(number, region)
        val burstReason = if (!contact && normalized != null)
            burst(normalized, preview, policy.rotatingProtection() && permission, policy.scope(lineId)) else null
        val burst = burstReason != null
        val repeated = !burst && !foreign && (!favorites || favorite) && exceptions &&
            CallDecision.isRepeatExceptionApplicable(mode,true,true,false,contact,recent) && policy.isRepeated(number,preview,lineId)
        val allowed = !burst && CallDecision.shouldAllowWithLists(mode,true,true,false,false,
            favorites && !favorite,foreign,contact,recent,repeated)
        val why = when {
            burstReason != null -> burstReason
            favorites && !permission -> "Sin acceso a favoritos"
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
