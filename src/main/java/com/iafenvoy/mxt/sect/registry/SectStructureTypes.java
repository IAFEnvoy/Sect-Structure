package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.MountainSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectJigsawStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructureTypes {
    public static final DeferredRegister<StructureType<?>> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_TYPE, Sect.MOD_ID);

    public static final DeferredHolder<StructureType<?>, StructureType<LargeSectStructure>> LARGE = REGISTRY.register("large_sect", () -> () -> LargeSectStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<MountainSectStructure>> MOUNTAIN = REGISTRY.register("mountain_sect", () -> () -> MountainSectStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<SectJigsawStructure>> JIGSAW = REGISTRY.register("jigsaw", () -> () -> SectJigsawStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<CityStructure>> CITY = REGISTRY.register("city", () -> () -> CityStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<CountyRoadStructure>> COUNTY_ROAD = REGISTRY.register("county_road", () -> () -> CountyRoadStructure.CODEC);
}
