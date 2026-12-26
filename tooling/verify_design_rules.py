#!/usr/bin/env python3
"""The design rules a machine can check, for the app's Kotlin and the words it shows.

    python3 tooling/verify_design_rules.py            check
    python3 tooling/verify_design_rules.py --lower    record fixes, so they cannot come back

What was there before a rule is counted per file in design_baseline.json. Those counts only go down.
"""
import argparse
from collections import Counter
import json
from pathlib import Path
import re
from typing import NamedTuple

SOURCE = "openfactor/app/src/main/java/org/openfactor/app"
BASELINE = Path(__file__).with_name("design_baseline.json")


class Rule(NamedTuple):
    pattern: str
    instead: str
    words: bool = False
    only: str = ""
    allowed: str = r"(?!)"


# A company's name and the machinery belong on the page where it is connected, never where food is logged.
CONNECTING = r"features/assist/(?:ConnectAi|ConnectAiPage|ProviderPlane|AiClient|AiVault)\.kt"
RULES = {
    "template-without-sets": Rule(r"\bsaveRoutine\s*\([^,]+,\s*\w+\.exercises\.map\b", "Use Workout.asTemplate() to keep set counts without weights"),
    "boxed-control": Rule(r"\b(?:Card|ElevatedCard|OutlinedCard|OutlinedButton|OutlinedIconButton|OutlinedTextField|ElevatedButton|FilledTonalButton|"
                          r"SegmentedButton|SingleChoiceSegmentedButtonRow|MultiChoiceSegmentedButtonRow|FilterChip|AssistChip|InputChip|SuggestionChip)\s*[({]",
                          "Put content on the page. Use PrimaryAction, QuietAction, ChoiceChip, SegmentedChoice or InputField", allowed=r"features/ui/Fields\.kt"),
    "boxed-set": Rule(r"\b(?:InputField|TextField|BasicTextField|Checkbox)\s*\(", "A set is one row of bare numbers, logged or corrected: SetCell for each, and a tick",
                      only=r"features/workout/(?:edit/|session/Set)"),
    "outline": Rule(r"(?<!\w)border\s*\(|\bBorderStroke\s*\(", "Group with type size, space or one Rule(), without an outline"),
    "hex-colour": Rule(r"\bColor\s*\(\s*0x|\bColor\.(?:Red|Green|Blue|Yellow|Cyan|Magenta|Gray|DarkGray|LightGray)\b",
                       "Take the colour from OF or OF.palette", allowed=r"Palette\.kt"),
    "raw-duration": Rule(r"\btween(?:<\w+>)?\s*\(\s*(?:durationMillis\s*=\s*)?[1-9]", "Use a duration from AppMotion", allowed=r"AppMotion\.kt"),
    "raw-vibration": Rule(r"\bVibrator\b|\bVibrationEffect\b|\bperformHapticFeedback\s*\(", "Play a Touch through LocalFeel, after the save succeeds",
                          allowed=r"features/ui/Feel\.kt"),
    "capitals": Rule(r"(?<!\bit)\.(?:uppercase|toUpperCase)\s*\(", "Write in sentence case"),
    "food-without-undo": Rule(r"\b(?:logFood|deleteFoodEntries|deleteOwnFood|deleteSavedMeal)\s*\(", "Go through FoodActions: it vibrates after the save and offers Undo",
                              allowed=r"features/nutrition/FoodActions\.kt|navigation/AppNavigator\.kt|navigation/AppRootRoute\.kt|navigation/AppShellOverlays\.kt"),
    "loud-message": Rule(r"\bToast\s*\.\s*makeText\s*\(|(?<!\w)Snackbar\s*\(", "Say it through the shell's snackbar: UndoSnackbar is as wide as its words and shrinks to Undo"),
    "numeric-date": Rule(r"^(?=.*[dMy])[dMyuHhmsaE:.,/ -]*(?<!M)M{1,2}(?!M)[/.-][dMyuHhmsaE:.,/ -]*$|^(?=.*M)[dyu]{1,4}[/.-]M{1,2}(?!M).*$",
                         "Speak dates: dayTitle(today), or a pattern with MMM", words=True),
    "praise-or-scolding": Rule(r"(?i)\bstreaks?\b|\bcongrat\w*|\b(?:great|good|nice|amazing|awesome) (?:job|work|going)\b|\bwell done\b|\bawesome\b|\bkeep it up\b|"
                               r"\bcrush(?:ed|ing)? it\b|\boops\b|\byou failed\b|\w!\s*$", "State the fact", words=True),
    "machinery-words": Rule(r"\b(?:API|LLM|HTTP|JSON|SDK)\b|(?i:\b(?:provider|model|token|endpoint|server|time(?:d )?out|OpenAI|Anthropic|Gemini|OpenRouter|ChatGPT|Claude)\b)",
                            "Say it for someone who has never heard of a model, an API or a provider", words=True,
                            only=r"features/(?:nutrition|assist|onboarding)/", allowed=CONNECTING),
}


def split(source: str) -> tuple[str, list[tuple[int, str]]]:
    """Code with comments and literals blanked (line numbers kept), and every string as (line, text).

    Code inside a template is code. In the text it becomes {}.
    """
    code, strings = [], []
    index, line, size = 0, 1, len(source)

    def blank(text):
        code.append("".join("\n" if char == "\n" else " " for char in text))

    def scan(until_brace):
        nonlocal index, line
        depth = 0
        while index < size:
            char = source[index]
            if source.startswith("//", index):
                end = source.find("\n", index)
                end = size if end < 0 else end
                blank(source[index:end])
                index = end
            elif source.startswith("/*", index):
                end = source.find("*/", index)
                end = size if end < 0 else end + 2
                blank(source[index:end])
                line += source.count("\n", index, end)
                index = end
            elif char == '"':
                string()
            elif char == "'":
                end = index + 1
                while end < size and source[end] not in "'\n":
                    end += 2 if source[end] == "\\" else 1
                blank(source[index:end + 1])
                index = end + 1
            else:
                if char == "{":
                    depth += 1
                elif char == "}":
                    if until_brace and depth == 0:
                        return
                    depth -= 1
                elif char == "\n":
                    line += 1
                code.append(char)
                index += 1

    def string():
        nonlocal index, line
        raw = source.startswith('"""', index)
        quote = '"""' if raw else '"'
        start, text = line, []
        blank(quote)
        index += len(quote)
        while index < size and not source.startswith(quote, index):
            if source.startswith("${", index):
                blank("${")
                index += 2
                scan(True)
                blank("}")
                index += 1
                text.append("{}")
                continue
            step = 2 if source[index] == "\\" and not raw else 1
            piece = source[index:index + step]
            text.append(" " if piece == "\\n" else piece)
            line += piece.count("\n")
            blank(piece)
            index += step
        blank(quote)
        index += len(quote)
        strings.append((start, "".join(text)))

    scan(False)
    return "".join(code), sorted(strings)


def found(relative: str, text: str) -> list[tuple[str, int, str]]:
    code, strings = split(text)
    lines = list(enumerate(code.splitlines(), 1))
    result = []
    for name, rule in RULES.items():
        if re.fullmatch(rule.allowed, relative) or rule.only and not re.match(rule.only, relative):
            continue
        for line, value in strings if rule.words else lines:
            # A string without a space is a tag, a key or a route, unless it is a date pattern.
            if rule.words and name != "numeric-date" and " " not in value.strip():
                continue
            result += [(name, line, match[0].strip()) for match in re.finditer(rule.pattern, value)]
    return result


def check(files: dict[str, str], baseline: dict[str, dict[str, int]]) -> tuple[list[str], dict[str, dict[str, int]]]:
    """Problems, and the counts as they are now."""
    problems, now = [], {name: {} for name in RULES}
    for relative, text in sorted(files.items()):
        hits = found(relative, text)
        for name, count in Counter(hit[0] for hit in hits).items():
            now[name][relative] = count
            known = baseline.get(name, {}).get(relative, 0)
            if count > known:
                where = ", ".join(f"line {line} `{what}`" for rule, line, what in hits if rule == name)
                before = f" ({known} were there before)" if known else ""
                problems.append(f"{relative}: {name}{before}: {where}. {RULES[name].instead}.")
    return problems, now


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--lower", action="store_true")
    args = parser.parse_args()
    source = args.root / SOURCE
    files = {path.relative_to(source).as_posix(): path.read_text(encoding="utf8") for path in source.rglob("*.kt")}
    baseline = json.loads(BASELINE.read_text())
    problems, now = check(files, baseline)
    for problem in problems:
        print(problem)
    if problems or not files:
        return 1
    if now != {name: baseline.get(name, {}) for name in RULES}:
        if not args.lower:
            print("Some old exceptions are gone. Run with --lower so they cannot come back.")
            return 1
        BASELINE.write_text(json.dumps(now, indent=1, sort_keys=True) + "\n")
    print(f"Design rules passed: {len(files)} files, {len(RULES)} rules, {sum(sum(counts.values()) for counts in now.values())} old exceptions left")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
