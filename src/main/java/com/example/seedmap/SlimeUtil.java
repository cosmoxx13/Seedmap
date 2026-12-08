package com.example.seedmap;

import java.util.Random;

/** Exact Java Edition slime chunk check (overworld). */
public final class SlimeUtil {
    private SlimeUtil() {}

    public static boolean isSlimeChunk(long seed, int x, int z) {
        Random r = new Random(
            seed
            + (long) (x * x * 0x4c1906)
            + (long) (x * 0x5ac0db)
            + (long) (z * z) * 0x4307a7L
            + (long) (z * 0x5f24f) ^ 0x3ad8025fL);
        return r.nextInt(10) == 0;
    }
}
