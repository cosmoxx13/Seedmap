package com.example.seedmap;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Chunkbase-style seed map: biome colours, feature toggles, markers, search, dimensions. */
public class SeedMapScreen extends Screen {
    // ---- persisted for the session ----
    private static final Set<String> ENABLED = new HashSet<>();
    private static boolean gridLines = false;
    static { for (var c : Features.ALL) ENABLED.add(c.key()); }

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "seedmap-worker");
        t.setDaemon(true);
        return t;
    });

    // ---- world ----
    private ServerLevel level;
    private long seed;
    private BiomeCache.Store store;

    // ---- view (block coordinates) ----
    private double cx, cz;
    private double ppb = 0.6; // pixels per block
    private int mapL, mapT, mapR, mapB;
    private boolean dragging;

    // ---- cached data (written by worker, read by render) ----
    private record ScanData(ResourceKey<Level> dim, int minCX, int minCZ, int maxCX, int maxCZ, List<StructureScanner.Hit> hits) {}
    private volatile ScanData scan;
    private volatile boolean scanBusy;
    private long lastCheck;

    // ---- UI ----
    private EditBox searchBox, xBox, zBox;
    private int featBw = 88, featBh = 18, featTop = 24;
    private final List<int[]> featRects = new ArrayList<>();
    private volatile List<Search.Result> results = List.of();
    private volatile String status = "";
    private static final int ROW_H = 11, LIST_MAX = 12, PANEL_W = 210;

    private int[] marker;
    private String markerBiome = "";
    private List<String> hoverLines = List.of();

    public SeedMapScreen() {
        super(Component.literal("SeedMap"));
    }

    // =====================================================================
    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) { onClose(); return; }
        if (level == null) {
            level = server.getLevel(mc.player.level().dimension());
            if (level == null) level = server.overworld();
            seed = server.overworld().getSeed();
            cx = mc.player.getX();
            cz = mc.player.getZ();
        }
        store = BiomeCache.get(level);

        int x = 6;
        x = dimButton(x, "Overworld", Level.OVERWORLD);
        x = dimButton(x, "Nether", Level.NETHER);
        x = dimButton(x, "End", Level.END);
        addRenderableWidget(Button.builder(Component.literal("All"), b -> { for (var c : Features.ALL) ENABLED.add(c.key()); })
            .bounds(x + 8, 4, 30, 16).build());
        addRenderableWidget(Button.builder(Component.literal("None"), b -> ENABLED.clear())
            .bounds(x + 40, 4, 36, 16).build());

        featRects.clear();
        int perRow = Math.max(1, (width - 12) / (featBw + 2));
        for (int i = 0; i < Features.ALL.size(); i++) {
            featRects.add(new int[]{6 + (i % perRow) * (featBw + 2), featTop + (i / perRow) * (featBh + 2), featBw, featBh});
        }
        int rows = (Features.ALL.size() + perRow - 1) / perRow;
        mapT = featTop + rows * (featBh + 2) + 4;
        mapB = height - 26;
        mapL = 6;
        mapR = width - 6;

        int by = height - 22;
        searchBox = new EditBox(font, 6, by, 170, 18, Component.literal("Search"));
        searchBox.setMaxLength(48);
        searchBox.setHint(Component.literal("Search biome / structure / ore"));
        addRenderableWidget(searchBox);
        addRenderableWidget(Button.builder(Component.literal("Find"), b -> doSearch()).bounds(180, by, 34, 18).build());

        xBox = new EditBox(font, 236, by, 54, 18, Component.literal("X"));
        xBox.setHint(Component.literal("X"));
        zBox = new EditBox(font, 294, by, 54, 18, Component.literal("Z"));
        zBox.setHint(Component.literal("Z"));
        addRenderableWidget(xBox);
        addRenderableWidget(zBox);
        addRenderableWidget(Button.builder(Component.literal("Go!"), b -> goTo()).bounds(352, by, 32, 18).build());

        addRenderableWidget(Button.builder(Component.literal(gridLines ? "Grid: On" : "Grid: Off"), b -> {
            gridLines = !gridLines;
            b.setMessage(Component.literal(gridLines ? "Grid: On" : "Grid: Off"));
        }).bounds(392, by, 58, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Keybinds"), b -> openKeybinds()).bounds(454, by, 56, 18).build());

        if (status.isEmpty()) status = "Search a biome, structure or ore (e.g. cherry, village, diamond)";
    }

    @Override
    public void onClose() {
        if (store != null) BiomeCache.saveAsync(store);
        super.onClose();
    }

    private int dimButton(int x, String label, ResourceKey<Level> dim) {
        int w = font.width(label) + 12;
        addRenderableWidget(Button.builder(Component.literal(label), b -> switchDim(dim)).bounds(x, 4, w, 16).build());
        return x + w + 2;
    }

    private void switchDim(ResourceKey<Level> dim) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        ServerLevel l = server.getLevel(dim);
        if (l == null) return;
        if (store != null) BiomeCache.saveAsync(store);
        level = l;
        store = BiomeCache.get(l);
        scan = null;
        results = List.of();
        marker = null;
        var p = Minecraft.getInstance().player;
        if (p != null && p.level().dimension() == dim) { cx = p.getX(); cz = p.getZ(); }
        else { cx = 0; cz = 0; }
    }

    private void openKeybinds() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(this, mc.options));
    }

    private void goTo() {
        try {
            cx = Double.parseDouble(xBox.getValue().trim());
            cz = Double.parseDouble(zBox.getValue().trim());
            marker = new int[]{(int) cx, (int) cz};
            markerBiome = biomeAt(marker[0], marker[1]);
        } catch (NumberFormatException ignored) {
            status = "Enter numbers in X and Z";
        }
    }

    // =====================================================================
    private String biomeAt(int x, int z) {
        return BiomeCache.biomeId(level, x, z);
    }

    private static String pretty(String id) {
        String s = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        StringBuilder sb = new StringBuilder();
        for (String w : s.split("_")) if (!w.isEmpty()) sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        return sb.toString().trim();
    }

    private static int lodFor(double ppb) {
        double need = 4.0 / ppb;
        for (int i = 0; i < BiomeCache.LOD_COUNT; i++) if (BiomeCache.bpc(i) >= need) return i;
        return BiomeCache.LOD_COUNT - 1;
    }

    private void queueTiles(BiomeCache.Store st, int lod, double minX, double maxX, double minZ, double maxZ, int margin) {
        int tb = BiomeCache.T * BiomeCache.bpc(lod);
        int x0 = Math.floorDiv((int) Math.floor(minX), tb) - margin, x1 = Math.floorDiv((int) Math.floor(maxX), tb) + margin;
        int z0 = Math.floorDiv((int) Math.floor(minZ), tb) - margin, z1 = Math.floorDiv((int) Math.floor(maxZ), tb) + margin;
        final int ccx = Math.floorDiv((int) Math.floor(cx), tb), ccz = Math.floorDiv((int) Math.floor(cz), tb);
        List<int[]> todo = new ArrayList<>();
        for (int tz = z0; tz <= z1; tz++)
            for (int tx = x0; tx <= x1; tx++)
                if (!st.tiles.containsKey(BiomeCache.key(lod, tx, tz))) todo.add(new int[]{tx, tz});
        todo.sort(Comparator.comparingInt(a -> (a[0] - ccx) * (a[0] - ccx) + (a[1] - ccz) * (a[1] - ccz)));
        for (int[] t : todo) BiomeCache.request(level, st, lod, t[0], t[1], 128);
    }

    private void ensureData() {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 100) return;
        lastCheck = now;

        double halfW = (mapR - mapL) / 2.0 / ppb, halfH = (mapB - mapT) / 2.0 / ppb;
        double minX = cx - halfW, maxX = cx + halfW, minZ = cz - halfH, maxZ = cz + halfH;
        ResourceKey<Level> dim = level.dimension();

        // --- biome tiles: blurry preview first, then sharp ---
        var st = store;
        if (st != null) {
            int lod = lodFor(ppb);
            int coarse = Math.min(BiomeCache.LOD_COUNT - 1, lod + 2);
            queueTiles(st, coarse, minX, maxX, minZ, maxZ, 0);
            queueTiles(st, lod, minX, maxX, minZ, maxZ, 1);
        }

        // --- structure scan (clamped around the map centre) ---
        if (structuresVisible()) {
            var sd = scan;
            int midCX = Math.floorDiv((int) cx, 16), midCZ = Math.floorDiv((int) cz, 16);
            int vMinCX = Math.max(Math.floorDiv((int) minX, 16), midCX - 200), vMaxCX = Math.min(Math.floorDiv((int) maxX, 16), midCX + 200);
            int vMinCZ = Math.max(Math.floorDiv((int) minZ, 16), midCZ - 200), vMaxCZ = Math.min(Math.floorDiv((int) maxZ, 16), midCZ + 200);
            boolean needScan = sd == null || sd.dim() != dim
                || vMinCX < sd.minCX() || vMaxCX > sd.maxCX() || vMinCZ < sd.minCZ() || vMaxCZ > sd.maxCZ();
            if (needScan && !scanBusy) {
                scanBusy = true;
                final ServerLevel lvl = level;
                int mx = (vMaxCX - vMinCX) / 4 + 2, mz = (vMaxCZ - vMinCZ) / 4 + 2;
                final int a = vMinCX - mx, b = vMinCZ - mz, c2 = vMaxCX + mx, d = vMaxCZ + mz;
                POOL.execute(() -> {
                    try {
                        var hits = StructureScanner.scan(lvl, a, b, c2, d);
                        scan = new ScanData(lvl.dimension(), a, b, c2, d, hits);
                    } catch (Throwable ignored) {
                    } finally {
                        scanBusy = false;
                    }
                });
            }
        }
    }

    private boolean structuresVisible() {
        return true;
    }

    private boolean farZoom() {
        return (mapR - mapL) / ppb > 5000 || (mapB - mapT) / ppb > 5000;
    }

    private void doSearch() {
        String q = searchBox.getValue();
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (q.isBlank() || server == null) return;
        final int sx = (int) cx, sz = (int) cz;
        final ServerLevel lvl = level;
        status = "Searching 1000x1000 around the map centre...";
        POOL.execute(() -> {
            try {
                var found = Search.run(lvl, q, sx, sz, server);
                results = found;
                status = found.isEmpty()
                    ? "Nothing for \"" + q + "\" within 500 blocks (ores: explored chunks only)"
                    : found.size() + " result(s) - click one to jump";
            } catch (Throwable t) {
                status = "Search failed: " + t.getClass().getSimpleName();
            }
        });
    }

    // =====================================================================
    private int toSx(double bx) { return (int) ((mapL + mapR) / 2.0 + (bx - cx) * ppb); }
    private int toSz(double bz) { return (int) ((mapT + mapB) / 2.0 + (bz - cz) * ppb); }
    private double toBx(double sx) { return cx + (sx - (mapL + mapR) / 2.0) / ppb; }
    private double toBz(double sz) { return cz + (sz - (mapT + mapB) / 2.0) / ppb; }
    private boolean inMap(double mx, double my) { return mx >= mapL && mx < mapR && my >= mapT && my < mapB; }

    private static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    // =====================================================================
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xFFCFE2F0);
        ensureData();
        hoverLines = List.of();

        for (int i = 0; i < Features.ALL.size(); i++) {
            var c = Features.ALL.get(i);
            int[] r = featRects.get(i);
            boolean on = ENABLED.contains(c.key());
            boolean over = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
            g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], on ? (over ? 0xFFEAF4FB : 0xFFDCEAF5) : 0xFFBFC9D1);
            outline(g, r[0], r[1], r[2], r[3], on ? 0xFF4A90D9 : 0xFF8A949C);
            g.fakeItem(c.stack(), r[0] + 2, r[1] + 1);
            g.text(font, font.plainSubstrByWidth(c.label(), r[2] - 22), r[0] + 20, r[1] + 5, on ? 0xFF1B2A38 : 0xFF666666);
        }

        outline(g, mapL - 1, mapT - 1, mapR - mapL + 2, mapB - mapT + 2, 0xFF3A6EA5);
        g.enableScissor(mapL, mapT, mapR, mapB);
        g.fill(mapL, mapT, mapR, mapB, 0xFF1A2430);
        drawBiomes(g);
        drawSlime(g);
        if (gridLines) drawGrid(g);
        drawStructures(g, mouseX, mouseY);
        drawPlayerAndMarker(g);
        g.disableScissor();

        drawResults(g, mouseX, mouseY);

        if (inMap(mouseX, mouseY)) {
            int bx = (int) Math.floor(toBx(mouseX)), bz = (int) Math.floor(toBz(mouseY));
            String b = pretty(biomeAt(bx, bz));
            String t = "X: " + bx + "  Z: " + bz + "  " + b
                + (level.dimension() == Level.OVERWORLD && SlimeUtil.isSlimeChunk(seed, Math.floorDiv(bx, 16), Math.floorDiv(bz, 16)) ? "  (slime chunk)" : "");
            int tw = font.width(t) + 8;
            g.fill(mapL + 2, mapB - 14, mapL + 2 + tw, mapB - 2, 0xCC000000);
            g.text(font, t, mapL + 6, mapB - 12, 0xFFFFFFFF);
        }
        g.text(font, "Seed: " + seed, Math.max(260, width - 150), 8, 0xFF1B2A38);

        super.extractRenderState(g, mouseX, mouseY, delta);

        if (!hoverLines.isEmpty()) drawBox(g, mouseX + 10, mouseY + 6, hoverLines);
        if (marker != null) drawMarkerPopup(g);
    }

    private void drawBiomes(GuiGraphicsExtractor g) {
        var st = store;
        if (st == null) return;
        int lod = lodFor(ppb);
        int bpc = BiomeCache.bpc(lod);
        int tb = BiomeCache.T * bpc;
        int tx0 = Math.floorDiv((int) Math.floor(toBx(mapL)), tb), tx1 = Math.floorDiv((int) Math.floor(toBx(mapR)), tb);
        int tz0 = Math.floorDiv((int) Math.floor(toBz(mapT)), tb), tz1 = Math.floorDiv((int) Math.floor(toBz(mapB)), tb);
        for (int tz = tz0; tz <= tz1; tz++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int[] t = st.tiles.get(BiomeCache.key(lod, tx, tz));
                if (t != null) {
                    drawTile(g, t, tx * tb, tz * tb, bpc, tx * tb, tz * tb, tx * tb + tb, tz * tb + tb);
                    continue;
                }
                for (int l = lod + 1; l < BiomeCache.LOD_COUNT; l++) {
                    int bpcL = BiomeCache.bpc(l);
                    int tbL = BiomeCache.T * bpcL;
                    int ctx = Math.floorDiv(tx * tb, tbL), ctz = Math.floorDiv(tz * tb, tbL);
                    int[] ct = st.tiles.get(BiomeCache.key(l, ctx, ctz));
                    if (ct != null) {
                        drawTile(g, ct, ctx * tbL, ctz * tbL, bpcL, tx * tb, tz * tb, tx * tb + tb, tz * tb + tb);
                        break;
                    }
                }
            }
        }
    }

    private void drawTile(GuiGraphicsExtractor g, int[] colors, int ox, int oz, int bpc,
                          int clipX0, int clipZ0, int clipX1, int clipZ1) {
        int T = BiomeCache.T;
        int c0 = Math.max(0, Math.floorDiv(clipX0 - ox, bpc)), c1 = Math.min(T - 1, Math.floorDiv(clipX1 - 1 - ox, bpc));
        int r0 = Math.max(0, Math.floorDiv(clipZ0 - oz, bpc)), r1 = Math.min(T - 1, Math.floorDiv(clipZ1 - 1 - oz, bpc));
        for (int r = r0; r <= r1; r++) {
            int y1 = toSz(oz + r * bpc), y2 = toSz(oz + (r + 1) * bpc);
            if (y2 < mapT || y1 > mapB) continue;
            int c = c0;
            while (c <= c1) {
                int col = colors[r * T + c];
                int e = c + 1;
                while (e <= c1 && colors[r * T + e] == col) e++;
                int x1 = toSx(ox + c * bpc), x2 = toSx(ox + e * bpc);
                if (x2 >= mapL && x1 <= mapR) g.fill(x1, y1, x2, y2, col);
                c = e;
            }
        }
    }

    private void drawSlime(GuiGraphicsExtractor g) {
        if (!ENABLED.contains("slime") || level.dimension() != Level.OVERWORLD || ppb * 16 < 2) return;
        int c0 = Math.floorDiv((int) toBx(mapL), 16) - 1, c1 = Math.floorDiv((int) toBx(mapR), 16) + 1;
        int z0 = Math.floorDiv((int) toBz(mapT), 16) - 1, z1 = Math.floorDiv((int) toBz(mapB), 16) + 1;
        for (int c = c0; c <= c1; c++)
            for (int z = z0; z <= z1; z++)
                if (SlimeUtil.isSlimeChunk(seed, c, z))
                    g.fill(toSx(c * 16), toSz(z * 16), toSx(c * 16 + 16), toSz(z * 16 + 16), 0xB033D140);
    }

    private void drawGrid(GuiGraphicsExtractor g) {
        if (ppb * 16 < 6) return;
        int c0 = Math.floorDiv((int) toBx(mapL), 16), c1 = Math.floorDiv((int) toBx(mapR), 16) + 1;
        int z0 = Math.floorDiv((int) toBz(mapT), 16), z1 = Math.floorDiv((int) toBz(mapB), 16) + 1;
        for (int c = c0; c <= c1; c++) g.fill(toSx(c * 16), mapT, toSx(c * 16) + 1, mapB, 0x33FFFFFF);
        for (int z = z0; z <= z1; z++) g.fill(mapL, toSz(z * 16), mapR, toSz(z * 16) + 1, 0x33FFFFFF);
    }

    private void drawStructures(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        var sd = scan;
        if (sd == null || sd.dim() != level.dimension()) {
            g.text(font, "Scanning structures...", mapL + 6, mapT + 6, 0xFFFFD27F);
            return;
        }
        int drawn = 0;
        for (var h : sd.hits()) {
            var cat = Features.forStructure(h.id());
            if (!ENABLED.contains(cat.key())) continue;
            if (farZoom() && !(h.id().contains("stronghold") || h.id().contains("mansion"))) continue;
            int bx = h.chunkX() * 16 + 8, bz = h.chunkZ() * 16 + 8;
            int px = toSx(bx), py = toSz(bz);
            if (px < mapL - 8 || px > mapR + 8 || py < mapT - 8 || py > mapB + 8) continue;
            if (++drawn > 600) break;
            g.fill(px - 9, py - 9, px + 9, py + 9, 0xCC000000);
            outline(g, px - 9, py - 9, 18, 18, 0xFFFFFFFF);
            g.fakeItem(cat.stack(), px - 8, py - 8);
            if (Math.abs(mouseX - px) <= 9 && Math.abs(mouseY - py) <= 9 && inMap(mouseX, mouseY))
                hoverLines = List.of(pretty(h.id()), "X: " + bx + "  Z: " + bz);
        }
    }

    private void drawPlayerAndMarker(GuiGraphicsExtractor g) {
        var p = Minecraft.getInstance().player;
        if (p != null && p.level().dimension() == level.dimension()) {
            int px = toSx(p.getX()), py = toSz(p.getZ());
            g.fill(px - 4, py - 4, px + 4, py + 4, 0xFF000000);
            g.fill(px - 3, py - 3, px + 3, py + 3, 0xFFFF3030);
        }
        if (marker != null) {
            int px = toSx(marker[0]), py = toSz(marker[1]);
            g.fill(px - 1, py - 14, px + 2, py, 0xFFE03A3A);
            g.fill(px - 4, py - 20, px + 5, py - 11, 0xFFE03A3A);
            g.fill(px - 1, py - 17, px + 2, py - 14, 0xFFFFFFFF);
        }
    }

    private void drawMarkerPopup(GuiGraphicsExtractor g) {
        int px = toSx(marker[0]), py = toSz(marker[1]);
        if (!inMap(px, py)) return;
        drawBox(g, Math.min(px + 8, mapR - 150), Math.max(mapT + 2, py - 50),
            List.of("Marker  (press C to copy)", "X: " + marker[0] + "  Z: " + marker[1], "Biome: " + pretty(markerBiome)));
    }

    private void drawBox(GuiGraphicsExtractor g, int x, int y, List<String> lines) {
        int w = 0;
        for (var l : lines) w = Math.max(w, font.width(l));
        w += 10;
        int h = lines.size() * 11 + 6;
        g.fill(x, y, x + w, y + h, 0xF0FFFFFF);
        outline(g, x, y, w, h, 0xFF3A6EA5);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), x + 5, y + 4 + i * 11, 0xFF1B2A38);
    }

    private void drawResults(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        var list = results;
        int lx = mapR - PANEL_W - 4, ly = mapT + 4;
        if (list.isEmpty() && (status.isEmpty())) return;
        g.fill(lx, ly, lx + PANEL_W, ly + 12, 0xDD000000);
        g.text(font, font.plainSubstrByWidth(status, PANEL_W - 6), lx + 3, ly + 2, 0xFF9AD0FF);
        for (int i = 0; i < Math.min(LIST_MAX, list.size()); i++) {
            var r = list.get(i);
            int rowY = ly + 12 + i * ROW_H;
            boolean over = mouseX >= lx && mouseX <= lx + PANEL_W && mouseY >= rowY && mouseY < rowY + ROW_H;
            g.fill(lx, rowY, lx + PANEL_W, rowY + ROW_H, over ? 0xEE335577 : 0xDD000000);
            String id = pretty(r.id());
            String y = r.kind().equals("ore") ? "," + r.y() : "";
            String line = id + "  " + r.x() + y + "," + r.z() + "  (" + r.dist() + "m)";
            g.text(font, font.plainSubstrByWidth(line, PANEL_W - 6), lx + 3, rowY + 1, 0xFFFFFFFF);
        }
    }

    // =====================================================================
    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent ev, boolean doubleClick) {
        if (super.mouseClicked(ev, doubleClick)) return true;
        double mx = ev.x(), my = ev.y();

        for (int i = 0; i < featRects.size(); i++) {
            int[] r = featRects.get(i);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                String k = Features.ALL.get(i).key();
                if (!ENABLED.remove(k)) ENABLED.add(k);
                return true;
            }
        }
        var list = results;
        int lx = mapR - PANEL_W - 4, ly = mapT + 16;
        for (int i = 0; i < Math.min(LIST_MAX, list.size()); i++) {
            int rowY = ly + i * ROW_H;
            if (mx >= lx && mx <= lx + PANEL_W && my >= rowY && my < rowY + ROW_H) {
                var r = list.get(i);
                cx = r.x();
                cz = r.z();
                ppb = Math.max(ppb, 1.0);
                marker = new int[]{r.x(), r.z()};
                markerBiome = biomeAt(r.x(), r.z());
                return true;
            }
        }
        if (inMap(mx, my)) {
            if (ev.button() == 0) {
                marker = new int[]{(int) Math.floor(toBx(mx)), (int) Math.floor(toBz(my))};
                markerBiome = biomeAt(marker[0], marker[1]);
                return true;
            }
            dragging = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent ev, double dx, double dy) {
        if (!dragging) return super.mouseDragged(ev, dx, dy);
        cx -= dx / ppb;
        cz -= dy / ppb;
        return true;
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent ev) {
        dragging = false;
        return super.mouseReleased(ev);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (!inMap(mx, my)) return super.mouseScrolled(mx, my, sx, sy);
        double wx = toBx(mx), wz = toBz(my);
        ppb = Math.max(0.01, Math.min(12, ppb * (sy > 0 ? 1.2 : 1 / 1.2)));
        cx = wx - (mx - (mapL + mapR) / 2.0) / ppb;
        cz = wz - (my - (mapT + mapB) / 2.0) / ppb;
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent ev) {
        int k = ev.key();
        boolean typing = (searchBox != null && searchBox.isFocused())
            || (xBox != null && xBox.isFocused()) || (zBox != null && zBox.isFocused());
        if (typing) {
            if (k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) {
                if (searchBox.isFocused()) doSearch(); else goTo();
                return true;
            }
            return super.keyPressed(ev);
        }
        if (SeedMapClient.openKey != null && SeedMapClient.openKey.matches(ev)) { onClose(); return true; }
        if (k == InputConstants.KEY_C && marker != null) {
            Minecraft.getInstance().keyboardHandler.setClipboard(marker[0] + " " + marker[1]);
            status = "Copied " + marker[0] + " " + marker[1];
            return true;
        }
        if (k == InputConstants.KEY_R) {
            if (store != null) store.tiles.clear();
            scan = null;
            return true;
        }
        return super.keyPressed(ev);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
