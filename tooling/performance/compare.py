#!/usr/bin/env python3
"""Compares two sets of results from measure.py as a Markdown table.

  python3 tooling/performance/compare.py --before b1.json b2.json --after a1.json a2.json

Take turns between the two builds when measuring and name every pass here: a computer that slows down for a while then
touches both sides. A change counts only when the middle halves of the runs don't overlap and it is at least a twentieth;
anything else says "same".
"""
import argparse
import json
from pathlib import Path
import statistics


def pool(files):
    """Every run of every pass, by measurement."""
    runs = {}
    for file in files:
        for name, values in json.loads(Path(file).read_text()).items():
            runs.setdefault(name, []).extend(values)
    return runs


def middle(values):
    """The quartiles, which one slow run cannot move far."""
    if len(values) < 2:
        return values[0], values[0]
    low, _, high = statistics.quantiles(values, n=4, method='inclusive')
    return low, high


def verdict(before, after, words=('faster', 'slower')):
    old, new = statistics.median(before), statistics.median(after)
    (old_low, old_high), (new_low, new_high) = middle(before), middle(after)
    if new_low <= old_high and old_low <= new_high or abs(new - old) < .05 * max(old, new):
        return 'same'
    if not words or min(old, new) <= 0:
        return f'{new - old:+.1f}'
    return f'{old / new:.1f}× {words[0]}' if new < old else f'{new / old:.1f}× {words[1]}'


def shown(values):
    return f'{statistics.median(values):,.1f} ({min(values):,.1f}–{max(values):,.1f})'


def words(name):
    # How late frames were can end near zero, where "30 times faster" would only be a small number divided by a tiny one.
    return None if name.endswith('LateMs') else ('less', 'more') if name.endswith(('Kb', 'Count')) else ('faster', 'slower')


def table(before, after, wanted=''):
    rows = ['| Measurement | Before | After | Change |', '| --- | ---: | ---: | --- |']
    rows += [f'| {name} | {shown(before[name])} | {shown(after[name])} | '
             f'{verdict(before[name], after[name], words(name))} |'
             for name in before if name in after and wanted in name]
    return '\n'.join(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--before', nargs='+', required=True)
    parser.add_argument('--after', nargs='+', required=True)
    parser.add_argument('--only', default='', help='Only measurements with this in their name')
    args = parser.parse_args()
    print(table(pool(args.before), pool(args.after), args.only))


if __name__ == '__main__':
    main()
