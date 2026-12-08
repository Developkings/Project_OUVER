package org.ouver.core.model

import org.ouver.core.speech.Language

/**
 * The speech models the app may download: Vosk small models, Apache-2.0 (docs/research.md §7).
 * Sizes and SHA-256 were measured on 2026-12-04 from the files at these addresses. If a file
 * changes on the server, the install refuses it; update the values only after checking the new file.
 */
object ModelCatalog {

    private const val BASE = "https://alphacephei.com/vosk/models/"

    val models: List<ModelSpec> = listOf(
        spec(Language.ENGLISH, "vosk-model-small-en-us-0.15", 41_205_931, "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"),
        spec(Language.PORTUGUESE, "vosk-model-small-pt-0.3", 32_453_112, "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7"),
        spec(Language.FRENCH, "vosk-model-small-fr-0.22", 42_233_323, "cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad"),
        spec(Language.GERMAN, "vosk-model-small-de-0.15", 46_499_967, "b7e53c90b1f0a38456f4cd62b366ecd58803cd97cd42b06438e2c131713d5e43"),
        spec(Language.ITALIAN, "vosk-model-small-it-0.22", 49_665_141, "9ec65e75861d1c6c2e457cccd932705340dcdf233f5b239f00733b4de0bf3267"),
        spec(Language.DUTCH, "vosk-model-small-nl-0.22", 40_441_176, "039811c3b829de64e4f123a9f684a53784005b212a346ac0b899dc7efce2ed0a"),
    )

    fun forLanguage(language: Language): ModelSpec = models.first { it.language == language }

    /**
     * Bigger, more accurate models (M12d). Measured on 2026-12-07 like the small ones. English is
     * Apache-2.0; the Dutch one is CC-BY-NC-SA 4.0, approved by the user and named on the attribution page.
     */
    val accurate: List<ModelSpec> = listOf(
        spec(Language.ENGLISH, "vosk-model-en-us-0.22-lgraph", 130_557_655, "d9838b4aaa82a75c4a17f5aca300eaca129aaab2a7cbf951bafbb500eb9c4334", ModelVariant.ACCURATE),
        spec(Language.DUTCH, "vosk-model-nl-spraakherkenning-0.6-lgraph", 105_951_663, "ad3bdd17d19c99b6b9235669346fe79e871ecf0163b0b1efbe6d6b1ea88d9b5d", ModelVariant.ACCURATE)
            .copy(nonCommercial = true),
    )

    /** Every language model, standard first: what the Caption languages page lists. */
    val languageModels: List<ModelSpec> get() = models + accurate

    /**
     * Vosk's speaker model (x-vectors, Apache-2.0), approved 2026-12-04 for voice identification (M04c).
     * It works beside any language model. Measured on 2026-12-04 like the language models.
     */
    val speaker: ModelSpec = ModelSpec(
        language = null,
        url = "${BASE}vosk-model-spk-0.4.zip",
        sizeBytes = 13_869_103,
        sha256 = "a74d8f51144484813e16af689bb0f916b7a111e2347f467c4933c1166097b5a7",
        rootFolder = "vosk-model-spk-0.4",
        folder = "speaker",
    )

    /** Every folder a model may be installed to; anything half-made in one of them is a leftover. */
    val folders: List<String> get() = languageModels.map { it.folder } + speaker.folder

    private fun spec(language: Language, name: String, size: Long, sha256: String, variant: ModelVariant = ModelVariant.STANDARD) =
        ModelSpec(language, "$BASE$name.zip", size, sha256, name, folder = variant.folder(language), variant = variant)
}
