package com.callguard

import android.content.Context
import android.util.AtomicFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.callguard.presentation.CallGuardViewModel
import java.io.File
import java.util.Date
import kotlinx.coroutines.*

internal object AutomaticCopy {
    private const val LABEL = "CallGuard.local.snapshot.1"
    internal var keyProvider = { Vault.androidKey(LABEL) }
    fun file(ctx: Context) = File(ctx.noBackupFilesDir, "settings.snapshot")
    @Synchronized fun save(ctx: Context) {
        val bytes = Backup.snapshot(ctx)
        val key = keyProvider()
        val sealed = CipherBox.seal(key, LABEL, bytes)
        check(CipherBox.open(key, LABEL, sealed).contentEquals(bytes))
        val target = AtomicFile(file(ctx))
        val stream = target.startWrite()
        try {
            stream.write(sealed)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
        check(target.readFully().contentEquals(sealed))
    }
    @Synchronized fun restore(ctx: Context, damaged: Boolean) {
        val sealed = AtomicFile(file(ctx)).readFully()
        Backup.applySnapshot(ctx, CipherBox.open(keyProvider(), LABEL, sealed), damaged)
    }
    @Synchronized fun configure(ctx: Context, enable: Boolean) {
        val prefs = ctx.getSharedPreferences("callguard_policy", 0)
        if (enable) save(ctx)
        HistoryCleanup.schedule(ctx, enable || prefs.getInt("retention", 0) > 0)
        check(prefs.edit().putBoolean("automatic_copy", enable).remove("copy_failed").commit())
        if (!enable) {
            AtomicFile(file(ctx)).delete()
            check(!file(ctx).exists())
        }
    }
    @Synchronized fun runIfEnabled(ctx: Context) {
        val prefs = ctx.getSharedPreferences("callguard_policy", 0)
        if (!prefs.getBoolean("automatic_copy", false)) return
        val failed = runCatching { save(ctx) }.isFailure
        prefs.edit().putBoolean("copy_failed", failed).apply()
    }
}

@Composable
internal fun AutomaticCopyControls(vm: CallGuardViewModel, damaged: Boolean) {
    val ctx = LocalContext.current
    val prefs = ctx.getSharedPreferences("callguard_policy", 0)
    var enabled by remember { mutableStateOf(prefs.getBoolean("automatic_copy", false)) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(prefs.getBoolean("copy_failed", false)) }
    var confirm by remember { mutableStateOf(false) }
    fun perform(action: suspend () -> Unit) {
        busy = true
        scope.launch {
            error = runCatching { action() }.isFailure
            busy = false
        }
    }
    if (!damaged || AutomaticCopy.file(ctx).exists()) PolicyGroup("Copia automática local") {
        Text("Copia diaria cifrada en este teléfono. Android puede retrasarla. Se pierde al desinstalar o perder la clave.")
        if (!damaged) OutlinedButton({
            perform {
                withContext(Dispatchers.IO) { AutomaticCopy.configure(ctx, !enabled) }
                enabled = !enabled
            }
        }, enabled = !busy) { Text(if (enabled) "Desactivar y borrar copia" else "Activar copia diaria") }
        val file = AutomaticCopy.file(ctx)
        if (file.exists()) {
            Text(java.text.DateFormat.getDateTimeInstance().format(Date(file.lastModified())))
            TextButton({ confirm = true }, enabled = !busy) { Text("Recuperar copia local") }
        }
        if (error) Text("Error de copia local. Comprueba el espacio y la clave del dispositivo.")
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("¿Reemplazar reglas y listas?") },
            text = { Text(if (damaged) "Se creará una base nueva sin historial y se conservará la dañada." else "Se recuperará la última copia local.") },
            confirmButton = { Button({
                confirm = false
                perform {
                    withContext(Dispatchers.IO) { AutomaticCopy.restore(ctx, damaged) }
                    vm.reloadPreferences()
                    (ctx as? MainActivity)?.recreate()
                }
            }) { Text("Restaurar") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } })
    }
}
