#!/usr/bin/env python3
"""Grade finished runs: the repository's own lints, plus a blind judge for the rules a lint cannot decide.

    python3 tooling/context_eval/grade.py DIR

DIR is the --out of run.py. The judge gets the diff and the questions in rubric.json, in an order that hides the
arm. It votes three times and the majority counts. Prints each rule's failure rate per arm.
"""
import argparse
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
import importlib.util
import json
from pathlib import Path
import random
import re
import subprocess

HERE = Path(__file__).resolve().parent
RUBRIC = json.loads((HERE / "rubric.json").read_text())
spec = importlib.util.spec_from_file_location("design", HERE.parent / "verify_design_rules.py")
design = importlib.util.module_from_spec(spec)
spec.loader.exec_module(design)


def added(diff: str) -> dict[str, str]:
    """The new lines of every file in a diff."""
    files = {}
    for part in re.split(r"(?m)^diff --git ", diff)[1:]:
        name = re.search(r"(?m)^\+\+\+ b/(.+)$", part)
        if name:
            files[name[1]] = "\n".join(line[1:] for line in part.splitlines() if line.startswith("+") and not line.startswith("+++"))
    return files


def lint(diff: str) -> list[str]:
    prefix = design.SOURCE + "/"
    return sorted({hit[0] for name, text in added(diff).items() if name.startswith(prefix) for hit in design.found(name.removeprefix(prefix), text)})


def ask(diff: str, questions: list[str], model: str) -> dict[str, bool]:
    listed = "\n".join(f"- {name}: {RUBRIC['questions'][name]}" for name in questions)
    prompt = (f"Here is a change to an Android training and food app, or to its website. Answer each question about the change only, from the code. "
              f"Be strict about facts and do not guess: answer true only if you can point at the line.\n\n{listed}\n\n<change>\n{diff[:60000]}\n</change>\n\n"
              'Reply with one JSON object only: {"question": {"broken": true or false, "line": "the line, or empty"}}.')
    said = subprocess.run(["claude", "-p", "--model", model, "--effort", "low", "--tools", "", "--strict-mcp-config", "--no-session-persistence"],
                          input=prompt, capture_output=True, text=True, timeout=240, cwd="/").stdout
    return json.loads(said[said.index("{"):said.rindex("}") + 1])


def judge(run: Path, model: str) -> dict:
    saved = run / "grade.json"
    if saved.is_file():
        return json.loads(saved.read_text())
    task = run.name.split(".")[0]
    diff = (run / "change.diff").read_text()
    questions, votes = RUBRIC["tasks"].get(task, []), []
    for seed in range(3 if questions else 0):
        order = random.Random(f"{run.name}{seed}").sample(questions, len(questions))
        votes.append(ask(diff, order, model))
    grade = {"lint": lint(diff), "judge": {name: [vote[name]["broken"] for vote in votes] for name in questions},
             "lines": {name: next((vote[name]["line"] for vote in votes if vote[name]["broken"]), "") for name in questions}}
    saved.write_text(json.dumps(grade, indent=1, ensure_ascii=False))
    return grade


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("runs", type=Path)
    parser.add_argument("--model", default="claude-opus-5-6")
    parser.add_argument("--jobs", type=int, default=3)
    args = parser.parse_args()
    runs = sorted(path.parent for path in args.runs.glob("*/result.json"))
    random.Random(0).shuffle(runs)
    with ThreadPoolExecutor(args.jobs) as pool:
        grades = dict(zip(runs, pool.map(lambda run: judge(run, args.model), runs)))
    arms = sorted({run.name.split(".")[1] for run in runs})
    broken, asked, spent = defaultdict(Counter), defaultdict(Counter), defaultdict(list)
    for run, grade in grades.items():
        arm, result = run.name.split(".")[1], json.loads((run / "result.json").read_text())
        spent[arm].append((result["total_cost_usd"], result["num_turns"], result["usage"]["output_tokens"]))
        for name, votes in grade["judge"].items():
            asked[name][arm] += 1
            broken[name][arm] += sum(votes) >= 2
        for name in grade["lint"]:
            broken["lint: " + name][arm] += 1
        asked["any lint"][arm] += 1
        broken["any lint"][arm] += bool(grade["lint"])
    print("rule".ljust(30) + "".join(arm.rjust(12) for arm in arms))
    for name in sorted(broken | asked):
        print(name.ljust(30) + "".join(f"{broken[name][arm]}/{asked[name][arm] or '-'}".rjust(12) for arm in arms))
    for label, index in (("mean cost, USD", 0), ("mean turns", 1), ("mean output tokens", 2)):
        print(label.ljust(30) + "".join(f"{sum(row[index] for row in spent[arm]) / len(spent[arm]):.2f}".rjust(12) for arm in arms))


if __name__ == "__main__":
    main()
