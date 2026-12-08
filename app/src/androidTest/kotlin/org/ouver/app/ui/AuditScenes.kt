package org.ouver.app.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import org.ouver.app.R
import org.ouver.app.datacopy.CopyMessage
import org.ouver.app.datacopy.CopyReview
import org.ouver.app.datacopy.CopyWork
import org.ouver.app.datacopy.DataCopy
import org.ouver.app.datacopy.DataCopyUi
import org.ouver.app.datacopy.CopyCounts
import org.ouver.app.datacopy.SafetyRow
import org.ouver.app.device.AddProblem
import org.ouver.app.device.AddState
import org.ouver.app.device.FoundDevice
import org.ouver.app.device.PairStep
import org.ouver.app.device.SavedDevice
import org.ouver.app.dictionary.DictEntry
import org.ouver.app.dictionary.DictTry
import org.ouver.app.dictionary.DraftTake
import org.ouver.app.dictionary.LiveUi
import org.ouver.app.dictionary.PendingWord
import org.ouver.app.dictionary.SpeakMode
import org.ouver.app.dictionary.TeachProblem
import org.ouver.app.dictionary.TeachUi
import org.ouver.app.model.ModelState
import org.ouver.app.output.MonocleState
import org.ouver.app.service.CaptionError
import org.ouver.app.service.SessionPhase
import org.ouver.app.service.SessionState
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.settings.DebugEntry
import org.ouver.app.speak.Said
import org.ouver.app.speak.SpeakUi
import org.ouver.app.speak.VoiceState
import org.ouver.app.trainer.CalibrationRefusal
import org.ouver.app.trainer.CalibrationUi
import org.ouver.app.trainer.CompareUi
import org.ouver.app.trainer.MicProblem
import org.ouver.app.trainer.TrainerMessage
import org.ouver.app.trainer.TrainerPage
import org.ouver.app.trainer.TrainerSets
import org.ouver.app.trainer.TrainerUi
import org.ouver.app.ui.design.AppFrame
import org.ouver.app.ui.design.Destination
import org.ouver.app.ui.design.Splash
import org.ouver.app.voice.EnrolState
import org.ouver.app.voice.Enrollee
import org.ouver.app.voice.KnownVoice
import org.ouver.core.datacopy.DataCopyFormat
import org.ouver.core.datacopy.SafetyCopies
import org.ouver.core.device.FailReason
import org.ouver.core.device.LinkState
import org.ouver.core.dictionary.WordQuality
import org.ouver.core.history.Conversation
import org.ouver.core.history.HistoryLine
import org.ouver.core.model.InstallError
import org.ouver.core.output.RelaySettings
import org.ouver.core.predict.ComposeState
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.DeviceKind
import org.ouver.core.protocol.Page
import org.ouver.core.speech.Language
import org.ouver.core.speech.Transcript
import org.ouver.core.trainer.TakeComparer
import org.ouver.core.trainer.TrainerLanguage
import org.ouver.core.trainer.TakeStrip
import org.ouver.core.voice.SpeakerLabel
import org.ouver.core.voice.VoiceProfile
import org.ouver.core.voice.VoiceSettings

/**
 * Every screen, sheet and dialog of the app in the states worth looking at, for the UI audit
 * (M13a-1). Test content only: the names and sentences here are fixtures, in English, and never
 * reach production code. Each scene draws one screen inside the real [AppFrame] with stateless
 * screen composables, so no controller, service, microphone or Bluetooth runs.
 *
 * A scene's [Scene.open] clicks the control that shows a sheet or dialog kept in a screen's own
 * state (it gets the label's string id and returns the node's text in the current language).
 */
class Scene(val name: String, val open: (Opener.() -> Unit)? = null, val content: @Composable () -> Unit)

/** Clicks a control by its label (text or content description) in the scene's language. */
interface Opener {
    fun click(@StringRes label: Int, vararg args: Any)

    /** The string [label] in the scene's language, for a label built from other strings. */
    fun text(@StringRes label: Int): String

    /** Whether the scene runs at a tablet size, for a control only phones have. */
    fun tablet(): Boolean

    /**
     * In portrait only, scrolls the page so the text [label] sits at the top of its scrolling parent.
     * Portrait Settings shows its categories as sections of one list, so a category scene shows its
     * section this way; landscape opens the category in its own pane and needs no scroll.
     */
    fun scrollToTopInPortrait(@StringRes label: Int)
}

/** [take] is a short recorded vowel, analysed once into a strip for the Compare page. */
class AuditScenes(private val context: Context, take: ShortArray) {
    private val noop = {}
    private val now = 1_765_000_000_000L // a fixed clock, so dates in shots never change

    // ---- Actions that do nothing: the audit only looks.
    private val captionsActions = CaptionsActions({}, {}, {}, noop, noop, noop, noop, noop)
    private val devicesActions = DevicesActions(noop, noop, noop, noop, noop, noop, noop, noop, {}, noop, noop)
    private val teachActions = TeachActions(noop, {}, {}, {}, noop, noop, noop, {}, noop)
    private val dictActions = DictionaryActions(noop, {}, noop, noop, noop, {}, {}, {}, {}, {}, noop, noop, teachActions)
    private val historyActions = HistoryActions(noop, {}, noop)
    private val relayActions = RelayActions(noop, {}, { _, _ -> }, noop)
    private val settingsActions = SettingsActions(
        {}, noop, {}, noop, noop, {}, noop, noop, noop, {}, {}, {}, noop, noop, {}, noop, noop, {}, noop, noop, noop,
    )
    private val speakActions = SpeakActions({}, noop, noop, {}, noop, {}, noop)
    private val trainerActions = TrainerActions(
        onLanguage = {}, onPage = {}, onNext = {}, onTryAgain = {}, onPractised = {}, onSkip = {}, onPractise = {},
        onSelect = {}, onRecordStep = {}, onStopStep = {}, onSaveCalibration = {}, onAllowMic = {}, onRetryMic = {},
        onVibrate = {}, onDismissMessage = {}, onAcceptNotice = {}, onShowNotice = {},
    )
    private val voicesActions = VoicesActions(noop, noop, {}, noop, { _, _ -> }, noop, noop, { _, _, _ -> }, {})

    // ---- Fixtures.
    private val ana = SpeakerLabel.Named(1, "Ana", 0xFFC7B2FF.toInt())
    private val transcript = Transcript(
        lines = listOf(
            "Good morning, how was the trip?",
            "Long, but the train was on time and the view along the coast was lovely.",
            "Shall we start with the agenda for today's meeting?",
            "Yes, I printed a copy for everyone.",
        ),
        pending = "and then we can talk about",
        speakers = listOf(ana, SpeakerLabel.Letter(0), ana, SpeakerLabel.Wearer),
    )
    private val models = Language.entries.associateWith<Language, ModelState> { ModelState.Installed }
    private val display = DeviceInfo(DeviceKind.DISPLAY, Triple(1, 0, 0), 21, 4, 128, 64, 3)
    private val savedDisplay = SavedDevice("C0:11:22:33:44:55", "Ouver display")
    private val found = listOf(FoundDevice("C0:11:22:33:44:55", "Ouver display", -48), FoundDevice("C0:11:22:33:44:66", null, -71))
    // Saved entries always hold their kept takes (DictionaryStore keeps 3); empty lists drew "0 takes".
    private fun keptTakes(id: Long) = (1..3).map { org.ouver.app.dictionary.DictTake(java.io.File("audit/$id-$it.wav"), 900L + it * 120) }
    private val entries = listOf(
        DictEntry(1, "Coffee, please", SpeakLanguage.ENGLISH, keptTakes(1), now),
        DictEntry(2, "Thank you very much", SpeakLanguage.ENGLISH, keptTakes(2), now),
        DictEntry(3, "Bom dia", SpeakLanguage.PORTUGUESE, keptTakes(3), now),
    )
    private val takes = (1..3).map { DraftTake(it.toLong(), null, null, 900L + it * 120, shortForVoice = it == 3) }
    private val conversations = listOf(
        Conversation(listOf(HistoryLine(1, now, "Good morning, how was the trip?", "Ana"), HistoryLine(2, now + 4_000, "Long, but the train was on time."))),
        Conversation(listOf(HistoryLine(3, now - 86_400_000, "The table for four is ready by the window."), HistoryLine(4, now - 86_390_000, "Thank you.", "w:"))),
    )
    private val voices = listOf(
        KnownVoice(VoiceProfile(1, "Me", true, emptyList()), 0xFF41D9C3.toInt(), now),
        KnownVoice(VoiceProfile(2, "Ana", false, emptyList()), 0xFFC7B2FF.toInt(), now),
        KnownVoice(VoiceProfile(3, "Grandfather Joaquim", false, emptyList()), 0xFF82D4FF.toInt(), now),
    )
    // A new person (only "Add a person" records others); "Ana" is already saved, so she showed twice.
    private val enrollee = Enrollee("Rita", 0xFFFFB38A.toInt(), false)
    private val counts = CopyCounts(dictionary = 12, trainer = 1, words = 340, voices = 3, history = 58)
    private val safetyEntry = SafetyCopies.Entry("safety-1765000000000-load.zip", now, SafetyCopies.Reason.LOAD)

    private val enSet = TrainerSets.load(context.assets, TrainerLanguage.EN)
    private val enWords = TrainerSets.load(context.assets, TrainerLanguage.EN, TrainerSets.practicePath(TrainerLanguage.EN))
    private val strip: TakeStrip = org.ouver.core.trainer.Strips.analyze(take).second

    // ---- Screen builders.
    @Composable
    private fun Captions(
        phase: SessionPhase = SessionPhase.LISTENING,
        t: Transcript = transcript,
        error: CaptionError? = null,
        modelStates: Map<Language, ModelState> = models,
        waitingForName: Boolean = false,
        notice: String? = null,
        match: PendingWord? = null,
        callMe: CallMeSettings = CallMeSettings(),
        speak: SpeakUi = speakIdle,
    ) = AppFrame(Destination.CAPTIONS, {}) {
        CaptionsScreen(
            Language.ENGLISH,
            SessionState(phase = phase, language = Language.ENGLISH.takeIf { phase != SessionPhase.IDLE }, transcript = t, error = error, waitingForName = waitingForName),
            modelStates,
            CaptionsUiState(rememberLazyListState(), speak, speakActions, match = match),
            captionsActions, notice, callMe,
        )
    }

    @Composable
    private fun Devices(
        saved: SavedDevice? = savedDisplay,
        link: LinkState = LinkState.Connected(display, 82),
        add: AddState = AddState.Idle,
        permissionMissing: Boolean = false,
        bluetoothOff: Boolean = false,
        monocle: MonocleState = MonocleState.NONE,
    ) = AppFrame(Destination.DEVICES, {}) {
        DevicesScreen(
            DevicesState(saved, link, Page(listOf("Good morning, how", "was the trip?")).takeIf { link is LinkState.Connected }, permissionMissing, bluetoothOff, add, null, monocle, smartband = true, relay = RelaySettings(enabled = true)),
            devicesActions,
        )
    }

    @Composable
    private fun Dictionary(
        list: List<DictEntry> = entries,
        loaded: Boolean = true,
        teach: TeachUi = TeachUi(),
        live: LiveUi = LiveUi(),
        testOpen: Boolean = false,
        listening: Boolean = false,
    ) = AppFrame(Destination.DICTIONARY, {}) {
        DictionaryScreen(
            DictionaryState(list, loaded, mapOf(2L to WordQuality(oftenUnsure = true, oddTake = null)), teach, live, SpeakMode.AFTER_PAUSE, true, testOpen, null, false, listening),
            dictActions,
        )
    }

    @Composable
    private fun Settings(page: SettingsPage, copy: DataCopyUi = DataCopyUi(counts = counts, dataBytes = 48_300_000, modelBytes = 92_000_000, lastSavedMs = now), debug: Boolean = false) =
        AppFrame(Destination.SETTINGS, {}) {
            SettingsScreen(
                SettingsState(
                    page = page, licence = 0, languages = 2, voices = 3, wearerWithoutModel = false,
                    callMe = CallMeSettings(enabled = true, name = "Joana", others = "Jo"), smartband = true, relay = RelaySettings(enabled = true),
                    copy = copy, version = "0.1.0", debug = if (debug) DebugEntry("Recording mode", "Record speech for tuning", "debug", noop) else null, notice = null,
                ),
                settingsActions,
            )
        }

    // Speaking under the captions (M13a-5): nothing typed yet, then a phrase being typed.
    private val speakIdle = SpeakUi(
        loading = false, voice = VoiceState.READY,
        recent = listOf(Said("Thank you, see you tomorrow", now), Said("Where is the nearest pharmacy?", now - 60_000)),
        warning = "I am deaf. Please face me and speak clearly.",
    )
    private val speakTyping = speakIdle.copy(compose = ComposeState(text = "Could you write the address down for me ", word = "please"))
    // What the user typed and the phone said shows as their own line.
    private val saidTranscript = transcript.copy(
        lines = transcript.lines + "Could you write the address down for me please",
        speakers = transcript.speakers + SpeakerLabel.Typed,
    )

    @Composable
    private fun Trainer(ui: TrainerUi) = AppFrame(Destination.TRAINER, {}) { TrainerScreen(ui, trainerActions) }

    private val trainerBase = TrainerUi(loaded = true, set = enSet, words = enWords, exercise = enSet?.exercises?.firstOrNull())

    @Composable
    private fun Voices(model: ModelState = ModelState.Installed, list: List<KnownVoice> = voices, enrol: EnrolState = EnrolState.Idle) =
        AppFrame(Destination.DEVICES, {}) { VoicesScreen(VoicesState(model, VoiceSettings(showChanges = true, showNames = true), list, enrol), voicesActions) }

    /** All scenes, in a fixed order; names are `screen_state` (no hyphen: the pixel diff splits on it). */
    fun all(): List<Scene> = listOf(
        Scene("splash") { Splash(onDone = {}) },
        // Captions
        Scene("captions_listening") { Captions() },
        Scene("captions_idle_empty") { Captions(phase = SessionPhase.IDLE, t = Transcript()) },
        Scene("captions_paused_text") { Captions(phase = SessionPhase.IDLE, t = transcript.copy(pending = "")) },
        Scene("captions_loading") { Captions(phase = SessionPhase.LOADING, t = Transcript()) },
        Scene("captions_error_mic") { Captions(phase = SessionPhase.IDLE, t = Transcript(), error = CaptionError.MIC_PERMISSION) },
        Scene("captions_model_missing") { Captions(phase = SessionPhase.IDLE, t = Transcript(), modelStates = models + (Language.ENGLISH to ModelState.NotInstalled)) },
        Scene("captions_model_downloading") { Captions(phase = SessionPhase.IDLE, t = Transcript(), modelStates = models + (Language.ENGLISH to ModelState.Downloading(0.42f))) },
        Scene("captions_model_failed") { Captions(phase = SessionPhase.IDLE, t = Transcript(), modelStates = models + (Language.ENGLISH to ModelState.Failed(InstallError.NETWORK))) },
        Scene("captions_waiting_name") { Captions(waitingForName = true, callMe = CallMeSettings(enabled = true, name = "Joana")) },
        Scene("captions_match") { Captions(match = PendingWord(1, "Coffee, please", SpeakLanguage.ENGLISH, 87, confirm = true, secondsLeft = 3)) },
        Scene("captions_notice") { Captions(notice = context.getString(R.string.coming_later)) },
        // M13a-5: the open language menu (a popup window; the audit checks every root). Phone portrait
        // names the language only in the globe button's description; the other sizes show a chip.
        Scene("captions_language_menu", open = {
            val english = text(Messages.language(Language.ENGLISH))
            try { click(R.string.captions_language_button, english) } catch (e: AssertionError) { click(Messages.language(Language.ENGLISH)) }
        }) { Captions(phase = SessionPhase.IDLE) },
        Scene("callme_sheet") { Captions();CallMeSheet(CallMeSettings(enabled = true, name = "Joana", others = "Jo, Jojo"), {}, noop) },
        // Speaking under the captions (M13a-5: the Speak page joined Captions)
        Scene("captions_speak_typing") { Captions(speak = speakTyping) },
        Scene("captions_speak_said") { Captions(t = saidTranscript.copy(pending = "")) },
        Scene("captions_speak_loading") { Captions(speak = SpeakUi()) },
        Scene("captions_speak_no_voice") { Captions(speak = speakTyping.copy(voice = VoiceState.NO_VOICE)) },
        Scene("captions_speak_no_engine") { Captions(speak = speakIdle.copy(voice = VoiceState.NO_ENGINE)) },
        // A long press opens it in the app; the scene draws it over Captions, like the "Call me" sheet.
        Scene("captions_warning_sheet") { Captions(); WarningSheet(speakIdle, speakActions, noop) },
        // Dictionary
        Scene("dictionary_list") { Dictionary() },
        Scene("dictionary_empty") { Dictionary(list = emptyList()) },
        Scene("dictionary_loading") { Dictionary(list = emptyList(), loaded = false) },
        Scene("dictionary_teach_new") { Dictionary(teach = TeachUi(open = true)) },
        Scene("dictionary_language_menu", open = { click(SpeakLanguage.ENGLISH.label()) }) { Dictionary(teach = TeachUi(open = true)) },
        Scene("dictionary_teach_takes") { Dictionary(teach = TeachUi(open = true, text = "Coffee, please", takes = takes, shortWarning = true)) },
        Scene("dictionary_teach_recording") { Dictionary(teach = TeachUi(open = true, text = "Coffee, please", takes = takes.take(1), recordingAt = 1, levels = List(40) { (it % 7) / 7f })) },
        Scene("dictionary_teach_problem") { Dictionary(teach = TeachUi(open = true, text = "Coffee, please", takes = takes.take(2), problem = TeachProblem.DUPLICATE)) },
        Scene("dictionary_word") { Dictionary(teach = TeachUi(open = true, editing = 1, text = "Coffee, please", takes = takes)) },
        Scene("dictionary_word_delete", open = { clickAny(R.string.dictionary_delete_word, R.string.dictionary_delete) }) {
            Dictionary(teach = TeachUi(open = true, editing = 1, text = "Coffee, please", takes = takes))
        },
        Scene("dictionary_test") { Dictionary(testOpen = true, listening = true, live = LiveUi(tries = listOf(DictTry.Matched("Coffee, please", 91, now), DictTry.Unsure(now - 5_000)))) },
        // Trainer
        Scene("trainer_loading") { Trainer(TrainerUi()) },
        Scene("trainer_practice") { Trainer(trainerBase) },
        Scene("trainer_practice_listening") { Trainer(trainerBase.copy(listening = true)) },
        Scene("trainer_practice_mic_denied") { Trainer(trainerBase.copy(mic = MicProblem.DENIED)) },
        Scene("trainer_practice_message") { Trainer(trainerBase.copy(message = TrainerMessage.SAVE_FAILED)) },
        Scene("trainer_notice") { Trainer(trainerBase.copy(notice = true)) },
        Scene("trainer_calibration") { Trainer(trainerBase.copy(page = TrainerPage.CALIBRATION)) },
        Scene("trainer_calibration_refused") {
            Trainer(trainerBase.copy(page = TrainerPage.CALIBRATION, calibration = CalibrationUi(step = CalibrationUi.STEPS.size - 1, refusal = CalibrationRefusal.Alike("s", "sh"))))
        },
        Scene("trainer_map") { Trainer(trainerBase.copy(page = TrainerPage.MAP)) },
        Scene("trainer_words") { Trainer(trainerBase.copy(page = TrainerPage.WORDS)) },
        Scene("trainer_compare") {
            val ex = trainerBase.exercise
            Trainer(
                if (ex == null) trainerBase else trainerBase.copy(
                    page = TrainerPage.COMPARE,
                    compare = CompareUi(exercise = ex, loading = false, take = strip, referenceStrip = strip, referenceAtMs = now, comparison = TakeComparer.compare(strip, strip)),
                ),
            )
        },
        Scene("trainer_compare_no_best") {
            val ex = trainerBase.exercise
            Trainer(if (ex == null) trainerBase else trainerBase.copy(page = TrainerPage.COMPARE, compare = CompareUi(exercise = ex, loading = false, take = strip, noBest = true, modelOffered = true)))
        },
        // Devices
        Scene("devices_connected") { Devices() },
        Scene("devices_display_menu", open = { click(R.string.device_more) }) { Devices() },
        Scene("devices_none") { Devices(saved = null, link = LinkState.Disconnected) },
        Scene("devices_connecting") { Devices(link = LinkState.Connecting) },
        Scene("devices_reconnecting") { Devices(link = LinkState.Reconnecting(3)) },
        Scene("devices_needs_update") { Devices(link = LinkState.Failed(FailReason.NEEDS_UPDATE)) },
        Scene("devices_permission") { Devices(saved = null, link = LinkState.Disconnected, permissionMissing = true) },
        Scene("devices_bluetooth_off") { Devices(link = LinkState.Disconnected, bluetoothOff = true, monocle = MonocleState.CONNECTED) },
        Scene("devices_add_searching") { Devices(saved = null, link = LinkState.Disconnected, add = AddState.Searching(found, searching = true)) },
        Scene("devices_add_pairing") { Devices(saved = null, link = LinkState.Disconnected, add = AddState.Pairing(found[0], PairStep.CODE)) },
        Scene("devices_add_problem") { Devices(saved = null, link = LinkState.Disconnected, add = AddState.Problem(AddProblem.PAIR_TIMED_OUT)) },
        // Voices (opens over Devices)
        Scene("voices_list") { Voices() },
        Scene("voices_empty") { Voices(list = emptyList()) },
        Scene("voices_model_missing") { Voices(model = ModelState.NotInstalled, list = emptyList()) },
        Scene("voices_recording") { Voices(enrol = EnrolState.Recording(enrollee, kept = 2, listening = true, tooShort = true)) },
        Scene("voices_saved") { Voices(enrol = EnrolState.Saved(enrollee, 2)) },
        Scene("voices_consent_sheet", open = { click(R.string.voices_add_person) }) { Voices() },
        Scene("voices_rename_sheet", open = { click(R.string.voices_rename_who, "Ana") }) { Voices() },
        Scene("voices_delete_dialog", open = { click(R.string.voices_delete_who, "Ana") }) { Voices() },
        // History and Relay (open over Settings)
        Scene("history_list") { AppFrame(Destination.SETTINGS, {}) { HistoryScreen(HistoryState(conversations, "", true), historyActions) } },
        Scene("history_empty") { AppFrame(Destination.SETTINGS, {}) { HistoryScreen(HistoryState(emptyList(), "", true), historyActions) } },
        Scene("history_no_results") { AppFrame(Destination.SETTINGS, {}) { HistoryScreen(HistoryState(emptyList(), "pharmacy", true), historyActions) } },
        Scene("history_clear_dialog", open = { click(R.string.history_clear) }) {
            AppFrame(Destination.SETTINGS, {}) { HistoryScreen(HistoryState(conversations, "", true), historyActions) }
        },
        Scene("relay_no_access") { AppFrame(Destination.SETTINGS, {}) { RelayScreen(RelayState(RelaySettings(), false, emptyList()), relayActions) } },
        Scene("relay_apps") {
            val apps = listOf(RelayApp("com.example.messages", "Messages", null), RelayApp("com.example.mail", "Mail", null), RelayApp("com.example.calendar", "Calendar and reminders", null))
            AppFrame(Destination.SETTINGS, {}) { RelayScreen(RelayState(RelaySettings(enabled = true, apps = setOf("com.example.messages")), true, apps), relayActions) }
        },
        // Settings pages
        Scene("settings_list") { Settings(SettingsPage.LIST, debug = true) },
        Scene("settings_captions", { scrollToTopInPortrait(R.string.settings_group_captions) }) { Settings(SettingsPage.CAPTIONS) },
        Scene("settings_outputs", { scrollToTopInPortrait(R.string.settings_group_outputs) }) { Settings(SettingsPage.OUTPUTS) },
        Scene("settings_relay", { scrollToTopInPortrait(R.string.settings_group_relay) }) { Settings(SettingsPage.RELAY) },
        Scene("settings_data") { Settings(SettingsPage.DATA, DataCopyUi(counts = counts, dataBytes = 48_300_000, modelBytes = 92_000_000, lastSavedMs = now, safety = listOf(SafetyRow(safetyEntry, 47_900_000)))) },
        Scene("settings_data_saving") { Settings(SettingsPage.DATA, DataCopyUi(counts = counts, work = CopyWork.SAVING)) },
        Scene("settings_data_failed") { Settings(SettingsPage.DATA, DataCopyUi(counts = counts, message = CopyMessage.LoadFailed(DataCopy.LoadFailure.NO_SPACE))) },
        Scene("settings_data_refused") { Settings(SettingsPage.DATA, DataCopyUi(counts = counts, message = CopyMessage.Refused(DataCopyFormat.Refusal.NOT_A_COPY))) },
        Scene("settings_copy_review") { Settings(SettingsPage.DATA, DataCopyUi(counts = counts, review = CopyReview(now, 2, counts, null))) },
        Scene("settings_about", { scrollToTopInPortrait(R.string.settings_group_about) }) { Settings(SettingsPage.ABOUT) },
        Scene("settings_privacy") { Settings(SettingsPage.PRIVACY) },
        Scene("settings_privacy_full") { Settings(SettingsPage.PRIVACY_FULL) },
        Scene("settings_attribution") { Settings(SettingsPage.ATTRIBUTION) },
        Scene("settings_licence") { Settings(SettingsPage.LICENCE) },
    )
}

/** Clicks the first of [labels] found on screen. */
fun Opener.clickAny(@StringRes vararg labels: Int) {
    var last: Throwable? = null
    for (l in labels) {
        try { click(l); return } catch (e: AssertionError) { last = e } catch (e: IllegalStateException) { last = e }
    }
    throw last ?: IllegalStateException("no label")
}
