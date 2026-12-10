package com.iafenvoy.mxt.sect.world.dimension;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jspecify.annotations.NonNull;

import java.util.function.Supplier;

/**
 * Shared 2D height field in the noise router. The climate sampler also exposes it to structure biome checks.
 */
public final class CultivationRealmTerrain implements DensityFunction.SimpleFunction {
    public static final KeyDispatchDataCodec<CultivationRealmTerrain> CODEC = KeyDispatchDataCodec.of(RecordCodecBuilder.mapCodec(instance -> instance.group(
            NoiseHolder.CODEC.fieldOf("seed_noise").forGetter(t -> t.noise),
            Codec.BOOL.optionalFieldOf("river_bank_relief", false).forGetter(t -> t.riverBankRelief)
    ).apply(instance, CultivationRealmTerrain::new)));

    private record PlanKey(long seed, CultivationRealmSettings settings) {
    }

    private static final Cache<PlanKey, CultivationRealmPlan> PLANS = CacheBuilder.newBuilder().maximumSize(8).build();
    private final NoiseHolder noise;
    private final boolean riverBankRelief;
    private final CultivationRealmSettings settings;
    private final Supplier<CultivationRealmPlan> plan;

    private CultivationRealmTerrain(NoiseHolder noise, boolean riverBankRelief) {
        this(noise, riverBankRelief, CultivationRealmSettings.DEFAULT);
    }

    private CultivationRealmTerrain(NoiseHolder noise, boolean riverBankRelief, CultivationRealmSettings settings) {
        this.riverBankRelief = riverBankRelief;
        this.noise = noise;
        this.settings = settings;
        this.plan = Suppliers.memoize(() -> {
            // RandomState wires this named noise to the world's seed before any chunk or locate query.
            long seed = Double.doubleToLongBits(noise.getValue(17, 41, -29));
            return PLANS.asMap().computeIfAbsent(new PlanKey(seed, settings), key -> new CultivationRealmPlan(key.seed, key.settings));
        });
    }

    CultivationRealmTerrain withSettings(CultivationRealmSettings settings) {
        return this.settings.equals(settings) ? this : new CultivationRealmTerrain(this.noise, this.riverBankRelief, settings);
    }

    public static CultivationRealmPlan plan(ServerLevel level) {
        return plan(level.getChunkSource().randomState().sampler());
    }

    public static CultivationRealmPlan plan(Climate.Sampler sampler) {
        if (sampler.continentalness() instanceof CultivationRealmTerrain terrain) return terrain.plan.get();
        throw new IllegalStateException("Cultivation realm needs sect:cultivation_realm_terrain in the continents noise-router slot");
    }

    @Override
    public double compute(@NonNull FunctionContext context) {
        if (this.riverBankRelief) return this.plan.get().riverBankRelief(context.blockX(), context.blockZ());
        return this.plan.get().sample(context.blockX(), context.blockZ()).floor();
    }

    @Override
    public @NonNull DensityFunction mapAll(Visitor visitor) {
        NoiseHolder bound = visitor.visitNoise(this.noise);
        return visitor.apply(bound == this.noise ? this : new CultivationRealmTerrain(bound, this.riverBankRelief, this.settings));
    }

    // RandomState and NoiseChunk share equal density nodes, including repeated flat caches of this field.
    @Override
    public boolean equals(Object other) {
        return other instanceof CultivationRealmTerrain terrain && this.riverBankRelief == terrain.riverBankRelief && this.noise.equals(terrain.noise) && this.settings.equals(terrain.settings);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * this.noise.hashCode() + this.settings.hashCode()) + Boolean.hashCode(this.riverBankRelief);
    }

    @Override
    public double minValue() {
        return this.riverBankRelief ? 0 : CultivationRealmPlan.MIN_OCEAN_FLOOR;
    }

    @Override
    public double maxValue() {
        return this.riverBankRelief ? 1 : 300;
    }

    @Override
    public @NonNull KeyDispatchDataCodec<CultivationRealmTerrain> codec() {
        return CODEC;
    }
}
