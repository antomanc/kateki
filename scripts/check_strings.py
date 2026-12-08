#!/usr/bin/env python3
"""Checks the six strings.xml files agree, without Gradle (the same checks as StringsParityTest).

Every translatable <string> and <plurals> in values/ must exist in each translation, with the same
format arguments (%s, %d, %.1f, %1$s, %2$,d, ...; an escaped %% is text). A plural is compared form
by form: each quantity against the English one of that quantity, and a quantity English lacks
(French `many`, say) against English `other`. Exits 1 and lists each problem otherwise.

    python3 scripts/check_strings.py
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res"
ENGLISH = "values"
TRANSLATIONS = ["values-it", "values-es", "values-fr", "values-de", "values-pt-rBR"]
# java.util.Formatter: %[index$][flags][width][.precision]conversion, and %% for a literal percent.
# The space flag is left out: in prose, "70% of" and "0.5 % a week" are percents, not arguments.
FORMAT_ARG = re.compile(r"%(?:\d+\$)?[-#+0,(<]*\d*(?:\.\d+)?(?:[tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaAn%])")


def load(directory: str) -> dict[str, dict[str, str]]:
    """Translatable entries as `tag/name` -> their texts: a string's under "", a plural's by quantity."""
    root = ET.parse(RES / directory / "strings.xml").getroot()
    entries = {}
    for element in root:
        if element.get("translatable") == "false":
            continue
        key = f"{element.tag}/{element.get('name')}"
        if element.tag == "plurals":
            entries[key] = {item.get("quantity"): "".join(item.itertext()) for item in element}
        else:
            entries[key] = {"": "".join(element.itertext())}
    return entries


def format_args(text: str) -> list[str]:
    """The format arguments in [text], each once, sorted; %% and %n are not arguments."""
    return sorted({arg for arg in FORMAT_ARG.findall(text) if arg not in ("%%", "%n")})


def compare(directory: str, key: str, english: dict[str, str], translated: dict[str, str]) -> list[str]:
    problems = []
    for quantity, text in translated.items():
        reference = english.get(quantity, english.get("other"))
        if reference is None:
            problems.append(f"{directory}: {key} has quantity {quantity!r}, English has neither it nor 'other'")
            continue
        want, got = format_args(reference), format_args(text)
        if want != got:
            form = f"[{quantity}]" if quantity else ""
            problems.append(f"{directory}: {key}{form} has arguments {got}, English has {want}")
    return problems


def main() -> int:
    english = load(ENGLISH)
    problems = []
    for directory in TRANSLATIONS:
        translated = load(directory)
        problems += [f"{directory}: missing {key}" for key in sorted(english.keys() - translated.keys())]
        problems += [f"{directory}: extra {key}" for key in sorted(translated.keys() - english.keys())]
        for key in sorted(english.keys() & translated.keys()):
            problems += compare(directory, key, english[key], translated[key])
    for problem in problems:
        print(problem, file=sys.stderr)
    if problems:
        return 1
    print(f"strings: {len(english)} keys agree in {len(TRANSLATIONS) + 1} languages")
    return 0


if __name__ == "__main__":
    sys.exit(main())
