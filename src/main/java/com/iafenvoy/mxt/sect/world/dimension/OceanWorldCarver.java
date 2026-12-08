package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import org.jspecify.annotations.NonNull;

import java.util.function.Function;

/**
 * Flooded chambers with a rounded cross-section and a solid roof below the planned seabed.
 */
public final class OceanWorldCarver extends WorldCarver<CarverConfiguration> {
    public OceanWorldCarver() {
        super(CarverConfiguration.CODEC.codec());
    }

    @Override
    public boolean isStartChunk(CarverConfiguration config, RandomSource random) {
        return random.nextFloat() < config.probability;
    }

    @Override
    public boolean carve(@NonNull CarvingContext context, @NonNull CarverConfiguration config, @NonNull ChunkAccess chunk,
                         @NonNull Function<BlockPos, Holder<Biome>> biomeGetter, @NonNull RandomSource random, @NonNull Aquifer aquifer,
                         @NonNull ChunkPos source, @NonNull CarvingMask mask) {
        if (SharedConstants.DEBUG_DISABLE_FLUID_GENERATION
                || !(context.randomState().sampler().continentalness() instanceof CultivationRealmTerrain))
            return false;
        int centerX = source.getBlockX(random.nextInt(16)), centerZ = source.getBlockZ(random.nextInt(16));
        double length = 14 + 10 * random.nextDouble(), width = 8 + 5 * random.nextDouble();
        double angle = random.nextDouble() * Math.TAU, cos = Math.cos(angle), sin = Math.sin(angle);
        ChunkPos target = chunk.getPos();
        int minX = Math.max(target.getMinBlockX(), Mth.ceil(centerX - length));
        int maxX = Math.min(target.getMaxBlockX(), Mth.floor(centerX + length));
        int minZ = Math.max(target.getMinBlockZ(), Mth.ceil(centerZ - length));
        int maxZ = Math.min(target.getMaxBlockZ(), Mth.floor(centerZ + length));
        if (minX > maxX || minZ > maxZ) return false;

        CultivationRealmPlan plan = CultivationRealmTerrain.plan(context.randomState().sampler());
        CultivationRealmPlan.WaterColumn center = plan.waterColumnAt(centerX, centerZ);
        if (center == null || !center.ocean() || center.level() - center.bottom() < 8) return false;
        int halfHeight = Mth.ceil(width * config.yScale.sample(random));
        int bottom = Math.max(context.getMinGenY() + 7, config.lavaLevel.resolveY(context)) + 1;
        int top = center.bottom() - CultivationRealmPlan.OCEAN_BED_COVER - 1;
        if (top - bottom < 2 * halfHeight) return false;
        int centerY = Math.clamp(config.y.sample(random, context), bottom + halfHeight, top - halfHeight);

        boolean carved = false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int z = minZ; z <= maxZ; z++)
            for (int x = minX; x <= maxX; x++) {
                double u = ((x - centerX) * cos + (z - centerZ) * sin) / length;
                double v = ((z - centerZ) * cos - (x - centerX) * sin) / width;
                double radial = u * u + v * v;
                if (radial >= 1) continue;
                CultivationRealmPlan.WaterColumn water = plan.waterColumnAt(x, z);
                if (water == null || !water.ocean()) continue;
                double section = halfHeight * Math.sqrt(1 - radial);
                int ceiling = Math.min(Mth.floor(centerY + section), water.bottom() - CultivationRealmPlan.OCEAN_BED_COVER - 1);
                for (int y = Mth.ceil(centerY - section); y <= ceiling; y++) {
                    if (mask.get(x & 15, y, z & 15)) continue;
                    cursor.set(x, y, z);
                    if (!this.canReplaceBlock(config, chunk.getBlockState(cursor))) continue;
                    mask.set(x & 15, y, z & 15);
                    chunk.setBlockState(cursor, Blocks.WATER.defaultBlockState());
                    carved = true;
                }
            }
        return carved;
    }
}
