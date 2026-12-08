package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryFileCodec;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.NonNull;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Zone.*;

public final class CultivationRealmBiomeSource extends BiomeSource {
    private static final Codec<Holder<Biome>> BIOME_REFERENCE =
            RegistryFileCodec.create(Registries.BIOME, Biome.DIRECT_CODEC, false);
    public static final MapCodec<CultivationRealmBiomeSource> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            RegistryOps.retrieveGetter(Registries.BIOME),
            RegistryOps.retrieveGetter(Registries.PLACED_FEATURE),
            Codec.unboundedMap(CultivationRealmPlan.Zone.CODEC, BIOME_REFERENCE)
                    .optionalFieldOf("biomes", Map.of()).forGetter(source -> source.overrides)
    ).apply(i, CultivationRealmBiomeSource::new));
    private final EnumMap<CultivationRealmPlan.Zone, Holder<Biome>> biomes = new EnumMap<>(CultivationRealmPlan.Zone.class);
    private final Map<CultivationRealmPlan.Zone, Holder<Biome>> overrides;
    private final List<Identifier> biomeIds;
    private final Holder<PlacedFeature> grotto, dripstone;
    private final Set<Holder<Biome>> grottoBiomes, dripstoneBiomes;
    private final ThreadLocal<Columns> columns = ThreadLocal.withInitial(Columns::new);

    private CultivationRealmBiomeSource(HolderGetter<Biome> registry, HolderGetter<PlacedFeature> features,
                                        Map<CultivationRealmPlan.Zone, Holder<Biome>> overrides) {
        this.overrides = Map.copyOf(overrides);
        Holder<Biome> forbiddenOverride = overrides.get(FORBIDDEN_LAND);
        for (CultivationRealmPlan.Zone zone : values()) {
            Holder<Biome> override = overrides.get(zone);
            if (override == null && zone.isForbidden()) override = forbiddenOverride;
            this.biomes.put(zone, override != null ? override : registry.getOrThrow(zone.defaultBiome()));
        }
        this.biomeIds = this.biomes.values().stream().map(biome -> biome.unwrapKey().orElseThrow().identifier()).toList();
        this.grotto = features.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Sect.id("blessed_grotto")));
        this.dripstone = features.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Sect.id("cultivation_realm/dripstone_cluster")));
        this.grottoBiomes = Set.copyOf(List.of(this.biomes.get(TEMPERATE_LOWLANDS), this.biomes.get(TEMPERATE_FOREST), this.biomes.get(BAMBOO_VALLEY),
                this.biomes.get(CLOUD_PINE_HIGHLANDS)));
        HashSet<Holder<Biome>> dripstoneAreas = new HashSet<>(List.of(this.biomes.get(CLOUD_PINE_HIGHLANDS), this.biomes.get(FROSTSTONE_PEAKS),
                this.biomes.get(SUNBAKED_MESA)));
        this.biomes.forEach((zone, biome) -> {
            if (zone.isForbidden()) dripstoneAreas.add(biome);
        });
        this.dripstoneBiomes = Set.copyOf(dripstoneAreas);
    }

    public List<Identifier> biomeIds() {
        return this.biomeIds;
    }

    public boolean hasBiomeOverrides() {
        return !this.overrides.isEmpty();
    }

    public Holder<Biome> biomeForZone(CultivationRealmPlan.Zone zone) {
        return this.biomes.get(zone);
    }

    public Function<Holder<Biome>, BiomeGenerationSettings> withCultivationFeatures(
            Function<Holder<Biome>, BiomeGenerationSettings> original) {
        record Settings(BiomeGenerationSettings original, BiomeGenerationSettings merged) {
        }
        ConcurrentHashMap<Holder<Biome>, Settings> cache = new ConcurrentHashMap<>();
        return biome -> {
            BiomeGenerationSettings settings = original.apply(biome);
            Settings cached = cache.get(biome);
            if (cached != null && cached.original == settings) return cached.merged;
            boolean addGrotto = this.grottoBiomes.contains(biome) && !settings.hasFeature(this.grotto.value());
            boolean addDripstone = this.dripstoneBiomes.contains(biome) && !settings.hasFeature(this.dripstone.value());
            if (!addGrotto && !addDripstone) return settings;
            return cache.compute(biome, (key, previous) -> {
                if (previous != null && previous.original == settings) return previous;
                BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
                settings.getCarvers().forEach(builder::addCarver);
                if (addGrotto) builder.addFeature(GenerationStep.Decoration.LOCAL_MODIFICATIONS, this.grotto);
                List<HolderSet<PlacedFeature>> steps = settings.features();
                for (int i = 0; i < steps.size(); i++)
                    for (Holder<PlacedFeature> feature : steps.get(i)) builder.addFeature(i, feature);
                if (addDripstone) builder.addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, this.dripstone);
                return new Settings(settings, builder.build());
            }).merged;
        };
    }

    @Override
    protected @NonNull MapCodec<CultivationRealmBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected @NonNull Stream<Holder<Biome>> collectPossibleBiomes() {
        return this.biomes.values().stream();
    }

    @Override
    public @NonNull Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.@NonNull Sampler sampler) {
        return this.biomes.get(this.columns.get().zone(CultivationRealmTerrain.plan(sampler), quartX, quartZ));
    }

    // Biomes continue underground. A section samples the same 4x4 columns at every quart Y.
    private static final class Columns {
        private CultivationRealmPlan plan;
        private int chunkX, chunkZ;
        private final CultivationRealmPlan.Zone[] zones = new CultivationRealmPlan.Zone[16];

        CultivationRealmPlan.Zone zone(CultivationRealmPlan source, int x, int z) {
            if (source != this.plan || x >> 2 != this.chunkX || z >> 2 != this.chunkZ) {
                this.plan = source;
                this.chunkX = x >> 2;
                this.chunkZ = z >> 2;
                Arrays.fill(this.zones, null);
            }
            int i = (x & 3) + 4 * (z & 3);
            if (this.zones[i] == null)
                this.zones[i] = this.plan.sample(QuartPos.toBlock(x), QuartPos.toBlock(z)).zone();
            return this.zones[i];
        }
    }
}
