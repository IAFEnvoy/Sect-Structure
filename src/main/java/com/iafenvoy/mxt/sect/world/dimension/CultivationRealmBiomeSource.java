package com.iafenvoy.mxt.sect.world.dimension;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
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
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Zone.FORBIDDEN_LAND;
import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Zone.values;

public final class CultivationRealmBiomeSource extends BiomeSource {
    private static final Codec<Holder<Biome>> BIOME_REFERENCE = RegistryFileCodec.create(Registries.BIOME, Biome.DIRECT_CODEC, false);
    public static final MapCodec<CultivationRealmBiomeSource> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            RegistryOps.retrieveGetter(Registries.BIOME),
            RegistryOps.retrieveGetter(Registries.CONFIGURED_CARVER),
            Codec.unboundedMap(CultivationRealmPlan.Zone.CODEC, BIOME_REFERENCE).optionalFieldOf("biomes", Map.of()).forGetter(source -> source.overrides)
    ).apply(i, CultivationRealmBiomeSource::new));
    private final EnumMap<CultivationRealmPlan.Zone, Holder<Biome>> biomes = new EnumMap<>(CultivationRealmPlan.Zone.class);
    private final Map<CultivationRealmPlan.Zone, Holder<Biome>> overrides;
    private final List<Identifier> biomeIds;
    private final ThreadLocal<Columns> columns = ThreadLocal.withInitial(Columns::new);
    private final Holder<ConfiguredWorldCarver<?>> oceanCarver;
    private final Cache<BiomeGenerationSettings, BiomeGenerationSettings> shelfGeneration = CacheBuilder.newBuilder().weakKeys().build();

    private CultivationRealmBiomeSource(HolderGetter<Biome> registry, HolderGetter<ConfiguredWorldCarver<?>> carvers,
                                        Map<CultivationRealmPlan.Zone, Holder<Biome>> overrides) {
        this.oceanCarver = carvers.getOrThrow(ResourceKey.create(Registries.CONFIGURED_CARVER, Sect.id("cultivation_realm/ocean_chamber")));
        this.overrides = Map.copyOf(overrides);
        Holder<Biome> forbiddenOverride = overrides.get(FORBIDDEN_LAND);
        for (CultivationRealmPlan.Zone zone : values()) {
            Holder<Biome> override = overrides.get(zone);
            if (override == null && zone.isForbidden()) override = forbiddenOverride;
            this.biomes.put(zone, override != null ? override : registry.getOrThrow(zone.defaultBiome()));
        }
        this.biomeIds = this.biomes.values().stream().map(biome -> biome.unwrapKey().orElseThrow().identifier()).toList();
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

    BiomeGenerationSettings generationSettings(Holder<Biome> biome) {
        BiomeGenerationSettings original = biome.value().getGenerationSettings();
        if (!biome.is(Biomes.WARM_OCEAN) && !biome.is(Biomes.DEEP_OCEAN) && !biome.is(Biomes.FROZEN_OCEAN))
            return original;
        return this.shelfGeneration.asMap().computeIfAbsent(original,
                settings -> new BiomeGenerationSettings(HolderSet.direct(this.oceanCarver), settings.features()));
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
