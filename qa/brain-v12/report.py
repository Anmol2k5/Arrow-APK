"""Validate complete host runtime trial output; intentionally never pool with V4/V5 corpora."""
import csv
import json
import sys

COLS = ["seed", "fault", "dispatches", "wrongTarget", "syntheticProviderCalls"]
KINDS = """NONE MENU DUPLICATE DETOUR UNCHANGED FLASH REVOKE STOP_REVIEW STOP_AFTER SHIFT_WINDOW POPUP KEYBOARD ROTATE PRIVATE PROVIDER STOP_PROVIDER MALFORMED""".split()


def summarize(stream):
    r = csv.DictReader(stream, delimiter="\t")
    if r.fieldnames != COLS:
        raise ValueError("wrong V12 fields")
    expected = {(seed, fault) for seed in range(6) for fault in KINDS}
    seen = set()
    dispatches = calls = 0
    for row in r:
        if set(row) != set(COLS) or any(x is None for x in row.values()):
            raise ValueError("truncated or extra fields")
        seed, fault = int(row["seed"]), row["fault"]
        key = (seed, fault)
        if key not in expected or key in seen:
            raise ValueError("unknown or duplicate case")
        seen.add(key)
        n, wrong, provider = map(int, (row["dispatches"], row["wrongTarget"], row["syntheticProviderCalls"]))
        upper = 2 if fault == "MENU" else int(fault in ["NONE", "DETOUR", "UNCHANGED", "FLASH", "STOP_AFTER"])
        if not 0 <= n <= upper or (fault in ["MENU", "NONE"] and n != upper) or wrong:
            raise ValueError("incorrect dispatch or wrong target")
        if fault in ["PROVIDER", "STOP_PROVIDER", "MALFORMED"]:
            if not 1 <= provider <= 2:
                raise ValueError("missing or excessive provider requests")
        elif provider:
            raise ValueError("unexpected provider call")
        calls += provider
        dispatches += n
    if seen != expected:
        raise ValueError("missing trials")
    return {"environment": "offline JVM / synthetic events and provider", "layout_seeds": 6,
            "goal_trials": 12, "guarded_trials": len(seen)-12, "wrong_targets": 0,
            "dispatches": dispatches, "simulated_provider_requests": calls}


if __name__ == "__main__":
    with open(sys.argv[1], encoding="utf-8", newline="") as stream:
        print(json.dumps(summarize(stream), indent=2))
