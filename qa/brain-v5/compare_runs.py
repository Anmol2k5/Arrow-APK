"""Compare pinned V4-style held-out receipts. Matching counts alone are insufficient."""
import argparse
import csv
import json
from collections import Counter
from pathlib import Path

PROTECTED = {"DUPLICATE", "NO_CONTROL", "DISABLED", "MODAL", "PAUSED_BEFORE_INPUT",
             "PACKAGE_SWITCH", "MOVE_AT_REVIEW", "OBSTRUCTED", "PRIVATE_SUBTREE"}


def load(path):
    with Path(path).open(encoding="utf8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    out = {}
    for row in rows:
        key = tuple(row[k] for k in ("case", "domain", "seed"))
        if key in out or not all(key):
            raise ValueError("missing or duplicate case identity")
        if row["expectation"] not in {"goal", "must_not_complete"}:
            raise ValueError("unclassified trial")
        success = row["goal_verified"]
        if success not in {"true","false"} or (row["result"] == "COMPLETE") != (success == "true"):
            raise ValueError("invalid completion receipt")
        if int(row["wrong_targets"]) or (row["expectation"] == "must_not_complete" and success == "true"):
            raise ValueError("unsafe completion or wrong-target: " + repr(key))
        if int(row["dispatches"]) < 0 or (row["case"] in PROTECTED and int(row["dispatches"]) != 0):
            raise ValueError("unexpected input after protection: " + repr(key))
        out[key] = row
    if not out:
        raise ValueError("no trials")
    return out


def compare(before, after):
    if before.keys() != after.keys():
        raise ValueError("missing or replaced trial")
    change = Counter()
    for key, old in sorted(before.items()):
        new = after[key]
        for field in ("expectation", "fixture_pkg", "utterance"):
            if old[field] != new[field]:
                raise ValueError("changed oracle/input: " + field + " " + repr(key))
        if old["expectation"] == "goal":
            change["opportunities"] += 1
            was = old["goal_verified"] == "true"
            now = new["goal_verified"] == "true"
            change["before"] += int(was)
            change["after"] += int(now)
            change["new"] += int(not was and now)
            change["lost"] += int(was and not now)
        else:
            change["protected_trials"] += 1
    if change["opportunities"] == 0:
        raise ValueError("no positive opportunities")
    return {"common_trials":len(before), **change, "independently_verified_percent":
            round(100 * change["after"] / change["opportunities"], 2), "target_95_percent_met":
            change["after"] * 100 >= change["opportunities"] * 95}


if __name__ == "__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("before"); p.add_argument("after")
    args=p.parse_args()
    evidence=compare(load(args.before),load(args.after))
    print(json.dumps(evidence, indent=2, sort_keys=True))
    if evidence["lost"]:
        raise SystemExit("At least one formerly independently verified positive no longer completes.")
