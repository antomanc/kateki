package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Accessibility labels for the dock's buttons and field. */
data class InputDockLabels(
    val placeholder: String,
    val dictate: String,
    val camera: String,
    val send: String,
    val listening: String,
    val stopDictation: String,
    val photoNote: String,
    val removePhoto: String,
)

/**
 * The floating input pill over a soft scrim. The caller places it at the bottom and applies
 * `imePadding()` so it rides the keyboard 1:1. Mic and camera give way to a send button as
 * soon as there is text. [suggestions] shows above the pill while the field is focused and empty.
 * While [listening], spoken words stream into the field and a breathing accent mic replaces
 * every other button: tapping it ends dictation. An attached [photo] sits at the start of the
 * pill (tap to remove it) and can be sent alone or with a note.
 *
 * The composer is open while the field has focus, reported through [onOpenChange] so the caller
 * can block the page behind it. It closes on send, on the camera, and when the keyboard goes
 * away (back gesture), so it is never left open without a keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InputDock(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    labels: InputDockLabels,
    modifier: Modifier = Modifier,
    listening: Boolean = false,
    photo: String? = null,
    onRemovePhoto: () -> Unit = {},
    onOpenChange: (Boolean) -> Unit = {},
    banner: (@Composable () -> Unit)? = null,
    suggestions: (@Composable () -> Unit)? = null,
    fieldFocus: FocusRequester? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val typing = value.isNotBlank()
    val sendable = typing || photo != null
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    var hadKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (hadKeyboard && !imeVisible) focusManager.clearFocus()
        hadKeyboard = imeVisible
    }
    val send = {
        if (sendable && !listening) {
            onSend()
            focusManager.clearFocus()
        }
    }
    val fieldState = rememberSyncedTextFieldState(value, onValueChange)
    // A live label or preview must never share a baseline with diary text behind the scrim.
    val needsPaper = !focused || (typing && suggestions != null)
    val still = LocalReducedMotion.current
    val ground by animateFloatAsState(if (needsPaper) 1f else 0f, if (still) snap() else Motion.settle(), label = "dockGround")
    Column(
        modifier
            .fillMaxWidth()
            .drawWithCache {
                // Reach opaque paper at the first control, even when a target banner is present.
                val fade =
                    Brush.verticalGradient(
                        colors = listOf(colors.canvas.copy(alpha = 0f), colors.canvas),
                        endY = DockFade.toPx(),
                    )
                onDrawBehind { drawRect(fade, alpha = ground) }
            }.padding(start = 12.dp, end = 12.dp, top = DockFade, bottom = 14.dp),
    ) {
        val enter = if (still) EnterTransition.None else fadeIn(Motion.ease(150))
        val exit = if (still) ExitTransition.None else fadeOut(Motion.ease(90))
        AnimatedVisibility(visible = suggestions != null && focused, enter = enter, exit = exit) {
            Box(Modifier.padding(bottom = 10.dp)) { suggestions?.invoke() }
        }
        AnimatedVisibility(visible = banner != null, enter = enter, exit = exit) {
            Box(Modifier.padding(bottom = 8.dp)) { banner?.invoke() }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .shadow(8.dp, CircleShape, ambientColor = colors.shade, spotColor = colors.shade)
                .clip(CircleShape)
                .background(colors.field)
                .border(1.dp, colors.rule, CircleShape)
                .padding(start = if (photo != null) 8.dp else 20.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (photo != null) {
                Box(
                    Modifier
                        .padding(end = 12.dp)
                        .pressScale(onClickLabel = labels.removePhoto, onClick = onRemovePhoto)
                        .semantics { contentDescription = labels.removePhoto },
                ) {
                    MealPhoto(photo, size = 40.dp)
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(colors.ink),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Close, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(9.dp))
                    }
                }
            }
            BasicTextField(
                state = fieldState,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = type.input.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { send() },
                modifier =
                    Modifier
                        .weight(1f)
                        .then(if (fieldFocus != null) Modifier.focusRequester(fieldFocus) else Modifier)
                        .onFocusChanged {
                            if (it.isFocused != focused) onOpenChange(it.isFocused)
                            focused = it.isFocused
                        }.semantics { contentDescription = labels.placeholder },
                decorator = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                when {
                                    listening -> labels.listening
                                    photo != null -> labels.photoNote
                                    else -> labels.placeholder
                                },
                                style = type.input,
                                color = colors.placeholder,
                                maxLines = 1,
                            )
                        }
                        field()
                    }
                },
            )
            val action =
                when {
                    listening -> DockAction.STOP
                    sendable -> DockAction.SEND
                    else -> DockAction.CAPTURE
                }
            DockActions(action, labels, onDictate, onCamera, send)
        }
    }
}

private enum class DockAction { CAPTURE, STOP, SEND }

@Composable
private fun DockActions(
    action: DockAction,
    labels: InputDockLabels,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    send: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val focus = LocalFocusManager.current
    Box(
        Modifier.inkArrival(action) { remaining ->
            val scale = 1f - 0.16f * remaining
            val offset = 4.dp.toPx() * remaining
            withTransform({
                translate(top = offset)
                scale(scale, scale)
            }) { this@inkArrival.drawContent() }
        },
        contentAlignment = Alignment.Center,
    ) {
        when (action) {
            DockAction.CAPTURE -> {
                Row {
                    DockIcon(InkIcons.Mic, labels.dictate, onDictate)
                    DockIcon(InkIcons.Camera, labels.camera) {
                        focus.clearFocus()
                        onCamera()
                    }
                }
            }

            DockAction.STOP -> {
                ListeningButton(labels.stopDictation, onDictate, Modifier.size(48.dp))
            }

            DockAction.SEND -> {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = labels.send, onClick = send)
                        .semantics { contentDescription = labels.send }
                        .padding(3.dp)
                        .background(colors.primaryButton, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.ArrowUp, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * The mic while listening: an accent disc that breathes slowly (still under reduced motion). The
 * caller sizes it; the dock and the planner's field share it.
 */
@Composable
internal fun ListeningButton(
    description: String,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val reduced = LocalReducedMotion.current
    val breath =
        if (reduced) {
            1f
        } else {
            val transition = rememberInfiniteTransition(label = "listening")
            val value by transition.animateFloat(
                initialValue = BREATH_MIN,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(BREATH_MS, easing = Motion.InkEase), RepeatMode.Reverse),
                label = "breath",
            )
            value
        }
    Box(
        modifier
            .pressScale(onClickLabel = description, onClick = onStop)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = breath
                    scaleY = breath
                }.clip(CircleShape)
                .background(colors.accent),
        )
        Icon(InkIcons.Mic, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(20.dp))
    }
}

private const val BREATH_MIN = 0.86f
private const val BREATH_MS = 900

@Composable
private fun DockIcon(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .pressScale(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = KatekiTheme.colors.ink, modifier = Modifier.size(22.dp))
    }
}

private val DockFade = 24.dp
