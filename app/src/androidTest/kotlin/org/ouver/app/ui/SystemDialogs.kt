package org.ouver.app.ui

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Shell-level help for tests that depend on which window has the focus. On a cold-booted emulator two
 * system popups can sit over the app and take the focus (M13a-2): System UI's "isn't responding"
 * dialog, and Android's one-time "Viewing full screen" note. A real Back key and the full-screen bar
 * check then hit them instead of the app. Nothing here is app logic: it only closes those popups by
 * their own buttons, as a person would.
 */
object SystemDialogs {
    /** Window names of the system popups, and the button that closes each. */
    private val popups = mapOf("Not Responding" to "Wait", "ImmersiveModeConfirmation" to "Got it")

    /** Runs [cmd] as `adb shell` does and waits for it to end. */
    fun shell(cmd: String): String =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
            .let { ParcelFileDescriptor.AutoCloseInputStream(it) }.use { it.readBytes().decodeToString() }

    /** The focused window, as the window manager reports it. */
    fun focus(): String = shell("dumpsys window").lines().firstOrNull { "mCurrentFocus" in it }?.trim().orEmpty()

    /** True when one of the system popups has the focus. */
    fun popupFocused(): Boolean = focus().let { f -> popups.keys.any { it in f } }

    /** Closes the system popups by their buttons until none has the focus (at most [tries] presses). */
    fun clear(tries: Int = 5) {
        repeat(tries) {
            val now = focus()
            val button = popups.entries.firstOrNull { it.key in now }?.value ?: return
            shell("uiautomator dump /data/local/tmp/ouver-popup.xml")
            val xml = shell("cat /data/local/tmp/ouver-popup.xml")
            Regex("""text="${Regex.escape(button)}"[^>]*bounds="\[(\d+),(\d+)]\[(\d+),(\d+)]"""").find(xml)?.destructured?.let { (l, t, r, b) ->
                shell("input tap ${(l.toInt() + r.toInt()) / 2} ${(t.toInt() + b.toInt()) / 2}")
            }
            Thread.sleep(1_000)
        }
    }
}
