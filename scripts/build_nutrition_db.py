# /// script
# requires-python = ">=3.12"
# ///
"""Builds core/data/src/main/assets/nutrition_core.db (SPEC §4.2).

Sources, merged in this order of preference:
  1. scripts/data/plant_based_staples.json   curated rows, source CURATED
  2. a CREA table, when given with --crea     source CREA
  3. USDA FoodData Central: Foundation Foods   source USDA (newer analyses win over SR Legacy)
  4. USDA FoodData Central: SR Legacy          source USDA

USDA data is public domain (CC0 1.0). Downloads are cached in scripts/.cache and checked
against pinned SHA-256 digests, so the same inputs always give the same database.

Run: uv run scripts/build_nutrition_db.py [--crea path/to/crea.csv]

The CREA file, when given, is a UTF-8 CSV with the header
  code,name_it,name_en,category,weight_state,kcal,protein,carbs,fat,fiber
(weight_state is RAW, COOKED or AS_SERVED; name_en may be empty).

Beyond energy and macros, each food carries the nutrients in NUTRIENTS (fiber, sugars, fats,
minerals, vitamins) in food_nutrients, one row per value the source reports. A missing row
means unknown, never zero. Keys and units match core:model's Nutrient enum.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import io
import json
import re
import sqlite3
import sys
import urllib.request
import zipfile
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "scripts" / "data"
CACHE = ROOT / "scripts" / ".cache"
OUTPUT = ROOT / "core" / "data" / "src" / "main" / "assets" / "nutrition_core.db"

SCHEMA_VERSION = 4

FDC_BASE = "https://fdc.nal.usda.gov/fdc-datasets/"
DATASETS = {
    "foundation": (
        "FoodData_Central_foundation_food_csv_2026-04-30.zip",
        "70457ee9d9342f43bda2010318c85f04210c689fdeb9cd2da4c513b0e8dbc655",
    ),
    "sr_legacy": (
        "FoodData_Central_sr_legacy_food_csv_2018-04.zip",
        "b80817294b8850530aaedf2e515c02593b1824f763a0ff356e5c2081643e6fd0",
    ),
}

ENERGY_IDS = ("1008", "2047", "2048")  # Energy, then Atwater general, then Atwater specific
PROTEIN, FAT, CARBS, CARBS_BY_SUM = "1003", "1004", "1005", "1050"

# Nutrient key (core:model's Nutrient.key) -> unit and USDA nutrient ids, the first one reported wins.
# The units are USDA's own, so no value is converted. Kept: the nutrients USDA reports for most of
# the common foods (over 85 % of the rows with an Italian name). Left out: trans fats (65 %) and
# iodine, which FoodData Central barely measures.
NUTRIENTS: dict[str, tuple[str, tuple[str, ...]]] = {
    "fiber": ("g", ("1079",)),
    "sugars": ("g", ("2000", "1063")),
    "saturated_fat": ("g", ("1258",)),
    "monounsaturated_fat": ("g", ("1292",)),
    "polyunsaturated_fat": ("g", ("1293",)),
    "ala": ("g", ("1404", "1270")),  # ALA when reported apart, else all 18:3 (nearly all ALA in foods)
    "epa": ("g", ("1278",)),
    "dha": ("g", ("1272",)),
    "cholesterol": ("mg", ("1253",)),
    "sodium": ("mg", ("1093",)),
    "potassium": ("mg", ("1092",)),
    "calcium": ("mg", ("1087",)),
    "iron": ("mg", ("1089",)),
    "magnesium": ("mg", ("1090",)),
    "phosphorus": ("mg", ("1091",)),
    "zinc": ("mg", ("1095",)),
    "copper": ("mg", ("1098",)),
    "manganese": ("mg", ("1101",)),
    "selenium": ("ug", ("1103",)),
    "vitamin_a": ("ug", ("1106",)),  # RAE
    "vitamin_c": ("mg", ("1162",)),
    "vitamin_d": ("ug", ("1114",)),
    "vitamin_e": ("mg", ("1109",)),  # alpha-tocopherol
    "vitamin_k": ("ug", ("1185",)),  # phylloquinone
    "thiamin": ("mg", ("1165",)),
    "riboflavin": ("mg", ("1166",)),
    "niacin": ("mg", ("1167",)),
    "pantothenic_acid": ("mg", ("1170",)),
    "vitamin_b6": ("mg", ("1175",)),
    "folate": ("ug", ("1190", "1177")),  # DFE, else total folate (the same when nothing is added)
    "vitamin_b12": ("ug", ("1178",)),
    "choline": ("mg", ("1180",)),
    "caffeine": ("mg", ("1057",)),
    "alcohol": ("g", ("1018",)),
}
WANTED = set(ENERGY_IDS) | {PROTEIN, FAT, CARBS, CARBS_BY_SUM} | {i for _, ids in NUTRIENTS.values() for i in ids}

# USDA categories that are not food someone logs: baby food, restaurant and branded
# subsets of SR Legacy, tribal foods, and lab quality-control materials.
SKIPPED_CATEGORIES = {"Baby Foods", "American Indian/Alaska Native Foods", "Restaurant Foods",
                      "Branded Food Products Database", "Quality Control Materials"}
SKIPPED_NAMES = re.compile(r"^School Lunch|\bUSDA Commodity\b", re.I)

# diet_class is the narrowest profile that allows the food (SPEC §4.2). It only steers
# ranking, so mixed categories lean narrow: demoting a vegan food is a smaller error than
# boosting a meat dish for a vegan.
MEAT_CATEGORIES = {"Poultry Products", "Sausages and Luncheon Meats", "Pork Products", "Beef Products",
                   "Lamb, Veal, and Game Products"}
FISH_CATEGORIES = {"Finfish and Shellfish Products"}
DAIRY_CATEGORIES = {"Dairy and Egg Products"}
PLANT_CATEGORIES = {"Spices and Herbs", "Fruits and Fruit Juices", "Vegetables and Vegetable Products",
                    "Nut and Seed Products", "Legumes and Legume Products", "Cereal Grains and Pasta",
                    "Breakfast Cereals", "Beverages", "Alcoholic Beverages", "Fats and Oils"}
PLANT_OVERRIDE = re.compile(r"^Cocoa,\s*dry powder,\s*unsweetened\b", re.I)

NOT_ANIMAL = re.compile(
    r"meatless|vegetarian|vegan|imitation|peanut butter|almond butter|cashew butter|sesame butter|"
    r"apple butter|cocoa butter|soymilk|soy milk|almond milk|coconut milk|coconut cream|rice milk|"
    r"oat milk|cream of tartar|non-?dairy|eggplant|butternut|butterbur|butterhead|milkfish", re.I)
MEAT = re.compile(
    r"\b(beef|pork|chicken|turkey|ham|bacon|sausage|salami|pepperoni|lamb|veal|meat|meats|frankfurter|"
    r"bologna|gelatin|lard|tallow|venison|duck|goose|liver|chorizo|prosciutto|broth|bouillon|gravy|"
    r"anchovy paste|pastrami|meatballs?|hot dog|burger|hamburger|cheeseburger|chili con carne)\b", re.I)
FISH = re.compile(
    r"\b(fish|tuna|salmon|cod|shrimp|crab|lobster|clams?|oysters?|anchov\w*|sardines?|mackerel|herring|"
    r"scallops?|squid|octopus|caviar|roe|seafood|surimi)\b", re.I)
DAIRY_EGG_HONEY = re.compile(
    r"\b(milk|cheese|cream|butter|yogurt|whey|casein|eggs?|honey|ghee|custard|ice cream|mayonnaise|"
    r"buttermilk|kefir|pudding|cheesecake|pizza|lasagna|ravioli|tortellini|alfredo|pesto)\b", re.I)

COOKED = re.compile(
    r"\b(cooked|boiled|roasted|baked|fried|grilled|braised|steamed|microwaved|toasted|stewed|broiled|"
    r"sauteed|simmered|poached|stir-fried|scrambled|hard-boiled)\b", re.I)
RAW = re.compile(r"\b(raw|dry|dried|uncooked|unprepared)\b", re.I)


@dataclass
class Food:
    id: str
    name_en: str
    name_it: str | None
    category: str
    weight_state: str
    kcal: float
    protein: float
    carbs: float
    fat: float
    nutrients: dict[str, float]
    yield_factor: float | None
    diet_class: str
    source: str
    icon: str = "generic"
    staple: bool = False
    aliases_it: str = ""


@dataclass(frozen=True)
class IconMatcher:
    valid_ids: frozenset[str]
    name_rules: tuple[tuple[re.Pattern[str], str], ...]
    category_rules: dict[str, str]

    def match(self, name_en: str, name_it: str | None, category: str) -> tuple[str, str]:
        """Returns (icon_id, match_kind) where match_kind is 'name', 'category', or 'generic'."""
        haystacks = []
        for name in (name_en, name_it):
            if name:
                text = " ".join(name.replace("’", "'").split())
                head = text.split(",", 1)[0].split("·", 1)[0].strip()
                main = re.split(r"\s+(?:con|al|alla|alle|ai|agli|allo|all')\b", head, maxsplit=1, flags=re.I)[0]
                haystacks.extend(dict.fromkeys((main, head, text)))
        for text in haystacks:
            for pattern, icon_id in self.name_rules:
                if pattern.search(text):
                    return icon_id, "name"
        cat_icon = self.category_rules.get(category)
        if cat_icon:
            return cat_icon, "category"
        return "generic", "generic"


def load_icon_matcher() -> IconMatcher:
    with (DATA / "food_icons_manifest.csv").open(encoding="utf-8", newline="") as f:
        valid_ids = frozenset(row["id"].strip() for row in csv.DictReader(f) if row["id"].strip())
    name_rules: list[tuple[re.Pattern[str], str]] = []
    category_rules: dict[str, str] = {}
    with (DATA / "food_icon_rules.csv").open(encoding="utf-8", newline="") as f:
        lines = (line for line in f if line.strip() and not line.lstrip().startswith("#"))
        for row in csv.DictReader(lines):
            kind = row["kind"].strip()
            pattern = row["pattern"].strip()
            icon_id = row["icon_id"].strip()
            if icon_id not in valid_ids:
                sys.exit(f"food_icon_rules.csv references unknown icon_id: {icon_id}")
            if kind == "name":
                name_rules.append((re.compile(pattern, re.I), icon_id))
            elif kind == "category":
                category_rules[pattern] = icon_id
    return IconMatcher(valid_ids, tuple(name_rules), category_rules)


def fetch(name: str, digest: str) -> Path:
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / name
    if not path.exists():
        print(f"downloading {name}", file=sys.stderr)
        request = urllib.request.Request(FDC_BASE + name, headers={"User-Agent": "kateki-build"})
        with urllib.request.urlopen(request, timeout=120) as response:
            path.write_bytes(response.read())
    actual = hashlib.sha256(path.read_bytes()).hexdigest()
    if actual != digest:
        path.unlink()
        sys.exit(f"{name}: SHA-256 {actual} does not match the pinned {digest}")
    return path


def read_csv(archive: zipfile.ZipFile, suffix: str):
    member = next(n for n in archive.namelist() if n.endswith("/" + suffix))
    with archive.open(member) as raw:
        yield from csv.DictReader(io.TextIOWrapper(raw, encoding="utf-8", newline=""))


def usda_rows(kind: str) -> dict[str, dict]:
    """fdc_id -> {name, category, n: {nutrient_id: amount}} for one dataset."""
    with zipfile.ZipFile(fetch(*DATASETS[kind])) as archive:
        categories = {r["id"]: r["description"] for r in read_csv(archive, "food_category.csv")}
        typed = "foundation_food.csv" if kind == "foundation" else "sr_legacy_food.csv"
        keep = {r["fdc_id"] for r in read_csv(archive, typed)}
        foods = {
            r["fdc_id"]: {"name": r["description"].strip(), "category": categories.get(r["food_category_id"], ""), "n": {}}
            for r in read_csv(archive, "food.csv")
            if r["fdc_id"] in keep
        }
        for r in read_csv(archive, "food_nutrient.csv"):
            food = foods.get(r["fdc_id"])
            if food is not None and r["nutrient_id"] in WANTED and r["amount"]:
                food["n"][r["nutrient_id"]] = float(r["amount"])
    return foods


def macros(n: dict[str, float]) -> tuple[float, float, float, float] | None:
    protein, fat = n.get(PROTEIN), n.get(FAT)
    carbs = n.get(CARBS, n.get(CARBS_BY_SUM))
    if protein is None or fat is None or carbs is None:
        return None
    kcal = next((n[i] for i in ENERGY_IDS if i in n), None)
    if kcal is None:
        kcal = 4 * protein + 4 * carbs + 9 * fat  # Atwater general factors, as USDA's own 2047
    return round(kcal, 1), round(protein, 2), round(max(carbs, 0.0), 2), round(fat, 2)


def nutrients(n: dict[str, float]) -> dict[str, float]:
    """The NUTRIENTS a USDA row reports, by key."""
    out = {}
    for key, (_, ids) in NUTRIENTS.items():
        value = next((n[i] for i in ids if i in n), None)
        if value is not None:
            out[key] = round(value, 4)
    return out


def with_overrides(values: dict[str, float], overrides: dict[str, float | None], key: str) -> dict[str, float]:
    """A curated row's nutrients over its base values; null removes a value (unknown)."""
    unknown = set(overrides) - set(NUTRIENTS)
    if unknown:
        sys.exit(f"{key}: unknown nutrients {sorted(unknown)}")
    merged = {**values, **overrides}
    return {k: float(v) for k, v in merged.items() if v is not None}


def weight_state(name: str) -> str:
    if COOKED.search(name):
        return "COOKED"
    if RAW.search(name):
        return "RAW"
    return "AS_SERVED"


def diet_class(name: str, category: str) -> str:
    plain = NOT_ANIMAL.sub(" ", name)
    if category in MEAT_CATEGORIES or MEAT.search(plain):
        return "OMNIVORE"
    if category in FISH_CATEGORIES or FISH.search(plain):
        return "PESCATARIAN"
    if category in DAIRY_CATEGORIES or DAIRY_EGG_HONEY.search(plain):
        return "VEGETARIAN"
    return "PLANT" if (category in PLANT_CATEGORIES or PLANT_OVERRIDE.search(plain)) else "VEGETARIAN"


def yield_factors(pairs: dict[str, dict[str, Food]]) -> None:
    """Cooked grams per raw gram, from energy: cooking adds or loses water, not energy."""
    for name, forms in pairs.items():
        raw, cooked = forms.get("RAW"), forms.get("COOKED")
        if raw is None or cooked is None:
            sys.exit(f"pair {name!r} needs one RAW and one COOKED row")
        factor = round(raw.kcal / cooked.kcal, 3)
        raw.yield_factor = cooked.yield_factor = factor


def load_json(name: str) -> dict:
    return json.loads((DATA / name).read_text(encoding="utf-8"))


def fingerprint(name: str) -> str:
    return hashlib.sha256(name.encode()).hexdigest()[:16]


def localize(foods: dict[str, Food], path: Path) -> None:
    """Apply display/search text only, after deduplication, classification and nutrient calculations."""
    for food in foods.values():
        food.staple = bool(food.name_it)
    seen = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        row = json.loads(line)
        key = f"usda_{row['fdc_id']}"
        food = foods.get(key)
        if not food or key in seen or food.staple or fingerprint(food.name_en) != row["hash"]:
            raise ValueError(f"Unknown, duplicate, curated or stale Italian translation: {key}")
        seen.add(key)
        name = row["name_it"]
        aliases = row.get("aliases", [])
        if not name.strip() or name.startswith("?") or any("|" in text or not text.strip() for text in [name, *aliases]):
            raise ValueError(f"Invalid translation: {key}")
        food.name_it = name
        food.aliases_it = "|".join(aliases)


def build(crea_path: Path | None, *, source_only: bool = False) -> list[Food]:
    usda = {**usda_rows("sr_legacy"), **usda_rows("foundation")}
    italian = {str(row["fdc_id"]): row for row in load_json("usda_italian_names.json")["names"]}
    foods: dict[str, Food] = {}
    pairs: dict[str, dict[str, Food]] = {}

    for row in load_json("plant_based_staples.json")["foods"]:
        if "fdc_id" in row:
            n = usda[str(row["fdc_id"])]["n"]
            values, base = macros(n), nutrients(n)
            if values is None:
                sys.exit(f"{row['key']}: FDC {row['fdc_id']} lacks energy or macros")
        else:
            v = row["per_100g"]
            values, base = (v["kcal"], v["protein"], v["carbs"], v["fat"]), {}
        kcal, protein, carbs, fat = values
        extra = with_overrides(base, row.get("nutrients", {}), row["key"])
        food = Food(f"cur_{row['key']}", row["name_en"], row["name_it"], row["category"], row["weight_state"],
                    kcal, protein, carbs, fat, extra, None, row.get("diet_class", "PLANT"), "CURATED")
        foods[food.id] = food
        if "pair" in row:
            pairs.setdefault(row["pair"], {})[food.weight_state] = food

    if crea_path is not None:
        with crea_path.open(encoding="utf-8", newline="") as handle:
            for r in csv.DictReader(handle):
                category = r["category"]
                food = Food(f"crea_{r['code']}", r["name_en"] or r["name_it"], r["name_it"], category,
                            r["weight_state"], float(r["kcal"]), float(r["protein"]), float(r["carbs"]),
                            float(r["fat"]), {"fiber": float(r["fiber"])} if r["fiber"] else {}, None,
                            diet_class(r["name_en"] or r["name_it"], category), "CREA")
                foods[food.id] = food

    seen_names: set[str] = set()
    # Foundation ids are larger than SR Legacy's; walking them first lets a newer analysis win.
    for fdc_id, row in sorted(usda.items(), key=lambda item: -int(item[0])):
        if row["category"] in SKIPPED_CATEGORIES or SKIPPED_NAMES.search(row["name"]):
            continue
        key = row["name"].casefold()
        if key in seen_names and fdc_id not in italian:
            continue
        values = macros(row["n"])
        if values is None:
            continue
        seen_names.add(key)
        kcal, protein, carbs, fat = values
        overlay = italian.get(fdc_id) or {}
        # An overlay may correct what the name and category get wrong for one row (its reason beside it).
        food = Food(f"usda_{fdc_id}", row["name"], overlay.get("name_it"), row["category"],
                    overlay.get("weight_state") or weight_state(row["name"]), kcal, protein, carbs, fat,
                    nutrients(row["n"]), None, overlay.get("diet_class") or diet_class(row["name"], row["category"]),
                    "USDA")
        foods[food.id] = food
        if "pair" in overlay:
            pairs.setdefault(overlay["pair"], {})[food.weight_state] = food

    missing = set(italian) - {f.id.removeprefix("usda_") for f in foods.values() if f.source == "USDA"}
    if missing:
        sys.exit(f"Italian names point at FDC ids that were not kept: {sorted(missing)}")
    yield_factors(pairs)
    matcher = load_icon_matcher()
    for food in foods.values():
        food.icon, _ = matcher.match(food.name_en, food.name_it, food.category)
    if source_only:
        for food in foods.values():
            food.staple = bool(food.name_it)
        return sorted(foods.values(), key=lambda f: f.id)
    localize(foods, DATA / "usda_it.jsonl")
    for key, aliases in load_json("food_aliases_it.json").items():
        foods[key].aliases_it = "|".join(aliases)
    return sorted(foods.values(), key=lambda f: f.id)


def write(foods: list[Food], output: Path) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = output.with_suffix(".tmp")
    temp.unlink(missing_ok=True)
    db = sqlite3.connect(temp)
    db.executescript(
        """
        CREATE TABLE foods (
            id TEXT NOT NULL UNIQUE,
            name_en TEXT NOT NULL,
            name_it TEXT,
            category TEXT NOT NULL,
            weight_state TEXT NOT NULL CHECK (weight_state IN ('RAW', 'COOKED', 'AS_SERVED')),
            kcal_100g REAL NOT NULL,
            protein_100g REAL NOT NULL,
            carbs_100g REAL NOT NULL,
            fat_100g REAL NOT NULL,
            yield_factor REAL,
            diet_class TEXT NOT NULL CHECK (diet_class IN ('PLANT', 'VEGETARIAN', 'PESCATARIAN', 'OMNIVORE')),
            source TEXT NOT NULL CHECK (source IN ('CREA', 'USDA', 'CURATED')),
            icon TEXT NOT NULL DEFAULT 'generic',
            staple INTEGER NOT NULL CHECK (staple IN (0,1)),
            aliases_it TEXT NOT NULL
        );
        CREATE VIRTUAL TABLE foods_fts USING fts5(
            name_it, name_en, aliases_it,
            content = 'foods', content_rowid = 'rowid',
            tokenize = 'unicode61 remove_diacritics 2',
            prefix = '2 3'
        );
        CREATE TABLE nutrients (
            code INTEGER PRIMARY KEY,
            key TEXT NOT NULL UNIQUE,
            unit TEXT NOT NULL CHECK (unit IN ('g', 'mg', 'ug'))
        );
        -- One row per reported value; a missing row is unknown. Keyed by the foods rowid, so the
        -- table stays small.
        CREATE TABLE food_nutrients (
            food INTEGER NOT NULL REFERENCES foods (rowid),
            nutrient INTEGER NOT NULL REFERENCES nutrients (code),
            amount REAL NOT NULL,
            PRIMARY KEY (food, nutrient)
        ) WITHOUT ROWID;
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
        """
    )
    db.executemany(
        "INSERT INTO foods VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        [(f.id, f.name_en, f.name_it, f.category, f.weight_state, f.kcal, f.protein, f.carbs, f.fat,
          f.yield_factor, f.diet_class, f.source, f.icon, f.staple, f.aliases_it) for f in foods],
    )
    codes = {key: code for code, key in enumerate(NUTRIENTS, start=1)}
    db.executemany("INSERT INTO nutrients VALUES (?, ?, ?)", [(codes[k], k, unit) for k, (unit, _) in NUTRIENTS.items()])
    rowids = dict(db.execute("SELECT id, rowid FROM foods"))
    db.executemany(
        "INSERT INTO food_nutrients VALUES (?, ?, ?)",
        [(rowids[f.id], codes[k], v) for f in foods for k, v in sorted(f.nutrients.items())],
    )
    db.execute("INSERT INTO foods_fts (rowid, name_it, name_en, aliases_it) SELECT rowid, coalesce(name_it, ''), name_en, aliases_it FROM foods")
    db.execute("INSERT INTO foods_fts (foods_fts) VALUES ('optimize')")
    sources = {"usda_foundation": DATASETS["foundation"][0], "usda_sr_legacy": DATASETS["sr_legacy"][0],
               "italian_overlay": "usda_it.jsonl", "curated": "plant_based_staples.json", "italian_names": "usda_italian_names.json"}
    db.executemany("INSERT INTO meta VALUES (?, ?)", sorted(sources.items()))
    db.execute(f"PRAGMA user_version = {SCHEMA_VERSION}")
    db.commit()
    db.execute("VACUUM")
    db.close()
    temp.replace(output)


def update_icons_in_place(output: Path) -> None:
    matcher = load_icon_matcher()
    db = sqlite3.connect(output)
    cols = {row[1] for row in db.execute("PRAGMA table_info(foods)")}
    if "icon" not in cols:
        db.execute("ALTER TABLE foods ADD COLUMN icon TEXT NOT NULL DEFAULT 'generic'")
    italian = "CASE WHEN staple THEN name_it END" if "staple" in cols else "name_it"
    rows = db.execute(f"SELECT rowid, name_en, {italian}, category FROM foods").fetchall()
    by_kind = {"name": 0, "category": 0, "generic": 0}
    updates: list[tuple[str, int]] = []
    unmatched_heads: dict[str, int] = {}
    for rowid, name_en, name_it, category in rows:
        icon_id, kind = matcher.match(name_en, name_it, category)
        by_kind[kind] += 1
        updates.append((icon_id, rowid))
        if kind != "name":
            head = name_en.split(",", 1)[0].strip().lower()
            unmatched_heads[head] = unmatched_heads.get(head, 0) + 1
    db.executemany("UPDATE foods SET icon = ? WHERE rowid = ?", updates)
    db.commit()
    db.execute("VACUUM")
    db.close()
    total = len(rows)
    print(
        f"Icons updated in {output.relative_to(ROOT)}: {total} foods — "
        f"specific name: {by_kind['name']} ({by_kind['name'] * 100 / total:.1f}%), "
        f"category fallback: {by_kind['category']} ({by_kind['category'] * 100 / total:.1f}%), "
        f"generic: {by_kind['generic']} ({by_kind['generic'] * 100 / total:.1f}%)"
    )
    top_fallback = sorted(unmatched_heads.items(), key=lambda kv: -kv[1])[:12]
    print("Top category-fallback head nouns:", top_fallback)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--crea", type=Path, help="CREA table as CSV (see the module docstring)")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--source-only", action="store_true", help="Build translation input without generated names or aliases")
    parser.add_argument("--update-icons", action="store_true", help="Assign icon column in-place from food_icon_rules.csv")
    args = parser.parse_args()
    if args.update_icons:
        update_icons_in_place(args.output)
        return
    if args.source_only and args.output.resolve() == OUTPUT:
        parser.error("--source-only requires a separate --output")
    foods = build(args.crea, source_only=args.source_only)
    write(foods, args.output)
    counts: dict[str, int] = {}
    for food in foods:
        counts[food.source] = counts.get(food.source, 0) + 1
    size = args.output.stat().st_size / 1024 / 1024
    print(f"{args.output.relative_to(ROOT)}: {len(foods)} foods {counts}, {size:.1f} MB")


if __name__ == "__main__":
    main()
