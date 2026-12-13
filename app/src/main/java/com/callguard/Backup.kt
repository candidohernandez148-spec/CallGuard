package com.callguard

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*
import org.json.*
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.*

internal object Backup {
    private val flags = setOf("enabled","strict_contacts","allow_repeated","allow_recent","block_foreign",
        "favorites_only","silence_blocked","schedule_enabled","mask","private_mode","anti_burst")
    private val limits = mapOf("allow_mode" to 2,"schedule_start" to 1439,"schedule_end" to 1439)
    private val lists = listOf("allowed_numbers","blocked_numbers","prefixes")
    private fun derive(pass: String, salt: ByteArray): SecretKeySpec {
        require(pass.length >= 12)
        val spec = PBEKeySpec(pass.toCharArray(),salt,600000,256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES") }
        finally { spec.clearPassword() }
    }
    fun export(ctx: Context, pass: String): ByteArray {
        val data = JSONObject()
        val prefs = ctx.getSharedPreferences("callguard_policy",0).all
        for (key in flags + limits.keys + "theme") if (key in prefs) data.put(key,prefs[key])
        for (key in lists) data.put(key,JSONArray(Vault.of(ctx).get(key).toList()))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val bytes = data.toString().toByteArray()
        require(bytes.size < 4_000_000)
        return salt + CipherBox.seal(derive(pass,salt),"CallGuard-1",bytes)
    }
    fun restore(ctx: Context, pass: String, bytes: ByteArray) {
        require(bytes.size in 44..4_000_044)
        val data = JSONObject(String(CipherBox.open(derive(pass,bytes.copyOf(16)),"CallGuard-1",
            bytes.copyOfRange(16,bytes.size)), Charsets.UTF_8))
        val edit = ctx.getSharedPreferences("callguard_policy",0).edit()
        for (key in flags) if (data.has(key)) edit.putBoolean(key,data.getBoolean(key)) else edit.remove(key)
        for ((key,limit) in limits) if (data.has(key)) {
            val n = data.getInt(key)
            require(n in 0..limit)
            edit.putInt(key,n)
        } else edit.remove(key)
        val theme = AppTheme.valueOf(data.optString("theme","AMOLED"))
        edit.putString("theme",theme.name)
        val changes = lists.map { key ->
            val values = data.getJSONArray(key)
            require(values.length() <= 100000)
            key to (0 until values.length()).mapTo(mutableSetOf()) {
                val value = values.getString(it)
                require(if (key == "prefixes") value.matches(Regex("[+][1-9][0-9]{1,11}"))
                    else value.length <= 64 && value.count(Char::isDigit) in 7..15)
                value
            }
        }
        Vault.of(ctx).put(*changes.toTypedArray())
        check(edit.commit())
        BlockedCallNotifier.clear(ctx)
        ContactsRepository.invalidate()
    }
}

@Composable
internal fun BackupControls(vm: CallGuardViewModel) {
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
                        Backup.restore(ctx,password,bytes)
                    } else {
                        val bytes = Backup.export(ctx,password)
                        checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                    }
                }
                vm.pendingFile = null
                if (importing) {
                    val prefs = ctx.getSharedPreferences("callguard_policy",0)
                    vm.select(AppTheme.valueOf(prefs.getString("theme","AMOLED")!!))
                    (ctx as? MainActivity)?.recreate()
                    "Configuración restaurada"
                } else "Copia cifrada guardada"
            } catch (_: Exception) { "No se completó la operación. Revisa la clave y el archivo." }
            busy = false
        }
    }
    val file = vm.pendingFile
    PolicyGroup("Copia cifrada") {
        Text("Guarda reglas generales, tema y listas. No incluye historial, bloqueo de acceso, líneas ni permisos temporales.")
        if (file == null) {
            OutlinedButton({ (ctx as? MainActivity)?.pickBackup(false) },enabled = !busy) { Text("Exportar") }
            OutlinedButton({ (ctx as? MainActivity)?.pickBackup(true) },enabled = !busy) { Text("Importar") }
        } else {
            OutlinedTextField(pass,{pass = it},label = { Text("Clave de 12 caracteres o más") },
                singleLine = true,visualTransformation = PasswordVisualTransformation())
            Button({
                if (file.second) confirm = true else transfer(file.first,false)
            },enabled = !busy && pass.length >= 12) { Text(if (file.second) "Restaurar" else "Cifrar y guardar") }
            TextButton({pass = ""; vm.pendingFile = null},enabled = !busy) { Text("Cancelar") }
        }
        if (busy) LinearProgressIndicator()
        if (status.isNotEmpty()) Text(status)
    }
    if (confirm) AlertDialog(onDismissRequest = {confirm = false},title = {Text("¿Reemplazar listas y reglas generales?")},
        text = {Text("Los cambios se aplicarán al abrir una copia válida.")},
        confirmButton = {Button({confirm = false; transfer(file?.first,true)}) { Text("Reemplazar") }},
        dismissButton = {TextButton({confirm = false}) {Text("Cancelar")}})
}
