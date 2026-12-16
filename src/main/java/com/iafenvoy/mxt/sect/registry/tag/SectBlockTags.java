package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class SectBlockTags {
    public static final TagKey<Block> NATURAL_TERRAIN = create("natural_terrain");
    public static final TagKey<Block> GROUND_COVER = create("ground_cover");
    public static final TagKey<Block> RETAINING_FACING_REPLACEABLE = create("retaining_facing_replaceable");
    public static final TagKey<Block> SNOW_FREE_PAVING = create("snow_free_paving");
    public static final TagKey<Block> UNSAFE = create("unsafe");

    private static TagKey<Block> create(String id) {
        return TagKey.create(Registries.BLOCK, Sect.id(id));
    }
}
