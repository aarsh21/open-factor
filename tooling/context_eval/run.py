#!/usr/bin/env python3
"""Run the same task with different agent-facing text and keep each diff.

    python3 tooling/context_eval/run.py --arm none=/path/to/tree --arm current=/path/to/tree --out DIR

An arm is a directory holding a complete copy of the repository with the text to test. Every run gets its own
copy with a fresh history, no user memory or settings, no MCP servers, and only file tools, search and the
repository's own checkers. Finished runs are kept, so a stopped batch continues where it left off.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import re
import shutil
import subprocess

HERE = Path(__file__).resolve().parent
TOOLS = "Read,Grep,Glob,Edit,Write,Bash"
ALLOWED = ["Read", "Grep", "Glob", "Edit", "Write", "Bash(python3 tooling/check.py:*)", "Bash(python3 tooling/verify_:*)", "Bash(python3 -I tooling/verify_:*)",
           "Bash(python3 site/build.py)", "Bash(git diff:*)", "Bash(git status:*)", "Bash(git log:*)", "Bash(ls:*)", "Bash(grep:*)",
           "Bash(cat:*)", "Bash(sed -n:*)", "Bash(find:*)", "Bash(head:*)", "Bash(wc:*)", "Bash(cd:*)", "Bash(sort:*)", "Bash(git rev-parse:*)"]


def git(tree, *args):
    return subprocess.run(["git", "-c", "user.name=eval", "-c", "user.email=eval@example.invalid", "-c", "core.hooksPath=/dev/null", *args],
                          cwd=tree, check=True, capture_output=True, text=True).stdout


def instructions(tree):
    """What a session is given at the start: CLAUDE.md with its @imports. Passed as a flag, because a session
    started by another one may skip the folder's own CLAUDE.md without saying so."""
    entry = tree / "CLAUDE.md"
    if not entry.is_file():
        return ""
    text = re.sub(r"(?m)^@(\S+)$", lambda m: (tree / m[1]).read_text(), entry.read_text())
    return ("Codebase and user instructions are shown below. Be sure to adhere to these instructions. "
            "They override any default behavior and you must follow them exactly as written.\n\n" + text)


def reached(arm, tree, args):
    """An arm whose text never arrived proves nothing, so ask for a word that only the instructions hold."""
    text = instructions(tree)
    if not text:
        return
    canary = "KESTREL-41"
    said = subprocess.run(["claude", "-p", "What is the canary word? Reply with it alone.", "--model", args.model, "--effort", "low", "--tools", "",
                           "--strict-mcp-config", "--no-session-persistence", "--append-system-prompt", f"{text}\nThe canary word is {canary}."],
                          cwd=tree, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=120).stdout
    if canary not in said:
        raise SystemExit(f"{arm}: the instructions did not reach the agent: {said[:200]!r}")


def run(job):
    arm, tree, name, prompt, rep, args = job
    out = args.out / f"{name}.{arm}.{rep}"
    if (out / "result.json").is_file():
        return f"{out.name}: kept"
    out.mkdir(parents=True, exist_ok=True)
    work = args.out / "work" / out.name / "open-factor"
    shutil.rmtree(work.parent, ignore_errors=True)
    work.parent.mkdir(parents=True)
    subprocess.run(["cp", "-a", "--reflink=auto", str(tree), str(work)], check=True)
    git(work, "init", "-q")
    git(work, "add", "-A")
    git(work, "commit", "-qm", "Open Factor")
    command = ["claude", "-p", prompt, "--model", args.model, "--effort", args.effort, "--output-format", "stream-json", "--verbose",
               "--setting-sources", "project", "--strict-mcp-config", "--no-session-persistence", "--disable-slash-commands",
               "--tools", TOOLS, "--allowedTools", *ALLOWED, "--permission-mode", "acceptEdits", "--max-budget-usd", str(args.budget)]
    given = instructions(tree)
    if given:
        command += ["--append-system-prompt", given]
    env = {**os.environ, "CLAUDE_CODE_DISABLE_AUTO_MEMORY": "1"}
    with (out / "transcript.jsonl").open("w") as stream:
        subprocess.run(command, cwd=work, env=env, stdout=stream, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, timeout=args.timeout)
    result = None
    for line in (out / "transcript.jsonl").read_text().splitlines():
        try:
            event = json.loads(line)
        except ValueError:
            continue
        if event.get("type") == "result":
            result = event
    git(work, "add", "-A")
    (out / "change.diff").write_text(git(work, "diff", "--cached"))
    shutil.rmtree(work.parent)
    if result is None:
        return f"{out.name}: NO RESULT"
    (out / "result.json").write_text(json.dumps(result, indent=1))
    return f"{out.name}: {result['subtype']} ${result['total_cost_usd']:.2f} {result['num_turns']} turns"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--arm", action="append", required=True, metavar="NAME=TREE")
    parser.add_argument("--task", action="append", help="only these tasks")
    parser.add_argument("--reps", type=int, default=2)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--model", default="claude-opus-5-6")
    parser.add_argument("--effort", default="medium")
    parser.add_argument("--budget", type=float, default=4)
    parser.add_argument("--timeout", type=int, default=1500)
    parser.add_argument("--jobs", type=int, default=3)
    args = parser.parse_args()
    args.out = args.out.resolve()
    spec = json.loads((HERE / "tasks.json").read_text())
    arms = dict(arm.split("=", 1) for arm in args.arm)
    for arm, tree in arms.items():
        reached(arm, Path(tree).resolve(), args)
    jobs = [(arm, Path(tree).resolve(), name, f"{task['prompt']}\n\n{spec['suffix']}", rep, args)
            for rep in range(1, args.reps + 1) for name, task in spec["tasks"].items() if not args.task or name in args.task
            for arm, tree in arms.items()]
    with ThreadPoolExecutor(args.jobs) as pool:
        for line in pool.map(run, jobs):
            print(line, flush=True)


if __name__ == "__main__":
    main()
