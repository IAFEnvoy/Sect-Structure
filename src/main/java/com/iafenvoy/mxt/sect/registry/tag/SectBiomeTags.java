package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

public final class SectBiomeTags {
    public static final TagKey<Biome> CULTIVATION_HIGHLANDS = create("has_structure/local_sect_highlands");
    public static final TagKey<Biome> CULTIVATION_PRIMARY_ONLY = create("has_structure/cultivation_primary_only");

    private static TagKey<Biome> create(String id) {
        return TagKey.create(Registries.BIOME, Sect.id(id));
    }
}
