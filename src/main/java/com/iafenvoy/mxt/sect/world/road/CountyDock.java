package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain.Ground;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.material.FluidState;

import java.util.*;
import java.util.function.Predicate;

public final class CountyDock {
    private static final int DECK_LENGTH = 9, MAX_RAMP = 4;
    static final int HALF_WIDTH = 2;
    public static final int MAX_REACH = MAX_RAMP + DECK_LENGTH;

    private CountyDock() {
    }

    public record Layout(BlockPos landing, BlockPos end, List<SectStairway.Tread> treads, List<Boat> boats) {
    }

    public record Boat(BlockPos water, int yaw) {
        void place(WorldGenLevel level) {
            FluidState fluid = level.getFluidState(this.water);
            if (!fluid.is(FluidTags.WATER) || !level.isEmptyBlock(this.water.above())) return;
            net.minecraft.world.entity.vehicle.boat.Boat boat = EntityType.SPRUCE_BOAT.create(level.getLevel(), EntitySpawnReason.STRUCTURE);
            if (boat == null) return;
            double y = this.water.getY() + fluid.getHeight(level, this.water) - .10;
            boat.snapTo(this.water.getX() + .5, y, this.water.getZ() + .5, this.yaw, 0);
            if (level.noCollision(boat, boat.getBoundingBox())) level.addFreshEntity(boat);
        }
    }

    public static Optional<Layout> fit(BlockPos bank, Direction out, int reach, Ground terrain, Predicate<BlockPos> clear, long seed) {
        BlockPos firstWater = bank.relative(out);
        if (terrain.waterDepth(firstWater.getX(), firstWater.getZ()) == 0) return Optional.empty();
        int deck = terrain.at(firstWater.getX(), firstWater.getZ()) + 1;
        if (bank.getY() < deck - 1 || bank.getY() > deck + MAX_RAMP + 3) return Optional.empty();
        BlockPos landing = bank.atY(Math.min(bank.getY(), deck + MAX_RAMP));
        int ramp = Math.max(0, landing.getY() - deck - 1);
        for (int length = Math.min(DECK_LENGTH, reach - ramp); length >= 2; length--) {
            for (int offset = 0; offset <= 2 && ramp + offset + length <= reach; offset++) {
                int first = ramp + offset + 1, last = first + length - 1;
                List<SectStairway.Tread> treads = surface(landing, out, first, last, deck, terrain, clear);
                if (treads.isEmpty()) continue;
                List<Boat> boats = berths(landing, out, first, last, deck - 1, terrain, clear, seed);
                if (boats.isEmpty()) continue;
                return Optional.of(new Layout(landing, landing.relative(out, last).atY(deck), treads, boats));
            }
        }
        return Optional.empty();
    }

    private static List<SectStairway.Tread> surface(BlockPos bank, Direction out, int first, int last, int deck,
                                                    Ground terrain, Predicate<BlockPos> clear) {
        Direction side = out.getClockWise();
        List<SectStairway.Tread> floor = new ArrayList<>();
        for (int row = 1; row <= last; row++) {
            boolean platform = row >= first;
            int width = platform ? HALF_WIDTH : 1;
            int y = Math.max(deck, bank.getY() - row);
            Direction rise = y > deck ? out.getOpposite() : null;
            for (int lane = -width; lane <= width; lane++) {
                BlockPos pos = bank.relative(out, row).relative(side, lane).atY(y);
                int x = pos.getX(), z = pos.getZ();
                boolean wet = terrain.waterDepth(x, z) > 0;
                if (!clear.test(pos.atY(0)) || !wet && (platform || row > 2 || lane == 0)
                        || terrain.at(x, z) >= y + (wet ? 0 : 1)) return List.of();
                boolean pile = platform && Math.abs(lane) == HALF_WIDTH
                        && (row == first || row == last || row == (first + last) / 2);
                if (pile && y - terrain.solidAt(x, z) > SectGroundPiece.FOUNDATION_DEPTH) return List.of();
                boolean entryStep = row == 1 && bank.getY() == deck - 1 && !pile;
                floor.add(new SectStairway.Tread(pos, rise, -1, false, 0, true, pile, false, true, true, null, 0, entryStep));
            }
        }
        return List.copyOf(floor);
    }

    private static List<Boat> berths(BlockPos bank, Direction out, int first, int last, int waterY,
                                     Ground terrain, Predicate<BlockPos> clear, long seed) {
        Direction side = out.getClockWise();
        ArrayList<BlockPos> candidates = new ArrayList<>();
        for (int row = Math.max(2, first - 2); row <= last + 6; row++) {
            for (int lane = -7; lane <= 7; lane++) {
                if (Math.abs(lane) < 4 && row < last + 2) continue;
                BlockPos water = bank.relative(out, row).relative(side, lane).atY(waterY);
                // Keep the whole boat inside its generating chunk, even at arbitrary yaw.
                int chunkX = SectionPos.sectionRelative(water.getX()), chunkZ = SectionPos.sectionRelative(water.getZ());
                if (chunkX == 0 || chunkX == 15 || chunkZ == 0 || chunkZ == 15) continue;
                if (openWater(water, terrain, clear)) candidates.add(water);
            }
        }
        Random random = new Random(seed ^ bank.asLong() ^ (long) out.get2DDataValue() * 0x9e3779b97f4a7c15L);
        int count = 1 + random.nextInt(5);
        Collections.shuffle(candidates, random);
        List<Boat> boats = new ArrayList<>(count);
        for (BlockPos candidate : candidates) {
            if (boats.stream().anyMatch(boat -> boat.water().distSqr(candidate) < 9)) continue;
            boats.add(new Boat(candidate, random.nextInt(360)));
            if (boats.size() == count) break;
        }
        return List.copyOf(boats);
    }

    private static boolean openWater(BlockPos water, Ground terrain, Predicate<BlockPos> clear) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos point = water.offset(dx, 0, dz);
                int x = point.getX(), z = point.getZ();
                if (terrain.at(x, z) != water.getY() || terrain.waterDepth(x, z) == 0 || !clear.test(point.atY(0)))
                    return false;
            }
        }
        return true;
    }
}
