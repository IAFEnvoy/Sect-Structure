package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectApi;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.api.SectInfo.Id;
import com.iafenvoy.mxt.sect.api.SectInfo.Status;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasSectSurvey;
import com.iafenvoy.mxt.sect.naming.ReservedSectNames;
import com.iafenvoy.mxt.sect.naming.SectNameRules;
import com.iafenvoy.mxt.sect.naming.SectNaming;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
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
    private final Cache<ContinentId, List<SectForecast.Candidate>> cache = CacheBuilder.newBuilder().maximumSize(16).build();
    private final Map<ContinentId, CompletableFuture<List<SectForecast.Candidate>>> pending = new HashMap<>();
    private final ServerLevel level;
    private final CultivationRealmPlan plan;
    private final SectForecast forecast;
    private final Executor worker;
    private final String surveySuffix, seedSuffix;
    private final Identifier dimension;
    private final long seed;

    SectDirectory(ServerLevel level, CultivationRealmPlan plan, SectForecast forecast, Executor worker, String surveySuffix, String seedSuffix) {
        this.level = level;
        this.plan = plan;
        this.worker = worker;
        this.dimension = level.dimension().identifier();
        this.seed = level.getSeed();
        this.surveySuffix = surveySuffix;
        this.seedSuffix = seedSuffix;
        this.forecast = forecast;
    }

    CompletableFuture<List<SectForecast.Candidate>> request(CultivationRealmPlan.Site site) {
        ContinentId id = ContinentId.of(site, this.level.dimension());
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
        CompletableFuture.supplyAsync(() -> {
            WorldgenPriority.checkpoint();
            return this.forecast.survey(this.plan.independentSurvey(), site);
        }, this.worker).whenComplete((entries, failure) -> server.execute(() -> {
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

    // The chart keys its markers and reserved names by physical structure. Keep that convention
    // internally, but retain a unique forecast root's logical ID across a downgrade to small.
    List<SectInfo> publicSnapshot(ContinentId continent, List<SectForecast.Candidate> displayed,
                                  List<SectForecast.Candidate> original) {
        List<SectInfo> entries = this.snapshot(continent, displayed);
        if (entries.isEmpty()) return entries;
        Map<ChunkPos, Tier> tiers = new HashMap<>();
        for (SectForecast.Candidate candidate : original)
            tiers.merge(candidate.root(), candidate.tier(), (a, b) -> Tier.SMALL);
        for (SectInfo entry : entries) if (entry.tier() != Tier.SMALL) tiers.remove(entry.id().startChunk());
        return entries.stream().map(entry -> {
            ChunkPos root = entry.id().startChunk();
            Tier planned = tiers.getOrDefault(root, Tier.SMALL);
            if (planned == Tier.SMALL) return entry;
            return new SectInfo(new Id(planned.structure(), root), continent, planned, entry.position(),
                    entry.name(), entry.status(), true);
        }).toList();
    }

    List<SectInfo> snapshot(ContinentId continent, List<SectForecast.Candidate> predicted) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        Long2ObjectMap<List<AtlasSectSurvey.Start>> readings = survey == null ? Long2ObjectMap.ofEntries() : survey.readings();
        Map<Id, Site> result = new HashMap<>();
        for (SectForecast.Candidate candidate : predicted) {
            if (readings.containsKey(candidate.root().pack())) continue;
            Site site = new Site(candidate.tier(), candidate.root(), candidate.position(), Status.PLANNED);
            result.put(site.id(), site);
        }
        readings.forEach((packed, starts) -> {
            ChunkPos root = ChunkPos.unpack(packed);
            for (AtlasSectSurvey.Start start : starts) {
                if (start.district()) continue;
                BlockPos position = start.position();
                Site info = new Site(start.tier(), root, position, Status.GENERATED);
                result.put(info.id(), info);
            }
        });
        if (result.isEmpty()) return List.of();
        SectNameRules names = SectNaming.get(this.level).rules();
        ReservedSectNames assignments = this.level.getDataStorage().computeIfAbsent(ReservedSectNames.type(continent, this.seedSuffix));
        assignments.reserve(names, this.seed, this.dimension, predicted.stream().map(candidate -> new Id(candidate.structure(), candidate.root())).toList());
        assignments.reserve(names, this.seed, this.dimension, result.keySet());
        return result.values().stream().sorted().map(site -> this.entry(continent, site, assignments, names)).toList();
    }

    // Only replace the name on an already-authorized chart marker, never its physical kind or root.
    private AtlasMarker marker(SectInfo info, Optional<AtlasFootprint> footprint) {
        LocalizedName name = SectApi.siteDisplayName(this.level, info);
        if (name == info.name()) return AtlasMarker.sect(info, footprint);
        return AtlasMarker.sect(new SectInfo(info.id(), info.continent(), info.tier(), info.position(), name,
                info.status(), info.fallback()), footprint);
    }

    List<AtlasMarker> markers(ContinentId continent, List<SectForecast.Candidate> predicted) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        Long2ObjectMap<List<AtlasSectSurvey.Start>> readings = survey == null ? Long2ObjectMap.ofEntries() : survey.readings();
        List<AtlasMarker> markers = new LinkedList<>();
        for (SectInfo info : this.snapshot(continent, predicted)) {
            Optional<AtlasFootprint> footprint = readings.getOrDefault(info.id().startChunk().pack(), List.of()).stream()
                    .filter(start -> !start.district() && start.tier() == info.tier()).findFirst()
                    .flatMap(AtlasSectSurvey.Start::footprint);
            markers.add(this.marker(info, footprint));
        }
        readings.forEach((root, starts) -> starts.stream().filter(AtlasSectSurvey.Start::district)
                .map(start -> AtlasMarker.district(root, start.position(), start.tier(), start.footprint(), start.campusRoot()))
                .forEach(markers::add));
        return markers;
    }

    boolean observed(ContinentId continent, ChunkPos root) {
        AtlasSectSurvey survey = this.level.getDataStorage().get(AtlasSectSurvey.type(continent, this.surveySuffix));
        return survey != null && survey.readings().containsKey(root.pack());
    }

    List<AtlasMarker> verify(ContinentId continent, ChunkPos root, List<CultivationSettlements.PlannedSect> planned) {
        if (this.observed(continent, root)) return List.of();
        SectNameRules names = SectNaming.get(this.level).rules();
        ReservedSectNames assignments = this.level.getDataStorage().computeIfAbsent(ReservedSectNames.type(continent, this.seedSuffix));
        assignments.reserve(names, this.seed, this.dimension, planned.stream().map(sect -> new Id(sect.tier().structure(), root)).toList());
        List<AtlasMarker> changes = new ArrayList<>(TIERS.length);
        for (Tier tier : TIERS) {
            Optional<CultivationSettlements.PlannedSect> site = planned.stream().filter(sect -> sect.tier() == tier).findFirst();
            changes.add(site.map(sect -> this.marker(this.entry(continent, new Site(tier, root, sect.position(), Status.PLANNED), assignments, names), Optional.empty()))
                    .orElseGet(() -> AtlasMarker.removeSect(root, tier)));
        }
        return changes;
    }

    List<AtlasMarker> observe(ContinentId continent, LevelChunk chunk) {
        ChunkPos root = chunk.getPos();
        boolean candidate = this.forecast.mayStartAt(root);
        if (!candidate && chunk.getAllStarts().isEmpty()) return List.of();
        List<AtlasSectSurvey.Start> starts = new LinkedList<>();
        SavedDataStorage storage = this.level.getDataStorage();
        SavedDataType<AtlasSectSurvey> surveyType = AtlasSectSurvey.type(continent, this.surveySuffix);
        AtlasSectSurvey saved = storage.get(surveyType);
        List<AtlasSectSurvey.Start> previous = saved == null ? List.of() : saved.readings().getOrDefault(root.pack(), List.of());
        Registry<Structure> registry = this.level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        chunk.getAllStarts().forEach((structure, start) -> {
            if (!start.isValid()) return;
            Identifier key = registry.getKey(structure);
            StructurePiece piece = start.getPieces().getFirst();
            BlockPos center = piece.getLocatorPosition().immutable();
            if (structure instanceof LargeSectStructure && (Objects.equals(LARGE_DISTRICT, key) || Objects.equals(ENORMOUS_DISTRICT, key))) {
                Tier tier = LARGE_DISTRICT.equals(key) ? Tier.LARGE : Tier.ENORMOUS;
                Optional<AtlasFootprint> area = footprint(start.getPieces());
                if (area.isPresent()) {
                    Optional<Long> savedOwner = start.getPieces().stream().map(part -> switch (part) {
                        case MountainLandform mountain -> mountain.campusRoot();
                        case MountainWorksPiece works -> works.campusRoot();
                        default -> OptionalLong.empty();
                    }).filter(OptionalLong::isPresent).map(OptionalLong::getAsLong).findFirst();
                    starts.add(new AtlasSectSurvey.Start(tier, center, true, area, savedOwner));
                }
                return;
            }
            for (Tier tier : TIERS)
                if (Objects.equals(tier.structure(), key)) {
                    starts.add(new AtlasSectSurvey.Start(tier, center, false, footprint(start.getPieces()), Optional.empty()));
                    break;
                }
        });
        if (starts.isEmpty() && previous.isEmpty() && !candidate) return List.of();
        starts.sort(Comparator.comparing(AtlasSectSurvey.Start::tier).thenComparing(AtlasSectSurvey.Start::district));
        AtlasSectSurvey survey = saved == null ? storage.computeIfAbsent(surveyType) : saved;
        if (!survey.record(root.pack(), starts)) return List.of();
        List<AtlasMarker> changes = new ArrayList<>(TIERS.length);
        for (AtlasSectSurvey.Start old : previous)
            if (old.district() && starts.stream().noneMatch(start -> start.district() && start.tier() == old.tier()))
                changes.add(AtlasMarker.removeDistrict(root.pack(), old.tier()));
        starts.stream().filter(AtlasSectSurvey.Start::district)
                .map(start -> AtlasMarker.district(root.pack(), start.position(), start.tier(), start.footprint(), start.campusRoot()))
                .forEach(changes::add);
        ReservedSectNames assignments = this.level.getDataStorage().get(ReservedSectNames.type(continent, this.seedSuffix));
        if (assignments == null) return changes; // A first snapshot reserves the complete roster together.
        SectNameRules names = SectNaming.get(this.level).rules();
        List<AtlasSectSurvey.Start> primary = starts.stream().filter(start -> !start.district()).toList();
        assignments.reserve(names, this.seed, this.dimension, primary.stream().map(start -> new Id(start.tier().structure(), root)).toList());
        for (Tier tier : TIERS) {
            Optional<AtlasSectSurvey.Start> start = primary.stream().filter(s -> s.tier() == tier).findFirst();
            changes.add(start.map(value -> this.marker(this.entry(continent, new Site(tier, root, value.position(),
                    Status.GENERATED), assignments, names), value.footprint())).orElseGet(() -> AtlasMarker.removeSect(root, tier)));
        }
        return changes;
    }

    private static Optional<AtlasFootprint> footprint(List<StructurePiece> pieces) {
        return BoundingBox.encapsulatingBoxes(pieces.stream()
                .filter(piece -> piece instanceof PoolElementStructurePiece || piece instanceof SectStairway || piece instanceof MountainHall || piece instanceof MountainLandform)
                .map(StructurePiece::getBoundingBox).toList()).map(AtlasFootprint::of);
    }

    private SectInfo entry(ContinentId continent, Site site, ReservedSectNames assignments, SectNameRules names) {
        Id id = site.id();
        return new SectInfo(id, continent, site.tier, site.position, names.present(assignments.get(id)), site.status, false);
    }

    private record Site(Tier tier, ChunkPos root, BlockPos position, Status status) implements Comparable<Site> {
        @Override
        public int compareTo(Site other) {
            int order = this.tier.compareTo(other.tier);
            if (order != 0) return order;
            order = Integer.compare(this.root.x(), other.root.x());
            return order != 0 ? order : Integer.compare(this.root.z(), other.root.z());
        }

        Id id() {
            return new Id(this.tier.structure(), this.root);
        }
    }
}
