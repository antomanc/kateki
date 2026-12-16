package dev.antomanc.kateki.core.model

/** Visual grouping for the in-app icon picker grid. */
enum class FoodIconGroup {
    FRUIT,
    VEGETABLE,
    GRAIN_LEGUME,
    PROTEIN_DAIRY,
    NUTS_OILS,
    DISH,
    SWEET_SNACK,
    DRINK,
    CONDIMENT,
    GENERIC,
}

/**
 * Canonical food icon identifiers backed by Microsoft Fluent Emoji (MIT) in both Color (Flat)
 * and Ink (High Contrast) styles. Kept 1:1 with `scripts/data/food_icons_manifest.csv`.
 */
enum class FoodIcon(
    val id: String,
    val group: FoodIconGroup,
) {
    APPLE("apple", FoodIconGroup.FRUIT),
    GREEN_APPLE("green_apple", FoodIconGroup.FRUIT),
    BANANA("banana", FoodIconGroup.FRUIT),
    BLUEBERRIES("blueberries", FoodIconGroup.FRUIT),
    CHERRIES("cherries", FoodIconGroup.FRUIT),
    CITRUS("citrus", FoodIconGroup.FRUIT),
    COCONUT("coconut", FoodIconGroup.FRUIT),
    GRAPES("grapes", FoodIconGroup.FRUIT),
    KIWI("kiwi", FoodIconGroup.FRUIT),
    LEMON("lemon", FoodIconGroup.FRUIT),
    MANGO("mango", FoodIconGroup.FRUIT),
    MELON("melon", FoodIconGroup.FRUIT),
    PEACH("peach", FoodIconGroup.FRUIT),
    PEAR("pear", FoodIconGroup.FRUIT),
    PINEAPPLE("pineapple", FoodIconGroup.FRUIT),
    STRAWBERRY("strawberry", FoodIconGroup.FRUIT),
    WATERMELON("watermelon", FoodIconGroup.FRUIT),
    AVOCADO("avocado", FoodIconGroup.VEGETABLE),
    BELL_PEPPER("bell_pepper", FoodIconGroup.VEGETABLE),
    BROCCOLI("broccoli", FoodIconGroup.VEGETABLE),
    CARROT("carrot", FoodIconGroup.VEGETABLE),
    CORN("corn", FoodIconGroup.VEGETABLE),
    CUCUMBER("cucumber", FoodIconGroup.VEGETABLE),
    EGGPLANT("eggplant", FoodIconGroup.VEGETABLE),
    GARLIC("garlic", FoodIconGroup.VEGETABLE),
    LEAFY_GREEN("leafy_green", FoodIconGroup.VEGETABLE),
    MUSHROOM("mushroom", FoodIconGroup.VEGETABLE),
    OLIVE("olive", FoodIconGroup.VEGETABLE),
    ONION("onion", FoodIconGroup.VEGETABLE),
    POTATO("potato", FoodIconGroup.VEGETABLE),
    SWEET_POTATO("sweet_potato", FoodIconGroup.VEGETABLE),
    TOMATO("tomato", FoodIconGroup.VEGETABLE),
    BEANS("beans", FoodIconGroup.GRAIN_LEGUME),
    BREAD("bread", FoodIconGroup.GRAIN_LEGUME),
    BAGUETTE("baguette", FoodIconGroup.GRAIN_LEGUME),
    CROISSANT("croissant", FoodIconGroup.GRAIN_LEGUME),
    FLATBREAD("flatbread", FoodIconGroup.GRAIN_LEGUME),
    OAT_BOWL("oat_bowl", FoodIconGroup.GRAIN_LEGUME),
    PASTA("pasta", FoodIconGroup.GRAIN_LEGUME),
    PEA_POD("pea_pod", FoodIconGroup.GRAIN_LEGUME),
    PRETZEL("pretzel", FoodIconGroup.GRAIN_LEGUME),
    RICE("rice", FoodIconGroup.GRAIN_LEGUME),
    SANDWICH("sandwich", FoodIconGroup.GRAIN_LEGUME),
    BACON("bacon", FoodIconGroup.PROTEIN_DAIRY),
    BUTTER("butter", FoodIconGroup.PROTEIN_DAIRY),
    CHEESE("cheese", FoodIconGroup.PROTEIN_DAIRY),
    CHICKEN("chicken", FoodIconGroup.PROTEIN_DAIRY),
    CUT_OF_MEAT("cut_of_meat", FoodIconGroup.PROTEIN_DAIRY),
    EGG("egg", FoodIconGroup.PROTEIN_DAIRY),
    FISH("fish", FoodIconGroup.PROTEIN_DAIRY),
    MILK("milk", FoodIconGroup.PROTEIN_DAIRY),
    SHRIMP("shrimp", FoodIconGroup.PROTEIN_DAIRY),
    PEANUTS("peanuts", FoodIconGroup.NUTS_OILS),
    CHESTNUT("chestnut", FoodIconGroup.NUTS_OILS),
    HONEY("honey", FoodIconGroup.NUTS_OILS),
    BURRITO("burrito", FoodIconGroup.DISH),
    CURRY("curry", FoodIconGroup.DISH),
    DUMPLING("dumpling", FoodIconGroup.DISH),
    FALAFEL("falafel", FoodIconGroup.DISH),
    HAMBURGER("hamburger", FoodIconGroup.DISH),
    HOT_DOG("hot_dog", FoodIconGroup.DISH),
    PIZZA("pizza", FoodIconGroup.DISH),
    SALAD("salad", FoodIconGroup.DISH),
    SOUP("soup", FoodIconGroup.DISH),
    SUSHI("sushi", FoodIconGroup.DISH),
    TACO("taco", FoodIconGroup.DISH),
    WAFFLE("waffle", FoodIconGroup.DISH),
    PANCAKES("pancakes", FoodIconGroup.DISH),
    CAKE("cake", FoodIconGroup.SWEET_SNACK),
    CANDY("candy", FoodIconGroup.SWEET_SNACK),
    CHOCOLATE("chocolate", FoodIconGroup.SWEET_SNACK),
    COOKIE("cookie", FoodIconGroup.SWEET_SNACK),
    CUPCAKE("cupcake", FoodIconGroup.SWEET_SNACK),
    DONUT("donut", FoodIconGroup.SWEET_SNACK),
    ICE_CREAM("ice_cream", FoodIconGroup.SWEET_SNACK),
    PIE("pie", FoodIconGroup.SWEET_SNACK),
    POPCORN("popcorn", FoodIconGroup.SWEET_SNACK),
    BEER("beer", FoodIconGroup.DRINK),
    COFFEE("coffee", FoodIconGroup.DRINK),
    JUICE("juice", FoodIconGroup.DRINK),
    SODA("soda", FoodIconGroup.DRINK),
    TEA("tea", FoodIconGroup.DRINK),
    WATER("water", FoodIconGroup.DRINK),
    WINE("wine", FoodIconGroup.DRINK),
    CHILI("chili", FoodIconGroup.CONDIMENT),
    SALT("salt", FoodIconGroup.CONDIMENT),
    GENERIC("generic", FoodIconGroup.GENERIC),
    ;

    companion object {
        private val byId: Map<String, FoodIcon> = entries.associateBy { it.id }

        fun fromId(id: String?): FoodIcon? = id?.trim()?.lowercase()?.let(byId::get)
    }
}

/**
 * Deterministic food-to-icon resolver mirroring `scripts/data/food_icon_rules.csv`:
 * 1. User manual override for [foodKey]
 * 2. Explicit [explicitIcon] (from `nutrition_core.db`, OFF, or AI)
 * 3. Specific Open Food Facts category tags (`en:*`)
 * 4. Bilingual EN/IT name stem rules
 * 5. Broad tags and category fallback
 * 6. [FoodIcon.GENERIC]
 */
object FoodIconResolver {
    fun resolve(
        explicitIcon: String? = null,
        foodKey: String? = null,
        name: String = "",
        category: String? = null,
        offTags: List<String> = emptyList(),
        overrides: Map<String, String> = emptyMap(),
    ): FoodIcon =
        foodKey?.takeIf { it.isNotBlank() }?.let { FoodIcon.fromId(overrides[it]) }
            ?: FoodIcon.fromId(explicitIcon)?.takeIf { it != FoodIcon.GENERIC }
            ?: tagIcon(offTags, broad = false)
            ?: matchByName(name)
            ?: tagIcon(offTags, broad = true)
            ?: category?.takeIf { it.isNotBlank() }?.let(CATEGORY_MAP::get)
            ?: FoodIcon.GENERIC

    private val broadTags = setOf("beverages", "vegetables", "fruits", "meats", "seafood", "legumes", "nuts", "breakfast-cereals")

    private fun tagIcon(tags: List<String>, broad: Boolean): FoodIcon? =
        tags.firstNotNullOfOrNull {
            val tag = it.substringAfter(':').lowercase()
            if ((tag in broadTags) == broad) OFF_TAG_MAP[tag] else null
        }

    private val flavor = Regex("""\s+(?:con|al|alla|alle|ai|agli|allo|all')\b""", RegexOption.IGNORE_CASE)
    private val spaces = Regex("""\s+""")

    private fun matchByName(name: String): FoodIcon? {
        if (name.isBlank()) return null
        val text = name.trim().replace('’', '\'').replace(spaces, " ")
        val head = text.substringBefore(',').substringBefore('·').trim()
        val main = flavor.find(head)?.let { head.take(it.range.first) }
        return main?.let(::matchRules) ?: matchRules(head) ?: if (head != text) matchRules(text) else null
    }

    private fun matchRules(text: String): FoodIcon? =
        NAME_RULES.firstOrNull { (regex, _) -> regex.containsMatchIn(text) }?.second

    private fun rule(
        pattern: String,
        icon: FoodIcon,
    ): Pair<Regex, FoodIcon> = Regex(pattern, RegexOption.IGNORE_CASE) to icon

    private val NAME_RULES: List<Pair<Regex, FoodIcon>> =
        listOf(
            rule("""\b(fiocchi di latte)\b""", FoodIcon.CHEESE),
            rule("""\b(fett[ae] biscottat[ae]|rice cakes?)\b""", FoodIcon.PRETZEL),
            rule("""\b(ginger ale)\b""", FoodIcon.SODA),
            rule("""\b(chill?i peppers?|peperoncin[oi])\b""", FoodIcon.CHILI),
            rule("""^(yogurts?|yoghurts?|skyr|kefir)\b""", FoodIcon.MILK),
            rule("""\b(olive oil|olio.*oliva|olio evo|olio extravergine)""", FoodIcon.OLIVE),
            rule(
                """\b(peanut butter|burro di arachidi|burro d'arachidi|almond butter|cashew butter|tahini|""" +
                    """crema di arachidi|crema di mandorle)""",
                FoodIcon.PEANUTS,
            ),
            rule(
                """\b(soymilk|soy milk|soy drink|oat milk|oat drink|almond milk|almond drink|rice milk|rice drink|""" +
                    """coconut milk|coconut drink|bevanda di soia|bevanda d'avena|bevanda di mandorla|bevanda di riso|""" +
                    """latte di soia|latte di mandorl[ae]|latte di avena|latte d'avena|latte di riso|latte di cocco|plant drink)""",
                FoodIcon.MILK,
            ),
            rule("""\b(ice creams?|gelato|sorbet|sorbetto|frozen yogurt|frozen novelt)""", FoodIcon.ICE_CREAM),
            rule("""\b(pancakes?|crepes?|crêpes?)""", FoodIcon.PANCAKES),
            rule("""\b(waffles?|gaufres?)""", FoodIcon.WAFFLE),
            rule("""\b(cupcakes?|muffins?)""", FoodIcon.CUPCAKE),
            rule("""\b(doughnuts?|donuts?|ciambell|bombolon)""", FoodIcon.DONUT),
            rule("""\b(croissants?|cornett|brioche)""", FoodIcon.CROISSANT),
            rule(
                """\b(cheesecakes?|shortcakes?|tort[ae]\b|cakes?|tiramisu|tiramisù|brownies?|plumcakes?|panetton|pandor)""",
                FoodIcon.CAKE,
            ),
            rule("""\b(apple pie|pumpkin pie|cherry pie|pie crust|pies?\b|crostat)""", FoodIcon.PIE),
            rule("""\b(cookies?|biscuits?|biscott|cantucc|frollin|wafer|shortbread)""", FoodIcon.COOKIE),
            rule("""\b(chocolat|cioccolat|cacao|cocoa|nutella|gianduia|formulated bar|protein bar|barrett)""", FoodIcon.CHOCOLATE),
            rule("""\b(cand(?:y|ies)|caramell|gumm|marshmallow|licorice|liquirizia|lollipop|jellybean|toffees?)""", FoodIcon.CANDY),
            rule("""\b(popcorn)""", FoodIcon.POPCORN),
            rule("""\b(pizza|focaccia|calzone)""", FoodIcon.PIZZA),
            rule("""\b(hamburger|cheeseburger|burger|big mac|whopper)""", FoodIcon.HAMBURGER),
            rule("""\b(hot dog|frankfurter|wurstel|würstel|bratwurst|hotdog)""", FoodIcon.HOT_DOG),
            rule("""\b(sandwich|panino|tramezzino|club sandwich|toast\b)""", FoodIcon.SANDWICH),
            rule("""\b(burrito|wrap|piadina|quesadilla|enchilada)""", FoodIcon.BURRITO),
            rule("""\b(taco|nachos|tortilla chip)""", FoodIcon.TACO),
            rule("""\b(sushi|sashimi|maki|nigiri|uramaki|onigiri|poke)""", FoodIcon.SUSHI),
            rule("""\b(curry|tikka|masala|dal\b|dahl)""", FoodIcon.CURRY),
            rule("""\b(dumpling|gyoza|ravioli|tortellini|tortelloni|agnolotti|gnocchi|pierogi|wonton)""", FoodIcon.DUMPLING),
            rule("""\b(falafel|hummus)""", FoodIcon.FALAFEL),
            rule("""\b(soup|zuppa|minestra|minestrone|vellutata|broth|brodo|stew|spezzatino|chili|chowder|ramen|pho)""", FoodIcon.SOUP),
            rule("""\b(salad\b|insalata|coleslaw)""", FoodIcon.SALAD),
            rule("""\b(baguette|ciabatta|filone)""", FoodIcon.BAGUETTE),
            rule("""\b(flatbread|pita|naan|chapati|lavash|tortilla)""", FoodIcon.FLATBREAD),
            rule("""\b(pretzels?|taralli|grissin|crackers?|gallette)""", FoodIcon.PRETZEL),
            rule("""\b(breads?|pane|rolls?|buns?|bagels?|panini|pagnotta|michetta|focaccina|wheat flour|flour|farina)""", FoodIcon.BREAD),
            rule("""\b(oatmeal|porridge|oats|avena|muesli|granola|cereals?\b|cornflakes|bran|fiocchi)""", FoodIcon.OAT_BOWL),
            rule(
                """\b(pasta|spaghetti|penne|fusilli|rigatoni|macaroni|lasagna|tagliatelle|fettuccine|linguine|""" +
                    """noodles?|couscous|bulgur|farro|orzo|quinoa|semola)""",
                FoodIcon.PASTA,
            ),
            rule("""\b(rice|riso|risotto|basmati|jasmine)""", FoodIcon.RICE),
            rule("""\b(espresso|cappuccino|coffee|caffè|caffe|latte macchiato|americano|mocha)""", FoodIcon.COFFEE),
            rule("""\b(matcha|green tea|black tea|herbal tea|chamomile|infuso|tisana|tea\b|tè\b)""", FoodIcon.TEA),
            rule("""\b(orange juice|apple juice|fruit juice|succo|smoothie|frullato|centrifuga|nectar|nettare)""", FoodIcon.JUICE),
            rule("""\b(beers?|birr[ae]|ale\b|lager|ipa\b|stout|cider|sidro)""", FoodIcon.BEER),
            rule(
                """\b(wines?|vino|prosecco|champagne|spumante|spritz|aperol|vermouth|whiskey|vodka|rum\b|gin\b|liquor|""" +
                    """liqueur|cocktail)""",
                FoodIcon.WINE,
            ),
            rule("""\b(cola|soda|soft drink|lemonade|limonata|energy drink|tonic|ginger ale|sprite|fanta|pepsi)""", FoodIcon.SODA),
            rule("""\b(water|acqua)""", FoodIcon.WATER),
            rule("""\b(blueberr|mirtill)""", FoodIcon.BLUEBERRIES),
            rule("""\b(strawberr|fragol|raspberr|lampon|blackberr|cranberr|currant|ribes|berries|frutti di bosco)""", FoodIcon.STRAWBERRY),
            rule("""\b(cherr|cilieg|amaren)""", FoodIcon.CHERRIES),
            rule("""\b(banan|plantain)""", FoodIcon.BANANA),
            rule("""\b(green apple|granny smith|mela verde)""", FoodIcon.GREEN_APPLE),
            rule("""\b(apples?\b|mel[ae]\b)""", FoodIcon.APPLE),
            rule("""\b(oranges?|aranc|tangerin|mandarin|clementin|grapefruit|pompelmo)""", FoodIcon.CITRUS),
            rule("""\b(lemons?|limon|lime)""", FoodIcon.LEMON),
            rule("""\b(grapes?|uva|raisin|uvetta|sultana)""", FoodIcon.GRAPES),
            rule("""\b(kiwi)""", FoodIcon.KIWI),
            rule("""\b(mango)""", FoodIcon.MANGO),
            rule("""\b(watermelon|anguria|cocomero)""", FoodIcon.WATERMELON),
            rule("""\b(melon|cantaloupe|honeydew)""", FoodIcon.MELON),
            rule("""\b(peach|pesca|pesche|nectarine|apricot|albicocc|plum|prugna|prugne|susin)""", FoodIcon.PEACH),
            rule("""\b(pears?|pera|pere)""", FoodIcon.PEAR),
            rule("""\b(pineapple|ananas)""", FoodIcon.PINEAPPLE),
            rule("""\b(coconut|cocco)""", FoodIcon.COCONUT),
            rule("""\b(avocado)""", FoodIcon.AVOCADO),
            rule("""\b(tomato|pomodor|passata|pelati|ketchup|marinara)""", FoodIcon.TOMATO),
            rule("""\b(sweet potato|patata dolce|patate dolci|batata|yam)""", FoodIcon.SWEET_POTATO),
            rule("""\b(potato|patat|fries|chips|purè|puree)""", FoodIcon.POTATO),
            rule("""\b(carrot|carot)""", FoodIcon.CARROT),
            rule("""\b(broccoli|broccolo|cauliflower|cavolfiore|romanesco)""", FoodIcon.BROCCOLI),
            rule("""\b(peppers?|peperon[ei]\b|paprika)""", FoodIcon.BELL_PEPPER),
            rule("""\b(chili|chilli|jalapeno|jalapeño|habanero|cayenne|peperoncin[oi]|tabasco|sriracha)""", FoodIcon.CHILI),
            rule("""\b(corn|cornmeal|mais|polenta)""", FoodIcon.CORN),
            rule("""\b(cucumber|cetriol|zucchin|courgette|pickle)""", FoodIcon.CUCUMBER),
            rule("""\b(eggplant|aubergine|melanzan)""", FoodIcon.EGGPLANT),
            rule("""\b(garlic|aglio)""", FoodIcon.GARLIC),
            rule("""\b(onion|cipoll|shallot|scalogno|leek|porro|scallion)""", FoodIcon.ONION),
            rule("""\b(mushroom|fungo|funghi|porcini|champignon|shiitake)""", FoodIcon.MUSHROOM),
            rule("""\b(oliv|olio|oil|dressing|vinaigrette|mayonnaise|maionese)""", FoodIcon.OLIVE),
            rule(
                """\b(spinach|spinaci|lettuce|lattuga|kale|cavolo|cabbage|arugula|rucola|chard|bietola|celery|""" +
                    """sedano|fennel|finocchio|artichoke|carciof|asparagus|asparag|radicchio|squash|zucca|pumpkin|beet|""" +
                    """barbabietola|radish|ravanell|pesto)""",
                FoodIcon.LEAFY_GREEN,
            ),
            rule("""\b(peas?\b|pisell|edamame|green beans|fagiolini|taccole)""", FoodIcon.PEA_POD),
            rule(
                """\b(beans?|fagiol|lentil|lenticch|chickpea|ceci|cece|soy|soia|tofu|tempeh|seitan|lupin|fava|fave|""" +
                    """cowpea|legum|granulare di soia)""",
                FoodIcon.BEANS,
            ),
            rule("""\b(eggs?|uovo|uova|omelet|frittata|albume|tuorlo)""", FoodIcon.EGG),
            rule(
                """\b(cheese|formaggi|parmigiano|parmesan|mozzarella|ricotta|cheddar|feta|gorgonzola|pecorino|""" +
                    """grana|brie|gouda|provolone|cottage cheese|mascarpone|stracchino|burrata)""",
                FoodIcon.CHEESE,
            ),
            rule("""\b(butter|burro|margarine|margarina|ghee)""", FoodIcon.BUTTER),
            rule("""\b(yogurt|yoghurt|skyr|kefir|milk|latte|cream|panna|whey|proteine in polvere|casein|pudding|budino)""", FoodIcon.MILK),
            rule(
                """\b(bacon|pancetta|guanciale|prosciutto|ham|salame|salami|mortadella|bresaola|speck|sausage|""" +
                    """salsiccia|chorizo|pepperoni)""",
                FoodIcon.BACON,
            ),
            rule("""\b(chicken|pollo|turkey|tacchino|duck|anatra|poultry)""", FoodIcon.CHICKEN),
            rule(
                """\b(shrimp|prawns?|gamber|lobster|aragosta|crab|granchio|scampi|mussels?|cozze|clams?|vongole|""" +
                    """oysters?|squid|calamar|octopus|polpo|seafood)""",
                FoodIcon.SHRIMP,
            ),
            rule(
                """\b(fish|pesce|salmon|salmone|tuna|tonno|cod|merluzzo|baccalà|sardine|mackerel|sgombro|anchov|""" +
                    """acciug|alici|trout|trota|branzino|spigola|orata|pesce spada)""",
                FoodIcon.FISH,
            ),
            rule(
                """\b(beef|manzo|vitello|veal|pork|maiale|suino|lamb|agnello|steak|bistecca|filetto|meat|carne|""" +
                    """meatball|polpett|ragù|ragu)""",
                FoodIcon.CUT_OF_MEAT,
            ),
            rule(
                """\b(peanuts?|arachid|almonds?|mandorl|walnuts?|noce|noci|cashews?|anacard|pistachios?|pistacch|""" +
                    """hazelnuts?|nocciol|pecans?|pine nuts?|pinol|seeds?|semi|chia|flax|lino|sunflower|girasole|""" +
                    """sesame|sesamo|hemp|canapa|nuts?)""",
                FoodIcon.PEANUTS,
            ),
            rule("""\b(chestnut|castagn|marroni)""", FoodIcon.CHESTNUT),
            rule("""\b(honey|miele|syrup|sciroppo|maple|acero|agave|jam|marmellata|confettura|sugar|zucchero)""", FoodIcon.HONEY),
            rule(
                """\b(salt|sale|spices?|spezie|pepe|cinnamon|cannella|turmeric|curcuma|ginger|zenzero|vinegar|""" +
                    """aceto|soy sauce|salsa di soia|mustard|senape|sauce|salsa)""",
                FoodIcon.SALT,
            ),
        )

    private val OFF_TAG_MAP: Map<String, FoodIcon> =
        mapOf(
            "pastas" to FoodIcon.PASTA,
            "noodles" to FoodIcon.PASTA,
            "breads" to FoodIcon.BREAD,
            "breakfast-cereals" to FoodIcon.OAT_BOWL,
            "oats" to FoodIcon.OAT_BOWL,
            "rices" to FoodIcon.RICE,
            "legumes" to FoodIcon.BEANS,
            "tofu" to FoodIcon.BEANS,
            "plant-based-beverages" to FoodIcon.MILK,
            "milks" to FoodIcon.MILK,
            "yogurts" to FoodIcon.MILK,
            "cheeses" to FoodIcon.CHEESE,
            "butters" to FoodIcon.BUTTER,
            "eggs" to FoodIcon.EGG,
            "fishes" to FoodIcon.FISH,
            "seafood" to FoodIcon.SHRIMP,
            "poultries" to FoodIcon.CHICKEN,
            "meats" to FoodIcon.CUT_OF_MEAT,
            "cured-meats" to FoodIcon.BACON,
            "fruits" to FoodIcon.APPLE,
            "citrus" to FoodIcon.CITRUS,
            "berries" to FoodIcon.BLUEBERRIES,
            "vegetables" to FoodIcon.LEAFY_GREEN,
            "tomatoes" to FoodIcon.TOMATO,
            "potatoes" to FoodIcon.POTATO,
            "olive-oils" to FoodIcon.OLIVE,
            "oils" to FoodIcon.OLIVE,
            "nuts" to FoodIcon.PEANUTS,
            "nut-butters" to FoodIcon.PEANUTS,
            "chocolates" to FoodIcon.CHOCOLATE,
            "biscuits" to FoodIcon.COOKIE,
            "cakes" to FoodIcon.CAKE,
            "ice-creams" to FoodIcon.ICE_CREAM,
            "candies" to FoodIcon.CANDY,
            "pizzas" to FoodIcon.PIZZA,
            "sandwiches" to FoodIcon.SANDWICH,
            "soups" to FoodIcon.SOUP,
            "salads" to FoodIcon.SALAD,
            "coffees" to FoodIcon.COFFEE,
            "teas" to FoodIcon.TEA,
            "fruit-juices" to FoodIcon.JUICE,
            "waters" to FoodIcon.WATER,
            "beers" to FoodIcon.BEER,
            "wines" to FoodIcon.WINE,
            "beverages" to FoodIcon.SODA,
            "honeys" to FoodIcon.HONEY,
            "spices" to FoodIcon.SALT,
            "sauces" to FoodIcon.SALT,
        )

    private val CATEGORY_MAP: Map<String, FoodIcon> =
        mapOf(
            "Beef Products" to FoodIcon.CUT_OF_MEAT,
            "Pork Products" to FoodIcon.CUT_OF_MEAT,
            "Lamb, Veal, and Game Products" to FoodIcon.CUT_OF_MEAT,
            "Poultry Products" to FoodIcon.CHICKEN,
            "Sausages and Luncheon Meats" to FoodIcon.BACON,
            "Finfish and Shellfish Products" to FoodIcon.FISH,
            "Dairy and Egg Products" to FoodIcon.MILK,
            "Vegetables and Vegetable Products" to FoodIcon.LEAFY_GREEN,
            "Fruits and Fruit Juices" to FoodIcon.APPLE,
            "Legumes and Legume Products" to FoodIcon.BEANS,
            "Legumes" to FoodIcon.BEANS,
            "Plant proteins" to FoodIcon.BEANS,
            "Soy products" to FoodIcon.BEANS,
            "Plant drinks" to FoodIcon.MILK,
            "Cereal Grains and Pasta" to FoodIcon.PASTA,
            "Breakfast Cereals" to FoodIcon.OAT_BOWL,
            "Baked Products" to FoodIcon.BREAD,
            "Nut and Seed Products" to FoodIcon.PEANUTS,
            "Fats and Oils" to FoodIcon.OLIVE,
            "Spreads" to FoodIcon.PEANUTS,
            "Soups, Sauces, and Gravies" to FoodIcon.SOUP,
            "Sauces" to FoodIcon.SALT,
            "Spices and Herbs" to FoodIcon.SALT,
            "Sweets" to FoodIcon.CHOCOLATE,
            "Snacks" to FoodIcon.PRETZEL,
            "Fast Foods" to FoodIcon.HAMBURGER,
            "Meals, Entrees, and Side Dishes" to FoodIcon.SOUP,
            "Beverages" to FoodIcon.SODA,
            "Alcoholic Beverages" to FoodIcon.WINE,
        )
}
