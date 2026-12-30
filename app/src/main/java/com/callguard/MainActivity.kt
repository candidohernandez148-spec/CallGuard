package com.callguard

import androidx.compose.ui.draw.clip
import android.Manifest
import android.hardware.biometrics.BiometricPrompt
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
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

    private val vm by viewModels<CallGuardViewModel>()
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        vm.pendingFile = it?.let { uri -> uri to false }
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        vm.pendingFile = it?.let { uri -> uri to true }
    }
    fun pickBackup(importing: Boolean) {
        vm.pendingFile = null
        if (importing) openBackup.launch(arrayOf("*/*")) else createBackup.launch("CallGuard.cgb")
    }

    private var unlocked by mutableStateOf(false)
    private var prompt: android.os.CancellationSignal? = null

    override fun onStop() {
        unlocked = false
        super.onStop()
    }

    override fun onDestroy() {
        prompt?.cancel()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun authenticate(change: Boolean? = null) {
        if (prompt != null) return
        if (getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure != true) {
            android.widget.Toast.makeText(this, "Configura un bloqueo de pantalla en Android.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val signal = android.os.CancellationSignal()
        prompt = signal
        val builder = BiometricPrompt.Builder(this).setTitle("Acceso a CallGuard")
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else builder.setDeviceCredentialAllowed(true)
        builder.build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompt = null
                if (isDestroyed || isFinishing) return
                if (change != null) vm.changeLock(change)
                unlocked = true
            }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                prompt = null
                android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        consumeOpenActivityRequest(intent)
        // targetSdk 35 enforces edge-to-edge on Android 15; apply safe insets in Compose.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            CallGuardTheme(vm.theme, vm.accent) {
                androidx.compose.runtime.SideEffect {
                    if (vm.lock || android.os.Build.VERSION.SDK_INT < 33) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (vm.lock && !unlocked) {
                    Surface(Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Button(onClick = { authenticate() }) { Text("Desbloquear CallGuard") }
                        }
                    }
                } else {
                    var attempt by remember { mutableIntStateOf(0) }
                    var ready by remember(attempt) { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(attempt) {
                        val opened = withContext(Dispatchers.IO) { runCatching {
                            Vault.of(applicationContext).get("blocked_history")
                            true
                        }.getOrDefault(false) }
                        if (opened) vm.reloadPreferences()
                        ready = opened
                    }
                    when (ready) {
                        true -> CallGuardScreen(openActivityRequests, vm) { authenticate(it) }
                        false -> Surface(Modifier.fillMaxSize()) {
                            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                                .verticalScroll(rememberScrollState()).padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("No se pudo abrir el almacenamiento cifrado. Reintenta antes de recuperar una copia.")
                                Button(onClick = { attempt++ }) { Text("Reintentar") }
                                BackupControls(vm, recoverDamaged = true)
                            }
                        }
                        null -> Surface(Modifier.fillMaxSize()) {}
                    }
                }
            }
        }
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
private fun CallGuardScreen(openActivityRequests: Int, vm: CallGuardViewModel, authenticate: (Boolean) -> Unit) {
    var settings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm.pendingFile) { if (vm.pendingFile != null) settings = true }
    androidx.activity.compose.BackHandler(enabled = settings) { settings = false }
    val context = LocalContext.current
    val appVersionLabel = remember(context) {
        runCatching {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            "Versión ${packageInfo.versionName ?: "desconocida"}"
        }.getOrDefault("Versión no disponible")
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(vm) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                vm.reloadPreferences()
                handler.postDelayed(this, 60000L - System.currentTimeMillis() % 60000L)
            }
        }
        tick.run()
        onPauseOrDispose { handler.removeCallbacks(tick) }
    }
    val policy = remember(vm.profile) { CallPolicy(context) }
    var selectedSection by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(CallGuardSection.PROTECTION) }
    LaunchedEffect(openActivityRequests) {
        if (openActivityRequests > 0) { settings = false; selectedSection = CallGuardSection.ACTIVITY }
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
    var contactsRequired by remember(policy) { mutableStateOf(policy.needsContacts()) }
    var protectionEnabled by remember { mutableStateOf(policy.isEnabled()) }
    var scheduled by remember(policy) { mutableStateOf(policy.isScheduleEnabled()) }
    var pauseExpiry by remember { mutableLongStateOf(policy.pausedUntil()) }
    var blockedCount by remember { mutableStateOf(policy.todayBlocked()) }
    var protectionStatus by remember(policy) {
        mutableStateOf(protectionStatusText(policy, roleGranted, contactsPermissionGranted))
    }

    DisposableEffect(context, policy) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                roleGranted = isCallScreeningRoleGranted(context)
                contactsPromptAttempted = permissionPrefs.getBoolean("contacts_prompt_attempted", false)
                protectionEnabled = policy.isEnabled()
                pauseExpiry = policy.pausedUntil()
                contactsPermissionGranted = hasContactsPermission(context)
                contactCountRefreshKey++
                blockedCount = policy.todayBlocked()
                protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        val policyPreferences = context.getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)
        val policyListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "changed_blocked_history") blockedCount = policy.todayBlocked()
            if (key == "changed_accounts" || key == "changed_spam") {
                contactsRequired = policy.needsContacts()
                protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
            }
            if (key?.startsWith("changed_") == true || key == "latency" || key == "errors")
                return@OnSharedPreferenceChangeListener
            protectionEnabled = policy.isEnabled()
            scheduled = policy.isScheduleEnabled()
            contactsRequired = policy.needsContacts()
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

    val navView = androidx.compose.ui.platform.LocalView.current
    fun navigate(section: CallGuardSection) {
        if (selectedSection != section) navView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        selectedSection = section
    }
    val dashboardVisible = !settings && selectedSection == CallGuardSection.PROTECTION
    if (dashboardVisible && contactsPermissionGranted) {
        LaunchedEffect(contactCountRefreshKey) {
            contactNumberCount = withContext(Dispatchers.IO) { ContactsRepository.getContactCount(context) }
        }
        androidx.lifecycle.compose.LifecycleResumeEffect(context) {
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val refresh = Runnable { contactCountRefreshKey++ }
            val observer = object : android.database.ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    handler.removeCallbacks(refresh)
                    handler.postDelayed(refresh, 400L)
                }
            }
            val registered = runCatching {
                context.contentResolver.registerContentObserver(android.provider.ContactsContract.Contacts.CONTENT_URI, true, observer)
            }.isSuccess
            onPauseOrDispose {
                handler.removeCallbacks(refresh)
                if (registered) context.contentResolver.unregisterContentObserver(observer)
            }
        }
    }

    if (dashboardVisible || settings) androidx.lifecycle.compose.LifecycleResumeEffect(policy, dashboardVisible, scheduled) {
        val clock = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
                if (dashboardVisible) blockedCount = policy.todayBlocked()
                val now = System.currentTimeMillis()
                val next = if (policy.isScheduleEnabled()) 60_000L - now % 60_000L else {
                    val zone = java.time.ZoneId.systemDefault()
                    java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now
                }
                clock.postDelayed(this, next.coerceAtLeast(1L))
            }
        }
        tick.run()
        onPauseOrDispose { clock.removeCallbacks(tick) }
    }

    LaunchedEffect(pauseExpiry, policy) {
        val remaining = pauseExpiry - System.currentTimeMillis()
        if (remaining > 0L) delay(remaining)
        protectionStatus = protectionStatusText(policy, roleGranted, contactsPermissionGranted)
    }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            androidx.compose.material3.Scaffold(
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { if (!settings)
                    NavigationBar(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(28.dp)), containerColor = MaterialTheme.colorScheme.surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.PROTECTION,
                            onClick = { navigate(CallGuardSection.PROTECTION) },
                            icon = { androidx.compose.material3.Icon(Icons.Rounded.Security, contentDescription = null) },
                            label = { Text("Protección") }
                        )
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.RULES,
                            onClick = { navigate(CallGuardSection.RULES) },
                            icon = { androidx.compose.material3.Icon(Icons.Rounded.Tune, contentDescription = null) },
                            label = { Text("Reglas") }
                        )
                        NavigationBarItem(
                            selected = selectedSection == CallGuardSection.ACTIVITY,
                            onClick = { navigate(CallGuardSection.ACTIVITY) },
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
                    .verticalScroll(androidx.compose.runtime.key(selectedSection, settings) { rememberScrollState() })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "CALLGUARD",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp
                    )
                    Text(
                        if (settings) "Ajustes" else when (selectedSection) {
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

                androidx.compose.material3.IconButton(onClick = { settings = !settings }) {
                    androidx.compose.material3.Icon(if (settings) Icons.Rounded.Close else Icons.Rounded.Settings,
                        if (settings) "Cerrar ajustes" else "Ajustes")
                }
                }

                if (dashboardVisible) {
                    ProfileSelector(vm)
                    Dashboard(
                        protectionStatus,
                        if (contactsPermissionGranted) contactNumberCount.toString() else "—",
                        blockedCount, protectionEnabled, roleGranted
                    ) { enabled ->
                        protectionEnabled = enabled
                        policy.setEnabled(enabled)
                        if (!enabled) policy.resume()
                    }
                    if (roleGranted && protectionEnabled && contactsPermissionGranted) MeetingControl()
                    SetupGuide(roleGranted, contactsPermissionGranted, contactsRequired) {
                        selectedSection = CallGuardSection.RULES
                    }
                }

                // La recuperación de permisos permanece disponible en Protección.
                val contactsPermissionRequired = contactsRequired
                val showPermissionSetup = !settings && selectedSection == CallGuardSection.PROTECTION &&
                    (!roleGranted || !contactsPermissionGranted)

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
                        if (!contactsPermissionGranted) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("CONTACTOS", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary)
                                    Text(if (contactsPermissionRequired) "Permite reconocer tus contactos" else "Opcional · Mostrar nombres en llamadas entrantes y salientes", fontWeight = FontWeight.SemiBold)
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

                if (settings) SettingsScreen(vm, protectionStatus, roleGranted, contactsPermissionGranted, contactsPermissionRequired, authenticate)
                else androidx.compose.animation.Crossfade(targetState = selectedSection, label = "Sección") {
                    androidx.compose.runtime.key(vm.profile) { CallPolicyControls(it) }
                }

                if (settings) {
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

private fun protectionStatusText(
    policy: CallPolicy,
    roleGranted: Boolean,
    contactsPermissionGranted: Boolean
): String = when {
    !roleGranted -> "Configuración pendiente"
    !policy.isEnabled() -> "Protección desactivada"
    policy.isPaused() -> "Protección pausada"
    policy.isScheduleEnabled() && !policy.isFilteringNow() -> "Fuera de horario"
    !contactsPermissionGranted && policy.needsContacts() -> "Protección limitada"
    policy.isFilteringNow() -> "Protección activa"
    else -> "Protección pausada"
}

private fun hasContactsPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private fun isCallScreeningRoleGranted(context: Context): Boolean {
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}
