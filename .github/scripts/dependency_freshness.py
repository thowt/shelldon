#!/usr/bin/env python3
# Shelldon SSH
# Copyright 2026 the Shelldon SSH contributors
# SPDX-License-Identifier: Apache-2.0
"""Report which libraries and plugins in gradle/libs.versions.toml have a newer stable release.

Usage: dependency_freshness.py [path to libs.versions.toml]

Reads the version catalog, asks Maven Central, Google Maven and the Gradle plugin portal for the
released versions of every entry that has a `version.ref`, and prints a table of what is behind.
The table also goes to $GITHUB_STEP_SUMMARY when that variable is set.

Exit status: 1 when a library on the WATCH list is behind, or cannot be checked, and the run was
started by a schedule or by hand. Pull request runs only report. The watch list is the code that
speaks the network protocol, does crypto, draws the terminal, unlocks the vault or parses data from
outside (imported files, terminal text): a stale one is a security problem,
so it should turn the weekly run red (which is what makes GitHub send the owner a notification;
CI has a read-only token and cannot open an issue). Everything else is listed but never fails.

A pre-release version in the catalog moves to the newest final release when one is newer, and
otherwise to the newest pre-release; a stable version is compared against stable releases only.
"""

import os
import re
import sys
import time
import tomllib
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

# Version keys in the catalog. Behind or unknown means the weekly run fails.
WATCH = {
    "sshlib",
    "termlib",
    "telnetlib",
    "zmodemlib",
    "bouncycastle",
    "conscrypt",
    "conscryptOpenJdk",
    "yubikit",
    # Unlocks the vault and the keys.
    "biometric",
    # Read data that comes from outside: an imported configuration file, and the terminal text that
    # automation rules match with a regular expression.
    "json5",
    "re2j",
}

CENTRAL = "https://repo1.maven.org/maven2"
GOOGLE = "https://dl.google.com/dl/android/maven2"
PLUGIN_PORTAL = "https://plugins.gradle.org/m2"

PRE_RELEASE = re.compile(r"(?i)(alpha|beta|rc|snapshot|dev|eap|preview|canary|milestone|\bm\d|-m\d|cr\d)")
TOKEN = re.compile(r"\d+|[A-Za-z]+")


def version_key(version):
    """Sort key: letters (qualifiers like rc) < end of version < numbers, so 1.5.0-rc01 < 1.5.0 < 1.5.0.1."""
    key = []
    for token in TOKEN.findall(version):
        key.append((2, int(token), "") if token.isdigit() else (0, 0, token.lower()))
    key.append((1, 0, ""))
    return key


def is_pre_release(version):
    return bool(PRE_RELEASE.search(version))


def parse_versions(metadata_xml):
    root = ET.fromstring(metadata_xml)
    return [v.text.strip() for v in root.iter("version") if v.text and v.text.strip()]


def fetch(url, attempts=3):
    """Return the body of url, or None when it does not exist. Retries on 429 and 5xx."""
    request = urllib.request.Request(url, headers={"User-Agent": "shelldon-dependency-freshness"})
    for attempt in range(attempts):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code in (404, 410):
                return None
            if error.code in (429, 500, 502, 503, 504) and attempt + 1 < attempts:
                time.sleep(2 ** (attempt + 1))
                continue
            raise
        except urllib.error.URLError:
            if attempt + 1 < attempts:
                time.sleep(2 ** (attempt + 1))
                continue
            raise
    return None


def metadata_urls(coordinate, is_plugin):
    """Where the released versions of a library or plugin are listed, in the order to try."""
    if is_plugin:
        marker = f"{coordinate.replace('.', '/')}/{coordinate}.gradle.plugin"
        return [f"{PLUGIN_PORTAL}/{marker}/maven-metadata.xml", f"{GOOGLE}/{marker}/maven-metadata.xml"]
    group, name = coordinate.split(":")
    path = f"{group.replace('.', '/')}/{name}"
    return [f"{CENTRAL}/{path}/maven-metadata.xml", f"{GOOGLE}/{path}/maven-metadata.xml"]


def released_versions(coordinate, is_plugin, fetcher=fetch):
    for url in metadata_urls(coordinate, is_plugin):
        body = fetcher(url)
        if body:
            versions = parse_versions(body)
            if versions:
                return versions
    return None


def latest(current, versions):
    stable = [v for v in versions if not is_pre_release(v)]
    if is_pre_release(current):
        # Move to the final release as soon as one is newer than the pre-release in use, even when a
        # pre-release of the next line exists (1.5.0-rc01 -> 1.5.0, not 1.6.0-alpha02).
        newest_stable = max(stable, key=version_key) if stable else None
        if newest_stable and version_key(newest_stable) > version_key(current):
            return newest_stable
        pool = versions
    else:
        pool = stable
    return max(pool, key=version_key) if pool else None


def catalog_entries(catalog):
    """Map version key -> (version, [(coordinate, is_plugin), ...]) for entries that use version.ref."""
    versions = catalog.get("versions", {})
    entries = {}
    for section, is_plugin in (("libraries", False), ("plugins", True)):
        for _alias, spec in catalog.get(section, {}).items():
            if not isinstance(spec, dict):
                continue
            ref = spec.get("version", {}).get("ref") if isinstance(spec.get("version"), dict) else None
            if not ref or not isinstance(versions.get(ref), str):
                continue
            if is_plugin:
                coordinate = spec.get("id")
            elif "module" in spec:
                coordinate = spec["module"]
            elif "group" in spec and "name" in spec:
                coordinate = f"{spec['group']}:{spec['name']}"
            else:
                continue
            if coordinate:
                entries.setdefault(ref, (versions[ref], []))[1].append((coordinate, is_plugin))
    return entries


def check(entries, fetcher=fetch):
    """Return a list of dicts: key, current, latest (None when unknown), coordinate, watched."""
    results = []
    for ref, (current, coordinates) in sorted(entries.items()):
        found, coordinate = None, coordinates[0][0]
        for candidate, is_plugin in coordinates:
            try:
                versions = released_versions(candidate, is_plugin, fetcher)
            except Exception as error:  # network trouble must show up as "unknown", not crash the report
                print(f"warning: {candidate}: {error}", file=sys.stderr)
                versions = None
            if versions:
                found, coordinate = latest(current, versions), candidate
                break
        results.append(
            {"key": ref, "current": current, "latest": found, "coordinate": coordinate, "watched": ref in WATCH}
        )
    return results


def is_behind(result):
    return result["latest"] is not None and version_key(result["latest"]) > version_key(result["current"])


def render(results):
    behind = [r for r in results if is_behind(r)]
    unknown = [r for r in results if r["latest"] is None]
    lines = [
        "## Dependency freshness",
        "",
        f"{len(results)} version entries checked: {len(behind)} behind, {len(unknown)} not checkable, "
        f"{len(results) - len(behind) - len(unknown)} current.",
        "",
    ]
    if behind:
        lines += ["| Watch | Version key | Library | In use | Latest |", "|---|---|---|---|---|"]
        for r in sorted(behind, key=lambda r: (not r["watched"], r["key"])):
            mark = "**yes**" if r["watched"] else ""
            lines.append(f"| {mark} | `{r['key']}` | `{r['coordinate']}` | {r['current']} | {r['latest']} |")
        lines.append("")
    if unknown:
        lines.append("Not checkable (no metadata found): " + ", ".join(f"`{r['key']}`" for r in unknown))
        lines.append("")
    lines.append(
        "Watch = network protocol, crypto, terminal, vault unlock and input parsing: "
        "behind means the weekly run fails. "
        "How to update: CLAUDE.md, rule \"Keep direct dependencies current\"."
    )
    return "\n".join(lines) + "\n"


def failures(results):
    return [r for r in results if r["watched"] and (is_behind(r) or r["latest"] is None)]


def main(argv):
    path = argv[1] if len(argv) > 1 else "gradle/libs.versions.toml"
    with open(path, "rb") as handle:
        catalog = tomllib.load(handle)
    results = check(catalog_entries(catalog))
    report = render(results)
    print(report)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(report)
    failed = failures(results)
    if failed and os.environ.get("GITHUB_EVENT_NAME", "workflow_dispatch") in ("schedule", "workflow_dispatch"):
        for r in failed:
            state = "cannot be checked" if r["latest"] is None else f"is behind ({r['current']} -> {r['latest']})"
            print(f"::error::{r['coordinate']} {state}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
