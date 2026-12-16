# Italian food names

The English label and FDC ID identify each USDA row. Display names never determine macros, micronutrients, weight state, diet, yield factors or icons. The app and MCP use the same local FTS5 index. Search ranks hand-selected staples separately and discounts aliases relative to direct name matches. The macro closer still considers only the original staples.

- `scripts/data/usda_italian_names.json` contains manually maintained names and explicit corrections. Edit these by hand.
- `scripts/data/usda_it.jsonl` contains Italian translations produced with SubQ Savant 1.4 and subsequent corrections. Each line contains the FDC ID, a fingerprint of the original English name, the Italian label and optional search aliases. These are not official USDA translations.
- `scripts/data/food_aliases_it.json` overrides synonyms by stable food ID. Add only equivalent names. Keep different preparations and weight states distinct. Aliases never replace the name when logging.

## Updating the catalog

The normal build needs no LLM credentials. Use `uv run scripts/build_nutrition_db.py` and deploy the resulting asset with the corresponding app and MCP version. To regenerate translations after changing the USDA release, first run `uv run scripts/build_nutrition_db.py --source-only --output "$PWD/scripts/.cache/source.db"` and pass `--db scripts/.cache/source.db` to each translation command below. The translator uses the public USDA portion of that catalog, excluding manually named IDs.

For generation only, supply `SUBQ_API_KEY` in the environment. Confirm current pricing and request limits first. Only public FDC IDs, source names and translation drafts go to the API. No diary data, nutritional values or credentials are written into the translation files.

```sh
uv run scripts/translate_usda.py --check
uv run scripts/translate_usda.py --limit 100
uv run scripts/translate_usda.py --limit 10000
uv run scripts/translate_usda.py --review --limit 10000
uv run scripts/test_translate_usda.py
uv run scripts/build_nutrition_db.py
```

Batches checkpoint in FDC order after each completion. Re-running skips accepted rows with unchanged source names. Never run two writers against the same overlay. Questionable translations go to the ignored `scripts/.cache/usda_review.jsonl` for a second pass. Inspect any remaining flags against the original before accepting them. Rows without confirmed Italian labels retain the English fallback. The build rejects duplicate, stale and manually named IDs.

Check the diff for omissions, ambiguous aliases and different products translated to the same name. Compare original IDs, nutrients and staple membership before committing. Run the nutrition and MCP tests, the project verification script, and public development evaluations as described in [the eval guide](../eval/README.md).
