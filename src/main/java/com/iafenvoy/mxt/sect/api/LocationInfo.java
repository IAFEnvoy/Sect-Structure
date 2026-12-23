package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * Exact terrain column; an unsupported generator yields no LocationInfo.
 */
public record LocationInfo(ResourceKey<Level> dimension, int x, int z, Optional<ContinentId> continent,
                           Optional<ContinentId> plate, Optional<DomainId> domain, Optional<DomainTheme> theme,
                           String zone, boolean island, boolean mainland, boolean ocean, boolean inlandWater) {
}
