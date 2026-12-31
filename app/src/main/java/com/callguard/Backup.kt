package com.callguard

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callguard.data.profiles
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.screening.NumberRule
import com.callguard.domain.settings.AppTheme
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.WindowRule
import com.callguard.presentation.CallGuardViewModel
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.*
import kotlinx.coroutines.*
import org.json.*

internal object Backup {
    private fun flags(profiles: List<Profile>) = setOf("enabled","mask","private_mode","anti_burst","campaign") + profiles.flatMap { profile ->
        listOf("strict_contacts","allow_repeated","allow_recent","block_foreign","favorites_only",
            "silence_blocked","schedule_enabled","rotating").map { profile.prefix + it }
    }
    private fun limits(profiles: List<Profile>) = mapOf("accent" to 3) + profiles.flatMap { profile ->
        listOf("allow_mode" to 2,"schedule_start" to 1439,"schedule_end" to 1439).map { profile.prefix + it.first to it.second }
    }
    private val strings = setOf("theme", "profile", "custom_profiles", "windows")
    private fun profiles(raw: String) = Profile.entries + raw.lines().filter(String::isNotEmpty).map {
        require(it.startsWith("custom_"))
        Profile.valueOf(it)
    }
    private val lists = listOf("allowed_numbers","blocked_numbers","prefixes","patterns","emergency","spam","countries")
    private fun derive(pass: String, salt: ByteArray): SecretKeySpec {
        require(pass.length >= 12)
        val spec = PBEKeySpec(pass.toCharArray(),salt,600000,256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES") }
        finally { spec.clearPassword() }
    }
    internal fun snapshot(ctx: Context): ByteArray {
        val data = JSONObject()
        val vault = Vault.of(ctx)
        synchronized(vault) {
            val prefs = ctx.getSharedPreferences("callguard_policy",0).all
            val all = profiles(prefs["custom_profiles"] as? String ?: "")
            for (key in flags(all) + limits(all).keys + strings) if (key in prefs) data.put(key,prefs[key])
            for (key in lists) data.put(key,JSONArray(vault.get(key).toList()))
        }
        val bytes = data.toString().toByteArray()
        require(bytes.size < 4_000_000)
        return bytes
    }
    fun export(ctx: Context, pass: String): ByteArray {
        val bytes = snapshot(ctx)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = derive(pass,salt)
        val encrypted = CipherBox.seal(key,"CallGuard-1",bytes)
        check(CipherBox.open(key,"CallGuard-1",encrypted).contentEquals(bytes))
        return salt + encrypted
    }
    fun restore(ctx: Context, pass: String, bytes: ByteArray, recoverDamaged: Boolean = false) {
        require(bytes.size in 44..4_000_044)
        applySnapshot(ctx, CipherBox.open(derive(pass,bytes.copyOf(16)),"CallGuard-1",
            bytes.copyOfRange(16,bytes.size)), recoverDamaged)
    }
    internal fun applySnapshot(ctx: Context, decoded: ByteArray, recoverDamaged: Boolean) {
        val data = JSONObject(String(decoded, Charsets.UTF_8))
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        val edit = prefs.edit()
        val custom = data.optString("custom_profiles", "")
        val next = profiles(custom)
        require(Profile.valueOf(data.optString("profile", "HOME")) in next)
        val windows = data.optString("windows", "")
        windows.lines().filter(String::isNotEmpty).forEach {
            require(Profile.valueOf(WindowRule.parse(it).target) in next)
        }
        edit.putString("custom_profiles", custom).putString("windows", windows)
        val all = (prefs.profiles() + next).distinct()
        val flags = flags(all)
        val limits = limits(all)
        for (key in flags) if (data.has(key)) edit.putBoolean(key,data.getBoolean(key)) else edit.remove(key)
        for ((key,limit) in limits) if (data.has(key)) {
            val n = data.getInt(key)
            require(n in 0..limit)
            edit.putInt(key,n)
        } else edit.remove(key)
        val theme = AppTheme.valueOf(data.optString("theme","AMOLED"))
        edit.putString("theme",theme.name)
        edit.putString("profile", Profile.valueOf(data.optString("profile","HOME")).name)
        val changes = lists.filter { it !in listOf("patterns","emergency") || data.has(it) }.map { key ->
            if (key in listOf("spam","countries") && !data.has(key)) return@map key to emptySet<String>()
            val values = data.getJSONArray(key)
            require(values.length() <= 100000)
            key to (0 until values.length()).mapTo(mutableSetOf()) {
                val value = values.getString(it)
                require(if (key == "patterns") NumberRule.valid(value)
                    else if (key == "countries") value in LocalRisk.regions
                    else if (key == "emergency" || key == "spam") PhoneNumbers.toE164(value) == value
                    else if (key == "prefixes") value.matches(Regex("[+][1-9][0-9]{1,11}"))
                    else value.length <= 64 && value.count(Char::isDigit) in 7..15)
                value
            }
        }
        if (recoverDamaged) {
            Vault.recoverIntoNewDatabase(ctx, changes, edit)
        } else {
            applyImport(ctx, Vault.of(ctx), edit, prefs, changes)
        }
        BlockedCallNotifier.clear(ctx)
        ContactsRepository.invalidate()
        GuardWidget.refresh(ctx)
    }

    private fun applyImport(ctx: Context, vault: Vault,
                            edit: android.content.SharedPreferences.Editor,
                            prefs: android.content.SharedPreferences,
                            changes: List<Pair<String, Set<String>>>) {
        synchronized(vault) {
            // The SQLite marker and restored collections commit together. An interrupted
            // import with no matching marker must roll preferences back on next open.
            val token = java.util.UUID.randomUUID().toString()
            val previous = JSONObject()
            val old = prefs.all
            val all = prefs.profiles()
            for (key in flags(all) + limits(all).keys + strings) if (key in old) previous.put(key, old[key])
            check(prefs.edit().putString("restore_pending",token).putString("restore_before",previous.toString()).commit())
            try {
                vault.commitSets(changes + ("restore_marker" to setOf(token))) { check(edit.commit()) }
            } finally {
                recover(ctx,vault)
            }
        }
    }

    fun recover(ctx: Context, vault: Vault) {
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        val token = prefs.getString("restore_pending",null) ?: return
        val edit = prefs.edit()
        if (token !in vault.get("restore_marker")) {
            val old = JSONObject(checkNotNull(prefs.getString("restore_before",null)))
            val all = (prefs.profiles() + profiles(old.optString("custom_profiles", ""))).distinct()
            val flags = flags(all)
            val limits = limits(all)
            for (key in flags + limits.keys + strings) {
                when {
                    !old.has(key) -> edit.remove(key)
                    key in flags -> edit.putBoolean(key,old.getBoolean(key))
                    key in limits -> edit.putInt(key,old.getInt(key))
                    else -> edit.putString(key,old.getString(key))
                }
            }
        }
        check(edit.remove("restore_pending").remove("restore_before").commit())
    }
}

@Composable
internal fun BackupControls(vm: CallGuardViewModel, recoverDamaged: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    fun transfer(uri: android.net.Uri?, importing: Boolean) {
        if (uri == null) return
        val password = pass
        pass = ""
        busy = true
        scope.launch {
            status = try {
                withContext(Dispatchers.IO) {
                    if (importing) {
                        val bytes = checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                            val result = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            while (true) {
                                val count = input.read(buf)
                                if (count < 0) break
                                require(result.size() + count <= 4_000_044)
                                result.write(buf,0,count)
                            }
                            result.toByteArray()
                        }
                        Backup.restore(ctx,password,bytes,recoverDamaged)
                    } else {
                        val bytes = Backup.export(ctx,password)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                        checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                            val chunk = ByteArray(8192)
                            var position = 0
                            while (position < bytes.size) {
                                val n = input.read(chunk)
                                check(n > 0 && position + n <= bytes.size)
                                for (i in 0 until n) check(chunk[i] == bytes[position+i])
                                position += n
                            }
                            check(input.read() == -1)
                        }
                    }
                }
                vm.selectFile(null)
                if (importing) {
                    vm.reloadPreferences()
                    (ctx as? MainActivity)?.recreate()
                    "Configuración restaurada"
                } else "Copia cifrada guardada"
            } catch (_: Exception) { "No se completó la operación. Revisa la clave y el archivo." }
            busy = false
        }
    }
    val pendingFile by vm.pendingFile.collectAsStateWithLifecycle()
    val file = pendingFile?.takeIf { !recoverDamaged || it.importing }
    AutomaticCopyControls(vm, recoverDamaged)
    PolicyGroup("Copia cifrada") {
        Text("Guarda reglas generales, tema y listas. No incluye historial, bloqueo de acceso, líneas ni permisos temporales.")
        if (file == null) {
            if (!recoverDamaged) OutlinedButton({ (ctx as? MainActivity)?.pickBackup(false) },enabled = !busy) { Text("Exportar") }
            OutlinedButton({ (ctx as? MainActivity)?.pickBackup(true) },enabled = !busy) { Text("Importar") }
        } else {
            OutlinedTextField(pass,{pass = it},label = { Text("Clave de 12 caracteres o más") },
                singleLine = true,visualTransformation = PasswordVisualTransformation())
            Button({
                if (file.importing) confirm = true else transfer(android.net.Uri.parse(file.uri), false)
            },enabled = !busy && pass.length >= 12) { Text(if (file.importing) "Restaurar" else "Cifrar y guardar") }
            TextButton({pass = ""; vm.selectFile(null)},enabled = !busy) { Text("Cancelar") }
        }
        if (busy) LinearProgressIndicator()
        if (status.isNotEmpty()) Text(status)
    }
    if (confirm) AlertDialog(onDismissRequest = {confirm = false},title = {Text("¿Reemplazar listas y reglas generales?")},
        text = {Text(if (recoverDamaged)
            "Se verificará la copia y se abrirá una base nueva. La base anterior se conservará aparte. No se recuperarán el historial, las líneas ni los permisos temporales."
            else "Los cambios se aplicarán al abrir una copia válida.")},
        confirmButton = {Button({confirm = false; transfer(file?.uri?.let(android.net.Uri::parse), true)}) { Text("Reemplazar") }},
        dismissButton = {TextButton({confirm = false}) {Text("Cancelar")}})
}
