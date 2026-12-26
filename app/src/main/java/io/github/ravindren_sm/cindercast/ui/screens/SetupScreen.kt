package io.github.ravindren_sm.cindercast.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.CompanionMode
import io.github.ravindren_sm.cindercast.data.CompanionServer
import io.github.ravindren_sm.cindercast.data.CompanionStatus
import io.github.ravindren_sm.cindercast.data.ConnectionTester
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.TestResult
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.ui.components.OsButton
import io.github.ravindren_sm.cindercast.ui.components.OsTextField
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private enum class SetupStep { WELCOME, PORTAL }

/**
 * First-run setup, following the prototype's wizard: a welcome step, then "Portal and MAC" with a
 * connection test that must succeed before the settings are saved.
 *
 * - Settings are validated as the user types (messages are fixed text, shown after the first test
 *   attempt) and are only ever written to the sealed [SettingsStore].
 * - Changing either field clears an earlier test result, so a saved result always matches what was tested.
 * - Back on the second step returns to the welcome step; on the first step it leaves the screen.
 * - Nothing the user types is logged or shown outside the two fields (the success message shows only
 *   the account end date and the elapsed time).
 */
@Composable
fun SetupScreen(
    store: SettingsStore,
    memory: FocusMemory,
    notice: String?,
    onSaved: (PortalSettings) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    companionPort: Int = CompanionServer.DEFAULT_PORT,
    verifyPortal: suspend (PortalSettings) -> TestResult = { ConnectionTester.run(it) },
    onCompanionServerChange: ((CompanionServer?) -> Unit)? = null,
    onRestoreBackup: (() -> Unit)? = null,
) {
    var step by remember { mutableStateOf(SetupStep.WELCOME) }
    var url by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var serial by remember { mutableStateOf("") }
    var deviceId by remember { mutableStateOf("") }
    var deviceId2 by remember { mutableStateOf("") }
    var stbType by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }
    var advancedOpen by remember { mutableStateOf(false) }
    var showProblems by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<TestResult>(TestResult.Idle) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var companionServer by remember { mutableStateOf<CompanionServer?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val validation = PortalSettings.validate(url, mac, serial, deviceId, deviceId2, stbType, signature)

    DisposableEffect(step, lifecycleOwner, companionPort) {
        if (step != SetupStep.PORTAL) {
            companionServer = null
            onCompanionServerChange?.invoke(null)
            return@DisposableEffect onDispose {}
        }
        var submitted = false
        lateinit var server: CompanionServer
        server = CompanionServer(
            mode = CompanionMode.PORTAL,
            port = companionPort,
            verifyPortal = verifyPortal,
            onPortalAccepted = { settings, result ->
                try {
                    store.save(settings)
                    submitted = true
                    scope.launch(Dispatchers.Main) {
                        url = settings.portalUrl
                        mac = settings.mac
                        serial = settings.serial
                        deviceId = settings.deviceId
                        deviceId2 = settings.deviceId2
                        stbType = settings.stbType
                        signature = settings.signature
                        showProblems = false
                        saveError = null
                        test = result
                        server.stop()
                        onSaved(settings)
                    }
                    Result.success(Unit)
                } catch (e: IOException) {
                    scope.launch(Dispatchers.Main) {
                        saveError = "Could not save the settings on this device."
                    }
                    Result.failure(e)
                }
            },
        )
        companionServer = server
        onCompanionServerChange?.invoke(server)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            server.start()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!submitted) server.start()
                Lifecycle.Event.ON_STOP -> server.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            server.stop()
            if (companionServer === server) companionServer = null
            onCompanionServerChange?.invoke(null)
        }
    }

    BackHandler(enabled = step == SetupStep.PORTAL) {
        // A Back that just closed the keyboard must not also leave this step (see FocusMemory).
        if (!memory.justFinishedEditing()) { step = SetupStep.WELCOME; test = TestResult.Idle }
    }

    // Put focus on the first control of each step once it is on screen.
    LaunchedEffect(step) {
        withFrameNanos { }
        memory.tryFocus(if (step == SetupStep.WELCOME) "setup-start" else "setup-url")
    }

    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S4),
        verticalArrangement = Arrangement.spacedBy(Spacing.S3),
    ) {
        Text("Cindercast · First-run setup", style = MaterialTheme.typography.headlineMedium, color = Tokens.TextPrimary)

        if (step == SetupStep.WELCOME) {
            Column(Modifier.widthIn(max = 1100.dp), verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                Text("Connect your Stalker or Ministra portal using your device's registered MAC address.",
                    style = MaterialTheme.typography.bodyLarge, color = Tokens.TextPrimary)
                Text("Cindercast does not bundle channels, track what you watch, or need an account. " +
                    "Your portal address and MAC stay on this device, sealed with a key held by Android.",
                    style = MaterialTheme.typography.bodyLarge, color = Tokens.TextSecondary)
                Text("You will need: the portal address from your provider (often ending in /c/ or /stalker_portal/c/) " +
                    "and the MAC address registered with your subscription.",
                    style = MaterialTheme.typography.bodyLarge, color = Tokens.TextSecondary)
                Text("Before you start, close other apps that use the same MAC (such as another IPTV player): " +
                    "a portal usually allows one active session per MAC.",
                    style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusWarning)
                notice?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusError) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                OsButton("setup-start", memory, "Configure portal", onSelect = { step = SetupStep.PORTAL }, primary = true)
                if (onRestoreBackup != null) {
                    OsButton("setup-restore", memory, "Restore from backup", onSelect = onRestoreBackup)
                }
                OsButton("setup-skip", memory, "Skip for now", onSelect = onSkip)
            }
        } else {
            Column(Modifier.widthIn(max = 1100.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                when (val cs = companionServer?.status) {
                    is CompanionStatus.Running -> Column(
                        Modifier.background(Tokens.Surface1).padding(Spacing.S2),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "Enter from your phone: open ${cs.displayUrl} in your phone browser",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Tokens.AccentPrimary,
                        )
                        Text(
                            "Pairing code: ${cs.pairingCode} · Values are verified and sealed directly on this TV.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Tokens.TextPrimary,
                        )
                    }
                    is CompanionStatus.PortBusy -> Text(
                        cs.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Tokens.StatusWarning,
                    )
                    else -> Unit
                }

                val problems = (validation as? PortalSettings.Result.Invalid)?.problems.orEmpty()
                fun problemFor(vararg kinds: PortalSettings.Problem) =
                    if (showProblems) problems.firstOrNull { it in kinds }?.message else null

                OsTextField(
                    id = "setup-url", memory = memory, value = url,
                    onValueChange = { url = it; test = TestResult.Idle; saveError = null },
                    label = "Portal address",
                    hint = "Starts with http:// or https://",
                    error = problemFor(PortalSettings.Problem.URL_EMPTY, PortalSettings.Problem.URL_BAD_SCHEME, PortalSettings.Problem.URL_NO_HOST),
                    keyboardType = KeyboardType.Uri,
                )
                OsTextField(
                    id = "setup-mac", memory = memory, value = mac,
                    onValueChange = { mac = it; test = TestResult.Idle; saveError = null },
                    label = "Registered MAC address",
                    hint = "12 hexadecimal digits, like 00:1A:79:12:34:56",
                    error = problemFor(PortalSettings.Problem.MAC_EMPTY, PortalSettings.Problem.MAC_BAD),
                    keyboardType = KeyboardType.Ascii,
                    downId = "setup-serial",
                )
                OsTextField(
                    id = "setup-serial", memory = memory, value = serial,
                    onValueChange = { serial = it; test = TestResult.Idle; saveError = null },
                    label = "Serial number (optional)",
                    hint = "Only if your provider ties the account to it, as StbEmu's profile shows",
                    error = problemFor(PortalSettings.Problem.SERIAL_BAD),
                    keyboardType = KeyboardType.Ascii,
                    downId = "setup-device-id",
                )
                OsTextField(
                    id = "setup-device-id", memory = memory, value = deviceId,
                    onValueChange = { deviceId = it; test = TestResult.Idle; saveError = null },
                    label = "Device ID (optional)",
                    hint = "Only if your provider ties the account to it, as StbEmu's profile shows",
                    error = problemFor(PortalSettings.Problem.DEVICE_ID_BAD),
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                    downId = "setup-advanced-toggle",
                )
                val hasAdvancedError = problemFor(
                    PortalSettings.Problem.DEVICE_ID2_BAD,
                    PortalSettings.Problem.STB_TYPE_BAD,
                    PortalSettings.Problem.SIGNATURE_BAD,
                ) != null
                OsButton(
                    "setup-advanced-toggle",
                    memory,
                    if (advancedOpen) "Hide advanced identity" else "Advanced identity (optional)",
                    onSelect = { advancedOpen = !advancedOpen },
                )
                if (advancedOpen || hasAdvancedError) {
                    OsTextField(
                        id = "setup-device-id2", memory = memory, value = deviceId2,
                        onValueChange = { deviceId2 = it; test = TestResult.Idle; saveError = null },
                        label = "Device ID 2 (optional)",
                        hint = "Defaults to Device ID when left blank",
                        error = problemFor(PortalSettings.Problem.DEVICE_ID2_BAD),
                        keyboardType = KeyboardType.Ascii,
                        downId = "setup-stb-type",
                    )
                    OsTextField(
                        id = "setup-stb-type", memory = memory, value = stbType,
                        onValueChange = { stbType = it; test = TestResult.Idle; saveError = null },
                        label = "STB model (optional)",
                        hint = "Defaults to MAG250 (e.g. MAG254 or MAG322)",
                        error = problemFor(PortalSettings.Problem.STB_TYPE_BAD),
                        keyboardType = KeyboardType.Ascii,
                        downId = "setup-signature",
                    )
                    OsTextField(
                        id = "setup-signature", memory = memory, value = signature,
                        onValueChange = { signature = it; test = TestResult.Idle; saveError = null },
                        label = "Signature (optional)",
                        hint = "Only if your provider requires a separate device signature",
                        error = problemFor(PortalSettings.Problem.SIGNATURE_BAD),
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                        downId = "setup-test",
                    )
                }
                (validation as? PortalSettings.Result.Valid)?.settings?.takeIf { it.isCleartext }?.let {
                    Text("This address uses plain HTTP, so traffic to it is not encrypted. Many IPTV providers work this way.",
                        style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusWarning)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                    val verified = test is TestResult.Success
                    OsButton("setup-test", memory, "Test connection", enabled = test != TestResult.Testing, primary = !verified, onSelect = {
                        showProblems = true
                        val valid = validation as? PortalSettings.Result.Valid ?: return@OsButton
                        test = TestResult.Testing
                        scope.launch { test = withContext(Dispatchers.IO) { verifyPortal(valid.settings) } }
                    })
                    OsButton("setup-save", memory, "Save and continue", enabled = verified, primary = verified, onSelect = {
                        val valid = validation as? PortalSettings.Result.Valid ?: return@OsButton
                        try { store.save(valid.settings); companionServer?.stop(); onSaved(valid.settings) }
                        catch (_: IOException) { saveError = "Could not save the settings on this device." }
                    })
                    OsButton("setup-back", memory, "Back", onSelect = { step = SetupStep.WELCOME; test = TestResult.Idle })
                }

                when (val t = test) {
                    TestResult.Idle -> Unit
                    TestResult.Testing -> Text("Testing the portal… requesting a session and checking the MAC.",
                        style = MaterialTheme.typography.bodyLarge, color = Tokens.TextSecondary)
                    is TestResult.Success -> Text(
                        "Connection verified" + (t.expiry?.let { ". Account active until $it" } ?: "") +
                            " · answered in ${t.elapsedMillis} ms.",
                        style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusSuccess)
                    is TestResult.Failure -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                        Text("Connection failed. ${t.message}",
                            style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusError)
                        t.suggestedUrl?.let { suggested ->
                            OsButton("setup-use-suggested", memory, t.suggestedLabel ?: "Use suggested address", onSelect = {
                                url = suggested
                                saveError = null
                                val next = PortalSettings.validate(suggested, mac, serial, deviceId, deviceId2, stbType, signature) as? PortalSettings.Result.Valid
                                    ?: return@OsButton
                                test = TestResult.Testing
                                scope.launch { test = withContext(Dispatchers.IO) { verifyPortal(next.settings) } }
                            })
                        }
                    }
                }
                saveError?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Tokens.StatusError) }
            }
        }
    }
}
