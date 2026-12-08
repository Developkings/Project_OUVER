package org.ouver.app.voice

import android.Manifest
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.speech.VoiceFixtures
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.app.ui.MainActivity
import org.ouver.core.speech.Language
import org.ouver.core.voice.VoiceRules

/**
 * M04c Done when 4, second half, and the enrolment failure paths: no other person without the consent
 * notice, a sentence too short, cancelled, and the app closed mid-enrolment. Real audio and models.
 */
@RunWith(AndroidJUnit4::class)
class VoiceEnrolTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val testContext = instrumentation.context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var store: VoiceStore
    private lateinit var enroller: VoiceEnroller

    /** Every engine the enroller made, so a test can see the microphone was let go. */
    private val engines = java.util.Collections.synchronizedList(mutableListOf<VoskSpeechEngine>())

    @Before
    fun setUp() = runBlocking {
        val installer = VoiceFixtures.installModels(app)
        app.deleteDatabase(FILE)
        store = VoiceStore(app, scope = scope, fileName = FILE)
        enroller = VoiceEnroller(
            store,
            speakerDir = { installer.modelDir(org.ouver.core.model.ModelCatalog.speaker.folder) },
            newEngine = { VoskSpeechEngine { if (installer.isInstalled(it)) installer.modelDir(it) else null }.also { engines += it } },
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            withContext(Dispatchers.Main) { enroller.cancel() }
            store.close()
        }
        scope.cancel()
        app.deleteDatabase(FILE)
    }

    private fun audio(vararg files: String) = VoiceFixtures.source(VoiceFixtures.conversation(testContext, files.map { "$it.wav" }))

    @Test
    fun anotherPersonNeedsTheConsentNoticeConfirmed() = runBlocking {
        val refused = withContext(Dispatchers.Main) {
            enroller.startPerson("Zira", COLOR, consentConfirmed = false, Language.ENGLISH, audio("zira-e1"))
        }
        assertFalse("enrolment started without consent", refused)
        val noName = withContext(Dispatchers.Main) {
            enroller.startPerson("   ", COLOR, consentConfirmed = true, Language.ENGLISH, audio("zira-e1"))
        }
        assertFalse("enrolment started without a name", noName)
        assertEquals(EnrolState.Idle, enroller.state.value)
        delay(SETTLE_MS)
        assertEquals(0, store.vectorCount())
    }

    @Test
    fun aSentenceTooShortIsAskedAgainThenFourAreSaved() = runBlocking {
        val states = async(Dispatchers.Default) {
            enroller.state.takeWhile { it !is EnrolState.Saved && it !is EnrolState.Failed }.toList()
        }
        val started = withContext(Dispatchers.Main) {
            enroller.startPerson("Zira", COLOR, consentConfirmed = true, Language.ENGLISH, audio("zira-s1", "zira-e1", "zira-e2", "zira-e3", "zira-e4"))
        }
        assertTrue(started)
        val end = withTimeout(RUN_TIMEOUT_MS) { enroller.state.first { it is EnrolState.Saved || it is EnrolState.Failed } }
        val seen = withTimeout(TIMEOUT_MS) { states.await() }
        assertTrue("the short sentence was not flagged: $seen", seen.any { it is EnrolState.Recording && it.tooShort && it.kept == 0 })
        assertTrue("enrolment failed", end is EnrolState.Saved)
        val id = (end as EnrolState.Saved).id
        assertEquals(VoiceRules.ENROL_VECTORS, store.vectorCount(id))
        assertEquals(VoiceRules.ENROL_VECTORS, store.vectorCount())
    }

    @Test
    fun cancelledEnrolmentSavesNothing() = runBlocking {
        startAndHearOneSentence()
        withContext(Dispatchers.Main) { enroller.cancel() }
        assertEquals(EnrolState.Idle, enroller.state.value)
        // The recording stops at once: the microphone is let go, not left running unheard.
        try {
            withTimeout(STOP_MS) { engines.single().state.first { it == VoskSpeechEngine.State.IDLE } }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("the engine still runs after cancel: ${engines.single().state.value}", e)
        }
        // Longer than the rest of the recording would take to be heard.
        delay(REST_MS)
        assertEquals(EnrolState.Idle, enroller.state.value)
        assertEquals(0, store.vectorCount())
        assertTrue(store.voices.value.isEmpty())
    }

    @Test
    fun theAppClosedMidEnrolmentSavesNothing() = runBlocking {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        // The app's own enroller, so MainActivity's onStop is what stops it.
        val appStore = AppGraph.voices(app)
        withTimeout(TIMEOUT_MS) { appStore.loaded.first { it } }
        appStore.voices.value.forEach { assertTrue(appStore.delete(it.id)) }
        val appEnroller = AppGraph.enroller(app)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val started = withContext(Dispatchers.Main) {
                appEnroller.startPerson("Zira", COLOR, consentConfirmed = true, Language.ENGLISH, audio("zira-e1", "zira-e2", "zira-e3", "zira-e4"))
            }
            assertTrue(started)
            withTimeout(RUN_TIMEOUT_MS) { appEnroller.state.first { it is EnrolState.Recording && it.kept >= 1 } }
            scenario.moveToState(Lifecycle.State.CREATED)
            assertEquals(EnrolState.Idle, appEnroller.state.value)
        }
        delay(REST_MS)
        assertEquals(EnrolState.Idle, appEnroller.state.value)
        assertEquals(0, appStore.vectorCount())
    }

    private suspend fun startAndHearOneSentence() {
        val started = withContext(Dispatchers.Main) {
            enroller.startPerson("Zira", COLOR, consentConfirmed = true, Language.ENGLISH, audio("zira-e1", "zira-e2", "zira-e3", "zira-e4"))
        }
        assertTrue(started)
        withTimeout(RUN_TIMEOUT_MS) { enroller.state.first { it is EnrolState.Recording && it.kept >= 1 } }
    }

    private companion object {
        const val FILE = "voices-enrol-test.db"
        const val COLOR = 0xFF9BE0A0.toInt()
        const val RUN_TIMEOUT_MS = 120_000L
        const val TIMEOUT_MS = 10_000L
        const val SETTLE_MS = 500L
        const val STOP_MS = 3_000L
        /** Three more sentences with their gaps, plus a margin. */
        const val REST_MS = 20_000L
    }
}
