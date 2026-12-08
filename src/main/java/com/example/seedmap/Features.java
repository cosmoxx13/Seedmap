package com.example.seedmap;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** Toggle-able map feature categories (icons are vanilla item textures). */
public final class Features {
    private Features() {}

    public record Cat(String key, String label, Item item, String... ids) {
        public ItemStack stack() { return new ItemStack(item); }
    }

    public static final Cat SLIME = new Cat("slime", "Slime Chunk", Items.SLIME_BALL);
    public static final Cat OTHER = new Cat("other", "Other", Items.STRUCTURE_BLOCK);

    public static final List<Cat> ALL = List.of(
        SLIME,
        new Cat("village", "Village", Items.BELL, "village"),
        new Cat("ancient_city", "Ancient City", Items.SCULK_SHRIEKER, "ancient_city"),
        new Cat("stronghold", "Stronghold", Items.ENDER_EYE, "stronghold"),
        new Cat("mansion", "Mansion", Items.TOTEM_OF_UNDYING, "mansion"),
        new Cat("monument", "Monument", Items.SEA_LANTERN, "monument"),
        new Cat("outpost", "Outpost", Items.CROSSBOW, "pillager_outpost"),
        new Cat("mineshaft", "Mineshaft", Items.RAIL, "mineshaft"),
        new Cat("ruined_portal", "Ruined Portal", Items.CRYING_OBSIDIAN, "ruined_portal"),
        new Cat("jungle_temple", "Jungle Temple", Items.MOSSY_COBBLESTONE, "jungle_pyramid"),
        new Cat("desert_temple", "Desert Temple", Items.CHISELED_SANDSTONE, "desert_pyramid"),
        new Cat("witch_hut", "Witch Hut", Items.CAULDRON, "swamp_hut"),
        new Cat("treasure", "Treasure", Items.HEART_OF_THE_SEA, "buried_treasure"),
        new Cat("shipwreck", "Shipwreck", Items.OAK_BOAT, "shipwreck"),
        new Cat("igloo", "Igloo", Items.SNOW_BLOCK, "igloo"),
        new Cat("ocean_ruins", "Ocean Ruins", Items.NAUTILUS_SHELL, "ocean_ruin"),
        new Cat("trail_ruins", "Trail Ruins", Items.BRUSH, "trail_ruins"),
        new Cat("trial_chamber", "Trial Chamber", Items.TRIAL_KEY, "trial_chambers"),
        new Cat("fortress", "Nether Fortress", Items.NETHER_BRICKS, "fortress"),
        new Cat("bastion", "Bastion", Items.POLISHED_BLACKSTONE_BRICKS, "bastion"),
        new Cat("nether_fossil", "Nether Fossil", Items.BONE_BLOCK, "nether_fossil"),
        new Cat("end_city", "End City", Items.PURPUR_BLOCK, "end_city"),
        OTHER
    );

    public static Cat forStructure(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        for (Cat c : ALL)
            for (String s : c.ids())
                if (path.contains(s)) return c;
        return OTHER;
    }
}
