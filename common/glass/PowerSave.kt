package app.materialbox.common

import androidx.compose.runtime.staticCompositionLocalOf

/** True while Battery Saver is on: blur, trailers and idle animations stop. */
val LocalPowerSave = staticCompositionLocalOf { false }
