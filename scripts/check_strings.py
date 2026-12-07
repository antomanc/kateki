#!/usr/bin/env python3
"""Checks the six strings.xml files agree, without Gradle (the same checks as StringsParityTest).

Every translatable <string> and <plurals> in values/ must exist in each translation, with the same
format arguments (%s, %d, %1$s, ...). Exits 1 and lists each problem otherwise.

    python3 scripts/check_strings.py
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res"
ENGLISH = "values"
TRANSLATIONS = ["values-it", "values-es", "values-fr", "values-de", "values-pt-rBR"]
FORMAT_ARG = re.compile(r"%(\d+\$)?[sd]")


def load(directory: str) -> dict[str, str]:
    """Translatable entries as `tag/name` -> their whole text (a plural's items joined)."""
    root = ET.parse(RES / directory / "strings.xml").getroot()
    return {
        f"{element.tag}/{element.get('name')}": "".join(element.itertext())
        for element in root
        if element.get("translatable") != "false"
    }


def format_args(text: str) -> list[str]:
    # A language with more plural quantities (French adds `many`) repeats the arguments.
    return sorted({match.group(0) for match in FORMAT_ARG.finditer(text)})


def main() -> int:
    english = load(ENGLISH)
    problems = []
    for directory in TRANSLATIONS:
        translated = load(directory)
        problems += [f"{directory}: missing {key}" for key in sorted(english.keys() - translated.keys())]
        problems += [f"{directory}: extra {key}" for key in sorted(translated.keys() - english.keys())]
        for key in sorted(english.keys() & translated.keys()):
            want, got = format_args(english[key]), format_args(translated[key])
            if want != got:
                problems.append(f"{directory}: {key} has arguments {got}, English has {want}")
    for problem in problems:
        print(problem, file=sys.stderr)
    if problems:
        return 1
    print(f"strings: {len(english)} keys agree in {len(TRANSLATIONS) + 1} languages")
    return 0


if __name__ == "__main__":
    sys.exit(main())
