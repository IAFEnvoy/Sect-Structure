package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.api.SectInfo.Id;
import com.iafenvoy.mxt.sect.api.SectInfo.Status;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.worldgen.structure.SectForecast;
import com.iafenvoy.mxt.sect.worldgen.structure.SectRetreatPiece;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Server-thread directory. Forecast workers only see the seed, registries and a private terrain cache.
 */
final class SectDirectory {
    private static final Tier[] TIERS = Tier.values();

    private record Site(Tier tier, ChunkPos root, BlockPos position, Status status, boolean fallback) {
        Id id() {
            return new Id(this.tier.structure(), this.root);
        }
    }

    private final Cache<ContinentId, List<SectForecast.Candidate>> cache = CacheBuilder.newBuilder().maximumSize(16).build();
    private final Map<ContinentId, CompletableFuture<List<SectForecast.Candidate>>> pending = new HashMap<>();
    private final ServerLevel level;
    private final CultivationRealmPlan plan;
    private final AtlasNameRules names;
    private final SectForecast forecast;
    private final Executor worker;
    private final String surveySuffix;
    private final String seedSuffix;
    private final Identifier dimension;
    private final long seed;

    SectDirectory(ServerLevel level, CultivationRealmPlan plan, AtlasNameRules names, Executor worker,
                  String surveySuffix, String seedSuffix) {
        this.level = level;
        this.plan = plan;
        this.names = names;
        this.worker = worker;
        this.dimension = level.dimension().identifier();
        this.seed = level.getSeed();
        this.surveySuffix = surveySuffix;
        this.seedSuffix = seedSuffix;
        ServerChunkCache chunks = level.getChunkSource();
        this.forecast = ((CultivationRealm) chunks.getGenerator()).sectForecast(level.registryAccess(), chunks.getGeneratorState());
    }

    CompletableFuture<List<SectForecast.Candidate>> request(CultivationRealmPlan.Site site) {
        ContinentId id = ContinentId.of(site);
        if (SharedConstants.DEBUG_DISABLE_STRUCTURES || !this.level.structureManager().shouldGenerateStructures())
            return CompletableFuture.completedFuture(List.of());
        List<SectForecast.Candidate> cached = this.cache.getIfPresent(id);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        CompletableFuture<List<SectForecast.Candidate>> running = this.pending.get(id);
        if (running != null) return running;
        if (this.pending.size() >= 32)
            return CompletableFuture.failedFuture(new RejectedExecutionException("Sect forecast queue is full"));
        CompletableFuture<List<SectForecast.Candidate>> result = new CompletableFuture<>();
        this.pending.put(id, result);
        MinecraftServer server = this.level.getServer();
        CompletableFuture.supplyAsync(() -> this.forecast.survey(this.plan.independentSurvey(), site), this.worker)
                .whenComplete((entries, failure) -> server.execute(() -> {
                    if (this.pending.remove(id) != result) return;
                    if (failure == null) {
                        this.cache.put(id, entries);
                        result.complete(entries);
                    } else result.completeExceptionally(failure);
                }));
        return result;
    }

    void stop() {
        List<CompletableFuture<List<SectForecast.Candidate>>> requests = List.copyOf(this.pending.values());
        this.pending.clear();
        requests.forEach(future -> future.completeExceptionally(new CancellationException("Server is stopping")));
    }

    List<SectInfo> snapshot(ContinentId continent, List<SectForecast.Candidate> predicted) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        Map<Long, List<AtlasSectSurvey.Start>> readings = survey == null ? Map.of() : survey.readings();
        AtlasAnnotations saved = this.level.getDataStorage().get(AtlasAnnotations.type(continent, this.seedSuffix));
        HashMap<Id, Site> result = new HashMap<>();
        for (SectForecast.Candidate candidate : predicted) {
            if (readings.containsKey(candidate.root().pack())) continue;
            Site site = new Site(candidate.tier(), candidate.root(), candidate.position(), Status.PLANNED, false);
            result.put(site.id(), site);
        }
        // Older charts stored confirmed starts as annotation marks at the root center.
        if (saved != null) for (AtlasMarker mark : saved.all()) {
            if (mark.kind() == AtlasMarker.PIN) continue;
            ChunkPos root = new ChunkPos(mark.x() >> 4, mark.z() >> 4);
            if (readings.containsKey(root.pack())) continue;
            int y = (int) Math.ceil(this.plan.sample(mark.x(), mark.z()).floor());
            Site info = new Site(TIERS[mark.kind() - 1], root, new BlockPos(mark.x(), y, mark.z()), Status.GENERATED, false);
            result.put(info.id(), info);
        }
        readings.forEach((packed, starts) -> {
            ChunkPos root = ChunkPos.unpack(packed);
            for (AtlasSectSurvey.Start start : starts) {
                Site info = new Site(start.tier(), root, start.position(), Status.GENERATED, start.fallback());
                result.put(info.id(), info);
            }
        });
        if (result.isEmpty()) return List.of();
        AtlasSectNames assignments = this.level.getDataStorage().computeIfAbsent(AtlasSectNames.type(continent, this.seedSuffix));
        assignments.reserve(this.names, this.seed, this.dimension, predicted.stream()
                .map(candidate -> new Id(candidate.tier().structure(), candidate.root())).toList());
        assignments.reserve(this.names, this.seed, this.dimension, result.keySet());
        return result.values().stream().sorted(Comparator.comparing(Site::tier)
                        .thenComparingInt(e -> e.root.x()).thenComparingInt(e -> e.root.z()))
                .map(site -> entry(continent, site, assignments)).toList();
    }

    List<AtlasMarker> observe(ContinentId continent, LevelChunk chunk) {
        ChunkPos root = chunk.getPos();
        boolean candidate = this.forecast.mayStartAt(root);
        if (!candidate && chunk.getAllStarts().isEmpty()) return List.of();
        ArrayList<AtlasSectSurvey.Start> starts = new ArrayList<>();
        Registry<Structure> registry = this.level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        chunk.getAllStarts().forEach((structure, start) -> {
            if (!start.isValid()) return;
            Identifier key = registry.getKey(structure);
            for (Tier tier : TIERS) {
                if (!tier.structure().equals(key)) continue;
                StructurePiece piece = start.getPieces().getFirst();
                starts.add(new AtlasSectSurvey.Start(tier, piece.getLocatorPosition().immutable(), piece instanceof SectRetreatPiece));
                break;
            }
        });
        if (starts.isEmpty() && !candidate) return List.of();
        starts.sort(Comparator.comparing(AtlasSectSurvey.Start::tier));
        if (!this.level.getDataStorage().computeIfAbsent(AtlasSectSurvey.type(continent, this.surveySuffix)).record(root.pack(), starts))
            return List.of();
        AtlasSectNames assignments = this.level.getDataStorage().get(AtlasSectNames.type(continent, this.seedSuffix));
        if (assignments == null) return List.of(); // A first snapshot reserves the complete roster together.
        assignments.reserve(this.names, this.seed, this.dimension, starts.stream().map(start -> new Id(start.tier().structure(), root)).toList());
        ArrayList<AtlasMarker> changes = new ArrayList<>(TIERS.length);
        for (Tier tier : TIERS) {
            Optional<AtlasSectSurvey.Start> start = starts.stream().filter(s -> s.tier() == tier).findFirst();
            changes.add(start.map(value -> AtlasMarker.sect(entry(continent, new Site(tier, root, value.position(),
                    Status.GENERATED, value.fallback()), assignments))).orElseGet(() -> AtlasMarker.removeSect(root, tier)));
        }
        return changes;
    }

    private static SectInfo entry(ContinentId continent, Site site, AtlasSectNames assignments) {
        Id id = site.id();
        return new SectInfo(id, continent, site.tier, site.position, assignments.get(id), site.status, site.fallback);
    }
}
