package com.example.seedmap;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds structure start chunks by asking the game's own placement rules,
 * so vanilla AND modded/datapack structures are covered automatically.
 * Runs against the integrated server (single-player / LAN host).
 */
public final class StructureScanner {
    private StructureScanner() {}

    public record Hit(int chunkX, int chunkZ, String id) {}

    public static List<Hit> scan(ServerLevel level, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        List<Hit> out = new ArrayList<>();
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        var structureRegistry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);

        // Group placements: one entry per structure set.
        var sets = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        sets.listElements().forEach(setHolder -> {
            StructureSet set = setHolder.value();
            StructurePlacement placement = set.placement();
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    if (!placement.isStructureChunk(state, cx, cz)) continue;
                    // Biome check at chunk centre against each candidate structure.
                    int bx = ChunkPos.getMiddleBlockX(cx);
                    int bz = ChunkPos.getMiddleBlockZ(cz);
                    for (StructureSet.StructureSelectionEntry entry : set.structures()) {
                        Structure s = entry.structure().value();
                        Holder<net.minecraft.world.level.biome.Biome> biome = gen.getBiomeSource()
                            .getNoiseBiome(bx >> 2, level.getSeaLevel() >> 2, bz >> 2, state.randomState().sampler());
                        if (s.biomes().contains(biome)) {
                            String id = entry.structure().unwrapKey()
                                .map(k -> k.identifier().toString()).orElse("unknown");
                            out.add(new Hit(cx, cz, id));
                            break;
                        }
                    }
                }
            }
        });
        return out;
    }
}
