package ai.opencode.feature.voice

import androidx.compose.runtime.compositionLocalOf
import dev.chrisbanes.haze.HazeState

/** The session screen's transcript source for the composer's frosted surface; `null` without one. */
val LocalComposerBackdropHaze = compositionLocalOf<HazeState?> { null }
