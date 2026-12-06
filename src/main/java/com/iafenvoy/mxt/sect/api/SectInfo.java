package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;

/**
 * A named primary sect on a continent. Its ID survives corrections to the surveyed position.
 */
public record SectInfo(Id id, ContinentId continent, Tier tier, BlockPos position, AtlasName name, Status status,
                       boolean fallback) {
    public record Id(Identifier structure, ChunkPos startChunk) {
    }

    public enum Status {PLANNED, GENERATED}

    /**
     * Current physical size, or the planned tier before generation.
     */
    public Tier size() {
        return this.fallback ? Tier.SMALL : this.tier;
    }

    public enum Tier {
        SMALL("small"), MEDIUM("medium"), LARGE("large"), ENORMOUS("enormous");

        private final Identifier structure;

        Tier(String path) {
            this.structure = Sect.id(path);
        }

        public Identifier structure() {
            return this.structure;
        }
    }
}
