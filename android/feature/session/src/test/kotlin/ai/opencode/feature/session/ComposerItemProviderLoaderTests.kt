package ai.opencode.feature.session

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerItemProviderLoaderTests {
    @Test
    fun trailingControlIsSendWhenCanSendElseStopOrDimmedSend() {
        val cases = listOf(
            Triple(false, false, ComposerTrailingControl.Send(enabled = false)),
            Triple(false, true, ComposerTrailingControl.Send(enabled = true)),
            Triple(true, false, ComposerTrailingControl.Stop),
            Triple(true, true, ComposerTrailingControl.Send(enabled = true)),
        )
        for ((isRunning, canSend, expected) in cases) {
            val controls = ComposerControls.make(isRunning = isRunning, canSend = canSend)
            val message = "isRunning=$isRunning canSend=$canSend"
            assertEquals(message, ComposerControls(expected), controls)
            assertEquals(message, expected, controls.trailing)
        }
    }

    @Test
    fun trailingControlsUseSendAndStopSymbols() {
        assertEquals("arrow.up", ComposerTrailingControl.Send(enabled = true).symbolName)
        assertEquals("arrow.up", ComposerTrailingControl.Send(enabled = false).symbolName)
        assertEquals("stop.fill", ComposerTrailingControl.Stop.symbolName)
    }
}
