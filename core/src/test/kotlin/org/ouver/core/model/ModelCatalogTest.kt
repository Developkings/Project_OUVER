package org.ouver.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.speech.Language

class ModelCatalogTest {

    private val approved = setOf(
        "vosk-model-small-en-us-0.15", "vosk-model-small-pt-0.3", "vosk-model-small-fr-0.22",
        "vosk-model-small-de-0.15", "vosk-model-small-it-0.22", "vosk-model-small-nl-0.22",
    )

    @Test
    fun everyLanguageHasOneApprovedModel() {
        assertEquals(Language.entries.toSet(), ModelCatalog.models.map { it.language }.toSet())
        assertEquals(Language.entries.size, ModelCatalog.models.size)
        assertEquals(approved, ModelCatalog.models.map { it.rootFolder }.toSet())
    }

    @Test
    fun everyModelIsPinned() {
        for (m in ModelCatalog.models) {
            assertTrue(m.url, m.url.startsWith("https://alphacephei.com/vosk/models/"))
            assertTrue(m.url, m.url.endsWith("/${m.rootFolder}.zip"))
            assertTrue(m.sha256, Regex("^[0-9a-f]{64}$").matches(m.sha256))
            assertTrue(m.sizeBytes in 10_000_000L..100_000_000L)
        }
    }
}
