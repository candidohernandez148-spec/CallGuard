package com.callguard

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callguard.domain.protection.ProtectionChange
import com.callguard.presentation.CallGuardViewModel
import com.callguard.presentation.HistoryViewModel
import com.callguard.presentation.ProtectionViewModel
import com.callguard.presentation.statusText

class MainActivity : ComponentActivity() {
    private var openActivityRequests by mutableIntStateOf(0)

    private val factory by lazy { callGuardFactory(application) }
    private val protection by viewModels<ProtectionViewModel> { factory }
    private val history by viewModels<HistoryViewModel> { factory }
    private val vm by viewModels<CallGuardViewModel> { factory }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        vm.selectFile(it?.toString())
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        vm.selectFile(it?.toString(), importing = true)
    }
    fun pickBackup(importing: Boolean) {
        vm.selectFile(null)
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
            val appearance by vm.uiState.collectAsStateWithLifecycle()
            CallGuardTheme(appearance.theme, appearance.accent) {
                androidx.compose.runtime.SideEffect {
                    if (appearance.lock || android.os.Build.VERSION.SDK_INT < 33) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (appearance.lock && !unlocked) {
                    Surface(Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Button(onClick = { authenticate() }) { Text("Desbloquear CallGuard") }
                        }
                    }
                } else {
                    var attempt by remember { mutableIntStateOf(0) }
                    var ready by remember(attempt) { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(attempt) {
                        ready = vm.openStorage()
                    }
                    when (ready) {
                        true -> CallGuardScreen(openActivityRequests, vm, protection, history) { authenticate(it) }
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
private fun CallGuardScreen(
    openActivityRequests: Int,
    vm: CallGuardViewModel,
    protection: ProtectionViewModel,
    history: HistoryViewModel,
    authenticate: (Boolean) -> Unit
) {
    val screen by protection.uiState.collectAsStateWithLifecycle()
    val state = screen.data
    if (state == null) {
        Surface(Modifier.fillMaxSize()) { LoadingContent(screen.failed, protection::retry) }
        return
    }
    var settings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val pendingFile by vm.pendingFile.collectAsStateWithLifecycle()
    val preferences by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(pendingFile) { if (pendingFile != null) settings = true }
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
    var selectedSection by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(CallGuardSection.PROTECTION) }
    LaunchedEffect(openActivityRequests) {
        if (openActivityRequests > 0) { settings = false; selectedSection = CallGuardSection.ACTIVITY }
    }
    var contactsPermissionGranted by remember {
        mutableStateOf(hasContactsPermission(context))
    }
    var roleGranted by remember { mutableStateOf(isCallScreeningRoleGranted(context)) }
    val permissionPrefs = remember {
        context.getSharedPreferences("callguard_permission_prompts", Context.MODE_PRIVATE)
    }
    var contactsPromptAttempted by remember {
        mutableStateOf(permissionPrefs.getBoolean("contacts_prompt_attempted", false))
    }
    val contactsRequired = state.contactsRequired
    val protectionEnabled = state.enabled
    val protectionStatus = state.statusText(roleGranted, contactsPermissionGranted)

    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        roleGranted = isCallScreeningRoleGranted(context)
        contactsPromptAttempted = permissionPrefs.getBoolean("contacts_prompt_attempted", false)
        contactsPermissionGranted = hasContactsPermission(context)
        onPauseOrDispose {}
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        contactsPromptAttempted = true
        contactsPermissionGranted = granted
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        roleGranted = isCallScreeningRoleGranted(context)
    }

    val navView = androidx.compose.ui.platform.LocalView.current
    fun navigate(section: CallGuardSection) {
        if (selectedSection != section) navView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        selectedSection = section
    }
    val dashboardVisible = !settings && selectedSection == CallGuardSection.PROTECTION
    val contactCount = if (dashboardVisible && contactsPermissionGranted) {
        val count by protection.contactCount.collectAsStateWithLifecycle(
            minActiveState = androidx.lifecycle.Lifecycle.State.RESUMED
        )
        count.toString()
    } else "—"

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        androidx.compose.material3.Scaffold(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!settings) {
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
                    Text(
                        if (settings) "Ajustes" else when (selectedSection) {
                            CallGuardSection.PROTECTION -> "CallGuard"
                            CallGuardSection.RULES -> "Reglas"
                            CallGuardSection.ACTIVITY -> "Actividad"
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    androidx.compose.material3.IconButton(onClick = { settings = !settings }) {
                        androidx.compose.material3.Icon(if (settings) Icons.Rounded.Close else Icons.Rounded.Settings,
                            if (settings) "Cerrar ajustes" else "Ajustes")
                    }
                }

                if (dashboardVisible) {
                    ProfileSelector(vm)
                    Dashboard(
                        protectionStatus,
                        contactCount,
                        state.blockedToday, protectionEnabled, roleGranted
                    ) { enabled ->
                        protection.update(ProtectionChange.Enable(enabled))
                    }
                    if (roleGranted && protectionEnabled && contactsPermissionGranted) MeetingControl()
                    val manager = remember(context) { context.getSystemService(RoleManager::class.java) }
                    SetupGuide(
                        role = roleGranted,
                        roleAvailable = roleGranted || manager?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true,
                        contacts = contactsPermissionGranted,
                        required = contactsRequired,
                        openSettings = contactsPromptAttempted,
                        onActivate = {
                            manager?.let { roleLauncher.launch(it.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)) }
                        },
                        onContacts = {
                            if (contactsPromptAttempted) {
                                context.startActivity(Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName)
                                ))
                            } else {
                                permissionPrefs.edit().putBoolean("contacts_prompt_attempted", true).apply()
                                contactsPromptAttempted = true
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        },
                        onRules = { navigate(CallGuardSection.RULES) }
                    )
                }

                if (settings) SettingsScreen(vm, protectionStatus, roleGranted, contactsPermissionGranted, contactsRequired, authenticate)
                else androidx.compose.animation.Crossfade(targetState = selectedSection, label = "Sección") {
                    androidx.compose.runtime.key(preferences.profile) { CallPolicyControls(it, state, protection, history) }
                }

                if (settings) {
                    Text(appVersionLabel, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 12.dp))
                }
            }
        }
    }
}

private fun hasContactsPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private fun isCallScreeningRoleGranted(context: Context): Boolean {
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}
