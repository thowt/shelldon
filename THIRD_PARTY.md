# Third-party components

Shelldon SSH is licensed under the Apache License 2.0 (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).
It is built on, and ships, other people's work. Every library is used under its own licence. This
page calls out the ones that matter most and the ones that carry obligations. The full list of
libraries and their versions is `gradle/libs.versions.toml`.

> **To do before the first release:** a generated, per-library licence report that ships inside the
> app. Until then this page is the reference, and it is not exhaustive.

## Mosh (GPL-3.0-or-later, with an OpenSSL exception)

The Mosh module bundles `libmoshexec.so` for each supported CPU architecture, plus Mosh's terminfo
files. These are built by the ConnectBot project from the Mosh sources and published at
<https://github.com/connectbot/mosh4android>; the build downloads them and checks them against the
SHA-256 sums in `gradle/mosh4android.sha256`.

- Mosh is released under the GNU General Public License version 3 or later, with an exception for
  OpenSSL. See <https://github.com/mobile-shell/mosh> and its `COPYING` file.
- The rest of Shelldon SSH is Apache-2.0. Whether bundling a GPL program in the same package makes the
  whole application subject to the GPL is a legal question. ConnectBot ships Mosh the same way, and
  the Mosh module is a separate Gradle module, but the maintainer has not taken legal advice, and the
  position should be settled before the first release.
- The source that corresponds to the bundled binaries is the Mosh source at the tag named in
  `gradle/mosh4android.version`, together with the build scripts in the `mosh4android` repository.
- A build of Shelldon SSH without the Mosh module is possible; if the licence question or an app
  store's rules call for it, that is the fallback (see `docs/FDROID.md`).

## Cryptography

- **Bouncy Castle** (`bcprov-jdk18on`): MIT-style licence. Used for Argon2id in the vault.
- **Conscrypt**: Apache-2.0. Provides the cryptography providers on the JVM test side and on Android.

## SSH, terminal and related libraries

These come from the ConnectBot organisation and are used under the licences in their repositories:
`sshlib` (the SSH implementation), `termlib` (the terminal), `telnetlib` and `zmodemlib`.

## Security keys

- **YubiKit** (`com.yubico.yubikit`): Apache-2.0. FIDO2 and PIV support.

## Android, Kotlin and UI libraries

AndroidX (Compose, Room, Lifecycle, Navigation, Biometric and others), Material Components, Kotlin
and kotlinx.coroutines, Dagger and Hilt are Apache-2.0.

## Terminal font

`app/src/main/assets/fonts/DroidSansMNerdFontMono-Regular.otf` is Droid Sans Mono, which is Android's own
monospace font, patched with icons by the [Nerd Fonts](https://github.com/ryanoasis/nerd-fonts) project.
It is the file from their release, unchanged:

- release `v3.5.1`, archive `DroidSansMono.tar.xz`, SHA-256
  `8e383ba1fde4e413996dcf47fbfaecbf544a7de940147a03af61fccd9ec9b8c4` (as in the release's `SHA-256.txt`)
- the font file, SHA-256 `8fd8bf911e16ceb8ba8482c598898eaba29c28cc21142bc2d58dd5cf424e78d3` (a unit test
  checks it)

The base font and the Material Design icons are Apache-2.0, most other icon sets MIT, Weather Icons and
Pomicons OFL 1.1, Font Awesome and Codicons CC BY 4.0, Font Logos public domain. The list and the texts are
in `app/src/main/assets/fonts/LICENSES.txt`. To update: take the archive of a newer release, check it
against that release's `SHA-256.txt`, replace the file, and update the hashes here and in the test, and the
licence list if upstream's `license-audit.md` changed.

## Artwork

The launcher icon (a turtle with a `#` on its shell) was made for this project by its maintainer with
an AI image tool. Its licence position is described in [branding/README.md](branding/README.md).
ConnectBot's name and artwork are not used.
