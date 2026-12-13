package com.callguard

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var openActivityRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeOpenActivityRequest(intent)
        // targetSdk 35 enforces edge-to-edge on Android 15; apply safe insets in Compose.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent { CallGuardScreen(openActivityRequests) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeOpenActivityRequest(intent)
    }

    private fun consumeOpenActivityRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_ACTIVITY, false) == true) {
            openActivityRequests++
            intent.removeExtra(EXTRA_OPEN_ACTIVITY)
        }
    }

    companion object {
        const val EXTRA_OPEN_ACTIVITY = "open_blocked_history"
    }
}

@androidx.compose.runtime.Composable
private fun CallGuardScreen(openActivityRequests: Int) {
    val context = LocalContext.current
    val appVersionLabel = remember(context) {
        runCatching {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            "Versión ${packageInfo.versionName ?: "desconocida"}"
        }.getOrDefault("Versión no disponible")
    }
    val policy = remember { CallPolicy(context) }
    var selectedSection by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(CallGuardSection.PROTECTION) }
    LaunchedEffect(openActivityRequests) {
        if (openActivityRequests > 0) selectedSection = CallGuardSection.ACTIVITY
    }
    var contactsPermissionGranted by remember {
        mutableStateOf(hasContactsPermission(context))
    }
    var contactNumberCount by remember { mutableStateOf(0) }
    var contactCountRefreshKey by remember { mutableStateOf(0) }
    var roleGranted by remember { mutableStateOf(isCallScreeningRoleGranted(context)) }
    val permissionPrefs = remember {
        context.getSharedPreferences("callguard_permission_prompts", Context.MODE_PRIVATE)
    }
    var contactsPromptAttempted by remember {
        mutableStateOf(permissionPrefs.getBoolean("contacts_prompt_attempted", false))
    }
    var protectionEnabled by remember { mutableStateOf(policy.isEnabled()) }
    var pauseExpiry by remember { mutableLongStateOf(policy.pausedUntil()) }
    var blockedCount by remember { mutableStateOf(policy.blockedHistory().size) }
    var protectionStatus by remember {
        mutableStateOf(protectionStatusText(policy, roleGranted, contactsPermissionGranted))
    }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                roleGranted = isCallScreeningRoleGranted(context)
                contactsPromptAttempted = permissionPrefs.getBoolean("contacts_prompt_attempted", false)
                protectionEnabled = policy.isEnabled()
                pauseExpiry = policy.pausedUntil()
                contactsPermissionGranted = hasContactsPermission(context)
                contactCountRefreshKey++
                blockedCount = policy.blockedHistory().size
                protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        val policyPreferences = context.getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)
        val policyListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "blocked_history") blockedCount = policy.blockedHistory().size
            protectionEnabled = policy.isEnabled()
            pauseExpiry = policy.pausedUntil()
            protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
        }
        policyPreferences.registerOnSharedPreferenceChangeListener(policyListener)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            policyPreferences.unregisterOnSharedPreferenceChangeListener(policyListener)
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        contactsPromptAttempted = true
        contactsPermissionGranted = granted
        contactCountRefreshKey++
        protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        roleGranted = isCallScreeningRoleGranted(context)
        protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
    }

    LaunchedEffect(contactsPermissionGranted, contactCountRefreshKey) {
        contactNumberCount = if (contactsPermissionGranted) {
            withContext(Dispatchers.IO) { ContactsRepository.getContactCount(context) }
        } else 0
    }

    // Refresh at minute boundaries while the screen is visible, even with no preference change.
    androidx.lifecycle.compose.LifecycleResumeEffect(policy) {
        val clock = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
                clock.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
        tick.run()
        onPauseOrDispose { clock.removeCallbacks(tick) }
    }

    LaunchedEffect(pauseExpiry) {
        val remaining = pauseExpiry - System.currentTimeMillis()
        if (remaining > 0L) delay(remaining)
        protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
    }

    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            primary = Color(0xFF97C7FF),
            onPrimary = Color(0xFF092E55),
            primaryContainer = Color(0xFF20416B),
            background = Color(0xFF000000),
            surface = Color(0xFF15171C),
            onBackground = Color(0xFFF1F5F9),
            onSurface = Color(0xFFF1F5F9),
            secondary = Color(0xFF7DD3FC)
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            androidx.compose.material3.Scaffold(
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFF101115), windowInsets = WindowInsets(0, 0, 0, 0)) {
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.PROTECTION,
                            onClick = { selectedSection = CallGuardSection.PROTECTION },
                            icon = { androidx.compose.material3.Icon(Icons.Rounded.Security, contentDescription = null) },
                            label = { Text("Protección") }
                        )
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.RULES,
                            onClick = { selectedSection = CallGuardSection.RULES },
                            icon = { androidx.compose.material3.Icon(Icons.Rounded.Tune, contentDescription = null) },
                            label = { Text("Reglas") }
                        )
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.ACTIVITY,
                            onClick = { selectedSection = CallGuardSection.ACTIVITY },
                            icon = { androidx.compose.material3.Icon(Icons.Rounded.History, contentDescription = null) },
                            label = { Text("Actividad") }
                        )
                    }
                }
            ) { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .verticalScroll(androidx.compose.runtime.key(selectedSection) { rememberScrollState() })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "CALLGUARD",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp
                    )
                    Text(
                        when (selectedSection) {
                            CallGuardSection.PROTECTION -> "Llamadas"
                            CallGuardSection.RULES -> "Reglas"
                            CallGuardSection.ACTIVITY -> "Actividad"
                        },
                        fontSize = 25.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (selectedSection == CallGuardSection.PROTECTION) {
                    Dashboard(
                        protectionStatus,
                        if (contactsPermissionGranted) contactNumberCount.toString() else "—",
                        blockedCount, protectionEnabled, roleGranted
                    ) { enabled ->
                        protectionEnabled = enabled
                        policy.setEnabled(enabled)
                        if (!enabled) policy.resume()
                    }
                }

                // La recuperación de permisos permanece disponible en Protección.
                val contactsPermissionRequired = policy.isEnabled() &&
                    CallDecision.requiresContactsPermission(
                        policy.allowMode(),
                        policy.blockForeignEnabled(),
                        policy.favoritesOnlyEnabled()
                    )
                val showPermissionSetup = selectedSection == CallGuardSection.PROTECTION &&
                    (!roleGranted || (!contactsPermissionGranted && contactsPermissionRequired))

                if (showPermissionSetup) {
                    Text(
                        "Permisos y sistema",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!contactsPermissionGranted && contactsPermissionRequired) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("CONTACTOS", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary)
                                    Text("Permite reconocer tus contactos", fontWeight = FontWeight.SemiBold)
                                    Button(
                                        onClick = {
                                            if (contactsPromptAttempted) {
                                                context.startActivity(android.content.Intent(
                                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    android.net.Uri.parse("package:" + context.packageName)
                                                ))
                                            } else {
                                                permissionPrefs.edit().putBoolean("contacts_prompt_attempted", true).apply()
                                                contactsPromptAttempted = true
                                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (contactsPromptAttempted) "Configurar" else "Permitir") }
                                }
                            }
                        }
                        if (!roleGranted) {
                            val manager = context.getSystemService(RoleManager::class.java)
                            val available = manager?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("FILTRO ANDROID", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary)
                                    Text(if (available) "Activa el filtro de llamadas" else "Filtro no disponible en este dispositivo", fontWeight = FontWeight.SemiBold)
                                    Button(
                                        onClick = {
                                            manager?.let {
                                                roleLauncher.launch(it.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                                            }
                                        },
                                        enabled = available,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Activar") }
                                }
                            }
                        }
                    }
                }

                CallPolicyControls(selectedSection)

                if (selectedSection == CallGuardSection.RULES) {
                Text(
                    "Datos guardados solo en este teléfono",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    fontSize = 11.sp
                )
                Text(
                    appVersionLabel,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.42f),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                }
            }
            }
        }
    }
}

private fun protectionStatusText(
    policy: CallPolicy,
    roleGranted: Boolean,
    contactsPermissionGranted: Boolean
): String = when {
    !roleGranted -> "Configuración pendiente"
    !policy.isEnabled() -> "Protección desactivada"
    policy.isPaused() -> "Protección pausada"
    policy.isScheduleEnabled() && !policy.isFilteringNow() -> "Fuera de horario"
    !contactsPermissionGranted && CallDecision.requiresContactsPermission(
        policy.allowMode(),
        policy.blockForeignEnabled(),
        policy.favoritesOnlyEnabled()
    ) -> "Protección limitada"
    policy.isFilteringNow() -> "Protección activa"
    else -> "Protección pausada"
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
