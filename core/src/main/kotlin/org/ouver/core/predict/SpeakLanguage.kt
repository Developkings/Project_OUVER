package org.ouver.core.predict

/**
 * The languages the user can type and speak in: the six FrequencyWords lists that ship with the app.
 * [tag] is the BCP-47 tag handed to the phone's text-to-speech; [listCode] names the word-list file.
 * Portuguese uses the European list (`pt`), matching the app's pt-PT texts.
 */
enum class SpeakLanguage(val tag: String, val listCode: String) {
    ENGLISH("en-US", "en"),
    PORTUGUESE("pt-PT", "pt"),
    GERMAN("de-DE", "de"),
    FRENCH("fr-FR", "fr"),
    ITALIAN("it-IT", "it"),
    SPANISH("es-ES", "es");

    /** Resource path of the word list inside core's jar (and so inside the APK). */
    val listResource get() = "/wordlists/${listCode}_50k.txt"

    companion object {
        /** The stored name back to a language; unknown names fall back to English. */
        fun fromName(name: String?): SpeakLanguage = entries.firstOrNull { it.name == name } ?: ENGLISH

        /**
         * The speaking language for a captions language (user, M13a-5: speech follows captions, with
         * no picker of its own). [captionTag] is the captions model tag, such as "pt" or "en-us";
         * [offline] holds the languages with an installed offline voice. English when the captions
         * language has no word list here (Dutch) or no voice.
         */
        fun forCaptions(captionTag: String, offline: Set<SpeakLanguage>): SpeakLanguage {
            val code = captionTag.substringBefore('-').lowercase()
            return entries.firstOrNull { it.listCode == code && it in offline } ?: ENGLISH
        }
    }
}
