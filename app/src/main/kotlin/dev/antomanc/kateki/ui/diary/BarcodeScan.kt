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
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicLong

data class ScannedFood(
    val code: String,
    val product: BrandedProduct,
    val day: LocalDate,
    val target: CameraTarget,
)

/**
 * The camera's barcode reading ([BarcodeScanState]). The camera reports codes at frame rate: one
 * lookup runs at a time, a code that found nothing waits for the user ([BarcodeScanState.NotFound])
 * or rests for [COOLDOWN_MS] instead of asking Open Food Facts again on every frame, and a product
 * found after the camera closed is not logged.
 *
 * A code Open Food Facts does not know can be read from its nutrition label: one AI call, then
 * the product is kept under the code (`off_cache`), so the next scan of it resolves offline.
 * Closing the camera cancels the lookup and the reading; the label photo is deleted either way.
 * Each lookup is its own session ([BarcodeScanState.Session]): a result is saved and opened only
 * while the camera still waits in that very session. A camera opened for the planner
 * ([CameraTarget.Planner]) logs nothing: the product goes to the plan through [planned].
 */
internal class BarcodeScan(
    private val transient: MutableStateFlow<Transient>,
    private val services: DayServices,
    private val edits: DayEdits,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    private val planned: MealPlannerFlow,
    private val resolveSitting: suspend (LocalDate, LocalTime) -> SittingAssignment?,
) {
    private var lookupJob: Job? = null
    private var labelJob: Job? = null
    private val sessions = AtomicLong()

    fun onCode(
        code: String,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        val lookingUp = BarcodeScanState.LookingUp(code, sessions.incrementAndGet())
        if (!transient.claim(lookingUp, clock.millis())) return
        lookupJob =
            scope.launch {
                when (val lookup = services.barcodes.product(code)) {
                    is ProductLookup.Found -> {
                        if (!offer(
                                lookup.product,
                                lookingUp,
                                day,
                                time,
                                italian,
                            )
                        ) {
                            rest(lookingUp, AppMessage.ProductNotFound)
                        }
                    }

                    ProductLookup.NotFound -> {
                        transient.move(lookingUp, BarcodeScanState.NotFound(code, lookingUp.session))
                    }

                    ProductLookup.Unavailable -> {
                        rest(lookingUp, AppMessage.ProductLookupFailed)
                    }
                }
            }
    }

    /** The user chose to photograph the unknown code's label. */
    fun startLabelScan() {
        transient.update { ui ->
            ui.withScan { scan ->
                if (scan is BarcodeScanState.NotFound) BarcodeScanState.ScanningLabel(scan.code, scan.session) else scan
            }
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

    /** A label photo taken in [label]; deleted unread unless the camera still waits in that session. */
    fun onLabelPhoto(
        uri: String,
        label: BarcodeScanState.ScanningLabel,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ) {
        val code = label.code
        val extracting = BarcodeScanState.ExtractingLabel(code, label.session)
        if (!transient.move(label, extracting)) {
            discard(uri)
            return
        }
        labelJob =
            scope.launch {
                try {
                    val product = services.labels.extract(uri).toProduct(code)
                    // The user paid for this reading: it is kept even if the camera closed meanwhile.
                    services.productCache.cacheProduct(code, product)
                    if (!offer(product, extracting, day, time, italian)) fallBack(extracting, EstimationErrorReason.UNREADABLE)
                } catch (e: EstimationException) {
                    fallBack(extracting, e.reason)
                } finally {
                    discard(uri)
                }
            }
    }

    /** The camera closed: a lookup still running or a label still being read is not worth finishing. */
    fun close() {
        lookupJob?.cancel()
        lookupJob = null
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
        if (!transient.move(extracting, BarcodeScanState.NotFound(extracting.code, extracting.session))) return
        val fixInSettings = reason == EstimationErrorReason.NOT_CONFIGURED || reason == EstimationErrorReason.AUTH
        toaster.show(AppMessage.EstimateFailed(reason), if (fixInSettings) ToastAction.OPEN_SETTINGS else null, null)
    }

    private fun offer(
        product: BrandedProduct,
        expected: BarcodeScanState.Session,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ): Boolean {
        val checked = edits.productItem(product, italian) ?: return false
        val ui = transient.value
        val camera = ui.overlay as? DayOverlay.Camera ?: return true
        if (camera.scanState != expected) return true
        val scan = ScannedFood(expected.code, product, day, camera.target)
        val dose = LocalFoodQuery.parse(ui.draft)?.doseFor(checked.foodKey)
        if (camera.target is CameraTarget.QuickAdd && dose != null) {
            confirm(scan, checked.copy(grams = dose), time)
        } else {
            transient.update { current ->
                if (current.scanState != expected) {
                    current
                } else {
                    current.copy(overlay = DayOverlay.FoodEditor(FoodEditorMode.AddToPlate(checked, time, scan = scan)))
                }
            }
        }
        return true
    }

    fun confirm(scan: ScannedFood, item: dev.antomanc.kateki.core.model.MealItem, time: LocalTime) {
        when (val target = scan.target) {
            is CameraTarget.Planner -> {
                planned.addScanned(target.planner, scan.code, item)
            }

            is CameraTarget.QuickAdd -> {
                val parent = target.quickAdd
                val plate = (parent.plate + PlateEntry(item.id, item)).toImmutableList()
                transient.update {
                    it.copy(
                        draft = "",
                        quickAddTime = time,
                        overlay =
                            parent.copy(
                                plate = plate,
                                targetTime = time,
                                anchorId = parent.anchorId.takeIf { time == parent.targetTime },
                                focusInput = true,
                                stateFilter = null,
                            ),
                    )
                }
                scope.launch { edits.rememberScan(item, scan.product) }
            }

            CameraTarget.Dock -> {
                transient.update { it.copy(overlay = DayOverlay.None(), quickAddTime = null) }
                scope.launch {
                    val assignment = resolveSitting(scan.day, time)
                    val meal = edits.logProductItem(item, scan.product, scan.day, assignment?.entryTime ?: time, assignment?.groupId)
                    if (assignment != null) {
                        toaster.show(
                            AppMessage.AddedToSitting(assignment.startTime),
                            ToastAction.SEPARATE,
                            assignment.undoable(scan.day, meal.id),
                        )
                    }
                }
            }
        }
    }

    private fun rest(
        lookingUp: BarcodeScanState.LookingUp,
        message: AppMessage,
    ) {
        if (transient.move(lookingUp, cooldown(lookingUp.code))) toaster.show(message, null, null)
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

        /** Moves the open camera to [lookingUp]; false if it is closed, busy, or holding or resting on that code. */
        fun MutableStateFlow<Transient>.claim(
            lookingUp: BarcodeScanState.LookingUp,
            nowMs: Long,
        ): Boolean {
            val code = lookingUp.code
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
                if (compareAndSet(current, current.copy(overlay = camera.copy(scanState = lookingUp)))) return true
            }
        }
    }
}
