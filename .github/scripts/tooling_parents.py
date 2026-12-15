#!/usr/bin/env python3
# Shelldon SSH
# Copyright 2026 the Shelldon SSH contributors
# SPDX-License-Identifier: Apache-2.0
"""Says which build tool brings in each library that OSV-Scanner flagged in the build tooling.

    tooling_parents.py <osv markdown report> <gradle dependency trees...>

The first file is the markdown table OSV-Scanner wrote for gradle/verification-metadata.xml. The others
are the output of `./gradlew buildEnvironment :app:dependencies ...`. For every flagged "group:name"
and version the script prints the chain from the top-level dependency of a configuration down to the
library, so the fix is clear: update the tool at the top of the chain (or constrain the library).

Report only, like the scan it belongs to: it never fails the run.
"""

import re
import sys
from collections import defaultdict

TREE_LINE = re.compile(r"^((?:[| ] {4})*)[+\\]--- (.*)$")
NODE = re.compile(r"^(?P<group>[^:\s]+):(?P<name>[^:\s]+)(?::(?P<version>[^\s]+))?(?: -> (?P<resolved>\S+))?")
MAX_CHAINS_PER_LIBRARY = 4


def flagged(report_path):
    """(group:name, version) -> highest fixed version text, from the OSV markdown table."""
    found = {}
    with open(report_path, encoding="utf-8", errors="replace") as report:
        for line in report:
            cells = [c.strip() for c in line.strip().strip("|").split("|")]
            if len(cells) >= 6 and cells[0].startswith("https://osv.dev/"):
                found.setdefault((cells[3], cells[4]), set()).add(cells[5])
    return found


def chains(tree_path, wanted):
    """(group:name, version) -> {chain text: set of configurations it was seen in}."""
    result = defaultdict(lambda: defaultdict(set))
    configuration = None
    stack = []
    with open(tree_path, encoding="utf-8", errors="replace") as tree:
        for raw in tree:
            line = raw.rstrip("\n")
            match = TREE_LINE.match(line)
            if match:
                depth = len(match.group(1)) // 5
                text = re.sub(r" \((\*|c|n)\)$", "", match.group(2))
                node = NODE.match(text)
                label = text.split(" ")[0] if node is None else f"{node['group']}:{node['name']}"
                stack = stack[:depth] + [text]
                if node is None:
                    continue
                version = node["resolved"] or node["version"]
                key = (label, version)
                if key in wanted:
                    chain = " > ".join(entry.split(" ")[0] if i == 0 else entry for i, entry in enumerate(stack))
                    result[key][chain].add(configuration or "?")
            elif line and line[0] not in " |+\\":
                configuration = line.split(" - ")[0]
                stack = []
    return result


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 0
    wanted = flagged(argv[1])
    if not wanted:
        print("No flagged libraries in the report.")
        return 0
    seen = defaultdict(lambda: defaultdict(set))
    for tree_path in argv[2:]:
        for key, by_chain in chains(tree_path, wanted).items():
            for chain, configs in by_chain.items():
                seen[key][chain] |= configs
    print("### Who brings the flagged build-tool libraries in")
    print()
    print("Top of the chain first. Update the tool at the top, or constrain the library.")
    print()
    for key in sorted(wanted):
        fixed = ", ".join(sorted(wanted[key]))
        print(f"- `{key[0]}:{key[1]}` (fixed in {fixed})")
        by_chain = seen.get(key)
        if not by_chain:
            print("  - not found in the dependency trees that were read (it may come from a tool that resolves its own dependencies, such as Spotless)")
            continue
        for chain in sorted(by_chain, key=lambda c: (c.count(">"), c))[:MAX_CHAINS_PER_LIBRARY]:
            configs = ", ".join(sorted(by_chain[chain])[:3])
            print(f"  - {chain}  _(in {configs})_")
        extra = len(by_chain) - MAX_CHAINS_PER_LIBRARY
        if extra > 0:
            print(f"  - ... and {extra} more chains")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
