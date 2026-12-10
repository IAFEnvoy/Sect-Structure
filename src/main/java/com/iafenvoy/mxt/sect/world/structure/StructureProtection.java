package com.iafenvoy.mxt.sect.world.structure;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;

public final class StructureProtection {
    private StructureProtection() {
    }

    public static boolean applies(WorldGenRegion region) {
        ServerLevel level = region.getLevel();
        return level.dimension().equals(Level.OVERWORLD) || CultivationRealmChunkGenerator.supports(level);
    }
}
