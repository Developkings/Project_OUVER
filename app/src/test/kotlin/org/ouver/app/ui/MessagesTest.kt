package org.ouver.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.ouver.app.service.CaptionError
import org.ouver.core.model.InstallError
import org.ouver.core.speech.Language

/** Every failure the user can meet has its own message, so no error is shown as another one. */
class MessagesTest {

    @Test
    fun everyInstallErrorHasItsOwnMessage() {
        val ids = InstallError.entries.map(Messages::install)
        ids.forEach { assertNotEquals(0, it) }
        assertEquals(InstallError.entries.size, ids.toSet().size)
    }

    @Test
    fun everyCaptionErrorHasItsOwnMessage() {
        val ids = CaptionError.entries.map(Messages::caption)
        ids.forEach { assertNotEquals(0, it) }
        assertEquals(CaptionError.entries.size, ids.toSet().size)
    }

    @Test
    fun everyLanguageHasItsOwnName() {
        val ids = Language.entries.map(Messages::language)
        assertEquals(Language.entries.size, ids.toSet().size)
    }
}
