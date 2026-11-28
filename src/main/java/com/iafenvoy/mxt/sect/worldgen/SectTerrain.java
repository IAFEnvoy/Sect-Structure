package com.iafenvoy.mxt.sect.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

public final class SectTerrain {
    public static final int PLAZA_RADIUS = 21;
    public static final int RETAINING_DEPTH = 22;
    public static final int LOCAL_RADIUS = 63;
    public static final int MAX_MOUNTAIN_ROAD_CUT = 12;
    public static final int ROAD_CLEARANCE = MAX_MOUNTAIN_ROAD_CUT + 2;
    public static final int BOAT_HEADROOM = 2;
    private static final int APPROACH_LENGTH = 19;
    private static final Direction[] DIRECTIONS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private SectTerrain() {
    }

    static @Nullable BlockPos core(Structure.GenerationContext context, ChunkPos root, Ground ground,
                                   Predicate<BlockPos> allowedBiome) {
        BlockPos center = root.getMiddleBlockPosition(0);
        int minY = context.heightAccessor().getMinY() + 2;
        int maxY = context.heightAccessor().getMaxY() - 22;
        // A usable platform must fit this corner. Reject biomes across that height range before surveying the plaza.
        int corner = ground.solidAt(center.getX() - PLAZA_RADIUS, center.getZ() - PLAZA_RADIUS);
        int minQuart = QuartPos.fromBlock(Math.max(minY, corner - SectTerraces.MAX_CUT));
        int maxQuart = QuartPos.fromBlock(Math.min(maxY, corner + SectTerraces.MAX_FILL));
        for (int y = minQuart; y <= maxQuart; y++) {
            if (allowedBiome.test(center.atY(QuartPos.toBlock(y)))) {
                BlockPos platform = platform(center, ground, minY, maxY);
                return platform != null && allowedBiome.test(platform) ? platform : null;
            }
        }
        return null;
    }

    static Optional<Plan> survey(Structure.GenerationContext context, ChunkPos root, BlockPos core, Ground ground,
                                 Predicate<Plan> allowed) {
        return survey(root, context.seed(), ground, context.heightAccessor().getMinY() + 2,
                context.heightAccessor().getMaxY() - 22, core, allowed);
    }

    public static Ground ground(Structure.GenerationContext context) {
        return new SectTerrainColumns(context);
    }

    public static Optional<Plan> survey(ChunkPos root, long seed, Ground ground, int minY, int maxY) {
        BlockPos core = platform(root.getMiddleBlockPosition(0), ground, minY, maxY);
        return core == null ? Optional.empty() : survey(root, seed, ground, minY, maxY, core, plan -> true);
    }

    private static Optional<Plan> survey(ChunkPos root, long seed, Ground ground, int minY, int maxY,
                                         BlockPos base, Predicate<Plan> allowed) {
        int first = RandomSource.create(seed ^ root.pack()).nextInt(DIRECTIONS.length);
        Plan mountain = null;
        Map<BlockPos, Boolean> possible = new HashMap<>();
        Map<BlockPos, Optional<BlockPos>> platforms = new HashMap<>();
        BlockPos origin = root.getMiddleBlockPosition(0);
        directions:
        for (int turn = 0; turn < DIRECTIONS.length; turn++) {
            Direction direction = DIRECTIONS[(first + turn) % DIRECTIONS.length];
            Road entrance = null;
            Map<Link, Optional<Road>> routes = new HashMap<>();
            for (int firstSpan : SectPlacement.DISTRICT_SPACINGS) {
                BlockPos outerCenter = origin.relative(direction, firstSpan * 16);
                if (!mayHoldPlatform(possible, outerCenter, ground, minY, maxY)) {
                    continue;
                }
                for (int secondSpan : SectPlacement.DISTRICT_SPACINGS) {
                    BlockPos innerCenter = origin.relative(direction, (firstSpan + secondSpan) * 16);
                    if (!mayHoldPlatform(possible, innerCenter, ground, minY, maxY)) {
                        continue;
                    }
                    for (int thirdSpan : SectPlacement.DISTRICT_SPACINGS) {
                        BlockPos topCenter = origin.relative(direction, (firstSpan + secondSpan + thirdSpan) * 16);
                        if (!mayHoldPlatform(possible, topCenter, ground, minY, maxY)) {
                            continue;
                        }
                        BlockPos outer = samplePlatform(platforms, outerCenter, ground, minY, maxY);
                        if (outer == null) {
                            break;
                        }
                        if (entrance == null) {
                            entrance = approach(base, direction.getOpposite(), ground, minY, maxY);
                            if (entrance == null) {
                                continue directions;
                            }
                        }
                        BlockPos inner = samplePlatform(platforms, innerCenter, ground, minY, maxY);
                        if (inner == null) {
                            break;
                        }
                        BlockPos top = samplePlatform(platforms, topCenter, ground, minY, maxY);
                        if (top == null) {
                            continue;
                        }
                        List<BlockPos> plazas = List.of(base, outer, inner, top);
                        boolean flat = heightRange(plazas) <= 10;
                        if (!flat && (mountain != null || top.getY() - base.getY() < 12)) {
                            continue;
                        }
                        Plan plan = buildPlan(root, direction, plazas, entrance, ground, !flat, minY, maxY,
                                seed, allowed, platforms, routes);
                        if (plan != null) {
                            if (flat) {
                                return Optional.of(plan);
                            }
                            mountain = plan;
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(mountain);
    }

    private static int heightRange(List<BlockPos> plazas) {
        IntSummaryStatistics heights = plazas.stream().mapToInt(BlockPos::getY).summaryStatistics();
        return heights.getMax() - heights.getMin();
    }

    private static Plan buildPlan(ChunkPos root, Direction direction, List<BlockPos> plazas, Road entrance,
                                  Ground ground, boolean mountain, int minY, int maxY,
                                  long seed, Predicate<Plan> allowed, Map<BlockPos, Optional<BlockPos>> platforms,
                                  Map<Link, Optional<Road>> routes) {
        List<Road> roads = new ArrayList<>(plazas.size());
        RandomSource random = RandomSource.create(seed ^ root.pack());
        Direction side = random.nextBoolean() ? direction.getClockWise() : direction.getCounterClockWise();
        int firstJunction = random.nextBoolean() ? 1 : 2;
        for (int junction : new int[]{firstJunction, 3 - firstJunction}) {
            for (Direction branch : new Direction[]{side, side.getOpposite()}) {
                BlockPos start = plazas.get(junction);
                for (int length : SectPlacement.BRANCH_LENGTHS) {
                    BlockPos end = samplePlatform(platforms, start.relative(branch, length * 16).atY(0), ground, minY, maxY);
                    if (end == null || Math.abs(end.getY() - start.getY()) > (mountain ? 34 : 12)) {
                        continue;
                    }
                    // A route is useful only when there is room for its lateral district as well.
                    if (roads.isEmpty()) {
                        for (int stage = 1; stage < plazas.size(); stage++) {
                            Link key = new Link(stage - 1, stage, plazas.get(stage - 1), plazas.get(stage), mountain);
                            Optional<Road> link = routes.computeIfAbsent(key, unused -> Optional.ofNullable(road(key.from(), key.to(),
                                    key.start(), key.end(), direction, ground, mountain, minY, maxY)));
                            if (link.isEmpty()) {
                                return null;
                            }
                            roads.add(link.get());
                        }
                    }
                    Link key = new Link(junction, plazas.size(), start, end, mountain);
                    Road link = routes.computeIfAbsent(key, ignored -> Optional.ofNullable(road(key.from(), key.to(), key.start(),
                            key.end(), branch, ground, mountain, minY, maxY))).orElse(null);
                    if (link != null) {
                        ArrayList<BlockPos> districts = new ArrayList<>(plazas);
                        districts.add(end);
                        ArrayList<Road> links = new ArrayList<>(roads);
                        links.add(link);
                        Plan plan = new Plan(direction, mountain, List.copyOf(districts), List.copyOf(links), entrance);
                        if (allowed.test(plan)) {
                            return plan;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos samplePlatform(Map<BlockPos, Optional<BlockPos>> platforms, BlockPos center, Ground ground,
                                           int minY, int maxY) {
        return platforms.computeIfAbsent(center, pos -> Optional.ofNullable(platform(pos, ground, minY, maxY)))
                .orElse(null);
    }

    private static boolean mayHoldPlatform(Map<BlockPos, Boolean> candidates, BlockPos center, Ground ground, int minY, int maxY) {
        return candidates.computeIfAbsent(center, pos -> SectTerraces.mayFit(platformBounds(pos), minY, maxY, ground));
    }

    private static BlockPos platform(BlockPos center, Ground ground, int minY, int maxY) {
        SectTerraces.Range range = SectTerraces.range(platformBounds(center), 0, ground);
        int minimum = Math.max(minY, range.min());
        int maximum = Math.min(maxY, range.max());
        return minimum > maximum ? null : center.atY(Math.clamp(range.preferredHeight(), minimum, maximum));
    }

    private static BoundingBox platformBounds(BlockPos center) {
        return BoundingBox.fromCorners(center, center).inflatedBy(PLAZA_RADIUS, 0, PLAZA_RADIUS);
    }

    private static Road road(int from, int to, BlockPos start, BlockPos end, Direction direction, Ground ground,
                             boolean mountain, int minY, int maxY) {
        int length = Math.abs(end.getX() - start.getX()) + Math.abs(end.getZ() - start.getZ()) - 2 * PLAZA_RADIUS - 1;
        BlockPos first = start.relative(direction, PLAZA_RADIUS + 1);
        BlockPos last = end.relative(direction.getOpposite(), PLAZA_RADIUS + 1);
        List<BlockPos> straight = gradeRoad(first, end.getY(), length, direction, ground, minY, maxY, mountain ? MAX_MOUNTAIN_ROAD_CUT : 8);
        if (straight.isEmpty() || Math.abs(start.getY() - end.getY()) >= 9) {
            Optional<SectStairway.Route> detour = SectStairway.plan(first, last, direction, ground, pos -> {
                int along = (pos.getX() - start.getX()) * direction.getStepX() + (pos.getZ() - start.getZ()) * direction.getStepZ();
                int across = (pos.getX() - start.getX()) * direction.getStepZ() + (pos.getZ() - start.getZ()) * direction.getStepX();
                return Math.abs(across) <= SectStairway.HALF_WIDTH
                        || along > LOCAL_RADIUS && along < length + 2 * PLAZA_RADIUS + 1 - LOCAL_RADIUS;
            });
            if (detour.isPresent()) {
                return new Road(from, to, direction, detour.get().line(), detour);
            }
        }
        return straight.isEmpty() ? null : new Road(from, to, direction, straight, Optional.empty());
    }

    private static @Nullable Road approach(BlockPos center, Direction direction, Ground ground, int minY, int maxY) {
        BlockPos start = center.relative(direction, PLAZA_RADIUS + 1);
        BlockPos entry = start.relative(direction, APPROACH_LENGTH);
        BoundingBox bounds = SectTerraces.gateBounds(entry, direction);
        SectTerraces.Range range = SectTerraces.range(bounds, center.getY(), ground);
        if (!range.fits()) {
            return null;
        }
        BlockPos gate = bounds.getCenter();
        int deck = center.getY() + Math.clamp(ground.at(gate.getX(), gate.getZ()) - center.getY(), range.min(), range.max());
        if (deck < minY || deck > maxY || Math.abs(deck - center.getY()) > (APPROACH_LENGTH - 1) / 2) {
            return null;
        }
        List<BlockPos> tiles = gradeRoad(start, deck, APPROACH_LENGTH, direction, ground, minY, maxY, 8);
        return tiles.isEmpty() ? null : new Road(0, -1, direction, tiles, Optional.empty());
    }

    public static List<BlockPos> gradeRoad(BlockPos start, int endY, int length, Direction direction, Ground ground,
                                           int minY, int maxY, int tolerance) {
        if (length <= 0) {
            return List.of();
        }
        int[] lower = new int[length];
        int[] upper = new int[length];
        boolean[] wet = new boolean[length];
        Direction side = direction.getClockWise();
        for (int row = 0; row < length; row++) {
            BlockPos center = start.relative(direction, row);
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int minimumDeck = minY;
            for (int offset = -SectStairway.HALF_WIDTH; offset <= SectStairway.HALF_WIDTH; offset++) {
                BlockPos column = center.relative(side, offset);
                int height = ground.at(column.getX(), column.getZ());
                if (ground.waterDepth(column.getX(), column.getZ()) > 0) {
                    wet[row] = true;
                    minimumDeck = Math.max(minimumDeck, height + 1 + BOAT_HEADROOM);
                }
                low = Math.min(low, height);
                high = Math.max(high, height);
            }
            lower[row] = Math.max(minimumDeck, high - tolerance);
            upper[row] = Math.min(maxY, low + Math.min(tolerance, SectTerraces.MAX_FILL + 2));
            // Even on a bridge, two successive rows cannot both change height.
            int fromStart = (row + 1) / 2;
            int fromEnd = (length - row) / 2;
            int reachableLow = Math.max(start.getY() - fromStart, endY - fromEnd);
            int reachableHigh = Math.min(start.getY() + fromStart, endY + fromEnd);
            if (Math.max(lower[row], reachableLow) > Math.min(upper[row], reachableHigh)) {
                return List.of();
            }
        }
        int[] heights = gradeDecks(lower, upper, wet, start.getY(), endY, minY, maxY);
        List<BlockPos> path = new ArrayList<>(heights.length);
        for (int row = 0; row < heights.length; row++) {
            path.add(start.relative(direction, row).atY(heights[row]));
        }
        return List.copyOf(path);
    }

    static int[] gradeDecks(int[] lower, int[] upper, boolean[] wet, int startY, int endY, int minY, int maxY) {
        int length = wet.length;
        if (!pin(lower, upper, 0, startY) || !pin(lower, upper, length - 1, endY)) {
            return new int[0];
        }
        if (length == 1) {
            return new int[]{startY};
        }
        boolean crossing = false;
        for (boolean row : wet) {
            crossing |= row;
        }
        // Water approaches can choose their step offset. Track the previous step to leave a flat row between rises.
        int states = crossing ? 2 : 1;
        long unreachable = Long.MAX_VALUE / 2;
        long stepCost = 1L + length * (maxY - (long) minY);
        byte[][] nextStep = new byte[length - 1][];
        long[] nextCosts = new long[states];
        for (int row = length - 2; row >= 0; row--) {
            int step = (row + 1) % 2 == 0 ? 1 : 0;
            if (crossing) {
                step = wet[row] && wet[row + 1] ? 0 : 1;
            }
            int nextLow = lower[row + 1];
            int nextHigh = upper[row + 1];
            lower[row] = Math.max(lower[row], nextLow - step);
            upper[row] = Math.min(upper[row], nextHigh + step);
            if (lower[row] > upper[row]) {
                return new int[0];
            }
            int preferred = startY + (int) Math.round((endY - startY) * (double) row / (length - 1));
            long[] costs = new long[(upper[row] - lower[row] + 1) * states];
            nextStep[row] = new byte[costs.length];
            for (int height = lower[row]; height <= upper[row]; height++) {
                int index = (height - lower[row]) * states;
                for (int previous = 0; previous < states; previous++) {
                    int reach = previous == 0 ? step : 0;
                    long best = unreachable;
                    for (int next = Math.max(nextLow, height - reach); next <= Math.min(nextHigh, height + reach); next++) {
                        int rise = Math.abs(next - height);
                        long cost = nextCosts[(next - nextLow) * states + (crossing ? rise : 0)] + rise * stepCost;
                        if (cost < best) {
                            best = cost;
                            nextStep[row][index + previous] = (byte) (next - height);
                        }
                    }
                    costs[index + previous] = best + Math.abs(height - preferred);
                }
            }
            nextCosts = costs;
        }
        if (nextCosts[0] >= unreachable) {
            return new int[0];
        }

        int[] heights = new int[length];
        int elevation = startY;
        int previous = 0;
        for (int row = 0; row < nextStep.length; row++) {
            heights[row] = elevation;
            int step = nextStep[row][(elevation - lower[row]) * states + previous];
            elevation += step;
            previous = crossing ? Math.abs(step) : 0;
        }
        heights[length - 1] = endY;
        return heights;
    }

    static int waterSurface(BlockPos center, Direction direction, int halfWidth, Ground ground) {
        int water = Integer.MIN_VALUE;
        for (int offset = -halfWidth; offset <= halfWidth; offset++) {
            BlockPos column = center.relative(direction, offset);
            if (ground.waterDepth(column.getX(), column.getZ()) > 0) {
                water = Math.max(water, ground.at(column.getX(), column.getZ()));
            }
        }
        return water;
    }

    private static boolean pin(int[] lower, int[] upper, int row, int height) {
        if (height < lower[row] || height > upper[row]) {
            return false;
        }
        lower[row] = upper[row] = height;
        return true;
    }

    @FunctionalInterface
    public interface Ground {
        int at(int x, int z);

        default int solidAt(int x, int z) {
            return this.at(x, z);
        }

        default int waterDepth(int x, int z) {
            return Math.max(0, this.at(x, z) - this.solidAt(x, z));
        }

        default int roadHeight(int x, int z) {
            return this.at(x, z) + (this.waterDepth(x, z) > 0 ? 1 + BOAT_HEADROOM : 0);
        }
    }

    public record Road(int from, int to, Direction direction, List<BlockPos> tiles,
                       Optional<SectStairway.Route> stairway) {
    }

    public record Plan(Direction direction, boolean mountain, List<BlockPos> plazas, List<Road> roads, Road approach) {
    }

    private record Link(int from, int to, BlockPos start, BlockPos end, boolean mountain) {
    }
}
