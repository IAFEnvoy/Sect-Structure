package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.site.RuinProfile;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;

@EventBusSubscriber
public final class SectDatapackRegistries {
    @SubscribeEvent
    public static void register(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(SectResourceKeys.REALM_STRUCTURE_SET, StructureSet.DIRECT_CODEC);
        event.dataPackRegistry(SectResourceKeys.RUIN_PROFILE, RuinProfile.CODEC);
        event.dataPackRegistry(SectResourceKeys.MATERIAL_SET, MaterialSet.CODEC);
        event.dataPackRegistry(SectResourceKeys.SECT_PEAK, SectPeak.CODEC, SectPeak.CODEC);
    }
}
