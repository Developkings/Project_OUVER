package org.ouver.app.ui

import androidx.annotation.StringRes
import org.ouver.app.R
import org.ouver.app.service.CaptionError
import org.ouver.core.model.InstallError
import org.ouver.core.speech.Language

/** Maps states to strings.xml entries. Every enum value has its own message (tested). */
object Messages {

    @StringRes
    fun language(language: Language): Int = when (language) {
        Language.ENGLISH -> R.string.language_en_us
        Language.PORTUGUESE -> R.string.language_pt
        Language.FRENCH -> R.string.language_fr
        Language.GERMAN -> R.string.language_de
        Language.ITALIAN -> R.string.language_it
        Language.DUTCH -> R.string.language_nl
    }

    @StringRes
    fun install(error: InstallError): Int = when (error) {
        InstallError.NETWORK -> R.string.install_error_network
        InstallError.NO_SPACE -> R.string.install_error_no_space
        InstallError.STORAGE -> R.string.install_error_storage
        InstallError.SIZE_MISMATCH -> R.string.install_error_size
        InstallError.HASH_MISMATCH -> R.string.install_error_hash
        InstallError.UNSAFE_ARCHIVE -> R.string.install_error_unsafe
        InstallError.BAD_ARCHIVE -> R.string.install_error_bad_archive
    }

    @StringRes
    fun caption(error: CaptionError): Int = when (error) {
        CaptionError.MIC_PERMISSION -> R.string.error_mic_permission
        CaptionError.MIC_UNAVAILABLE -> R.string.error_mic_unavailable
        CaptionError.MODEL_MISSING -> R.string.error_model_missing
        CaptionError.ENGINE -> R.string.error_engine
        CaptionError.SERVICE_START -> R.string.error_service_start
    }
}
