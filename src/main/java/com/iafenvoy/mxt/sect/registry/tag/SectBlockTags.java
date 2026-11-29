package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class SectBlockTags {
    public static final TagKey<Block> SNOW_FREE_PAVING = create("snow_free_paving");

    private static TagKey<Block> create(String id) {
        return TagKey.create(Registries.BLOCK, Sect.id(id));
    }
}
