package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

final class SectBiomeTags {
    static final TagKey<Biome> LARGE = TagKey.create(Registries.BIOME, SectWorldgen.id("has_structure/large"));

    private SectBiomeTags() {
    }
}
