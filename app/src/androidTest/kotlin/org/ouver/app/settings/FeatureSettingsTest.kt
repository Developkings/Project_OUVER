package org.ouver.app.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.output.RelayApps
import org.ouver.core.output.RelaySettings

/** The relay's chosen apps when one of them was uninstalled: it is dropped, and the rest are kept. */
@RunWith(AndroidJUnit4::class)
class FeatureSettingsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun fresh() {
        FeatureSettings(context).setRelay(RelaySettings())
    }

    @Test
    fun anUninstalledAppIsDroppedAndTheOthersAreKept() {
        val installed = RelayApps.load(context).map { it.packageName }
        assertTrue("no launcher app on this device to choose", installed.isNotEmpty())
        val kept = installed.first()
        val settings = FeatureSettings(context)
        settings.setRelay(RelaySettings(enabled = true, apps = setOf(kept, GONE)))

        // What the Relay screen does after it lists the apps on the phone.
        settings.pruneRelayApps(installed.toSet())

        assertEquals(RelaySettings(enabled = true, apps = setOf(kept)), settings.relay.value)
        // Saved too: a new start reads the same choice.
        assertEquals(RelaySettings(enabled = true, apps = setOf(kept)), FeatureSettings(context).relay.value)
    }

    private companion object {
        /** A package that is not installed: as if the user removed the app after choosing it. */
        const val GONE = "org.ouver.test.removed.app"
    }
}
