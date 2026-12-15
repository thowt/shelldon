#!/usr/bin/env python3
# Shelldon SSH
# Copyright 2026 the Shelldon SSH contributors
# SPDX-License-Identifier: Apache-2.0
"""Tests for dependency_freshness.py. Run: python3 -m unittest discover -s .github/scripts -p 'test_dependency_freshness.py'"""

import os
import tomllib
import unittest

import dependency_freshness as df

CATALOG = tomllib.loads(
    """
[versions]
sshlib = "0.6.9"
termlib = "0.3.15"
material3 = "1.5.0-rc01"
kotlin = "2.4.21"
ghost = "1.0"
pinned = { strictly = "1.0" }

[libraries]
sshlib = { module = "org.connectbot.sshlib:sshlib", version.ref = "sshlib" }
termlib = { module = "org.connectbot:termlib", version.ref = "termlib" }
material3 = { group = "androidx.compose.material3", name = "material3", version.ref = "material3" }
ghost = { module = "example:ghost", version.ref = "ghost" }
pinned = { module = "example:pinned", version.ref = "pinned" }
bom-managed = { module = "androidx.compose.ui:ui" }

[plugins]
kotlin = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
"""
)


def metadata(*versions):
    items = "".join(f"<version>{v}</version>" for v in versions)
    return f"<metadata><versioning><versions>{items}</versions></versioning></metadata>".encode()


class VersionOrderTest(unittest.TestCase):
    def newer(self, a, b):
        return df.version_key(a) > df.version_key(b)

    def test_numbers_compare_as_numbers(self):
        self.assertTrue(self.newer("0.6.11", "0.6.9"))
        self.assertTrue(self.newer("1.10.0", "1.9.9"))

    def test_final_release_beats_its_candidate(self):
        self.assertTrue(self.newer("1.5.0", "1.5.0-rc01"))
        self.assertTrue(self.newer("1.5.0-rc02", "1.5.0-rc01"))
        self.assertTrue(self.newer("1.5.0-beta01", "1.5.0-alpha09"))

    def test_extra_segment_beats_shorter_version(self):
        self.assertTrue(self.newer("1.5.0.1", "1.5.0"))

    def test_pre_release_detection(self):
        for version in ("1.4.0-alpha02", "2.5.0-RC", "1.0.0-M1", "3.0.0-beta1", "1.0-SNAPSHOT"):
            self.assertTrue(df.is_pre_release(version), version)
        for version in ("0.6.11", "2026.09.00", "1.86", "2.9.0"):
            self.assertFalse(df.is_pre_release(version), version)


class LatestTest(unittest.TestCase):
    def test_stable_ignores_pre_releases(self):
        self.assertEqual("0.6.11", df.latest("0.6.9", ["0.6.9", "0.6.11", "0.7.0-alpha1"]))

    def test_pre_release_in_use_may_move_to_final(self):
        self.assertEqual("1.5.0", df.latest("1.5.0-rc01", ["1.4.0", "1.5.0-rc01", "1.5.0"]))

    def test_pre_release_prefers_the_final_over_a_newer_line_s_alpha(self):
        versions = ["1.4.0", "1.5.0-rc01", "1.5.0", "1.6.0-alpha02"]
        self.assertEqual("1.5.0", df.latest("1.5.0-rc01", versions))

    def test_pre_release_with_no_newer_final_follows_the_pre_releases(self):
        self.assertEqual("1.4.0-alpha03", df.latest("1.4.0-alpha02", ["1.3.0", "1.4.0-alpha02", "1.4.0-alpha03"]))

    def test_nothing_stable_gives_none(self):
        self.assertIsNone(df.latest("1.0.0", ["1.1.0-beta1"]))


class WatchListTest(unittest.TestCase):
    def test_every_watched_key_exists_in_the_catalog(self):
        # A renamed version key would otherwise drop its library from the watch list without a word.
        catalog_path = os.path.join(os.path.dirname(__file__), "..", "..", "gradle", "libs.versions.toml")
        with open(catalog_path, "rb") as handle:
            keys = set(tomllib.load(handle)["versions"])
        self.assertEqual(set(), df.WATCH - keys)


class CatalogTest(unittest.TestCase):
    def test_only_version_ref_entries_with_string_versions(self):
        entries = df.catalog_entries(CATALOG)
        self.assertEqual({"sshlib", "termlib", "material3", "ghost", "kotlin"}, set(entries))
        self.assertEqual(("1.5.0-rc01", [("androidx.compose.material3:material3", False)]), entries["material3"])
        self.assertEqual(("2.4.21", [("org.jetbrains.kotlin.android", True)]), entries["kotlin"])


class CheckTest(unittest.TestCase):
    def fetcher(self, urls):
        def fetch(url):
            return urls.get(url)

        return fetch

    def run_check(self, urls):
        return {r["key"]: r for r in df.check(df.catalog_entries(CATALOG), self.fetcher(urls))}

    def test_behind_current_and_unknown(self):
        results = self.run_check(
            {
                f"{df.CENTRAL}/org/connectbot/sshlib/sshlib/maven-metadata.xml": metadata("0.6.9", "0.6.11"),
                f"{df.CENTRAL}/org/connectbot/termlib/maven-metadata.xml": metadata("0.3.15"),
                f"{df.GOOGLE}/androidx/compose/material3/material3/maven-metadata.xml": metadata(
                    "1.4.0", "1.5.0-rc01", "1.5.0"
                ),
            }
        )
        self.assertTrue(df.is_behind(results["sshlib"]))
        self.assertEqual("0.6.11", results["sshlib"]["latest"])
        self.assertFalse(df.is_behind(results["termlib"]))
        self.assertEqual("1.5.0", results["material3"]["latest"])
        self.assertIsNone(results["ghost"]["latest"])

    def test_google_maven_is_the_fallback(self):
        results = self.run_check(
            {f"{df.GOOGLE}/androidx/compose/material3/material3/maven-metadata.xml": metadata("1.5.0-rc01")}
        )
        self.assertEqual("1.5.0-rc01", results["material3"]["latest"])

    def test_plugin_marker_path(self):
        results = self.run_check(
            {
                f"{df.PLUGIN_PORTAL}/org/jetbrains/kotlin/android/org.jetbrains.kotlin.android.gradle.plugin/"
                "maven-metadata.xml": metadata("2.4.21", "2.5.0")
            }
        )
        self.assertEqual("2.5.0", results["kotlin"]["latest"])

    def test_network_error_is_unknown_not_a_crash(self):
        def broken(url):
            raise OSError("no route")

        results = {r["key"]: r for r in df.check(df.catalog_entries(CATALOG), broken)}
        self.assertTrue(all(r["latest"] is None for r in results.values()))


class FailureTest(unittest.TestCase):
    def result(self, key, current, latest):
        return {"key": key, "current": current, "latest": latest, "coordinate": f"x:{key}", "watched": key in df.WATCH}

    def test_watched_behind_or_unknown_fails_others_do_not(self):
        results = [
            self.result("sshlib", "0.6.9", "0.6.11"),
            self.result("termlib", "0.3.15", None),
            self.result("bouncycastle", "1.86", "1.86"),
            self.result("kotlin", "2.4.21", "2.5.0"),
        ]
        self.assertEqual({"sshlib", "termlib"}, {r["key"] for r in df.failures(results)})

    def test_report_marks_watched_rows(self):
        text = df.render([self.result("sshlib", "0.6.9", "0.6.11"), self.result("kotlin", "2.4.21", "2.5.0")])
        self.assertIn("| **yes** | `sshlib` |", text)
        self.assertIn("|  | `kotlin` |", text)
        self.assertIn("2 version entries checked: 2 behind, 0 not checkable, 0 current.", text)


if __name__ == "__main__":
    unittest.main()
