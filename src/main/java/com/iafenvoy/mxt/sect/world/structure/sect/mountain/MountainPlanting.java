package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BambooLeaves;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;
import java.util.function.Predicate;

record MountainPlanting(BlockPos column, Kind kind) {
    private static final int MARGIN = 4;

    enum Kind {SPRUCE, OAK, BAMBOO}

    static List<MountainPlanting> plan(MountainShape terrain, Set<BlockPos> roads, BlockPos origin, long seed,
                                       Predicate<BlockPos> snowy, int limit) {
        Set<BlockPos> roadColumns = new HashSet<>();
        for (BlockPos road : roads) roadColumns.add(road.atY(0));
        Map<ChunkPos, BlockPos> options = new HashMap<>();
        for (MountainShape.Span span : terrain.spans()) {
            if (span.footpath() && (HashCommon.murmurHash3(seed ^ span.to.asLong()) & 3) != 0) continue;
            double length = Math.hypot(span.dx, span.dz);
            if (length < 1) continue;
            for (int offset : new int[]{-12, 12, -20, 20}) {
                BlockPos sample = origin.offset(span.to.atY(0)).offset((int) Math.round(offset * span.dz / length), 0,
                        (int) Math.round(-offset * span.dx / length));
                ChunkPos chunk = ChunkPos.containing(sample);
                long variation = HashCommon.murmurHash3(seed ^ chunk.pack());
                BlockPos position = new BlockPos(chunk.getMinBlockX() + MARGIN + (int) (variation & 7), 0,
                        chunk.getMinBlockZ() + MARGIN + (int) (variation >>> 3 & 7)).subtract(origin.atY(0));
                options.put(chunk, position);
            }
        }
        ArrayList<BlockPos> ordered = new ArrayList<>(options.values());
        ordered.sort(Comparator.comparingLong(p -> HashCommon.murmurHash3(seed ^ p.asLong())));
        ArrayList<MountainPlanting> result = new ArrayList<>();
        for (BlockPos p : ordered) {
            int x = p.getX(), z = p.getZ();
            if (result.stream().anyMatch(plant -> plant.column().distSqr(p) < 22 * 22)
                    || terrain.terraces().stream().anyMatch(pad -> pad.distance(x, z) < 7)
                    || terrain.plazas().stream().anyMatch(plaza -> plaza.paving() != MountainShape.Paving.NONE
                    && plaza.distanceSquared(x, z) < (plaza.radius() + 8) * (plaza.radius() + 8))) continue;
            boolean clear = true;
            for (int dx = -5; dx <= 5 && clear; dx++)
                for (int dz = -5; dz <= 5 && clear; dz++)
                    clear = !roadColumns.contains(p.offset(dx, 0, dz));
            if (!clear) continue;
            int roll = (int) (HashCommon.murmurHash3(seed ^ p.asLong()) & 7);
            Kind kind = snowy.test(p) ? Kind.SPRUCE : roll < 2 ? Kind.SPRUCE : roll < 6 ? Kind.OAK : Kind.BAMBOO;
            result.add(new MountainPlanting(p, kind));
            if (result.size() == limit) break;
        }
        return result;
    }

    long packed() {
        return this.column.atY(this.kind.ordinal()).asLong();
    }

    static MountainPlanting unpack(long value) {
        BlockPos pos = BlockPos.of(value);
        return new MountainPlanting(pos.atY(0), Kind.values()[Math.clamp(pos.getY(), 0, Kind.values().length - 1)]);
    }

    void place(WorldGenLevel level, BoundingBox bounds, BlockPos origin) {
        int x = origin.getX() + this.column.getX(), z = origin.getZ() + this.column.getZ();
        if (!bounds.intersects(x, z, x, z)) return;
        Heightmap.Types heightmap = level instanceof ServerLevel ? Heightmap.Types.WORLD_SURFACE : Heightmap.Types.WORLD_SURFACE_WG;
        BlockPos ground = new BlockPos(x, level.getHeight(heightmap, x, z) - 1, z);
        if (level.getBlockState(ground).is(Blocks.SNOW)) ground = ground.below();
        if (!level.getBlockState(ground).is(BlockTags.DIRT)) return;
        BlockPos base = ground.above();
        long bits = HashCommon.murmurHash3(level.getSeed() ^ base.asLong());
        int height = 4 + (int) (bits & 1);
        if (this.kind == Kind.SPRUCE) height += 2;
        if (base.getY() + height + 2 > level.getMaxY()) return;
        if (this.kind == Kind.BAMBOO) {
            bamboo(level, base, height);
            return;
        }
        for (int y = 0; y < height + 1; y++)
            if (!replaceable(level, base.above(y))) return;
        boolean spruce = this.kind == Kind.SPRUCE;
        BlockState leaves = (spruce ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES)
                .defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int layer = spruce ? 2 : height - 2; layer <= height; layer++) {
            int radius = spruce ? (height - layer + 1) / 2 : layer == height ? 1 : 2;
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius > 1 && Math.abs(dx) == radius && Math.abs(dz) == radius) continue;
                    BlockPos leaf = base.offset(dx, layer, dz);
                    if (replaceable(level, leaf)) level.setBlock(leaf, leaves, 2);
                }
        }
        BlockState log = (spruce ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG).defaultBlockState();
        for (int y = 0; y < height; y++) level.setBlock(base.above(y), log, 2);
    }

    private static void bamboo(WorldGenLevel level, BlockPos base, int height) {
        for (Direction side : List.of(Direction.UP, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            BlockPos stalk = side == Direction.UP ? base : base.relative(side);
            if (!level.getBlockState(stalk.below()).is(BlockTags.DIRT)) continue;
            int length = side == Direction.UP ? height : height - 2;
            for (int y = 0; y < length; y++) {
                BlockPos pos = stalk.above(y);
                if (!replaceable(level, pos)) break;
                level.setBlock(pos, Blocks.BAMBOO.defaultBlockState()
                        .setValue(BambooStalkBlock.LEAVES, y == length - 1 ? BambooLeaves.LARGE
                                : y == length - 2 ? BambooLeaves.SMALL : BambooLeaves.NONE), 2);
            }
        }
    }

    private static boolean replaceable(WorldGenLevel level, BlockPos pos) {
        return level.getFluidState(pos).isEmpty() && level.getBlockState(pos).canBeReplaced();
    }
}
