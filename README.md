# SeedMap (Fabric)

In-game Chunkbase-style map for your current single-player world.
Press **J** to open. Drag to pan, scroll to zoom, **S** toggles slime chunks, **T** toggles structures, **R** rescans.

- Slime chunks: exact Java Edition algorithm (Overworld only).
- Structures: uses the game's own StructurePlacement rules, so every vanilla, datapack and modded structure shows up.
- Hover a marker to see its id and block coordinates.

## UI
Chunkbase-style: feature toggle bar with item icons (All / None buttons), biome-coloured map,
Overworld / Nether / End buttons, right-click to drop a marker (popup shows X, Z, biome; press C to copy),
X/Z + Go box, Grid toggle, and a Keybinds button.
Rebind the open key in Options > Controls > Key Binds > SeedMap (default J). The same key closes the map.
Structures show when the view is under ~5000 blocks wide; zoom in to see them.

## Build without installing anything (GitHub)
Push this folder to a GitHub repo, open the Actions tab, run "build", and download the `seedmap-jar` artifact.
(Fill in `gradle.properties` first.)

## Search
Type in the box (top right) and press Enter. Matches by name, e.g. `cherry`, `village`, `diamond`.
Searches a 1000x1000 block area (500 blocks each way) around the player and lists the nearest
results with coordinates; click one to jump the map to it.
- Biomes: sampled every 16 blocks at sea level (cave biomes are not searched).
- Structures: same placement rules as the map.
- Ores: only chunks the game already has generated/loaded (ore placement can't be predicted
  without generating terrain), so explore first. Shows X,Y,Z.

## Build
1. Open https://fabricmc.net/develop, pick your Minecraft version, and copy the values
   (loader, loom, fabric api) into `gradle.properties`.
2. Run `gradle wrapper` once (needs Gradle installed), then `./gradlew build`.
3. The jar is in `build/libs/seedmap-1.0.0.jar`. Drop it in your mods folder.

## Publish on Modrinth
Create a project, upload `seedmap-1.0.0.jar`, set loader = Fabric, game version = yours,
side = Client. Requires Fabric API.

## Known limits
- Single-player / LAN host only (needs the integrated server's world generator).
- Structure biome check is approximate (chunk-centre biome), so a few markers can be false positives.
- Not compiled here: Minecraft's API names change between versions. If the build complains,
  the likely spots are `Identifier`, `KeyMapping.Category`, `GuiGraphics`, and the `MouseButtonEvent`/`KeyEvent` signatures.
