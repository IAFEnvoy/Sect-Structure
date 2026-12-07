package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.structure.CityStructure;
import com.iafenvoy.mxt.sect.worldgen.structure.CountyRoadStructure;
import com.iafenvoy.mxt.sect.worldgen.structure.LargeSectStructure;
import com.iafenvoy.mxt.sect.worldgen.structure.SectJigsawStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructureTypes {
    public static final DeferredRegister<StructureType<?>> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_TYPE, Sect.MOD_ID);

    public static final DeferredHolder<StructureType<?>, StructureType<LargeSectStructure>> LARGE = REGISTRY.register("large_sect", () -> () -> LargeSectStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<SectJigsawStructure>> JIGSAW = REGISTRY.register("jigsaw", () -> () -> SectJigsawStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<CityStructure>> CITY = REGISTRY.register("city", () -> () -> CityStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<CountyRoadStructure>> COUNTY_ROAD = REGISTRY.register("county_road", () -> () -> CountyRoadStructure.CODEC);
}
