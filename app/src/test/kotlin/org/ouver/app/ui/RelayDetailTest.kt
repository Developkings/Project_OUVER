package org.ouver.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.ouver.app.R
import org.ouver.core.output.RelaySettings

/** The Settings relay row must agree with its own toggle (ui-findings: toggle on beside "Off · no apps chosen"). */
class RelayDetailTest {
    @Test
    fun onWithNoAppsSaysOn() {
        assertEquals(R.string.relay_summary_on_none, relayDetailId(RelaySettings(enabled = true)))
    }

    @Test
    fun otherStatesKeepTheirText() {
        assertEquals(R.string.settings_relay_none, relayDetailId(RelaySettings()))
        assertEquals(R.string.settings_relay_off, relayDetailId(RelaySettings(apps = setOf("a"))))
        assertEquals(R.plurals.settings_relay_on, relayDetailId(RelaySettings(enabled = true, apps = setOf("a"))))
    }
}
