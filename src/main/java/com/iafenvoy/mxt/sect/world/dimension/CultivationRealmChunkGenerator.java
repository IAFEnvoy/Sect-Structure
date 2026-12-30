package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.CultivationLocate;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork.ForkSettings;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadPlans;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectLocate;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSurfaceRoad;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.SectHeightMap;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.apache.commons.lang3.mutable.MutableObject;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class CultivationRealmChunkGenerator extends NoiseBasedChunkGenerator {
    public static final int DEFAULT_COUNTY_ROAD_MAX_DISTANCE = 2048, DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT = 3, DEFAULT_COUNTY_BRIDGE_MAX_LENGTH = 128;
    public static final MapCodec<CultivationRealmChunkGenerator> CODEC = RecordCodecBuilder.<CultivationRealmChunkGenerator>mapCodec(i -> i.group(
            RegistryOps.retrieveRegistryLookup(SectResourceKeys.REALM_STRUCTURE_SET).forGetter(g -> g.realmSets),
            CultivationRealmBiomeSource.CODEC.forGetter(CultivationRealmChunkGenerator::getBiomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.noiseSettings),
            CultivationRealmSettings.CODEC.forGetter(g -> g.geography),
            Codec.LONG.optionalFieldOf("salt", 0L).forGetter(CultivationRealmChunkGenerator::salt),
            Codec.intRange(0, 4096).optionalFieldOf("county_road_max_distance", DEFAULT_COUNTY_ROAD_MAX_DISTANCE).forGetter(CultivationRealmChunkGenerator::countyRoadMaxDistance),
            Codec.intRange(1, 8).optionalFieldOf("county_road_candidate_limit", DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT).forGetter(CultivationRealmChunkGenerator::countyRoadCandidateLimit),
            Codec.intRange(0, 128).optionalFieldOf("county_bridge_max_length", DEFAULT_COUNTY_BRIDGE_MAX_LENGTH).forGetter(CultivationRealmChunkGenerator::countyBridgeMaxLength),
            ForkSettings.CODEC.optionalFieldOf("county_road_forks", ForkSettings.DEFAULT).forGetter(CultivationRealmChunkGenerator::countyRoadForks)
    ).apply(i, CultivationRealmChunkGenerator::new)).validate(generator -> hasCultivationTerrain(generator.noiseSettings.value().noiseRouter().continents())
            ? DataResult.success(generator) : DataResult.error(() -> "Cultivation noise settings must use sect:cultivation_realm_terrain in noise_router.continents"));
    private final HolderLookup.RegistryLookup<StructureSet> realmSets;
    private final Holder<NoiseGeneratorSettings> noiseSettings;
    private final CultivationRealmSettings geography;
    private final long salt;
    private final int countyRoadMaxDistance, countyRoadCandidateLimit, countyBridgeMaxLength;
    private final ForkSettings countyRoadForks;
    private final WorldgenPriority priority = new WorldgenPriority();
    // Generation point checks can re-enter createState for each map marker. Reuse only identical inputs.
    private volatile RealmStructureState structureState;
    private volatile Settlements settlements;
    private volatile VanillaStructureState vanillaStructureState;

    private CultivationRealmChunkGenerator(HolderLookup.RegistryLookup<StructureSet> realmSets, CultivationRealmBiomeSource biomes, Holder<NoiseGeneratorSettings> settings, CultivationRealmSettings geography, long salt, int countyRoadMaxDistance, int countyRoadCandidateLimit, int countyBridgeMaxLength, ForkSettings countyRoadForks) {
        super(biomes, configure(settings, geography));
        this.realmSets = realmSets;
        this.noiseSettings = settings;
        this.geography = geography;
        this.salt = salt;
        this.countyRoadMaxDistance = countyRoadMaxDistance;
        this.countyRoadCandidateLimit = countyRoadCandidateLimit;
        this.countyBridgeMaxLength = countyBridgeMaxLength;
        this.countyRoadForks = countyRoadForks;
    }

    public static boolean supports(@Nullable ServerLevel level) {
        return level != null && level.getChunkSource().getGenerator() instanceof CultivationRealmChunkGenerator;
    }

    public WorldgenPriority priority() {
        return this.priority;
    }

    public long salt() {
        return this.salt;
    }

    public int countyRoadMaxDistance() {
        return this.countyRoadMaxDistance;
    }

    public int countyRoadCandidateLimit() {
        return this.countyRoadCandidateLimit;
    }

    public int countyBridgeMaxLength() {
        return this.countyBridgeMaxLength;
    }

    public ForkSettings countyRoadForks() {
        return this.countyRoadForks;
    }

    public CultivationRealmChunkGenerator forRoadPlanning() {
        return new CultivationRealmChunkGenerator(this.realmSets, this.getBiomeSource(), this.noiseSettings, this.geography, this.salt, this.countyRoadMaxDistance, this.countyRoadCandidateLimit, this.countyBridgeMaxLength, this.countyRoadForks);
    }

    public long saltedSeed(long worldSeed) {
        return this.salt == 0 ? worldSeed : HashCommon.murmurHash3(worldSeed ^ HashCommon.murmurHash3(this.salt));
    }

    private static boolean hasCultivationTerrain(DensityFunction continents) {
        return switch (continents) {
            case CultivationRealmTerrain ignored -> true;
            case DensityFunctions.HolderHolder holder -> hasCultivationTerrain(holder.function().value());
            case DensityFunctions.MarkerOrMarked marker -> hasCultivationTerrain(marker.wrapped());
            default -> false;
        };
    }

    private static Holder<NoiseGeneratorSettings> configure(Holder<NoiseGeneratorSettings> holder, CultivationRealmSettings geography) {
        if (geography.equals(CultivationRealmSettings.DEFAULT)) return holder;
        NoiseGeneratorSettings settings = holder.value();
        // The router uses this field for climate, preliminary height and final density.
        NoiseRouter router = settings.noiseRouter().mapAll(function -> function instanceof CultivationRealmTerrain terrain ? terrain.withSettings(geography) : function);
        return Holder.direct(new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(), router, settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(), settings.isAquifersEnabled(), settings.oreVeinsEnabled(), settings.useLegacyRandomSource()));
    }

    @Override
    public boolean stable(@NonNull ResourceKey<NoiseGeneratorSettings> expectedPreset) {
        return this.noiseSettings.is(expectedPreset);
    }

    @Override
    public @NonNull CultivationRealmBiomeSource getBiomeSource() {
        return (CultivationRealmBiomeSource) super.getBiomeSource();
    }

    @Override
    public @NonNull BiomeGenerationSettings getBiomeGenerationSettings(@NonNull Holder<Biome> biome) {
        return this.getBiomeSource().generationSettings(biome);
    }

    @Override
    public @NonNull ChunkGeneratorStructureState createState(@NonNull HolderLookup<StructureSet> registry, @NonNull RandomState random, long seed) {
        if (!(random.sampler().continentalness() instanceof CultivationRealmTerrain))
            return super.createState(registry, random, seed);
        RealmStructureState cached = this.structureState;
        if (cached != null && cached.matches(registry, random, seed)) return cached;
        RealmStructureState state = RealmStructureState.create(registry, this.realmSets, random, seed, this.getBiomeSource());
        this.structureState = state;
        return state;
    }

    public SectForecast sectForecast(RegistryAccess registries, ChunkGeneratorStructureState state) {
        return this.settlements(registries, state).forecast();
    }

    public CultivationSettlements settlements(RegistryAccess registries, ChunkGeneratorStructureState state) {
        Settlements cached = this.settlements;
        if (cached != null && cached.state() == state && cached.registries() == registries) return cached.plan();
        synchronized (this) {
            cached = this.settlements;
            if (cached != null && cached.state() == state && cached.registries() == registries) return cached.plan();
            CultivationSettlements plan = new CultivationSettlements(this, registries, state);
            this.settlements = new Settlements(registries, state, plan);
            return plan;
        }
    }

    @Override
    public @Nullable Pair<BlockPos, Holder<Structure>> findNearestMapStructure(@NonNull ServerLevel level, @NonNull HolderSet<Structure> targets, @NonNull BlockPos origin, int radius, boolean createReference) {
        if (SharedConstants.DEBUG_DISABLE_FEATURES) return null;
        if (radius < 0)
            return super.findNearestMapStructure(level, targets, origin, radius, createReference);
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        if (createReference || !level.getServer().isSameThread())
            return this.findUnindexedStructure(level, state, targets, origin, radius, createReference);
        List<Holder<Structure>> indexed = targets.stream().filter(target -> CultivationLocate.supports(state, target)).toList();
        if (indexed.isEmpty()) return this.findUnindexedStructure(level, state, targets, origin, radius, false);
        Pair<BlockPos, Holder<Structure>> found = this.settlements(level.registryAccess(), state).locate().find(this, level, indexed, origin, radius);
        if (indexed.size() == targets.size()) return found;
        List<Holder<Structure>> otherTargets = targets.stream().filter(target -> !indexed.contains(target)).toList();
        Pair<BlockPos, Holder<Structure>> other = this.findUnindexedStructure(level, state, HolderSet.direct(otherTargets), origin, radius, false);
        return other == null || found != null && CultivationLocate.distanceSqr(origin, found.getFirst()) <= CultivationLocate.distanceSqr(origin, other.getFirst()) ? found : other;
    }

    private @Nullable Pair<BlockPos, Holder<Structure>> findUnindexedStructure(ServerLevel level, ChunkGeneratorStructureState state, HolderSet<Structure> targets, BlockPos origin, int radius, boolean createReference) {
        Map<RandomSpreadStructurePlacement, Set<Holder<Structure>>> spread = new LinkedHashMap<>();
        Map<ConcentricRingsStructurePlacement, Set<Holder<Structure>>> rings = new LinkedHashMap<>();
        for (Holder<Structure> target : targets) {
            for (StructurePlacement placement : state.getPlacementsForStructure(target)) {
                if (placement instanceof RandomSpreadStructurePlacement random)
                    spread.computeIfAbsent(random, ignored -> new LinkedHashSet<>()).add(target);
                else if (placement instanceof ConcentricRingsStructurePlacement concentric)
                    rings.computeIfAbsent(concentric, ignored -> new LinkedHashSet<>()).add(target);
            }
        }
        if (spread.keySet().stream().noneMatch(SectPlacement.class::isInstance))
            return super.findNearestMapStructure(level, targets, origin, radius, createReference);

        StructureManager manager = level.structureManager();
        Pair<BlockPos, Holder<Structure>> nearest = null;
        for (Map.Entry<ConcentricRingsStructurePlacement, Set<Holder<Structure>>> entry : rings.entrySet()) {
            Pair<BlockPos, Holder<Structure>> candidate = this.getNearestGeneratedStructure(entry.getValue(), level, manager, origin, createReference, entry.getKey());
            if (candidate != null && (nearest == null || origin.distSqr(candidate.getFirst()) < origin.distSqr(nearest.getFirst())))
                nearest = candidate;
        }
        Pair<BlockPos, Holder<Structure>> random = SectLocate.findNearest(level, spread, origin, radius,
                (structures, placement, chunk) -> getStructureGeneratingAt(structures, level, manager, createReference, placement, chunk));
        return nearest == null || random != null && origin.distSqr(random.getFirst()) < origin.distSqr(nearest.getFirst()) ? random : nearest;
    }

    @Override
    public void createStructures(@NonNull RegistryAccess registries, @NonNull ChunkGeneratorStructureState state, @NonNull StructureManager structures, @NonNull ChunkAccess chunk, @NonNull StructureTemplateManager templates, @NonNull ResourceKey<Level> dimension) {
        try (WorldgenPriority.Work ignored = this.priority.generating(chunk.getPos())) {
            if (isEndlessSea(state.randomState(), chunk.getPos())) return;
            this.createStarts(registries, state, structures, chunk, templates, dimension);
            if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && structures.shouldGenerateStructures() && this.countyRoadMaxDistance != 0)
                CountyRoadPlans.generate(this, state, chunk, registries, templates);
        }
    }

    private void createStarts(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates, ResourceKey<Level> dimension) {
        if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && CultivationSiting.permitsNaturalStructure(state.getLevelSeed(), chunk.getPos(), CultivationRealmTerrain.plan(state.randomState().sampler())))
            super.createStructures(registries, this.vanillaStructureState(state), structures, chunk, templates, dimension);
        if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && structures.shouldGenerateStructures())
            this.settlements(registries, state).generate(chunk, templates);
    }

    private ChunkGeneratorStructureState vanillaStructureState(ChunkGeneratorStructureState state) {
        VanillaStructureState cached = this.vanillaStructureState;
        if (cached != null && cached.original() == state) return cached.filtered();
        synchronized (this) {
            cached = this.vanillaStructureState;
            if (cached != null && cached.original() == state) return cached.filtered();
            List<Holder<StructureSet>> sets = state.possibleStructureSets().stream()
                    .filter(set -> !CultivationSettlements.managed(set)).toList();
            long seed = state.getLevelSeed();
            // Enumerate only unmanaged sets for vanilla starts and reuse the full state's placement queries.
            ChunkGeneratorStructureState filtered = new ChunkGeneratorStructureState(state.randomState(), this.getBiomeSource(), seed, seed, sets) {
                @Override
                public void ensureStructuresGenerated() {
                    state.ensureStructuresGenerated();
                }

                @Override
                public @Nullable List<ChunkPos> getRingPositionsFor(@NonNull ConcentricRingsStructurePlacement placement) {
                    return state.getRingPositionsFor(placement);
                }

                @Override
                public @NonNull List<StructurePlacement> getPlacementsForStructure(@NonNull Holder<Structure> structure) {
                    return state.getPlacementsForStructure(structure);
                }

                @Override
                public boolean hasStructureChunkInRange(@NonNull Holder<StructureSet> set, int x, int z, int range) {
                    return state.hasStructureChunkInRange(set, x, z, range);
                }
            };
            this.vanillaStructureState = new VanillaStructureState(state, filtered);
            return filtered;
        }
    }

    public void previewSettlementStarts(ServerLevel level, ChunkGeneratorStructureState state, ProtoChunk chunk) {
        if (!isEndlessSea(state.randomState(), chunk.getPos()))
            this.createStarts(level.registryAccess(), state, level.structureManager(), chunk, level.getStructureManager(), level.dimension());
    }

    @Override
    public void createReferences(@NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        try (WorldgenPriority.Work ignored = this.priority.generating(chunk.getPos())) {
            if (!isEndlessSea(level.getLevel().getChunkSource().randomState(), chunk.getPos()))
                super.createReferences(level, structures, chunk);
        }
    }

    private static boolean isEndlessSea(RandomState random, ChunkPos chunk) {
        return CultivationRealmTerrain.plan(random.sampler()).isEndlessSea(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ());
    }

    @Override
    public void buildSurface(@NonNull WorldGenRegion region, @NonNull StructureManager structures, @NonNull RandomState random, @NonNull ChunkAccess chunk) {
        try (WorldgenPriority.Work ignored = this.priority.generating(chunk.getPos())) {
            MountainLandform.beforeSurface(chunk, structures);
            super.buildSurface(region, structures, random, chunk);
        }
    }

    @Override
    public @NonNull CompletableFuture<ChunkAccess> fillFromNoise(@NonNull Blender blender, @NonNull RandomState random, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        return this.generatingAsync(chunk, () -> {
            SectHeightMap field = SharedConstants.DEBUG_DISABLE_FLUID_GENERATION ? null : SectHeightMap.collect(chunk, structures);
            CompletableFuture<ChunkAccess> noise = super.fillFromNoise(blender, random, structures, chunk);
            if (field == null) return noise;
            CultivationRealmPlan terrain = CultivationRealmTerrain.plan(random.sampler());
            BlockState ground = this.generatorSettings().value().defaultBlock();
            return noise.thenApply(filled -> {
                field.grade(filled, terrain, ground);
                return filled;
            });
        });
    }

    @Override
    public @NonNull CompletableFuture<ChunkAccess> createBiomes(@NonNull RandomState random, @NonNull Blender blender, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        return this.generatingAsync(chunk, () -> super.createBiomes(random, blender, structures, chunk));
    }

    private CompletableFuture<ChunkAccess> generatingAsync(ChunkAccess chunk, Supplier<CompletableFuture<ChunkAccess>> generate) {
        WorldgenPriority.Work work = this.priority.generating(chunk.getPos());
        try {
            CompletableFuture<ChunkAccess> result = generate.get();
            result.whenComplete((_, _) -> work.close());
            return result;
        } catch (RuntimeException | Error failure) {
            work.close();
            throw failure;
        }
    }

    @Override
    public void applyBiomeDecoration(@NonNull WorldGenLevel level, @NonNull ChunkAccess chunk, @NonNull StructureManager structures) {
        try (WorldgenPriority.Work ignored = this.priority.generating(chunk.getPos())) {
            super.applyBiomeDecoration(level, chunk, structures);
            MountainSurfaceRoad.finish(level, chunk, structures);
        }
    }

    @Override
    protected @NonNull NoiseChunk createNoiseChunk(@NonNull ChunkAccess chunk, @NonNull StructureManager structures, @NonNull Blender blender, @NonNull RandomState random) {
        NoiseSettings noise = this.generatorSettings().value().noiseSettings().clampToHeightAccessor(chunk);
        ChunkPos pos = chunk.getPos();
        return this.terrainSampler(16 / noise.getCellWidth(), random, pos.getMinBlockX(), pos.getMinBlockZ(), noise, Beardifier.forStructuresInChunk(structures, pos), blender);
    }

    public NoiseChunk terrainSampler(int cells, RandomState random, int x, int z, NoiseSettings noise, DensityFunctions.BeardifierOrMarker beardifier, Blender blender) {
        return new CultivationNoiseChunk(cells, random, x, z, noise, beardifier, this.generatorSettings().value(), this.globalFluidPicker.get(), blender);
    }

    /**
     * Two-dimensional seeded terrain and planned water. No density-column scan, aquifer, or level access.
     */
    public void samplePlanningGrid(RandomState random, int originX, int originZ, int countX, int countZ, int step, PlanningColumn output) {
        CultivationRealmPlan terrain = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.ColumnSurvey columns = terrain.columnSurvey(terrain.siteAt(originX + countX / 2 * step, originZ + countZ / 2 * step));
        DensityFunction erosionNoise = random.sampler().erosion();
        NoiseSettings noise = this.generatorSettings().value().noiseSettings();
        int min = noise.minY(), max = min + noise.height() - 1;
        for (int iz = 0; iz < countZ; iz++)
            for (int ix = 0; ix < countX; ix++) {
                int x = originX + ix * step, z = originZ + iz * step;
                CultivationRealmPlan.Column column = columns.sample(x, z);
                int surface = Math.clamp((int) Math.round(column.floor()), min, max);
                int water = column.waterLevel() == 0 ? min - 1 : Math.clamp(column.waterLevel() - 1, min - 1, max);
                float erosion = (float) erosionNoise.compute(new DensityFunction.SinglePointContext(x, surface, z));
                boolean highland = switch (column.zone()) {
                    case FROSTSTONE_PEAKS, CLOUD_PINE_HIGHLANDS, SUNBAKED_MESA ->
                            !this.getBiomeSource().biomeForZone(column.zone()).is(Biomes.PLAINS);
                    default -> false;
                };
                output.accept(x, z, surface, water, erosion, highland);
            }
    }

    @Override
    protected @NonNull OptionalInt iterateNoiseColumn(@NonNull LevelHeightAccessor height, @NonNull RandomState random, int x, int z, @Nullable MutableObject<NoiseColumn> column, @Nullable Predicate<BlockState> tester) {
        NoiseGeneratorSettings settings = this.generatorSettings().value();
        NoiseSettings noise = settings.noiseSettings().clampToHeightAccessor(height);
        int cellHeight = noise.getCellHeight();
        int cellCount = noise.height() / cellHeight;
        if (cellCount <= 0) return OptionalInt.empty();

        BlockState[] states = column == null ? null : new BlockState[noise.height()];
        if (column != null) column.setValue(new NoiseColumn(noise.minY(), states));
        int width = noise.getCellWidth();
        int offsetX = Math.floorMod(x, width), offsetZ = Math.floorMod(z, width);
        NoiseChunk sampler = this.terrainSampler(1, random, x - offsetX, z - offsetZ, noise, Beardifier.EMPTY, Blender.empty());
        double xFraction = (double) offsetX / width, zFraction = (double) offsetZ / width;
        int minY = Math.floorDiv(noise.minY(), cellHeight) * cellHeight;
        sampler.initializeForFirstCellX();
        sampler.advanceCellX(0);
        try {
            for (int cell = cellCount - 1; cell >= 0; cell--) {
                sampler.selectCellYZ(cell, 0);
                for (int dy = cellHeight - 1; dy >= 0; dy--) {
                    int index = cell * cellHeight + dy;
                    int y = minY + index;
                    sampler.updateForY(y, (double) dy / cellHeight);
                    sampler.updateForX(x, xFraction);
                    sampler.updateForZ(z, zFraction);
                    BlockState state = sampler.getInterpolatedState();
                    if (state == null) state = settings.defaultBlock();
                    if (states != null) states[index] = state;
                    if (tester != null && tester.test(state)) return OptionalInt.of(y + 1);
                }
            }
            return OptionalInt.empty();
        } finally {
            sampler.stopInterpolation();
        }
    }

    @Override
    public void applyCarvers(@NonNull WorldGenRegion region, long seed, @NonNull RandomState random, @NonNull BiomeManager biomes, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        try (WorldgenPriority.Work ignored = this.priority.generating(chunk.getPos())) {
            this.carve(region, seed, random, biomes, structures, chunk);
        }
    }

    private void carve(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes, StructureManager structures, ChunkAccess chunk) {
        if (SharedConstants.DEBUG_DISABLE_FLUID_GENERATION || SharedConstants.DEBUG_DISABLE_CARVERS || !(random.sampler().continentalness() instanceof CultivationRealmTerrain)) {
            super.applyCarvers(region, seed, random, biomes, structures, chunk);
            return;
        }
        ChunkPos pos = chunk.getPos();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.WaterColumn[] columns = new CultivationRealmPlan.WaterColumn[256];
        boolean[] sampled = new boolean[256];
        CarvingMask mask = ((ProtoChunk) chunk).getOrCreateCarvingMask();
        CarvingMask.Mask previous = mask.additionalMask;
        mask.setAdditionalMask((x, y, z) -> {
            if (previous.test(x, y, z)) return true;
            if (y < CultivationRealmPlan.LOWEST_PLANNED_WATER - CultivationRealmPlan.OCEAN_BED_COVER || y >= CultivationRealmPlan.MAX_PLANNED_WATER_LEVEL)
                return false;
            int index = (z & 15) * 16 + (x & 15);
            if (!sampled[index]) {
                columns[index] = plan.waterColumnAt(pos.getMinBlockX() + (x & 15), pos.getMinBlockZ() + (z & 15));
                sampled[index] = true;
            }
            CultivationRealmPlan.WaterColumn water = columns[index];
            if (water == null || y >= water.level()) return false;
            return y >= (water.wallFrom() > 0 ? water.wallFrom() : water.bottom() - (water.ocean() ? CultivationRealmPlan.OCEAN_BED_COVER : 1));
        });
        try {
            super.applyCarvers(region, seed, random, biomes, structures, chunk);
        } finally {
            mask.setAdditionalMask(previous);
        }
    }

    @Override
    protected @NonNull MapCodec<CultivationRealmChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public void addDebugScreenInfo(@NonNull List<String> result, RandomState state, BlockPos pos) {
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(state.sampler());
        CultivationRealmPlan.Column column = plan.sample(pos.getX(), pos.getZ());
        CultivationRealmPlan.Site site = column.continent();
        if (site != null && column.domain() >= 0)
            result.add("Cultivation continent (" + site.gridX() + ", " + site.gridZ() + ") / domain " + (column.domain() + 1) + "/" + site.domainCount() + " / " + column.theme());
        else result.add("Cultivation " + (column.island() ? "island" : "sea"));
        CultivationRealmPlan.Site plate = site != null ? site : plan.plateAt(pos.getX(), pos.getZ());
        if (plate != null) result.add("Cultivation plate (" + plate.gridX() + ", " + plate.gridZ() + ")");
    }

    @FunctionalInterface
    public interface PlanningColumn {
        void accept(int x, int z, int surface, int water, float erosion, boolean highland);
    }

    private record Settlements(RegistryAccess registries, ChunkGeneratorStructureState state,
                               CultivationSettlements plan) {
    }

    private record VanillaStructureState(ChunkGeneratorStructureState original, ChunkGeneratorStructureState filtered) {
    }
}
