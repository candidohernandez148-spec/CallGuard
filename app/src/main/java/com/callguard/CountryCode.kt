package com.callguard

import android.content.Context
import android.telephony.TelephonyManager
import com.callguard.domain.PhoneNumbers
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/** Offline region detection. SIM region takes priority over roaming network; unknown data fails open. */
internal object CountryCode {
    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun ownRegion(context: Context, account: android.telecom.PhoneAccountHandle? = null): String? = runCatching {
        val base = context.getSystemService(TelephonyManager::class.java)
        val telephony = account?.let { runCatching { base?.createForPhoneAccountHandle(it) }.getOrNull() } ?: base
        val simRegion = runCatching { telephony?.simCountryIso }.getOrNull()
        val networkRegion = runCatching { telephony?.networkCountryIso }.getOrNull()
        listOf(simRegion, networkRegion)
            .firstNotNullOfOrNull { raw ->
                val region = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
                    ?: return@firstNotNullOfOrNull null
                region.takeIf { phoneUtil.getCountryCodeForRegion(it) > 0 }
            }
    }.getOrNull()

    /**
     * Regions that share one national numbering plan and are dialed as domestic calls
     * (e.g. Puerto Rico is region PR in libphonenumber but is part of the US plan).
     * Regions that merely share a calling code, such as US and CA, are NOT grouped.
     */
    private val domesticGroups: List<Set<String>> = listOf(
        setOf("US", "PR", "GU", "VI", "AS", "MP"),
        setOf("GB", "JE", "GG", "IM"),
        setOf("FI", "AX"),
        setOf("NO", "SJ"),
        setOf("IT", "VA"),
        setOf("AU", "CX", "CC")
    )

    fun isSameDomesticArea(first: String, second: String): Boolean =
        first == second || domesticGroups.any { first in it && second in it }

    fun ownCallingCode(context: Context): String? =
        ownRegion(context)?.let(phoneUtil::getCountryCodeForRegion)?.takeIf { it > 0 }?.toString()

    /** libphonenumber applies the region's own IDD prefix while parsing; local numbers stay local. */
    fun isForeign(number: String, ownRegion: String): Boolean {
        val raw = number.trim()
        val region = ownRegion.trim().uppercase(Locale.ROOT)
            .takeIf { it.length == 2 && phoneUtil.getCountryCodeForRegion(it) > 0 }
            ?: return false
        if (raw.isBlank()) return false
        return runCatching {
            // parse() understands region-specific international dialing prefixes (e.g. 011 in
            // the NANP and 00 in Mexico) without relying on package-private metadata APIs.
            val parsed = phoneUtil.parse(PhoneNumbers.normalizeMexico(raw), region)
            val parsedRegion = phoneUtil.getRegionCodeForNumber(parsed)
            phoneUtil.isValidNumber(parsed) && parsedRegion != null &&
                parsedRegion != "ZZ" && !isSameDomesticArea(parsedRegion, region)
        }.getOrDefault(false)
    }
}
