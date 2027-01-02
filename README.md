# Shelldon SSH

[![Build](https://github.com/thowt/shelldon/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/thowt/shelldon/actions/workflows/build.yml)
![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84.svg)
![Status: early releases](https://img.shields.io/badge/status-early%20releases-orange.svg)
![Telemetry: none](https://img.shields.io/badge/telemetry-none-brightgreen.svg)

A free, open-source SSH client for Android that aims to match what Termius offers for managing
many servers, without the subscription: stored hosts, nested groups, tags that cut across groups,
reusable identities, a key vault, and later end-to-end-encrypted sync, through a public service or one you host yourself.

## Status

**Early releases (0.x).** Signed releases are published on GitHub and on Zapstore. The code builds and
the tests pass in CI, but so far it has been tried on a phone mostly by its author, against a handful of
servers. Expect rough edges, and do not rely on it for anything you cannot afford to lose.

| Area | State |
| --- | --- |
| Hosts, nested groups, tags, quick connect, search | Built |
| Identities and a keychain (keys, known hosts) | Built |
| Vault: master password (Argon2id), biometric unlock, auto-lock | Built |
| Encrypted backup, export and import | Built |
| Import from `~/.ssh` (`config`, `known_hosts`, keys) with a preview; algorithm lists become per-host crypto settings | Built |
| Import from CSV, MobaXterm, PuTTY and mRemoteNG (passwords are never imported) | Built |
| SFTP browser with resumable transfers in the background, snippets, port forwarding (`-L`, `-R`, `-D`, optional SOCKS login) with a Tunnels tab | Built |
| A second session to a connected host; mouse in tmux, herdr and vim | Built |
| Nerd Font icons in the terminal with nothing to set up (Starship and similar prompts) | Built; tried on a phone on 2027-01-01 |
| Install a public key on a server (`ssh-copy-id`) from the keychain or the console | Built |
| Notifications when a program in a session asks for one (OSC 9, 777, 99), for example an AI coding agent that is waiting; off until switched on per host or folder ([docs/AGENT-ALERTS.md](docs/AGENT-ALERTS.md)) | Built; a notification with vibration tried on a phone on 2026-12-29 |
| Legacy servers (old Cisco IOS, old Debian, BSD, Telnet) through explicit per-host or per-group choices | Built, tested against OpenSSH containers; real old devices are untested |
| Post-quantum key exchange (ML-KEM and sntrup hybrids) where the server supports it | Built and preferred by default; a PQ badge on the session card shows when it was negotiated; tried on a phone against an OpenSSH 10 server (`mlkem768x25519-sha256`) on 2026-12-24 |
| Sync between devices, end-to-end encrypted, through a public or a self-hosted service | Planned, being designed |
| Passwords stored in identities | Planned (keys only for now) |
| Tools section: ping and nslookup first, more network checks later | Planned |

[docs/PLAN.md](docs/PLAN.md) has the audit of existing apps, the decisions taken and why, and what
each round of work contained.

## Where it comes from

Shelldon SSH is a fork of [ConnectBot](https://github.com/connectbot/connectbot) (Apache-2.0).
ConnectBot already provides the hard parts: an SSH engine with per-host crypto policy and
post-quantum key exchange, a terminal emulator, Mosh, FIDO2 and PIV keys, jump hosts and port
forwarding. This project adds the management layer on top and drops features that do not earn their
place. ConnectBot's original README is kept in [docs/upstream-README.md](docs/upstream-README.md).
This project is not affiliated with or endorsed by the ConnectBot project.

Much of the new code was written with the help of an AI coding assistant (Claude, by Anthropic) and
reviewed and tested by the maintainer. The commit history shows which commits.

## Security and privacy

- No telemetry, no analytics, no crash reporting, no account. Android backup is switched off.
- A changed host key blocks the connection. There is no "accept everything" mode, legacy hosts
  included.
- Weak algorithms for old servers are a visible choice per host or per group, never a global
  switch. The defaults are not weakened.
- Local and SOCKS forwards (`-L`, `-D`) listen on the phone's loopback only.
- Telnet is a per-host opt-in with a plaintext warning.

These are commitments the project holds itself to, written down in [CLAUDE.md](CLAUDE.md); they
are not an audit result. How to report a vulnerability: [SECURITY.md](SECURITY.md).

## Getting it

Download the APK from the [Releases](https://github.com/thowt/shelldon/releases) page, or install it from
Zapstore. Compare the APK's signing certificate with the one in [docs/SIGNING.md](docs/SIGNING.md) before
you install it. A release installs over the one before it.

The builds that CI attaches to its runs (Actions, pick a run, Artifacts) are for testing and need a GitHub
login to download. The "(internal)" build from `main` is a separate app that installs next to the release.
Debug builds from CI are signed with a throw-away key and cannot be installed over each other.

## Building

Requires JDK 17 and the Android SDK (see `compileSdk` in `gradle/libs.versions.toml`).

```
./gradlew :app:assembleOssDebug      # debug APK: app/build/outputs/apk/oss/debug/
./gradlew :app:testOssDebugUnitTest  # unit tests
./gradlew spotlessCheck lint         # formatting and Android lint
```

The version code is derived from an upstream git tag, so a fresh clone needs this once, or the
build fails:

```
git remote add upstream https://github.com/connectbot/connectbot.git
git fetch upstream 'refs/tags/v1.12.0-alpha:refs/tags/v1.12.0-alpha'
```

(This goes away when the project has its own release tags.) The application id is
`io.github.thowt.shelldon`; debug builds add `.debug` and the internal builds from `main` add `.internal`
(orange icon), so all three install side by side. Only the `oss` flavour is built and shipped.

## Contributing

Bug reports, ideas and pull requests are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). Third-party components keep their
own licences; the ones that carry obligations (Mosh is GPL-3.0) are listed in
[THIRD_PARTY.md](THIRD_PARTY.md).
