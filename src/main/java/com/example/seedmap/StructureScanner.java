package com.example.seedmap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.List;

public final class StructureScanner {
    private StructureScanner() {}

    public record Hit(int chunkX, int chunkZ, String id) {}

    public static List<Hit> scan(ServerLevel level, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        List<Hit> out = new ArrayList<>();
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();

        var sets = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        sets.listElements().forEach(setHolder -> {
            StructureSet set = setHolder.value();
            StructurePlacement placement = set.placement();
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    if (!placement.isStructureChunk(state, cx, cz)) continue;
                    ChunkPos cp = new ChunkPos(cx, cz);
                    int bx = cp.getMiddleBlockX();
                    int bz = cp.getMiddleBlockZ();
                    Holder<net.minecraft.world.level.biome.Biome> biome =
                        level.getBiome(new BlockPos(bx, level.getSeaLevel(), bz));
                    for (StructureSet.StructureSelectionEntry entry : set.structures()) {
                        Structure s = entry.structure().value();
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
