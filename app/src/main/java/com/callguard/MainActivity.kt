package com.callguard

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CallGuardScreen() }
    }
}

@androidx.compose.runtime.Composable
private fun CallGuardScreen() {
    val context = LocalContext.current
    var contactsPermissionGranted by remember {
        mutableStateOf(hasContactsPermission(context))
    }
    var contactNumberCount by remember {
        mutableStateOf(
            if (contactsPermissionGranted) ContactsRepository.getPhoneNumbers(context).size else 0
        )
    }
    var roleGranted by remember { mutableStateOf(isCallScreeningRoleGranted(context)) }
    var smsPermissionGranted by remember { mutableStateOf(hasSmsPermission(context)) }
    var dndAccessGranted by remember { mutableStateOf(hasDndAccess(context)) }
    var smsEnabled by remember { mutableStateOf(SmsSilencingPreferences(context).isEnabled()) }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        contactsPermissionGranted = granted
        contactNumberCount =
            if (granted) ContactsRepository.getPhoneNumbers(context).size else 0
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        roleGranted = isCallScreeningRoleGranted(context)
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        smsPermissionGranted = granted
    }

    val dndSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        dndAccessGranted = hasDndAccess(context)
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
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    text = "CallGuard",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                CallPolicyControls()

                Text(
                    text = "Solo tus contactos pueden llamarte.",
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
                        Text("Acceso a tus contactos", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (contactsPermissionGranted) {
                                "CallGuard puede consultar tu agenda directamente en el teléfono."
                            } else {
                                "Permite el acceso para reconocer los números guardados en tu agenda."
                            }
                        )
                        Button(
                            onClick = {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            },
                            enabled = !contactsPermissionGranted,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (contactsPermissionGranted) "Acceso a contactos permitido" else "Permitir acceso a contactos")
                        }
                        if (contactsPermissionGranted) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Números detectados en tu agenda")
                                Spacer(Modifier.weight(1f))
                                Text(
                                    contactNumberCount.toString(),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    contactNumberCount = ContactsRepository.getPhoneNumbers(context).size
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Actualizar recuento")
                            }
                        }
                    }
                }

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
                            when {
                                !contactsPermissionGranted ->
                                    "Primero permite el acceso a tus contactos."
                                roleGranted ->
                                    "Protección activada. Los contactos se consultan al recibir cada llamada."
                                else ->
                                    "Activa CallGuard como aplicación de filtrado de llamadas."
                            }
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
                            enabled = contactsPermissionGranted &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !roleGranted,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (roleGranted) "Protección activada" else "Activar protección")
                        }
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            Text("La activación mediante el rol del sistema requiere Android 10 o posterior.")
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Silenciamiento de SMS", fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                !contactsPermissionGranted ->
                                    "Primero permite el acceso a tus contactos."
                                !smsPermissionGranted ->
                                    "CallGuard necesita recibir el aviso del SMS entrante para identificar al remitente. No necesita leer ni guardar el contenido del mensaje."
                                !dndAccessGranted ->
                                    "Concede acceso especial a No molestar para silenciar temporalmente las notificaciones de remitentes desconocidos."
                                smsEnabled ->
                                    "Activo. Los SMS de tus contactos mantienen sus avisos normales; los desconocidos se reciben sin interrupciones."
                                else ->
                                    "Desactivado. Los SMS seguirán llegando normalmente."
                            }
                        )
                        Button(
                            onClick = {
                                when {
                                    !contactsPermissionGranted ->
                                        contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                    !smsPermissionGranted ->
                                        smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                                    !dndAccessGranted ->
                                        dndSettingsLauncher.launch(
                                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                        )
                                    else -> {
                                        val nextEnabled = !smsEnabled
                                        SmsSilencingPreferences(context).setEnabled(nextEnabled)
                                        smsEnabled = nextEnabled
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    !contactsPermissionGranted -> "Permitir acceso a contactos"
                                    !smsPermissionGranted -> "Permitir recepción de SMS"
                                    !dndAccessGranted -> "Permitir acceso a No molestar"
                                    smsEnabled -> "Desactivar silenciamiento SMS"
                                    else -> "Activar silenciamiento SMS"
                                }
                            )
                        }
                        Text(
                            "Los SMS no se bloquean ni se borran. CallGuard no será tu aplicación SMS predeterminada. El silencio temporal puede afectar brevemente a otras notificaciones mientras Android publica el aviso del mensaje.",
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                        )
                    }
                }

                Text(
                    "Cómo funciona",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text("• Los números guardados en tus contactos pueden llamarte.")
                Text("• Los números que no estén en tu agenda se rechazan.")
                Text("• Los cambios en tus contactos se reflejan automáticamente en la siguiente llamada.")
                Text(
                    "Tu agenda permanece en el dispositivo. CallGuard no la envía a ningún servidor.",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                )
            }
        }
    }
}

private fun hasContactsPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private fun hasSmsPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        context.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

private fun hasDndAccess(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    return manager.isNotificationPolicyAccessGranted
}

private fun isCallScreeningRoleGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}