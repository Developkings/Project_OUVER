package org.ouver.app.recording

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.HGap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.ScreenSurface
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.TypeSize

/*
 * Layouts per size class (ui-quality rule 3), from the approved round2 mockups:
 * - phone portrait: one scrolling column, as in phones.html "6. Recording test";
 * - phone landscape: prompt card on the left, record button and last take on the right;
 * - tablet portrait: the tablet prompt card on top, the prompt list filling the rest;
 * - tablet landscape: tablets.html "3. Recording test", prompt card and list side by side (1.25 : 1).
 * The tool is opened on its own, so a back button stands where the mockup shows the navigation rail.
 */

@Composable
fun RecordingScreen(state: RecordingState, controller: RecordingController, onBack: () -> Unit, onRecord: () -> Unit, onExport: () -> Unit) {
    ScreenSurface {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (LocalSizeClass.current) {
                SizeClass.PHONE_PORTRAIT -> PhonePortrait(state, controller, onBack, onRecord, onExport)
                SizeClass.PHONE_LANDSCAPE -> PhoneLandscape(state, controller, onBack, onRecord, onExport)
                SizeClass.TABLET_PORTRAIT -> TabletPortrait(state, controller, onBack, onRecord, onExport)
                SizeClass.TABLET_LANDSCAPE -> TabletLandscape(state, controller, onBack, onRecord, onExport)
            }
        }
    }
}

@Composable
private fun Header(onBack: () -> Unit, big: Boolean, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(Size.Hit + Space.S4), verticalAlignment = Alignment.CenterVertically) {
        OuverIconButton(OuverIcons.Back, stringResource(R.string.rec_back), onBack, tint = OuverColor.Text1)
        HGap(Space.S1)
        NoWrapText(stringResource(R.string.rec_title), if (big) OuverType.PageTitle else OuverType.StateTitle)
        HGap(Space.S2)
        DebugTag()
        Box(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun NoticeBanner(state: RecordingState, controller: RecordingController) {
    val notice = state.notice
    if (notice != null) {
        val text = stringResource(
            when (notice) {
                Notice.MIC_DENIED -> R.string.rec_notice_mic_denied
                Notice.MIC_FAILED -> R.string.rec_notice_mic_failed
                Notice.TOO_SHORT -> R.string.rec_notice_too_short
                Notice.SAVE_FAILED -> R.string.rec_notice_save_failed
                Notice.EXPORT_FAILED -> R.string.rec_notice_export_failed
                Notice.PROMPTS_FAILED -> R.string.rec_notice_prompts_failed
                Notice.LIST_KEPT_ASIDE -> R.string.rec_notice_list_kept
                Notice.MODEL_MISSING -> R.string.rec_notice_model_missing
                Notice.ENGINE_FAILED -> R.string.rec_notice_engine_failed
            },
        )
        val kind = if (notice == Notice.MODEL_MISSING || notice == Notice.TOO_SHORT) BannerKind.INFO else BannerKind.ERROR
        Banner(text, kind, Modifier.fillMaxWidth()) {
            OuverButton(stringResource(R.string.rec_dismiss), controller::dismissNotice, kind = ButtonKind.GHOST)
        }
        Gap(Space.S3)
    } else if (state.waiting > 0) {
        NoWrapText(stringResource(R.string.rec_waiting, state.waiting), OuverType.LabelSmall, color = OuverColor.Text3)
        Gap(Space.S2)
    }
}

@Composable
private fun PromptCard(state: RecordingState, wordSize: androidx.compose.ui.unit.TextUnit, strip: Boolean, modifier: Modifier = Modifier) {
    OuverCard(modifier.fillMaxWidth()) {
        PromptTop(state)
        Gap(Space.S5)
        PromptWord(state, wordSize)
        if (strip) {
            Gap(Space.S4)
            PromptStrip(state)
        }
    }
}

@Composable
private fun LastTakeCard(state: RecordingState, controller: RecordingController, modifier: Modifier = Modifier) {
    OuverCard(modifier.fillMaxWidth()) {
        LastTakeHead(state, wide = false)
        Gap(Space.S3)
        Wave(state, controller, Modifier.fillMaxWidth())
        Gap(Space.S3)
        RedoKeep(state, controller, Modifier.fillMaxWidth())
    }
}

@Composable
private fun PhonePortrait(state: RecordingState, controller: RecordingController, onBack: () -> Unit, onRecord: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.S4, vertical = Space.S2)) {
        Header(onBack, big = false)
        Gap(Space.S2)
        ChoiceChips(state, controller)
        Gap(Space.S3)
        NoticeBanner(state, controller)
        PromptCard(state, TypeSize.Prompt, strip = true)
        CaptureBlock(state, onRecord, Size.CaptureButton, Modifier.fillMaxWidth().padding(vertical = Space.S6))
        LastTakeCard(state, controller)
        Gap(Space.S3)
        ExportButton(state, onExport, Modifier.fillMaxWidth())
        Gap(Space.S4)
    }
}

@Composable
private fun PhoneLandscape(state: RecordingState, controller: RecordingController, onBack: () -> Unit, onRecord: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.S4, vertical = Space.S1)) {
        Header(onBack, big = false) { ExportButton(state, onExport) }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                ChoiceChips(state, controller)
                Gap(Space.S3)
                NoticeBanner(state, controller)
                PromptCard(state, TypeSize.PromptCompact, strip = true)
                Gap(Space.S3)
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CaptureBlock(state, onRecord, Size.CaptureButton, Modifier.padding(vertical = Space.S2))
                Gap(Space.S3)
                LastTakeCard(state, controller)
                Gap(Space.S3)
            }
        }
    }
}

/** The tablet prompt card: prompt, record button and last take in one card, as in tablets.html. */
@Composable
private fun TabletPromptCard(state: RecordingState, controller: RecordingController, onRecord: () -> Unit, wordSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    OuverCard(modifier, padding = Space.S6) {
        PromptTop(state, OuverType.Label)
        SpacerWeight()
        PromptWord(state, wordSize)
        SpacerWeight()
        CaptureBlock(state, onRecord, Size.CaptureButtonWide, Modifier.fillMaxWidth())
        SpacerWeight()
        LastTakeHead(state, wide = true)
        Gap(Space.S3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Wave(state, controller, Modifier.weight(1f))
            HGap(Space.S3)
            RedoKeep(state, controller, fill = false)
        }
    }
}

@Composable
private fun ColumnScope.SpacerWeight() = Box(Modifier.weight(1f).padding(vertical = Space.S2))

@Composable
private fun PromptListCard(state: RecordingState, modifier: Modifier) {
    OuverCard(modifier, padding = Space.S2) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.S3, vertical = Space.S2), verticalAlignment = Alignment.CenterVertically) {
            CardTitle(stringResource(R.string.rec_prompts))
            Box(Modifier.weight(1f))
            NoWrapText(stringResource(R.string.rec_takes_progress, state.sessionTakes.size, state.totalTakes), OuverType.LabelSmall, color = OuverColor.Text2)
        }
        val list = rememberLazyListState()
        val current = state.position?.index ?: 0
        LaunchedEffect(current) { if (current > 0) list.animateScrollToItem((current - 3).coerceAtLeast(0)) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
            itemsIndexed(state.prompts) { i, prompt -> PromptRow(i + 1, prompt, state) }
        }
    }
}

@Composable
private fun TabletPortrait(state: RecordingState, controller: RecordingController, onBack: () -> Unit, onRecord: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.S6, vertical = Space.S3)) {
        Header(onBack, big = true) { ExportButton(state, onExport) }
        Gap(Space.S2)
        ChoiceChips(state, controller)
        Gap(Space.S4)
        NoticeBanner(state, controller)
        TabletPromptCard(state, controller, onRecord, TypeSize.PromptMid, Modifier.fillMaxWidth().weight(1.2f))
        Gap(Space.S4)
        PromptListCard(state, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun TabletLandscape(state: RecordingState, controller: RecordingController, onBack: () -> Unit, onRecord: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.S6, vertical = Space.S3)) {
        Header(onBack, big = true) {
            ChoiceChips(state, controller)
            HGap(Space.S3)
            ExportButton(state, onExport)
        }
        Gap(Space.S4)
        NoticeBanner(state, controller)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
            TabletPromptCard(state, controller, onRecord, TypeSize.PromptWide, Modifier.weight(1.25f).fillMaxHeight())
            PromptListCard(state, Modifier.weight(1f).fillMaxHeight())
        }
    }
}
