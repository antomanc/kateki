#!/usr/bin/env python3
"""Checks agent instruction hygiene without Gradle (run by scripts/verify.sh).

Enforces:
1. `AGENTS.md` stays within the always-loaded byte budget (<= 7500 bytes).
2. `AGENTS.md` and `CLAUDE.md` stay model-agnostic (no hardcoded LLM model names).
3. `CLAUDE.md` delegates cleanly to `@AGENTS.md` instead of duplicating instructions.
4. Explicit repo-local file paths referenced in `AGENTS.md` exist on disk.

    python3 scripts/check_agent_docs.py
"""

from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
MAX_AGENTS_BYTES = 7500

MODEL_PATTERN = re.compile(
    r"("
    r"\b(opus|sonnet|haiku)\b"
    r"|\bgpt-[0-9]"
    r"|\bclaude-[0-9]"
    r"|\bclaude-(opus|sonnet|haiku|fable)\b"
    r"|\bgemini-[0-9]"
    r"|\bgemini-(pro|flash|ultra)\b"
    r"|\bdeepseek-[rv0-9]"
    r"|\bllama-[0-9]"
    r"|\bqwen-?[0-9]"
    r"|\bmistral-[0-9]"
    r"|\bgrok-[0-9]"
    r"|\bo[134]-(mini|preview|pro)\b"
    r")",
    re.IGNORECASE,
)

BACKTICK_TOKEN = re.compile(r"`([^`\n]+)`")
TOP_LEVEL_FILES = {"SPEC.md", "DESIGN.md", "README.md", ".editorconfig"}
PATH_EXTENSIONS = (".md", ".kt", ".kts", ".py", ".sh", ".yml", ".yaml", ".toml", ".html", ".json", ".db", ".xml")
SKIP_PREFIXES = ("filesDir/", "values")
SKIP_SUBSTRINGS = ("*", "...", "<", "{", " ", ":")


def referenced_file_paths(agents_text: str) -> list[str]:
    """Return distinct repo-local file paths cited inside backticks in AGENTS.md."""
    found: list[str] = []
    seen: set[str] = set()
    for match in BACKTICK_TOKEN.finditer(agents_text):
        token = match.group(1).strip()
        if not token or token in seen:
            continue
        is_top_level = token in TOP_LEVEL_FILES
        is_rel_file = (
            "/" in token
            and not token.startswith(SKIP_PREFIXES)
            and not any(bad in token for bad in SKIP_SUBSTRINGS)
            and token.endswith(PATH_EXTENSIONS)
        )
        if is_top_level or is_rel_file:
            seen.add(token)
            found.append(token)
    return found


def check_repo(root: Path) -> tuple[list[str], int, int]:
    """Validate AGENTS.md and CLAUDE.md under [root]; returns (problems, agents_bytes, ref_count)."""
    problems: list[str] = []
    agents_path = root / "AGENTS.md"
    claude_path = root / "CLAUDE.md"

    if not agents_path.is_file():
        return [f"missing {agents_path}"], 0, 0

    agents_bytes = agents_path.read_bytes()
    if len(agents_bytes) > MAX_AGENTS_BYTES:
        problems.append(
            f"AGENTS.md is {len(agents_bytes)} bytes (limit {MAX_AGENTS_BYTES}): move subsystem details into docs/ or SPEC.md"
        )

    agents_text = agents_bytes.decode("utf-8")
    for doc_path in (agents_path, claude_path):
        if not doc_path.is_file():
            continue
        for lineno, line in enumerate(doc_path.read_text(encoding="utf-8").splitlines(), 1):
            m = MODEL_PATTERN.search(line)
            if m:
                problems.append(
                    f"{doc_path.name}:{lineno}: hardcoded model reference {m.group(0)!r}; keep agent docs model-agnostic"
                )

    if not claude_path.is_file():
        problems.append("missing CLAUDE.md (expected '@AGENTS.md')")
    elif claude_path.read_text(encoding="utf-8").strip() != "@AGENTS.md":
        problems.append("CLAUDE.md must contain only '@AGENTS.md' so AGENTS.md stays the single source of truth")

    refs = referenced_file_paths(agents_text)
    for rel in refs:
        if not (root / rel).exists():
            problems.append(f"AGENTS.md references missing path `{rel}`")

    return problems, len(agents_bytes), len(refs)


def main() -> int:
    problems, size, ref_count = check_repo(ROOT)
    for problem in problems:
        print(problem, file=sys.stderr)
    if problems:
        return 1
    print(f"agent docs: AGENTS.md ({size}/{MAX_AGENTS_BYTES} bytes), CLAUDE.md pointer, {ref_count} path references ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
