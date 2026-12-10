package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The day's one toast and the undo it carries ([ActiveToast]): shown, acted on, or timed out.
 */
internal class DayToasts(
    private val transient: MutableStateFlow<Transient>,
    private val undo: DayUndoController,
    private val ids: IdSource,
    private val scope: CoroutineScope,
) : Toaster {
    /** Shows [message], replacing any earlier toast. */
    override fun show(
        message: AppMessage,
        action: ToastAction?,
        undoable: Undoable?,
    ) {
        val shown = ActiveToast(Toast(ids.next(), message, action), undoable)
        transient.update { it.copy(toast = shown) }
    }

    /** The button of toast [toastId]; nothing if another toast has replaced it. */
    fun act(toastId: Long) {
        val active =
            transient
                .getAndUpdate { if (it.toast?.toast?.id == toastId) it.copy(toast = null) else it }
                .toast
                ?.takeIf { it.toast.id == toastId } ?: return
        when (active.toast.action ?: return) {
            ToastAction.UNDO, ToastAction.SEPARATE -> {
                if (active.undoable is Undoable.SittingJoin) {
                    transient.update { ui ->
                        if (ui.overlay is DayOverlay.SittingDetail) ui.copy(overlay = DayOverlay.None()) else ui
                    }
                }
                active.undoable?.let { scope.launch { undo.undo(it) } }
            }

            // The screen switches to the settings tab; here the toast just goes, and the selection with it.
            ToastAction.OPEN_SETTINGS -> {
                transient.update { ui -> if (ui.overlay is DayOverlay.None) ui.copy(overlay = DayOverlay.None()) else ui }
            }
        }
    }

    fun timeout(toastId: Long) {
        transient.update { ui ->
            if (ui.toast?.toast?.id == toastId) ui.copy(toast = null) else ui
        }
    }
}
