package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.mixin.generation.CarvingMaskAccessor;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.CultivationLocate;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork.ForkSettings;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadPlans;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class CultivationRealm extends NoiseBasedChunkGenerator {
    public static final ResourceKey<Level> DEFAULT_DIMENSION = ResourceKey.create(Registries.DIMENSION, Sect.id("cultivation"));
    public static final int DEFAULT_COUNTY_ROAD_MAX_DISTANCE = 2048;
    public static final int DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT = 3;
    public static final int DEFAULT_COUNTY_BRIDGE_MAX_LENGTH = 128;
    public static final MapCodec<CultivationRealm> CODEC = RecordCodecBuilder.<CultivationRealm>mapCodec(i -> i.group(
            CultivationRealmBiomeSource.CODEC.forGetter(CultivationRealm::getBiomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.noiseSettings),
            CultivationRealmSettings.CODEC.forGetter(g -> g.geography),
            Codec.LONG.optionalFieldOf("salt", 0L).forGetter(CultivationRealm::salt),
            Codec.intRange(0, 4096).optionalFieldOf("county_road_max_distance", DEFAULT_COUNTY_ROAD_MAX_DISTANCE).forGetter(CultivationRealm::countyRoadMaxDistance),
            Codec.intRange(1, 8).optionalFieldOf("county_road_candidate_limit", DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT).forGetter(CultivationRealm::countyRoadCandidateLimit),
            Codec.intRange(0, 128).optionalFieldOf("county_bridge_max_length", DEFAULT_COUNTY_BRIDGE_MAX_LENGTH).forGetter(CultivationRealm::countyBridgeMaxLength),
            ForkSettings.CODEC.optionalFieldOf("county_road_forks", ForkSettings.DEFAULT).forGetter(CultivationRealm::countyRoadForks)
    ).apply(i, CultivationRealm::new)).validate(generator -> hasCultivationTerrain(generator.noiseSettings.value().noiseRouter().continents())
            ? DataResult.success(generator) : DataResult.error(() ->
            "Cultivation noise settings must use sect:cultivation_realm_terrain in noise_router.continents"));

    private final Holder<NoiseGeneratorSettings> noiseSettings;
    private final CultivationRealmSettings geography;
    private final long salt;
    private final int countyRoadMaxDistance;
    private final int countyRoadCandidateLimit;
    private final int countyBridgeMaxLength;
    private final ForkSettings countyRoadForks;

    private record Settlements(RegistryAccess registries, ChunkGeneratorStructureState state,
                               CultivationSettlements plan) {
    }

    private volatile Settlements settlements;

    private CultivationRealm(CultivationRealmBiomeSource biomes, Holder<NoiseGeneratorSettings> settings,
                             CultivationRealmSettings geography, long salt, int countyRoadMaxDistance,
                             int countyRoadCandidateLimit, int countyBridgeMaxLength, ForkSettings countyRoadForks) {
        super(biomes, configure(settings, geography));
        this.noiseSettings = settings;
        this.geography = geography;
        this.salt = salt;
        this.countyRoadMaxDistance = countyRoadMaxDistance;
        this.countyRoadCandidateLimit = countyRoadCandidateLimit;
        this.countyBridgeMaxLength = countyBridgeMaxLength;
        this.countyRoadForks = countyRoadForks;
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

    public CultivationRealm forRoadPlanning() {
        return new CultivationRealm(this.getBiomeSource(), this.noiseSettings, this.geography, this.salt,
                this.countyRoadMaxDistance, this.countyRoadCandidateLimit, this.countyBridgeMaxLength, this.countyRoadForks);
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

    private static Holder<NoiseGeneratorSettings> configure(Holder<NoiseGeneratorSettings> holder,
                                                            CultivationRealmSettings geography) {
        if (geography.equals(CultivationRealmSettings.DEFAULT)) return holder;
        NoiseGeneratorSettings settings = holder.value();
        // The router uses this field for climate, preliminary height and final density.
        NoiseRouter router = settings.noiseRouter().mapAll(function -> function instanceof CultivationRealmTerrain terrain
                ? terrain.withSettings(geography) : function);
        return Holder.direct(new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(),
                settings.defaultFluid(), router, settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(),
                settings.disableMobGeneration(), settings.isAquifersEnabled(), settings.oreVeinsEnabled(),
                settings.useLegacyRandomSource()));
    }

    @Override
    public boolean stable(@NonNull ResourceKey<NoiseGeneratorSettings> expectedPreset) {
        return this.noiseSettings.is(expectedPreset);
    }

    @Override
    public @NonNull CultivationRealmBiomeSource getBiomeSource() {
        return (CultivationRealmBiomeSource) super.getBiomeSource();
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
    public @Nullable Pair<BlockPos, Holder<Structure>> findNearestMapStructure(@NonNull ServerLevel level, @NonNull HolderSet<Structure> targets,
                                                                               @NonNull BlockPos origin, int radius, boolean createReference) {
        if (createReference || radius < 0 || SharedConstants.DEBUG_DISABLE_FEATURES || !level.getServer().isSameThread())
            return super.findNearestMapStructure(level, targets, origin, radius, createReference);
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        List<Holder<Structure>> indexed = targets.stream().filter(target -> CultivationLocate.supports(state, target)).toList();
        if (indexed.isEmpty()) return super.findNearestMapStructure(level, targets, origin, radius, false);
        Pair<BlockPos, Holder<Structure>> found = this.settlements(level.registryAccess(), state).locate().find(this, level, indexed, origin, radius);
        if (indexed.size() == targets.size()) return found;
        List<Holder<Structure>> otherTargets = targets.stream().filter(target -> !indexed.contains(target)).toList();
        Pair<BlockPos, Holder<Structure>> other = super.findNearestMapStructure(level, HolderSet.direct(otherTargets), origin, radius, false);
        return other == null || found != null && CultivationLocate.distance(origin, found.getFirst()) <= CultivationLocate.distance(origin, other.getFirst())
                ? found : other;
    }

    @Override
    public void createStructures(@NonNull RegistryAccess registries, @NonNull ChunkGeneratorStructureState state, @NonNull StructureManager structures,
                                 @NonNull ChunkAccess chunk, @NonNull StructureTemplateManager templates, @NonNull ResourceKey<Level> dimension) {
        if (isEndlessSea(state.randomState(), chunk.getPos())) return;
        this.createStarts(registries, state, structures, chunk, templates, dimension);
        if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && structures.shouldGenerateStructures() && this.countyRoadMaxDistance != 0)
            CountyRoadPlans.generate(this, state, chunk, registries, templates);
    }

    private void createStarts(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures,
                              ChunkAccess chunk, StructureTemplateManager templates, ResourceKey<Level> dimension) {
        super.createStructures(registries, state, structures, chunk, templates, dimension);
        if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && structures.shouldGenerateStructures())
            this.settlements(registries, state).generate(chunk, templates);
    }

    public void previewSettlementStarts(ServerLevel level, ChunkGeneratorStructureState state, ProtoChunk chunk) {
        if (!isEndlessSea(state.randomState(), chunk.getPos()))
            this.createStarts(level.registryAccess(), state, level.structureManager(), chunk, level.getStructureManager(), level.dimension());
    }

    @Override
    public void createReferences(@NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        if (!isEndlessSea(level.getLevel().getChunkSource().randomState(), chunk.getPos()))
            super.createReferences(level, structures, chunk);
    }

    private static boolean isEndlessSea(RandomState random, ChunkPos chunk) {
        return CultivationRealmTerrain.plan(random.sampler()).isEndlessSea(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ());
    }

    @Override
    public void applyCarvers(@NonNull WorldGenRegion region, long seed, @NonNull RandomState random,
                             @NonNull BiomeManager biomes, @NonNull StructureManager structures, @NonNull ChunkAccess chunk) {
        if (SharedConstants.DEBUG_DISABLE_FLUID_GENERATION || SharedConstants.DEBUG_DISABLE_CARVERS
                || !(random.sampler().continentalness() instanceof CultivationRealmTerrain)) {
            super.applyCarvers(region, seed, random, biomes, structures, chunk);
            return;
        }
        ChunkPos pos = chunk.getPos();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.WaterColumn[] columns = new CultivationRealmPlan.WaterColumn[256];
        boolean[] sampled = new boolean[256];
        CarvingMask mask = ((ProtoChunk) chunk).getOrCreateCarvingMask();
        CarvingMask.Mask previous = ((CarvingMaskAccessor) mask).sect$additionalMask();
        mask.setAdditionalMask((x, y, z) -> {
            if (previous.test(x, y, z)) return true;
            if (y < CultivationRealmPlan.LOWEST_PLANNED_WATER - CultivationRealmPlan.OCEAN_BED_COVER || y >= CultivationRealmPlan.MAX_LAKE_LEVEL)
                return false;
            int index = (z & 15) * 16 + (x & 15);
            if (!sampled[index]) {
                columns[index] = plan.waterColumnAt(pos.getMinBlockX() + (x & 15), pos.getMinBlockZ() + (z & 15));
                sampled[index] = true;
            }
            CultivationRealmPlan.WaterColumn water = columns[index];
            return water != null && y < water.level()
                    && y >= water.bottom() - (water.ocean() ? CultivationRealmPlan.OCEAN_BED_COVER : 1);
        });
        try {
            super.applyCarvers(region, seed, random, biomes, structures, chunk);
        } finally {
            mask.setAdditionalMask(previous);
        }
    }

    @Override
    protected @NonNull MapCodec<CultivationRealm> codec() {
        return CODEC;
    }

    @Override
    public void addDebugScreenInfo(@NonNull List<String> result, RandomState state, BlockPos pos) {
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(state.sampler());
        CultivationRealmPlan.Column column = plan.sample(pos.getX(), pos.getZ());
        CultivationRealmPlan.Site site = column.continent();
        if (site != null && column.domain() >= 0)
            result.add("Cultivation continent (" + site.gridX() + ", " + site.gridZ()
                    + ") / domain " + (column.domain() + 1) + "/" + site.domainCount() + " / " + column.theme());
        else result.add("Cultivation " + (column.island() ? "island" : "sea"));
        CultivationRealmPlan.Site plate = site != null ? site : plan.plateAt(pos.getX(), pos.getZ());
        if (plate != null) result.add("Cultivation plate (" + plate.gridX() + ", " + plate.gridZ() + ")");
    }
}
