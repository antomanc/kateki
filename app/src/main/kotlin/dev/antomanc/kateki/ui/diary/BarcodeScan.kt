package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.NutritionLabel
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductCache
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/**
 * The camera's barcode reading ([BarcodeScanState]). The camera reports codes at frame rate: one
 * lookup runs at a time, a code that found nothing waits for the user ([BarcodeScanState.NotFound])
 * or rests for [COOLDOWN_MS] instead of asking Open Food Facts again on every frame, and a product
 * found after the camera closed is not logged.
 *
 * A code Open Food Facts does not know can be read from its nutrition label: one AI call, then
 * the product is kept under the code (`off_cache`), so the next scan of it resolves offline.
 * Closing the camera cancels the reading; the label photo is deleted either way.
 */
internal class BarcodeScan(
    private val transient: MutableStateFlow<Transient>,
    private val services: DayServices,
    private val edits: DayEdits,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    private var labelJob: Job? = null

    fun onCode(
        code: String,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        val nowMs = clock.millis()
        if (!transient.claim(code, nowMs)) return
        val lookingUp = BarcodeScanState.LookingUp(code)
        scope.launch {
            when (val lookup = services.barcodes.product(code)) {
                is ProductLookup.Found -> if (!log(lookup.product, lookingUp, day, time, italian)) rest(code, AppMessage.ProductNotFound)
                ProductLookup.NotFound -> transient.move(lookingUp, BarcodeScanState.NotFound(code))
                ProductLookup.Unavailable -> rest(code, AppMessage.ProductLookupFailed)
            }
        }
    }

    /** The user chose to photograph the unknown code's label. */
    fun startLabelScan() {
        transient.update { ui ->
            ui.withScan { scan -> if (scan is BarcodeScanState.NotFound) BarcodeScanState.ScanningLabel(scan.code) else scan }
        }
    }

    /** Back to reading barcodes; the code left behind rests so the camera does not offer it again at once. */
    fun keepScanning() {
        transient.update { ui ->
            ui.withScan { scan ->
                when (scan) {
                    is BarcodeScanState.NotFound -> cooldown(scan.code)
                    is BarcodeScanState.ScanningLabel -> cooldown(scan.code)
                    else -> scan
                }
            }
        }
    }

    fun onLabelPhoto(
        uri: String,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        val code = (transient.value.scanState as? BarcodeScanState.ScanningLabel)?.code
        val extracting = BarcodeScanState.ExtractingLabel(code.orEmpty())
        if (code == null || !transient.move(BarcodeScanState.ScanningLabel(code), extracting)) {
            discard(uri)
            return
        }
        labelJob =
            scope.launch {
                try {
                    val product = services.labels.extract(uri).toProduct(code)
                    // The user paid for this reading: it is kept even if the camera closed meanwhile.
                    services.productCache.cacheProduct(code, product)
                    if (!log(product, extracting, day, time, italian)) fallBack(extracting, EstimationErrorReason.UNREADABLE)
                } catch (e: EstimationException) {
                    fallBack(extracting, e.reason)
                } finally {
                    discard(uri)
                }
            }
    }

    /** The camera closed: a label still being read is not worth the tokens any more. */
    fun close() {
        labelJob?.cancel()
        labelJob = null
    }

    private fun discard(uri: String) {
        services.background.launch { services.photos.delete(uri) }
    }

    /** The label could not be read: back to the unknown code, so the user can photograph it again. */
    private fun fallBack(
        extracting: BarcodeScanState.ExtractingLabel,
        reason: EstimationErrorReason,
    ) {
        if (!transient.move(extracting, BarcodeScanState.NotFound(extracting.code))) return
        val fixInSettings = reason == EstimationErrorReason.NOT_CONFIGURED || reason == EstimationErrorReason.AUTH
        toaster.show(AppMessage.EstimateFailed(reason), if (fixInSettings) ToastAction.OPEN_SETTINGS else null, null)
    }

    /**
     * Logs [product] and opens it on its ruler, if the camera is still waiting in [expected].
     * False only when the product's values are impossible and nothing was logged.
     */
    private suspend fun log(
        product: BrandedProduct,
        expected: BarcodeScanState,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ): Boolean {
        if (transient.value.scanState != expected) return true
        val meal = edits.logProduct(product, day, time, italian) ?: return false
        val opened = DayOverlay.MealDetail(meal.id, ExpandedItem(meal.items.single().id))
        transient.update { ui -> if (ui.scanState == expected) ui.copy(overlay = opened) else ui }
        return true
    }

    private fun rest(
        code: String,
        message: AppMessage,
    ) {
        if (transient.move(BarcodeScanState.LookingUp(code), cooldown(code))) toaster.show(message, null, null)
    }

    private fun cooldown(code: String) = BarcodeScanState.Cooldown(code, clock.millis() + COOLDOWN_MS)

    private companion object {
        const val COOLDOWN_MS = 5_000L

        /** A label read for [code], as the cache keeps Open Food Facts products: values as sold, per 100 g. */
        fun NutritionLabel.toProduct(code: String) =
            BrandedProduct(
                food =
                    FoodCandidate(
                        id = "off_${code.filter(Char::isDigit)}",
                        nameEn = brand?.takeUnless { name.contains(it, ignoreCase = true) }?.let { "$name · $it" } ?: name,
                        nameIt = null,
                        category = ProductCache.LABEL_CATEGORY,
                        weightState = WeightState.AS_SERVED,
                        per100g = per100g,
                        yieldFactor = null,
                        dietClass = dietClass,
                        source = NutritionSource.OFF,
                        micronutrientsPer100g = micronutrientsPer100g,
                    ),
                servingGrams = servingGrams,
            )

        /** Moves the open camera from [from] to [to]; false when it is closed or already elsewhere. */
        fun MutableStateFlow<Transient>.move(
            from: BarcodeScanState,
            to: BarcodeScanState,
        ): Boolean {
            var moved = false
            update { ui ->
                moved = false
                ui.withScan { scan ->
                    if (scan == from) {
                        moved = true
                        to
                    } else {
                        scan
                    }
                }
            }
            return moved
        }

        /** Moves the open camera to looking [code] up; false if it is closed, busy, or holding or resting on that code. */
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
                        is BarcodeScanState.NotFound -> scan.code == code
                        is BarcodeScanState.LookingUp, is BarcodeScanState.ScanningLabel, is BarcodeScanState.ExtractingLabel -> true
                        is BarcodeScanState.Cooldown -> scan.failedCode == code && nowMs < scan.untilMs
                    }
                if (busy) return false
                if (compareAndSet(current, current.copy(overlay = camera.copy(scanState = BarcodeScanState.LookingUp(code))))) return true
            }
        }
    }
}
