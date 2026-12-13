package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.api.SectPeak;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;

@EventBusSubscriber
public final class SectDatapackRegistries {
    @SubscribeEvent
    public static void register(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(MaterialSet.REGISTRY, MaterialSet.CODEC);
        event.dataPackRegistry(Pool.REGISTRY, Pool.CONTRIBUTION_CODEC);
        event.dataPackRegistry(SectPeak.REGISTRY, SectPeak.CODEC, SectPeak.CODEC);
    }
}
