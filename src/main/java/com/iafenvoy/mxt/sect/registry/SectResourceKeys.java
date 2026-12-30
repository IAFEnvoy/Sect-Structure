package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.site.RuinProfile;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.StructureSet;

public final class SectResourceKeys {
    public static final ResourceKey<Registry<StructureSet>> REALM_STRUCTURE_SET = ResourceKey.createRegistryKey(Sect.id("structure_set"));
    public static final ResourceKey<Registry<RuinProfile>> RUIN_PROFILE = ResourceKey.createRegistryKey(Sect.id("ruin_profile"));
    public static final ResourceKey<Level> CULTIVATION_DIMENSION = ResourceKey.create(Registries.DIMENSION, Sect.id("cultivation"));
    public static final ResourceKey<Registry<MaterialSet>> MATERIAL_SET = ResourceKey.createRegistryKey(Sect.id("material_set"));
    public static final ResourceKey<Registry<SectPeak>> SECT_PEAK = ResourceKey.createRegistryKey(Sect.id("sect_peak"));
}
