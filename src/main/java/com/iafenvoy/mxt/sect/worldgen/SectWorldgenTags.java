package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;

public final class SectWorldgenTags {
    public static final TagKey<Structure> ALL_STRUCTURES = TagKey.create(Registries.STRUCTURE, Sect.id("all"));
    public static final TagKey<Block> SNOW_FREE_PAVING = TagKey.create(Registries.BLOCK, Sect.id("snow_free_paving"));

    private SectWorldgenTags() {
    }
}
