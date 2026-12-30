package com.callguard

import android.content.Context
import android.os.Build

internal object Health {
    fun warnings(ctx: Context, policy: CallPolicy): List<String> {
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        val vault = Vault.of(ctx)
        return buildList {
            if (prefs.getBoolean("storage_recovered",false)) add("Se recuperaron datos locales. Revisa tus reglas.")
            if (prefs.getBoolean("job_failed",false)) add("Android no pudo programar el mantenimiento diario.")
            if (prefs.getBoolean("storage_error",false)) add("No se pudo guardar o leer una colección.")
            if (prefs.getBoolean("system_changed",false)) add("Android cambió de versión. Comprueba los permisos y simula una llamada.")
            if (prefs.getLong("latency",0) >= 3000) add("El último filtrado se acercó al límite de espera.")
            val blocked = vault.get("blocked_numbers")
            if ((vault.get("allowed_numbers") + vault.get("emergency")).any { it in blocked })
                add("Un número permitido también está en lista negra. Se bloqueará.")
            if (policy.repeatedAllowed() && prefs.getBoolean("anti_burst",false))
                add("La protección contra insistentes prevalece sobre las repeticiones.")
            if (policy.notificationsEnabled() && !BlockedCallNotifier.canNotify(ctx))
                add("Android impide mostrar avisos de bloqueo.")
        }
    }
    fun version(ctx: Context) {
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        val sdk = Build.VERSION.SDK_INT
        val edit = prefs.edit()
        if (prefs.getInt("last_sdk",sdk) != sdk) edit.putBoolean("system_changed",true)
        edit.putInt("last_sdk",sdk).apply()
    }
}
