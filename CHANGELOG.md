# Change Log
All notable changes to this project will be documented in this file.
This project adheres to [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Fixed
- A session that stayed open no longer writes "Verified host key" into the terminal every hour, over what
  is on the screen. The server key is still checked each time the connection renews its keys
- A quick connect that is not saved is no longer asked about the server key again during the session

## [0.3.1] - 2027-01-01

Symbols from Starship and other tools now show in the terminal with nothing to set up, and the terminal and
SSH libraries are updated.

### Security
- The terminal library is updated (termlib 0.5.2 to 0.6.0): more memory-safety fixes in the code that reads
  what a server sends, and it is now built with compiler protections

### Added
- **Nerd Font icons in the terminal**, with nothing to set up: prompts and tools that use them, Starship for
  one, show their symbols. The default font is still Android's monospace, now with the icons in it. A font
  you imported keeps its own letters and gets the icons it lacks (Android 10 or newer). The app's download
  grows by about 1.7 MB

### Changed
- The SSH library (sshlib) is updated from 0.6.18 to 0.7.0. Post-quantum key exchange is still tried first.
  For servers without it, the P-384 and P-521 curves are now tried before Curve25519, as OpenSSH 10.7 does
- Saved hosts keep the server key they already know. A **new** host that has an ECDSA P-384 or P-521 key as
  well as an Ed25519 one now shows you the ECDSA key, so compare the fingerprint of that one

## [0.3.0] - 2026-12-29

Notifications from programs that are waiting for you, file transfers that carry on in the background, an
optional login for SOCKS tunnels, and security fixes in the terminal and in second sessions.

### Security
- The terminal library is updated (termlib 0.4.0 to 0.5.2). It fixes memory-safety bugs that text sent by
  a server could trigger. Earlier versions of Shelldon SSH have them, so update
- A second session to a host (**New session**) now checks the server against the host's saved key. In 0.2.0
  it did not: it asked about the key as if the host were new, also when the key had changed, instead of
  showing the warning. Nothing was accepted without your answer

### Added
- **Terminal alerts**: when a program in a session asks for a notification (OSC 9, OSC 777 `notify` or
  kitty's OSC 99), for example an AI coding agent that is waiting for you, the phone shows one, with your
  usual notification sound and vibration. It is off until you switch it on for a host (edit the host) or a
  folder (Edit folder; hosts follow their folder). The title is the host's name, the text is one cleaned
  line without links and is hidden on the lock screen, and nothing is shown while you are looking at that
  session. Urgent messages (kitty `u=2`) also pop up. tmux needs `allow-passthrough`. The Claude Code hook
  examples in `docs/AGENT-ALERTS.md` are untested
- **Unfinished file transfers are kept**, also when Android or you close the app. After you connect to the
  host again the Files screen lists them with **Resume** and **Resume all**; nothing starts by itself. What
  you do not come back for is dropped after a week
- A SOCKS tunnel (`-D`) can ask for a **user name and password** (SOCKS5), with a button that makes a
  strong one. It controls who may use the proxy; SOCKS5 sends it unencrypted
- A **PQ** badge on a session card and under "Last sessions" when the key exchange is post-quantum, and
  **Classical** otherwise
- Long-press a session card for a menu
- The transfer notification has a **Stop** button, and a session card shows a **Files** line while
  transfers run or wait to be resumed

### Changed
- File transfers go on when you leave the Files screen. While the app is out of sight, one notification
  shows the progress and the result
- The old per-host port-forward list is gone. Tunnels are on the Tunnels tab, which does everything it did
- The SSH library (sshlib) is updated from 0.6.16 to 0.6.18, with stricter handling of channels, SFTP
  requests and key re-exchange
- In compose mode, Gboard no longer autocorrects by default

### Fixed
- A second session no longer offers **Save**. It belongs to its host: the saved password and the alert
  choice apply to it, and its file transfers are kept with the host's
- RSA key login to OpenSSH servers older than 9.6 that accept only one of the two signature types they offer
- Login with a forwarded agent key no longer fails at random with "agent refused operation"
- Terminal: keyboard input stays with the session on screen after switching sessions, and links that span
  lines keep their target

## [0.2.0] - 2026-12-25

A second session to the same host, tunnels that can move to another host, a long-press menu on the Tunnels
tab, and a newer SSH library with a list of login and tunnel fixes.

### Added
- **New session** in the host menu (long press or the three dots) for a host that is connected: it opens a
  second connection to the same server, listed under Active sessions, with a numbered name such as
  `alpha (2)`. It is not saved and not added to Last sessions unless you save it, and it has no tunnels of
  its own, so a local port is never bound twice. Tapping the host still reopens the first session
- A tunnel can be moved to another host. The tunnel editor has a Host field (shown when you have more than
  one saved SSH host). A running tunnel stops on the old host and starts on the new one if that is connected

### Changed
- Tunnels tab: press and hold a tunnel for Start / Stop, Edit and Delete. Delete asks first and also takes
  the tunnel out of a live connection. The Manage button is gone, the tab does everything it did
- The SSH library (sshlib) is updated from 0.6.11 to 0.6.16. Besides the fixes below, OpenSSH keys of the
  types ML-DSA-87 and P-384 are supported, and sockets and tunnel relays are released properly after a network
  failure
- The security key library (YubiKit) is updated to 3.4.0: over USB, a key that waits for a touch is
  reported as waiting, and errors show their real code
- Jetpack Compose 1.13, Material 3 1.5.0 and other libraries are updated
- Known vulnerabilities in the build tools (none of them was ever in the app) are cleared: the Gradle
  build tool is 9.9.4 and the formatter's logging library is raised to a fixed version

### Fixed
- The fingerprint prompt appears by itself again when you come back to the locked app
- A new host started inside an open folder starts in that folder instead of at the top level
- Login after a failed attempt: the password prompt is back after a server rejects a key, the server's list
  of accepted methods is kept, and failures in keyboard-interactive login (2FA prompts) are contained
- Software Ed25519 keys work for login again, and Ed25519 keys can be exported on older Android versions
- SOCKS (`-D`) tunnels tell the browser "connected" only once the SSH channel is really open, and report a
  failure otherwise. Firefox works through a `-D` tunnel

## [0.1.1] - 2026-12-10

Mouse support in the terminal: programs such as tmux, herdr and vim can now be clicked and scrolled with
a finger.

### Added
- Mouse in terminal programs. When a program asks the terminal for the mouse (tmux, herdr, vim and
  similar), a tap is a left click and a vertical swipe scrolls, so panes, tabs and menus can be used by
  touch. A long press still selects text for copying. Programs that do not ask for the mouse behave as
  before. It can be switched off with "Mouse in terminal programs" in Settings (on by default, and part of
  a backup)
- While a program is using the mouse and the terminal title bar is hidden (the default on a wide, unfolded
  screen), a tap goes to the program and no longer brings the bar up. Swipe down from the top edge of the
  terminal to show it; a small arrow at the top centre points the way
- A long press on a host card, a folder card or a row of Last sessions opens its menu, the same one as the
  three dots. A destination from quick connect that is not saved can be removed from Last sessions

### Changed
- The terminal engine (termlib) is updated to 0.4.0
- The SSH library (sshlib) is updated to 0.6.11, Bouncy Castle to 1.87 and Conscrypt to 2.10.0

## [0.1.0] - 2026-12-07

The first release. Everything below the "ConnectBot" history that follows is upstream's; this section
collects what has been added on top of ConnectBot since the fork.

### Added
- Hosts, nested groups, tags, quick connect and search; reusable identities; a keychain with
  identities, keys and known hosts
- A vault protected by a master password (Argon2id) with a biometric shortcut and auto-lock
- Text files on the server can be edited in the SFTP browser, in a built-in editor: it keeps line endings,
  saves without ever leaving a half-written file where it can avoid it, and asks before overwriting a
  file that changed meanwhile
- Encrypted backup, export and import, and `~/.ssh/config` import
- Import from other apps: CSV (columns are guessed and can be changed), MobaXterm sessions, PuTTY
  registry exports and mRemoteNG files, with folders and tags; passwords in those files are never
  imported, Telnet entries only on request
- A folder in the SFTP browser can be downloaded whole into a folder you pick: it shows what it found
  first, never overwrites anything, skips links, and carries on if you run it again
- SFTP downloads and uploads that were stopped continue where they stopped, after checking that what is
  already there still matches
- SFTP browser, snippets, and a Tunnels tab for local, remote and SOCKS (`-L`, `-R`, `-D`) forwards
- A permissions editor in the SFTP browser (owner, group and others boxes, octal, setuid, setgid and
  sticky, and optionally everything inside a folder)
- OpenSSH container tests for the SSH transport and for SFTP
- A forward can listen on the network instead of loopback only: per `-L` or `-D` forward, behind a
  warning and an explicit tick (a SOCKS proxy on the network is open to everyone there)

### Changed
- Top bars are 56 dp on phones and the folded cover screen and 48 dp on wide windows such as an
  unfolded Fold (Material's default is 64 dp); the terminal title bar hides by default on wide windows
- New application id, name and launcher icon; bottom navigation with Hosts, Keychain, Snippets,
  Tunnels and Settings
- Mosh archives are pinned by SHA-256 in `gradle/mosh4android.sha256`
- An empty host list offers three buttons: Add host, Import hosts and Restore backup. Import hosts opens
  one chooser with every source and a short explanation of each (the `.ssh` folder, another app or CSV,
  a hosts export file); the menu entry opens the same chooser. Restore backup goes straight to the file
  picker

### Fixed
- A restored backup lost the trusted host keys, the chosen default keyboard layout (it came back as
  Classic) and every app setting. Backups now carry them: host keys only for hosts the restore adds, so
  an existing host never trusts a new key, plus the default layout and profile and a fixed list of
  settings. App lock, keeping keys in memory, key backup and device state are never saved or restored, so
  an old file cannot loosen them. Older backup files still restore; a newer format is refused. Custom
  colour schemes and palettes are not in a backup yet
- A key set to "Load key at start" always ended with "Wrong password!": it was read before the vault was
  unlocked. Startup keys are read after the unlock, and a key that cannot be opened is reported as
  locked, not as a wrong password
- Settings had two sections called Security; there is one now, with the link to the Security screen
- Counts on the import, snippet and folder download screens use the singular where it belongs
  ("1 host", "1 line", "1 entry")
- Resetting the vault now says exactly what it deletes (saved passwords, private keys, biometric
  unlock) and what stays, offers a backup first when the vault is open, and asks for a tick before
  anything is lost; the setup screen that follows reports what was removed
- Biometric unlock is no longer switched off for good by a temporary Keystore error, and the unlock
  screen reports why the fingerprint prompt did not appear
- Stored Ed25519 keys, imported or generated, could fail at login with "Bad password for key" on
  Android builds whose first Ed25519 key factory refuses raw keys; they now load through the SSH
  library's own reader, and a key that cannot be decoded is no longer reported as a bad password
- Keys imported on Android builds that name an Ed25519 key only by its numeric ID were stored under
  a type the app did not know and failed at login with `NoSuchAlgorithmException`; the type is now
  taken from the key's SSH name, and keys already stored that way are read from the key itself
- The Keys list shows such a key as Ed25519 instead of the numeric ID

### Removed
- Upstream donation links; Android backup is switched off

## ConnectBot history (upstream)

## [1.11.1][1.11.1]

### Added
- Add a known hosts management screen to view, import, and remove trusted keys from the host editor
- Show recent app exit reasons in View Logs and allow saving the most recent available native crash report
- Add a profile setting to choose whether bold text uses bright ANSI colors
- Support ECDSA keys when forwarding the SSH authentication agent

### Fixed
- Fix a session picker crash when multiple connections use the same saved host
- Apply the terminal keyboard vibration preference to all keys and immediately reflect preference changes
- Prevent crashes and duplicate closes during SSH connection teardown
- Reject cyclic, missing, or excessively long SSH jump host chains and clean up connections when a hop fails
- Handle blank host shortcut labels and report shortcut creation failures
- Keep imported keys available for retry when saving fails and prevent duplicate saves
- Handle Android rejecting background service startup while keeping service binding usable
- Report local shell native library loading failures as connection errors
- Ignore back events from detached inputs
- Handle terminal clipboard service failures without ending the session and move clipboard operations off the UI thread
- Disconnect gracefully when character decoding fails
- Prevent duplicate terminal relay readers and buffer corruption during connection startup
- Fix dropdown positioning crashes in short windows
- Apply language changes using the correct localized context
- Report Curve25519 and ML-KEM hybrid key generation or agreement failures as connection errors instead of crashing
- Prevent terminal accessibility crashes from stale or overlapping semantic ranges and correctly handle wide and combining characters
- Fix bidirectional text rendering crashes when Unicode paragraph separators occur within a terminal row

### Changed
- Probe whether SSH public keys are accepted before attempting authentication to reduce rejected login attempts, and report when no authentication methods remain
- Speed up rendering of shaded block characters by batching stipple drawing

### Translations
- Correct Arabic and Portuguese string formats that could cause crashes

### Dependencies
- Update ConnectBot sshlib (trilead-ssh2) from 2.2.48 to 2.2.50
- Update ConnectBot termlib from 0.3.11 to 0.3.13

## [1.11.0][1.11.0]

### Added
- Restore in-console session switching with preserved keyboard state and an optional swipe gesture
- Add controls for full IME mode and for choosing whether Ctrl and Alt shortcuts use direct terminal input or the IME
- Add profile-level support for iTerm2 and Kitty inline images, with off, per-session consent, and always-on policies
- Add font shaping and fallback for Arabic and other complex scripts
- Add improved rendering for combining characters, emoji sequences, box-drawing characters, and block characters
- Add Mosh transport support with configurable per-host server network timeouts
- Add action-based post-login automation to run sequence of prompts, inputs, delays, and port forward triggers
- Add direct navigation to edit a host's profile from the host editor screen
- Restore the optional Page Up and Page Down gesture in the console
- Add host list indicators for unread output and connections needing attention, including disconnect reasons
- Add richer session notifications, connection loss alerts, and per-session terminal bell muting

### Fixed
- Show bell notifications only while ConnectBot is not visible, and route bells through the currently visible console
- Keep the console visible when the network drops and correctly detect VPN connectivity while reconnecting
- Correctly copy terminal selections, including selections that cross the scrollback boundary
- Improve IME input handling for Hangul, backspaces, wide characters, cursor context, and paste actions
- Require bare domains detected as URLs to end at a token boundary
- Handle malformed terminal OSC input without exposing its payload in logs
- Close SSH sessions immediately on clean exit (such as Ctrl-D or exit command) instead of prompting to reconnect
- Fix SSH teardown race condition when receiving remote EOF
- Fix biometric RSA key authentication with Android Keystore by preferring RSA-SHA2 when servers omit signature algorithm advertisements
- Accept any MIME type when importing JSON configurations to support various document providers, and enforce a safe file size limit
- Reopen the software keyboard reliably when tapping the terminal
- Preserve terminal dimensions when reconnecting SSH sessions
- Keep background connection support enabled when notification permission is denied or connection alerts are disabled
- Hide the software keyboard before navigating away from the console
- Keep the title bar visible while the overflow menu is open without extending its timer when using terminal keys
- Limit nickname autofill to initial host creation so editing connection details does not overwrite existing nicknames

### Changed
- Improve terminal rendering performance with frame-aware updates and less work on the UI thread
- Unify editor screens (hosts, port forwards, pubkeys, profiles, palettes) with a floating save button, unsaved change tracking, discard confirmation, and improved keyboard handling
- Convert the port forward editor from a dialog to a full-screen editor
- Send terminal pixel dimensions in addition to rows and columns on resize
- Reduce network queries during startup by querying only the active network
- Show terminal keys by default and remove their text input button; text input remains available from the title bar
- Keep protocol selection and connection details visible in the host editor, with advanced options limited to IP version, password, and Mosh settings

### Translations
- Update translations
- Correct Indonesian SSH terminology and other machine and human translation errors

### Dependencies
- Update ConnectBot termlib from 0.1.0 to 0.3.11

## [1.10.9][1.10.9]

### Fixed
- Match stored SSH key types and Java provider algorithm names case-insensitively, while preserving case-sensitive SSH wire algorithm matching

### Translations
- Update translations

## [1.10.8][1.10.8]

### Added
- Make JSON import permissive, ignoring newer schema versions and unknown fields instead of failing
- Hook up keep screen on preference in console screen (fixing a regression in Compose migration)
- Restore URL scanning in console screen using termlib API
- Display server authentication banners, including safely linkified URLs, during "none" authentication
- Apply app-specific terminal shortcuts to input from software keyboards

### Fixed
- Expand known RSA host keys to also support SHA-2 algorithms (`rsa-sha2-512`, `rsa-sha2-256`) so servers that no longer support the older `ssh-rsa` algorithm can still negotiate successfully
- Fix punctuation matching for machine-translated strings and clean up translations (thanks @segfault-bilibili)
- Fix copying and exporting Ed25519 private keys in OpenSSH and PEM formats (thanks @Moret84)
- Avoid showing a duplicate `SHA256:` prefix in host key fingerprints
- Improve authentication banner layout so longer content has enough space

### Changed
- Clarify nickname behavior in host editor: expand host/port fields and only synchronize nickname with host/user details if they match "quick connect", avoiding synchronization when advanced options are expanded
- Update target SDK to 36 and compile SDK to 37

### Dependencies
- Bump dependencies (termlib to 0.1.0, sshlib to 2.2.48, Compose BOM, Gradle wrapper to 9.5.1, KSP, Spotless, Kotlin compiler plugin, actionlint, and other libraries)

## [1.10.7][1.10.7]
### Added
- Downloadable language packs to reduce install size; users can also download languages from Settings
- Source address field for port forwards
- Import private key from clipboard via text dialog
- Edit key nickname at import time
- Context menu paste in console screen

### Fixed
- Double press on special keys
- Disconnect host when deleting it
- Telnet connections no longer crash the app when violating internal contracts
- Warning shown when notification permission is denied, explaining background connection loss
- Scroll position no longer drifts when new output arrives while scrolled up in history
- Enter key now works correctly when typed as a newline character from some IMEs
- Clear scrollback (ESC[3J) now works correctly

### Changed
- Terminal rendering performance improved by only redrawing changed rows and aligning updates with vsync

## [1.10.6][1.10.6]
### Fixed
- Better network connection tracking for reconnects
- Japanese translation corrections
- More efficient terminal updates
- Support IMEs that use ACTION_MULTIPLE
- Respect Delete/Backspace key preference

## [1.10.5][1.10.5]
### Fixed
- Fixed the top bar appearing when touching terminal keys
- Added back some haptic feedback to arrow terminal keys
- Disconnect dialog now has a policy to only show when needed
- Only open URLs for destinations safe to open
- Console screen does not interpret touches as copy
- Dead key handling for hardware keyboards

### Added
- Double-click on console screen to select by word
- Context menu for copy button on console screen

### Changed
- Updated French translations (thanks @grenagt)

## [1.10.4][1.10.4]
### Fixed
- Console insets for API 29 were too large
- Encrypted keys now have password prompts
- Long pastes no longer drop characters
- Gaps in background at certain sizes
- External keyboards now work with non-US keymaps

### Added
- More character encodings in Profiles

## [1.10.3][1.10.3]
### Fixed
- More input fixes; all soft keyboards seem fixed
- Home key mapping corrected
- Legacy migration more tolerant of NULLs in database
- System bar color fixed in older API versions
- Color schemes update in profile editor after adding new scheme
- No crash when no https:// handler on device (e.g., Zebra devices)

### Changed
- Auto-correct disabled on custom font field

## [1.10.2][1.10.2]
### Fixed
- Control and other meta modifiers from IMEs are now working again

### Changed
- URL highlight from bare text disabled until fixed
- Bold-as-bright enabled by default (by nindanaoto)

## [1.10.1][1.10.1]
### Added
- Ability to select light/dark theme in settings
- More clickable URLs

### Fixed
- Non-ASCII characters (e.g., üé) can be typed again
- SSH host key rotation for RSA keys no longer crashes
- URLs with no handlers no longer crash

## [1.10.0][1.10.0]
### Added
- Complete rewrite the of the UI using Jetpack Compose
- Support for Biometric authentication for SSH keys (by nindanaoto)
- Support for ProxyJump (jump hosts) and chained jump hosts (by nindanaoto)
- Support for OSC 52 clipboard operations (by nindanaoto)
- Support for OSC 9;4 progress reporting (by nindanaoto)
- Downloadable fonts and local font support (by nindanaoto)
- Profile system for bundling terminal settings (by nindanaoto)
- Host configuration export/import via JSON (by nindanaoto)
- Support importing Ed25519 keys from PKCS#8/PEM format (by nindanaoto)
- Customization for shortcuts
- Dynamic colors support in theme
- IPv4/IPv6 setting for Hosts (by ppb2020)
- Optional biometric/PIN authentication on app launch
- OSC 8 hyperlink support
- In-app language switching in Settings
- Save login password per host
- Duplicate host option in host list context menu

### Changed
- Migrated database to Room
- Converted build system and codebase to Kotlin
- Updated terminal library; now using ConnectBot's termlib (w/ libvterm)
- Updated to new SSH library; now supports Post-Quantum Cryptography ML-KEM
- Public Key list now uses a FAB menu
- Allow multiple known keys per host to support key migration
- Color scheme settings moved under Profiles
- Network status messages shown as top banner (Snackbar) instead of terminal output
- Resizable floating text input dialog with various improvements
- ProxyJump now uses the jump host's own profile for host key verification

### Translations
- Update translations
- Localize color schemes, fonts, profiles, and more
- Support system per-app language settings

### Dependencies
- Update dependencies

## [1.9.13][1.9.13]
### Added
- Add database foreign key constraints with cascade deletes (by Steffen Heil | secforge)
- Add support for ChaCha20 cipher

### Changed
- Update targetSdkVersion to 35
- Convert the build system to Kotlin
- Opt out of edge-to-edge display for now

### Fixed
- Make PromptHelper more reliable

### Translations
- Update translations

### Dependencies
- Update dependencies

## [1.9.12][1.9.12]
### Changed
- Updated to API 34
- Set foreground service type to "remote messaging"

## [1.9.11][1.9.11]
### Fixed
- Fix Persistent notification no longer working (#1352) (by rcheze)

### Added
- Allow connecting to IPv6 Link-local addresses (by Antonis Kanouras)

### Changed
- Update to a newer sshlib with fixes for EdDSA providers in Google Play Services
- Configure Ed25519 key generation to use 255 bits
- Add reference to monochrome icon (by Niklas Höher)
- Improve Proguard rules by ignoring `@Nullable` annotations
- Upload native debug symbols during build
- Pin GitHub Actions to use macOS 13 to avoid emulator issues
- Pin all used GitHub Actions for improved security and reproducibility
- Improve and update CI/CD workflows

### Translations
- Add Turkmen translations
- Automated translation imports from Launchpad
- Fix translations export tool

### Dependencies
- Update dependencies

## [1.9.10][1.9.10]
### Fixed
- Allow underscores in the hostmask (by Brian J. Murrell)
- Fix click failure for emulated keys on Android > 12 when scrolling to max position (by Andreas Richter)
- Fix accidental size bloat in Play Store release build
- Fix issues with the remote signing workflow in CI/CD

### Changed
- Update sshlib to 2.2.22 for mitigation against the Terrapin attack
- Update sshlib to 2.2.23 to fix transitive dependencies from Tink
- Update the Android SDK to the newest version (targetSdkVersion 33)
- Update Android Gradle Plugin to 7.2.2
- Improve build configuration
- Improve CI/CD workflows
- Update translations installation workflow

### Added
- Monochrome app icon support (by JFronny)

### Translations
- Automated translation imports from Launchpad

### Dependencies
- Update dependencies

## [1.9.9][1.9.9]
### Fixed
- Fix text selection for certain font sizes (by Pavel Roskin)
- Fix lint warnings (by Hannes Achleitner)

### Changed
- Simplified code (by Hannes Achleitner)
- Update to Gradle 7.2
- Set compileSdkVersion to 31
- Simplify NDK (by Hannes Achleitner)
- Move to upstream android-emulator-runner
- Exclude accessibility testing (related to Espresso dependency update)

### Translations
- Updated some Finnish translations (by Perry Thompson)
- Automated translation imports from Launchpad
- Translation infrastructure updates (export with new CLDR, use new plurals from CLDR)

### Dependencies
- Update dependencies

## [1.9.8][1.9.8]
### Fixed
- Issue on some MediaTek phones where arithmetic errors show up
  when connecting using Ed25519.

## [1.9.7][1.9.7]
### Fixed
- Added support for rsa-sha2-512 by updating sshlib

## [1.9.6][1.9.6]
### Fixed
- Fixed crash when using tmux

## [1.9.5][1.9.5]
### Fixed
- This fixes an incompatibility with OpenSSH 7.8

## [1.9.0-alpha1][1.9.0-alpha1]
### Changed
- Major Material Design overhaul of UI.
- Improved cut-and-paste interface.

### Added
- Tabs are now used on large screens.
- Keyboard shortcuts and EULA in help menu.
- Terminal mouse support including mouse wheel.
- Full IPv6 host support.

### Removed
- No more intro wizard on first start.
- No more outdated physical or virtual keyboard instructions.

## [1.8.6][1.8.6] - 2015-08-24
### Fixed
- Crash due to no grantpt symbol in newer NDK was fixed.

## [1.8.5][1.8.5] - 2015-08-11
### Added
- Mouse support for right click and selection and mouse wheel
  (third button) to paste.
- Hot keys for keyboard including Ctrl - and Ctrl + for decreasing
  and increasing font resolution and Ctrl Shift V for pasting.
- Running notification now has a "disconnect all" button to
  quickly close all connections.
- Support for all ABIs including x86, MIPS, aarch64.

### Changed
- Default RSA key size is now 2048 bits.
- New soft keypad including directional arrows.
- Moved from ViewFlipper to ViewPager for better swipe handling in
  the console.

### Fixed
- Pubkeys now have the correct strength listed in the pubkey list.
- EC key operations would fail on some devices.
- Connecting to a host from the host list no longer asks which
  app you want to use.
- The text in the entropy gathering dialog is now scaled correctly.
- Touch slop was not correctly scaled when determining dragging.

## [1.8.4][1.8.4] - 2015-04-19
### Fixed
- Key exchange and host key algorithm preference order was not being
  respected.
- ECDH would sometimes fail because the shared secret would be encoded
  as a negative integer.
- DSA host key support was broken from the beginning of the v1.8 series.
- Connections would sometimes close when leaving ConnectBot.
- Telnet port range too high will no longer cause crashes.

### Added
- More context is given for failures to connect via SSH which should
  reveal why a host might be incompatible with ConnectBot.
- SSH key exchange algorithm will now be printed upon connection.
- All addresses for a particular host will be tried when connecting
  (including IPv6).

## [1.8.3][1.8.3] - 2015-04-02
### Fixed
- Only enable EC support when the device supports it.
- Default font size scales with the device display density.
- Color picker scales correctly depending on device density.
- Color picker color numbers are now localized


[1.11.1]: https://github.com/connectbot/connectbot/compare/v1.11.0...v1.11.1
[1.11.0]: https://github.com/connectbot/connectbot/compare/v1.10.9...v1.11.0
[1.10.9]: https://github.com/connectbot/connectbot/compare/v1.10.8...v1.10.9
[1.10.8]: https://github.com/connectbot/connectbot/compare/v1.10.7...v1.10.8
[1.10.7]: https://github.com/connectbot/connectbot/compare/v1.10.6...v1.10.7
[1.10.6]: https://github.com/connectbot/connectbot/compare/v1.10.5...v1.10.6
[1.10.5]: https://github.com/connectbot/connectbot/compare/v1.10.4...v1.10.5
[1.10.4]: https://github.com/connectbot/connectbot/compare/v1.10.3...v1.10.4
[1.10.3]: https://github.com/connectbot/connectbot/compare/v1.10.2...v1.10.3
[1.10.2]: https://github.com/connectbot/connectbot/compare/v1.10.1...v1.10.2
[1.10.1]: https://github.com/connectbot/connectbot/compare/v1.10.0...v1.10.1
[1.10.0]: https://github.com/connectbot/connectbot/compare/v1.9.13...v1.10.0
[1.9.13]: https://github.com/connectbot/connectbot/compare/v1.9.12...v1.9.13
[1.9.12]: https://github.com/connectbot/connectbot/compare/v1.9.11...v1.9.12
[1.9.11]: https://github.com/connectbot/connectbot/compare/v1.9.10...v1.9.11
[1.9.10]: https://github.com/connectbot/connectbot/compare/v1.9.9...v1.9.10
[1.9.9]: https://github.com/connectbot/connectbot/compare/v1.9.8...v1.9.9
[1.9.8]: https://github.com/connectbot/connectbot/compare/v1.9.7...v1.9.8
[1.9.7]: https://github.com/connectbot/connectbot/compare/v1.9.6...v1.9.7
[1.9.6]: https://github.com/connectbot/connectbot/compare/v1.9.5...v1.9.6
[1.9.5]: https://github.com/connectbot/connectbot/compare/v1.9.4...v1.9.5
[1.9.0-alpha1]: https://github.com/connectbot/connectbot/compare/v1.8.6...v1.9.0-alpha1
[1.8.6]: https://github.com/connectbot/connectbot/compare/v1.8.5...v1.8.6
[1.8.5]: https://github.com/connectbot/connectbot/compare/v1.8.4...v1.8.5
[1.8.4]: https://github.com/connectbot/connectbot/compare/v1.8.3...v1.8.4
[1.8.3]: https://github.com/connectbot/connectbot/compare/v1.8.2...v1.8.3
