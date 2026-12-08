package com.example.seedmap;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Tiled, multi-threaded, disk-persistent biome colour cache. */
public final class BiomeCache {
    private BiomeCache() {}

    public static final int T = 32;
    private static final int[] LODS = {4, 8, 16, 32, 64, 128, 256, 512};
    public static final int LOD_COUNT = LODS.length;
    private static final int VERSION = 1;

    public static int bpc(int lod) { return LODS[lod]; }

    public static long key(int lod, int tx, int tz) {
        return ((long) lod << 56) | ((long) (tx & 0xFFFFFFF) << 28) | (tz & 0xFFFFFFFL);
    }

    public static final class Store {
        public final ConcurrentHashMap<Long, int[]> tiles = new ConcurrentHashMap<>();
        final Set<Long> pending = ConcurrentHashMap.newKeySet();
        volatile boolean dirty;
        volatile boolean loaded;
        final String name;
        Store(String name) { this.name = name; }
    }

    private static final Map<String, Store> STORES = new ConcurrentHashMap<>();
    private static final Map<Object, Integer> COLORS = new ConcurrentHashMap<>();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(
        Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() / 2)), r -> {
            Thread t = new Thread(r, "seedmap-biomes");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "seedmap-io");
        t.setDaemon(true);
        return t;
    });

    private static Path dir() {
        return FabricLoader.getInstance().getGameDir().resolve("seedmap-cache");
    }

    public static Store get(ServerLevel lvl) {
        String name = (lvl.getSeed() + "_" + lvl.dimension().identifier().toString())
            .replace(':', '_').replace('/', '_');
        return STORES.computeIfAbsent(name, n -> {
            Store s = new Store(n);
            IO.execute(() -> load(s));
            return s;
        });
    }

    // ---- biome lookup (fast, no main-thread hop) ----
    private static Holder<Biome> biome(ServerLevel lvl, int x, int z) {
        var cs = lvl.getChunkSource();
        return cs.getGenerator().getBiomeSource()
            .getNoiseBiome(x >> 2, lvl.getSeaLevel() >> 2, z >> 2, cs.randomState().sampler());
    }

    public static String biomeId(ServerLevel lvl, int x, int z) {
        try {
            return biome(lvl, x, z).unwrapKey().map(k -> k.identifier().toString()).orElse("unknown");
        } catch (Throwable t) {
            return "unknown";
        }
    }

    // ---- tile requests ----
    public static void request(ServerLevel lvl, Store s, int lod, int tx, int tz, int cap) {
        long k = key(lod, tx, tz);
        if (s.tiles.containsKey(k) || s.pending.size() >= cap) return;
        if (!s.pending.add(k)) return;
        POOL.execute(() -> compute(lvl, s, k, lod, tx, tz));
    }

    private static void compute(ServerLevel lvl, Store s, long k, int lod, int tx, int tz) {
        try {
            int bpc = LODS[lod];
            int ox = tx * T * bpc, oz = tz * T * bpc;
            int[] out = new int[T * T];
            for (int r = 0; r < T; r++) {
                for (int c = 0; c < T; c++) {
                    int bx = ox + c * bpc + bpc / 2, bz = oz + r * bpc + bpc / 2;
                    Holder<Biome> h = biome(lvl, bx, bz);
                    out[r * T + c] = COLORS.computeIfAbsent(h, hh ->
                        BiomeColors.of(h.unwrapKey().map(kk -> kk.identifier().toString()).orElse("?")));
                }
            }
            s.tiles.put(k, out);
            s.dirty = true;
        } catch (Throwable ignored) {
        } finally {
            s.pending.remove(k);
        }
    }

    /** Called while playing: quietly computes the area around the player. */
    public static void prefetch(ServerLevel lvl, double px, double pz) {
        Store s = get(lvl);
        if (!s.loaded) return;
        int[][] specs = {{2, 2}, {4, 1}};
        for (int[] spec : specs) {
            int lod = spec[0], r = spec[1];
            int tb = T * LODS[lod];
            int ctx = Math.floorDiv((int) Math.floor(px), tb), ctz = Math.floorDiv((int) Math.floor(pz), tb);
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++)
                    request(lvl, s, lod, ctx + dx, ctz + dz, 16);
        }
    }

    // ---- disk ----
    private static void load(Store s) {
        Path f = dir().resolve(s.name + ".bin");
        try {
            if (Files.exists(f)) {
                try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                        new GZIPInputStream(Files.newInputStream(f))))) {
                    if (in.readInt() == VERSION) {
                        int n = in.readInt();
                        for (int i = 0; i < n; i++) {
                            long k = in.readLong();
                            int[] a = new int[T * T];
                            for (int j = 0; j < a.length; j++) a[j] = in.readInt();
                            s.tiles.putIfAbsent(k, a);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            s.loaded = true;
        }
    }

    public static void saveAsync(Store s) {
        if (s.dirty) IO.execute(() -> save(s));
    }

    public static void saveAll() {
        for (Store s : STORES.values()) saveAsync(s);
    }

    private static void save(Store s) {
        synchronized (s) {
            if (!s.dirty) return;
            s.dirty = false;
            try {
                Path d = dir();
                Files.createDirectories(d);
                Path tmp = d.resolve(s.name + ".tmp");
                List<Map.Entry<Long, int[]>> snap = new ArrayList<>(s.tiles.entrySet());
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                        new GZIPOutputStream(Files.newOutputStream(tmp))))) {
                    out.writeInt(VERSION);
                    out.writeInt(snap.size());
                    for (var e : snap) {
                        out.writeLong(e.getKey());
                        for (int v : e.getValue()) out.writeInt(v);
                    }
                }
                Files.move(tmp, d.resolve(s.name + ".bin"), StandardCopyOption.REPLACE_EXISTING);
            } catch (Throwable ignored) {
                s.dirty = true;
            }
        }
    }
}
