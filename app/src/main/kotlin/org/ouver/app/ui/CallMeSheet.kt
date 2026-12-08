package org.ouver.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverTextField
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.core.speech.CallMe

/**
 * "Call me" mode: the user's name and nicknames (M04b mockup, frame 2). A bottom sheet on phones in
 * portrait, a centred dialog elsewhere. The typed text survives rotation; nothing is saved until a button.
 */
@Composable
fun CallMeSheet(current: CallMeSettings, onSave: (CallMeSettings) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(current.name) }
    var others by rememberSaveable { mutableStateOf(current.others) }
    val canTurnOn = CallMe.parseNames(name, others).isNotEmpty()
    OuverDialog(onDismiss, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { on, m ->
            OuverButton(
                stringResource(if (on) R.string.call_me_turn_on else R.string.call_me_turn_off),
                { onSave(CallMeSettings(enabled = on, name = name, others = others)); onDismiss() },
                m,
                kind = if (on) ButtonKind.AMBER else ButtonKind.GHOST,
                enabled = !on || canTurnOn,
            )
        }
    }) {
        CardTitle(stringResource(R.string.call_me_title))
        Gap(Space.S2)
        SubText(stringResource(R.string.call_me_explain))
        Gap(Space.S4)
        NoWrapText(stringResource(R.string.call_me_name_label), OuverType.LabelSmall, color = OuverColor.Text2)
        Gap(Space.S2)
        OuverTextField(name, { name = it.take(CallMe.MAX_NAME_LENGTH) }, stringResource(R.string.call_me_name_placeholder), Modifier.fillMaxWidth(), icon = OuverIcons.User)
        Gap(Space.S3)
        NoWrapText(stringResource(R.string.call_me_others_label), OuverType.LabelSmall, color = OuverColor.Text2)
        Gap(Space.S2)
        OuverTextField(others, { others = it }, stringResource(R.string.call_me_others_placeholder), Modifier.fillMaxWidth())
        Gap(Space.S2)
        SubText(stringResource(R.string.call_me_hint))
    }
}

