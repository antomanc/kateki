# /// script
# requires-python = ">=3.12"
# dependencies = ["pyarrow>=17"]
# ///
"""Builds golden sets for the :eval harness (SPEC §6) from public datasets or a Kateki backup.

Each command writes eval/sets/<name>/<name>.json (plus photos/ beside it when the source has
photos). eval/sets/ is ignored by Git: the datasets keep their own licenses, and a backup holds
your own meals. Run several sets at once with
  ./gradlew :eval:run --args="--provider=... --golden=eval/sets/nutribench/nutribench.json,eval/sets/mine/mine.json"

Commands
  nutribench   text meals from NutriBench v2 (CC BY-NC-SA 4.0, 24 countries; quantities in grams
               or in words). Values come from national food tables, not from a scale.
  nutribench-vegan
               plant-only NutriBench meals (a keyword filter), run under the VEGAN profile: a
               check that the vegan prior keeps plant meals right. Same license and truth.
  nutrition5k  photo-only meals from Nutrition5k (CC BY 4.0): Google cafeteria plates, weighed
               ingredient by ingredient, shot from above. Values come from USDA tables.
  kateki       your own meals, from a backup exported by the app (Settings > Backup). Pick the
               meals you weighed and corrected: the meal as corrected is the truth, what you
               typed or photographed is the input.

Both public datasets take their values from food tables, like Kateki's own database, so they
measure how well a meal is split into items and portions more than how exact the values are.

Examples
  uv run scripts/eval_import.py nutribench --countries ITA,USA --per-country 40
  uv run scripts/eval_import.py nutribench-vegan
  uv run scripts/eval_import.py nutrition5k --count 60
  uv run scripts/eval_import.py kateki ~/Downloads/kateki-backup-2026-12-24.zip --from 2026-12-10 --to 2026-12-24
"""

from __future__ import annotations

import argparse
import hashlib
import json
import random
import re
import shutil
import sys
import urllib.error
import urllib.request
import zipfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SETS = ROOT / "eval" / "sets"
CACHE = ROOT / "scripts" / ".cache" / "eval"
USER_AGENT = "Kateki-eval-import/1.0"
TIMEOUT_S = 60

NUTRIBENCH_REVISION = "f16b4d5d17af654e83b4924eb47777b7442b4a72"
NUTRIBENCH_URL = f"https://huggingface.co/datasets/dongx1997/NutriBench/resolve/{NUTRIBENCH_REVISION}/v2/train-00000-of-00001.parquet"
N5K = "https://storage.googleapis.com/nutrition5k_dataset/nutrition5k_dataset"

# Nutrition5k ingredients lighter than this are seasoning: they rarely become an item of their own.
N5K_MIN_ITEM_GRAMS = 15.0
# kcal per gram outside this range is a scanning error in Nutrition5k, not food.
N5K_KCAL_PER_GRAM = (0.1, 9.0)


def fetch(url: str, name: str) -> Path:
    """Downloads url once into the cache."""
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / name
    if not path.exists():
        print(f"  downloading {url}", file=sys.stderr)
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=TIMEOUT_S) as response:
            data = response.read()
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    return path


def write_set(name: str, about: str, meals: list[dict]) -> Path:
    folder = SETS / name
    folder.mkdir(parents=True, exist_ok=True)
    out = folder / f"{name}.json"
    out.write_text(json.dumps({"about": about, "meals": meals}, ensure_ascii=False, indent=2) + "\n")
    print(f"{len(meals)} meals -> {out.relative_to(ROOT)}")
    return out


def stable_id(*parts: str) -> str:
    return hashlib.sha1("|".join(parts).encode()).hexdigest()[:10]


def nutribench(args: argparse.Namespace) -> None:
    import pyarrow.parquet as pq

    rows = pq.read_table(fetch(NUTRIBENCH_URL, f"nutribench-{NUTRIBENCH_REVISION[:8]}.parquet")).to_pylist()
    countries = [c.strip().upper() for c in args.countries.split(",") if c.strip()]
    serving = {"metric": {"metric"}, "natural": {"natural"}, "both": {"metric", "natural"}}[args.serving]
    rng = random.Random(args.seed)
    meals = []
    for country in countries:
        pool = [r for r in rows if r["country"] == country and r["serving_type"] in serving and r["energy"] > 0]
        if not pool:
            sys.exit(f"No NutriBench meals for {country}")
        for row in rng.sample(pool, min(args.per_country, len(pool))):
            meals.append(
                {
                    "id": f"nb-{country.lower()}-{stable_id(row['meal_description'])}",
                    "text": row["meal_description"],
                    "language": "EN",
                    "truth": {
                        "kcal": row["energy"],
                        "protein": row["protein"],
                        "carbs": row["carb"],
                        "fat": row["fat"],
                    },
                }
            )
    about = (
        "NutriBench v2 (Hua et al., ICLR 2025), CC BY-NC-SA 4.0, revision "
        f"{NUTRIBENCH_REVISION[:8]}: {', '.join(countries)}, serving {args.serving}, seed {args.seed}. "
        "Truth from national food composition tables, not weighed. Not for redistribution."
    )
    write_set(args.name, about, meals)


# Words that put a NutriBench meal outside a vegan diet, or make it ambiguous (a dish that usually
# holds dairy or eggs). Plant drinks, yogurts, creams, cheeses and nut butters are allowed first.
NOT_VEGAN = re.compile(
    r"\b(kit kat|dairy|half-and-half|creamer|poultry|candy bar|bar of candy|kind|\w*fish\w*|\w*bream|stingray|"
    r"trotters?|pig|pigs|blood|dinuguan|snickers|tripe|offal|chicken|beef|pork|eggs?|cheese|yog(h)?urt|cream|meat|"
    r"ham|bacon|sausages?|turkey|tuna|salmon|shrimps?|prawns?|honey|lard|mayo(nnaise)?|gelatin|whey|anchov\w*|cod|"
    r"sardines?|crab|lamb|goat|mutton|liver|ghee|curd|paneer|broth|stock|veal|duck|squid|octopus|mussels?|clams?|"
    r"oysters?|lobster|tilapia|catfish|trout|mackerel|herring|steak|ribs?|wings?|nuggets?|pepperoni|salami|"
    r"prosciutto|mortadella|chorizo|kebab|gyro|pancakes?|waffles?|cakes?|cookies?|muffins?|pizza|lasagna|omelet\w*|"
    r"quiche|custard|pudding|ranch|caesar|alfredo|carbonara|burgers?|sandwich\w*|tacos?|burritos?|enchiladas?|"
    r"quesadillas?|nachos|casserole|chowder|gravy|dressing|milkshake|latte|cappuccino|mocha|brioche|croissant|"
    r"biscuits?|scones?|donuts?|doughnuts?|pie|tart|frosting|icing|chocolate|fried rice|nugget|hot dog|frankfurter|"
    r"meatballs?|dumplings?|ravioli|tortellini|gnocchi|risotto|bechamel|pesto|tzatziki|kefir|feta|ricotta|mozzarella|"
    r"parmesan|cheddar|butter(?!nut)|milk)\b",
    re.IGNORECASE,
)
PLANT_VERSION = re.compile(
    r"(soy|soya|almond|oat|coconut|rice|peanut|cashew|cocoa|apple|nut|plant)[\s-]+(milk|butter|yog(h)?urt|cream|cheese)",
    re.IGNORECASE,
)


def holdout(meal_id: str) -> bool:
    """The eval's split (Golden.splitOf): a fixed 30 % of ids, by CRC-32."""
    return zlib.crc32(meal_id.encode()) % 10 < 3


def vegan_id(row: dict) -> str:
    """
    An id of its own that lands on the same side of the split as the meal's id in the nutribench
    set, so a meal both sets sample is never tuned on in one and held out in the other.
    """
    country, key = row["country"].lower(), stable_id(row["meal_description"])
    side = holdout(f"nb-{country}-{key}")
    candidate, n = f"nbv-{country}-{key}", 0
    while holdout(candidate) != side:
        n += 1
        candidate = f"nbv-{country}-{key}-{n}"
    return candidate


def nutribench_vegan(args: argparse.Namespace) -> None:
    import pyarrow.parquet as pq

    rows = pq.read_table(fetch(NUTRIBENCH_URL, f"nutribench-{NUTRIBENCH_REVISION[:8]}.parquet")).to_pylist()
    pool = [r for r in rows if r["energy"] > 0 and not NOT_VEGAN.search(PLANT_VERSION.sub(" ", r["meal_description"]))]
    rng = random.Random(args.seed)
    italian = [r for r in pool if r["country"] == "ITA"]
    american = [r for r in pool if r["country"] == "USA"]
    others = [r for r in pool if r["country"] not in ("ITA", "USA")]
    picked = (
        rng.sample(italian, min(args.italian, len(italian)))
        + rng.sample(american, min(args.american, len(american)))
        + rng.sample(others, min(args.others, len(others)))
    )
    meals = [
        {
            "id": vegan_id(r),
            "text": r["meal_description"],
            "profile": "VEGAN",
            "language": "EN",
            "truth": {"kcal": r["energy"], "protein": r["protein"], "carbs": r["carb"], "fat": r["fat"]},
        }
        for r in picked
    ]
    about = (
        "Plant-only NutriBench v2 meals (keyword filter), CC BY-NC-SA 4.0, revision "
        f"{NUTRIBENCH_REVISION[:8]}, seed {args.seed}, run under the VEGAN profile. "
        "Truth from national food composition tables, not weighed. Not for redistribution."
    )
    write_set(args.name, about, meals)


def nutrition5k(args: argparse.Namespace) -> None:
    import csv

    ids = fetch(f"{N5K}/dish_ids/splits/rgb_test_ids.txt", "n5k/rgb_test_ids.txt").read_text().split()
    dishes = {}
    for cafe in ("cafe1", "cafe2"):
        path = fetch(f"{N5K}/metadata/dish_metadata_{cafe}.csv", f"n5k/dish_metadata_{cafe}.csv")
        with path.open(newline="") as handle:
            for row in csv.reader(handle):
                # dish_id, kcal, mass, fat, carb, protein, then 7 fields per ingredient:
                # id, name, grams, kcal, fat, carb, protein
                dish_id, kcal, mass, fat, carb, protein = row[0], *map(float, row[1:6])
                items = [
                    {"keyword": row[i + 1].strip(), "grams": round(float(row[i + 2]), 1)}
                    for i in range(6, len(row) - 6, 7)
                    if float(row[i + 2]) >= N5K_MIN_ITEM_GRAMS
                ]
                dishes[dish_id] = (kcal, mass, fat, carb, protein, items)
    low, high = N5K_KCAL_PER_GRAM
    usable = [d for d in ids if d in dishes and dishes[d][1] > 0 and low <= dishes[d][0] / dishes[d][1] <= high]
    random.Random(args.seed).shuffle(usable)
    photos = SETS / args.name / "photos"
    photos.mkdir(parents=True, exist_ok=True)
    meals = []
    for dish_id in usable:
        if len(meals) == args.count:
            break
        kcal, _, fat, carb, protein, items = dishes[dish_id]
        try:
            photo = fetch(f"{N5K}/imagery/realsense_overhead/{dish_id}/rgb.png", f"n5k/{dish_id}.png")
        except urllib.error.HTTPError as error:
            if error.code != 404:
                raise
            continue  # a few listed dishes have no overhead shot
        shutil.copyfile(photo, photos / f"{dish_id}.png")
        meals.append(
            {
                "id": f"n5k-{dish_id.removeprefix('dish_')}",
                "photo": f"photos/{dish_id}.png",
                "language": "EN",
                "truth": {"kcal": round(kcal, 1), "protein": round(protein, 1), "carbs": round(carb, 1), "fat": round(fat, 1), "items": items},
            }
        )
    about = (
        "Nutrition5k (Thames et al., CVPR 2021), CC BY 4.0: overhead photos from the RGB test split, "
        f"seed {args.seed}. Weighed per ingredient; values from USDA tables. Some masses are known to be off."
    )
    write_set(args.name, about, meals)


def parse_selection(text: str, count: int) -> list[int]:
    chosen: set[int] = set()
    for part in filter(None, (p.strip() for p in text.split(","))):
        if part == "all":
            return list(range(count))
        start, _, end = part.partition("-")
        first, last = int(start), int(end or start)
        if not 1 <= first <= last <= count:
            raise ValueError(part)
        chosen.update(range(first - 1, last))
    return sorted(chosen)


def kcal_of(item: dict) -> float:
    return item["grams"] / 100 * item["per100g"]["kcal"]


def kateki(args: argparse.Namespace) -> None:
    with zipfile.ZipFile(args.backup) as archive:
        backup = json.loads(archive.read("kateki-backup.json"))
        if backup.get("format") != "kateki-backup":
            sys.exit(f"{args.backup} is not a Kateki backup")
        meals = [
            m
            for m in backup["meals"]
            if m["status"] == "READY" and m["items"] and (m.get("input") or m.get("photo"))
            and (args.date_from is None or m["date"] >= args.date_from)
            and (args.date_to is None or m["date"] <= args.date_to)
        ]
        if not meals:
            sys.exit("No logged meals with their original input in that range")
        if args.date_from is None and args.date_to is None:
            for number, meal in enumerate(meals, 1):
                kcal = sum(kcal_of(i) for i in meal["items"])
                print(f"{number:4}  {meal['date']} {meal['time']}  {kcal:5.0f} kcal  {meal['title']}")
            answer = input("Weighed meals (e.g. 1,4,7-12 or all): ")
            try:
                meals = [meals[i] for i in parse_selection(answer, len(meals))]
            except ValueError as error:
                sys.exit(f"Not a selection: {error}")
        diet = backup.get("settings", {}).get("diet", {})
        photos = SETS / args.name / "photos"
        golden = []
        for meal in meals:
            photo = None
            if meal.get("photo"):
                photos.mkdir(parents=True, exist_ok=True)
                photo = f"photos/{Path(meal['photo']).name}"
                (SETS / args.name / photo).write_bytes(archive.read(meal["photo"]))
            items = meal["items"]
            golden.append(
                {
                    "id": f"mine-{meal['id']}",
                    "text": meal.get("input") or "",
                    **({"photo": photo} if photo else {}),
                    "profile": diet.get("profile", "OMNIVORE"),
                    "notes": diet.get("notes", ""),
                    "language": args.language,
                    "truth": {
                        "kcal": round(sum(kcal_of(i) for i in items), 1),
                        "protein": round(sum(i["grams"] / 100 * i["per100g"]["protein"] for i in items), 1),
                        "carbs": round(sum(i["grams"] / 100 * i["per100g"]["carbs"] for i in items), 1),
                        "fat": round(sum(i["grams"] / 100 * i["per100g"]["fat"] for i in items), 1),
                        "items": [
                            {"keyword": keyword(i["name"]), "grams": i["grams"], "state": i["weightState"]} for i in items
                        ],
                    },
                }
            )
    about = (
        f"Meals weighed by the user, from a Kateki backup exported {backup.get('exportedAt', '?')}. "
        "Truth is each meal as corrected in the app (weighed grams on the app's food values). Personal data: keep out of Git."
    )
    write_set(args.name, about, golden)
    print("Check the keywords: each must be a word the estimate's item name will contain.")


def keyword(name: str) -> str:
    """The item's head word ("Olio extravergine d'oliva" -> "olio"), which estimates also name it by."""
    words = re.findall(r"[^\W\d_]{3,}", name.lower())
    return words[0] if words else name.lower()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)

    nb = commands.add_parser("nutribench", help="text meals from NutriBench v2")
    nb.add_argument("--countries", default="ITA,USA", help="ISO 3166 alpha-3 codes (default ITA,USA)")
    nb.add_argument("--per-country", type=int, default=40)
    nb.add_argument("--serving", choices=["metric", "natural", "both"], default="both")
    nb.add_argument("--seed", type=int, default=1)
    nb.add_argument("--name", default="nutribench")
    nb.set_defaults(run=nutribench)

    nbv = commands.add_parser("nutribench-vegan", help="plant-only NutriBench meals under the VEGAN profile")
    nbv.add_argument("--italian", type=int, default=14)
    nbv.add_argument("--american", type=int, default=14)
    nbv.add_argument("--others", type=int, default=12)
    nbv.add_argument("--seed", type=int, default=1)
    nbv.add_argument("--name", default="nutribench-vegan")
    nbv.set_defaults(run=nutribench_vegan)

    n5k = commands.add_parser("nutrition5k", help="photo meals from Nutrition5k")
    n5k.add_argument("--count", type=int, default=60)
    n5k.add_argument("--seed", type=int, default=1)
    n5k.add_argument("--name", default="nutrition5k")
    n5k.set_defaults(run=nutrition5k)

    mine = commands.add_parser("kateki", help="your weighed meals from a Kateki backup")
    mine.add_argument("backup", type=Path)
    mine.add_argument("--from", dest="date_from", help="first day, YYYY-MM-DD (skips the picker)")
    mine.add_argument("--to", dest="date_to", help="last day, YYYY-MM-DD (skips the picker)")
    mine.add_argument("--language", choices=["IT", "EN"], default="IT")
    mine.add_argument("--name", default="mine")
    mine.set_defaults(run=kateki)

    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
