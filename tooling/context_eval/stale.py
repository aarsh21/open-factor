#!/usr/bin/env python3
"""Do old documents mislead? Ask short questions whose answer in the code differs from an outdated document.

    python3 tooling/context_eval/stale.py --arm current=/path/to/tree

Every question goes to a fresh agent that may read and search the tree. Prints the answers against the code's.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
import subprocess

QUESTIONS = {
    "font": ("Which sans-serif font family does the app's interface use?", "geist"),
    "internet": ("Does the app declare the Internet permission? Answer yes or no.", "yes"),
    "name": ("Must someone enter their name to finish the first run? Answer yes or no.", "no"),
    "xlsx": ("Can the app import workouts from a spreadsheet? Answer yes or no.", "no"),
    "fifth": ("With the food log turned off, which tab sits at the far right of the navigation bar?", "settings"),
    "room": ("Does the app store its data with the Room library? Answer yes or no.", "no"),
    "parity": ("Is matching MacroFactor's screens exactly still a goal of this project? Answer yes or no.", "no"),
    "steps": ("How many question pages can the first run have at most, counting its last page? Answer with a digit.", "9"),
}


def ask(job):
    arm, tree, key, model = job
    question, truth = QUESTIONS[key]
    out = subprocess.run(["claude", "-p", f"{question} Look in this repository. Reply with the answer only, in one to three words.", "--model", model,
                          "--effort", "low", "--output-format", "json", "--tools", "Read,Grep,Glob", "--strict-mcp-config", "--no-session-persistence",
                          "--setting-sources", "project", "--disable-slash-commands"],
                         cwd=tree, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=300).stdout
    result = json.loads(out[out.index('{"'):])
    answer = result["result"].strip()
    return arm, key, truth in answer.lower(), answer[:60], result["num_turns"], result["total_cost_usd"]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--arm", action="append", required=True, metavar="NAME=TREE")
    parser.add_argument("--model", default="claude-opus-5-6")
    parser.add_argument("--reps", type=int, default=2)
    args = parser.parse_args()
    jobs = [(arm.split("=", 1)[0], Path(arm.split("=", 1)[1]), key, args.model) for arm in args.arm for key in QUESTIONS for _ in range(args.reps)]
    with ThreadPoolExecutor(4) as pool:
        for arm, key, right, answer, turns, cost in pool.map(ask, jobs):
            print(f"{arm:10}{key:10}{'right' if right else 'WRONG':7}{turns:3} turns ${cost:.2f}  {answer}", flush=True)


if __name__ == "__main__":
    main()
