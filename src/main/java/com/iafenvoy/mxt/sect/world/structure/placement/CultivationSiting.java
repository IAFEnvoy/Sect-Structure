package com.iafenvoy.mxt.sect.world.structure.placement;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Theme;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

/**
 * Primary-start density across a domain, with distances in equivalent domain radii.
 */
public record CultivationSiting(double centerChance, double edgeChance, double innerRadius, double outerRadius) {
    private static final TagKey<Biome> CULTIVATION_ONLY = TagKey.create(Registries.BIOME, Sect.id("has_structure/cultivation_primary_only"));
    private static final CultivationSiting UNRESTRICTED = new CultivationSiting(1, 1, 0, 1);
    public static final MapCodec<CultivationSiting> FIELD = RecordCodecBuilder.<CultivationSiting>create(i -> i.group(
                    Codec.doubleRange(0, 1).fieldOf("center_chance").forGetter(CultivationSiting::centerChance),
                    Codec.doubleRange(0, 1).fieldOf("edge_chance").forGetter(CultivationSiting::edgeChance),
                    Codec.doubleRange(0, 8).fieldOf("inner_radius").forGetter(CultivationSiting::innerRadius),
                    Codec.doubleRange(0, 8).fieldOf("outer_radius").forGetter(CultivationSiting::outerRadius)
            ).apply(i, CultivationSiting::new)).validate(s -> s.outerRadius > s.innerRadius && s.centerChance >= s.edgeChance
                    ? DataResult.success(s) : DataResult.error(() -> "Expected outer_radius > inner_radius and center_chance >= edge_chance"))
            .optionalFieldOf("cultivation_siting", UNRESTRICTED);

    public static boolean permitsPrimaryBiome(Structure.GenerationContext context, Holder<Biome> biome) {
        return context.biomeSource() instanceof CultivationRealmBiomeSource || !biome.is(CULTIVATION_ONLY);
    }

    public boolean allows(Structure.GenerationContext context, ChunkPos root) {
        Climate.Sampler sampler = context.randomState().sampler();
        if (!(sampler.continentalness() instanceof CultivationRealmTerrain)) return true;
        return this.allows(context.seed(), root, CultivationRealmTerrain.plan(sampler));
    }

    public boolean allows(long seed, ChunkPos root, CultivationRealmPlan plan) {
        // All districts and reservation checks roll for the same root, independent of chunk load order.
        double roll = roll(seed, root);
        return roll < this.chance(root, plan) && permitsNaturalStructure(seed, root, plan);
    }

    public static boolean permitsNaturalStructure(Structure.GenerationContext context) {
        return permitsNaturalStructure(context, context.chunkPos());
    }

    public static boolean permitsNaturalStructure(Structure.GenerationContext context, ChunkPos root) {
        Climate.Sampler sampler = context.randomState().sampler();
        return !(sampler.continentalness() instanceof CultivationRealmTerrain) || permitsNaturalStructure(context.seed(), root, CultivationRealmTerrain.plan(sampler));
    }

    public static boolean permitsNaturalStructure(long seed, ChunkPos root, CultivationRealmPlan plan) {
        int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
        return !plan.isEndlessSea(x, z) && (survivesDomainRoll(seed, root) || !sparseTheme(plan.themeAt(x, z)));
    }

    public static boolean permitsNaturalStructure(long seed, ChunkPos root, @Nullable Theme theme) {
        return !sparseTheme(theme) || survivesDomainRoll(seed, root);
    }

    private static boolean sparseTheme(@Nullable Theme theme) {
        return theme == Theme.DESERT || theme == Theme.FROZEN;
    }

    private static boolean survivesDomainRoll(long seed, ChunkPos root) {
        return HashCommon.murmurHash3(seed ^ root.pack() ^ 0x35980343749cc089L) >= 0;
    }

    public static double roll(long seed, ChunkPos root) {
        return (HashCommon.murmurHash3(seed ^ root.pack() ^ 0x6ff521b73c89a41dL) >>> 11) * 0x1.0p-53;
    }

    /**
     * Local relief at settlement scale, independent of the orientation of a ridge.
     */
    public static double ruggedness(CultivationRealmPlan plan, int x, int z) {
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            double y = plan.sample(x + (int) Math.round(80 * Math.cos(angle)),
                    z + (int) Math.round(80 * Math.sin(angle))).floor();
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return Math.clamp((high - low - 6) / 38, 0, 1);
    }

    public double chance(ChunkPos root, CultivationRealmPlan plan) {
        return this.chance(root, plan, plan.sample(root.getMiddleBlockX(), root.getMiddleBlockZ()));
    }

    public double chance(ChunkPos root, CultivationRealmPlan plan, CultivationRealmPlan.Column surface) {
        double chance = this.domainChance(root, plan);
        if (chance == 0 || chance == 1) return chance;
        double slope = ruggedness(plan, root.getMiddleBlockX(), root.getMiddleBlockZ());
        double mountain = Math.max(mountainWeight(surface), surface.zone().isHighland() ? .34 : 0);
        double upland = CultivationRealmPlan.smooth(Math.max(mountain * 3, slope * .9));
        return Math.min(1, chance * (.13 + .55 * slope + 2.75 * mountain) * (.45 + .55 * upland));
    }

    public static double mountainWeight(CultivationRealmPlan.Column surface) {
        return CultivationRealmPlan.smooth((surface.mountainRelief() - 8) / 52);
    }

    public static boolean mountainCampusTerrain(CultivationRealmPlan.Column surface) {
        return surface.zone().isHighland() && !surface.island() && surface.waterLevel() == 0;
    }

    private double domainChance(ChunkPos root, CultivationRealmPlan plan) {
        if (this.centerChance == this.edgeChance) return this.centerChance;
        int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
        CultivationRealmPlan.DomainCenter center = plan.domainCenterAt(x, z);
        if (center == null) return this.edgeChance;
        double t = (center.relativeDistance(x, z) - this.innerRadius) / (this.outerRadius - this.innerRadius);
        return this.centerChance + (this.edgeChance - this.centerChance) * CultivationRealmPlan.smooth(t);
    }
}
