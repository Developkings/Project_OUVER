package org.ouver.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.ouver.app.device.DeviceManager
import org.ouver.app.dictionary.DictionaryLive
import org.ouver.app.dictionary.DictionarySettings
import org.ouver.app.dictionary.DictionaryStore
import org.ouver.app.dictionary.WordTeacher
import org.ouver.app.device.KableLink
import org.ouver.app.history.HistoryStore
import org.ouver.app.model.ModelRepository
import org.ouver.app.output.DisplayOutput
import org.ouver.app.output.MonocleLink
import org.ouver.app.output.OutputHub
import org.ouver.app.output.SmartbandOutput
import org.ouver.app.output.UsbMonocle
import org.ouver.app.settings.FeatureSettings
import org.ouver.app.speak.AndroidSpeaker
import org.ouver.app.speak.LearnedWordStore
import org.ouver.app.speak.SpeakController
import org.ouver.app.speak.SpeakSettings
import org.ouver.app.service.CaptionService
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.app.trainer.AndroidHaptics
import org.ouver.app.trainer.AndroidModelVoice
import org.ouver.app.trainer.TrainerController
import org.ouver.app.trainer.TrainerSets
import org.ouver.app.trainer.TrainerSettings
import org.ouver.app.voice.VoiceEnroller
import org.ouver.app.voice.VoiceStore
import org.ouver.core.device.PeripheralLink
import org.ouver.core.trainer.ProgressStore
import java.io.File

/** App-wide single instances, created on first use with the application context. */
object AppGraph {
    @Volatile
    private var models: ModelRepository? = null

    @Volatile
    private var devices: DeviceManager? = null

    /**
     * Makes the link to a device. Instrumented tests put the fake peripheral here; nothing else
     * changes it. Read at each connect, so a test may set it after the app has started.
     */
    @Volatile
    var linkFactory: (address: String, scope: CoroutineScope) -> PeripheralLink = { address, scope -> KableLink(address, scope) }

    fun models(context: Context): ModelRepository =
        models ?: synchronized(this) {
            models ?: ModelRepository(modelRoot(context), choice = settings(context)).also { models = it }
        }

    fun devices(context: Context): DeviceManager =
        devices ?: synchronized(this) {
            devices ?: DeviceManager(context.applicationContext, { address, scope -> linkFactory(address, scope) }).also { devices = it }
        }

    @Volatile
    private var settings: FeatureSettings? = null

    @Volatile
    private var history: HistoryStore? = null

    @Volatile
    private var monocle: UsbMonocle? = null

    @Volatile
    private var outputs: OutputHub? = null

    /** The USB monocle's link, shared by the monocle finder and the caption outputs. */
    val monocleLink = MonocleLink()

    @Volatile
    private var voices: VoiceStore? = null

    fun voices(context: Context): VoiceStore =
        voices ?: synchronized(this) {
            voices ?: VoiceStore(context).also { voices = it }
        }

    @Volatile
    private var enroller: VoiceEnroller? = null

    /** One for the app, so rotating or reopening the Voices page keeps an enrolment's place. */
    fun enroller(context: Context): VoiceEnroller =
        enroller ?: synchronized(this) {
            enroller ?: models(context).let { m ->
                VoiceEnroller(voices(context), m::speakerDir, { VoskSpeechEngine(m::modelDir) })
            }.also { enroller = it }
        }

    fun settings(context: Context): FeatureSettings =
        settings ?: synchronized(this) {
            settings ?: FeatureSettings(context).also { settings = it }
        }

    fun history(context: Context): HistoryStore =
        history ?: synchronized(this) {
            history ?: HistoryStore(context).also { history = it }
        }

    fun monocle(context: Context): UsbMonocle =
        monocle ?: synchronized(this) {
            monocle ?: UsbMonocle(context, monocleLink).also { monocle = it }
        }

    fun outputs(context: Context): OutputHub =
        outputs ?: synchronized(this) {
            outputs ?: OutputHub(
                display = DisplayOutput(devices(context)),
                monocle = monocleLink,
                smartband = SmartbandOutput(context),
                smartbandOn = settings(context).smartband,
            ).also { outputs = it }
        }

    @Volatile
    private var speak: SpeakController? = null

    /** The app controller's scope, kept so a test can stop it (see [dropSpeakForTest]). */
    private var speakScope: CoroutineScope? = null

    /** Speaking for the user (M07a): one for the app, so keys keep working on every screen. */
    fun speak(context: Context): SpeakController =
        speak ?: synchronized(this) {
            speak ?: context.applicationContext.let { app ->
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { speakScope = it }
                SpeakController(app, devices(app), SpeakSettings(app), words(app), AndroidSpeaker(app), scope)
            }.also { speak = it }
        }

    @Volatile
    private var words: LearnedWordStore? = null

    /** Learned words (M07a): one store for the app, so the data copy reads and closes the same file. */
    fun words(context: Context): LearnedWordStore =
        words ?: synchronized(this) {
            words ?: LearnedWordStore(context.applicationContext).also { words = it }
        }

    /**
     * Closes every database before the data copy replaces their files (M11). Each store opens its file
     * again on its next use; the app restarts right after a load, so no screen keeps old data.
     */
    suspend fun closeStores() {
        // Only stores already made: making one here would open its file in the middle of the swap.
        history?.close()
        voices?.close()
        words?.close()
        dictionary?.close()
    }

    /**
     * Test hook: stops the app's Speak controller, which outlives MainActivity, so a test that builds
     * its own controller is the only one answering device keys. The next [speak] call makes a new one.
     */
    @VisibleForTesting
    fun dropSpeakForTest() = synchronized(this) {
        speakScope?.cancel()
        speakScope = null
        speak = null
    }

    @Volatile
    private var dictionary: DictionaryStore? = null

    @Volatile
    private var dictionarySettings: DictionarySettings? = null

    @Volatile
    private var dictionaryLive: DictionaryLive? = null

    @Volatile
    private var teacher: WordTeacher? = null

    /** The sound dictionary's words and recordings (M08). */
    fun dictionary(context: Context): DictionaryStore =
        dictionary ?: synchronized(this) {
            dictionary ?: DictionaryStore(context).also { dictionary = it }
        }

    fun dictionarySettings(context: Context): DictionarySettings =
        dictionarySettings ?: synchronized(this) {
            dictionarySettings ?: DictionarySettings(context).also { dictionarySettings = it }
        }

    /** Matching while captions run, and the word waiting to be spoken; shared by the service and the screens. */
    fun dictionaryLive(context: Context): DictionaryLive =
        dictionaryLive ?: synchronized(this) {
            dictionaryLive ?: context.applicationContext.let { app ->
                // The Speak controller (word list, voice, device keys) is made only when a word is said,
                // not each time captions start.
                DictionaryLive(dictionary(app), dictionarySettings(app), { text, language -> speak(app).sayPhrase(text, language) })
            }.also { dictionaryLive = it }
        }

    /** One for the app, so rotating or reopening Teach keeps the takes recorded so far. */
    fun teacher(context: Context): WordTeacher =
        teacher ?: synchronized(this) {
            teacher ?: WordTeacher(dictionary(context), wearerRecorded = { voices(context).voices.value.any { it.isWearer } })
                .also { teacher = it }
        }

    @Volatile
    private var trainer: TrainerController? = null

    /** The speech trainer (M09a): one for the app, so rotating keeps the sound, the result and the step. */
    fun trainer(context: Context): TrainerController =
        trainer ?: synchronized(this) {
            trainer ?: context.applicationContext.let { app ->
                TrainerController(
                    store = ProgressStore(File(app.filesDir, org.ouver.app.datacopy.DataCopy.TRAINER_DIR)),
                    loadSet = { TrainerSets.load(app.assets, it) },
                    settings = TrainerSettings(app),
                    haptics = AndroidHaptics(app),
                    hasMic = { ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
                    // Captions and the trainer both need the microphone.
                    beforeListen = { CaptionService.stop(app) },
                    loadWords = { TrainerSets.load(app.assets, it, TrainerSets.practicePath(it)) },
                    modelVoice = AndroidModelVoice(app),
                    textOf = { TrainerSets.text(app, it) },
                )
            }.also { trainer = it }
        }

    /** Models live in app-specific internal storage, which needs no permission. */
    fun modelRoot(context: Context): File = File(context.applicationContext.filesDir, "models")
}
