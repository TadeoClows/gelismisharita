# gelismisharita v0.2.0 Phase 1/2 Patch Bundle

Bu ZIP, 3. analizdeki bulgulara dayanarak hazırlanmış yama dosyalarını içerir:
1. WorldMap için eksik olan `WorldMapTileLayer.java` (501x1002 / BlueMap uyumlu toplama ve çizim).
2. Dimension eşleşmesi için `DimensionMatch.java` (`minecraft:overworld` / `overworld` / boş toleransı).
3. HUD render sırası için opsiyonel `InGameHudMixin.java` ve `gelismisharita.mixins.json`.
4. `patches/phase1_2_changes.diff` — `MinimapOverlay`, `TileService`, `ProviderRegistry`, `WebMapEditScreen`, `WebMapDetector`, `WebMapProfile` ve `GelismisHaritaClient` için referans yama.

Not: `XaeroBridge` ve `WorldMapTileLayer` Mixin kısımları önceki analizdeki `[varsayılan]` imzalara dayanır; derleme öncesi kendi sınıf imzalarınla kontrol et.
