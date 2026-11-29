package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

public final class SectStructureTags {
    public static final TagKey<Structure> ALL_STRUCTURES = create("all");

    private static TagKey<Structure> create(String id) {
        return TagKey.create(Registries.STRUCTURE, Sect.id(id));
    }
}
