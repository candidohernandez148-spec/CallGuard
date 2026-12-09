package com.callguard

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
    val policy = remember { CallPolicy(context) }
    var contactsPermissionGranted by remember {
        mutableStateOf(hasContactsPermission(context))
    }
    var contactNumberCount by remember {
        mutableStateOf(
            if (contactsPermissionGranted) ContactsRepository.getPhoneNumbers(context).size else 0
        )
    }
    var roleGranted by remember { mutableStateOf(isCallScreeningRoleGranted(context)) }
    var blockedCount by remember { mutableStateOf(policy.blockedHistory().size) }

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

    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            primary = Color(0xFFA5B4FC),
            onPrimary = Color(0xFF1E1B4B),
            primaryContainer = Color(0xFF3730A3),
            background = Color(0xFF0B1020),
            surface = Color(0xFF161C2E),
            onBackground = Color(0xFFF1F5F9),
            onSurface = Color(0xFFF1F5F9),
            secondary = Color(0xFF7DD3FC)
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "CALLGUARD",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                    Text(
                        "Tu teléfono, bajo control",
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "Decide quién puede interrumpirte.",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.68f)
                    )
                }

                // Tarjeta de estado inspirada en la jerarquía visual de BlockCall.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF3730A3),
                                    Color(0xFF312E81),
                                    Color(0xFF172554)
                                )
                            )
                        )
                        .padding(22.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (roleGranted) "● SERVICIO AUTORIZADO" else "○ CONFIGURACIÓN PENDIENTE",
                                color = Color(0xFFE0E7FF),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.weight(1f))
                            Text("◆", color = Color(0xFFA5B4FC), fontSize = 22.sp)
                        }
                        Text(
                            if (roleGranted) "Filtro de llamadas listo" else "Activa la protección",
                            color = Color.White,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (roleGranted) {
                                "Android ha concedido a CallGuard el rol para evaluar las llamadas entrantes."
                            } else {
                                "Concede a CallGuard el rol de filtrado para que Android pueda aplicar tus reglas."
                            },
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    contactNumberCount.toString(),
                                    color = Color.White,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("Números en contactos", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    blockedCount.toString(),
                                    color = Color.White,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("Eventos en historial", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
                            }
                        }
                    }
                }

                Text(
                    "Reglas de llamadas",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                CallPolicyControls()

                Text(
                    "Permisos y sistema",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Acceso a tus contactos", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (contactsPermissionGranted) {
                                "La agenda se consulta localmente en este teléfono."
                            } else {
                                "Opcional. Necesario únicamente para usar el modo Contactos."
                            },
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                        )
                        Button(
                            onClick = {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            },
                            enabled = !contactsPermissionGranted,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (contactsPermissionGranted) "Acceso permitido" else "Permitir acceso a contactos")
                        }
                        if (contactsPermissionGranted) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Números detectados", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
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
                                    blockedCount = policy.blockedHistory().size
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Actualizar datos")
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Rol de filtrado de llamadas", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (roleGranted) {
                                "CallGuard está seleccionado por Android como servicio de filtrado."
                            } else {
                                "Android debe autorizar a CallGuard para evaluar las llamadas entrantes."
                            },
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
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
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !roleGranted,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (roleGranted) "Rol concedido" else "Conceder rol de filtrado")
                        }
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            Text("El rol de filtrado requiere Android 10 o posterior.")
                        }
                        if (!contactsPermissionGranted) {
                            Text(
                                "Sin permiso de contactos, el modo Contactos deja pasar las llamadas por seguridad. Puedes usar Mi lista o Nadie.",
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                Text(
                    "Privacidad local",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "Tus contactos, reglas e historial permanecen en el dispositivo. CallGuard no necesita una cuenta ni envía tu agenda a un servidor.",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.68f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
        }
    }
}

private fun hasContactsPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private fun isCallScreeningRoleGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}
