package org.ouver.app.bench

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import org.ouver.app.R
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.ScreenSurface
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText

/**
 * The captions model bench (docs/plan.md, M09e item 4). Debug builds only, with its own launcher entry.
 * A developer tool: it needs to work, not to look finished (the UI pass is M13a).
 *
 * `adb shell am start -n org.ouver.app/.bench.BenchActivity --es org.ouver.app.bench.RUN all` runs every
 * clip without a tap and writes files/bench/done when finished (e2e/m09e-bench.sh).
 */
class BenchActivity : ComponentActivity() {

    private lateinit var controller: BenchController

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.startLive() else controller.micDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = BenchController(applicationContext)
        if (savedInstanceState == null && intent.getStringExtra(EXTRA_RUN) == "all") controller.runAll()
        val motion = Motion.read(this)
        setContent {
            OuverTheme(motion) {
                val state by controller.state.collectAsState()
                BenchScreen(state, controller, onLive = ::onLive)
            }
        }
    }

    private fun onLive() {
        if (controller.state.value.live) {
            controller.stopLive()
        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            controller.startLive()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onStop() {
        super.onStop()
        // The microphone is never kept open behind another app.
        controller.stopLive()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) controller.close()
    }

    companion object {
        const val EXTRA_RUN = "org.ouver.app.bench.RUN"
    }
}

@Composable
private fun BenchScreen(state: BenchState, controller: BenchController, onLive: () -> Unit) {
    ScreenSurface {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Space.S4),
            verticalArrangement = Arrangement.spacedBy(Space.S3),
        ) {
            PageTitle(stringResource(R.string.bench_title))
            SubText(stringResource(R.string.bench_model_folder, controller.modelDir.path))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                BenchController.LANGUAGES.forEach { lang ->
                    OuverChip(lang, active = state.language == lang, onClick = { controller.setLanguage(lang) })
                }
            }
            val idle = state.busy == null
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                OuverButton(stringResource(R.string.bench_load), controller::loadModels, enabled = idle)
                OuverButton(stringResource(R.string.bench_clip), controller::runTestClip, enabled = idle)
                OuverButton(stringResource(R.string.bench_takes), controller::runTakes, enabled = idle)
                OuverButton(
                    stringResource(if (state.live) R.string.bench_live_stop else R.string.bench_live_start),
                    onLive,
                    kind = if (state.live) ButtonKind.AMBER else ButtonKind.TEAL,
                    enabled = idle || state.live,
                )
            }
            state.busy?.let { SubText(it) }
            if (state.live || state.liveText.isNotEmpty()) {
                OuverCard(Modifier.fillMaxWidth()) { Text(state.liveText, style = OuverType.SaidLive) }
            }
            OuverCard(Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(
                        state.lines.joinToString("\n").ifEmpty { stringResource(R.string.bench_empty) },
                        style = OuverType.BodySmall,
                    )
                }
            }
        }
    }
}
