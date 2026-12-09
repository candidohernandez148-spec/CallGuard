package com.callguard

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CallGuardScreen()
        }
    }
}

@androidx.compose.runtime.Composable
private fun CallGuardScreen() {
    val context = LocalContext.current
    val preferences = remember { CallGuardPreferences(context) }
    var allowedNumbers by remember { mutableStateOf(preferences.getAllowedNumbers()) }
    var numberInput by remember { mutableStateOf("") }
    var roleGranted by remember { mutableStateOf(isCallScreeningRoleGranted(context)) }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        roleGranted = isCallScreeningRoleGranted(context)
    }

    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            primary = Color(0xFF8BE0C2),
            background = Color(0xFF0B1110),
            surface = Color(0xFF151E1B),
            onBackground = Color(0xFFEAF4EF),
            onSurface = Color(0xFFEAF4EF)
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    text = "CallGuard",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Tu teléfono. Tus reglas.",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Protección de llamadas", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (roleGranted) "El permiso de filtrado está activado."
                            else "Activa CallGuard como aplicación de filtrado de llamadas."
                        )
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val manager = context.getSystemService(RoleManager::class.java)
                                    if (manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                                        roleLauncher.launch(
                                            manager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                                        )
                                    }
                                }
                            },
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !roleGranted
                        ) {
                            Text(if (roleGranted) "Protección activada" else "Activar protección")
                        }
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            Text("La activación mediante el rol del sistema requiere Android 10 o posterior.")
                        }
                    }
                }

                Text("Lista de permitidos", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Solo los números de esta lista podrán llamarte mientras CallGuard esté activo.",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                )
                OutlinedTextField(
                    value = numberInput,
                    onValueChange = { numberInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Número de teléfono") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
                Button(
                    onClick = {
                        if (preferences.addAllowedNumber(numberInput)) {
                            allowedNumbers = preferences.getAllowedNumbers()
                            numberInput = ""
                        }
                    },
                    enabled = numberInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Añadir número")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Números guardados", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(allowedNumbers.size.toString(), color = MaterialTheme.colorScheme.primary)
                }

                if (allowedNumbers.isEmpty()) {
                    Text(
                        "Todavía no hay números permitidos. Añade uno para comenzar.",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = true),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(allowedNumbers, key = { it }) { number ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(number, modifier = Modifier.weight(1f))
                                    OutlinedButton(onClick = {
                                        preferences.removeAllowedNumber(number)
                                        allowedNumbers = preferences.getAllowedNumbers()
                                    }) {
                                        Text("Quitar")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isCallScreeningRoleGranted(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}
