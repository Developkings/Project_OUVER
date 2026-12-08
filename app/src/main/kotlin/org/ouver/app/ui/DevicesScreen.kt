package org.ouver.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.device.AddProblem
import org.ouver.app.device.AddState
import org.ouver.app.device.FoundDevice
import org.ouver.app.device.PairStep
import org.ouver.app.device.SavedDevice
import org.ouver.app.device.Signal
import org.ouver.app.device.Signals
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.BatteryLevel
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.OledPreview
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverMenu
import org.ouver.app.ui.design.OuverSegmented
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.SearchPulse
import org.ouver.app.ui.design.SegmentOption
import org.ouver.app.ui.design.SignalBars
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.OuverSpinner
import org.ouver.app.ui.design.WrapText
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.StepRow
import org.ouver.app.ui.design.StepState
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.output.MonocleState
import org.ouver.core.device.FailReason
import org.ouver.core.output.RelaySettings
import org.ouver.core.device.LinkState
import org.ouver.core.protocol.Page

/** Everything the Devices screen shows. */
class DevicesState(
    val saved: SavedDevice?,
    val link: LinkState,
    val shown: Page?,
    val permissionMissing: Boolean,
    val bluetoothOff: Boolean,
    val add: AddState,
    val notice: String?,
    val monocle: MonocleState = MonocleState.NONE,
    val smartband: Boolean = false,
    val relay: RelaySettings = RelaySettings(),
    /** Captions hear the Ouver device's microphone (M06). */
    val boardMic: Boolean = false,
)

/** What the Devices screen can ask for. [onLater] answers controls whose feature arrives in a later milestone. */
class DevicesActions(
    val onAdd: () -> Unit,
    val onConnect: () -> Unit,
    val onDisconnect: () -> Unit,
    val onForget: () -> Unit,
    val onTestText: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onBluetoothOn: () -> Unit,
    val onLater: () -> Unit,
    val onChoose: (FoundDevice) -> Unit,
    val onSearchAgain: () -> Unit,
    val onCloseAdd: () -> Unit,
    val onMonocleConnect: () -> Unit = {},
    val onMonocleDisconnect: () -> Unit = {},
    val onSmartband: (Boolean) -> Unit = {},
    val onBoardMic: (Boolean) -> Unit = {},
    val onRelay: () -> Unit = {},
    val onVoices: () -> Unit = {},
    /** Opens Settings from the sliders button (M11). */
    val onSettings: () -> Unit = {},
)

/**
 * The Ouver display first, then the other devices (approved mockups: docs/mockups/directions/b,
 * screen 2, and docs/mockups/screens/m04a for the states). Each size class declares its own layout.
 */
@Composable
fun DevicesScreen(s: DevicesState, a: DevicesActions) {
    when (LocalSizeClass.current) {
        SizeClass.PHONE_PORTRAIT -> PhonePortrait(s, a)
        SizeClass.TABLET_PORTRAIT -> TabletPortrait(s, a)
        SizeClass.PHONE_LANDSCAPE -> TwoColumns(s, a, compact = true)
        SizeClass.TABLET_LANDSCAPE -> TwoColumns(s, a, compact = false)
    }
    if (s.add != AddState.Idle && s.add != AddState.Done) {
        OuverDialog(a.onCloseAdd, stringResource(R.string.add_close)) { AddDevice(s.add, a) }
    }
}

// ---------- Layouts per size class ----------

/** Phone portrait: title row, then banners, display, other devices, smartband and microphone in one scroll. */
@Composable
private fun PhonePortrait(s: DevicesState, a: DevicesActions) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.S4)) {
        Header(s, a, Modifier.padding(top = Space.S3, bottom = Space.S3))
        Column(
            Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance),
            verticalArrangement = Arrangement.spacedBy(Space.S3),
        ) {
            StatusBanners(s, a)
            DisplayCard(s, a, large = false)
            OtherDevices(s, a)
            SmartbandCard(s, a)
            MicrophoneCard(s, a)
        }
    }
}

/** Tablet portrait: as the phone, centred at a readable width, with the display card first. */
@Composable
private fun TabletPortrait(s: DevicesState, a: DevicesActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = Size.ContentMax).fillMaxHeight().padding(horizontal = Space.S6)) {
            Header(s, a, Modifier.padding(top = Space.S5, bottom = Space.S4))
            Column(
                Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance),
                verticalArrangement = Arrangement.spacedBy(Space.S4),
            ) {
                DisplayCard(s, a, large = true)
                StatusBanners(s, a)
                OtherDevices(s, a)
                MicrophoneCard(s, a)
                SmartbandCard(s, a)
            }
        }
    }
}

/**
 * Landscape: the display on the left; banners, the microphone and the other devices on the right.
 * On phones ([compact]) the right column scrolls on its own beside the rail.
 */
@Composable
private fun TwoColumns(s: DevicesState, a: DevicesActions, compact: Boolean) {
    val gap = if (compact) Space.S3 else Space.S5
    Column(Modifier.fillMaxSize()) {
        Header(s, a, Modifier.padding(bottom = gap))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(gap)) {
                DisplayCard(s, a, large = !compact)
                if (!compact) OtherDevices(s, a)
            }
            Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(gap)) {
                StatusBanners(s, a)
                if (compact) OtherDevices(s, a)
                MicrophoneCard(s, a)
                SmartbandCard(s, a)
            }
        }
    }
}

// ---------- Blocks ----------

@Composable
private fun Header(s: DevicesState, a: DevicesActions, modifier: Modifier) {
    TextActionRow(
        modifier.fillMaxWidth(),
        pinned = { OuverIconButton(OuverIcons.Settings, stringResource(R.string.nav_settings), a.onSettings) },
        actions = { OuverButton(stringResource(R.string.devices_add), a.onAdd, icon = OuverIcons.Plus, enabled = s.add == AddState.Idle || s.add == AddState.Done) },
    ) { PageTitle(stringResource(R.string.devices_title)) }
}

/** The short-lived notice first, then what blocks the link: the permission, then Bluetooth. */
@Composable
private fun StatusBanners(s: DevicesState, a: DevicesActions) {
    s.notice?.let { Banner(it, BannerKind.INFO) }
    if (s.permissionMissing) {
        Banner(stringResource(R.string.devices_permission_text), BannerKind.ERROR) {
            OuverButton(stringResource(R.string.devices_permission_open), a.onOpenSettings, kind = ButtonKind.AMBER)
        }
    } else if (s.bluetoothOff) {
        Banner(stringResource(R.string.devices_bluetooth_off), BannerKind.ERROR) {
            OuverButton(stringResource(R.string.devices_bluetooth_on), a.onBluetoothOn, kind = ButtonKind.TEAL, icon = OuverIcons.Bluetooth)
        }
    }
}

@Composable
private fun DisplayCard(s: DevicesState, a: DevicesActions, large: Boolean) {
    OuverCard(Modifier.fillMaxWidth(), padding = if (large) Space.S5 else Space.S4) {
        if (s.saved == null) {
            DeviceRow(OuverIcons.Pendant, stringResource(R.string.devices_none_title), stringResource(R.string.devices_none_sub), OuverColor.Off, null, dim = true) {}
            Gap(Space.S3)
            OledPreview(who = null, text = stringResource(R.string.devices_none_preview))
            return@OuverCard
        }
        val look = linkLook(s.link)
        val busy = s.link == LinkState.Connecting || s.link is LinkState.Reconnecting
        DeviceRow(OuverIcons.Pendant, stringResource(R.string.device_display), stringResource(look.status), look.tone, look.sub?.let { stringResource(it) }, dim = s.link !is LinkState.Connected, busy = busy) {
            (s.link as? LinkState.Connected)?.battery?.let { BatteryLevel(it) }
            DisplayMenu(s.link, a)
        }
        when (val link = s.link) {
            is LinkState.Connected -> {
                Gap(Space.S3)
                OledPreview(who = s.shown?.label?.ifEmpty { null }, text = s.shown?.lines?.joinToString(" ") ?: stringResource(R.string.device_ready_sub))
                Gap(Space.S3)
                TextActionRow(Modifier.fillMaxWidth(), gap = Space.S2, actions = {
                    OuverButton(stringResource(R.string.device_test_text), a.onTestText, kind = ButtonKind.GHOST)
                }) { Box { OuverChip(stringResource(R.string.device_lines, link.info.rows), icon = OuverIcons.Captions) } }
            }
            is LinkState.Reconnecting, LinkState.Connecting -> {
                s.shown?.let {
                    Gap(Space.S3)
                    OledPreview(who = it.label.ifEmpty { null }, text = it.lines.joinToString(" "))
                }
            }
            is LinkState.Failed -> ActionRow(listOf(true, false)) { retry, m ->
                if (retry) {
                    OuverButton(stringResource(R.string.device_try_again), a.onConnect, m, kind = ButtonKind.GHOST, icon = OuverIcons.Refresh)
                } else {
                    OuverButton(stringResource(R.string.device_forget_short), a.onForget, m, kind = ButtonKind.GHOST)
                }
            }
            LinkState.Disconnected -> ActionRow(listOf(Unit)) { _, m ->
                // While Bluetooth is off or not allowed, the banner's fix is the main action, not Connect (M13a-4).
                val blocked = s.bluetoothOff || s.permissionMissing
                OuverButton(stringResource(R.string.device_connect), a.onConnect, m, kind = if (blocked) ButtonKind.GHOST else ButtonKind.TEAL, icon = OuverIcons.Bluetooth)
            }
        }
    }
}

/** How a link state reads: its status line, tone and the hint under it. */
private class LinkLook(val status: Int, val tone: androidx.compose.ui.graphics.Color, val sub: Int?)

private fun linkLook(link: LinkState): LinkLook = when (link) {
    is LinkState.Connected -> LinkLook(R.string.device_connected, OuverColor.Teal, R.string.device_ready_sub)
    LinkState.Connecting -> LinkLook(R.string.device_connecting, OuverColor.Amber, null)
    is LinkState.Reconnecting -> LinkLook(R.string.device_reconnecting, OuverColor.Amber, R.string.device_reconnecting_sub)
    LinkState.Disconnected -> LinkLook(R.string.device_not_connected, OuverColor.Off, null)
    is LinkState.Failed -> when (link.reason) {
        FailReason.NEEDS_UPDATE -> LinkLook(R.string.device_needs_update, OuverColor.Amber, R.string.device_needs_update_sub)
        FailReason.NOT_OUVER -> LinkLook(R.string.device_not_ouver, OuverColor.Amber, R.string.device_not_ouver_sub)
    }
}

@Composable
private fun DisplayMenu(link: LinkState, a: DevicesActions) {
    var open by remember { mutableStateOf(false) }
    // A failed link already shows its buttons; the menu is for the other states.
    if (link is LinkState.Failed) return
    val first = if (link == LinkState.Disconnected) stringResource(R.string.device_connect) else stringResource(R.string.device_disconnect)
    Box {
        OuverIconButton(OuverIcons.More, stringResource(R.string.device_more), { open = true })
        OuverMenu(open, { open = false }, listOf(first, stringResource(R.string.device_forget)), selected = -1) { index ->
            open = false
            when {
                index == 1 -> a.onForget()
                link == LinkState.Disconnected -> a.onConnect()
                else -> a.onDisconnect()
            }
        }
    }
}

/** A device row: icon tile, name, status line with its dot, an optional hint, then [trailing]. */
@Composable
private fun DeviceRow(
    icon: ImageVector,
    name: String,
    status: String,
    tone: androidx.compose.ui.graphics.Color,
    sub: String?,
    dim: Boolean,
    busy: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    TextActionRow(Modifier.fillMaxWidth(), leading = { DeviceIcon(icon, dim = dim) }, actions = { trailing() }) {
        Column {
            CardTitle(name)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                // While a link is being made the ring turns in place of the dot (M13a-4).
                if (busy) OuverSpinner(size = Size.IconSmall, color = tone) else ToneDot(tone)
                // A status can be a sentence in long languages ("Untertitel erscheinen auf diesem
                // Smartphone"), so it wraps instead of running out of the row (M13a-4).
                WrapText(status, OuverType.LabelSmall, Modifier.weight(1f, fill = false), color = if (tone == OuverColor.Off) OuverColor.Text2 else tone)
            }
            sub?.let { TruncatedText(it, OuverType.LabelSmall, maxLines = 2, color = OuverColor.Text2) }
        }
    }
}

/** Keyboards arrive with M07, so their Pair buttons only show the "later" notice. The USB monocle works (M04b). */
@Composable
private fun OtherDevices(s: DevicesState, a: DevicesActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        val notPaired = stringResource(R.string.device_not_paired)
        val pair = stringResource(R.string.device_pair)
        DeviceRow(OuverIcons.Keypad, stringResource(R.string.device_keyboard_t9), notPaired, OuverColor.Off, null, dim = true) {
            OuverButton(pair, a.onLater, kind = ButtonKind.GHOST)
        }
        Gap(Space.S3)
        DeviceRow(OuverIcons.Keyboard, stringResource(R.string.device_keyboard_cardkb), notPaired, OuverColor.Off, null, dim = true) {
            OuverButton(pair, a.onLater, kind = ButtonKind.GHOST)
        }
        Gap(Space.S3)
        MonocleRow(s.monocle, a)
    }
}

/** The USB monocle: unplugged, plugged in (Connect asks Android for USB access), connecting, or connected. */
@Composable
private fun MonocleRow(state: MonocleState, a: DevicesActions) {
    val (status, tone, sub) = when (state) {
        MonocleState.NONE -> Triple(R.string.monocle_unplugged, OuverColor.Off, R.string.monocle_unplugged_sub)
        MonocleState.NEEDS_PERMISSION -> Triple(R.string.monocle_plugged, OuverColor.Amber, R.string.monocle_plugged_sub)
        MonocleState.CONNECTING -> Triple(R.string.device_connecting, OuverColor.Amber, null)
        MonocleState.CONNECTED -> Triple(R.string.device_connected, OuverColor.Teal, R.string.monocle_connected_sub)
    }
    DeviceRow(OuverIcons.Monocle, stringResource(R.string.device_monocle), stringResource(status), tone, sub?.let { stringResource(it) }, dim = state != MonocleState.CONNECTED) {
        when (state) {
            MonocleState.NEEDS_PERMISSION -> OuverButton(stringResource(R.string.device_connect), a.onMonocleConnect, kind = ButtonKind.GHOST)
            MonocleState.CONNECTED -> OuverButton(stringResource(R.string.device_disconnect), a.onMonocleDisconnect, kind = ButtonKind.GHOST)
            else -> Unit
        }
    }
}

/** Smartband mode, and the way into the notification relay (M04b mockup: Devices entry points). */
@Composable
private fun SmartbandCard(s: DevicesState, a: DevicesActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(OuverIcons.Watch, dim = !s.smartband)
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.devices_smartband))
                SubText(stringResource(R.string.devices_smartband_sub))
            }
            OuverToggle(s.smartband, a.onSmartband, stringResource(R.string.devices_smartband))
        }
        Gap(Space.S3)
        // The title is long in every language: the chevron is pinned, so it drops under the title
        // only where the title alone does not fit beside it (M13a-3).
        TextActionRow(
            Modifier.fillMaxWidth(),
            leading = { DeviceIcon(OuverIcons.Bell, dim = !s.relay.enabled) },
            pinned = { OuverIconButton(OuverIcons.Chevron, stringResource(R.string.relay_title), a.onRelay) },
        ) {
            Column {
                CardTitle(stringResource(R.string.relay_title))
                SubText(relaySummary(s.relay))
            }
        }
    }
}

@Composable
private fun relaySummary(relay: RelaySettings): String = when {
    !relay.enabled && relay.apps.isEmpty() -> stringResource(R.string.relay_summary_off_none)
    !relay.enabled -> stringResource(R.string.relay_summary_off)
    relay.apps.isEmpty() -> stringResource(R.string.relay_summary_on_none)
    else -> androidx.compose.ui.res.pluralStringResource(R.plurals.relay_summary_on, relay.apps.size, relay.apps.size)
}

/** The microphone captions hear: the phone's, or the Ouver device's while it is connected (M06). */
@Composable
private fun MicrophoneCard(s: DevicesState, a: DevicesActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.devices_microphone))
        SubText(stringResource(R.string.devices_microphone_sub))
        Gap(Space.S3)
        OuverSegmented(
            listOf(SegmentOption(stringResource(R.string.devices_mic_phone), OuverIcons.Mic), SegmentOption(stringResource(R.string.devices_mic_device), OuverIcons.Pendant)),
            selected = if (s.boardMic) 1 else 0,
            onSelect = { a.onBoardMic(it == 1) },
        )
        Gap(Space.S3)
        // Voices (M04c) works on what the microphone hears, so its way in sits here.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(OuverIcons.User, dim = false)
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.voices_title))
                SubText(stringResource(R.string.devices_voices_sub))
            }
            OuverIconButton(OuverIcons.Chevron, stringResource(R.string.voices_title), a.onVoices)
        }
    }
}

// ---------- Add a device ----------

@Composable
private fun ColumnScope.AddDevice(add: AddState, a: DevicesActions) {
    when (add) {
        is AddState.Searching -> Searching(add, a)
        is AddState.Pairing -> Pairing(add, a)
        is AddState.Problem -> AddProblemView(add.reason, a)
        AddState.Idle, AddState.Done -> Unit
    }
}

@Composable
private fun ColumnScope.Searching(add: AddState.Searching, a: DevicesActions) {
    TitleText(stringResource(R.string.add_title), OuverType.StateTitle)
    Gap(Space.S2)
    SubText(stringResource(R.string.add_intro))
    Gap(Space.S4)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        SearchPulse(active = add.searching)
        Column(Modifier.weight(1f)) {
            CardTitle(stringResource(if (add.searching) R.string.add_searching else R.string.add_search_done))
            NoWrapText(stringResource(R.string.add_found, add.found.size), OuverType.LabelSmall, color = OuverColor.Text2)
        }
        if (!add.searching) OuverButton(stringResource(R.string.add_search_again), a.onSearchAgain, kind = ButtonKind.GHOST, icon = OuverIcons.Refresh)
    }
    if (add.found.isNotEmpty()) {
        Gap(Space.S3)
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
            add.found.forEachIndexed { index, device ->
                if (index > 0) Gap(Space.S3)
                FoundRow(device, first = index == 0, a)
            }
        }
    }
    Gap(Space.S4)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        OuverIcon(OuverIcons.Info, OuverColor.Teal, size = Size.IconSmall)
        SubText(stringResource(R.string.add_hint))
    }
    CancelButton(a)
}

@Composable
private fun FoundRow(device: FoundDevice, first: Boolean, a: DevicesActions) {
    val signal = Signals.of(device.rssi)
    val (bars, label) = when (signal) {
        Signal.CLOSE -> 3 to R.string.add_signal_close
        Signal.IN_RANGE -> 2 to R.string.add_signal_in_range
        Signal.FAR -> 1 to R.string.add_signal_far
    }
    TextActionRow(
        Modifier.fillMaxWidth(),
        leading = { DeviceIcon(OuverIcons.Pendant) },
        actions = { OuverButton(stringResource(R.string.device_pair), { a.onChoose(device) }, kind = if (first) ButtonKind.TEAL else ButtonKind.GHOST) },
    ) {
        Column {
            CardTitle(stringResource(R.string.device_display))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                SignalBars(bars)
                NoWrapText(stringResource(label), OuverType.LabelSmall, color = OuverColor.Text2)
            }
        }
    }
}

@Composable
private fun ColumnScope.Pairing(add: AddState.Pairing, a: DevicesActions) {
    DeviceIcon(OuverIcons.Pendant)
    Gap(Space.S3)
    TitleText(stringResource(R.string.add_pairing_title), OuverType.StateTitle)
    Gap(Space.S2)
    SubText(stringResource(R.string.add_pairing_text))
    Gap(Space.S4)
    val connecting = add.step == PairStep.CONNECTING
    StepRow(stringResource(R.string.add_step_found), StepState.DONE)
    StepRow(stringResource(R.string.add_step_code), if (connecting) StepState.DONE else StepState.CURRENT)
    StepRow(stringResource(R.string.add_step_connect), if (connecting) StepState.CURRENT else StepState.LATER)
    CancelButton(a)
}

@Composable
private fun ColumnScope.AddProblemView(problem: AddProblem, a: DevicesActions) {
    TitleText(stringResource(R.string.add_title), OuverType.StateTitle)
    Gap(Space.S4)
    val text = when (problem) {
        AddProblem.SEARCH_FAILED -> R.string.add_problem_search
        AddProblem.PAIR_REFUSED -> R.string.add_problem_refused
        AddProblem.PAIR_TIMED_OUT -> R.string.add_problem_timed_out
        AddProblem.NOT_REACHED -> R.string.add_problem_not_reached
        AddProblem.NEEDS_UPDATE -> R.string.device_needs_update_sub
        AddProblem.NOT_OUVER -> R.string.device_not_ouver_sub
    }
    val saved = problem in setOf(AddProblem.NOT_REACHED, AddProblem.NEEDS_UPDATE, AddProblem.NOT_OUVER)
    Banner(stringResource(text), if (problem == AddProblem.NOT_REACHED) BannerKind.INFO else BannerKind.ERROR)
    Gap(Space.S4)
    ActionRow(if (saved) listOf(false) else listOf(true, false)) { retry, m ->
        if (retry) {
            OuverButton(stringResource(R.string.device_try_again), a.onSearchAgain, m, icon = OuverIcons.Refresh)
        } else {
            OuverButton(stringResource(if (saved) R.string.add_close else R.string.add_cancel), a.onCloseAdd, m, kind = ButtonKind.GHOST)
        }
    }
}

/** The sheet has no close button of its own, so phones in portrait get Cancel at the bottom. */
@Composable
private fun CancelButton(a: DevicesActions) {
    if (LocalSizeClass.current != SizeClass.PHONE_PORTRAIT) return
    Gap(Space.S5)
    OuverButton(stringResource(R.string.add_cancel), a.onCloseAdd, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
}
