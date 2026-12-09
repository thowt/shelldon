# Branding

- `source/turtle-original.png`: the turtle as delivered by the owner (432x432, transparent).
- `build_icon.py`: turns it into the launcher layers in `app/src/main/res/`: removes the baked-in
  floor shadow, scales the turtle into the adaptive-icon safe zone, builds the monochrome layer for
  themed icons and the legacy (pre-Android 8) icons.
- `make_internal_icon.py`: makes the internal build's icon (`app/src/internal/res/`) from the release
  icon: the greens move to orange-red, the belly, the `#` and the eyes stay. Run it from the repository
  root after `build_icon.py` whenever the release icon changes.
- `shelldon-icon-512.png`: 512 px store artwork. `icon-preview.png`: how the layers look under a
  circle and a squircle mask, plus the themed (monochrome) variant.

Background colour is `#0C1916` (see `drawable/ic_launcher_background.xml`).

Provenance: the turtle artwork was made with an AI image tool and handed over for this project. The owner
had the idea and decided how it should look (the owner's statement, 2026-12-09). The artwork is not ConnectBot's and is not taken from any
existing mascot.

Provenance record (`docs/NAME-AND-ICON.md` explains why each line matters):

- Tool and model: ChatGPT (OpenAI), named by the owner on 2026-12-09; the model is not recorded
- Date generated: on or before 2026-11-16, when the icon was decided (`docs/PLAN.md`); the exact date is
  not recorded
- Terms in force that day (URL and saved copy): no copy saved yet. Read on 2026-12-09 (<https://openai.com/policies/terms-of-use/>,
  EU version: <https://openai.com/policies/dec-2024-eu-terms/>): the user owns the output, as between the
  user and OpenAI and to the extent the law permits. The terms bar representing output as human-generated
  when it was not; this file says plainly that the icon is AI-generated. Save a dated copy of the terms.
- Prompt or export kept: _not recorded yet_
- Reverse image search: TinEye, 2026-12-09, no match for the original turtle (done by the owner)

**Licence: Apache-2.0**, the same as the project (decided by the owner on 2026-12-09). It covers the artwork
in this folder and the icon resources made from it, to the extent any rights exist in them: how far
copyright protects AI-assisted artwork differs between countries (`docs/NAME-AND-ICON.md`, section 3).
Apache-2.0 section 6 gives no right to use the project's name or marks.

Branding policy (takes effect when the owner merges the pull request that adds it): the name "Shelldon SSH"
and the turtle with the `#` identify this project's own builds. A fork that changes the code should use
its own name and icon, as F-Droid asks of forks too. Unmodified redistribution may keep them. This is a
statement of intent, not a trademark registration, and it grants no right to the ConnectBot name or logo.
