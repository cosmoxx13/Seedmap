package com.example.seedmap;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.*;

/**
 * Search for a biome, structure or ore within a square around a centre block.
 * Must run on the server thread (the screen schedules it with server.submit).
 */
public final class Search {
    private Search() {}

    public static final int RANGE = 500; // blocks each way => 1000 x 1000 area

    public record Result(String kind, String id, int x, int y, int z, int dist) {}

    public static List<Result> run(ServerLevel level, String query, int cx, int cz, java.util.concurrent.Executor serverThread) {
        String q = query.toLowerCase(Locale.ROOT).trim().replace(' ', '_');
        if (q.isEmpty()) return List.of();
        List<Result> all = new ArrayList<>();
        biomes(level, q, cx, cz, all);
        structures(level, q, cx, cz, all);
        // chunk access must happen on the server thread
        java.util.concurrent.CompletableFuture.runAsync(() -> ores(level, q, cx, cz, all), serverThread).join();
        all.sort(Comparator.comparingInt(Result::dist));
        // keep only well-separated results per id so the list isn't 50 copies of one spot
        List<Result> kept = new ArrayList<>();
        for (Result r : all) {
            boolean close = false;
            int sep = r.kind().equals("ore") ? 24 : 96;
            for (Result k : kept)
                if (k.id().equals(r.id()) && Math.abs(k.x() - r.x()) < sep && Math.abs(k.z() - r.z()) < sep) { close = true; break; }
            if (!close) kept.add(r);
            if (kept.size() >= 40) break;
        }
        return kept;
    }

    private static int dist(int x, int z, int cx, int cz) {
        return (int) Math.sqrt((double) (x - cx) * (x - cx) + (double) (z - cz) * (z - cz));
    }

    private static void biomes(ServerLevel level, String q, int cx, int cz, List<Result> out) {
        var gen = level.getChunkSource().getGenerator();
        var sampler = level.getChunkSource().getGeneratorState().randomState().sampler();
        int y = level.getSeaLevel() >> 2;
        for (int x = cx - RANGE; x <= cx + RANGE; x += 16) {
            for (int z = cz - RANGE; z <= cz + RANGE; z += 16) {
                var holder = gen.getBiomeSource().getNoiseBiome(x >> 2, y, z >> 2, sampler);
                String id = holder.unwrapKey().map(k -> k.identifier().toString()).orElse("");
                if (id.contains(q)) out.add(new Result("biome", id, x, level.getSeaLevel(), z, dist(x, z, cx, cz)));
            }
        }
    }

    private static void structures(ServerLevel level, String q, int cx, int cz, List<Result> out) {
        int r = RANGE / 16 + 1;
        int ccx = cx >> 4, ccz = cz >> 4;
        for (var h : StructureScanner.scan(level, ccx - r, ccz - r, ccx + r, ccz + r)) {
            if (!h.id().contains(q)) continue;
            int x = h.chunkX() * 16 + 8, z = h.chunkZ() * 16 + 8;
            out.add(new Result("structure", h.id(), x, 0, z, dist(x, z, cx, cz)));
        }
    }

    /**
     * Ores only exist once a chunk is generated, so this scans chunks the game already
     * has in memory (the ones around you / recently explored), not the whole 1000x1000.
     */
    private static void ores(ServerLevel level, String q, int cx, int cz, List<Result> out) {
        int r = RANGE / 16 + 1;
        int ccx = cx >> 4, ccz = cz >> 4;
        for (int px = ccx - r; px <= ccx + r; px++) {
            for (int pz = ccz - r; pz <= ccz + r; pz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(px, pz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection s = sections[i];
                    if (s == null || s.hasOnlyAir()) continue;
                    if (!s.maybeHas(st -> BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath().contains(q)
                            && BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath().endsWith("_ore"))) continue;
                    int baseY = (chunk.getMinSectionY() + i) << 4;
                    for (int lx = 0; lx < 16; lx++) for (int ly = 0; ly < 16; ly++) for (int lz = 0; lz < 16; lz++) {
                        var key = BuiltInRegistries.BLOCK.getKey(s.getBlockState(lx, ly, lz).getBlock());
                        if (key.getPath().endsWith("_ore") && key.getPath().contains(q)) {
                            int x = (px << 4) + lx, z = (pz << 4) + lz;
                            out.add(new Result("ore", key.toString(), x, baseY + ly, z, dist(x, z, cx, cz)));
                        }
                    }
                }
            }
        }
    }
}
