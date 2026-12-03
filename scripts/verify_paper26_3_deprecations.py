#!/usr/bin/env python3
"""Check *real javac output* from the Java-25 Paper 26.3 source-compile lane.

The metadata bridge dispatches to the modern keyset reader and retains the
legacy map implementation where meaningful. Both compilation lanes are
strict; no production deprecation or removal warning is accepted.
"""
from __future__ import annotations

import argparse
from collections import Counter
import json
from pathlib import Path
import re

DIAGNOSTIC = re.compile(
    r"src/main/java/(?P<path>[^\s:]+\.java):(?P<line>\d+): "
    r"warning: \[(?P<kind>deprecation|removal)\] (?P<message>.+)$"
)
KNOWN: Counter = Counter()


def verify(log: Path, report: Path | None = None) -> Counter:
    observed: Counter = Counter()
    unparsed: list[str] = []
    lines = log.read_text(encoding="utf-8").splitlines()
    for line in lines:
        match = DIAGNOSTIC.search(line)
        if match:
            key = (match["path"], match["kind"], match["message"])
            observed[key] += 1
        elif ("src/main/java/" in line and "warning:" in line
              and any(token in line.lower() for token in ("deprecation", "removal"))):
            unparsed.append(line)

    missing = KNOWN - observed
    extra = observed - KNOWN
    successful_compile = (any(line.strip() == "> Task :compileJava" for line in lines)
                          and any(line.startswith("BUILD SUCCESSFUL in ") for line in lines))
    passed = successful_compile and not missing and not extra and not unparsed
    def describe(counter: Counter) -> list[dict]:
        return [
            {"path": path, "category": category, "message": message, "count": count}
            for (path, category, message), count in sorted(counter.items())
        ]
    payload = {
        "passed": passed,
        "successful_fresh_compile": successful_compile,
        "expected_count": sum(KNOWN.values()),
        "observed_count": sum(observed.values()),
        "known": describe(KNOWN),
        "observed": describe(observed),
        "missing": describe(missing),
        "unexpected": describe(extra),
        "unparsed": unparsed,
    }
    if report is not None:
        report.parent.mkdir(parents=True, exist_ok=True)
        report.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    if not passed:
        raise AssertionError(
            "Paper 26.3 compiler deprecation contract failed; inspect actual javac output "
            f"(missing={sum(missing.values())}, unexpected={sum(extra.values())}, "
            f"unparsed={len(unparsed)}, fresh_compile={successful_compile}). "
            "Do not suppress or discard historical metadata."
        )
    print(f"Paper 26.3 source-compile deprecations: {sum(observed.values())} expected, "
          "zero unreviewed compiler diagnostics.")
    return observed


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("log", type=Path, help="Actual 26.3 javac compilation output")
    parser.add_argument("--report", type=Path, default=None)
    args = parser.parse_args()
    verify(args.log, args.report)


if __name__ == "__main__":
    main()
