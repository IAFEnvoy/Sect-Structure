package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.ContinentMapService;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectJigsawStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.mojang.datafixers.util.Pair;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletionException;

/**
 * Resolves nearest settlement starts from the same continent tables used by world generation.
 */
public final class CultivationLocate {
    private static final Identifier COUNTY = Sect.id("county");
    private static final int LOCATE_MARGIN = 32;
    private static final Set<Identifier> CAMPUSES = Set.of(Tier.LARGE.structure(), Tier.ENORMOUS.structure());

    private record Target(Holder<Structure> structure, Identifier id, RandomSpreadStructurePlacement placement,
                          int spacing) {
        boolean county() {
            return COUNTY.equals(this.id);
        }
    }

    private record Candidate(Target target, ChunkPos root, BlockPos position,
                             double distanceSqr) implements Comparable<Candidate> {
        @Override
        public int compareTo(Candidate other) {
            int order = Double.compare(this.distanceSqr, other.distanceSqr);
            if (order != 0) return order;
            order = Long.compare(this.root.pack(), other.root.pack());
            return order != 0 ? order : this.target.id().compareTo(other.target.id());
        }
    }

    private final CultivationSettlements settlements;
    private final ChunkGeneratorStructureState state;
    private final CultivationRealmPlan geography;
    private final Cache<Site, Map<Identifier, List<ChunkPos>>> sects = CacheBuilder.newBuilder().maximumSize(24).build();
    private final Cache<ChunkPos, Set<Identifier>> checked = CacheBuilder.newBuilder().maximumSize(4096).expireAfterWrite(Duration.ofMinutes(5)).build();
    private final Cache<ChunkPos, BlockPos> gates = CacheBuilder.newBuilder().maximumSize(512).build();

    CultivationLocate(CultivationSettlements settlements, ChunkGeneratorStructureState state) {
        this.settlements = settlements;
        this.state = state;
        this.geography = CultivationRealmTerrain.plan(state.randomState().sampler());
    }

    public static boolean supports(ChunkGeneratorStructureState state, Holder<Structure> target) {
        Identifier id = target.unwrapKey().map(ResourceKey::identifier).orElse(null);
        if (id == null) return false;
        Structure structure = target.value();
        boolean supported = switch (structure) {
            case CityStructure ignored -> COUNTY.equals(id);
            case SectJigsawStructure ignored -> id.equals(Tier.SMALL.structure()) || id.equals(Tier.MEDIUM.structure());
            case LargeSectStructure large -> large.isPrimary() && CAMPUSES.contains(id);
            default -> false;
        };
        if (!supported) return false;
        List<StructurePlacement> placements = state.getPlacementsForStructure(target);
        if (placements.size() != 1) return false;
        StructurePlacement placement = placements.getFirst();
        if (!COUNTY.equals(id) && state.possibleStructureSets().stream().noneMatch(set -> set.value().placement() == placement
                && set.value().structures().size() == 1 && set.value().structures().getFirst().structure().equals(target)))
            return false;
        if (structure instanceof LargeSectStructure)
            return placement instanceof SectPlacement sect && !sect.isDistrict();
        return placement instanceof CultivationSpreadPlacement || placement instanceof SectPlacement sect && !sect.isDistrict() || placement.getClass() == RandomSpreadStructurePlacement.class;
    }

    public @Nullable Pair<BlockPos, Holder<Structure>> find(CultivationRealmChunkGenerator generator, ServerLevel level, List<Holder<Structure>> structures, BlockPos origin, int radius) {
        List<Target> targets = structures.stream().map(holder -> {
            RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) this.state.getPlacementsForStructure(holder).getFirst();
            int spacing = placement instanceof SectPlacement sect ? sect.locateSpacing(this.state) : placement.spacing();
            return new Target(holder, holder.unwrapKey().orElseThrow().identifier(), placement, spacing);
        }).toList();
        int spacing = targets.stream().mapToInt(Target::spacing).max().orElseThrow();
        int margin = targets.stream().mapToInt(CultivationLocate::gateReach).max().orElse(0);
        int reach = (int) Math.min(2L * Level.MAX_LEVEL_SIZE, 16L * spacing * ((long) radius + 1) + LOCATE_MARGIN + margin);
        List<Site> sites = this.geography.sitesIntersecting(origin.getX(), origin.getZ(), reach).stream().sorted(Comparator.comparingDouble(site -> siteDistance(origin, site))).toList();
        boolean counties = targets.stream().anyMatch(Target::county), sects = targets.stream().anyMatch(target -> !target.county());
        boolean natural = level.structureManager().shouldGenerateStructures() && !SharedConstants.DEBUG_DISABLE_STRUCTURES;
        ChunkPos originChunk = ChunkPos.containing(origin);
        Candidate best = null;
        for (Site site : sites) {
            if (best != null && Math.sqrt(siteDistance(origin, site)) > Math.sqrt(best.distanceSqr()) + margin) break;
            Set<ChunkPos> surveyed = ContinentMapService.surveyedStructureRoots(level, site, sects, counties);
            Map<Identifier, List<ChunkPos>> planned = natural && sects ? this.sects.asMap().computeIfAbsent(site, this::planSects) : Map.of();
            List<Candidate> candidates = new ArrayList<>();
            for (Target target : targets) {
                Set<ChunkPos> roots = new HashSet<>(surveyed);
                if (natural && target.county())
                    this.settlements.countySites().survey(target.structure(), site).keySet().forEach(root -> roots.add(ChunkPos.unpack(root)));
                else if (target.id().equals(Tier.SMALL.structure()))
                    // Failed layouts of any tier may generate a full small sect at the same registered start.
                    planned.values().forEach(roots::addAll);
                else
                    roots.addAll(planned.getOrDefault(target.id(), List.of()));
                for (ChunkPos root : roots) {
                    Candidate candidate = candidate(target, root, origin, originChunk, radius);
                    if (candidate != null && (best == null || candidate.distanceSqr() <= best.distanceSqr()))
                        candidates.add(candidate);
                }
            }
            Collections.sort(candidates);
            if (candidates.isEmpty()) continue;
            SettlementLocateResults results = ContinentMapService.settlementLocateResults(level, site);
            for (Candidate candidate : candidates) {
                if (best != null && candidate.distanceSqr() > best.distanceSqr()) break;
                if (!this.starts(generator, level, results, candidate.root(), natural).contains(candidate.target().id()))
                    continue;
                BlockPos position = candidate.position();
                if (candidate.target().structure().value() instanceof LargeSectStructure campus) {
                    position = this.gates.getIfPresent(candidate.root());
                    if (position == null) {
                        // The locate cache stores IDs. Recover a missing gate from the shared noise plan.
                        Optional<CultivationSettlements.Choice> choice = this.settlements.sect(campus, candidate.root(), level, level.getStructureManager());
                        if (choice.isEmpty()) continue;
                        position = choice.get().pieces().pieces().getFirst().getLocatorPosition();
                        this.gates.put(candidate.root(), position);
                    }
                }
                Candidate actual = new Candidate(candidate.target(), candidate.root(), position, distanceSqr(origin, position));
                if (best == null || actual.compareTo(best) < 0) best = actual;
            }
        }
        return best == null ? null : Pair.of(best.position(), best.target().structure());
    }

    private Map<Identifier, List<ChunkPos>> planSects(Site site) {
        Map<Identifier, List<ChunkPos>> roots = new HashMap<>();
        for (SectForecast.Candidate candidate : this.settlements.forecast().survey(this.geography, site))
            roots.computeIfAbsent(candidate.structure(), _ -> new ArrayList<>()).add(candidate.root());
        return roots;
    }

    private static @Nullable Candidate candidate(Target target, ChunkPos root, BlockPos origin, ChunkPos originChunk, int radius) {
        int spacing = target.spacing();
        if (Math.abs(Math.floorDiv(root.x(), spacing) - Math.floorDiv(originChunk.x(), spacing)) > radius
                || Math.abs(Math.floorDiv(root.z(), spacing) - Math.floorDiv(originChunk.z(), spacing)) > radius)
            return null;
        BlockPos position = target.placement().getLocatePos(root);
        double distance = distanceSqr(origin, position);
        if (target.structure().value() instanceof LargeSectStructure) {
            double lower = Math.max(0, Math.sqrt(distance) - gateReach(target));
            distance = lower * lower;
        }
        return new Candidate(target, root, position, distance);
    }

    private static int gateReach(Target target) {
        return target.structure().value() instanceof LargeSectStructure campus
                ? (int) Math.ceil(Math.sqrt(2) * (campus.campusReach() + 16)) : 0;
    }

    public static double distanceSqr(BlockPos origin, BlockPos position) {
        double x = (long) position.getX() - origin.getX(), z = (long) position.getZ() - origin.getZ();
        return x * x + z * z;
    }

    private static double siteDistance(BlockPos origin, Site site) {
        double radius = Math.max(0, Math.hypot(origin.getX() - site.centerX(), origin.getZ() - site.centerZ()) - site.reach() - LOCATE_MARGIN);
        return radius * radius;
    }

    private Set<Identifier> starts(CultivationRealmChunkGenerator generator, ServerLevel level, SettlementLocateResults results, ChunkPos root, boolean natural) {
        ServerChunkCache chunks = level.getChunkSource();
        Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        ChunkAccess loaded = chunks.getChunkNow(root.x(), root.z());
        if (loaded != null) {
            Set<Identifier> starts = this.readStarts(loaded, registry);
            this.checked.put(root, starts);
            return starts;
        }
        return this.checked.asMap().computeIfAbsent(root, pos -> {
            Set<Identifier> saved = this.savedStarts(level, pos);
            if (saved != null) return saved;
            if (!natural) return Set.of();
            Set<Identifier> verified = results.get(root);
            if (verified != null) return verified;
            PalettedContainerFactory containers = PalettedContainerFactory.create(level.registryAccess());
            ProtoChunk probe = new ProtoChunk(pos, UpgradeData.EMPTY, level, containers, null);
            generator.previewSettlementStarts(level, this.state, probe);
            Set<Identifier> starts = this.readStarts(probe, registry);
            results.record(root, starts);
            return starts;
        });
    }

    private Set<Identifier> readStarts(ChunkAccess chunk, Registry<Structure> registry) {
        Set<Identifier> starts = new HashSet<>();
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid()) continue;
            Identifier id = registry.getKey(start.getStructure());
            if (start.getStructure() instanceof LargeSectStructure campus && campus.isPrimary()
                    && start.getPieces().getFirst() instanceof MountainWorksPiece piece && piece.hasCampusGate())
                this.gates.put(chunk.getPos(), piece.getLocatorPosition());
            if (id != null) starts.add(id);
        }
        return Set.copyOf(starts);
    }

    private static @Nullable CompoundTag savedChunk(ServerLevel level, ChunkPos pos) {
        CollectFields fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"), new FieldSelector("structures", CompoundTag.TYPE, "starts"));
        try {
            level.getChunkSource().chunkScanner().scanChunk(pos, fields).join();
        } catch (CompletionException e) {
            Sect.LOGGER.warn("Unable to read settlement starts at {}", pos, e);
            return new CompoundTag();
        }
        if (!(fields.getResult() instanceof CompoundTag chunk) || !SerializableChunkData.getChunkStatusFromTag(chunk).isOrAfter(ChunkStatus.STRUCTURE_STARTS))
            return null;
        return chunk.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts");
    }

    private @Nullable Set<Identifier> savedStarts(ServerLevel level, ChunkPos pos) {
        CompoundTag chunk = savedChunk(level, pos);
        if (chunk == null) return null;
        Set<Identifier> starts = new HashSet<>();
        chunk.forEach((key, tag) -> {
            if (tag instanceof CompoundTag start && !start.getListOrEmpty("Children").isEmpty()) {
                Identifier id = Identifier.tryParse(key);
                if (id != null && CAMPUSES.contains(id)) {
                    CompoundTag piece = start.getListOrEmpty("Children").getCompoundOrEmpty(0);
                    piece.getLong("campus_gate").ifPresent(gate -> this.gates.put(pos, BlockPos.of(gate)));
                }
                if (id != null) starts.add(id);
            }
        });
        return Set.copyOf(starts);
    }
}
