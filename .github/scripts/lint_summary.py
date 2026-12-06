#!/usr/bin/env python3
# Shelldon SSH
# Copyright 2026 the Shelldon SSH contributors
# SPDX-License-Identifier: Apache-2.0
"""Print the findings of Android lint's XML reports so a CI log is readable without the report.

Usage: lint_summary.py <reports directory>

Prints every error and fatal finding with its location, then a count of warnings per issue id, split
into Shelldon code and upstream (ConnectBot) code, with the locations in our own files.
Also appends a short table to $GITHUB_STEP_SUMMARY when that variable is set. Always exits 0: the
lint task itself decides whether the job fails.
"""

import collections
import glob
import os
import sys
import xml.etree.ElementTree as ET


MAX_OURS = 60
MAX_UPSTREAM = 3


def first_file(issue) -> str:
    location = issue.find("location")
    return location.get("file", "") if location is not None else ""


def first_line(issue) -> str:
    location = issue.find("location")
    return location.get("line", "?") if location is not None else "?"


def is_ours(path: str) -> bool:
    """Code and resources that this project wrote, as opposed to what came with the ConnectBot fork."""
    return "/org/connectbot/shelldon/" in path or os.path.basename(path).startswith("shelldon_")


def short(path: str) -> str:
    marker = "/app/"
    return path.split(marker, 1)[1] if marker in path else path


def one_line(text) -> str:
    return " ".join((text or "").split())[:200]


def main() -> int:
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    reports = sorted(glob.glob(os.path.join(root, "lint-results-*.xml")))
    if not reports:
        print("No lint-results-*.xml found under", root)
        return 0

    summary_lines = []
    detail_lines = []
    for report in reports:
        issues = ET.parse(report).getroot().findall("issue")
        errors = [i for i in issues if i.get("severity") in ("Error", "Fatal")]
        others = [i for i in issues if i.get("severity") not in ("Error", "Fatal")]
        print(f"== {os.path.basename(report)}: {len(errors)} errors, {len(others)} other findings")
        for issue in errors:
            location = issue.find("location")
            where = ""
            if location is not None:
                where = f"{location.get('file', '?')}:{location.get('line', '?')}"
            print(f"ERROR [{issue.get('id')}] {where}\n    {issue.get('message')}")
        counts = collections.Counter(i.get("id") for i in others)
        by_id = collections.defaultdict(list)
        for issue in others:
            by_id[issue.get("id")].append(issue)
        for issue_id, count in counts.most_common():
            mine = [i for i in by_id[issue_id] if is_ours(first_file(i))]
            print(f"  warning {issue_id}: {count} (Shelldon code: {len(mine)}, upstream: {count - len(mine)})")
            # What can be acted on first: every finding in our own files, then a few upstream examples.
            for issue in mine[:MAX_OURS]:
                print(f"      ours   {short(first_file(issue))}:{first_line(issue)}  {one_line(issue.get('message'))}")
            if len(mine) > MAX_OURS:
                print(f"      ours   ... and {len(mine) - MAX_OURS} more")
            theirs = [i for i in by_id[issue_id] if not is_ours(first_file(i))]
            for issue in theirs[:MAX_UPSTREAM]:
                print(f"      theirs {short(first_file(issue))}:{first_line(issue)}  {one_line(issue.get('message'))}")
        summary_lines.append(f"| {os.path.basename(report)} | {len(errors)} | {len(others)} |")
        detail_lines.extend(
            f"| {issue_id} | {count} | {sum(1 for i in by_id[issue_id] if is_ours(first_file(i)))} |"
            for issue_id, count in counts.most_common()
        )

    target = os.environ.get("GITHUB_STEP_SUMMARY")
    if target:
        with open(target, "a", encoding="utf-8") as out:
            out.write("### Android lint\n\n| Report | Errors | Other findings |\n| --- | --- | --- |\n")
            out.write("\n".join(summary_lines) + "\n")
            out.write("\n| Issue | Findings | In Shelldon code |\n| --- | --- | --- |\n")
            out.write("\n".join(detail_lines) + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
