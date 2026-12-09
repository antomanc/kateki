package dev.antomanc.kateki.ui.shared

import androidx.annotation.StringRes
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.PhaseStrategy

/** A strategy's name, as the plan, the trend and the toasts write it ("Inverse cut"). */
@StringRes
fun PhaseStrategy.nameRes(): Int =
    when (this) {
        PhaseStrategy.INVERSE_CUT -> R.string.phase_inverse_cut
        PhaseStrategy.LINEAR_CUT -> R.string.phase_linear_cut
        PhaseStrategy.MINI_CUT -> R.string.phase_mini_cut
        PhaseStrategy.DYNAMIC_MAINTENANCE -> R.string.phase_dynamic_maintenance
        PhaseStrategy.LEAN_BULK -> R.string.phase_lean_bulk
        PhaseStrategy.MODERATE_BULK -> R.string.phase_moderate_bulk
    }

/** The short mono eyebrow of a strategy ("CUT INVERSO", "AUTO · CUT"). */
@StringRes
fun PhaseStrategy.badgeRes(): Int =
    when (this) {
        PhaseStrategy.INVERSE_CUT -> R.string.phase_badge_inverse_cut
        PhaseStrategy.LINEAR_CUT -> R.string.phase_badge_linear_cut
        PhaseStrategy.MINI_CUT -> R.string.phase_badge_mini_cut
        PhaseStrategy.DYNAMIC_MAINTENANCE -> R.string.phase_badge_maintenance
        PhaseStrategy.LEAN_BULK -> R.string.phase_badge_lean_bulk
        PhaseStrategy.MODERATE_BULK -> R.string.phase_badge_moderate_bulk
    }
