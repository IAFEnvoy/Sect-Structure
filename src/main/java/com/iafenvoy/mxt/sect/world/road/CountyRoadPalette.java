package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

final class CountyRoadPalette {
    private CountyRoadPalette() {
    }

    static BlockState surface(MaterialSet material, long seed, BlockPos pos) {
        List<Block> weathered = material.weatheredBlocks();
        if (weathered.isEmpty()) return material.block().defaultBlockState();
        int x = pos.getX(), z = pos.getZ();
        double wear = .8 * field(seed, x, z, 6) + .2 * noise(seed ^ 0x51a2fa78ed9c66ebL, x, z);
        if (wear < .54) return material.block().defaultBlockState();
        int choice = Math.min(weathered.size() - 1, (int) ((wear - .54) / .46 * weathered.size()));
        return weathered.get(choice).defaultBlockState();
    }

    private static double field(long seed, int x, int z, int size) {
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        double a = (double) Math.floorMod(x, size) / size, b = (double) Math.floorMod(z, size) / size;
        double leftTop = noise(seed, gx, gz), leftBottom = noise(seed, gx, gz + 1);
        double top = Math.fma(a, noise(seed, gx + 1, gz) - leftTop, leftTop);
        double bottom = Math.fma(a, noise(seed, gx + 1, gz + 1) - leftBottom, leftBottom);
        return Math.fma(b, bottom - top, top);
    }

    private static double noise(long seed, int x, int z) {
        long hash = HashCommon.murmurHash3(seed ^ ((long) x << 32) ^ Integer.toUnsignedLong(z));
        return (hash >>> 11) * 0x1.0p-53;
    }
}
