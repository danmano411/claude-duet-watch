package app.duetwatch.wear

import android.Manifest
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.FailureConfirmationDialog
import androidx.wear.compose.material3.OpenOnPhoneDialog
import androidx.wear.compose.material3.OpenOnPhoneDialogDefaults
import androidx.wear.compose.material3.SuccessConfirmationDialog
import androidx.wear.compose.material3.confirmationDialogCurvedText
import androidx.wear.compose.material3.openOnPhoneDialogCurvedText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender
import app.duetwatch.shared.drawing
import app.duetwatch.shared.isLive
import app.duetwatch.wear.ui.BlockScreen
import app.duetwatch.wear.ui.ConversationScreen
import app.duetwatch.wear.ui.DuetTheme
import app.duetwatch.wear.ui.VoiceScreen
import kotlinx.coroutines.launch

/** Intent extra naming the screen to open; the Tile uses [ROUTE_CONVERSATION] or a [blockRoute]. */
const val EXTRA_ROUTE = "route"
private const val MESSAGES_ALIAS = "app.duetwatch.wear.MessagesActivity" // in the manifest
const val ROUTE_VOICE = "voice"
const val ROUTE_CONVERSATION = "conversation"
private const val ROUTE_BLOCK = "block/{messageId}/{kind}/{nth}"
/** A [blockRoute], as an intent may ask for one: navigating to anything else would crash. */
private val BLOCK_ROUTE = Regex("""block/[^/?#]+/[a-z]+/\d+""")
private const val INPUT_KEY = "text"
private const val SAME_HOLD_MS = 1_500L
private const val PAUSE_ENDS = "pauseEnds"
private const val TAG = "DuetWatch"

/** Each launch, even of the same route, is a new value so the nav host reacts to it. */
data class Launch(val route: String, val count: Int)

/** The screen of the [nth] block of [kind] in message [messageId]. */
fun blockRoute(messageId: String, kind: String, nth: Int) = "block/${Uri.encode(messageId)}/$kind/$nth"

class MainActivity : ComponentActivity() {
    private lateinit var speaker: Speaker
    private lateinit var voice: VoiceInput
    private lateinit var vm: DuetViewModel
    private var request by mutableStateOf(Launch(ROUTE_VOICE, 0))
    private var pendingListen = false
    private var askedAt = -SAME_HOLD_MS

    // Denied or not, listen(): without the permission it falls back to the system input.
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.listen() }

    private val keyboard = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(INPUT_KEY) ?: return@registerForActivityResult
        show(ROUTE_VOICE)
        vm.submit(text.toString(), spoken = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = PhoneLink(this)
        val prefs = getSharedPreferences("dictation", MODE_PRIVATE)
        speaker = Speaker(this)
        voice = VoiceInput(
            this,
            onPartial = { vm.onPartial(it) },
            onLevel = { vm.onLevel(it) },
            onSegment = { vm.onSegment(it) },
            onResult = { vm.onSpeech(it) },
            onError = { vm.onVoiceError(it) },
        )
        vm = DuetViewModel(
            phoneState = link.state,
            phoneReachable = { link.phoneNodeId() != null },
            sendToPhone = link::send,
            finishOnPhone = link::finishOnPhone,
            // When the key opens the app, listening starts before the phone's state is read: the last choice counts then.
            startVoice = { goOn -> voice.start(goOn, phrases = !(vm.phone.value?.pauseEnds ?: prefs.getBoolean(PAUSE_ENDS, false))) },
            stopVoice = voice::stop,
            openKeyboard = ::openKeyboard,
            speak = speaker::speak,
            stopSpeaking = speaker::stop,
            scope = lifecycleScope,
            is24Hour = { DateFormat.is24HourFormat(this) },
        )
        lifecycleScope.launch {
            vm.state.collect {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (it !is UiState.Listening) voice.release() // also one that never answered: the mic is off from here on
                if (it.keepsScreenOn) window.addFlags(flag) else window.clearFlags(flag)
            }
        }
        lifecycleScope.launch {
            vm.phone.collect { if (it != null) prefs.edit().putBoolean(PAUSE_ENDS, it.pauseEnds).apply() }
        }
        if (savedInstanceState == null) onLaunch(intent)
        setContent {
            DuetTheme {
                DuetApp(vm, speaker, link, request, listen = ::listen, endListening = ::endListening)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        onLaunch(intent)
    }

    /** Launcher, ASSIST, VOICE_COMMAND or the Tile: open the asked-for screen, and start listening on the voice one. */
    private fun onLaunch(intent: Intent) {
        val asked = if (intent.component?.className == MESSAGES_ALIAS) ROUTE_CONVERSATION else intent.getStringExtra(EXTRA_ROUTE)
        val route = if (asked != null && (asked == ROUTE_CONVERSATION || BLOCK_ROUTE.matches(asked))) asked else ROUTE_VOICE
        show(route)
        if (route != ROUTE_VOICE) {
            pendingListen = false
            return
        }
        // One hold of the key can arrive twice. The second must not count as the key again, which ends dictation.
        val now = SystemClock.elapsedRealtime()
        if (now - askedAt < SAME_HOLD_MS) return
        askedAt = now
        pendingListen = !vm.endDictation()
    }

    override fun onResume() {
        super.onResume()
        if (pendingListen) {
            pendingListen = false
            listen()
        }
    }

    override fun onStop() {
        super.onStop()
        endListening()
        speaker.stop()
    }

    /** Releases the recognizer, so nothing heard so far is sent. */
    private fun endListening() {
        voice.release()
        vm.cancelListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        speaker.shutdown()
    }

    private fun show(route: String) {
        request = Launch(route, request.count + 1)
    }

    private fun listen() {
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.listen() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun openKeyboard(): Boolean {
        val input = RemoteInput.Builder(INPUT_KEY)
            .setLabel("Ask Duet")
            .wearableExtender {
                setEmojisAllowed(false)
                setInputActionType(EditorInfo.IME_ACTION_SEND)
            }
            .build()
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
        return try {
            keyboard.launch(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no system text input")
            false
        }
    }
}

@Composable
private fun DuetApp(
    vm: DuetViewModel,
    speaker: Speaker,
    link: PhoneLink,
    launch: Launch,
    listen: () -> Unit,
    endListening: () -> Unit,
) {
    val nav = rememberSwipeDismissableNavController()
    val state by vm.state.collectAsStateWithLifecycle()
    val phone by vm.phone.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf<Boolean?>(null) } // result of the last open-on-phone
    val onPhone: (suspend () -> Boolean) -> Unit = { start -> scope.launch { opened = start() } }
    var locked by remember { mutableStateOf<Boolean?>(null) } // whether the phone confirmed the last lock

    // A tap on a reply chip. Checked against the newest state: what was drawn may be out of date.
    val reply: (String, String) -> Unit = { id, label ->
        if (vm.phone.value?.messages.orEmpty().isLive(id)) {
            vm.hush()
            nav.show(ROUTE_VOICE)
            vm.submit(label, spoken = false)
        }
    }

    val openBlock: (String, String, Int) -> Unit = { id, kind, nth -> nav.navigate(blockRoute(id, kind, nth)) { launchSingleTop = true } }

    // A block opened from outside lies on the conversation, so that swiping back has somewhere to go.
    LaunchedEffect(launch) {
        if (BLOCK_ROUTE.matches(launch.route)) {
            nav.popBackStack(ROUTE_BLOCK, inclusive = true)
            nav.show(ROUTE_CONVERSATION)
            nav.navigate(launch.route)
        } else {
            nav.show(launch.route)
        }
    }

    AppScaffold {
        SwipeDismissableNavHost(nav, startDestination = remember { if (BLOCK_ROUTE.matches(launch.route)) ROUTE_CONVERSATION else launch.route }) {
            composable(ROUTE_VOICE) {
                LifecycleStartEffect(vm) {
                    vm.voiceScreenShowing = true
                    onStopOrDispose {
                        vm.voiceScreenShowing = false
                        endListening() // Messages tapped or swiped away: a half-heard question is dropped
                    }
                }
                VoiceScreen(
                    state = state,
                    muted = speaker.muted,
                    onEdgeButton = vm::onEdgeButton,
                    onKeyboard = vm::type,
                    onConversation = { nav.show(ROUTE_CONVERSATION) },
                    onToggleMute = { speaker.muted = !speaker.muted },
                    onOpenPhone = { onPhone(link::open) },
                    onTap = vm::hush,
                    thread = phone?.messages.orEmpty(),
                    onReply = reply,
                    onOpenBlock = openBlock,
                    pauseEnds = phone?.pauseEnds == true,
                )
            }
            composable(ROUTE_CONVERSATION) {
                ConversationScreen(
                    messages = phone?.messages.orEmpty(),
                    onMic = {
                        nav.show(ROUTE_VOICE)
                        listen()
                    },
                    onKeyboard = vm::type,
                    onOpenPhone = { onPhone(link::open) },
                    onFinishOnPhone = { id -> onPhone { link.finishOnPhone(id) } },
                    onOpenLink = { url -> onPhone { link.openLink(url) } },
                    onReply = reply,
                    onLockPhone = if (phone?.canLock == true) ({ scope.launch { locked = link.lock() } }) else null,
                    onOpenBlock = openBlock,
                )
            }
            composable(ROUTE_BLOCK) { entry ->
                val id = entry.arguments?.getString("messageId").orEmpty()
                val kind = entry.arguments?.getString("kind").orEmpty()
                val nth = entry.arguments?.getString("nth")?.toIntOrNull() ?: 0
                val messages = phone?.messages ?: return@composable // not read yet
                val drawing = remember(messages) { messages.drawing(id, kind, nth) }
                if (drawing != null) {
                    BlockScreen(kind, drawing, onOpenLink = { url -> onPhone { link.openLink(url) } })
                } else {
                    LaunchedEffect(Unit) { nav.popBackStack(ROUTE_BLOCK, inclusive = true) } // the message has gone
                }
            }
        }
        val openStyle = OpenOnPhoneDialogDefaults.curvedTextStyle
        val openText = OpenOnPhoneDialogDefaults.text
        OpenOnPhoneDialog(
            visible = opened == true,
            onDismissRequest = { opened = null },
            curvedText = { openOnPhoneDialogCurvedText(openText, openStyle) },
        )
        val dialogStyle = ConfirmationDialogDefaults.curvedTextStyle
        FailureConfirmationDialog(
            visible = opened == false,
            onDismissRequest = { opened = null },
            curvedText = { confirmationDialogCurvedText("Phone not connected", dialogStyle) },
        )
        SuccessConfirmationDialog(
            visible = locked == true,
            onDismissRequest = { locked = null },
            curvedText = { confirmationDialogCurvedText("Phone locked", dialogStyle) },
        )
        FailureConfirmationDialog(
            visible = locked == false,
            onDismissRequest = { locked = null },
            curvedText = { confirmationDialogCurvedText("Phone not locked", dialogStyle) },
        )
    }
}

/** Bring [route] to the top without stacking a second copy of it. */
private fun NavHostController.show(route: String) {
    if (currentDestination?.route == route) return
    if (!popBackStack(route, inclusive = false)) navigate(route)
}
