# Releasing Shelldon SSH

How a version gets from `main` to a store. Status 2026-12-07: the Release workflow has run. `0.1.0-rc.1`
came out as a draft, was installed and tried, and was left unpublished. The production certificate is
pinned (see "One-time setup", step 4).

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
   heading in `CHANGELOG.md`, from `## Shelldon SSH (unreleased)` to `## Shelldon SSH 0.1.1 (2026-12-01)`
   with a fresh unreleased section above it. That section's text becomes the release notes, so the intro
   sentence is rewritten too. Merge it, then wait until the checks on `main` have finished.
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
`0.1.0` goes the same way and installs over the `rc.1` build, which also tries the update path. A failed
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

GitHub Releases are the source. IzzyOnDroid and F-Droid are planned in `docs/FDROID.md`. Zapstore, if you
use it, needs its own publisher key (a Nostr key). That key never goes into this repository or into CI.

### Zapstore

`zapstore.yaml` in the repository root is the listing: repository, which asset of the GitHub release to
publish, name, texts, licence and icon. It holds no key. The tool is `zsp` 2.x (`github.com/zapstore/zsp`).
Zapstore's relay moved on 2026-10-27: it lists a release only if the APK's signing certificate has an
active ownership proof (kind 30509) from the publishing key. So the one-time setup needs **both** the
Nostr key of the app and the production keystore with its password, and it is the owner's step, on the
owner's own computer. Never in an agent session, never in CI, and neither the keystore nor `.env` is
ever handed to an agent.

1. Get `zsp` from its GitHub release and check its hash.
2. `zsp check zapstore.yaml`. It reads only: it verifies the config and the APK and reports the listing
   status, the proof and whether `SIGN_WITH` is able to publish. Fix what it complains about first.
3. One time, `zsp` without arguments starts the wizard. It checks that the production keystore signed the
   APK and publishes the proof together with the first release. A proof that belongs to another key is
   never replaced, so use the app's Nostr key from the first run. The proof expires; a publish within
   30 days of its end renews it, which needs the keystore again.
4. `SIGN_WITH` takes an `nsec1…` key or a `bunker://` URL (a short-lived remote signer is the better
   choice). It is read from the environment or from `.env` in the current directory, and `.env` must be
   mode 0600; it is ignored by git. Put a space before the command so the shell history does not keep it.
5. Later releases: after the GitHub release is public, `zsp publish zapstore.yaml`.
6. Install the app from Zapstore on a phone and compare the signing certificate with `docs/SIGNING.md`.

Not verified here: the readme copy that was readable is from late October 2026 and may differ from
2.1.0 (`zsp --help` and `zsp check` are the authority); whether Zapstore still whitelists publishing
keys; where the release notes come from (there is a `release_notes` field; the GitHub release text is
the likely default).
