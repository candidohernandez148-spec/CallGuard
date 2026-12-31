package com.callguard.domain.screening

internal enum class ScreeningStatus { DISABLED, PAUSED, OUTSIDE_SCHEDULE, ACTIVE }

internal data class ScreeningOptions(
    val contactsPermission: Boolean,
    val favoritesOnly: Boolean,
    val blockForeign: Boolean,
    val meeting: Boolean,
    val trackBursts: Boolean
)

/** Data for one call. Expensive lookups are deferred until a rule needs them. */
internal interface ScreeningSession {
    val status: ScreeningStatus
    val mode: AllowMode
    val hasNumber: Boolean
    val strictContacts: Boolean
    val options: ScreeningOptions

    fun blocked(): Boolean
    fun emergency(): Boolean
    fun blockedCountry(): Boolean
    fun blockedPattern(): Boolean
    fun blockedPrefix(): Boolean
    fun temporary(): Boolean
    fun allowed(): Boolean
    fun spam(): Boolean
    fun contact(lookup: Boolean): ContactMatch
    fun recent(): Boolean
    fun foreign(): Boolean
    fun burstReason(preview: Boolean): String?
    fun repeated(preview: Boolean): Boolean
}

internal data class Decision(val allowed: Boolean, val reason: String, val silence: Boolean = false)

/** The simulator and the screening service must apply the same precedence. */
internal object EvaluateCall {
    operator fun invoke(call: ScreeningSession, preview: Boolean = false): Decision {
        when (call.status) {
            ScreeningStatus.DISABLED -> return Decision(true, "Protección desactivada")
            ScreeningStatus.PAUSED -> return Decision(true, "Pausa temporal")
            ScreeningStatus.OUTSIDE_SCHEDULE -> return Decision(true, "Fuera de horario")
            ScreeningStatus.ACTIVE -> Unit
        }
        val mode = call.mode
        if (mode == AllowMode.NOBODY) return Decision(false, "Modo Nadie")
        if (!call.hasNumber) return Decision(false, "Número oculto")
        if (call.blocked()) return Decision(false, "Lista negra")
        if (call.emergency()) return Decision(true, "Contacto de emergencia")
        if (call.blockedCountry()) return Decision(false, "País bloqueado")
        if (call.blockedPattern()) return Decision(false, "Patrón o rango")
        if (call.blockedPrefix()) return Decision(false, "Prefijo bloqueado")
        if (call.temporary()) return Decision(true, "Permiso temporal")
        val exceptions = CallDecision.exceptionsEnabled(mode, call.strictContacts)
        if (exceptions && call.allowed()) return Decision(true, "Mi lista")

        val options = call.options
        val favorites = options.favoritesOnly
        val permission = options.contactsPermission
        val listed = call.spam()
        val needsLookup = listed || options.meeting || options.trackBursts ||
            CallDecision.requiresContactsPermission(mode, options.blockForeign, favorites)
        val match = call.contact(lookup = permission && needsLookup)
        val contact = match != ContactMatch.NONE
        val favorite = match == ContactMatch.FAVORITE
        if (listed && permission && !contact) return Decision(false, "Lista local de spam")
        val recent = exceptions && call.recent()
        val foreign = !contact && !recent && options.blockForeign && call.foreign()
        // Missing permission is not evidence that the caller is unknown.
        val burst = if (permission && !contact && options.trackBursts) call.burstReason(preview) else null
        if (burst != null) return Decision(false, burst)
        if (options.meeting && permission && !contact && !foreign && !favorites) {
            return Decision(false, "Reunión", silence = true)
        }
        val repeated = !foreign && (!favorites || favorite) && exceptions &&
            CallDecision.isRepeatExceptionApplicable(
                mode, filteringNow = true, hasNumber = true, onAllowlist = false,
                inContacts = contact, recentlyCalled = recent
            ) && call.repeated(preview)
        val allowed = CallDecision.shouldAllowWithLists(
            mode, filteringNow = true, hasNumber = true, onBlocklist = false, onAllowlist = false,
            blockedByFavorites = favorites && !favorite, foreignUnknown = foreign,
            inContacts = contact, recentlyCalled = recent, repeatedCaller = repeated
        )
        val reason = when {
            favorites && !permission -> "Sin acceso a favoritos"
            favorites && !favorite -> "No es favorito"
            foreign -> "Internacional desconocido"
            !allowed && mode == AllowMode.SAVED_LIST -> "Fuera de Mi lista"
            !allowed && !permission -> "Sin acceso a contactos"
            !allowed -> "Fuera de contactos"
            repeated -> "Repetición permitida"
            recent -> "Devolución reciente"
            favorite -> "Favorito"
            else -> "Contacto"
        }
        return Decision(allowed, reason)
    }
}
