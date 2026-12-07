package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.util.List;

public final class CultivationRealm extends NoiseBasedChunkGenerator {
    public static final int DEFAULT_COUNTY_ROAD_MAX_DISTANCE = 2048;
    public static final double DEFAULT_COUNTY_ROAD_CONNECTION_CHANCE = 0.8;
    public static final int DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT = 3;
    public static final MapCodec<CultivationRealm> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            CultivationRealmBiomeSource.CODEC.forGetter(CultivationRealm::getBiomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.noiseSettings),
            CultivationRealmSettings.CODEC.forGetter(g -> g.geography),
            Codec.LONG.optionalFieldOf("salt", 0L).forGetter(CultivationRealm::salt),
            Codec.intRange(0, 4096).optionalFieldOf("county_road_max_distance", DEFAULT_COUNTY_ROAD_MAX_DISTANCE)
                    .forGetter(CultivationRealm::countyRoadMaxDistance),
            Codec.doubleRange(0, 1).optionalFieldOf("county_road_connection_chance", DEFAULT_COUNTY_ROAD_CONNECTION_CHANCE)
                    .forGetter(CultivationRealm::countyRoadConnectionChance),
            Codec.intRange(1, 8).optionalFieldOf("county_road_candidate_limit", DEFAULT_COUNTY_ROAD_CANDIDATE_LIMIT)
                    .forGetter(CultivationRealm::countyRoadCandidateLimit)
    ).apply(i, CultivationRealm::new));

    private final Holder<NoiseGeneratorSettings> noiseSettings;
    private final CultivationRealmSettings geography;
    private final long salt;
    private final int countyRoadMaxDistance;
    private final double countyRoadConnectionChance;
    private final int countyRoadCandidateLimit;

    private record Forecast(ChunkGeneratorStructureState state, SectForecast value) {
    }

    private volatile Forecast forecast;

    private record Settlements(ChunkGeneratorStructureState state, CultivationSettlements plan) {
    }

    private volatile Settlements settlements;

    private CultivationRealm(CultivationRealmBiomeSource biomes, Holder<NoiseGeneratorSettings> settings,
                             CultivationRealmSettings geography, long salt, int countyRoadMaxDistance,
                             double countyRoadConnectionChance, int countyRoadCandidateLimit) {
        super(biomes, configure(settings, geography));
        this.noiseSettings = settings;
        this.geography = geography;
        this.salt = salt;
        this.countyRoadMaxDistance = countyRoadMaxDistance;
        this.countyRoadConnectionChance = countyRoadConnectionChance;
        this.countyRoadCandidateLimit = countyRoadCandidateLimit;
    }

    public long salt() {
        return this.salt;
    }

    public int countyRoadMaxDistance() {
        return this.countyRoadMaxDistance;
    }

    public double countyRoadConnectionChance() {
        return this.countyRoadConnectionChance;
    }

    public int countyRoadCandidateLimit() {
        return this.countyRoadCandidateLimit;
    }

    public long saltedSeed(long worldSeed) {
        return this.salt == 0 ? worldSeed : HashCommon.murmurHash3(worldSeed ^ HashCommon.murmurHash3(this.salt));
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
        Forecast cached = this.forecast;
        if (cached != null && cached.state == state) return cached.value;
        SectForecast value = new SectForecast(registries, state, this.getBiomeSource());
        this.forecast = new Forecast(state, value);
        return value;
    }

    public CultivationSettlements settlements(RegistryAccess registries, ChunkGeneratorStructureState state) {
        Settlements cached = this.settlements;
        if (cached != null && cached.state() == state) return cached.plan();
        CultivationSettlements plan = new CultivationSettlements(this, registries, state);
        this.settlements = new Settlements(state, plan);
        return plan;
    }

    @Override
    public void createStructures(@NonNull RegistryAccess registries, @NonNull ChunkGeneratorStructureState state, @NonNull StructureManager structures,
                                 @NonNull ChunkAccess chunk, @NonNull StructureTemplateManager templates, @NonNull ResourceKey<Level> dimension) {
        super.createStructures(registries, state, structures, chunk, templates, dimension);
        if (!SharedConstants.DEBUG_DISABLE_STRUCTURES && structures.shouldGenerateStructures()) {
            this.settlements(registries, state).generate(chunk, templates);
            CountyRoads.generate(this, registries, state, chunk, templates);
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
