#!/usr/bin/env python3
"""Publish allowlisted build evidence, not arbitrary Gradle or exception text."""
import json
import re
import sys
from pathlib import Path


def diagnose(lines):
    task = None
    attempts = set()
    reason = "unclassified"
    evidence = {}
    for line in lines:
        if len(line) > 16384:  # No need to ingest enormous provider/tool payload lines.
            continue
        if not task:
            match = re.search(r"Execution failed for task '(:[A-Za-z0-9_:-]{1,180})'\.", line)
            if match:
                task = match[1]
        task_line = re.match(r"\s*> Task (:[A-Za-z0-9_:-]{1,180}) FAILED\s*$", line)
        if task_line:
            attempts.add(task_line[1])
        if reason == "kotlin_metadata":
            continue
        mismatch = re.search(
            r"binary version of its metadata is ([0-9]{1,2}\.[0-9]{1,2}\.[0-9]{1,2}), "
            r"expected version is ([0-9]{1,2}\.[0-9]{1,2}\.[0-9]{1,2})", line)
        if mismatch:
            reason = "kotlin_metadata"
            evidence = {"library_metadata": mismatch[1], "compiler_expected": mismatch[2]}
        elif reason == "unclassified":
            for label, marker in [
                ("manifest_merge", "Manifest merger failed"), ("duplicate_class", "Duplicate class "),
                ("duplicate_jni", "files found with path 'lib/"),
                ("java_heap", "java.lang.OutOfMemoryError"), ("missing_dependency", "Could not resolve "),
                ("native_link", "ld.lld: error:"), ("kotlin_compile", "e: file:"),
                ("java_compile", ".java:")]:
                if marker in line and (label != "java_compile" or "error:" in line):
                    reason = label
                    break
    return {"task": task or (next(iter(attempts)) if len(attempts) == 1 else None), "category": reason, **evidence}


def main():
    source, output = map(Path, sys.argv[1:3])
    if source.is_file():
        with source.open(errors="replace") as handle:
            info = diagnose(handle)
    else:
        info = {"task": None, "category": "no_gradle_log"}
    output.write_text(json.dumps(info, indent=2) + "\n")
    message = f"{info['task'] or 'Build step'}: {info['category']}"
    if info['category'] == 'kotlin_metadata':
        message += f" (library metadata {info['library_metadata']}, compiler expects {info['compiler_expected']})"
    print("::error title=Android build diagnosis::" + message + ". See the job's Gradle report.")


if __name__ == "__main__":
    main()
