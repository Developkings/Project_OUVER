package org.ouver.app.recording

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.ouver.app.R
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import java.io.File

/**
 * The recording test (docs/plan.md, M03): collects takes of a prompt list for the analysis tool.
 * Debug builds only; it has its own launcher entry from the debug manifest. Recordings stay in the
 * app's own storage and leave the phone only through the user's own export to the share sheet.
 */
class RecordingActivity : ComponentActivity() {

    private lateinit var controller: RecordingController

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.startRecording() else controller.micDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = RecordingController(applicationContext, RecordingScreenConfig.BAR_COUNT)
        val motion = Motion.read(this)
        setContent {
            OuverTheme(motion) {
                val state by controller.state.collectAsState()
                RecordingScreen(
                    state = state,
                    controller = controller,
                    onBack = { finish() },
                    onRecord = ::onRecord,
                    onExport = { controller.export(::share) },
                )
            }
        }
    }

    private fun onRecord() {
        if (controller.state.value.phase == Phase.RECORDING) {
            controller.stopRecording()
        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            controller.startRecording()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** Hands the zip to the share sheet; the receiving app gets read access to this one file only. */
    private fun share(zip: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.recordings", zip)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(zip.name, uri)
        startActivity(Intent.createChooser(send, getString(R.string.rec_share_title)))
    }

    override fun onStop() {
        super.onStop()
        // A take in progress becomes a pending take; nothing is kept without the user's Keep.
        controller.onBackground()
    }

    override fun onDestroy() {
        controller.close()
        super.onDestroy()
    }
}
