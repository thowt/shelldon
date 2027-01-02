# Releasing Shelldon SSH

How a version gets from `main` to a store. Status 2026-12-07: `0.1.0` is published (tag `v0.1.0`, commit
`22690aa2`, APK SHA-256 `5339029009a0a90905148204903053eab42e172e32caf72307fc3b1723c339a1`). Before it,
`0.1.0-rc.1` came out as a draft, was tried and was never published. The production certificate is
pinned (see "One-time setup", step 4). `0.1.1` followed on 2026-12-10 (tag `v0.1.1`), `0.2.0` on
2026-12-25 (tag `v0.2.0`), `0.3.0` on 2026-12-29 (tag `v0.3.0`) and `0.3.1` on 2027-01-01 (tag `v0.3.1`).

## Two kinds of APK

| | Internal build | Release |
|---|---|---|
| Made by | every push to `main` (`Build` workflow) | the manual `Release` workflow only |
| Where it lives | workflow artifact `shelldon-internal-<commit>`, deleted after 14 days | a GitHub Release, kept |
| Signed with | the internal key (`docs/SIGNING.md`) | the production key (this file) |
| App on the phone | "Shelldon SSH (internal)", id `io.github.thowt.shelldon.internal`, orange-red turtle | "Shelldon SSH", id `io.github.thowt.shelldon`, green turtle |
| For | your own phone | the stores and everyone else |

Stores and update checkers only ever read GitHub Releases. An internal build is never a release, however
good it looks. A draft or a pre-release is not the "latest release" on GitHub, so tools that follow the
latest release skip both.

## On your phone

The two builds are two different apps. Android allows one app per application id and refuses an update
signed with another key, so they get different ids and sit side by side, each with its own data. Each
one updates in place within its own line: internal builds over internal builds, releases over releases.
The internal app can never replace the release app.

- Real hosts and keys go into the release app. The internal app is for trying what is on `main`.
- To get the same hosts into the internal app, use the encrypted backup (export in one, import in the
  other). Nothing is shared between them, not even the vault.
- **One-time reinstall at the first release.** Before this change, the internal build used the release
  id. If that app is still on the phone, the first production-signed release cannot install over it. Export
  an encrypted backup, uninstall it, install the release, import the backup.

## Version numbers

- `0.1.0` is the first release. `0.1.1` fixes bugs only. `0.2.0` adds features (while the major version is
  0, a minor version may also change things). `1.0.0` is when you call it stable.
- `0.1.0-rc.1` is a test build. A version with a hyphen is a pre-release on GitHub.
- A version that was published is never used again and its files are never replaced.
- The version code is automatic: the upstream anchor tag plus the number of commits (`AndroidVersions`).
  It only grows, so every release installs over the one before.
- `shelldon.version` in `gradle.properties` is the version name. The Release workflow builds with
  `-Pshelldon.releaseBuild=true`, so the APK says `0.1.1` and not `0.1.1+12`.

## Cutting a release

1. **Release pull request.** It changes two things: `shelldon.version` in `gradle.properties`, and the
   heading in `CHANGELOG.md`, from `## [Unreleased]` to `## [0.1.1] - 2026-12-01` with a fresh
   `## [Unreleased]` above it (the form matters, see "Release notes" below). That section's text becomes the
   release notes, so the intro sentence is rewritten too. Merge it, then wait until the checks on `main`
   have finished.
2. **Run the workflow.** Actions, Release, Run workflow, branch `main`, type the version. Leave "Dry run"
   ticked the first time: it does every check and the whole build, then stops. Run it again with the
   box unticked.
3. **Approve.** After the build job the `sign` job waits for you (a yellow "Review deployments" banner on the
   run). Look at the build job's summary first, then approve.
4. **Test the draft.** The workflow has created a draft release `v0.1.1` with the signed APK, `SHA256SUMS`
   and the notes. Download the APK on your phone, compare the certificate SHA-256 with the one in
   `docs/SIGNING.md`, install it over the previous version, open it. Then press **Publish release**. That
   click is the only moment anything becomes public.

## What the workflow refuses

- to run on any branch but `main`, or when `shelldon.version` is not the version you typed
- a version that is not `x.y.z` or `x.y.z-rc.n`
- a tag or a release (draft included) that already exists for that version
- a changelog without a section for the version
- a commit whose push checks (Build, Checks, Security) are not all finished and green
- an APK whose application id or version name is not what it should be, or that is not zip-aligned
- a signed APK whose certificate differs from `SHELLDON_RELEASE_CERT_SHA256`, once that is set

The `build` job has a read-only token and no secrets. Gradle, with all its plugins and dependencies, never
sees the key: it builds an unsigned APK, and the `sign` job signs it with `apksigner` in one shell step.
Only the `sign` job has `contents: write`.

## One-time setup (owner, on the VM and in GitHub settings)

1. **Make the production key.** Not the internal one. Pick a long random password and use it for the key
   too:

   ```
   keytool -genkeypair -v -keystore shelldon-release.jks -storetype PKCS12 \
     -alias shelldon-release -keyalg RSA -keysize 4096 -validity 10000 \
     -dname "CN=Shelldon SSH release"
   ```

   Back up `shelldon-release.jks` and the password in at least two places that are not the repo and not
   the same machine. If the key is lost, nobody can update the app any more; if it leaks, nobody can
   take it back. It is the one thing in this project that cannot be fixed later.

2. **Create the environment first, then the secrets.** Settings, Environments, New environment, name it
   `release`. Set "Required reviewers" to yourself and "Deployment branches and tags" to selected branches:
   `main`. Do not tick "Prevent self-review": you are the only maintainer and it would stop you from
   approving your own run. Only then add the secrets, here and not under repository secrets:

   | Name (environment secret) | Value |
   |---|---|
   | `SHELLDON_RELEASE_KEYSTORE_BASE64` | the output of `base64 -w0 shelldon-release.jks` |
   | `SHELLDON_RELEASE_KEYSTORE_PASSWORD` | the password |
   | `SHELLDON_RELEASE_KEY_ALIAS` | `shelldon-release` |

   With the GitHub CLI: `base64 -w0 shelldon-release.jks | gh secret set SHELLDON_RELEASE_KEYSTORE_BASE64 --env release --repo thowt/shelldon`,
   and the same for the other two. If the environment exists without reviewers, a run goes straight through
   to signing, so do the reviewers before the secrets.

3. **Delete the local copies** you do not need (the base64 output, shell history that contains the password).

4. **After the first release** (done 2026-12-07, with the `0.1.0-rc.1` draft), put the certificate's SHA-256 (the workflow prints it in the job summary) into
   the repository variable `SHELLDON_RELEASE_CERT_SHA256` (Settings, Secrets and variables, Actions,
   Variables) and into `docs/SIGNING.md`. From then on a run signed with any other key fails.

5. **Optional hardening, not tested here:** turn on immutable releases in the repository settings (a published
   release then cannot get other files, and its tag cannot move), and add a tag ruleset for `v*` so only you
   can create tags. The workflow creates the tag with the Actions token; if a tag rule blocks it, let
   GitHub Actions bypass the rule. Check this with a `0.1.0-rc.1` run before relying on it.

## First run

Five runs on 2026-12-06: the first failed in the build job (step "Check what was built"), a dry run
passed, the next real run failed in the `sign` job (step "Sign with the production key"), and the last
two went all the way through approval to a draft with the signed APK, `SHA256SUMS` and the notes. The
draft `0.1.0-rc.1` is from the last run. The owner tried it and reported it good. It stays a draft: a
pre-release that nobody needs does not have to be public, and the tag is created only when a release is
published.
`0.1.0` went the same way and was installed over the `rc.1` build, which also tried the update path. A failed
dry run costs nothing: no tag, no release, no key was touched.

## Limits worth knowing

- The release build does not use the Gradle build cache (`--no-build-cache`), so nothing in the APK comes
  from a cache. The price is a slower run than a push build, because every task runs from scratch.
- The `sign` job signs whatever the `build` job produced. A compromised build dependency would give you
  a signed bad APK. What stands in the way: pinned and checksum-verified dependencies, the OSV scan in
  the Security workflow, and you installing and trying the draft before you publish. Reproducible builds
  would be the real answer; they are not in place.
- Approval by one reviewer protects against someone else starting a run or a changed workflow on another
  branch. It does not protect against your own account being taken over.
- A leaked or lost production key cannot be rotated for existing installs without everyone reinstalling.

## If something goes wrong

- **Dry run or build job fails:** fix it and run again. Nothing was created.
- **`sign` job fails before the release exists:** run it again; the unsigned APK is kept for 7 days.
- **A draft is wrong:** delete the draft on the Releases page and run again. If a tag `v<version>` was left
  behind, delete it too, otherwise the workflow refuses the version.
- **A bad version was published:** do not edit or delete it; stores may have it already. Release the next
  patch version.

## Where the stores look

GitHub Releases are the source. IzzyOnDroid and F-Droid are planned in `docs/FDROID.md`. Zapstore is
published by CI, see below.

### Zapstore

Zapstore is a store on Nostr. Releasing needs no extra step: when you press "Publish release" on the draft
that the Release workflow made, the **Zapstore** workflow (`.github/workflows/zapstore.yml`) publishes that
release to Zapstore by itself.

What the workflow does, in this order, and stops at the first failure:

1. Runs only for a published release that is neither a draft nor a pre-release, with a tag like `v0.2.0`.
2. Downloads `shelldon-<version>.apk` and `SHA256SUMS` from the release and checks the checksum.
3. Checks with `apksigner` that the APK is signed by the pinned production certificate (repository
   variable `SHELLDON_RELEASE_CERT_SHA256`). A missing variable fails the run.
4. Downloads `zsp` at the version pinned in the workflow and checks it against `.github/zsp.sha256`.
5. `zsp check` (read only), then `zsp publish -s <that APK> zapstore.yaml`. The listing texts and the icon
   come from `zapstore.yaml` in the repository. The result is in the job summary.

A run for a version that is already on Zapstore ends green. A run started by hand takes the tag and a
`dry_run` switch (on by default: it does steps 1 to 5 up to `zsp check` and publishes nothing).

**The key.** The workflow needs the Nostr key of the dedicated app account, as the secret
`SHELLDON_ZAPSTORE_SIGN_WITH` (`nsec1…`) of the GitHub environment `release`, next to the production
signing key. Only the two zsp steps of that workflow read it, and the workflow never references the keystore
secrets. Use the app's own Nostr account for this, not a personal one. The workflow job is in the `release`
environment, so the required-reviewer approval applies: each Zapstore run waits for your approval, like the
sign job of the Release workflow.

**Set up once.**

1. Settings, Environments, `release`. Under "Deployment branches and tags" add the tag pattern `v*` next to
   `main`: a run that a published release starts runs on the tag, and without the pattern it is refused.
2. Add the secret `SHELLDON_ZAPSTORE_SIGN_WITH` to the same environment (not to the repository).
3. Make the ownership proof, on your computer, once. Since 2026-10-27 Zapstore lists a release only if the
   APK's signing certificate has an active ownership proof (kind 30509) from the publishing key, and
   `zsp` can make that proof only together with the production keystore, which never goes to CI. Run
   `zsp` without arguments in a copy of the repository with the app account's key as `SIGN_WITH` and
   follow the wizard. It checks that the production keystore signed the APK and publishes the proof
   together with the first release (0.1.0). A proof that belongs to another key is never replaced, so use
   the app's account from the start.
4. Run the **Zapstore** workflow by hand from `main` with `tag` `v0.1.0` and `dry_run` on, and look at the
   job summary. Then, for the first CI publish, make the next release the normal way.
5. Install the app from Zapstore on a phone and compare the signing certificate with `docs/SIGNING.md`.

A release that is published while its tag does not yet contain the workflow (the tag is older than the
workflow) does not trigger it; start the workflow by hand with `dry_run` off.

**What can stop a run, and what to do.**

| Symptom | Cause | Fix |
|---|---|---|
| "Tag `v…` is not allowed to deploy to release" | the environment allows only `main` | add the tag pattern `v*` (step 1) |
| `SHELLDON_ZAPSTORE_SIGN_WITH is not set` | the secret is missing or in the wrong place | add it to the environment `release` |
| certificate does not match | the APK was not signed by the production key | do not publish it; see "If something goes wrong" |
| `zsp publish` fails and says it needs a person | the ownership proof is missing, expired or renewal is due | run the wizard on your computer again (step 3 above); the proof expires, and zsp renews it only within 30 days of its end, with the keystore |
| `publish_rejected` | the relay refused the release; the job summary has the reason | fix the cause, then re-run the workflow by hand |
| `temporary_failure` | relay or network | re-run the workflow |

**Status 2026-12-09.** 0.1.0 was published to Zapstore with the zsp wizard, which also made the ownership
proof. A dry run of the Zapstore workflow for `v0.1.0` was green against the live relay: the app is listed,
the proof is active for the production certificate, `zsp check` says the signer is authorized and that
nothing newer needs publishing.

- Signer (the key of the secret `SHELLDON_ZAPSTORE_SIGN_WITH`, public part):
  `npub12nd4ek43tp3mvzxggec2k27fe524rmv8wj9c74zvy08xznqdznuqkq7ymy`
- The proof was made by another key (`owner` in the `zsp check` output). Renewing the proof needs that key
  and the production keystore again.
- The proof expires on **2028-12-08**. It lasts two years. Renew it with the wizard in the 30 days before,
  not later: `zsp publish` renews it only within that window.

**Not verified yet.** A real publish of a new version from the workflow (the first one is 0.1.1), and what
the Zapstore page shows as its notes (read the source of zsp 2.1.0 for how it picks them; nobody has seen the
result on the page yet).

### Release notes

The same section of `CHANGELOG.md` is used twice: the Release workflow copies it into the draft GitHub
release, and `zsp` publishes it to Zapstore as the notes of that version (`release_notes: ./CHANGELOG.md` in
`zapstore.yaml`).

- Headings follow Keep a Changelog: `## [0.1.1] - 2026-12-10`, and `## [Unreleased]` on top. `zsp` looks
  for the version name of the APK in headings of that form only. The upstream history at the bottom of the
  file has such headings, so with any other form `zsp` finds no section for our version and publishes no
  notes at all (with a warning; it does not fall back to the whole file). The Release workflow stops when
  its section is missing or empty.
- A section ends at the next `## ` heading. Inside a version use `###` (Added, Changed, Fixed), never `##`.
- Write for the people who read Zapstore: what they will notice, in plain words. `zsp` refuses a changelog
  file larger than 2 MiB.
