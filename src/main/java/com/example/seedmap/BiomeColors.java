package com.example.seedmap;

import java.util.HashMap;
import java.util.Map;

/** Chunkbase-like biome colours. Unknown (modded) biomes get a stable colour from their name. */
public final class BiomeColors {
    private BiomeColors() {}

    private static final Map<String, Integer> M = new HashMap<>();
    private static void p(String id, int rgb) { M.put(id, rgb); }

    static {
        p("ocean", 0x000070); p("deep_ocean", 0x000030); p("cold_ocean", 0x202070);
        p("deep_cold_ocean", 0x202038); p("lukewarm_ocean", 0x000090); p("deep_lukewarm_ocean", 0x000040);
        p("warm_ocean", 0x0000AC); p("frozen_ocean", 0x7070D6); p("deep_frozen_ocean", 0x404090);
        p("river", 0x0000FF); p("frozen_river", 0xA0A0FF); p("beach", 0xFADE55);
        p("snowy_beach", 0xFAF0C0); p("stony_shore", 0xA2A284);
        p("plains", 0x8DB360); p("sunflower_plains", 0xB5DB88); p("snowy_plains", 0xFFFFFF);
        p("ice_spikes", 0xB4DCDC); p("desert", 0xFA9418); p("savanna", 0xBDB25F);
        p("savanna_plateau", 0xA79D64); p("windswept_savanna", 0xE5DA87);
        p("forest", 0x056621); p("flower_forest", 0x2D8E49); p("birch_forest", 0x307444);
        p("old_growth_birch_forest", 0x589C6C); p("dark_forest", 0x40511A);
        p("taiga", 0x0B6659); p("snowy_taiga", 0x31554A); p("old_growth_pine_taiga", 0x596651);
        p("old_growth_spruce_taiga", 0x818E79); p("jungle", 0x537B09); p("sparse_jungle", 0x628B17);
        p("bamboo_jungle", 0x768E14); p("swamp", 0x07F9B2); p("mangrove_swamp", 0x67352D);
        p("meadow", 0x83BB6D); p("cherry_grove", 0xF7A8C4); p("grove", 0x88BB88);
        p("snowy_slopes", 0xC4D0D6); p("frozen_peaks", 0xB0B0D0); p("jagged_peaks", 0xDEDEDE);
        p("stony_peaks", 0x7C7C70); p("windswept_hills", 0x606060); p("windswept_gravelly_hills", 0x888888);
        p("windswept_forest", 0x1C5A3C); p("badlands", 0xD94515); p("eroded_badlands", 0xFF6D3D);
        p("wooded_badlands", 0xB09765); p("mushroom_fields", 0xFF00FF); p("pale_garden", 0x817C73);
        p("dripstone_caves", 0x4E3F2C); p("lush_caves", 0x6E8E2E); p("deep_dark", 0x031F29);
        p("nether_wastes", 0x572526); p("crimson_forest", 0xDD0808); p("warped_forest", 0x49907B);
        p("soul_sand_valley", 0x5E3830); p("basalt_deltas", 0x403636);
        p("the_end", 0x8080FF); p("end_highlands", 0xA8A8FF); p("end_midlands", 0xC0C080);
        p("small_end_islands", 0x7070C0); p("end_barrens", 0x9090B0); p("the_void", 0x000000);
    }

    public static int of(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        Integer c = M.get(path);
        if (c != null) return 0xFF000000 | c;
        int h = path.hashCode();
        return 0xFF000000 | ((0x50 + (h & 0x9F)) << 16) | ((0x50 + ((h >> 8) & 0x9F)) << 8) | (0x50 + ((h >> 16) & 0x9F));
    }
}
