# gelismisharita v0.1: release audit (26 Dec 2026)

## Verdict: NO-GO for release
OK to push to a branch so CI can do the first real build.

Blocking a release:
1. No Fabric Loom build has run (Fabric, Mojang and Maven Central were unreachable from the audit machine).
2. No in-game run. Draw order against Xaero's minimap is unknown: if Xaero draws later, it hides the overlay.
3. Minimap position, size, shape and zoom are hand-set in config and do not follow Xaero.

## What was checked
- All sources compile with JDK 21 against hand-written API stubs (this is not a Loom build).
- 62 of 66 referenced Minecraft members match Yarn 1.21.4 branch descriptors. The other 4
  (NativeImage.close, Identifier.toString, InputUtil.Type.KEYSYM, SkinTextures.texture) are
  inherited or auto-named and not listed in the mapping sources. Visibility was not checked.
- Fabric API event signatures read from the fabric 1.21.4 branch (0.119.4).
- 41 unit and end-to-end checks against a local HTTP server, the stubs and fake Xaero classes.
- Xaero names come from XaeroPlus (1.21.4 branch), not from Xaero's jars.
- build.gradle parsed and processResources ran with the Loom plugin and dependencies removed.
- Wrapper JAR and distribution SHA-256 match Gradle's published 8.10 values.
- PRBM header and texture-id collision bugs were reproduced on the original code.
  The other findings come from reading the code.

## Bugs
| # | Severity | Where | Root cause | Fix |
|---|----------|-------|------------|-----|
| 1 | Blocker | repository | No build files, mod metadata or wrapper; 11 referenced types missing (TileScheme was not on the request list) | Added |
| 2 | Critical | MinimapOverlay static source fields | Never assigned, so no tile is ever requested | Sync from the active profile |
| 3 | High | TileService.requestTile | Source-change check compares a value that is part of the map key, so it is never true | Compare a Source record, then reset() |
| 4 | High | TileService.cachePath | Cache ignores URL, world, map and scheme, and never expires | Hashed directory per source, 5 min TTL, stale fallback |
| 5 | High | TileService texture ids | Record hashCode collides for nearby tiles; reloading an id destroys the new texture | Sequence counter |
| 6 | High | TileOverlay.draw | setShaderColor is reset before the batched draw flushes, so opacity is ignored | ARGB colour argument of drawTexture |
| 7 | High | MinimapTileLayer, MinimapRegionLayer | Visible bounds ignore rotation; corners go blank | MinimapProjection.visibleWorldBounds |
| 8 | High | MinimapOverlay scissor | Round minimap clipped with a square | Banded scissor (ShapeClipper.clipRects) |
| 9 | High | MinimapTileLayer tile math | squaremap zoom reversed and 128 instead of 512 blocks; BlueMap map size invented | TileScheme owns per-provider math |
| 10 | Medium | TileService eviction | States without a texture are never removed and defeat the 256 cap | Evict idle states |
| 11 | Medium | TileService loading flag | Released before the texture exists: duplicate loads and textures | Held until upload |
| 12 | Medium | TileService.close, upload | Late uploads register textures after eviction or close; submit after close throws | closed flag, state identity check |
| 13 | Medium | TileService decode failure | No cooldown and the bad PNG stays cached: retried every frame | Delete file, cool down |
| 14 | Medium | TileService.fetchAndCache | Caches the downloaded bytes, which can be gzip, not the PNG | Write pngBytes |
| 15 | Medium | TileService.downloadUrl | Timeout ends at headers; a stalled body pins a thread | Body watchdog |
| 16 | Medium | TileService limits | Unbounded image dimensions and download queue | 4096 px limit, 256-entry queue |
| 17 | Medium | PrbmConverter.looksLikePrbm | Version and flags bytes swapped; real BlueMap files reported invalid | Byte 0 = version, byte 1 = flags |
| 18 | Medium | MinimapTileLayer size | Integer size and averaged X/Y calibration: seams and drift | Float scale per axis |
| 19 | Medium | LivePlayerOverlay head rotation | Missing pi: heads upside down | MinimapProjection.headingRotation |
| 20 | Medium | MinimapOverlay, LivePlayerOverlay | tickDelta passed but unused: jitter | Interpolated position and yaw |
| 21 | Medium | PoiOverlay | Custom POIs are stored but never drawn | Draw PoiStore.snapshot() |
| 22 | Medium | WaypointOverlay.renderWaypoints | Never set to true | Config showXaeroWaypoints; force alpha |
| 23 | Medium | MinimapOverlay | Overworld tiles drawn in the Nether and End | Profile dimension gate |
| 24 | Medium | MinimapOverlay | No own-player marker; tiles can cover Xaero's arrow | Draw it last |
| 25 | Medium | PoiStore.flushIfDirty | A runtime exception escapes into the client tick after dirty is cleared; a failing disk retries 20 times a second | Catch, back off, reject NaN |
| 26 | Medium | PoiPersistence.load | A read error is treated as corruption; a failed backup leads to overwrite | Separate cases; disable saving |
| 27 | Medium | build.yml | v4 actions declare Node 20, which GitHub scheduled for removal from runners in autumn 2026 | checkout/setup-java v5, upload-artifact v6, wrapper-validation v5 |
| 28 | Low | GelismisHaritaClient AFTER_INIT | Class-name prefix also matches other GuiMap* screens | Exact class or subclass |
| 29 | Low | GelismisHaritaClient render callbacks | Full stack trace every frame on failure | Once per 10 s |
| 30 | Low | GelismisHaritaClient | No cleanup on disconnect | DISCONNECT handler |
| 31 | Low | TileService shutdown | Texture destroys queued with recordRenderCall may never run | MinecraftClient.execute |
| 32 | Low | MinimapRegionLayer | 1 px border drawn 2 px | Fixed |
| 33 | Low | MinimapTileLayer range | ceil on the upper index requests an extra row and column | floor |
| 34 | Low | WorldMapRegionLayer | 64-line cap covers only part of a zoomed-out screen | Skip when lines are under 4 px apart |
| 35 | Low | TopBar | Off screen for a top-edge minimap; prints the full URL, including any token | Flip below; host only |
| 36 | Low | ConfigMigrator | Catches only JsonParseException | Catch RuntimeException |
| 37 | Low | PrbmConverter gzip | Over-limit reported as invalid header | SIZE_EXCEEDED |
| 38 | Low | LivePlayerOverlay | Sneaking players shown on the map | Hidden |
| 39 | Low | PlayerHeadIcon, lang | No hat layer; no en_us.json | Added |

## Assumptions to confirm
- Everything in the 11 new types was designed from call sites; compare with any earlier versions you have.
- Config lives at config/gelismisharita/config.json. If v0 used another path or key names, migration will not find it.
- Xaero's world map `scale` is in framebuffer pixels per block.
- The Fair-Play mod id is `xaerominimapfair` (live players are disabled there).
- fabric.mod.json says All-Rights-Reserved as a placeholder. Choose a license; there is no icon.

## Not fixed
- Xaero geometry is manual (see blocker 3).
- Waypoints are not rescaled between dimensions; POIs are not separated by server or dimension.
- The overlay hides while any screen is open, including chat.
- showPlayers defaults to true (existing behaviour). Many servers restrict player radar.

## Verify before pushing
    java -version                                  # 21
    sha256sum gradle/wrapper/gradle-wrapper.jar    # 2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046
    chmod +x gradlew
    ./gradlew --version                            # Gradle 8.10
    ./gradlew build --stacktrace --no-daemon
    grep -rnE '^\s*import\s+(static\s+)?xaero\.' src   # no output
    unzip -p build/libs/gelismisharita-0.1.0.jar fabric.mod.json | grep '"version"'
    git checkout -b audit/v0.1-closure
    git add -A && git update-index --chmod=+x gradlew
    git status
    git commit -m "Close missing files and fix audit findings"
    git push -u origin audit/v0.1-closure          # then open a PR: CI ignores pushes to this branch

## In-game check (normal Fabric 1.21.4 instance with Fabric API and Xaero's mods)
1. Overlay appears above Xaero's minimap and lines up after calibration.
2. Turning rotates the map correctly, with north lock on and off.
3. opacity visibly changes; circle shape stays inside the frame.
4. World map grid sits on 512-block boundaries at several zooms.
5. With showXaeroWaypoints on, waypoints appear; no "Cannot read Xaero" in the log.
6. F1, reconnect and quit produce no errors.

## Regenerating the wrapper (already included)
    gradle wrapper --gradle-version 8.10 --distribution-type bin \
      --gradle-distribution-sha256-sum 5b9c5eb3f9fc2c94abaea57d90bd78747ca117ddbbf96c859d3741181a12bf2a
