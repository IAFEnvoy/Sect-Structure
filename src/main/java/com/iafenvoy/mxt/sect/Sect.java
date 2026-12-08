package com.iafenvoy.mxt.sect;

import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.command.SectSearchCommand;
import com.iafenvoy.mxt.sect.command.SectTeleportCommand;
import com.iafenvoy.mxt.sect.gametest.SectGameTests;
import com.iafenvoy.mxt.sect.registry.*;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import org.slf4j.Logger;

@Mod(Sect.MOD_ID)
public final class Sect {
    public static final String MOD_ID = "sect";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Sect(IEventBus bus) {
        SectItems.REGISTRY.register(bus);
        SectDataComponents.REGISTRY.register(bus);
        SectBiomeSources.REGISTRY.register(bus);
        SectCarvers.REGISTRY.register(bus);
        SectChunkGenerators.REGISTRY.register(bus);
        SectDensityFunctions.REGISTRY.register(bus);
        SectFeatures.REGISTRY.register(bus);
        SectStructurePieceTypes.REGISTRY.register(bus);
        SectStructurePlacementTypes.REGISTRY.register(bus);
        SectStructurePoolElementTypes.REGISTRY.register(bus);
        SectStructureProcessorTypes.REGISTRY.register(bus);
        SectStructureTypes.REGISTRY.register(bus);

        NeoForge.EVENT_BUS.addListener(SectSearchCommand::register);
        NeoForge.EVENT_BUS.addListener(SectTeleportCommand::register);

        SectGameTests.register(bus);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
