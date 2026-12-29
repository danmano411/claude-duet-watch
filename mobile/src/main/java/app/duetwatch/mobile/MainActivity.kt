package app.duetwatch.mobile

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Update
import java.text.DateFormat
import java.util.Date

private val Accent = Color(0xFFD97757)
private val Panel = Color(0xFF1A1A1A)
private val Muted = Color(0xFFA0A0A0)
private val Shape = RoundedCornerShape(8.dp)
private val Colors = darkColorScheme(
    primary = Accent, onPrimary = Color.Black,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
)

private data class App(val label: String, val pkg: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = Colors) { Surface(Modifier.fillMaxSize()) { Checklist() } } }
    }
}

@Composable
private fun Checklist() {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val repo = remember { StateRepository.get(context) }
    val state by repo.state.collectAsState()
    val repoError by repo.error.collectAsState()

    var accessOn by remember { mutableStateOf(false) }
    val listening by DuetNotificationListener.connected.collectAsState()
    val readingScreen by DuetScreenReader.connected.collectAsState()
    var chosen by remember { mutableStateOf(settings.duetPackage) }
    var batteryOk by remember { mutableStateOf(false) }
    var keptWhenUnused by remember { mutableStateOf(false) }
    var canLock by remember { mutableStateOf(false) }
    var canInstall by remember { mutableStateOf(false) }
    val updateStatus by Updater.status.collectAsState()
    var watches by remember { mutableIntStateOf(-1) }
    var watchError by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf(settings.channel) }
    val unnamed by DuetNotificationListener.unnamed.collectAsState()
    var pickingChannel by remember { mutableStateOf(false) }
    var watchReplies by remember { mutableStateOf(settings.watchReplies) }
    var noteSent by remember { mutableIntStateOf(settings.instructionsSent) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        accessOn = ListenerRepair.accessGranted(context)
        batteryOk = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        keptWhenUnused = context.packageManager.isAutoRevokeWhitelisted
        chosen = settings.duetPackage
        channel = settings.channel
        canLock = PhoneLock.ready(context)
        canInstall = Update.allowed(context)
        PhoneLock.publish(context)
        StateRepository.scope.launchRefresh(repo, accessOn, chosen != null) { w, e -> watches = w; watchError = e }
        StateRepository.scope.launch { ListenerRepair.run(context.applicationContext) }
    }

    val apps = remember(picking) { if (picking) launchableApps(context) else emptyList() }
    val suggested = apps.firstOrNull { it.pkg != context.packageName && it.label.contains("duet", ignoreCase = true) }?.pkg
    val chosenLabel = remember(chosen) { chosen?.let { p -> launchableApps(context).firstOrNull { it.pkg == p }?.label ?: p } }

    Column(
        // Android 15 draws apps edge to edge, so keep clear of the status and navigation bars.
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Duet Watch", style = MaterialTheme.typography.headlineSmall)
        Text("Setup checklist. You only need this once.", color = Muted)

        Item("Notification access", if (!accessOn) "Off" else if (listening) "On" else "On, not connected", accessOn && listening,
            "Lets this app read the chosen Duet app's notifications. If the switch is greyed out: App info, menu, Allow restricted settings. If it stays \"not connected\", switch it off and on again.",
            "Open settings") { context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

        Item("Duet app", chosenLabel ?: "Not chosen", chosen != null,
            "Only this app's notifications are ever read.",
            if (picking) "Cancel" else "Choose") { picking = !picking }
        if (picking) {
            Column(Modifier.background(Panel, Shape).padding(8.dp)) {
                apps.forEach { app ->
                    Text(
                        app.label + if (app.pkg == suggested) "  (suggested)" else "",
                        color = if (app.pkg == suggested) Accent else Color.White,
                        modifier = Modifier.fillMaxWidth().clickable {
                            val changed = settings.duetPackage != app.pkg
                            settings.duetPackage = app.pkg
                            if (changed) {
                                DuetNotificationListener.packageChanged(context)
                                settings.instructionsSent = 0 // the new app has not had the note
                                noteSent = 0
                                channel = settings.channel
                            }
                            chosen = app.pkg
                            picking = false
                            StateRepository.scope.launchRefresh(repo, accessOn, true) { w, e -> watches = w; watchError = e }
                        }.padding(12.dp),
                    )
                }
            }
        }

        Item("Duet channel", if (unnamed) "Not named by Duet" else channel.title, !unnamed,
            if (unnamed) "This version of Duet does not say which channel a message is from, so none is passed on. Update Claude Duet."
            else "Messages from the watch go to this channel, and only its messages reach the watch. Another channel can be picked here after its first notification.",
            if (pickingChannel) "Cancel" else "Choose") { pickingChannel = !pickingChannel }
        if (pickingChannel) {
            Column(Modifier.background(Panel, Shape).padding(8.dp)) {
                (listOf(Channel("", MAIN)) + settings.channels).forEach { c ->
                    Text(
                        c.title,
                        color = if (c == channel) Accent else Color.White,
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (c != channel) {
                                settings.channel = c
                                DuetNotificationListener.channelChanged(context)
                                settings.instructionsSent = 0 // each channel is a conversation of its own
                                noteSent = 0
                            }
                            channel = c
                            pickingChannel = false
                        }.padding(12.dp),
                    )
                }
            }
        }

        // The app only opens Duet with the note: the user sends it.
        val sendNote = {
            chosen?.let {
                if (context.shareToDuet(it, WatchInstructions.TEXT)) {
                    settings.instructionsSent = WatchInstructions.VERSION
                    noteSent = WatchInstructions.VERSION
                }
            }
            Unit
        }
        Item("Watch-sized replies", if (watchReplies) "On" else "Off", true,
            when {
                !watchReplies -> "Duet answers messages from the watch in short pieces that fit. Opens Duet with a note for you to send."
                noteSent < WatchInstructions.VERSION -> "Duet may not have the current note. Send it again."
                else -> "Messages from the watch reach Duet with a \u231A at the end, and the note asks it to answer those in short pieces."
            },
            if (watchReplies) "Turn off" else "Turn on",
            enabled = watchReplies || chosen != null,
            second = if (watchReplies && chosen != null) "Send note again" else null,
            onSecond = sendNote,
        ) {
            watchReplies = !watchReplies
            settings.watchReplies = watchReplies
            if (watchReplies) sendNote()
        }

        // ponytail: kept only in the state the watch gets. If that is ever lost, dictation is back to "you end it".
        Item("Dictation", if (state.pauseEnds) "A pause ends it" else "You end it", true,
            if (state.pauseEnds) "The watch sends your message when you stop talking."
            else "Pause as long as you like. Tap the mic on the watch, or hold its key again, to send. It also ends after a minute of silence, or after five minutes.",
            if (state.pauseEnds) "Let me end it" else "End at a pause") {
            StateRepository.scope.launch { repo.update { it.copy(pauseEnds = !it.pauseEnds) } }
        }

        // Optional, so "Off" is not shown as a problem.
        Item("Duet screen sync", if (readingScreen) "On" else "Off", true,
            "Optional. Duet sends no notification while it is open, so answers you read there never reach the watch. With this on, the messages on Duet's own screen are added to the watch. It reads only the chosen Duet app and never types or taps. In Accessibility, find Duet Watch screen sync under installed or downloaded apps.",
            "Open Accessibility") { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }

        Item("Lock from watch", if (canLock) "On" else "Off", true,
            "Optional. Adds a Lock phone button to the watch. It locks this phone so that it wants your PIN: fingerprint and Extend Unlock stay off until you enter it. Needs this app as a device admin app, with the right to lock the screen only. Turn it off here before uninstalling.",
            if (canLock) "Turn off" else "Turn on") {
            if (canLock) {
                context.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(PhoneLock.admin(context))
                canLock = false
                PhoneLock.publish(context, canLock = false)
            } else {
                context.startActivity(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, PhoneLock.admin(context))
                )
            }
        }

        Item("Battery", if (batteryOk) "Unrestricted" else "Restricted", batteryOk,
            "Lets this app keep running with the screen off.",
            "Exempt") {
            context.startActivity(
                Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            )
        }

        Item("Unused app pause", if (keptWhenUnused) "Off" else "On", keptWhenUnused,
            "You rarely open this app, so Android may pause it after a few months. Turn off \"Pause app activity if unused\".",
            "Open app settings") {
            context.startActivity(Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, Uri.parse("package:${context.packageName}")))
        }

        Item("Updates", if (canInstall) Update.installed(context) else "Not allowed", canInstall,
            "New versions come from this project's GitHub releases. The app looks a few times a day, installs them by itself and passes the watch its own. Android has to allow this app to install apps, once. $updateStatus".trim(),
            if (canInstall) "Check now" else "Allow") {
            if (canInstall) {
                StateRepository.scope.launch { Updater.check(context.applicationContext) }
            } else {
                context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            }
        }

        // The phone maker's own switches cannot be read from here, so this row has no status.
        Item("Auto-start", "Check by hand", true,
            "Redmagic does not restart a stopped app unless told to. In Battery, Apps AI-control, By strategy, set Duet Watch to Allowed under Auto-start, Secondary launch and Background running.",
            "Open Battery") {
            try {
                context.startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (e: RuntimeException) {
                context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }
        }

        Status(state, watches, watchError, repoError)
    }
}

@Composable
private fun Item(
    title: String, value: String, ok: Boolean, hint: String, button: String,
    enabled: Boolean = true, second: String? = null, onSecond: () -> Unit = {}, onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Panel, Shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(value, color = if (ok) Color.White else Accent)
        }
        Text(hint, color = Muted, style = MaterialTheme.typography.bodySmall)
        val colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick, enabled = enabled, shape = Shape, colors = colors) { Text(button) }
            if (second != null) Button(onSecond, shape = Shape, colors = colors) { Text(second) }
        }
    }
}

@Composable
private fun Status(state: PhoneState, watches: Int, watchError: String?, repoError: String?) {
    val last = state.messages.lastOrNull { !it.fromUser }?.timeMillis
    Column(Modifier.fillMaxWidth().background(Panel, Shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Status", style = MaterialTheme.typography.titleMedium)
        Line("Watch", when {
            watchError != null -> "Unavailable"
            watches < 0 -> "Checking"
            watches == 0 -> "Not connected"
            else -> "Connected"
        })
        Line("Last Duet message", last?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) } ?: "None yet")
        Line("Reply action", if (state.canReply) "Yes" else "No")
        (watchError ?: repoError)?.let { Text(it, color = Accent, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Line(name: String, value: String) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, color = Muted)
        Text(value)
    }

private fun launchableApps(context: android.content.Context): List<App> {
    val pm = context.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val list = pm.queryIntentActivities(main, 0)
        .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != context.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
    return if (context.resources.getBoolean(R.bool.fake_duet)) listOf(App("Fake Duet (this app)", context.packageName)) + list else list
}

private fun kotlinx.coroutines.CoroutineScope.launchRefresh(
    repo: StateRepository, accessOn: Boolean, packageSet: Boolean, onWatches: (Int, String?) -> Unit,
) {
    launch {
        repo.update { it.copy(listenerEnabled = accessOn, duetPackageSet = packageSet) }
        try {
            onWatches(repo.connectedWatches(), null)
        } catch (e: Exception) {
            onWatches(-1, "Wearable API unavailable: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}
