package dev.antomanc.kateki.core.model

/** The state a test meal in [status] has: only a ready meal holds [items]. */
internal fun stateOf(
    status: MealStatus,
    items: List<MealItem>,
    input: MealInput = MealInput("test meal"),
): MealState =
    when (status) {
        MealStatus.REVIEW -> MealState.Review(MealState.Ready(items, input = input))
        MealStatus.READY -> MealState.Ready(items)
        MealStatus.PENDING -> MealState.Pending(input)
        MealStatus.QUEUED -> MealState.Queued(input)
        MealStatus.ERROR -> MealState.Failed(input, EstimationErrorReason.PROVIDER)
    }
