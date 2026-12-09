package com.callguard

import android.content.Context
import android.telephony.TelephonyManager
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/** Offline region detection. SIM region takes priority over roaming network; unknown data fails open. */
internal object CountryCode {
    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun ownRegion(context: Context): String? = runCatching {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val simRegion = runCatching { telephony?.simCountryIso }.getOrNull()
        val networkRegion = runCatching { telephony?.networkCountryIso }.getOrNull()
        listOf(simRegion, networkRegion)
            .firstNotNullOfOrNull { raw ->
                val region = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
                    ?: return@firstNotNullOfOrNull null
                region.takeIf { phoneUtil.getCountryCodeForRegion(it) > 0 }
            }
    }.getOrNull()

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
            val parsed = phoneUtil.parse(raw, region)
            val parsedRegion = phoneUtil.getRegionCodeForNumber(parsed)
            phoneUtil.isValidNumber(parsed) && parsedRegion != null &&
                parsedRegion != "ZZ" && parsedRegion != region
        }.getOrDefault(false)
    }
}
