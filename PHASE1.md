# Phase 1 (v0.2.0)

## Behaviour changes
- **Profiles:** K or the world map "Web Maps" button opens the switcher. Every switch, save or
  delete drops in-memory tiles and cooldowns, then saves with AtomicFiles. The disk cache stays:
  it is keyed by scheme, URL, world and map, and expires after 5 minutes.
- **Active profile:** the selected one if it has a usable URL, else the first in file order that
  does. URLs without a scheme get https://.
- **Migration:** legacy key aliases are mapped on raw JSON and the original is copied to
  `config.json.pre-migrate-*.bak`. The aliases are guesses; no v0 file was available.
  v0.1's migrator rewrote v0 files without a backup, dropping keys it did not know.
- **Self marker:** `selfMarkerMode`, default AUTO_HIDE_WITH_XAERO. The overlay only runs with
  Xaero's minimap loaded, so the default currently never draws an arrow.
  A 9 px hole in the tiles keeps Xaero's indicator visible.
- **Fixed from v0.1:** Dynmap tiles were one base tile off north-south (32 blocks at scale 4).

## Automated checks (stubs, not a Loom build)
83 checks (41 earlier, 42 new) with a local HTTP server and fake Xaero classes.

## Build
    ./gradlew build --stacktrace --no-daemon     # build/libs/gelismisharita-0.2.0.jar

## In-game test steps
Back up `config/gelismisharita/` first. Replace the 0.1.0 jar.

| # | Do | Expect |
|---|----|--------|
| 1 | Start with your existing config | Saved URL still selected, or top bar says no source. Check for a .bak if keys were migrated |
| 2 | In a world, press K | Switcher opens (rebind in Controls if K is taken) |
| 3 | Add, then Preset until "diyojennw", then Detect and test | Two lines: server type and world/map, then "Tile OK: ...". On failure note both lines |
| 4 | Save and use | Tiles appear without restarting; top bar shows name and host |
| 5 | Compare a coast or road with Xaero's terrain | Lines up after setting `minimap.pixelsPerBlock`, size and margins |
| 6 | Look at the minimap centre | Only Xaero's + indicator, no white arrow, no tile over it |
| 7 | Set selfMarkerMode to ALIGN_OVER_XAERO, restart | White arrow exactly over the + |
| 8 | Switch profiles repeatedly | Old tiles vanish at once; new source loads |
| 9 | Press M, click "Web Maps", then Done | Button does not cover Xaero's controls; returns to the map |
| 10 | Edit a profile, resize the window | Fields keep their text; Delete needs two clicks |
| 11 | Open the switcher | Background is dimmed, labels are sharp |
| 12 | Quit and check the log | No "gelismisharita" errors, no "Cannot read Xaero" |

If step 6 shows a small square of Xaero's map at the centre and Xaero draws above the overlay
anyway, set `xaeroIndicatorCutout` to 0.
