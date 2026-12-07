package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.api.SectInfo.Id;
import com.iafenvoy.mxt.sect.api.SectInfo.Status;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasSectNames;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasAnnotations;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasSectSurvey;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectRetreatPiece;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;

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
    private static final Identifier LARGE_DISTRICT = Sect.id("large_district"), ENORMOUS_DISTRICT = Sect.id("enormous_district");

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
                if (start.fallback() || start.district()) continue;
                Site info = new Site(start.tier(), root, start.position(), Status.GENERATED, false);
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

    List<AtlasMarker> markers(ContinentId continent, List<SectForecast.Candidate> predicted) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        Map<Long, List<AtlasSectSurvey.Start>> readings = survey == null ? Map.of() : survey.readings();
        ArrayList<AtlasMarker> markers = new ArrayList<>();
        for (SectInfo info : this.snapshot(continent, predicted)) {
            Optional<AtlasFootprint> footprint = readings.getOrDefault(info.id().startChunk().pack(), List.of()).stream()
                    .filter(start -> !start.district() && start.tier() == info.tier()).findFirst()
                    .flatMap(AtlasSectSurvey.Start::footprint);
            markers.add(AtlasMarker.sect(info, footprint));
        }
        readings.forEach((root, starts) -> starts.stream().filter(AtlasSectSurvey.Start::district)
                .map(start -> AtlasMarker.district(root, start.position(), start.tier(), start.footprint(), start.campusRoot()))
                .forEach(markers::add));
        return markers;
    }

    List<AtlasMarker> verify(ContinentId continent, ChunkPos root, List<CultivationSettlements.PlannedSect> planned) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        if (survey != null && survey.readings().containsKey(root.pack())) return List.of();
        AtlasSectNames assignments = this.level.getDataStorage().computeIfAbsent(AtlasSectNames.type(continent, this.seedSuffix));
        assignments.reserve(this.names, this.seed, this.dimension, planned.stream()
                .map(sect -> new Id(sect.tier().structure(), root)).toList());
        ArrayList<AtlasMarker> changes = new ArrayList<>(TIERS.length);
        for (Tier tier : TIERS) {
            Optional<CultivationSettlements.PlannedSect> site = planned.stream().filter(sect -> sect.tier() == tier).findFirst();
            changes.add(site.map(sect -> AtlasMarker.sect(entry(continent,
                            new Site(tier, root, sect.position(), Status.PLANNED, false), assignments), Optional.empty()))
                    .orElseGet(() -> AtlasMarker.removeSect(root, tier)));
        }
        return changes;
    }

    List<AtlasMarker> observe(ContinentId continent, LevelChunk chunk) {
        ChunkPos root = chunk.getPos();
        boolean candidate = this.forecast.mayStartAt(root);
        if (!candidate && chunk.getAllStarts().isEmpty()) return List.of();
        ArrayList<AtlasSectSurvey.Start> starts = new ArrayList<>();
        SavedDataStorage storage = this.level.getDataStorage();
        SavedDataType<AtlasSectSurvey> surveyType = AtlasSectSurvey.type(continent, this.surveySuffix);
        AtlasSectSurvey saved = storage.get(surveyType);
        List<AtlasSectSurvey.Start> previous = saved == null ? List.of() : saved.readings().getOrDefault(root.pack(), List.of());
        boolean legacy = chunk.getAllStarts().values().stream().filter(StructureStart::isValid)
                .anyMatch(start -> start.getPieces().getFirst() instanceof SectRetreatPiece);
        Registry<Structure> registry = this.level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        chunk.getAllStarts().forEach((structure, start) -> {
            if (!start.isValid()) return;
            Identifier key = registry.getKey(structure);
            StructurePiece piece = start.getPieces().getFirst();
            if (piece instanceof SectRetreatPiece) return;
            BlockPos center = piece.getLocatorPosition().immutable();
            if (structure instanceof LargeSectStructure district && (LARGE_DISTRICT.equals(key) || ENORMOUS_DISTRICT.equals(key))) {
                Tier tier = LARGE_DISTRICT.equals(key) ? Tier.LARGE : Tier.ENORMOUS;
                Optional<AtlasFootprint> area = footprint(start.getPieces());
                if (area.isPresent()) {
                    Optional<Long> owner = previous.stream().filter(old -> old.district() && old.tier() == tier
                                    && old.position().equals(center) && old.footprint().equals(area))
                            .findFirst().flatMap(AtlasSectSurvey.Start::campusRoot);
                    Optional<Long> savedOwner = start.getPieces().stream().filter(SectGroundPiece.class::isInstance)
                            .map(SectGroundPiece.class::cast).map(SectGroundPiece::districtRoot)
                            .filter(OptionalLong::isPresent).map(OptionalLong::getAsLong).findFirst();
                    starts.add(new AtlasSectSurvey.Start(tier, center, false, true, area,
                            savedOwner.or(() -> owner).or(() -> this.districtOwner(district, root))));
                }
                return;
            }
            for (Tier tier : TIERS)
                if (tier.structure().equals(key)) {
                    starts.add(new AtlasSectSurvey.Start(tier, center, false, false, footprint(start.getPieces()), Optional.empty()));
                    break;
                }
        });
        if (starts.isEmpty() && previous.isEmpty() && !candidate && !legacy) return List.of();
        starts.sort(Comparator.comparing(AtlasSectSurvey.Start::tier).thenComparing(AtlasSectSurvey.Start::district));
        AtlasSectSurvey survey = saved == null ? storage.computeIfAbsent(surveyType) : saved;
        if (!survey.record(root.pack(), starts)) return List.of();
        ArrayList<AtlasMarker> changes = new ArrayList<>(TIERS.length);
        for (AtlasSectSurvey.Start old : previous)
            if (old.district() && starts.stream().noneMatch(start -> start.district() && start.tier() == old.tier()))
                changes.add(AtlasMarker.removeDistrict(root.pack(), old.tier()));
        starts.stream().filter(AtlasSectSurvey.Start::district)
                .map(start -> AtlasMarker.district(root.pack(), start.position(), start.tier(), start.footprint(), start.campusRoot()))
                .forEach(changes::add);
        AtlasSectNames assignments = this.level.getDataStorage().get(AtlasSectNames.type(continent, this.seedSuffix));
        if (assignments == null) return changes; // A first snapshot reserves the complete roster together.
        List<AtlasSectSurvey.Start> primary = starts.stream().filter(start -> !start.district()).toList();
        assignments.reserve(this.names, this.seed, this.dimension, primary.stream().map(start -> new Id(start.tier().structure(), root)).toList());
        for (Tier tier : TIERS) {
            Optional<AtlasSectSurvey.Start> start = primary.stream().filter(s -> s.tier() == tier).findFirst();
            changes.add(start.map(value -> AtlasMarker.sect(entry(continent, new Site(tier, root, value.position(),
                    Status.GENERATED, value.fallback()), assignments), value.footprint())).orElseGet(() -> AtlasMarker.removeSect(root, tier)));
        }
        return changes;
    }

    private Optional<Long> districtOwner(LargeSectStructure district, ChunkPos root) {
        ServerChunkCache chunks = this.level.getChunkSource();
        ChunkGenerator generator = chunks.getGenerator();
        Structure.GenerationContext context = new Structure.GenerationContext(this.level.registryAccess(), generator, generator.getBiomeSource(),
                chunks.randomState(), this.level.getStructureManager(), this.seed, root, this.level, district.biomes()::contains);
        OptionalLong owner = district.districtRoot(context);
        return owner.isPresent() ? Optional.of(owner.getAsLong()) : Optional.empty();
    }

    private static Optional<AtlasFootprint> footprint(List<StructurePiece> pieces) {
        return BoundingBox.encapsulatingBoxes(pieces.stream()
                .filter(piece -> piece instanceof PoolElementStructurePiece || piece instanceof SectStairway)
                .map(StructurePiece::getBoundingBox).toList()).map(AtlasFootprint::of);
    }

    private static SectInfo entry(ContinentId continent, Site site, AtlasSectNames assignments) {
        Id id = site.id();
        return new SectInfo(id, continent, site.tier, site.position, assignments.get(id), site.status, site.fallback);
    }
}
