# Patch Notes (gelismisharita-fixed)

- TileService.java: Added Accept-Encoding: gzip and GZIPInputStream decompression in download().
- TopBar.java: Removed duplicate nested if (!menuMayBeOpen) block.
- RegionParser.java: Fixed PALETTE entry 0x7DDC74 -> 0xFF7DDC74.
- ProviderSupport.java: Cleaned mojibake sequences in plainText().

## Not blindly applied from pasted draft
- `MinimapOverlay.java`: Kept `XaeroBridge.isWorldMap(client.currentScreen)` guard so the HUD minimap overlay does not draw over the full-screen world map.
- `TileScheme.java`: Kept `blueMapPath` intact; verify your BlueMap version/tile layout before changing path encoding.
- `ConfigScreen.java`: Kept `removed()` calling `config.save()` without adding an unused `saveFailed` assignment.
