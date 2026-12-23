package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.ContinentMapService;
import com.iafenvoy.mxt.sect.naming.SectNaming;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.site.SiteSnapshots;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Server-thread geography queries. Never block on futures. See docs/PUBLIC_API.md.
 */
public final class SectApi {
    private SectApi() {
    }

    /**
     * Resolves quart-aligned mainland, islands and coastal water without loading any chunks. Call on the server thread.
     */
    public static Optional<ContinentId> continentAt(ServerLevel level, int blockX, int blockZ) {
        if (!supports(level)) return Optional.empty();
        return ContinentMapService.continentAt(level, blockX, blockZ);
    }

    /**
     * Resolves the Voronoi plate of a land or ocean position without loading any chunks.
     */
    public static Optional<ContinentId> plateAt(ServerLevel level, int blockX, int blockZ) {
        if (!supports(level)) return Optional.empty();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(level);
        return Optional.ofNullable(plan.plateAt(blockX, blockZ)).map(site -> ContinentId.of(site, level.dimension()));
    }

    /**
     * Returns an immutable snapshot with the same names and positions as the chart. Call on the server
     * thread and consume asynchronously. Planned entries can move or disappear as chunks are explored.
     * An unknown continent, a continent in another dimension or an unsupported level yields an empty list.
     */
    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, ContinentId continent) {
        if (!supports(level)) return CompletableFuture.completedFuture(List.of());
        return ContinentMapService.sects(level, continent);
    }

    public static boolean supports(ServerLevel level) {
        requireThread(level);
        return !level.getServer().isStopped() && level.getServer().getLevel(level.dimension()) == level
                && CultivationRealmChunkGenerator.supports(level)
                && level.getChunkSource().randomState().sampler().continentalness() instanceof CultivationRealmTerrain;
    }

    private static void requireThread(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Expected server thread");
    }

    public static Optional<LocationInfo> locationAt(ServerLevel level, BlockPos pos) {
        return locationAt(level, pos.getX(), pos.getZ());
    }

    public static Optional<LocationInfo> locationAt(ServerLevel level, int x, int z) {
        if (!supports(level)) return Optional.empty();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(level);
        return Optional.of(location(level.dimension(), x, z, plan.sample(x, z), plan.plateAt(x, z)));
    }

    public static CompletableFuture<Optional<LocationInfo>> locationAtAsync(ServerLevel level, int x, int z) {
        if (!supports(level)) return CompletableFuture.completedFuture(Optional.empty());
        ResourceKey<Level> dimension = level.dimension();
        return ContinentMapService.column(level, x, z).thenApply(point -> Optional.of(location(dimension, x, z, point.column(), point.plate())));
    }

    private static LocationInfo location(ResourceKey<Level> dimension, int x, int z, CultivationRealmPlan.Column column, CultivationRealmPlan.@Nullable Site plate) {
        Optional<ContinentId> continent = Optional.ofNullable(column.continent()).filter(s -> !column.ocean() || column.zone().isCoastalSea()).map(s -> ContinentId.of(s, dimension));
        Optional<DomainId> domain = continent.filter(c -> column.domain() >= 0).map(c -> new DomainId(c, column.domain()));
        return new LocationInfo(dimension, x, z, continent, Optional.ofNullable(plate).map(s -> ContinentId.of(s, dimension)), domain, Optional.ofNullable(column.theme()).map(t -> DomainTheme.valueOf(t.name())), column.zone().getSerializedName(), column.island(), column.domain() >= 0, column.ocean(), column.lakeLevel() > 0 || column.riverLevel() > 0);
    }

    public static Optional<DomainId> domainAt(ServerLevel level, BlockPos pos) {
        return domainAt(level, pos.getX(), pos.getZ());
    }

    public static Optional<DomainId> domainAt(ServerLevel level, int x, int z) {
        if (!supports(level)) return Optional.empty();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(level);
        int index = plan.domainIndexAt(x, z);
        return index < 0 ? Optional.empty() : Optional.of(new DomainId(ContinentId.of(plan.siteAt(x, z), level.dimension()), index));
    }

    private static Optional<CultivationRealmPlan.Site> site(ServerLevel level, ContinentId id) {
        if (!supports(level) || !id.withinWorldGrid() || !level.dimension().equals(id.dimension()))
            return Optional.empty();
        return Optional.ofNullable(CultivationRealmTerrain.plan(level).siteInWorld(id.x(), id.z()));
    }

    public static Optional<ContinentInfo> continent(ServerLevel level, ContinentId id) {
        return site(level, id).map(s -> new ContinentInfo(id, SectNaming.get(level).continent(level.getSeed(), level.dimension().identifier(), id, CultivationRealmTerrain.plan(level)), s.centerX(), s.centerZ(), s.domainCount(), s.reach(), s.landScale()));
    }

    public static Optional<LocalizedName> continentName(ServerLevel level, ContinentId id) {
        return continent(level, id).map(ContinentInfo::name);
    }

    public static CompletableFuture<List<DomainInfo>> domains(ServerLevel level, ContinentId id) {
        return site(level, id).map(s -> ContinentMapService.domains(level, s)).orElseGet(() -> CompletableFuture.completedFuture(List.of()));
    }

    public static CompletableFuture<Optional<DomainInfo>> domain(ServerLevel level, DomainId id) {
        return domains(level, id.continent()).thenApply(list -> id.index() < list.size() ? Optional.of(list.get(id.index())) : Optional.empty());
    }

    public static CompletableFuture<Optional<LocalizedName>> domainName(ServerLevel level, DomainId id) {
        return domain(level, id).thenApply(info -> info.map(DomainInfo::name));
    }

    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, DomainId id) {
        if (site(level, id.continent()).filter(s -> id.index() < s.domainCount()).isEmpty())
            return CompletableFuture.completedFuture(List.of());
        return ContinentMapService.inDomain(level, id);
    }

    public static CompletableFuture<Optional<SectInfo>> sect(ServerLevel level, ContinentId continent, SectInfo.Id id) {
        return sects(level, continent).thenApply(list -> list.stream().filter(s -> s.id().equals(id)).findFirst()
                .or(() -> list.stream().filter(s -> s.fallback() && s.size().structure().equals(id.structure()) && s.id().startChunk().equals(id.startChunk())).findFirst()));
    }

    public static CompletableFuture<Optional<LocalizedName>> sectName(ServerLevel level, ContinentId continent, SectInfo.Id id) {
        return sect(level, continent, id).thenApply(info -> info.map(SectInfo::name));
    }

    /**
     * Names for known structure roots, not evidence that a settlement exists.
     */
    public static Optional<LocalizedName> countyName(ServerLevel level, ChunkPos root) {
        return supports(level) ? Optional.of(SectNaming.get(level).rules().county(level.getSeed(), level.dimension().identifier(), root)) : Optional.empty();
    }

    public static Optional<LocalizedName> villageName(ServerLevel level, ChunkPos root) {
        return supports(level) ? Optional.of(SectNaming.get(level).rules().village(level.getSeed(), level.dimension().identifier(), root)) : Optional.empty();
    }

    /**
     * Call after restoring level storage, with world activity quiesced.
     */
    public static void invalidate(ServerLevel level) {
        requireThread(level);
        ContinentMapService.invalidate(level);
        SiteSnapshots.rebind(level);
    }

    /**
     * Atomically replace one publisher's entries. The lowest textual publisher ID wins per site.
     */
    public static void publishSites(ServerLevel level, Identifier publisher, Map<SectSiteId, SectSiteAppearance> entries) {
        requireThread(level);
        SiteSnapshots.publish(level, publisher, entries);
    }

    public static void updateSite(ServerLevel level, Identifier publisher, SectSiteId site, SectSiteAppearance appearance) {
        requireThread(level);
        SiteSnapshots.update(level, publisher, site, appearance);
    }

    public static void clearSites(ServerLevel level, Identifier publisher) {
        publishSites(level, publisher, Map.of());
    }

    public static void clearSites(ServerLevel level) {
        requireThread(level);
        SiteSnapshots.clear(level);
    }

    public static SectSiteAppearance siteAppearance(ServerLevel level, SectSiteId site) {
        requireThread(level);
        return SiteSnapshots.current(level, site);
    }

    public static boolean isAbandoned(ServerLevel level, SectSiteId site) {
        return siteAppearance(level, site).state() == SectSiteState.ABANDONED;
    }

    public static LocalizedName siteDisplayName(ServerLevel level, SectInfo original) {
        return siteAppearance(level, SectSiteId.of(original)).displayName().orElse(original.name());
    }
}
