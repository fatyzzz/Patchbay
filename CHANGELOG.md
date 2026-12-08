# Changelog

Changes to Patchbay Mod Loader, newest first. Mods have their own notes on the [Mods releases page](https://github.com/shaboogen-dev/Mods/releases). Versions before 0.36.0-dev.13 were test builds; their notes are on the [releases page](https://github.com/shaboogen-dev/Patchbay/releases).

## 0.36.0-dev.17-fz.3 (8 Dec 2026, fork fatyzzz/Patchbay)

### Added

- **Mod variants for other Bitwig builds:** a mod may ship more builds of itself in `variants/<build-key>/` (for example `variants/macos-6.2-Beta-1/`), each a complete `mod.json` with its `helper.jar`. The loader uses the root build when it is available on the installed Bitwig, else the first available variant, newest Bitwig first. A mod without `variants/` loads exactly as in fz.2. See `docs/sdk/mods.md` (Running on several Bitwig versions).
- **Framework: Preferences** and **Framework: Panels** ship a Bitwig 6.2 Beta 1 variant: 6.2 removed members they call (a two-argument sidebar call; the per-type meta classes of floating and single panel layouts). Their 6.1 builds are unchanged.

## 0.36.0-dev.17-fz.2 (5 Dec 2026, fork fatyzzz/Patchbay)

### Changed

- **Map by jar identity:** when no installed map has the SHA-256 of bitwig.jar (a re-packed or patched jar of a supported build), the loader reads the version and revision the jar logs at start-up and its platform, and uses the map whose target build in `builds.json` has that `bitwig_revision`. Without a revision in the map it uses the map for the same version, only for a version with a patch number (6.1.7, not 6.1: an early-access 6.1 and the released 6.1 both say 6.1) and only when exactly one map has it. Otherwise preparation stops as before, naming the version and revision. The prepared runtime is still keyed by the jar's real SHA-256. A jar whose hash a map has is handled exactly as in fz.1.

## 0.36.0-dev.17-fz.1 (4 Dec 2026, fork fatyzzz/Patchbay)

### Changed

- **Faster preparation:** a cold Load of 64 mods takes about 7 s instead of about 37 s (macOS, Apple silicon). The classfile tools keep their parsed remap map and Bitwig class hierarchy between runs, each tool jar is loaded once per preparation, and helper remaps and class transforms run in parallel. Results are collected in the same order, so the prepared runtime and the reports are byte for byte the same as 0.36.0-dev.17's. `BML_TOOLS_IN_PROCESS=0` runs every tool as its own Java process, one at a time, as a fallback.
- Otherwise the same as 0.36.0-dev.17.

## 0.36.0-dev.17 (20 Nov 2026)

### Added

- **Framework: Actions and Menus 0.9.0-dev.4:** `bml.actions.Clicks` lets a mod give a button Shift-, Ctrl/Cmd- or Alt-click actions with their own text in the status bar hint, change that text as a setting changes, and set the text of the button's plain click. Clicks keep working as Bitwig's own.
- **For modders:** a hook can run at every return of its method, not only the last one: `"returns": "all"` in the manifest, or `@Hook(..., allReturns = true)` with the mod kit (0.1.0-dev.2). Hooks without it work exactly as before. The modder guide now says exactly which return each hook acts on.

## 0.36.0-dev.16 (15 Nov 2026)

### Fixed

- **macOS:** Load no longer fails with `Invalid map package directory: …/maps/.DS_Store`. Finder creates that hidden file when you open the `maps` folder (for example with **Open Folder** on the Maps page). Patchbay now ignores hidden files and system files (`.DS_Store`, `._` files, `Thumbs.db`, `desktop.ini`) in `maps`, when preparing, on the Maps page and in **Import Map…**. A changed `.DS_Store` also no longer makes Patchbay prepare again.
- **Windows:** with many mods ticked, preparing could fail with `CreateProcess error=206` (the command line got too long). Patchbay now passes the list in a file instead.
- The map tools in `map-tools/` skip the same hidden files.

## 0.36.0-dev.14 (14 Nov 2026)

### Fixed

- **Windows:** Patchbay starts even when Windows' own folders are missing from PATH. Before, it stopped with `'findstr' is not recognized` and then said no Java was found.

## 0.36.0-dev.13 (14 Nov 2026)

### Added

- **Add Mod…** on the Mods page installs mod ZIPs, several at once (also Ctrl+O / Cmd+O, or drag ZIPs onto the window). Each ZIP is checked before anything is written, and a bad one is refused with the reason. Adding a newer version of an installed mod asks first, and keeps its tick and settings.
- **Disable Mod:** right-click a mod to set it aside without deleting it. **Show → Disabled** lists it again.

### Changed

- **Patchbay ships without mods.** The download holds the loader and the ten frameworks. Each mod is its own ZIP on the Mods releases page, along with a ZIP of every mod.
