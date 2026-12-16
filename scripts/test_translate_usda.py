"""Offline regression tests for the USDA Italian overlay."""
import json
import sqlite3
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from build_nutrition_db import OUTPUT, Food, fingerprint, load_json, localize
from translate_usda import DEST, issues, read, write


class TranslationTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name) / "rows.jsonl"
        self.food = Food("usda_1", "Cabbage, raw", None, "Vegetables", "RAW", 25, 1, 5, 0,
                         {"fiber": 2}, None, "PLANT", "USDA")
        self.foods = {self.food.id: self.food}
        self.row = {"fdc_id": 1, "hash": fingerprint(self.food.name_en), "name_it": "Cavolo crudo",
                    "aliases": ["cavolo fresco"]}

    def test_bundled_names_and_aliases_match_sources(self):
        rows = read(DEST)
        names = {f"usda_{key}": row["name_it"] for key, row in rows.items()}
        aliases = {f"usda_{key}": row["aliases"] for key, row in rows.items() if row.get("aliases")}
        aliases.update(load_json("food_aliases_it.json"))
        with sqlite3.connect(f"file:{OUTPUT}?mode=ro", uri=True) as db:
            catalog = db.execute("SELECT id, name_it, staple, aliases_it FROM foods").fetchall()
        self.assertEqual(names, {key: name for key, name, staple, _ in catalog if not staple})
        self.assertEqual(aliases, {key: value.split("|") for key, _, _, value in catalog if value})
        self.assertTrue(all(name for _, name, _, _ in catalog))

    def test_only_text_changes(self):
        before = vars(self.food).copy()
        write(self.path, {"1": self.row})
        self.assertEqual(read(self.path), {"1": self.row})
        localize(self.foods, self.path)
        self.assertEqual(vars(self.food), dict(before, name_it="Cavolo crudo", aliases_it="cavolo fresco"))

    def test_stale_duplicate_or_manual_rows_cannot_overwrite(self):
        for rows in [[self.row, self.row], [dict(self.row, hash="stale")], [dict(self.row, fdc_id=123)]]:
            self.food.name_it = None
            self.path.write_text("".join(json.dumps(r) + "\n" for r in rows))
            with self.assertRaises(ValueError):
                localize(self.foods, self.path)
        self.food.name_it = "Nome curato"
        write(self.path, {"1": self.row})
        with self.assertRaises(ValueError):
            localize(self.foods, self.path)
        self.assertEqual(self.food.name_it, "Nome curato")

    def test_flag_omissions_and_preserve_decimal_percentages(self):
        self.assertTrue(issues("Peas, drained, without salt", "Piselli con sale"))
        self.assertTrue(issues("Milk, 2%", "Latte 1%"))
        self.assertTrue(issues("Beef, raw", "Manzo cotto"))
        self.assertTrue(issues("Beans, boiled, with salt", "Fagioli in scatola con sale"))
        self.assertTrue(issues("Beans, canned", "Fagioli bolliti"))
        self.assertTrue(issues("Fish", "?Pesce"))
        self.assertTrue(issues('Beef, select, trimmed to 1/8" fat, raw', 'Manzo prime, grasso rifilato a 1/4", crudo'))
        self.assertTrue(issues("Chicken, boneless, grilled", "Pollo alla griglia"))
        self.assertTrue(issues("Peas, with salt", "Piselli senza sale"))
        self.assertFalse(issues("Milk, 1.5%", "Latte 1,5%"))
        self.assertFalse(issues("Peas, frozen, cooked, drained, without salt", "Piselli surgelati cotti scolati senza sale"))


if __name__ == "__main__":
    unittest.main()
