package org.ouver.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.audio.CaptionMic
import org.ouver.core.audio.BoardAudioSource
import org.ouver.core.audio.BoardMicrophoneException
import org.ouver.core.audio.GatedAudioSource
import org.ouver.core.audio.LoudnessGate
import org.ouver.core.output.NewLineBuzz
import org.ouver.core.output.Shown
import org.ouver.core.speech.AudioSource
import org.ouver.core.speech.CallMe
import org.ouver.core.speech.Caption
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.app.audio.MicrophoneUnavailableException
import org.ouver.app.speech.ModelMissingException
import org.ouver.app.speech.StartTiming
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.app.ui.MainActivity
import org.ouver.app.voice.VoiceRouter
import org.ouver.app.voice.WearerSpeech
import org.ouver.core.dictionary.DictionaryGate
import org.ouver.core.speech.Language
import org.ouver.core.voice.SpeakerDecision
import org.ouver.core.voice.SpeakerPrefix
import java.io.File
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * Runs live captions as a foreground service of type microphone, so they continue with the screen
 * off or the app in the background. Android allows starting it only while the app is visible, so
 * only the captions screen starts it.
 */
class CaptionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: VoskSpeechEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var language: Language? = null

    /** The gate of the running audio stream; read only for the status dump. */
    @Volatile
    private var gate: LoudnessGate? = null

    /** Set while "Call me" mode is on; touched on the main thread only. */
    private var callMe: CallMe? = null

    /** Applies the voice settings to captions (M04c); touched on the main thread only. */
    private var router: VoiceRouter? = null

    /** The start that is running, so a voice setting that needs the speaker model can restart it. */
    private var lastIntent: Intent? = null

    /** Speaker model folder and clip keeping the running recognition was started with. */
    private var runVoice: Pair<File?, Boolean> = null to false

    /** The microphone the running recognition hears; null for a debug build's test recording. */
    private var runMic: CaptionMic? = null

    /** Final captions that got a speaker label; a count for the status dump. */
    private var labelled = 0

    /** Shown sentences handed to the sound dictionary; a count for the status dump, never the audio. */
    private var dictionaryClips = 0

    /** When a new caption line may buzz; asked only with "Vibrate" on and the screen off (M13a-5). */
    private val buzz = NewLineBuzz()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val language = intent?.getStringExtra(EXTRA_LANGUAGE)?.let(Language::fromTag)
        if (language != null) {
            StartTiming.begin(intent.getLongExtra(EXTRA_TAP_TIME, SystemClock.elapsedRealtime()))
            StartTiming.mark("service")
        }
        if (language == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            CaptionSession.fail(CaptionError.MIC_PERMISSION)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        } catch (e: RuntimeException) {
            // Refused when the app is not visible, or when the microphone permission was withdrawn.
            CaptionSession.fail(CaptionError.SERVICE_START)
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        startCaptions(language, intent)
        // Not restarted by the system: the microphone may not be started from the background.
        return START_NOT_STICKY
    }

    private fun startCaptions(language: Language, intent: Intent) {
        this.language = language
        buzz.reset()
        val models = AppGraph.models(this)
        val engine = engine ?: VoskSpeechEngine(models::modelDir).also { created ->
            engine = created
            scope.launch { created.results.collect(::onCaption) }
            scope.launch { AppGraph.settings(this@CaptionService).callMe.collect(::useCallMe) }
            val voiceRouter = VoiceRouter(created::takeClip).also { router = it }
            // The wearer's hidden sentences also go to the sound dictionary (M08); it ignores them while off.
            scope.launch { WearerSpeech.clips.collect { AppGraph.dictionaryLive(this@CaptionService).hear(it.samples) } }
            scope.launch {
                // Known voices and settings change the labels at once; a deleted voice is never named again.
                combine(
                    AppGraph.voices(this@CaptionService).voices,
                    AppGraph.settings(this@CaptionService).voice,
                    models.speaker,
                    AppGraph.dictionaryLive(this@CaptionService).active,
                ) { voices, settings, _, _ -> voices to settings }.collect { (voices, settings) ->
                    voiceRouter.update(voices, settings)
                    // The speaker model is loaded at start: a setting that turns it on or off restarts the run.
                    val now = lastIntent
                    if (now != null && created.state.value != VoskSpeechEngine.State.IDLE && voiceModel() != runVoice) {
                        this@CaptionService.language?.let { startCaptions(it, now) }
                    }
                }
            }
            scope.launch {
                // Back to waiting for the name after a quiet minute, even when no captions come.
                while (isActive) {
                    delay(CALL_ME_TICK_MS)
                    val mode = callMe ?: continue
                    if (mode.tick(System.currentTimeMillis()) == CallMe.State.WAITING) CaptionSession.waitingForName(true)
                }
            }
            scope.launch {
                // Choosing the other microphone, or the display's link being kept or dropped, moves the
                // running captions to the microphone that now applies (M06).
                val devices = AppGraph.devices(this@CaptionService)
                combine(AppGraph.settings(this@CaptionService).boardMic, devices.saved, devices.active) { _, _, _ -> captionMic() }
                    .collect { mic ->
                        val now = lastIntent
                        val running = runMic
                        if (now != null && running != null && mic != running && created.state.value != VoskSpeechEngine.State.IDLE) {
                            this@CaptionService.language?.let { startCaptions(it, now) }
                        }
                    }
            }
            scope.launch(Dispatchers.IO) { AppGraph.history(this@CaptionService).prune() }
            scope.launch {
                var started = false
                created.state.collect { state ->
                    when (state) {
                        VoskSpeechEngine.State.LOADING -> {
                            started = true
                            CaptionSession.phase(SessionPhase.LOADING)
                        }
                        VoskSpeechEngine.State.LISTENING -> CaptionSession.phase(SessionPhase.LISTENING)
                        // The run ended (audio ran out or it failed): the service has nothing left to do.
                        VoskSpeechEngine.State.IDLE -> if (started) stopSelf()
                    }
                }
            }
            scope.launch {
                created.failure.filterNotNull().collect { failure ->
                    CaptionSession.fail(errorFor(failure))
                    stopSelf()
                }
            }
        }
        CaptionSession.begin(language)
        CaptionSession.waitingForName(callMe?.state == CallMe.State.WAITING)
        val source = captionSource(intent)
        val voice = voiceModel()
        engine.speakerDir = voice.first
        engine.keepClips = voice.second
        engine.timed = true
        runVoice = voice
        lastIntent = intent
        engine.start(source, language)
    }

    /**
     * The audio captions hear. The phone's microphone passes the loudness gate, which lets only speech
     * through, with a pre-roll so the first word is whole; in silence the recogniser gets nothing to do.
     * The display's microphone (M06) needs no gate: the board sends audio only while it hears speech,
     * with its own pre-roll. A debug build's test recording comes first, gated like the phone's.
     */
    private fun captionSource(intent: Intent): AudioSource {
        TestAudio.sourceFor(this, intent)?.let {
            runMic = null
            return GatedAudioSource(micTimed(it)) { g -> gate = g }
        }
        val mic = captionMic()
        runMic = mic
        if (mic == CaptionMic.BOARD) {
            gate = null
            return micTimed(BoardAudioSource(AppGraph.devices(this)))
        }
        return GatedAudioSource(micTimed(MicrophoneAudioSource())) { gate = it }
    }

    private fun captionMic(): CaptionMic {
        val devices = AppGraph.devices(this)
        return CaptionMic.choose(AppGraph.settings(this).boardMic.value, devices.saved.value != null, devices.active.value)
    }

    /** [raw] with its first frame, the microphone being open, marked in the start timing log. */
    private fun micTimed(raw: AudioSource): AudioSource = object : AudioSource {
        override val frames = flow {
            var first = true
            raw.frames.collect {
                if (first) { first = false; StartTiming.mark("micOpen") }
                emit(it)
            }
        }
    }

    /**
     * The speaker model runs only when a voice setting is on, or the sound dictionary listens and the
     * wearer's voice is recorded (to hear only them), and the model is installed. Sentence audio is kept
     * only while "Hide my own speech" is on or the dictionary listens.
     */
    private fun voiceModel(): Pair<File?, Boolean> {
        val settings = AppGraph.settings(this).voice.value
        val dictionary = AppGraph.dictionaryLive(this).active.value
        val wearer = AppGraph.voices(this).voices.value.any { it.isWearer }
        val dir = if (settings.any || (dictionary && wearer)) AppGraph.models(this).speakerDir() else null
        return dir to ((dir != null && settings.hideWearer) || dictionary)
    }

    /**
     * A shown sentence goes to the sound dictionary when it may hear it: with the wearer's voice
     * recorded, only a sentence clearly in their voice (DictionaryGate).
     */
    private fun offerToDictionary(caption: Caption) {
        val live = AppGraph.dictionaryLive(this)
        if (!caption.isFinal || !live.active.value) return
        val profiles = AppGraph.voices(this).voices.value.map { it.profile }
        if (!DictionaryGate.accepts(caption.voice, profiles)) return
        engine?.takeClip(caption.timeMs)?.let {
            dictionaryClips++
            live.hear(it.samples)
        }
    }

    /**
     * Every caption passes here: the voice settings route it (the wearer's own speech leaves here for
     * WearerSpeech), Call me filters it, then the screen, the history and the outputs get it.
     */
    private fun onCaption(caption: Caption) {
        val decision = router?.route(caption, System.currentTimeMillis()) ?: SpeakerDecision.Show(null)
        // While the wearer's speech is hidden, live lines wait for the sentence's end (M04d).
        if (decision == SpeakerDecision.Hold) return
        if (decision !is SpeakerDecision.Show) {
            // The wearer's sentence: its live line goes from the screen and the outputs.
            CaptionSession.dropPending()
            AppGraph.outputs(this).offer(Shown("", isFinal = false))
            return
        }
        offerToDictionary(caption)
        val label = decision.label
        if (label != null) labelled++
        val mode = callMe
        var buzzed = false
        val shown = if (mode == null) {
            caption
        } else {
            val wasWaiting = mode.state == CallMe.State.WAITING
            val accepted = mode.accept(caption, System.currentTimeMillis()) ?: return
            if (wasWaiting) {
                CaptionSession.waitingForName(false)
                vibrateOnce()
                buzzed = true
            }
            accepted
        }
        CaptionSession.caption(shown, label)
        // The buzz rule sees every line, so its state is right when the screen goes off; Call me's own buzz counts.
        val newLine = buzz.onCaption(shown.text, shown.isFinal, label, SystemClock.elapsedRealtime())
        if (newLine && !buzzed && AppGraph.settings(this).vibrate.value && !screenOn()) vibrateOnce()
        if (shown.isFinal) AppGraph.history(this).add(shown.text, language?.tag.orEmpty(), label?.encode())
        AppGraph.outputs(this).offer(Shown(shown.text, shown.isFinal, speakerPrefix().of(label)))
    }

    /** The display and monocle show the speaker's label as the phone does, in the app's language. */
    private fun speakerPrefix() = SpeakerPrefix(
        getString(R.string.voice_speaker_letter),
        getString(R.string.voice_you),
        getString(R.string.output_speaker_prefix),
    )

    /** Turns Call me on, off, or to new names while captions run. */
    private fun useCallMe(settings: CallMeSettings) {
        callMe = if (settings.active) CallMe(settings.names) else null
        CaptionSession.waitingForName(callMe != null && CaptionSession.state.value.phase != SessionPhase.IDLE)
    }

    private fun screenOn() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    private fun vibrateOnce() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createOneShot(VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(VIBRATE_MS)
        }
    }

    private fun errorFor(failure: Throwable): CaptionError = when (failure) {
        is ModelMissingException -> CaptionError.MODEL_MISSING
        is MicrophoneUnavailableException, is BoardMicrophoneException -> CaptionError.MIC_UNAVAILABLE
        is SecurityException -> CaptionError.MIC_PERMISSION
        else -> CaptionError.ENGINE
    }

    /**
     * `adb shell dumpsys activity service org.ouver.app/.service.CaptionService` prints the session's
     * progress for tests. Counts and times only: recognised words never leave the app this way.
     */
    override fun dump(fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        val s = CaptionSession.state.value
        val g = gate
        writer.println(
            "ouver-captions phase=${s.phase} language=${s.language?.tag} finals=${s.finalCount} " +
                "audioMs=${s.audioMs} wakeLock=${wakeLock?.isHeld == true} error=${s.error} " +
                "gateOpen=${g?.isOpen} gateIn=${g?.samplesIn} gateOut=${g?.samplesOut} " +
                "callMe=${callMe?.state ?: "OFF"} speakerModel=${runVoice.first != null} " +
                "labelled=$labelled wearerSentences=${WearerSpeech.count} " +
                "dictionary=${AppGraph.dictionaryLive(this).active.value} dictionaryClips=$dictionaryClips",
        )
    }

    override fun onDestroy() {
        engine?.close()
        engine = null
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        CaptionSession.end()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        // Held only while captions run; released in onDestroy.
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ouver:captions").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel_captions), NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.notification_channel_captions_description) }
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CaptionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        // The notification never shows recognised words: it can appear on the lock screen.
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_listening)
            .setContentTitle(getString(R.string.notification_listening_title))
            .setContentText(getString(R.string.notification_listening_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.notification_stop), stop)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "captions"
        private const val NOTIFICATION_ID = 1
        private const val CALL_ME_TICK_MS = 1_000L
        private const val VIBRATE_MS = 150L
        const val EXTRA_LANGUAGE = "org.ouver.app.extra.LANGUAGE"
        const val ACTION_STOP = "org.ouver.app.action.STOP"
        /** When the user tapped start (elapsed realtime), for the start timing log (M09e). */
        private const val EXTRA_TAP_TIME = "org.ouver.app.extra.TAP_TIME"

        /** Starts captions. Call only while the app is visible. */
        fun start(context: Context, language: Language) {
            val intent = Intent(context, CaptionService::class.java).putExtra(EXTRA_LANGUAGE, language.tag)
                .putExtra(EXTRA_TAP_TIME, SystemClock.elapsedRealtime())
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CaptionService::class.java))
        }
    }
}
