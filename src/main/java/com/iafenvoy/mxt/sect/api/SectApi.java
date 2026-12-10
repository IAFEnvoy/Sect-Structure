package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.ContinentMapService;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Server-side access to the Cultivation Realm's named sects.
 */
public final class SectApi {
    private SectApi() {
    }

    /**
     * Resolves mainland, islands and coastal water without loading any chunks. Call on the server thread.
     */
    public static Optional<ContinentId> continentAt(ServerLevel level, int blockX, int blockZ) {
        return ContinentMapService.continentAt(level, blockX, blockZ);
    }

    /**
     * Resolves the Voronoi plate of a land or ocean position without loading any chunks.
     */
    public static Optional<ContinentId> plateAt(ServerLevel level, int blockX, int blockZ) {
        ServerChunkCache chunks = level.getChunkSource();
        if (!(chunks.getGenerator() instanceof CultivationRealmChunkGenerator)) return Optional.empty();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(chunks.randomState().sampler());
        return Optional.ofNullable(plan.plateAt(blockX, blockZ)).map(site -> ContinentId.of(site, level.dimension()));
    }

    /**
     * Returns an immutable snapshot with the same names and positions as the chart. Call on the server
     * thread and consume asynchronously. Planned entries can move or disappear as chunks are explored.
     * An unknown continent, a continent in another dimension or an unsupported level yields an empty list.
     */
    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, ContinentId continent) {
        return ContinentMapService.sects(level, continent);
    }
}
