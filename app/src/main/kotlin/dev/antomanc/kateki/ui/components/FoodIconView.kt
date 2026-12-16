package dev.antomanc.kateki.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.FoodIcon
import dev.antomanc.kateki.core.model.FoodIconResolver
import dev.antomanc.kateki.core.model.FoodIconStyle
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Renders a canonical [FoodIcon] in the user's chosen [FoodIconStyle] (Color, Ink, or None). */
@Composable
fun FoodIconView(
    icon: FoodIcon,
    style: FoodIconStyle,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    inkTint: Color = KatekiTheme.colors.inkSecondary,
) {
    when (style) {
        FoodIconStyle.NONE -> {}

        FoodIconStyle.COLOR -> {
            Image(
                painter = painterResource(icon.colorRes()),
                contentDescription = null,
                modifier = modifier.size(size),
            )
        }

        FoodIconStyle.INK -> {
            Icon(
                painter = painterResource(icon.inkRes()),
                contentDescription = null,
                tint = inkTint,
                modifier = modifier.size(size),
            )
        }
    }
}

/** Convenience overload resolving the icon for a [MealItem] with user overrides. */
@Composable
fun FoodIconView(
    item: MealItem,
    display: DiaryDisplayPreferences,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    inkTint: Color = KatekiTheme.colors.inkSecondary,
) {
    if (display.iconStyle == FoodIconStyle.NONE) return
    val icon =
        remember(item.icon, item.foodKey, item.name, display.iconOverrides) {
            FoodIconResolver.resolve(
                explicitIcon = item.icon,
                foodKey = item.foodKey,
                name = item.name,
                overrides = display.iconOverrides,
            )
        }
    FoodIconView(icon = icon, style = display.iconStyle, modifier = modifier, size = size, inkTint = inkTint)
}

/** Categorized grid letting the user override a food's icon manually. */
@Composable
fun FoodIconPickerContent(
    selected: FoodIcon,
    style: FoodIconStyle,
    hasOverride: Boolean,
    onPick: (FoodIcon) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val effectiveStyle = if (style == FoodIconStyle.NONE) FoodIconStyle.COLOR else style
    val allIcons = remember { FoodIcon.entries }

    Column(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.food_icon_picker_title),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            if (hasOverride) {
                Text(
                    stringResource(R.string.food_icon_picker_reset),
                    style = type.label,
                    color = colors.accent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .pressScale(onClick = onReset)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("icon_picker_reset"),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 52.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
        ) {
            items(allIcons, key = { it.id }) { candidate ->
                val active = candidate == selected
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) colors.fill else colors.field)
                        .border(
                            width = if (active) 1.5.dp else 0.dp,
                            color = if (active) colors.accent else Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                        ).pressScale { onPick(candidate) }
                        .testTag("icon_pick_${candidate.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    FoodIconView(
                        icon = candidate,
                        style = effectiveStyle,
                        size = 30.dp,
                        inkTint = if (active) colors.ink else colors.inkSecondary,
                    )
                }
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod", "LongMethod")
@DrawableRes
private fun FoodIcon.colorRes(): Int =
    when (this) {
        FoodIcon.APPLE -> R.drawable.ic_food_apple_color
        FoodIcon.GREEN_APPLE -> R.drawable.ic_food_green_apple_color
        FoodIcon.BANANA -> R.drawable.ic_food_banana_color
        FoodIcon.BLUEBERRIES -> R.drawable.ic_food_blueberries_color
        FoodIcon.CHERRIES -> R.drawable.ic_food_cherries_color
        FoodIcon.CITRUS -> R.drawable.ic_food_citrus_color
        FoodIcon.COCONUT -> R.drawable.ic_food_coconut_color
        FoodIcon.GRAPES -> R.drawable.ic_food_grapes_color
        FoodIcon.KIWI -> R.drawable.ic_food_kiwi_color
        FoodIcon.LEMON -> R.drawable.ic_food_lemon_color
        FoodIcon.MANGO -> R.drawable.ic_food_mango_color
        FoodIcon.MELON -> R.drawable.ic_food_melon_color
        FoodIcon.PEACH -> R.drawable.ic_food_peach_color
        FoodIcon.PEAR -> R.drawable.ic_food_pear_color
        FoodIcon.PINEAPPLE -> R.drawable.ic_food_pineapple_color
        FoodIcon.STRAWBERRY -> R.drawable.ic_food_strawberry_color
        FoodIcon.WATERMELON -> R.drawable.ic_food_watermelon_color
        FoodIcon.AVOCADO -> R.drawable.ic_food_avocado_color
        FoodIcon.BELL_PEPPER -> R.drawable.ic_food_bell_pepper_color
        FoodIcon.BROCCOLI -> R.drawable.ic_food_broccoli_color
        FoodIcon.CARROT -> R.drawable.ic_food_carrot_color
        FoodIcon.CORN -> R.drawable.ic_food_corn_color
        FoodIcon.CUCUMBER -> R.drawable.ic_food_cucumber_color
        FoodIcon.EGGPLANT -> R.drawable.ic_food_eggplant_color
        FoodIcon.GARLIC -> R.drawable.ic_food_garlic_color
        FoodIcon.LEAFY_GREEN -> R.drawable.ic_food_leafy_green_color
        FoodIcon.MUSHROOM -> R.drawable.ic_food_mushroom_color
        FoodIcon.OLIVE -> R.drawable.ic_food_olive_color
        FoodIcon.ONION -> R.drawable.ic_food_onion_color
        FoodIcon.POTATO -> R.drawable.ic_food_potato_color
        FoodIcon.SWEET_POTATO -> R.drawable.ic_food_sweet_potato_color
        FoodIcon.TOMATO -> R.drawable.ic_food_tomato_color
        FoodIcon.BEANS -> R.drawable.ic_food_beans_color
        FoodIcon.BREAD -> R.drawable.ic_food_bread_color
        FoodIcon.BAGUETTE -> R.drawable.ic_food_baguette_color
        FoodIcon.CROISSANT -> R.drawable.ic_food_croissant_color
        FoodIcon.FLATBREAD -> R.drawable.ic_food_flatbread_color
        FoodIcon.OAT_BOWL -> R.drawable.ic_food_oat_bowl_color
        FoodIcon.PASTA -> R.drawable.ic_food_pasta_color
        FoodIcon.PEA_POD -> R.drawable.ic_food_pea_pod_color
        FoodIcon.PRETZEL -> R.drawable.ic_food_pretzel_color
        FoodIcon.RICE -> R.drawable.ic_food_rice_color
        FoodIcon.SANDWICH -> R.drawable.ic_food_sandwich_color
        FoodIcon.BACON -> R.drawable.ic_food_bacon_color
        FoodIcon.BUTTER -> R.drawable.ic_food_butter_color
        FoodIcon.CHEESE -> R.drawable.ic_food_cheese_color
        FoodIcon.CHICKEN -> R.drawable.ic_food_chicken_color
        FoodIcon.CUT_OF_MEAT -> R.drawable.ic_food_cut_of_meat_color
        FoodIcon.EGG -> R.drawable.ic_food_egg_color
        FoodIcon.FISH -> R.drawable.ic_food_fish_color
        FoodIcon.MILK -> R.drawable.ic_food_milk_color
        FoodIcon.SHRIMP -> R.drawable.ic_food_shrimp_color
        FoodIcon.PEANUTS -> R.drawable.ic_food_peanuts_color
        FoodIcon.CHESTNUT -> R.drawable.ic_food_chestnut_color
        FoodIcon.HONEY -> R.drawable.ic_food_honey_color
        FoodIcon.BURRITO -> R.drawable.ic_food_burrito_color
        FoodIcon.CURRY -> R.drawable.ic_food_curry_color
        FoodIcon.DUMPLING -> R.drawable.ic_food_dumpling_color
        FoodIcon.FALAFEL -> R.drawable.ic_food_falafel_color
        FoodIcon.HAMBURGER -> R.drawable.ic_food_hamburger_color
        FoodIcon.HOT_DOG -> R.drawable.ic_food_hot_dog_color
        FoodIcon.PIZZA -> R.drawable.ic_food_pizza_color
        FoodIcon.SALAD -> R.drawable.ic_food_salad_color
        FoodIcon.SOUP -> R.drawable.ic_food_soup_color
        FoodIcon.SUSHI -> R.drawable.ic_food_sushi_color
        FoodIcon.TACO -> R.drawable.ic_food_taco_color
        FoodIcon.WAFFLE -> R.drawable.ic_food_waffle_color
        FoodIcon.PANCAKES -> R.drawable.ic_food_pancakes_color
        FoodIcon.CAKE -> R.drawable.ic_food_cake_color
        FoodIcon.CANDY -> R.drawable.ic_food_candy_color
        FoodIcon.CHOCOLATE -> R.drawable.ic_food_chocolate_color
        FoodIcon.COOKIE -> R.drawable.ic_food_cookie_color
        FoodIcon.CUPCAKE -> R.drawable.ic_food_cupcake_color
        FoodIcon.DONUT -> R.drawable.ic_food_donut_color
        FoodIcon.ICE_CREAM -> R.drawable.ic_food_ice_cream_color
        FoodIcon.PIE -> R.drawable.ic_food_pie_color
        FoodIcon.POPCORN -> R.drawable.ic_food_popcorn_color
        FoodIcon.BEER -> R.drawable.ic_food_beer_color
        FoodIcon.COFFEE -> R.drawable.ic_food_coffee_color
        FoodIcon.JUICE -> R.drawable.ic_food_juice_color
        FoodIcon.SODA -> R.drawable.ic_food_soda_color
        FoodIcon.TEA -> R.drawable.ic_food_tea_color
        FoodIcon.WATER -> R.drawable.ic_food_water_color
        FoodIcon.WINE -> R.drawable.ic_food_wine_color
        FoodIcon.CHILI -> R.drawable.ic_food_chili_color
        FoodIcon.SALT -> R.drawable.ic_food_salt_color
        FoodIcon.GENERIC -> R.drawable.ic_food_generic_color
    }

@Suppress("CyclomaticComplexMethod", "LongMethod")
@DrawableRes
private fun FoodIcon.inkRes(): Int =
    when (this) {
        FoodIcon.APPLE -> R.drawable.ic_food_apple_ink
        FoodIcon.GREEN_APPLE -> R.drawable.ic_food_green_apple_ink
        FoodIcon.BANANA -> R.drawable.ic_food_banana_ink
        FoodIcon.BLUEBERRIES -> R.drawable.ic_food_blueberries_ink
        FoodIcon.CHERRIES -> R.drawable.ic_food_cherries_ink
        FoodIcon.CITRUS -> R.drawable.ic_food_citrus_ink
        FoodIcon.COCONUT -> R.drawable.ic_food_coconut_ink
        FoodIcon.GRAPES -> R.drawable.ic_food_grapes_ink
        FoodIcon.KIWI -> R.drawable.ic_food_kiwi_ink
        FoodIcon.LEMON -> R.drawable.ic_food_lemon_ink
        FoodIcon.MANGO -> R.drawable.ic_food_mango_ink
        FoodIcon.MELON -> R.drawable.ic_food_melon_ink
        FoodIcon.PEACH -> R.drawable.ic_food_peach_ink
        FoodIcon.PEAR -> R.drawable.ic_food_pear_ink
        FoodIcon.PINEAPPLE -> R.drawable.ic_food_pineapple_ink
        FoodIcon.STRAWBERRY -> R.drawable.ic_food_strawberry_ink
        FoodIcon.WATERMELON -> R.drawable.ic_food_watermelon_ink
        FoodIcon.AVOCADO -> R.drawable.ic_food_avocado_ink
        FoodIcon.BELL_PEPPER -> R.drawable.ic_food_bell_pepper_ink
        FoodIcon.BROCCOLI -> R.drawable.ic_food_broccoli_ink
        FoodIcon.CARROT -> R.drawable.ic_food_carrot_ink
        FoodIcon.CORN -> R.drawable.ic_food_corn_ink
        FoodIcon.CUCUMBER -> R.drawable.ic_food_cucumber_ink
        FoodIcon.EGGPLANT -> R.drawable.ic_food_eggplant_ink
        FoodIcon.GARLIC -> R.drawable.ic_food_garlic_ink
        FoodIcon.LEAFY_GREEN -> R.drawable.ic_food_leafy_green_ink
        FoodIcon.MUSHROOM -> R.drawable.ic_food_mushroom_ink
        FoodIcon.OLIVE -> R.drawable.ic_food_olive_ink
        FoodIcon.ONION -> R.drawable.ic_food_onion_ink
        FoodIcon.POTATO -> R.drawable.ic_food_potato_ink
        FoodIcon.SWEET_POTATO -> R.drawable.ic_food_sweet_potato_ink
        FoodIcon.TOMATO -> R.drawable.ic_food_tomato_ink
        FoodIcon.BEANS -> R.drawable.ic_food_beans_ink
        FoodIcon.BREAD -> R.drawable.ic_food_bread_ink
        FoodIcon.BAGUETTE -> R.drawable.ic_food_baguette_ink
        FoodIcon.CROISSANT -> R.drawable.ic_food_croissant_ink
        FoodIcon.FLATBREAD -> R.drawable.ic_food_flatbread_ink
        FoodIcon.OAT_BOWL -> R.drawable.ic_food_oat_bowl_ink
        FoodIcon.PASTA -> R.drawable.ic_food_pasta_ink
        FoodIcon.PEA_POD -> R.drawable.ic_food_pea_pod_ink
        FoodIcon.PRETZEL -> R.drawable.ic_food_pretzel_ink
        FoodIcon.RICE -> R.drawable.ic_food_rice_ink
        FoodIcon.SANDWICH -> R.drawable.ic_food_sandwich_ink
        FoodIcon.BACON -> R.drawable.ic_food_bacon_ink
        FoodIcon.BUTTER -> R.drawable.ic_food_butter_ink
        FoodIcon.CHEESE -> R.drawable.ic_food_cheese_ink
        FoodIcon.CHICKEN -> R.drawable.ic_food_chicken_ink
        FoodIcon.CUT_OF_MEAT -> R.drawable.ic_food_cut_of_meat_ink
        FoodIcon.EGG -> R.drawable.ic_food_egg_ink
        FoodIcon.FISH -> R.drawable.ic_food_fish_ink
        FoodIcon.MILK -> R.drawable.ic_food_milk_ink
        FoodIcon.SHRIMP -> R.drawable.ic_food_shrimp_ink
        FoodIcon.PEANUTS -> R.drawable.ic_food_peanuts_ink
        FoodIcon.CHESTNUT -> R.drawable.ic_food_chestnut_ink
        FoodIcon.HONEY -> R.drawable.ic_food_honey_ink
        FoodIcon.BURRITO -> R.drawable.ic_food_burrito_ink
        FoodIcon.CURRY -> R.drawable.ic_food_curry_ink
        FoodIcon.DUMPLING -> R.drawable.ic_food_dumpling_ink
        FoodIcon.FALAFEL -> R.drawable.ic_food_falafel_ink
        FoodIcon.HAMBURGER -> R.drawable.ic_food_hamburger_ink
        FoodIcon.HOT_DOG -> R.drawable.ic_food_hot_dog_ink
        FoodIcon.PIZZA -> R.drawable.ic_food_pizza_ink
        FoodIcon.SALAD -> R.drawable.ic_food_salad_ink
        FoodIcon.SOUP -> R.drawable.ic_food_soup_ink
        FoodIcon.SUSHI -> R.drawable.ic_food_sushi_ink
        FoodIcon.TACO -> R.drawable.ic_food_taco_ink
        FoodIcon.WAFFLE -> R.drawable.ic_food_waffle_ink
        FoodIcon.PANCAKES -> R.drawable.ic_food_pancakes_ink
        FoodIcon.CAKE -> R.drawable.ic_food_cake_ink
        FoodIcon.CANDY -> R.drawable.ic_food_candy_ink
        FoodIcon.CHOCOLATE -> R.drawable.ic_food_chocolate_ink
        FoodIcon.COOKIE -> R.drawable.ic_food_cookie_ink
        FoodIcon.CUPCAKE -> R.drawable.ic_food_cupcake_ink
        FoodIcon.DONUT -> R.drawable.ic_food_donut_ink
        FoodIcon.ICE_CREAM -> R.drawable.ic_food_ice_cream_ink
        FoodIcon.PIE -> R.drawable.ic_food_pie_ink
        FoodIcon.POPCORN -> R.drawable.ic_food_popcorn_ink
        FoodIcon.BEER -> R.drawable.ic_food_beer_ink
        FoodIcon.COFFEE -> R.drawable.ic_food_coffee_ink
        FoodIcon.JUICE -> R.drawable.ic_food_juice_ink
        FoodIcon.SODA -> R.drawable.ic_food_soda_ink
        FoodIcon.TEA -> R.drawable.ic_food_tea_ink
        FoodIcon.WATER -> R.drawable.ic_food_water_ink
        FoodIcon.WINE -> R.drawable.ic_food_wine_ink
        FoodIcon.CHILI -> R.drawable.ic_food_chili_ink
        FoodIcon.SALT -> R.drawable.ic_food_salt_ink
        FoodIcon.GENERIC -> R.drawable.ic_food_generic_ink
    }
