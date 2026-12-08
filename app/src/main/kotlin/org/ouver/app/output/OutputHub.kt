package org.ouver.app.output

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.ouver.core.output.CaptionFanOut
import org.ouver.core.output.CaptionOutput
import org.ouver.core.output.Shown

/**
 * Where captions go besides the phone screen, all at once: the Ouver display, the USB monocle, and the
 * smartband when the user turned it on. With none of them, the phone screen alone shows captions
 * (phone-only mode). Each output runs apart, so a slow or unplugged one never holds up the others.
 */
class OutputHub(
    display: CaptionOutput,
    monocle: CaptionOutput,
    private val smartband: CaptionOutput,
    smartbandOn: StateFlow<Boolean>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val fan = CaptionFanOut(scope)

    init {
        fan.add(display)
        fan.add(monocle)
        scope.launch {
            smartbandOn.collect { on -> if (on) fan.add(smartband) else fan.remove(smartband) }
        }
    }

    fun offer(shown: Shown) = fan.offer(shown)
}
