package org.ouver.app.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.AppFrame
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.BatteryLevel
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ChoiceRows
import org.ouver.app.ui.design.ConversationLine
import org.ouver.app.ui.design.Destination
import org.ouver.app.ui.design.Equalizer
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LineStyle
import org.ouver.app.ui.design.LiveTag
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.NavRail
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OledPreview
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverMenu
import org.ouver.app.ui.design.OuverProgress
import org.ouver.app.ui.design.OuverSegmented
import org.ouver.app.ui.design.OuverTextField
import org.ouver.app.ui.design.OuverTheme
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.PillNav
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.RoundAction
import org.ouver.app.ui.design.RoundKind
import org.ouver.app.ui.design.ScreenSurface
import org.ouver.app.ui.design.SegmentOption
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.Speaker
import org.ouver.app.ui.design.Splash
import org.ouver.app.ui.design.StatusDot
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.ui.design.Units

/**
 * Debug builds only: every design-system component in every state, on one scrolling page.
 * Pressed states show while a control is held. The motion switch at the top previews the
 * reduced-motion behaviour without changing the system setting.
 * Start it with: adb shell am start -n org.ouver.app/.gallery.GalleryActivity
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val systemReduced = Motion.read(this).reduced
        setContent {
            var reduced by rememberSaveable { mutableStateOf(systemReduced) }
            var splash by rememberSaveable { mutableStateOf(false) }
            OuverTheme(Motion(reduced)) {
                if (splash) {
                    Splash(onDone = { splash = false })
                } else {
                    Gallery(reduced, { reduced = it }, onSplash = { splash = true })
                }
            }
        }
    }
}

@Composable
private fun Gallery(reduced: Boolean, onReduced: (Boolean) -> Unit, onSplash: () -> Unit) {
    ScreenSurface {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Space.S4),
            verticalArrangement = Arrangement.spacedBy(Space.S5),
        ) {
            PageTitle(stringResource(R.string.gallery_title))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                OuverToggle(reduced, onReduced, stringResource(R.string.gallery_reduced_motion))
                NoWrapText(stringResource(R.string.gallery_reduced_motion), OuverType.Label)
            }
            Colours()
            TypeScale()
            Icons()
            Buttons()
            Rounds()
            ChipsAndToggles()
            Choices()
            Fields()
            Status()
            Texts()
            Conversation()
            Navigation()
            Section(R.string.gallery_splash) {
                OuverButton(stringResource(R.string.gallery_replay_splash), onSplash, icon = OuverIcons.Play)
            }
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(title))
        Gap(Space.S3)
        Column(verticalArrangement = Arrangement.spacedBy(Space.S3), content = content)
    }
}

@Composable
private fun Wrap(content: @Composable () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(Space.S3),
    verticalArrangement = Arrangement.spacedBy(Space.S3),
) { content() }

@Composable
private fun Colours() = Section(R.string.gallery_colours) {
    val swatches = listOf(
        OuverColor.Ink0, OuverColor.Ink1, OuverColor.Ink2, OuverColor.Ink3, OuverColor.Ink4, OuverColor.Line,
        OuverColor.Teal, OuverColor.Teal2, OuverColor.TealLight, OuverColor.Amber, OuverColor.Amber2, OuverColor.AmberLight,
        OuverColor.VoiceMe, OuverColor.VoiceA, OuverColor.VoiceB, OuverColor.VoiceNeutral,
        OuverColor.Text1, OuverColor.Text2, OuverColor.Text3, OuverColor.Danger,
    )
    Wrap {
        swatches.forEach { Box(Modifier.size(Size.Hit).background(it, RoundedCornerShape(Radius.S))) }
    }
}

@Composable
private fun TypeScale() = Section(R.string.gallery_type) {
    val sample = stringResource(R.string.gallery_sample)
    listOf(
        OuverType.PageTitle, OuverType.StateTitle, OuverType.CardTitle, OuverType.Figure,
        OuverType.SaidLive, OuverType.Said, OuverType.Body, OuverType.BodySmall,
        OuverType.Label, OuverType.LabelSmall, OuverType.Tag,
    ).forEach { NoWrapText(sample, it) }
}

@Composable
private fun Icons() = Section(R.string.gallery_icons) {
    val all: List<ImageVector> = with(OuverIcons) {
        listOf(Logo, Captions, Speak, Dictionary, Trainer, Devices, Settings, Mic, Pendant, Globe, Alert, Keyboard,
            Pause, Play, Plus, Check, Chevron, Back, Close, Info, Download, History, Watch)
    }
    Wrap {
        all.forEach { OuverIcon(it, OuverColor.Text1, size = Size.IconLarge) }
    }
    Wrap {
        OuverIcon(OuverIcons.Speak, OuverColor.Amber)
        OuverIcon(OuverIcons.Mic, OuverColor.Teal)
    }
}

@Composable
private fun Buttons() = Section(R.string.gallery_buttons) {
    val label = stringResource(R.string.gallery_button)
    ButtonKind.entries.forEach { kind ->
        Wrap {
            OuverButton(label, {}, kind = kind)
            OuverButton(label, {}, kind = kind, icon = OuverIcons.Plus)
            OuverButton(label, {}, kind = kind, enabled = false)
        }
    }
    val icon = stringResource(R.string.gallery_icon_button)
    Wrap {
        OuverIconButton(OuverIcons.Settings, icon, {})
        OuverIconButton(OuverIcons.Settings, icon, {}, soft = true)
        OuverIconButton(OuverIcons.Settings, icon, {}, enabled = false)
        OuverIconButton(OuverIcons.Settings, icon, {}, soft = true, enabled = false)
    }
}

@Composable
private fun Rounds() = Section(R.string.gallery_rounds) {
    val label = stringResource(R.string.gallery_button)
    listOf(true, false).forEach { enabled ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S5), verticalAlignment = Alignment.Bottom) {
            RoundAction(RoundKind.WARN, OuverIcons.Alert, label, {}, enabled = enabled)
            RoundAction(RoundKind.MAIN, OuverIcons.Pause, label, {}, enabled = enabled)
            RoundAction(RoundKind.SPEAK, OuverIcons.Speak, label, {}, enabled = enabled)
        }
    }
}

@Composable
private fun ChipsAndToggles() = Section(R.string.gallery_chips) {
    val label = stringResource(R.string.gallery_chip)
    Wrap {
        OuverChip(label)
        OuverChip(label, icon = OuverIcons.Mic)
        OuverChip(label, icon = OuverIcons.Globe, trailing = stringResource(R.string.gallery_trailing))
        OuverChip(label, icon = OuverIcons.History, onClick = {})
    }
    var on by rememberSaveable { mutableStateOf(true) }
    val desc = stringResource(R.string.gallery_toggle)
    Wrap {
        OuverToggle(on, { on = it }, desc)
        OuverToggle(!on, { on = !it }, desc)
        OuverToggle(true, {}, desc, enabled = false)
        OuverToggle(false, {}, desc, enabled = false)
    }
}

@Composable
private fun Choices() = Section(R.string.gallery_choices) {
    val item = stringResource(R.string.gallery_chip)
    var two by rememberSaveable { mutableIntStateOf(0) }
    var three by rememberSaveable { mutableIntStateOf(1) }
    OuverSegmented(listOf(SegmentOption(item), SegmentOption(item, OuverIcons.Mic)), two, { two = it })
    OuverSegmented(List(3) { SegmentOption(item) }, three, { three = it })
    (1..5).forEach { count ->
        ChoiceRows((1..count).toList()) { n, mod -> OuverButton("$item $n", {}, mod, kind = ButtonKind.GHOST) }
    }
    ActionRow(listOf(ButtonKind.GHOST, ButtonKind.TEAL)) { kind, mod ->
        OuverButton(stringResource(R.string.gallery_button), {}, mod, kind = kind)
    }
}

@Composable
private fun Fields() = Section(R.string.gallery_fields) {
    var text by rememberSaveable { mutableStateOf("") }
    val placeholder = stringResource(R.string.gallery_placeholder)
    OuverTextField(text, { text = it }, placeholder, Modifier.fillMaxWidth())
    OuverTextField(stringResource(R.string.gallery_sample), {}, placeholder, Modifier.fillMaxWidth(), icon = OuverIcons.Keyboard)
    var open by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    val items = listOf(stringResource(R.string.gallery_chip), stringResource(R.string.gallery_trailing))
    Box {
        OuverChip(items[picked], icon = OuverIcons.Globe, onClick = { open = true })
        OuverMenu(open, { open = false }, items, picked) { picked = it; open = false }
    }
}

@Composable
private fun Status() = Section(R.string.gallery_status) {
    val text = stringResource(R.string.gallery_banner)
    Banner(text, BannerKind.INFO)
    Banner(text, BannerKind.ERROR)
    Banner(text, BannerKind.INFO, action = { OuverButton(stringResource(R.string.gallery_button), {}, kind = ButtonKind.GHOST) })
    var fraction by rememberSaveable { mutableFloatStateOf(0.4f) }
    listOf(0f, fraction, 1f).forEach { OuverProgress(it, Modifier.fillMaxWidth()) }
    OuverButton(Units.percent((fraction * 100).toInt()), { fraction = (fraction + 0.2f) % 1f }, kind = ButtonKind.GHOST)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(true)
        StatusDot(false)
        BatteryLevel(15)
        BatteryLevel(80)
    }
    OledPreview(stringResource(R.string.gallery_speaker), stringResource(R.string.gallery_sample))
    OledPreview(null, "")
}

@Composable
private fun Texts() = Section(R.string.gallery_text) {
    val long = stringResource(R.string.gallery_long)
    NoWrapText(long, OuverType.Body)
    TruncatedText(long, OuverType.Body, maxLines = 2)
    SubText(long)
}

@Composable
private fun Conversation() = Section(R.string.gallery_conversation) {
    val said = stringResource(R.string.gallery_sample)
    val name = stringResource(R.string.gallery_speaker)
    ConversationLine(Speaker(name, OuverColor.VoiceA, name.take(1)), said, LineStyle.OLD)
    ConversationLine(Speaker(name, OuverColor.VoiceB, name.take(1)), said, LineStyle.NORMAL)
    ConversationLine(Speaker(null, OuverColor.VoiceMe), said, LineStyle.ME)
    ConversationLine(Speaker(null, OuverColor.VoiceNeutral), said, LineStyle.LIVE, liveTag = stringResource(R.string.captions_live_tag))
    ConversationLine(Speaker(name, OuverColor.VoiceA, name.take(1)), said, LineStyle.LIVE, liveTag = stringResource(R.string.captions_live_tag), wide = true)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
        LiveTag(stringResource(R.string.captions_live_tag), OuverColor.Teal)
        Equalizer(active = true)
        Equalizer(active = false)
    }
}

@Composable
private fun Navigation() = Section(R.string.gallery_navigation) {
    var selected by rememberSaveable { mutableStateOf(Destination.CAPTIONS) }
    PillNav(selected, { selected = it })
    Row(Modifier.height(Size.SideColumnCompact * 2), horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
        NavRail(selected, { selected = it })
        NavRail(selected, { selected = it }, compact = true)
    }
    BackHeader(stringResource(R.string.gallery_title), stringResource(R.string.nav_back), {})
    // The app frame for the current size class: pill nav in portrait, rail in landscape (rotate to see both).
    Box(Modifier.fillMaxWidth().height(Size.SideColumnCompact * 2)) {
        AppFrame(selected, { selected = it }) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SubText(stringResource(R.string.gallery_frame)) }
        }
    }
}
