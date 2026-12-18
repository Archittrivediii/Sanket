package org.sanket.app

import org.sanket.app.ui.Readiness
import org.sanket.app.ui.ReadyScreen
import org.sanket.app.ui.ReadyActions
import androidx.compose.runtime.mutableIntStateOf
import android.os.PowerManager
import android.content.pm.PackageManager
import android.annotation.SuppressLint
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.sanket.app.location.LastPosition
import org.sanket.app.relay.RelayService
import org.sanket.app.relay.carrying
import org.sanket.app.relay.requests
import org.sanket.app.trust.nowMinutes
import org.sanket.app.ui.CodeScreen
import org.sanket.app.ui.ConfirmScreen
import org.sanket.app.ui.HomeScreen
import org.sanket.app.ui.Radio
import org.sanket.app.ui.RadioNotice
import org.sanket.app.ui.RequestsScreen
import org.sanket.app.ui.SanketTheme
import org.sanket.app.ui.ScanScreen
import org.sanket.app.ui.SetupScreen
import org.sanket.app.ui.SpeakScreen
import org.sanket.app.ui.StatusScreen
import org.sanket.app.ui.TypeScreen
import org.sanket.mesh.BleTransport

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    /** Android stops showing the question after it has been refused twice, so only its settings screen is left. */
    private var mustUseSettings by mutableStateOf(false)
    private var allowed by mutableStateOf(false)

    private val ask = registerForActivityResult(RequestMultiplePermissions()) { answers ->
        mustUseSettings = BleTransport.PERMISSIONS.any {
            answers[it] == false && !shouldShowRequestPermissionRationale(it)
        }
        startRelay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { SanketTheme { Screens() } }
    }

    override fun onResume() {
        super.onResume()
        startRelay()
        model.position.refresh()
        permissionTick++
    }

    private fun startRelay() {
        allowed = BleTransport.isAllowed(this)
        RelayService.start(this)
    }

    @Composable
    private fun Screens() {
        val status by model.node.status.collectAsState()
        val saved by model.saved.collectAsState()
        val trust by model.trust.state.collectAsState()
        val now by produceState(System.currentTimeMillis(), saved) {
            while (true) {
                value = System.currentTimeMillis()
                delay(5_000)
            }
        }
        val minutes = remember(now) { nowMinutes() }
        val maySee = trust.isResponder(minutes) || trust.isCoordinator(minutes)
        // R13: worked out only on phones allowed to see other people's SOS details.
        val requests = remember(saved, trust, maySee) {
            if (maySee) requests(saved.all, trust.list, minutes, trust.myCard?.keyId) else emptyList()
        }
        val radio = Radio(status, allowed)
        val notice = @Composable { RadioNotice(radio, mustUseSettings, ::allow, ::openBluetoothSettings) }

        val position by model.position.fix.collectAsState()
        val aiState by model.assistant.state.collectAsState()
        val readiness = remember(now, radio, position, aiState, trust, permissionTick) {
            Readiness(
                radio = radio,
                notificationsAllowed = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS),
                batteryExempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
                locationAllowed = model.position.isAllowed,
                position = position,
                microphoneAllowed = granted(Manifest.permission.RECORD_AUDIO),
                responderList = trust.validList(minutes)?.let {
                    resources.getQuantityString(R.plurals.list_loaded, it.responders.size, it.responders.size)
                },
                ai = aiState,
            )
        }
        LaunchedEffect(model.screen) { locationAllowed = model.position.isAllowed }
        BackHandler(enabled = model.screen != Screen.Home) { model.back() }
        when (val screen = model.screen) {
            Screen.Home -> HomeScreen(
                radio = radio,
                notice = notice,
                phonesHeard = remember(now) { model.node.phonesHeard() },
                own = saved.own,
                carrying = carrying(saved.others, now),
                now = now,
                onHeld = {
                    model.sendHeld()
                    if (!radio.allowed) allow()
                },
                onType = model::startTyping,
                onSpeak = model::startSpeaking,
                onOpen = { model.openStatus(it.sos.incidentId) },
                onCall = ::dial112,
                onSetup = model::openSetup,
                openRequests = if (maySee) requests.count { !it.isResolved } else null,
                onRequests = model::openRequests,
                toFix = readiness.toFix,
                onReady = model::openReady,
            )
            Screen.Ready -> ReadyScreen(readiness, now, readyActions, model::back)
            Screen.Speak -> SpeakScreen(
                language = model.speechLanguage,
                onLanguage = model::chooseSpeech,
                onHeard = model::heard,
                onType = model::startTyping,
                onBack = model::back,
            )
            Screen.Type -> TypeScreen(model.typed, { model.typed = it }, model::confirmTyped, model::back)
            is Screen.Confirm -> ConfirmScreen(
                draft = model.draft,
                isUpdate = screen.updating != null,
                onChange = { model.draft = it },
                onSend = {
                    model.sendDraft(screen.updating)
                    if (!radio.allowed) allow()
                },
                onBack = model::back,
                position = position,
                locationAllowed = locationAllowed,
                onAllowLocation = ::allowLocation,
                suggestions = model.suggestions,
                thinking = model.thinking,
                onAccept = model::acceptSuggestion,
            )
            is Screen.Status -> StatusScreen(
                report = saved.own.find { it.sos.incidentId == screen.incidentId },
                radio = radio,
                notice = notice,
                now = now,
                onUpdate = model::edit,
                onSafe = { model.sendSafe(screen.incidentId) },
                onBack = model::back,
            )
            Screen.Requests -> if (maySee) {
                RequestsScreen(
                    requests = requests,
                    team = model.team,
                    canReply = trust.isResponder(minutes),
                    now = now,
                    onTeam = model::chooseTeam,
                    onReply = model::reply,
                    onBack = model::back,
                    myPosition = position,
                    onMap = ::openMap,
                )
            } else {
                LaunchedEffect(Unit) { model.back() } // the list expired or was replaced while open
            }
            Screen.Setup -> SetupScreen(
                trust = trust,
                now = minutes,
                message = model.setupMessage,
                onScan = model::scan,
                onShowMyCard = model::showMyCard,
                onEnrolThisPhone = model::enrolThisPhone,
                onRemove = model::remove,
                onShowList = model::showList,
                onBack = model::back,
            )
            is Screen.Scan -> ScanScreen(screen.purpose, { model.scanned(screen.purpose, it) }, model::back)
            is Screen.ShowCode -> CodeScreen(screen.text, screen.kind, model::back)
        }
    }

    private fun allow() {
        if (mustUseSettings) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            return
        }
        val notifications =
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        ask.launch((BleTransport.PERMISSIONS + notifications).toTypedArray()) // location has its own button: no extra question in an emergency
    }

    /** Location is never needed to send; this only lets the SOS carry a position. */
    private val askLocation = registerForActivityResult(RequestMultiplePermissions()) { answers ->
        model.position.refresh()
        locationAllowed = model.position.isAllowed
        // As for Bluetooth: once Android stops showing the question, only its settings screen is left.
        locationNeedsSettings = !locationAllowed &&
            LastPosition.PERMISSIONS.all { answers[it] == false && !shouldShowRequestPermissionRationale(it) }
    }
    private var locationAllowed by mutableStateOf(false)
    private var locationNeedsSettings = false

    private fun allowLocation() {
        if (locationNeedsSettings) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            return
        }
        askLocation.launch(LastPosition.PERMISSIONS.toTypedArray())
    }

    private fun openMap(latitude: Double, longitude: Double) =
        open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude(SOS)")))

    private fun openBluetoothSettings() = open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    /** Bumped whenever a permission answer or a return to the app may have changed what is ready. */
    private var permissionTick by mutableIntStateOf(0)

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val askOne = registerForActivityResult(RequestMultiplePermissions()) { answers ->
        permissionTick++
        // Once Android stops asking, only the app's settings screen can change it.
        if (answers.any { (name, yes) -> !yes && !shouldShowRequestPermissionRationale(name) }) openAppSettings()
    }

    private fun openAppSettings() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    @SuppressLint("BatteryLife") // a relay that Android puts to sleep stops passing SOS messages on
    private fun exemptBattery() =
        open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    private val readyActions by lazy {
        ReadyActions(
            allowNearby = ::allow,
            turnOnBluetooth = ::openBluetoothSettings,
            allowNotifications = {
                if (Build.VERSION.SDK_INT >= 33) askOne.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            },
            exemptBattery = ::exemptBattery,
            allowLocation = ::allowLocation,
            allowMicrophone = { askOne.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
            openSetup = model::openSetup,
        )
    }

    /** Fills in the number and leaves the person to press call. */
    private fun dial112() = open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // A tablet may have no phone app. There is nothing else to open.
        }
    }
}
