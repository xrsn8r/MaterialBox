package app.materialbox.ui

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.util.function.Consumer

/**
 * A bottom sheet of frosted glass. The system's compositor blurs the app behind it (it also turns
 * this off by itself in Battery Saver), so it costs less than blurring in the app and nothing once
 * the sheet has closed. [overVideo] keeps the picture sharp and only lets it shine through.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    overVideo: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val blur = rememberWindowBlur() && !LocalPowerSave.current && !overVideo
    val glass = when {
        blur -> 0.72f
        overVideo -> 0.9f
        else -> 1f
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = BottomSheetDefaults.ContainerColor.copy(alpha = glass),
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = if (blur) 0.2f else 0.32f),
    ) {
        val window = LocalView.current.dialogWindow()
        if (blur && window != null && Build.VERSION.SDK_INT >= 31) {
            val showing = sheetState.targetValue != SheetValue.Hidden
            LaunchedEffect(window, showing) {
                val from = window.attributes.blurBehindRadius
                animate(from.toFloat(), if (showing) BLUR_PX else 0f, animationSpec = tween(260)) { v, _ -> window.blurBehind(v.toInt()) }
            }
        }
        content()
    }
}

private const val BLUR_PX = 60f

private fun Window.blurBehind(radius: Int) {
    if (Build.VERSION.SDK_INT < 31 || attributes.blurBehindRadius == radius) return
    if (radius > 0) addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND) else clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    attributes = attributes.apply { blurBehindRadius = radius }
}

private fun View.dialogWindow(): Window? =
    generateSequence(this as Any?) { (it as? View)?.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window

/** Whether the system can blur behind windows right now. */
@Composable
private fun rememberWindowBlur(): Boolean {
    if (Build.VERSION.SDK_INT < 31) return false
    val manager = LocalContext.current.getSystemService(WindowManager::class.java) ?: return false
    var enabled by remember { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { enabled = it }
        manager.addCrossWindowBlurEnabledListener(listener)
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    return enabled
}
