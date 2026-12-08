package org.ouver.app.audio

/** Which microphone live captions hear (M06). The trainer, the dictionary and voice recording always use the phone's. */
enum class CaptionMic {
    PHONE,
    BOARD;

    companion object {
        /**
         * The display's microphone only when the user chose it, a display is paired, and the app keeps a
         * connection to it (connected or reconnecting). Otherwise the phone's, and the board is never
         * asked for audio.
         */
        fun choose(boardMicOn: Boolean, paired: Boolean, connectionKept: Boolean): CaptionMic =
            if (boardMicOn && paired && connectionKept) BOARD else PHONE
    }
}
