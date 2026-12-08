package org.ouver.app.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.core.model.Fetcher
import org.ouver.core.model.InstallError
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.model.ModelSpec
import org.ouver.core.model.ModelVariant
import org.ouver.core.speech.Language
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val fraction: Float) : ModelState
    data object Installed : ModelState
    data class Failed(val error: InstallError) : ModelState
}

/** One model of one language: the standard one, or the more accurate one where there is one. */
data class ModelKey(val language: Language, val variant: ModelVariant)

/** Which model captions use for each language. Stored with the settings, so it goes into the data copy. */
interface ModelChoice {
    val chosen: StateFlow<Map<Language, ModelVariant>>
    fun choose(language: Language, variant: ModelVariant)
}

/** A choice kept in memory only: the default for tests and tools that do not need it stored. */
class MemoryModelChoice : ModelChoice {
    private val _chosen = MutableStateFlow<Map<Language, ModelVariant>>(emptyMap())
    override val chosen: StateFlow<Map<Language, ModelVariant>> = _chosen.asStateFlow()
    override fun choose(language: Language, variant: ModelVariant) = _chosen.update { it + (language to variant) }
}

/** Space used by the caption models and space still free, in bytes. */
data class ModelStorage(val used: Long, val free: Long)

/**
 * Speech models on this device and their downloads. Downloads run in an app-wide scope, so turning
 * the phone or leaving the screen does not cancel them; only [cancel] does. One download runs at a time.
 *
 * [catalog] lists every language model the app offers; tests pass their own, served from a local server.
 */
class ModelRepository(
    private val root: File,
    fetcher: Fetcher = HttpsFetcher,
    private val catalog: List<ModelSpec> = ModelCatalog.languageModels,
    private val choice: ModelChoice = MemoryModelChoice(),
) {

    private val installer = ModelInstaller(root, fetcher)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val specs: Map<ModelKey, ModelSpec> = catalog.filter { it.language != null }.associateBy { ModelKey(it.language!!, it.variant) }
    private val _models = MutableStateFlow<Map<ModelKey, ModelState>>(emptyMap())
    private var download: Job? = null
    private var downloading: ModelKey? = null

    init {
        // A download cut off by closing the app leaves staging files; they are never reused.
        installer.removeLeftovers()
        _models.value = specs.mapValues { (_, spec) ->
            if (installer.isInstalled(spec.folder)) ModelState.Installed else ModelState.NotInstalled
        }
    }

    /** Every model the app offers and its state: what the Caption languages page shows. */
    val models: StateFlow<Map<ModelKey, ModelState>> = _models.asStateFlow()

    /** The model captions use for each language. */
    val chosen: StateFlow<Map<Language, ModelVariant>> get() = choice.chosen

    /** The state of the model captions use for each language; unchanged in meaning from before M12d. */
    val states: StateFlow<Map<Language, ModelState>> = combine(_models, choice.chosen) { models, chosen -> perLanguage(models, chosen) }
        .stateIn(scope, SharingStarted.Eagerly, perLanguage(_models.value, choice.chosen.value))

    /** The models of [language], standard first. */
    fun variants(language: Language): List<ModelVariant> = ModelVariant.entries.filter { ModelKey(language, it) in specs }

    fun spec(key: ModelKey): ModelSpec? = specs[key]

    /** The model captions use for [language]: the stored choice if the app offers it, else the standard one. */
    fun chosenVariant(language: Language): ModelVariant =
        choice.chosen.value[language]?.takeIf { ModelKey(language, it) in specs } ?: ModelVariant.STANDARD

    private fun perLanguage(models: Map<ModelKey, ModelState>, chosen: Map<Language, ModelVariant>): Map<Language, ModelState> =
        Language.entries.associateWith { language ->
            val variant = chosen[language]?.takeIf { ModelKey(language, it) in specs } ?: ModelVariant.STANDARD
            models[ModelKey(language, variant)] ?: ModelState.NotInstalled
        }

    /** The folder of the installed model captions use for [language], or null. */
    fun modelDir(language: Language): File? = modelDir(ModelKey(language, chosenVariant(language)))

    fun modelDir(key: ModelKey): File? = specs[key]?.folder?.let { if (installer.isInstalled(it)) installer.modelDir(it) else null }

    /** Starts downloading the model captions use for [language]. Returns false if another download is running. */
    fun download(language: Language): Boolean = download(ModelKey(language, chosenVariant(language)))

    /** Starts downloading [key]. Returns false if another download is running or the app does not offer it. */
    @Synchronized
    fun download(key: ModelKey): Boolean {
        val spec = specs[key] ?: return false
        if (download?.isActive == true) return false
        val previous = download
        set(key, ModelState.Downloading(0f))
        downloading = key
        download = scope.launch {
            // A cancelled download may still be removing its staging files; wait, as both use the same folder.
            previous?.join()
            val result = try {
                installer.install(spec) { set(key, ModelState.Downloading(it)) }
            } catch (e: CancellationException) {
                set(key, ModelState.NotInstalled)
                throw e
            }
            set(
                key,
                when (result) {
                    is InstallResult.Installed -> ModelState.Installed
                    is InstallResult.Failed -> ModelState.Failed(result.error)
                },
            )
        }
        return true
    }

    /** Cancels the running language model download, if any. Its partial files are removed. */
    @Synchronized
    fun cancel() {
        val key = downloading ?: return
        if (download?.isActive != true) return
        download?.cancel()
        set(key, ModelState.NotInstalled)
    }

    /**
     * Deletes [key]'s model. Returns false while it downloads or if removing failed. If captions used it
     * for its language, they use the language's other ready model from now on, or the standard one.
     * The Caption languages page asks first, and asks for a replacement for the model in use.
     */
    suspend fun delete(key: ModelKey): Boolean {
        val spec = specs[key] ?: return false
        if (_models.value[key] is ModelState.Downloading) return false
        val removed = withContext(Dispatchers.IO) { installer.remove(spec.folder) }
        set(key, if (removed) ModelState.NotInstalled else _models.value[key] ?: ModelState.NotInstalled)
        if (chosenVariant(key.language) == key.variant) {
            val other = variants(key.language).firstOrNull { it != key.variant && _models.value[ModelKey(key.language, it)] == ModelState.Installed }
            choice.choose(key.language, other ?: ModelVariant.STANDARD)
        }
        return removed
    }

    /** Makes captions use [key] for its language. Only a ready model can be chosen. */
    fun choose(key: ModelKey): Boolean {
        if (_models.value[key] != ModelState.Installed) return false
        choice.choose(key.language, key.variant)
        return true
    }

    /** Space the installed models take and space still free. Walks the model folders: call off the main thread. */
    fun storage(): ModelStorage {
        val used = specs.values.sumOf { spec -> installer.modelDir(spec.folder).walkBottomUp().filter { it.isFile }.sumOf { it.length() } } +
            installer.modelDir(ModelCatalog.speaker.folder).walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        return ModelStorage(used, root.usableSpace)
    }

    private fun set(key: ModelKey, state: ModelState) = _models.update { it + (key to state) }

    private val _speaker = MutableStateFlow(
        if (installer.isInstalled(ModelCatalog.speaker.folder)) ModelState.Installed else ModelState.NotInstalled,
    )

    /** The speaker model for voice identification (M04c): checked and kept like the language models. */
    val speaker: StateFlow<ModelState> = _speaker.asStateFlow()

    /** The installed speaker model's folder, or null. */
    fun speakerDir(): File? = ModelCatalog.speaker.folder.let { if (installer.isInstalled(it)) installer.modelDir(it) else null }

    /** Starts downloading the speaker model. Returns false if another download is running. */
    @Synchronized
    fun downloadSpeaker(): Boolean {
        if (download?.isActive == true) return false
        val previous = download
        _speaker.value = ModelState.Downloading(0f)
        downloading = null
        download = scope.launch {
            previous?.join()
            val result = installer.install(ModelCatalog.speaker) { _speaker.value = ModelState.Downloading(it) }
            _speaker.value = when (result) {
                is InstallResult.Installed -> ModelState.Installed
                is InstallResult.Failed -> ModelState.Failed(result.error)
            }
        }
        return true
    }
}

/** Downloads over HTTPS only, following no redirect to plain HTTP. */
object HttpsFetcher : Fetcher {
    override fun open(url: String): InputStream {
        val connection = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("Not an HTTP address")
        if (connection.url.protocol != "https") throw IOException("Only HTTPS is allowed")
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true // HttpURLConnection never follows HTTPS to HTTP.
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("HTTP $code")
        }
        return connection.inputStream
    }
}
