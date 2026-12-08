package com.iafenvoy.mxt.sect.atlas.model;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.resources.Identifier;

import java.util.List;

public record AtlasSheet(ContinentId id, int centerX, int centerZ, int reach, AtlasName name,
                         List<AtlasName> domains, List<AtlasNeighbor> neighbors, List<Identifier> biomes) {
    public AtlasSheet {
        domains = List.copyOf(domains);
        neighbors = List.copyOf(neighbors);
        biomes = List.copyOf(biomes);
    }
}
