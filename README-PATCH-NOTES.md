# gelismisharita - Final Patched Bundle (Phases 4-7 + Closure Fixes)

Included improvements:
- MinimapProjection: single 2x2 rotation SSoT, innerSize/2.0 mask/scissor alignment.
- TileOverlay & PlayerHeadIcon: Yarn 1.21.4 RenderLayer::getGuiTextured overloads.
- MinimapOverlay & GelismisHaritaClient: tickDelta threading, verified HudRenderCallback / ScreenEvents signatures, CLIENT_STOPPING cleanup.
- ConfigMigrator: raw JSON v0 -> v1 migration without ModConfig.load() side effects.
- PrbmConverter & ProviderRegistry: honest PRBM 3.x inspection/rejection without fabricating PNG bytes.
- TileService: UNSUPPORTED_TTL_MILLIS (10m), source-switch retry, cooldown reset, stale cache cleanup, PNG-only disk persistence.
- PoiPersistence & PoiStore: atomic pois.json persistence, corrupt-file backup, drain-before-flush + double-flush on close().
- .github/workflows/build.yml: wrapper validation without setup-gradle conflict.

Build: `./gradlew build --stacktrace --no-daemon` (JDK 21, Gradle 8.10, Loom 1.8.13).
The wrapper is included. See AUDIT.md for the bug list and release blockers.

## Configuration: config/gelismisharita/config.json
Written on first start. Edit with the game closed (the toggle key rewrites the file).

- `profiles.<name>`: `provider` (dynmap, dynmap_hier, squaremap, bluemap, bluemap_3x),
  `baseUrl` (empty = no tiles), `world`, `mapId`, `dimension`, `dynmapPixelsPerBlock`,
  `opacity`, `scaleX/Y`, `offsetX/Y`.
- `minimap`: `shape`, `corner`, `size`, `marginX`, `marginY`, `pixelsPerBlock`, `lockNorth`.
  These must be matched to your Xaero minimap by hand; they are NOT read from Xaero.
- `showPlayers`, `showXaeroWaypoints`, `showTopBar`, `worldMapGridVisible`.
- `selfMarkerMode`: OFF, AUTO_HIDE_WITH_XAERO (default), ALIGN_OVER_XAERO, ALWAYS.
- `xaeroIndicatorCutout`: GUI pixels left untouched at the centre (default 9, 0 disables).

Profiles can be switched, added and tested in game: press K, or use "Web Maps" on Xaero's
world map. Phase 1 changes and test steps are in PHASE1.md.

## Server requirements
- Dynmap: a top-down (`iso_S_90_*`) map with `image-format: png` (Dynmap defaults to jpg).
- squaremap: default `zoom.maximum: 3`.
- BlueMap: the low-res PNG layer with the default 500-block tile size.
