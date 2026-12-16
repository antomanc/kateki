# /// script
# requires-python = ">=3.12"
# ///
"""Generate the optional Italian overlay from public USDA rows. Never called by the offline build."""
from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import os
from pathlib import Path
import random
import re
import sqlite3
import time
import urllib.error
import urllib.request

from build_nutrition_db import CACHE, DATA, OUTPUT, fingerprint, load_json

MODEL = "subq-savant-1.4"
DEST = DATA / "usda_it.jsonl"
REVIEW = CACHE / "usda_review.jsonl"

PROMPT = """Traduci direttamente i nomi di alimenti USDA in italiano naturale. Una traduzione per ID.
Conserva ogni dettaglio (cottura, parte, stato, sale, zuccheri, grassi, numeri esatti, categoria USDA, marchi).
Non aggiungere nulla. Nessun testo extra. Traduci subito, senza analisi estesa."""
REVISOR = """Sei il revisore italiano di un catalogo alimentare. Per ogni ID ricevi [originale USDA, bozza].
Ritraduci correggendo errori, omissioni, falsi amici, anglicismi inutili e sinonimi imprecisi.
Usa esattamente le categorie Choice, Prime e Select. Mantieni i numeri, incluse le frazioni, in cifre.
Usa «sola parte magra» per lean only. Mantieni ? solo se non puoi tradurre fedelmente. """ + PROMPT


def issues(original: str, name: str) -> list[str]:
    reasons = []
    for pattern, expected in [
        (r"\braw\b", r"\bcrud[aoei]\b"),
        (r"\bcooked\b", r"cott[aoei]|less[aoei]|bollit|arrost|brasat|stufat|grigliat|forno|fritt|vapore|piastra|saltat"),
        (r"\bcanned\b", r"scatol|conserv|lattin|barattol"),
        (r"\bboiled\b", r"bollit|less|bollor|ebollizione|bollitur"),
        (r"\bdried\b", r"essiccat|secc|disidrat|asciugat|liofilizzat"),
        (r"\bdrained\b", r"scolat|sgocciolat"),
        (r"\bwithout (added )?salt\b|\bunsalted\b", r"senza sale|non salat|senza aggiunta di sale"),
        (r"\bunsweetened\b", r"senza zuccher|non dolcificat|non zuccherat|senza dolcificanti"),
        (r"\bfrozen\b", r"surgelat|congelat|gelat"),
    ]:
        if re.search(pattern, original, re.I) and not re.search(expected, name, re.I):
            reasons.append(pattern)
    # Similar USDA cuts often differ in only one grade, fraction or fat percentage.
    def numbers(text: str) -> list[str]:
        return sorted(re.findall(r"\d+(?:[./]\d+)?", text.replace(",", ".")))

    if numbers(original) != numbers(name) or original.count("%") != name.count("%"):
        reasons.append("numbers")
    if re.match(r"beef\b", original, re.I):
        for grade in ("select", "choice", "prime"):
            if (grade in original.lower()) != (grade in name.lower()):
                reasons.append("grade")
                break
    for pattern, expected in [
        (r"\bwith salt\b", r"con sale|con aggiunta di sale|salat[aoie]"),
        (r"\bboneless\b", r"disossat|senz[’'a ]+oss|disoss|privo di oss"),
        (r"\bbone.in\b", r"con (?:l['’])?oss"),
        (r"\blean only\b", r"sol[oa]|solo magr|esclusivamente"),
        (r"\blean and fat\b", r"magr\w* e (?:parte )?grass|magr\w* e (?:il )?grass|magr\w* \+ grass"),
        (r"\bbraised\b", r"brasat|stufat"),
        (r"\bgrilled\b", r"grigli|piastra|ferri"),
        (r"\broasted\b", r"arrost|forno|tostat"),
        (r"\bskinless\b", r"senza pelle|pellat|priv[aoei] di pelle"),
    ]:
        if re.search(pattern, original, re.I) and not re.search(expected, name, re.I):
            reasons.append(pattern)
    if (re.search(r"\braw\b", original, re.I) and not re.search(r"\bcooked\b", original, re.I)
            and re.search(r"\bcott[aoei]\b", name, re.I)):
        reasons.append("conflicting states")
    if re.search(r"\bwith salt\b", original, re.I) and re.search(r"senza (?:aggiunta di )?sale|non salat", name, re.I):
        reasons.append("conflicting salt")
    if name.startswith("?") or not name or len(name) > 350:
        reasons.append("uncertain")
    return reasons


def request(batch: dict, review: bool) -> dict:
    schema = {"type": "object", "properties": {k: {"type": "string"} for k in batch},
              "required": list(batch), "additionalProperties": False}
    body = {"model": MODEL, "reasoning_effort": "low", "max_tokens": 16384,
            "messages": [{"role": "system", "content": REVISOR if review else PROMPT},
                         {"role": "user", "content": json.dumps(batch, ensure_ascii=False)}],
            "response_format": {"type": "json_schema", "json_schema": {
                "name": "ItalianFoods", "strict": True, "schema": schema}}}
    req = urllib.request.Request("https://api.subq.ai/v1/chat/completions", json.dumps(body).encode(),
                                 {"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["SUBQ_API_KEY"]})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=420) as response:
                result = json.load(response)
            if result["choices"][0]["finish_reason"] == "length" and len(batch) > 1:
                keys = list(batch)
                half = len(keys) // 2
                return {k: v for group in (keys[:half], keys[half:])
                        for k, v in request({i: batch[i] for i in group}, review).items()}
            rows = json.loads(result["choices"][0]["message"]["content"])
            if (isinstance(rows, dict) and rows.keys() == batch.keys()
                    and all(isinstance(v, str) for v in rows.values()) and any(v.strip() for v in rows.values())):
                return rows
        except urllib.error.HTTPError as error:
            if error.code not in (408, 429) and error.code < 500:
                raise RuntimeError(f"SubQ HTTP {error.code}") from None
        except (ValueError, KeyError, TimeoutError, urllib.error.URLError):
            pass
        time.sleep(2**attempt + random.random())
    raise RuntimeError("SubQ unavailable or incomplete batch, rerun to resume")


def read(path: Path) -> dict:
    if not path.exists():
        return {}
    rows = [json.loads(line) for line in path.read_text().splitlines()]
    result = {str(r["fdc_id"]): r for r in rows}
    if len(result) != len(rows):
        raise ValueError(f"Duplicate IDs in {path}")
    return result


def write(path: Path, records: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    with tmp.open("w", encoding="utf-8") as out:
        for key in sorted(records, key=int):
            print(json.dumps(records[key], ensure_ascii=False, separators=(",", ":")), file=out)
    tmp.replace(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db", type=Path, default=OUTPUT)
    parser.add_argument("--limit", type=int, default=100)
    parser.add_argument("--batch", type=int, default=30)
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--review", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if min(args.limit, args.batch, args.workers) < 1:
        parser.error("limit, batch and workers must be positive")
    manual = {str(r["fdc_id"]) for r in load_json("usda_italian_names.json")["names"]}
    with sqlite3.connect(f"file:{args.db}?mode=ro", uri=True) as db:
        source = {key[5:]: name for key, name in db.execute(
            "SELECT id,name_en FROM foods WHERE source='USDA' ORDER BY category,name_en,id") if key[5:] not in manual}
    accepted, review = read(DEST), read(REVIEW)
    for records in (accepted, review):
        for k, row in list(records.items()):
            if k not in source or row["hash"] != fingerprint(source[k]):
                if args.check and records is accepted:
                    raise SystemExit(f"Stale translation {k}")
                del records[k]
    pending = [k for k in source if k not in accepted and (k in review) == args.review]
    print(f"Accepted {len(accepted)}, flagged {len(review)}, pending {len(pending)}", flush=True)
    if args.check:
        if set(accepted) & set(review):
            raise SystemExit("Translations present in both accepted and flagged files")
        for k, row in accepted.items():
            if reasons := issues(source[k], row["name_it"]):
                raise SystemExit(f"Review {k}: {reasons}")
        return
    if not pending:
        write(DEST, accepted)
        write(REVIEW, review)
        return
    if not os.environ.get("SUBQ_API_KEY"):
        raise SystemExit("Set SUBQ_API_KEY")
    if args.limit < len(pending):
        pending = [pending[i * len(pending) // args.limit] for i in range(args.limit)]
    jobs = []
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for i in range(0, len(pending), args.batch):
            batch = {k: [source[k], review[k]["name_it"]] if args.review else source[k] for k in pending[i:i+args.batch]}
            jobs.append(pool.submit(request, batch, args.review))
        for i, job in enumerate(as_completed(jobs), 1):
            try:
                result = job.result()
            except Exception:
                for other in jobs:
                    other.cancel()
                raise
            for k, text in result.items():
                name, *aliases = [" ".join(s.split()) for s in text.split("|")]
                aliases = list(dict.fromkeys(a for a in aliases if a and a.lower() != name.lower() and len(a) < 70))[:2]
                row = {"fdc_id": int(k), "hash": fingerprint(source[k]), "name_it": name}
                if aliases:
                    row["aliases"] = aliases
                if reasons := issues(source[k], name):
                    review[k] = dict(row, issues=reasons)
                else:
                    accepted[k] = row
                    review.pop(k, None)
            write(DEST, accepted)
            write(REVIEW, review)
            print(f"{i}/{len(jobs)} accepted {len(accepted)}, flagged {len(review)}", flush=True)


if __name__ == "__main__":
    main()
