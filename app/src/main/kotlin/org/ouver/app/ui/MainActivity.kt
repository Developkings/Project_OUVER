package org.ouver.app.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.hardware.usb.UsbManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.ouver.app.model.ModelKey
import org.ouver.app.model.ModelStorage
import org.ouver.app.settings.AppLanguage
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ouver.app.history.HistoryProblem
import org.ouver.app.datacopy.DataCopy
import org.ouver.app.datacopy.DataCopyController
import org.ouver.app.model.ModelState
import org.ouver.app.settings.DebugSettings
import org.ouver.app.output.RelayApps
import org.ouver.app.output.RelayListenerService
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.juul.kable.Bluetooth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.device.AddDeviceFlow
import org.ouver.app.device.BlePermissions
import org.ouver.app.device.BleScanner
import org.ouver.app.device.Bonder
import org.ouver.app.device.DeviceService
import org.ouver.app.service.CaptionError
import org.ouver.app.service.CaptionService
import org.ouver.app.service.CaptionSession
import org.ouver.app.service.SessionPhase
import org.ouver.app.speech.StartTiming
import org.ouver.app.speech.VoskModelCache
import org.ouver.app.ui.design.AppFrame
import org.ouver.app.ui.design.Destination
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.OuverTheme
import org.ouver.app.ui.design.LocalFullScreen
import androidx.compose.runtime.CompositionLocalProvider
import org.ouver.app.ui.design.Splash
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.app.dictionary.TakePlayer
import androidx.compose.ui.graphics.toArgb
import org.ouver.core.device.SendResult
import org.ouver.core.protocol.Page
import org.ouver.core.speech.Language
import org.ouver.core.predict.SpeakLanguage
import org.ouver.app.speak.VoiceState
import androidx.compose.ui.res.stringResource

/**
 * One activity: the splash, then the captions or devices screen inside the app frame. An
 * AppCompatActivity (M12d) so the app language also applies on Android 8 to 12.
 */
class MainActivity : AppCompatActivity() {

    private var pendingLanguage: Language? = null

    /** Read again on every resume, so turning "Remove animations" on or off takes effect at once. */
    private var motion by mutableStateOf(Motion(reduced = false))

    /** Set on resume and after a permission answer, so the Devices banner follows the system setting. */
    private var blePermissionMissing by mutableStateOf(false)

    /** A short message for the screen in front; cleared after [NOTICE_MS]. */
    private var notice by mutableStateOf<Int?>(null)

    private val devices by lazy { AppGraph.devices(this) }

    private val addFlow by lazy {
        AddDeviceFlow(
            scope = lifecycleScope,
            search = BleScanner()::scan,
            bond = Bonder(this)::bond,
            pair = { device ->
                devices.pair(device).also { DeviceService.start(this) }
            },
        )
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val language = pendingLanguage ?: return@registerForActivityResult
        pendingLanguage = null
        // Notifications are optional; the microphone is not.
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            CaptionService.start(this, language)
        } else {
            CaptionSession.fail(CaptionError.MIC_PERMISSION)
        }
    }

    /** What to do once the nearby-devices permission is answered. */
    private var afterBlePermission: (() -> Unit)? = null

    private val blePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val next = afterBlePermission
        afterBlePermission = null
        refreshBlePermission()
        if (granted.values.all { it }) next?.invoke()
    }

    private val enableBluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) settings.setSmartband(true) else show(R.string.smartband_needs_permission)
    }

    private val settings by lazy { AppGraph.settings(this) }
    private val history by lazy { AppGraph.history(this) }
    private val monocle by lazy { AppGraph.monocle(this) }
    private val voices by lazy { AppGraph.voices(this) }
    private val enroller by lazy { AppGraph.enroller(this) }
    private val speak by lazy { AppGraph.speak(this) }
    private val dictionary by lazy { AppGraph.dictionary(this) }
    private val dictionarySettings by lazy { AppGraph.dictionarySettings(this) }
    private val dictionaryLive by lazy { AppGraph.dictionaryLive(this) }
    private val teacher by lazy { AppGraph.teacher(this) }
    private val trainer by lazy { AppGraph.trainer(this) }

    /** Whether the trainer is the screen in front, so returning to the app listens again. */
    private var trainerShown = false

    /** The microphone was asked for once on opening the trainer; after that only its button asks. */
    private var trainerAsked = false
    private val takePlayer by lazy { TakePlayer(lifecycleScope) }

    /** Whether Android lets Ouver read notifications; checked on every resume, as it is changed in Android's settings. */
    private var relayAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        motion = Motion.read(this)
        applyBars()
        lifecycleScope.launch { settings.fullScreen.collect { applyBars() } }
        val models = AppGraph.models(this)
        val bluetoothOff = Bluetooth.availability.map { it is Bluetooth.Availability.Unavailable }
        setContent {
            // Sheets and dialogs are windows of their own and hide the bars too while it is on (M13a-2b).
            val fullScreen by settings.fullScreen.collectAsState()
            CompositionLocalProvider(LocalFullScreen provides fullScreen) { OuverTheme(motion) {
                // Shown once per launch; rotation and returning to the app do not replay it.
                var splashDone by rememberSaveable { mutableStateOf(false) }
                AnimatedContent(
                    targetState = splashDone,
                    transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Medium)) },
                    label = "splash",
                ) { done ->
                    if (!done) {
                        Splash(onDone = { splashDone = true })
                        return@AnimatedContent
                    }
                    val session by CaptionSession.state.collectAsState()
                    val modelStates by models.states.collectAsState()
                    var destination by rememberSaveable { mutableStateOf(Destination.CAPTIONS) }
                    var selected by rememberSaveable { mutableStateOf(Language.ENGLISH.tag) }
                    // The text being typed to speak lives in the speak controller, shared by both screens.
                    val speakUi by speak.ui.collectAsState()
                    // Kept above the layout switch, so rotating keeps the reader's place.
                    val list = rememberLazyListState()
                    val language = session.language.takeIf { session.phase != SessionPhase.IDLE }
                        ?: Language.fromTag(selected) ?: Language.ENGLISH
                    // The caption language's model loads in the background while the app is open, so
                    // starting captions does not wait seconds for it (M09e item 1).
                    LaunchedEffect(language, modelStates[language]) {
                        withContext(Dispatchers.Default) {
                            models.modelDir(language)?.let { dir -> runCatching { StartTiming.preload { VoskModelCache.preload(dir) } } }
                        }
                    }
                    LaunchedEffect(notice) {
                        if (notice != null) {
                            delay(NOTICE_MS)
                            notice = null
                        }
                    }
                    val later = { notice = R.string.coming_later }
                    val noticeText = notice?.let { stringResource(it) }
                    // History, Notifications and Voices open over the screen they were opened from
                    // (Settings, Captions or Devices), and Back returns there.
                    var sub by rememberSaveable { mutableStateOf(SubScreen.NONE) }
                    // The Settings page in front, kept by name so rotation keeps the user's place.
                    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.LIST) }
                    var licence by rememberSaveable { mutableStateOf(0) }
                    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >
                        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
                    val settingsParent = settingsPage.parent(landscape)
                    // The screen Settings was opened from. Portrait Settings has no nav bar (M13a-2), so its
                    // top page goes back there; landscape keeps the rail and Back leaves as before.
                    var settingsFrom by rememberSaveable { mutableStateOf(Destination.CAPTIONS) }
                    val settingsBack: () -> Unit = {
                        if (settingsParent != null) settingsPage = settingsParent
                        else if (!landscape) destination = settingsFrom
                    }
                    BackHandler(enabled = sub == SubScreen.NONE && destination == Destination.SETTINGS && (settingsParent != null || !landscape)) {
                        settingsBack()
                    }
                    LaunchedEffect(destination, settingsPage) {
                        if (destination == Destination.SETTINGS) copyController.refresh()
                    }
                    val openSettings = {
                        if (destination != Destination.SETTINGS) settingsFrom = destination
                        destination = Destination.SETTINGS
                        settingsPage = SettingsPage.LIST
                    }
                    var callMeOpen by rememberSaveable { mutableStateOf(false) }
                    // The warning sheet opens from Captions (long press, tablet pencil) and from Settings.
                    var warningOpen by rememberSaveable { mutableStateOf(false) }
                    val callMe by settings.callMe.collectAsState()
                    // Speech follows the captions language (user, M13a-5): English where that language
                    // has no word list or the phone has no offline voice for it. Waits for the voice check.
                    LaunchedEffect(language, speakUi.offline, speakUi.voice == VoiceState.CHECKING) {
                        if (speakUi.voice != VoiceState.CHECKING) speak.setLanguage(SpeakLanguage.forCaptions(language.tag, speakUi.offline))
                    }
                    val closeSub = {
                        // Leaving Voices mid-recording drops the sentences heard so far.
                        if (sub == SubScreen.VOICES) enroller.cancel()
                        sub = SubScreen.NONE
                    }
                    BackHandler(enabled = sub != SubScreen.NONE, onBack = closeSub)
                    // The dictionary's Test page; Teach and the word page are the teacher's own state.
                    var testOpen by rememberSaveable { mutableStateOf(false) }
                    val teach by teacher.ui.collectAsState()
                    val live by dictionaryLive.ui.collectAsState()
                    val dictionaryActive by dictionaryLive.active.collectAsState()
                    BackHandler(enabled = sub == SubScreen.NONE && destination == Destination.DICTIONARY && (teach.open || testOpen)) {
                        if (teach.open) closeTeach() else testOpen = false
                    }
                    // Test listens even with "Use while captions run" off, but only while it is in front.
                    LaunchedEffect(destination, testOpen, sub) {
                        dictionaryLive.setTesting(destination == Destination.DICTIONARY && testOpen && sub == SubScreen.NONE)
                    }
                    LaunchedEffect(teach.saved) { if (teach.saved) closeTeach() }
                    // The trainer listens only while it is in front; any other screen stops it.
                    LaunchedEffect(destination, sub) {
                        trainerShown = destination == Destination.TRAINER && sub == SubScreen.NONE
                        if (trainerShown) enterTrainer() else trainer.leave()
                    }
                    LaunchedEffect(Unit) {
                        history.problem.collect { problem ->
                            if (problem != null) {
                                show(if (problem == HistoryProblem.RESET) R.string.history_reset else R.string.history_write_failed)
                                history.dismissProblem()
                            }
                        }
                    }
                    LaunchedEffect(Unit) {
                        speak.ui.collect { s ->
                            val problem = s.problem ?: return@collect
                            show(problem.message())
                            speak.dismissProblem()
                        }
                    }
                    AppFrame(destination, onSelect = {
                        if (it == Destination.CAPTIONS || it == Destination.DEVICES || it == Destination.DICTIONARY ||
                            it == Destination.TRAINER || it == Destination.SETTINGS
                        ) {
                            // Leaving the dictionary mid-take drops that take; the takes before it stay.
                            if (it != Destination.DICTIONARY) {
                                teacher.discardRecording()
                                takePlayer.stop()
                            }
                            if (it == Destination.SETTINGS && destination != Destination.SETTINGS) settingsFrom = destination
                            destination = it
                            closeSub()
                        } else later()
                    }) {
                        AnimatedContent(
                            targetState = destination to sub,
                            transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Short)) },
                            label = "screen",
                        ) { (screen, open) ->
                            if (open == SubScreen.HISTORY) {
                                HistoryRoute { sub = SubScreen.NONE }
                            } else if (open == SubScreen.RELAY) {
                                RelayRoute { sub = SubScreen.NONE }
                            } else if (open == SubScreen.VOICES) {
                                VoicesRoute(language, closeSub)
                            } else if (screen == Destination.SETTINGS) {
                                SettingsRoute(
                                    settingsPage, licence, noticeText,
                                    SettingsNav(
                                        onPage = { settingsPage = it },
                                        onBack = settingsBack,
                                        onLicence = { licence = it; settingsPage = SettingsPage.LICENCE },
                                        onSub = { sub = it },
                                        onDestination = { destination = it },
                                        onCallMeEdit = { callMeOpen = true },
                                        onWarning = { warningOpen = true },
                                        later = later,
                                        captionLanguage = language,
                                        captionsRunning = session.phase != SessionPhase.IDLE,
                                        onCaptionLanguage = { selected = it.tag },
                                    ),
                                )
                            } else if (screen == Destination.DICTIONARY) {
                                DictionaryRoute(language, session.phase == SessionPhase.LISTENING, teach, live, testOpen, { testOpen = it }, noticeText)
                            } else if (screen == Destination.TRAINER) {
                                val trainerUi by trainer.ui.collectAsState()
                                TrainerScreen(trainerUi, trainerActions())
                            } else if (screen == Destination.DEVICES) {
                                val saved by devices.saved.collectAsState()
                                val link by devices.state.collectAsState()
                                val shown by devices.shown.collectAsState()
                                val add by addFlow.state.collectAsState()
                                val off by bluetoothOff.collectAsState(initial = false)
                                val monocleState by AppGraph.monocleLink.state.collectAsState()
                                val smartband by settings.smartband.collectAsState()
                                val relay by settings.relay.collectAsState()
                                val boardMic by settings.boardMic.collectAsState()
                                DevicesScreen(
                                    DevicesState(saved, link, shown, blePermissionMissing, off, add, noticeText, monocleState, smartband, relay, boardMic),
                                    devicesActions(later, openVoices = { sub = SubScreen.VOICES }, openSettings = openSettings) { sub = SubScreen.RELAY },
                                )
                            } else {
                                CaptionsScreen(
                                    language = language,
                                    session = session,
                                    modelStates = modelStates,
                                    ui = CaptionsUiState(
                                        list = list,
                                        speak = speakUi,
                                        say = speakActions(),
                                        match = live.pending,
                                        dictionaryListening = dictionaryActive,
                                        onMatchSpeak = dictionaryLive::speakNow,
                                        onMatchCancel = dictionaryLive::cancel,
                                    ),
                                    actions = CaptionsActions(
                                        onLanguage = { selected = it.tag },
                                        onDownload = { models.download(it) },
                                        onStart = { startCaptions(it) },
                                        onStop = { CaptionService.stop(this@MainActivity) },
                                        onLater = later,
                                        onHistory = { sub = SubScreen.HISTORY },
                                        onCallMe = { callMeOpen = true },
                                        onSettings = openSettings,
                                        onAppSettings = ::openAppSettings,
                                        onEditWarning = { warningOpen = true },
                                    ),
                                    notice = noticeText,
                                    callMe = callMe,
                                )
                            }
                        }
                    }
                    if (callMeOpen) {
                        CallMeSheet(callMe, onSave = settings::setCallMe, onDismiss = { callMeOpen = false })
                    }
                    if (warningOpen) {
                        WarningSheet(speakUi, speakActions(), onClose = { warningOpen = false })
                    }
                }
            } }
        }
    }

    /** How Settings moves: between its own pages, to the pages it opens over itself, and to other screens. */
    private class SettingsNav(
        val onPage: (SettingsPage) -> Unit,
        val onBack: () -> Unit,
        val onLicence: (Int) -> Unit,
        val onSub: (SubScreen) -> Unit,
        val onDestination: (Destination) -> Unit,
        val onCallMeEdit: () -> Unit,
        val onWarning: () -> Unit,
        val later: () -> Unit,
        /** The language captions use; the Caption languages page keeps its model from being deleted. */
        val captionLanguage: Language,
        val captionsRunning: Boolean,
        val onCaptionLanguage: (Language) -> Unit,
    )

    /**
     * Settings (M11): the rows act on the same settings and pages as the rest of the app, and the
     * Data copy page saves and loads through the Storage Access Framework.
     */
    @Composable
    private fun SettingsRoute(page: SettingsPage, licence: Int, notice: String?, nav: SettingsNav) {
        val models = AppGraph.models(this)
        val modelStates by models.states.collectAsState()
        val allModels by models.models.collectAsState()
        val chosen by models.chosen.collectAsState()
        val appLanguage by settings.appLanguage.collectAsState()
        val fullScreen by settings.fullScreen.collectAsState()
        // Measured again whenever a model is added or removed; walking the folders runs off the main thread.
        val installed = allModels.filterValues { it == ModelState.Installed }.keys
        val storage by produceState<ModelStorage?>(null, installed, page) {
            if (page == SettingsPage.LANGUAGES) value = withContext(Dispatchers.IO) { models.storage() }
        }
        val languagesUi = LanguagesUi(
            models = Language.entries.associateWith { language ->
                models.variants(language).map { variant ->
                    val key = ModelKey(language, variant)
                    val spec = models.spec(key)
                    ModelEntry(key, allModels[key] ?: ModelState.NotInstalled, spec?.sizeBytes ?: 0, spec?.nonCommercial == true)
                }
            },
            chosen = chosen.filter { (language, variant) -> models.spec(ModelKey(language, variant)) != null },
            inUse = nav.captionLanguage,
            running = nav.captionsRunning,
            storage = storage,
        )
        val speakerModel by AppGraph.models(this).speaker.collectAsState()
        val known by voices.voices.collectAsState()
        val callMe by settings.callMe.collectAsState()
        val smartband by settings.smartband.collectAsState()
        val vibrate by settings.vibrate.collectAsState()
        val relay by settings.relay.collectAsState()
        val boardMic by settings.boardMic.collectAsState()
        val copy by copyController.ui.collectAsState()
        val debug = remember { DebugSettings.entry(this) }
        SettingsScreen(
            SettingsState(
                page = page,
                licence = licence,
                languages = modelStates.values.count { it == ModelState.Installed },
                voices = known.size,
                wearerWithoutModel = known.any { it.isWearer } && speakerModel != ModelState.Installed,
                callMe = callMe,
                smartband = smartband,
                relay = relay,
                copy = copy,
                version = appVersion,
                debug = debug,
                notice = notice,
                languagesUi = languagesUi,
                appLanguage = appLanguage,
                fullScreen = fullScreen,
                vibrate = vibrate,
                boardMic = boardMic,
            ),
            SettingsActions(
                onPage = nav.onPage,
                onBack = nav.onBack,
                onLicence = nav.onLicence,
                onLanguages = { nav.onPage(SettingsPage.LANGUAGES) },
                onVoices = { nav.onSub(SubScreen.VOICES) },
                onCallMe = { on ->
                    // Turning it on with no name yet asks for the name first.
                    if (on && callMe.names.isEmpty()) nav.onCallMeEdit() else settings.setCallMe(callMe.copy(enabled = on))
                },
                onCallMeEdit = nav.onCallMeEdit,
                onHistory = { nav.onSub(SubScreen.HISTORY) },
                onWarning = nav.onWarning,
                onVibrate = settings::setVibrate,
                onDisplay = { nav.onDestination(Destination.DEVICES) },
                onSmartband = { on -> if (on) smartbandOn() else settings.setSmartband(false) },
                onMicrophone = settings::setBoardMic,
                onRelay = { settings.setRelay(relay.copy(enabled = it)) },
                onRelayApps = { nav.onSub(SubScreen.RELAY) },
                onGuide = nav.later,
                onOpenUrl = ::openLink,
                onSave = { launchPicker { saveCopy.launch(copyController.suggestedName()) } },
                onLoad = { launchPicker { loadCopy.launch(COPY_TYPES) } },
                onRestore = copyController::checkSafety,
                onCancelReview = copyController::cancelReview,
                onConfirm = copyController::confirm,
                onDismissMessage = copyController::dismissMessage,
                languages = LanguagesActions(
                    onDownload = { models.download(it) },
                    onCancel = models::cancel,
                    onChoose = { models.choose(it) },
                    onDelete = { key -> lifecycleScope.launch { models.delete(key) } },
                    onSwitchAndDelete = { key, use ->
                        // Captions move to the replacement first, so they never point at a deleted model.
                        if (models.choose(use)) {
                            if (use.language != key.language) nav.onCaptionLanguage(use.language)
                            lifecycleScope.launch { models.delete(key) }
                        }
                    },
                ),
                onAppLanguage = { AppLanguage.set(this, settings, it) },
                onFullScreen = settings::setFullScreen,
            ),
        )
    }

    private val copyController by lazy { DataCopyController.get(this) }

    /** The save and open pickers of the Storage Access Framework: no storage permission is needed. A cancel returns null. */
    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument(DataCopy.MIME)) { copyController.save(it) }
    private val loadCopy = registerForActivityResult(ActivityResultContracts.OpenDocument()) { copyController.check(it) }

    /** Some phones have no document picker (it can be disabled); then the user is told instead of a crash. */
    private fun launchPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (e: ActivityNotFoundException) {
            show(R.string.settings_no_picker)
        }
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            show(R.string.settings_no_browser)
        }
    }

    private val appVersion: String by lazy {
        try {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        } catch (e: PackageManager.NameNotFoundException) {
            ""
        }
    }

    /** Caption history: search as you type; clearing is confirmed on the screen first. */
    @Composable
    private fun HistoryRoute(onBack: () -> Unit) {
        var query by rememberSaveable { mutableStateOf("") }
        val conversations by remember(query) { history.conversations(query) }.collectAsState(initial = null)
        HistoryScreen(
            HistoryState(conversations.orEmpty(), query, loaded = conversations != null),
            HistoryActions(
                onBack = onBack,
                onQuery = { query = it },
                onClear = {
                    lifecycleScope.launch { if (!history.clear()) show(R.string.history_clear_failed) }
                },
            ),
        )
    }

    /** Notification relay: the app list loads off the main thread, and apps no longer installed are dropped. */
    @Composable
    private fun RelayRoute(onBack: () -> Unit) {
        val relay by settings.relay.collectAsState()
        val apps by produceState(emptyList<RelayApp>()) {
            value = withContext(Dispatchers.Default) { RelayApps.load(this@MainActivity) }
            settings.pruneRelayApps(value.mapTo(HashSet()) { it.packageName })
        }
        RelayScreen(
            RelayState(relay, relayAccess, apps),
            RelayActions(
                onBack = onBack,
                onEnabled = { settings.setRelay(relay.copy(enabled = it)) },
                onApp = { pkg, on -> settings.setRelay(relay.copy(apps = if (on) relay.apps + pkg else relay.apps - pkg)) },
                onOpenAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            ),
        )
    }

    /**
     * Voices: the speaker model, the three settings, and enrolment. Captions stop while a voice is
     * recorded, as both would need the microphone. [captionLanguage]'s model is used when installed.
     */
    @Composable
    private fun VoicesRoute(captionLanguage: Language, onBack: () -> Unit) {
        val models = AppGraph.models(this)
        val model by models.speaker.collectAsState()
        val voiceSettings by settings.voice.collectAsState()
        val known by voices.voices.collectAsState()
        val enrol by enroller.state.collectAsState()
        VoicesScreen(
            VoicesState(model, voiceSettings, known, enrol),
            VoicesActions(
                onBack = onBack,
                onDownload = { models.downloadSpeaker() },
                onSettings = settings::setVoice,
                onRecordMe = { record(captionLanguage) { language -> enroller.startWearer(colorFor(true), language, MicrophoneAudioSource()) } },
                onRecordPerson = { name, color ->
                    // Only the consent notice's "They agree" button calls this.
                    record(captionLanguage) { language -> enroller.startPerson(name, color, consentConfirmed = true, language, MicrophoneAudioSource()) }
                },
                onCancelRecording = { enroller.cancel() },
                onDoneRecording = { enroller.dismiss() },
                onRename = { id, name, color -> lifecycleScope.launch { if (!voices.rename(id, name, color)) show(R.string.voices_saved_failed) } },
                onDelete = { id -> lifecycleScope.launch { if (!voices.delete(id)) show(R.string.voices_saved_failed) } },
            ),
        )
    }

    /**
     * The sound dictionary (M08). Recording a take stops captions, as both need the microphone; the
     * Test page listens through captions, so its Listen button starts and pauses them.
     */
    @Composable
    private fun DictionaryRoute(
        captionLanguage: Language,
        listening: Boolean,
        teach: org.ouver.app.dictionary.TeachUi,
        live: org.ouver.app.dictionary.LiveUi,
        testOpen: Boolean,
        setTest: (Boolean) -> Unit,
        notice: String?,
    ) {
        val entries by dictionary.entries.collectAsState()
        val loaded by dictionary.loaded.collectAsState()
        val qualities by dictionaryLive.qualities.collectAsState()
        val mode by dictionarySettings.mode.collectAsState()
        val withCaptions by dictionarySettings.withCaptions.collectAsState()
        val playing by takePlayer.playing.collectAsState()
        val known by voices.voices.collectAsState()
        DictionaryScreen(
            DictionaryState(
                entries, loaded, qualities, teach, live, mode, withCaptions, testOpen, playing,
                onlyWearer = known.any { it.isWearer }, listening = listening, notice = notice,
            ),
            DictionaryActions(
                onTeach = {
                    takePlayer.stop()
                    setTest(false)
                    teacher.startNew(speak.ui.value.language)
                },
                onOpen = { e ->
                    takePlayer.stop()
                    setTest(false)
                    teacher.startEdit(e, qualities[e.id]?.oddTake)
                },
                onTest = {
                    closeTeach()
                    setTest(true)
                },
                onCloseTest = { setTest(false) },
                onListen = {
                    when {
                        listening -> CaptionService.stop(this)
                        // Without the caption language's model there is nothing to listen with.
                        AppGraph.models(this).modelDir(captionLanguage) == null -> show(R.string.dictionary_need_model)
                        else -> startCaptions(captionLanguage)
                    }
                },
                onPlayEntry = { e -> takePlayer.toggle(TakePlayer.wordKey(e.id)) { e.takes.firstOrNull()?.let(dictionary::read) } },
                onPlayTake = { t -> takePlayer.toggle(TakePlayer.takeKey(t.key)) { t.samples ?: t.stored?.let(dictionary::read) } },
                onDelete = { id ->
                    takePlayer.stop()
                    lifecycleScope.launch {
                        if (dictionary.delete(id)) {
                            if (teacher.ui.value.editing == id) closeTeach()
                        } else {
                            show(R.string.dictionary_delete_failed)
                        }
                    }
                },
                onMode = dictionarySettings::setMode,
                onWithCaptions = dictionarySettings::setWithCaptions,
                onSpeakNow = dictionaryLive::speakNow,
                onCancelWord = dictionaryLive::cancel,
                teach = TeachActions(
                    onClose = { closeTeach() },
                    onText = teacher::setText,
                    onLanguage = teacher::setLanguage,
                    onRecord = { at -> recordTake(at) },
                    onStop = teacher::stop,
                    onRecordAll = { withMic { stopForTake(); teacher.recordAll() } },
                    onStartAgain = teacher::startAgain,
                    onRemove = teacher::removeTake,
                    onSave = {
                        takePlayer.stop()
                        teacher.save()
                    },
                ),
            ),
        )
    }

    private fun closeTeach() {
        takePlayer.stop()
        teacher.close()
    }

    private fun recordTake(at: Int?) = withMic {
        stopForTake()
        teacher.record(at)
    }

    /** A take needs the microphone alone: captions and playback stop first. */
    private fun stopForTake() {
        takePlayer.stop()
        CaptionService.stop(this)
    }

    /** Runs [then] once the microphone is allowed, asking first if needed. */
    private fun withMic(then: () -> Unit) {
        if (granted(Manifest.permission.RECORD_AUDIO)) {
            then()
        } else {
            afterMic = then
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** The wearer keeps the colour of "me" lines; the store needs one for every profile. */
    private fun colorFor(wearer: Boolean): Int = if (wearer) OuverColor.Teal.toArgb() else OuverColor.VoiceNeutral.toArgb()

    /** Starts an enrolment once the microphone is allowed and a speech model is installed. */
    private fun record(captionLanguage: Language, start: (Language) -> Boolean) {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            afterMic = { record(captionLanguage, start) }
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val models = AppGraph.models(this)
        val language = captionLanguage.takeIf { models.modelDir(it) != null }
            ?: Language.entries.firstOrNull { models.modelDir(it) != null }
        if (language == null) {
            show(R.string.voices_need_language_model)
            return
        }
        CaptionService.stop(this)
        if (!start(language)) show(R.string.voices_saved_failed)
    }

    /** What to do once the microphone question for an enrolment is answered. */
    private var afterMic: (() -> Unit)? = null

    /** What to do instead of the general notice when the microphone is refused (the trainer shows its own card). */
    private var afterMicRefused: (() -> Unit)? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val next = afterMic
        val refused = afterMicRefused
        afterMic = null
        afterMicRefused = null
        if (ok) next?.invoke() else refused?.invoke() ?: show(R.string.error_mic_permission)
    }

    /** Opens the trainer: asks for the microphone the first time, else the trainer shows its own card. */
    private fun enterTrainer() {
        // While the practice-aid notice shows, the trainer loads but neither asks nor listens.
        if (granted(Manifest.permission.RECORD_AUDIO) || trainerAsked || trainer.ui.value.notice) {
            trainer.enter()
        } else {
            trainerAsked = true
            askMicForTrainer()
        }
    }

    private fun askMicForTrainer() {
        afterMic = { trainer.enter() }
        afterMicRefused = { trainer.enter(); trainer.micDenied() }
        micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun trainerActions() = TrainerActions(
        onLanguage = trainer::setLanguage,
        onPage = trainer::showPage,
        onNext = trainer::next,
        onTryAgain = trainer::tryAgain,
        onPractised = trainer::practised,
        onSkip = trainer::skip,
        onPractise = trainer::practise,
        onSelect = trainer::select,
        onRecordStep = trainer::recordStep,
        onStopStep = trainer::stopStep,
        onSaveCalibration = trainer::saveCalibration,
        onAllowMic = ::askMicForTrainer,
        onRetryMic = trainer::listen,
        onVibrate = trainer::setVibrate,
        onDismissMessage = trainer::dismissMessage,
        onAcceptNotice = ::acceptTrainerNotice,
        onShowNotice = trainer::showNotice,
        onCompare = trainer::compare,
        onCompareWith = trainer::compareWith,
        onCloseCompare = trainer::closeCompare,
        onToggleWord = trainer::toggleWord,
        onPractiseWords = trainer::practiseWords,
    )

    /** The practice-aid notice was accepted: the first microphone request waits until now. */
    private fun acceptTrainerNotice() {
        trainer.acceptNotice()
        if (!granted(Manifest.permission.RECORD_AUDIO) && !trainerAsked) {
            trainerAsked = true
            askMicForTrainer()
        }
    }

    override fun onStart() {
        super.onStart()
        if (trainerShown) trainer.enter()
    }

    override fun onStop() {
        super.onStop()
        // The app closed mid-enrolment: nothing heard so far is kept. A rotation keeps recording.
        if (!isChangingConfigurations) {
            // Mid-exercise: the attempt is dropped unscored and the microphone is let go.
            if (trainerShown) trainer.leave()
            enroller.cancel()
            // The same for a dictionary take: it is dropped, and the takes before it stay until Save.
            teacher.discardRecording()
            takePlayer.stop()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // A monocle plugged in while Ouver is open: Android hands it to this activity.
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) monocle.refresh()
    }

    /**
     * Full screen (M12d item 6): the system bars hide, and a swipe from an edge shows them for a moment.
     * Applied again whenever the window gets focus back, as a dialog or sheet window can bring them back.
     */
    private fun applyBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (settings.fullScreen.value) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyBars()
    }

    override fun onResume() {
        super.onResume()
        applyBars()
        val now = Motion.read(this)
        if (now.reduced != motion.reduced) motion = now
        relayAccess = RelayListenerService.hasAccess(this)
        // The user may have added a voice in Android's text-to-speech settings.
        speak.refreshVoices()
        monocle.refresh()
        refreshBlePermission()
        // Reconnect a display the user left connected. Only while visible: Android allows starting
        // the device service from the foreground only.
        if (devices.wantsConnection && !devices.active.value && !blePermissionMissing) connectDisplay()
    }

    private fun devicesActions(later: () -> Unit, openVoices: () -> Unit, openSettings: () -> Unit, openRelay: () -> Unit) = DevicesActions(
        onVoices = openVoices,
        onSettings = openSettings,
        onMonocleConnect = { monocle.connect() },
        onMonocleDisconnect = { monocle.disconnect() },
        onSmartband = { on -> if (on) smartbandOn() else settings.setSmartband(false) },
        onBoardMic = settings::setBoardMic,
        onRelay = openRelay,
        onAdd = { withBlePermission(BlePermissions.forSearch(Build.VERSION.SDK_INT)) { addFlow.start() } },
        onConnect = { withBlePermission(BlePermissions.forConnect(Build.VERSION.SDK_INT)) { connectDisplay() } },
        onDisconnect = { lifecycleScope.launch { devices.disconnect() } },
        onForget = {
            lifecycleScope.launch {
                devices.forget()
                show(R.string.device_forgotten)
            }
        },
        onTestText = { sendTestText() },
        onOpenSettings = ::openAppSettings,
        onBluetoothOn = { turnOnBluetooth() },
        onLater = later,
        onChoose = { addFlow.choose(it) },
        onSearchAgain = { withBlePermission(BlePermissions.forSearch(Build.VERSION.SDK_INT)) { addFlow.start() } },
        onCloseAdd = { addFlow.cancel() },
    )

    /** Smartband mode shows captions as notifications, so Android 13+ must allow them first. */
    private fun smartbandOn() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            settings.setSmartband(true)
        }
    }

    private fun connectDisplay() {
        lifecycleScope.launch {
            if (devices.connect()) DeviceService.start(this@MainActivity)
        }
    }

    private fun sendTestText() {
        lifecycleScope.launch {
            val page = Page(listOf(getString(R.string.device_test_line1), getString(R.string.device_test_line2)), label = getString(R.string.device_test_label))
            show(if (devices.send(page) == SendResult.SENT) R.string.device_test_sent else R.string.device_test_failed)
        }
    }

    /** Android's page for this app, where a refused permission is allowed again. */
    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun turnOnBluetooth() {
        try {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: SecurityException) {
            // Without the nearby-devices permission Android refuses the request; its settings page still works.
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun withBlePermission(needed: List<String>, then: () -> Unit) {
        val missing = BlePermissions.missing(needed, ::granted)
        if (missing.isEmpty()) {
            then()
        } else {
            afterBlePermission = then
            asked = true
            blePermissions.launch(missing.toTypedArray())
        }
    }

    /** The banner shows only once a display is saved or the user was asked: never on a first visit. */
    private fun refreshBlePermission() {
        val missing = BlePermissions.missing(BlePermissions.forConnect(Build.VERSION.SDK_INT), ::granted).isNotEmpty()
        blePermissionMissing = missing && (devices.saved.value != null || asked)
    }

    /** True once the nearby-devices question was shown in this run of the app. */
    private var asked = false

    private fun show(@StringRes message: Int) {
        notice = message
    }

    private fun speakActions() = SpeakActions(
        onText = speak::setText,
        onSay = speak::sayText,
        onSayWarning = speak::sayWarning,
        onSayAgain = speak::sayAgain,
        onOpenTtsSettings = { openTtsSettings() },
        onSaveWarning = { if (!speak.saveWarning(it)) show(R.string.speak_problem_warning) },
        onStandardWarning = speak::useStandardWarning,
    )

    /** Android's text-to-speech settings, where voices are added. Some phones lack the page: then Settings opens. */
    private fun openTtsSettings() {
        try {
            startActivity(Intent(ACTION_TTS_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun startCaptions(language: Language) {
        val needed = buildList {
            if (!granted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (Manifest.permission.RECORD_AUDIO !in needed) {
            CaptionService.start(this, language)
            if (needed.isNotEmpty()) permissions.launch(needed.toTypedArray())
            return
        }
        pendingLanguage = language
        permissions.launch(needed.toTypedArray())
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Pages opened over the screen in front (Settings, Captions or Devices). */
    private enum class SubScreen { NONE, HISTORY, RELAY, VOICES }

    private companion object {
        /** A copy is a zip; some file providers label one only as bytes. Every file is checked before loading. */
        val COPY_TYPES = arrayOf(DataCopy.MIME, "application/octet-stream")

        /** How long a notice stays. */
        const val NOTICE_MS = 3000L

        /** Android's text-to-speech settings page; it has no public constant. */
        const val ACTION_TTS_SETTINGS = "com.android.settings.TTS_SETTINGS"
    }
}
