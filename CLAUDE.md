# Shelldon SSH: instructions for Claude Code

Read `docs/PLAN.md` first. It holds the audit, the decisions and the milestones.
Upstream build, test and style conventions are in `@AGENTS.md` (ConnectBot's). Where AGENTS.md
and this file disagree, this file wins. In particular: new project-owned source files get
`Copyright <year> the Shelldon SSH contributors` and `SPDX-License-Identifier: Apache-2.0`, not
Kenny Root's notice. Do not touch existing upstream headers.

## What this is

Shelldon SSH is a FOSS Termius-style SSH client for Android, forked from ConnectBot (Apache-2.0).
Repo `thowt/shelldon`, application id `io.github.thowt.shelldon`, code namespace still
`org.connectbot` on purpose (cheap upstream merges). Owner: the user (GitHub `thowt`).
Target device: Android 17. Only the `oss` flavour is built and shipped.

Standing instructions from the owner:
- Look for existing apps, read their features, and implement those. Do not reinvent the wheel.
- Get rid of bad features and stupidities.
- User experience and cybersecurity are the key requirements. When they conflict with speed, say so.

Wanted features, in short: stored hosts for one-tap connect, nested groups, tags across groups,
stored identities, stored keys, all the options around them; later export/import and sync via the
owner's own servers, designed so the app can go public with per-user accounts (so end-to-end
encrypted, pluggable backend). Legacy servers (old Cisco IOS, old Debian, BSD, Telnet) must stay
reachable through explicit per-host or per-group choices. Post-quantum key exchange on by default.

## Security non-negotiables

- Never commit secrets: signing keystores, passwords, tokens, private keys, `local.properties`.
  `.gitignore` blocks the common patterns; do not rely on it alone, check `git diff --staged`.
- Release signing keys live on the VM or in CI secrets only. CI uses a read-only token, except the
  `sign` job of the manual Release workflow (`contents: write`, behind the approval of the `release`
  environment, see `docs/RELEASING.md`). The only secrets are the three for the internal signing key
  (`SHELLDON_KEYSTORE_*`, see `docs/SIGNING.md`), the three for the production key, which are secrets
  of the `release` environment (`SHELLDON_RELEASE_*`), and the Nostr key of the app's Zapstore account,
  `SHELLDON_ZAPSTORE_SIGN_WITH`, also a secret of the `release` environment (the owner's decision). Never
  print them, never pass them to actions. The Nostr key is read only by the zsp steps of
  `.github/workflows/zapstore.yml`, which publishes a released APK to Zapstore from CI (the owner's
  decision: releases are published by CI, not by hand), and that workflow never references the keystore
  secrets. The Nostr key is never in the repository. The owner's personal Nostr key is not a CI secret.
- No accept-all host-key mode. A changed host key blocks the connection, legacy hosts included.
- No telemetry, analytics or crash reporting. `allowBackup` stays false.
- Do not weaken default crypto. Weak algorithms are per-host or per-group, visible, never global.
- Forwarded ports bind to loopback unless the owner opts in per forward.
- Never log or display secrets or private keys. Clear the clipboard after copying secrets.
- Telnet only as a per-host opt-in with a plaintext warning.
- Any change in `transport/` or crypto code needs tests, ideally against a real OpenSSH container.
- Treat dependencies as supply chain. Before adding one, say why it is needed, its licence (Apache,
  MIT or BSD are fine, GPL needs the owner's decision) and how it is maintained.

## Working rules

- Ask before: using `sudo`, installing system packages, adding dependencies, raising `minSdk`,
  adding permissions, touching signing, publishing anything, or deleting branches.
- Work on a branch per milestone, small logical commits, short imperative subjects. Open a pull
  request into `main`. The owner merges. Do not force-push `main`.
- Before committing: `git diff --check`, `./gradlew spotlessCheck`, `./gradlew :app:testOssDebugUnitTest`,
  and `./gradlew lint` when you touched code. Say plainly which of these you could not run.
- Be honest about what is verified. "Compiles", "unit tests pass" and "tested on the phone" are
  different claims.
- Keep direct dependencies current (owner's rule, 2026-12-09; sshlib sat on 0.6.9 while 0.6.11 was out
  because nothing reported it). The weekly `Dependency freshness` workflow lists every library in
  `gradle/libs.versions.toml` that has a newer stable release and fails when one on its watch list is
  behind: sshlib, termlib, telnetlib, zmodemlib, Bouncy Castle, Conscrypt, YubiKit (protocol, crypto and
  terminal code), androidx.biometric (vault unlock), json5 and re2j (they read imported files and terminal
  text). At the start of a session, look at its latest run and bump what it lists, watch list
  first. Bump everything that is behind together (owner's rule, 2026-12-15, to save time, handling and
  pipeline runs): one branch and one pull request, one `Dependency metadata` run for the whole branch.
  Change all the versions, run `Dependency metadata` on the branch, read the diff of
  `gradle/verification-metadata.xml` (no changed checksum for an unchanged version, and every added or
  removed component belongs to a library that was bumped) and commit it, then tune on that branch until
  every check is green. A bump that cannot be made to work (Kotlin 2.5.0 and Hilt 2.61 was one) stays out,
  and the pull request says why; do not hold the rest back for it. Read the release notes before bumping
  and say in the pull request, library by library, what changed. A new major version, or a change that
  touches the behaviour of `transport/` or crypto code, needs tests and the owner's decision: name those
  bumps at the top of the pull request so the owner decides at merge.
- Upstream sync: remote `upstream` is `connectbot/connectbot`. Merge, do not rebase. Keep our code
  in separate packages or modules where possible. Ask before merging upstream into `main`.
- Android lint fails on every finding that is not in `app/lint-baseline.xml`, warnings included. The
  baseline holds ConnectBot's old findings only. Fix a finding in our own code, or suppress it at the line
  with the reason next to it; never add it to the baseline, and do not regenerate the baseline to make a
  red check green (the `Lint baseline` workflow is for upstream merges and lint/AGP updates, and its diff
  gets read). `docs/PLAN.md` has the details.
- Do not run or "fix" things in `.github/upstream/`. It is parked reference material from ConnectBot.
- CI builds one variant per run. Pull requests: debug APK plus unit tests only. Push to `main`:
  optimised internal APK only (`shelldon-internal-<commit>`), never for a store. Manual run (any
  branch): internal by default, or debug. Public releases come only from the manual Release workflow,
  as a draft GitHub Release that the owner publishes (`docs/RELEASING.md`). Publishing that release starts
  the Zapstore workflow, which sends the same APK to Zapstore.
  CI debug APKs are signed with a throw-away key, so they cannot be installed over each other.
  The CI internal APK (`io.github.thowt.shelldon.internal`, "Shelldon SSH (internal)", orange icon,
  optimised) is signed with the internal key once the secrets exist, and then updates in place. It is a
  separate app from the release app (`io.github.thowt.shelldon`), so both live on the phone. The
  `release` build type is never signed by Gradle. Debug builds on this VM use a stable
  `~/.android/debug.keystore`.

## Build and test

```
./gradlew :app:assembleOssDebug      # APK in app/build/outputs/apk/oss/debug/
./gradlew :app:testOssDebugUnitTest  # unit tests
./gradlew lint
./gradlew spotlessCheck              # spotlessApply formats
SHELLDON_CONTAINER_TESTS=1 ./gradlew :app:testOssDebugUnitTest --tests 'org.connectbot.shelldon.container.*'
                                     # OpenSSH container tests, need Docker; skipped without the variable
```

JDK 17. Android SDK for the `compileSdk` in `gradle/libs.versions.toml`. Instrumentation tests
(`connectedOssDebugAndroidTest`) need an emulator and, for `OpenSSHContainerTest`, Docker.
Version code and name come from upstream git tags (`v1.12.*` filter) through the app-versioning
plugin, so the build needs full history and the tag `v1.12.0-alpha`. A fresh clone of this repo has
neither the `upstream` remote nor that tag, so after cloning run once:

```
git remote add upstream https://github.com/connectbot/connectbot.git
git fetch upstream 'refs/tags/v1.12.0-alpha:refs/tags/v1.12.0-alpha'
git push origin v1.12.0-alpha     # so the repo carries its own copy of the tag
```

(The cloud session that prepared this repo could not push tags: its git proxy answered 403.
CI works around it by fetching that one tag from upstream, see `.github/workflows/build.yml`.)

## Icon and branding

Display name "Shelldon SSH". Icon: a turtle named Shelldon with a `#` (the root prompt) on its
shell, original artwork only. Do not use ConnectBot's name, logo or artwork in the UI or store
listing, and do not draw any existing mascot. Keep attribution to ConnectBot in NOTICE and the
About screen.

## Current phase: fine-tuning

Delivery was planned as three rounds (`docs/PLAN.md`, "Delivery in three rounds"). Everything except sync is
in; what is left is fine-tuning, sync and the open items listed in `docs/PLAN.md`. Work on one branch per feature or fix, branched from `main`, and open
one pull request per branch into `main`. Keep branches small and independent so the owner can merge them in
any order, and do not stack pull requests on each other. Keep new code in `org.connectbot.shelldon.*` and
touch upstream files minimally.
