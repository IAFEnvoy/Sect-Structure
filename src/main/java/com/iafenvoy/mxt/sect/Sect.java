package com.iafenvoy.mxt.sect;

import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.command.SectSearchCommand;
import com.iafenvoy.mxt.sect.command.SectTeleportCommand;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings;
import com.iafenvoy.mxt.sect.gametest.SectGameTests;
import com.iafenvoy.mxt.sect.network.NetworkManager;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.registry.structure.*;
import com.iafenvoy.mxt.sect.registry.world.SectBiomeSources;
import com.iafenvoy.mxt.sect.registry.world.SectChunkGenerators;
import com.iafenvoy.mxt.sect.registry.world.SectDensityFunctions;
import com.iafenvoy.mxt.sect.registry.world.SectFeatures;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.iafenvoy.mxt.sect.world.road.CountyRoadPalette;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import org.slf4j.Logger;

@Mod(Sect.MOD_ID)
public class Sect {
    public static final String MOD_ID = "sect";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Sect(IEventBus bus, ModContainer container) {
        if (FMLEnvironment.getDist().isClient())
            container.registerConfig(ModConfig.Type.CLIENT, AtlasDisplaySettings.SPEC);
        SectItems.REGISTRY.register(bus);
        SectDataComponents.REGISTRY.register(bus);
        bus.addListener(NetworkManager::register);
        bus.addListener((DataPackRegistryEvent.NewRegistry event) -> {
            event.dataPackRegistry(MaterialSet.REGISTRY, MaterialSet.CODEC);
            event.dataPackRegistry(CountyRoadPalette.REGISTRY, CountyRoadPalette.CODEC);
        });
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
                event.accept(SectItems.CONTINENT_MAP.get());
                event.accept(SectItems.PLATE_MAP.get());
                event.accept(SectItems.CONTINENT_COMPASS.get());
                event.accept(SectItems.EXPLORER_COMPASS.get());
            }
        });
        AtlasService.register();
        NeoForge.EVENT_BUS.addListener(SectSearchCommand::register);
        NeoForge.EVENT_BUS.addListener(SectTeleportCommand::register);
        SectBiomeSources.REGISTRY.register(bus);
        SectChunkGenerators.REGISTRY.register(bus);
        SectDensityFunctions.REGISTRY.register(bus);
        SectFeatures.REGISTRY.register(bus);
        SectStructurePieceTypes.REGISTRY.register(bus);
        SectStructurePlacementTypes.REGISTRY.register(bus);
        SectStructurePoolElementTypes.REGISTRY.register(bus);
        SectStructureProcessorTypes.REGISTRY.register(bus);
        SectStructureTypes.REGISTRY.register(bus);

        SectGameTests.register(bus);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
