package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

// AnimatedVisibility keeps the editor alive during exit. Its selection popups live in
// separate windows, so fading the surface alone leaves them floating over the next screen.
@Composable
internal fun Modifier.releaseFocusOnExit(visible: Boolean): Modifier {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var ownsFocus by remember { mutableStateOf(false) }
    SideEffect {
        if (!visible && ownsFocus) {
            keyboard?.hide()
            focus.clearFocus(force = true)
        }
    }
    return onFocusChanged { ownsFocus = it.hasFocus }.focusGroup()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClearFocusOnKeyboardDismiss(focused: Boolean) {
    if (!focused) return
    val focus = LocalFocusManager.current
    val visible = WindowInsets.isImeVisible
    var wasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (wasVisible && !visible) focus.clearFocus()
        wasVisible = visible
    }
}
