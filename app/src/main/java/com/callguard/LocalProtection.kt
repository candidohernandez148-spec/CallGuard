package com.callguard

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.*
import java.util.Locale

internal object LocalRisk {
    private val util by lazy { PhoneNumberUtil.getInstance() }
    private val names by lazy { util.supportedRegions.associateWith(::countryLabel) }
    val regions by lazy { names.keys.sortedBy(::country) }
    fun country(code: String) = names[code] ?: code
    fun region(number: String): String? = runCatching {
        util.getRegionCodeForNumber(util.parse(number, "ZZ"))?.takeIf { it in util.supportedRegions }
    }.getOrNull()
    private fun countryLabel(code: String): String {
        val flag = code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
        return flag + " " + Locale("", code).getDisplayCountry(Locale("es"))
    }
    fun parse(bytes: ByteArray): Set<String> {
        require(bytes.size <= 1_000_000)
        val rows = bytes.decodeToString(throwOnInvalidSequence = true).lineSequence().map(String::trim)
            .filter(String::isNotEmpty).map { number ->
                require(number.startsWith("+"))
                requireNotNull(PhoneNumbers.toE164(number))
            }.toSet()
        require(rows.size in 1..50000)
        return rows
    }
    fun campaign(number: String, others: Set<String>) = number.length >= 10 &&
        others.count { it.length == number.length && it != number && it.dropLast(3) == number.dropLast(3) } >= 2

    fun explanation(reason: String) = when (reason) {
        "Lista local de spam" -> "Riesgo alto · coincidencia con el archivo importado"
        "Serie de números similares" -> "Riesgo alto · tres números con la misma raíz en 90 s"
        "Llamada insistente" -> "Riesgo medio · repetición en 3 minutos"
        "Ráfaga de números distintos" -> "Riesgo medio · varios desconocidos en 90 s"
        else -> null
    }
}

@Composable
internal fun MeetingControl() {
    val prefs = LocalContext.current.getSharedPreferences("callguard_policy", 0)
    var until by remember { mutableLongStateOf(prefs.getLong("meeting", 0)) }
    LaunchedEffect(until) {
        if (until > 0) {
            delay((until - System.currentTimeMillis()).coerceIn(0, 3600000))
            until = 0
        }
    }
    val active = until > System.currentTimeMillis()
    TextButton({
        until = if (active) 0 else System.currentTimeMillis() + 3600000
        prefs.edit().putLong("meeting", until).apply()
    }) { Text(if (active) "Finalizar reunión" else "Reunión · silenciar desconocidos 1 h") }
}

internal fun previewContacts(ctx: Context, matches: (String) -> Boolean): List<String> {
    val region = CountryCode.ownRegion(ctx)
    val found = mutableSetOf<String>()
    checkNotNull(ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), null, null, null)).use {
        while (it.moveToNext()) {
            val n = PhoneNumbers.toE164(it.getString(0) ?: continue, region) ?: continue
            if (matches(n)) found.add(n)
        }
    }
    return found.toList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalProtection() {
    val ctx = LocalContext.current
    val policy = remember { CallPolicy(ctx) }
    val vault = remember { Vault.of(ctx) }
    val prefs = ctx.getSharedPreferences("callguard_policy", 0)
    var campaign by remember { mutableStateOf(prefs.getBoolean("campaign", false)) }
    var countries by remember { mutableStateOf(vault.get("countries")) }
    var spam by remember { mutableIntStateOf(vault.get("spam").size) }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Set<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> String) {
        busy = true
        message = ""
        scope.launch {
            try { message = action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "No se pudo completar. Revisa el archivo, permisos y almacenamiento." }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            val rows = withContext(Dispatchers.IO) {
                checkNotNull(ctx.contentResolver.openInputStream(uri)).use {
                    val buffer = ByteArray(1000001)
                    var size = 0
                    while (size < buffer.size) {
                        val count = it.read(buffer, size, buffer.size - size)
                        if (count <= 0) break
                        size += count
                    }
                    LocalRisk.parse(buffer.copyOf(size))
                }
            }
            pending = rows
            ""
        }
    }
    pending?.let { rows ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("¿Reemplazar la lista local?") },
            text = { Text("Quedarán ${rows.size} números. Se aplica a desconocidos con acceso a contactos.") },
            confirmButton = { Button({
                pending = null
                perform {
                    withContext(Dispatchers.IO) { vault.put("spam" to rows) }
                    spam = rows.size
                    "Lista actualizada"
                }
            }) { Text("Confirmar") } }, dismissButton = { TextButton({ pending = null }) { Text("Cancelar") } })
    }
    Fold("Protección local y países") {
        FilterChip(campaign, {
            campaign = !campaign
            prefs.edit().putBoolean("campaign", campaign).apply()
        }, label = { Text("Detectar series similares") })
        Text("Desde el tercer desconocido en 90 s si solo cambian los últimos tres dígitos. Requiere contactos e historial activo.")
        Text("Lista de spam · $spam números. TXT de hasta 1 MB, un número internacional con + por línea. Máximo 50 000.")
        Row {
            Button({ picker.launch(arrayOf("text/plain")) }, enabled = !busy) { Text("Importar TXT") }
            TextButton({ pending = emptySet() }, enabled = !busy && spam > 0) { Text("Vaciar") }
        }
        Text("País del número, no ubicación física. El bloqueo por país afecta también a contactos, salvo emergencias. Tiene prioridad sobre permisos temporales.")
        var pendingCountry by remember { mutableStateOf<String?>(null) }
        fun storeCountries(next: Set<String>) {
            perform {
                withContext(Dispatchers.IO) { vault.put("countries" to next) }
                countries = next
                "Países bloqueados · ${next.size}"
            }
        }
        pendingCountry?.let { code ->
            RulePreview(LocalRisk.country(code), { LocalRisk.region(it) == code }, { pendingCountry = null }) {
                storeCountries(countries + code)
            }
        }
        var search by remember { mutableStateOf("") }
        OutlinedTextField(search, { search = it }, label = { Text("Buscar país o código ISO") })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val options = LocalRisk.regions.filter { it.contains(search,true) || LocalRisk.country(it).contains(search,true) }
            (countries + options.take(6)).forEach { code ->
                FilterChip(code in countries, {
                    if (code in countries) storeCountries(countries - code) else pendingCountry = code
                }, enabled = !busy, label = { Text(LocalRisk.country(code)) })
            }
        }
        OutlinedButton({
            perform {
                withContext(Dispatchers.IO) {
                    val prefixes = vault.get("prefixes")
                    val patterns = vault.get("patterns")
                    val blocked = vault.get("blocked_numbers")
                    val emergency = vault.get("emergency")
                    fun matches(n: String) = n in blocked || (n !in emergency &&
                        (LocalRisk.region(n) in countries || prefixes.any { n.startsWith(it) } || patterns.any { NumberRule.matches(it,n) }))
                    val conflicts = (vault.get("allowed_numbers") + emergency).count { matches(it) }
                    val numbers = previewContacts(ctx, ::matches)
                    "Conflictos con permitidos o emergencias · $conflicts\nContactos afectados por lista negra, países, prefijos o patrones · ${numbers.size}\n" +
                        numbers.take(20).joinToString("\n") { it.masked(policy.mask()) }
                }
            }
        }, enabled = !busy) { Text("Revisar reglas y contactos") }
        if (busy) LinearProgressIndicator()
        if (message.isNotBlank()) Text(message)
    }
}
