package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/**
 * The camera's barcode reading ([BarcodeScanState]). The camera reports codes at frame rate: one
 * lookup runs at a time, a code that found nothing rests for [COOLDOWN_MS] instead of asking Open
 * Food Facts again on every frame, and a product found after the camera closed is not logged.
 */
internal class BarcodeScan(
    private val transient: MutableStateFlow<Transient>,
    private val services: DayServices,
    private val edits: DayEdits,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    fun onCode(
        code: String,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        val nowMs = clock.millis()
        if (!transient.claim(code, nowMs)) return
        scope.launch {
            when (val lookup = services.barcodes.product(code)) {
                is ProductLookup.Found -> log(lookup.product, code, day, time, italian)
                ProductLookup.NotFound -> failed(code, AppMessage.ProductNotFound)
                ProductLookup.Unavailable -> failed(code, AppMessage.ProductLookupFailed)
            }
        }
    }

    private fun isLookingUp(code: String) = isLookingUp(transient.value, code)

    private suspend fun log(
        product: BrandedProduct,
        code: String,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        if (!isLookingUp(code)) return
        val meal = edits.logProduct(product, day, time, italian)
        if (meal == null) {
            failed(code, AppMessage.ProductNotFound)
            return
        }
        val opened = DayOverlay.MealDetail(meal.id, ExpandedItem(meal.items.single().id))
        transient.update { ui -> if (isLookingUp(ui, code)) ui.copy(overlay = opened) else ui }
    }

    private fun failed(
        code: String,
        message: AppMessage,
    ) {
        if (!isLookingUp(code)) return
        val cooldown = BarcodeScanState.Cooldown(code, clock.millis() + COOLDOWN_MS)
        transient.update { ui -> ui.withScan { scan -> if (scan == BarcodeScanState.LookingUp(code)) cooldown else scan } }
        toaster.show(message, null, null)
    }

    private companion object {
        const val COOLDOWN_MS = 5_000L

        fun isLookingUp(
            ui: Transient,
            code: String,
        ) = (ui.overlay as? DayOverlay.Camera)?.scanState == BarcodeScanState.LookingUp(code)

        /** Moves the open camera to looking [code] up; false if it is closed, busy, or resting on that code. */
        fun MutableStateFlow<Transient>.claim(
            code: String,
            nowMs: Long,
        ): Boolean {
            while (true) {
                val current = value
                val camera = current.overlay as? DayOverlay.Camera ?: return false
                val busy =
                    when (val scan = camera.scanState) {
                        BarcodeScanState.Scanning -> false
                        is BarcodeScanState.LookingUp -> true
                        is BarcodeScanState.Cooldown -> scan.failedCode == code && nowMs < scan.untilMs
                    }
                if (busy) return false
                if (compareAndSet(current, current.copy(overlay = camera.copy(scanState = BarcodeScanState.LookingUp(code))))) return true
            }
        }
    }
}
