package org.ouver.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.WrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.LoadingLine
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.ui.design.TruncatedText
import org.ouver.core.output.RelaySettings

/** An app the user can switch on for the relay. [icon] is null while it loads or if Android has none. */
class RelayApp(val packageName: String, val label: String, val icon: ImageBitmap?)

class RelayState(
    val settings: RelaySettings,
    /** Android lets Ouver read notifications (the user allows it on Android's own settings page). */
    val access: Boolean,
    val apps: List<RelayApp>,
)

class RelayActions(
    val onBack: () -> Unit,
    val onEnabled: (Boolean) -> Unit,
    val onApp: (String, Boolean) -> Unit,
    val onOpenAccess: () -> Unit,
)

/**
 * Notification relay (approved mockups: round1 phones.html screen 9, tablets.html screen 6). Off by
 * default; only the apps switched on here reach the display, and nothing is logged.
 */
@Composable
fun RelayScreen(s: RelayState, a: RelayActions) {
    when (LocalSizeClass.current) {
        SizeClass.PHONE_PORTRAIT -> Column(Modifier.fillMaxSize().padding(horizontal = Space.S4)) {
            Header(a)
            Column(Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                Controls(s, a)
                AppList(s, a)
            }
        }
        SizeClass.TABLET_PORTRAIT -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = Size.ContentMax).fillMaxHeight().padding(horizontal = Space.S6)) {
                Header(a)
                Column(Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                    Controls(s, a)
                    AppList(s, a)
                }
            }
        }
        else -> Column(Modifier.fillMaxSize()) {
            Header(a)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
                Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                    Controls(s, a)
                }
                Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    AppList(s, a)
                }
            }
        }
    }
}

@Composable
private fun Header(a: RelayActions) =
    org.ouver.app.ui.design.BackHeader(stringResource(R.string.relay_screen_title), stringResource(R.string.nav_back), a.onBack)

/** The main switch, the Android access step and the privacy line. */
@Composable
private fun Controls(s: RelayState, a: RelayActions) {
    // M13a-4: the switch and the chevron are pinned, so they drop under the title only where the
    // title alone does not fit beside them (German and French titles were cut).
    OuverCard(Modifier.fillMaxWidth()) {
        TextActionRow(
            Modifier.fillMaxWidth(),
            leading = { DeviceIcon(OuverIcons.Bell, dim = !s.settings.enabled) },
            pinned = { OuverToggle(s.settings.enabled, a.onEnabled, stringResource(R.string.relay_show)) },
        ) {
            Column {
                CardTitle(stringResource(R.string.relay_show))
                SubText(stringResource(R.string.relay_off_by_default))
            }
        }
    }
    if (s.access) {
        OuverCard(Modifier.fillMaxWidth()) {
            TextActionRow(
                Modifier.fillMaxWidth(),
                leading = { DeviceIcon(OuverIcons.Check) },
                pinned = { OuverIconButton(OuverIcons.Chevron, stringResource(R.string.relay_access), a.onOpenAccess) },
            ) {
                Column {
                    CardTitle(stringResource(R.string.relay_access))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                        ToneDot(OuverColor.Teal)
                        WrapText(stringResource(R.string.relay_access_allowed), OuverType.LabelSmall, color = OuverColor.Teal)
                    }
                }
            }
        }
    } else {
        OuverCard(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.relay_step_title))
            Gap(Space.S2)
            SubText(stringResource(R.string.relay_step_text))
            Gap(Space.S3)
            OuverButton(stringResource(R.string.relay_allow_access), a.onOpenAccess, Modifier.fillMaxWidth(), kind = ButtonKind.TEAL)
            Gap(Space.S3)
            SubText(stringResource(R.string.relay_restricted_hint))
        }
    }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.S2), modifier = Modifier.padding(horizontal = Space.S1)) {
        OuverIcon(OuverIcons.Lock, OuverColor.Teal, size = Size.IconSmall)
        SubText(stringResource(R.string.relay_privacy))
    }
}

/** Every app that has a launcher icon, each with its own switch. */
@Composable
private fun AppList(s: RelayState, a: RelayActions) {
    val on = s.apps.count { it.packageName in s.settings.apps }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        NoWrapText(stringResource(R.string.relay_apps), OuverType.Label)
        NoWrapText(stringResource(R.string.relay_apps_count, on, s.apps.size), OuverType.LabelSmall, color = OuverColor.Text3)
    }
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S2) {
        if (s.apps.isEmpty()) {
            LoadingLine(stringResource(R.string.relay_apps_loading), Modifier.padding(Space.S3))
        }
        s.apps.forEach { app ->
            val checked = app.packageName in s.settings.apps
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S3),
            ) {
                AppIcon(app)
                TruncatedText(app.label, OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f))
                OuverToggle(checked, { a.onApp(app.packageName, it) }, app.label)
            }
        }
    }
}

@Composable
private fun AppIcon(app: RelayApp) {
    val shape = RoundedCornerShape(Radius.S)
    val icon = app.icon
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(Size.Avatar).clip(shape))
    } else {
        Box(Modifier.size(Size.Avatar).clip(shape).background(OuverColor.GhostFill))
    }
}
