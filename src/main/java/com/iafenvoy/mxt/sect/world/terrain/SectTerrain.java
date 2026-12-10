package com.iafenvoy.mxt.sect.world.terrain;

import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

public final class SectTerrain {
    public static final int PLAZA_RADIUS = 21;
    public static final int RETAINING_DEPTH = 22;
    public static final int COUNTY_CUT_HEIGHT = 64;
    public static final int LOCAL_RADIUS = 63;
    public static final int MAX_ROAD_CUT = 5;
    public static final int BOAT_HEADROOM = 2;
    private static final int APPROACH_LENGTH = 19;
    private static final long CORNER_SALT = 0x581f240798c74f21L;
    private static final long STAIR_SALT = 0x4edc2dbfd9bc9467L;
    private static final long MAIN_TURN_SALT = 0x27b3f5f421ca6293L;
    private static final long BRANCH_SALT = 0x7a9d6f43c10a288dL;
    private static final long EXPANSION_SALT = 0xc54ece871d760a31L;
    private static final int EXPANSION_CHANCE = 60;
    private static final Direction[] DIRECTIONS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private SectTerrain() {
    }

    public static boolean isNaturalTerrain(BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty()
                && (state.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || state.is(Blocks.SNOW_BLOCK)
                || state.is(BlockTags.COAL_ORES) || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES)
                || state.is(BlockTags.GOLD_ORES) || state.is(BlockTags.REDSTONE_ORES) || state.is(BlockTags.LAPIS_ORES)
                || state.is(BlockTags.DIAMOND_ORES) || state.is(BlockTags.EMERALD_ORES));
    }

    public static @Nullable BlockPos core(Structure.GenerationContext context, ChunkPos root, Ground ground, Predicate<BlockPos> allowedBiome) {
        BlockPos center = root.getMiddleBlockPosition(0);
        int minY = context.heightAccessor().getMinY() + 2;
        int maxY = context.heightAccessor().getMaxY() - 22;
        // A usable platform must fit this corner. Reject biomes across that height range before surveying the plaza.
        int corner = ground.solidAt(center.getX() - PLAZA_RADIUS, center.getZ() - PLAZA_RADIUS);
        int minQuart = QuartPos.fromBlock(Math.max(minY, corner - SectTerraces.DISTRICT_MAX_CUT));
        int maxQuart = QuartPos.fromBlock(Math.min(maxY, corner + SectTerraces.DISTRICT_MAX_EDGE_FILL));
        for (int y = minQuart; y <= maxQuart; y++)
            if (allowedBiome.test(center.atY(QuartPos.toBlock(y)))) {
                BlockPos platform = platform(center, ground, minY, maxY);
                return platform != null && allowedBiome.test(platform) ? platform : null;
            }
        return null;
    }

    public static Optional<Plan> survey(Structure.GenerationContext context, ChunkPos root, BlockPos core, Ground ground, Predicate<Plan> allowed) {
        return survey(context, root, core, ground, SectPlacement.DEFAULT_EXPANSION_ITERATIONS, allowed);
    }

    public static Optional<Plan> survey(Structure.GenerationContext context, ChunkPos root, BlockPos core, Ground ground, int iterations, Predicate<Plan> allowed) {
        return survey(root, context.seed(), ground, context.heightAccessor().getMinY() + 2, context.heightAccessor().getMaxY() - 22, core, iterations, allowed);
    }

    public static Ground ground(Structure.GenerationContext context) {
        return new SectTerrainColumns(context);
    }

    public static boolean mayHoldDistrict(Structure.GenerationContext context, Ground ground) {
        return SectTerraces.mayFit(platformBounds(context.chunkPos().getMiddleBlockPosition(0)), context.heightAccessor().getMinY() + 2, context.heightAccessor().getMaxY() - 22, ground);
    }

    public static Optional<Plan> survey(ChunkPos root, long seed, Ground ground, int minY, int maxY) {
        return survey(root, seed, ground, minY, maxY, SectPlacement.DEFAULT_EXPANSION_ITERATIONS);
    }

    public static Optional<Plan> survey(ChunkPos root, long seed, Ground ground, int minY, int maxY, int iterations) {
        BlockPos core = platform(root.getMiddleBlockPosition(0), ground, minY, maxY);
        return core == null ? Optional.empty() : survey(root, seed, ground, minY, maxY, core, iterations, plan -> true);
    }

    private static Optional<Plan> survey(ChunkPos root, long seed, Ground ground, int minY, int maxY, BlockPos base, int iterations, Predicate<Plan> allowed) {
        RandomSource random = RandomSource.create(seed ^ root.pack());
        boolean steepFallback = chance(seed ^ root.pack() ^ STAIR_SALT, 60);
        int first = random.nextInt(DIRECTIONS.length);
        int side = random.nextBoolean() ? 1 : -1;
        int terminalShift = side * SectPlacement.DISTRICT_OFFSET;
        int[] terminalOffsets = chance(seed ^ root.pack() ^ MAIN_TURN_SALT, 85) ? new int[]{terminalShift, -terminalShift, 0} : new int[]{0};
        List<Integer> outerSpans = districtSpans(random);
        List<Integer> innerSpans = districtSpans(random);
        List<Integer> topSpans = districtSpans(random);
        Map<BlockPos, Boolean> possible = new HashMap<>();
        Map<BlockPos, Optional<BlockPos>> platforms = new HashMap<>();
        Map<Link, Optional<Road>> routes = new HashMap<>();
        BlockPos origin = root.getMiddleBlockPosition(0);
        Map<Direction, Optional<Road>> entrances = new EnumMap<>(Direction.class);
        // Try both offsets and all headings before giving up on a bend.
        for (int offset : new int[]{side * SectPlacement.DISTRICT_OFFSET, -side * SectPlacement.DISTRICT_OFFSET, side, -side, 0}) {
            directions:
            for (int turn = 0; turn < DIRECTIONS.length; turn++) {
                Direction direction = DIRECTIONS[(first + turn) % DIRECTIONS.length];
                if (Optional.empty().equals(entrances.get(direction))) continue;
                BlockPos innerAxis = origin.relative(direction.getClockWise(), offset * 16);
                Road entrance = null;
                for (int firstSpan : outerSpans) {
                    BlockPos outerCenter = origin.relative(direction, firstSpan * 16);
                    if (!mayHoldPlatform(possible, outerCenter, ground, minY, maxY)) continue;
                    for (int secondSpan : innerSpans) {
                        if (secondSpan * secondSpan + offset * offset > SectPlacement.MAX_DISTRICT_SPACING * SectPlacement.MAX_DISTRICT_SPACING)
                            continue;
                        BlockPos innerCenter = innerAxis.relative(direction, (firstSpan + secondSpan) * 16);
                        if (!mayHoldPlatform(possible, innerCenter, ground, minY, maxY)) continue;
                        for (int terminalOffset : terminalOffsets)
                            for (int thirdSpan : topSpans) {
                                if (thirdSpan * thirdSpan + terminalOffset * terminalOffset > SectPlacement.MAX_DISTRICT_SPACING * SectPlacement.MAX_DISTRICT_SPACING)
                                    continue;
                                BlockPos topCenter = innerCenter.relative(direction, thirdSpan * 16).relative(direction.getClockWise(), terminalOffset * 16);
                                if (!mayHoldPlatform(possible, topCenter, ground, minY, maxY)) continue;
                                BlockPos outer = samplePlatform(platforms, outerCenter, ground, minY, maxY);
                                BlockPos inner = samplePlatform(platforms, innerCenter, ground, minY, maxY);
                                BlockPos top = samplePlatform(platforms, topCenter, ground, minY, maxY);
                                if (outer == null || inner == null || top == null) continue;
                                if (entrance == null) {
                                    entrance = entrances.computeIfAbsent(direction, heading -> Optional.ofNullable(approach(base, heading.getOpposite(), ground, minY, maxY))).orElse(null);
                                    if (entrance == null) continue directions;
                                }
                                List<BlockPos> plazas = List.of(base, outer, inner, top);
                                boolean mountain = heightRange(plazas) > 12;
                                Plan plan = buildPlan(root, direction, plazas, entrance, ground, mountain, minY, maxY, seed, iterations, allowed, platforms, routes, steepFallback);
                                if (plan != null) {
                                    Plan corners = fillCorners(plan, seed ^ root.pack(), ground, minY, maxY, allowed, platforms, steepFallback);
                                    return Optional.of(SectLoops.close(corners, seed ^ root.pack(), ground, allowed));
                                }
                            }
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static List<Integer> districtSpans(RandomSource random) {
        List<Integer> spans = new ArrayList<>();
        for (int span = SectPlacement.MIN_DISTRICT_SPACING; span <= SectPlacement.MAX_DISTRICT_SPACING; span++) {
            spans.add(span);
        }
        Collections.shuffle(spans, new Random(random.nextLong()));
        return spans;
    }

    private static int heightRange(List<BlockPos> plazas) {
        IntSummaryStatistics heights = plazas.stream().mapToInt(BlockPos::getY).summaryStatistics();
        return heights.getMax() - heights.getMin();
    }

    private static Plan buildPlan(ChunkPos root, Direction direction, List<BlockPos> main, Road entrance, Ground ground, boolean mountain, int minY, int maxY, long seed, int iterations, Predicate<Plan> allowed, Map<BlockPos, Optional<BlockPos>> platforms, Map<Link, Optional<Road>> routes, boolean steepFallback) {
        List<Road> roads = new ArrayList<>(main.size() + 1);
        for (int stage = 1; stage < main.size(); stage++) {
            BlockPos start = main.get(stage - 1);
            BlockPos end = main.get(stage);
            Direction exit = direction.getOpposite();
            if (stage == main.size() - 1) {
                Direction side = direction.getClockWise();
                int shift = RoadSplit.row(end, side) - RoadSplit.row(start, side);
                if (shift != 0) exit = shift > 0 ? side.getOpposite() : side;
            }
            Road link = cachedRoad(routes, stage - 1, stage, start, end, direction, exit, ground, minY, maxY, steepFallback);
            if (link == null) return null;
            if ((link.split() != null || roads.stream().anyMatch(other -> other.split() != null))
                    && conflicts(link, end, main, roads)) return null;
            roads.add(link);
        }

        RandomSource random = RandomSource.create(seed ^ root.pack());
        Direction side = random.nextBoolean() ? direction.getClockWise() : direction.getCounterClockWise();
        int firstJunction = random.nextBoolean() ? 1 : 2;
        List<BlockPos> plazas = new ArrayList<>(main);
        List<BoundingBox> gate = entranceFootprint(entrance);
        List<Integer> frontier = new ArrayList<>(8);
        Plan branched = new Plan(direction, mountain, List.copyOf(plazas), List.copyOf(roads), entrance, plazas.size());
        if (!allowed.test(branched)) return null;
        long expansionSeed = seed ^ root.pack() ^ EXPANSION_SALT;
        int reach = SectPlacement.districtReach(iterations) * 16;
        for (Direction flank : List.of(side, side.getOpposite())) {
            for (int junction : new int[]{firstJunction, 3 - firstJunction}) {
                List<Integer> spans = districtSpans(random);
                if (!mayExpand(expansionSeed, plazas.get(junction), flank)) continue;
                Plan extension = addBranch(direction, entrance, plazas, roads, junction, flank, spans, new int[]{0},
                        reach, gate, ground, mountain, minY, maxY, allowed, platforms, routes, steepFallback);
                if (extension != null) {
                    branched = extension;
                    frontier.add(roads.getLast().to());
                }
            }
        }

        List<EnumSet<Direction>> exits = SectLoops.occupiedExits(branched);
        for (int stage = 0; stage < main.size(); stage++) frontier.add(stage);
        // Keep the total number of districts linear in the configured rounds, even on completely open terrain.
        int plazaBudget = expansionBudget(iterations);
        for (int iteration = 0; iteration < iterations && !frontier.isEmpty() && plazas.size() < plazaBudget; iteration++) {
            List<Integer> next = new ArrayList<>();
            for (int stage : frontier) {
                if (plazas.size() >= plazaBudget) break;
                BlockPos center = plazas.get(stage);
                RandomSource local = RandomSource.create(RandomSupport.mixStafford13(seed ^ root.pack() ^ center.asLong() ^ BRANCH_SALT));
                int first = local.nextInt(DIRECTIONS.length);
                for (int step = 0; step < DIRECTIONS.length; step++) {
                    Direction heading = DIRECTIONS[(first + step) % DIRECTIONS.length];
                    if (exits.get(stage).contains(heading) || !mayExpand(expansionSeed, center, heading)) continue;
                    int shift = local.nextBoolean() ? 1 : -1;
                    int[] offsets = local.nextInt(100) < 70 ? new int[]{shift, -shift, 2 * shift, -2 * shift, 0}
                            : new int[]{0, shift, -shift, 2 * shift, -2 * shift};
                    Plan extension = addBranch(direction, entrance, plazas, roads, stage, heading, districtSpans(local), offsets,
                            reach, gate, ground, mountain, minY, maxY, allowed, platforms, routes, steepFallback);
                    if (extension == null) continue;
                    branched = extension;
                    exits.get(stage).add(heading);
                    exits.add(EnumSet.of(roads.getLast().destinationExit()));
                    next.add(roads.getLast().to());
                }
            }
            frontier = next;
        }
        return branched;
    }

    private static boolean mayExpand(long seed, BlockPos center, Direction exit) {
        return chance(seed ^ center.atY(0).asLong() ^ exit.get2DDataValue(), EXPANSION_CHANCE);
    }

    public static int expansionBudget(int iterations) {
        return SectPlacement.MAIN_DISTRICT_COUNT + 4 * (iterations + 1);
    }

    private static @Nullable Plan addBranch(Direction direction, Road entrance, List<BlockPos> plazas, List<Road> roads, int junction, Direction branch, List<Integer> spans, int[] offsets, int reach, List<BoundingBox> gate, Ground ground, boolean mountain, int minY, int maxY, Predicate<Plan> allowed, Map<BlockPos, Optional<BlockPos>> platforms, Map<Link, Optional<Road>> routes, boolean steepFallback) {
        BlockPos start = plazas.get(junction);
        BlockPos root = plazas.getFirst();
        Direction across = branch.getClockWise();
        int maxSpan = SectPlacement.MAX_DISTRICT_SPACING;
        for (int offset : offsets)
            for (int length : spans) {
                if (length * length + offset * offset > maxSpan * maxSpan) continue;
                BlockPos center = start.relative(branch, length * 16).relative(across, offset * 16).atY(0);
                if (RoadSplit.row(center, direction) < RoadSplit.row(root, direction)) continue;
                if (Math.abs(center.getX() - root.getX()) > reach || Math.abs(center.getZ() - root.getZ()) > reach)
                    continue;
                if (!clearOfCenters(center, plazas)) continue;
                BlockPos end = samplePlatform(platforms, center, ground, minY, maxY);
                if (end == null) continue;
                Road link = cachedRoad(routes, junction, plazas.size(), start, end, branch, branch.getOpposite(), ground, minY, maxY, steepFallback);
                if (link == null || conflicts(link, center, plazas, roads, gate)) continue;

                plazas.add(end);
                roads.add(link);
                Plan plan = new Plan(direction, mountain, List.copyOf(plazas), List.copyOf(roads), entrance, plazas.size());
                if (allowed.test(plan)) return plan;
                plazas.removeLast();
                roads.removeLast();
            }
        return null;
    }

    static List<BoundingBox> entranceFootprint(Road entrance) {
        List<BoundingBox> bounds = new ArrayList<>(entrance.footprint(SectStairway.HALF_WIDTH));
        bounds.add(gateExterior(entrance));
        return bounds;
    }

    public static BoundingBox gateExterior(Road entrance) {
        BlockPos gateBack = entrance.tiles().getLast().relative(entrance.direction());
        // The gate and its foundation are placed separately. The rest of the sect stays behind the gate.
        int min = Integer.MIN_VALUE;
        int max = Integer.MAX_VALUE;
        return switch (entrance.direction()) {
            case NORTH -> new BoundingBox(min, 0, min, max, 0, gateBack.getZ());
            case EAST -> new BoundingBox(gateBack.getX(), 0, min, max, 0, max);
            case SOUTH -> new BoundingBox(min, 0, gateBack.getZ(), max, 0, max);
            case WEST -> new BoundingBox(min, 0, min, gateBack.getX(), 0, max);
            default -> throw new IllegalArgumentException("The entrance must face a horizontal direction");
        };
    }

    private static Plan fillCorners(Plan base, long seed, Ground ground, int minY, int maxY, Predicate<Plan> allowed, Map<BlockPos, Optional<BlockPos>> platforms, boolean steepFallback) {
        Map<BlockPos, List<Integer>> enclosed = enclosedSites(base.plazas());
        Map<BlockPos, Set<CornerNeighbors>> squares = squareCorners(base.plazas());
        Set<BlockPos> candidates = new LinkedHashSet<>(enclosed.keySet());
        candidates.addAll(squares.keySet());
        if (candidates.isEmpty()) return base;
        List<EnumSet<Direction>> exits = SectLoops.occupiedExits(base);
        List<BlockPos> plazas = new ArrayList<>(base.plazas());
        List<Road> roads = new ArrayList<>(base.roads());
        List<BoundingBox> gate = entranceFootprint(base.approach());
        Plan result = base;
        for (BlockPos center : candidates) {
            if (RoadSplit.row(center, base.direction()) < RoadSplit.row(base.plazas().getFirst(), base.direction()))
                continue;
            List<Integer> neighbors = enclosed.get(center);
            // Keep the original winning half, and accept one more quarter of the seed space.
            if ((neighbors == null && RandomSupport.mixStafford13(seed ^ center.asLong() ^ CORNER_SALT) >>> 62 == 0) || !clearOfCenters(center, plazas))
                continue;
            BlockPos end = samplePlatform(platforms, center, ground, minY, maxY);
            if (end == null) continue;
            int to = plazas.size();
            plazas.add(end);
            List<List<Integer>> options = neighbors == null ? squares.get(center).stream().map(pair -> List.of(pair.eastWest(), pair.northSouth())).toList() : List.of(neighbors);
            for (List<Integer> directions : options) {
                List<Road> connections = new ArrayList<>(directions.size());
                for (int from : directions) {
                    Direction exit = toward(plazas.get(from), end);
                    if (exits.get(from).contains(exit)) continue;
                    Road link = SectLoops.connectStraight(plazas, from, to, exit, ground);
                    if (link == null && steepFallback)
                        link = steepRoad(from, to, plazas.get(from), end, exit, ground, true);
                    if (link != null && !conflicts(link, center, plazas, roads, gate) && !conflicts(link, center, plazas, connections))
                        connections.add(link);
                }
                if (connections.size() < 2) continue;
                roads.addAll(connections);
                Plan next = new Plan(base.direction(), base.mountain(), List.copyOf(plazas), List.copyOf(roads), base.approach(),
                        base.plazaCountBeforeCorners());
                if (allowed.test(next)) {
                    connections.forEach(link -> exits.get(link.from()).add(link.direction()));
                    result = next;
                    break;
                }
                roads.subList(roads.size() - connections.size(), roads.size()).clear();
            }
            if (result.plazas().size() == to) plazas.removeLast();
        }
        return result;
    }

    private static Direction toward(BlockPos from, BlockPos to) {
        return Direction.getNearest(to.getX() - from.getX(), 0, to.getZ() - from.getZ(), Direction.NORTH);
    }

    private static Map<BlockPos, List<Integer>> enclosedSites(List<BlockPos> plazas) {
        Set<BlockPos> occupied = new HashSet<>();
        for (BlockPos plaza : plazas) occupied.add(plaza.atY(0));
        Map<BlockPos, EnumMap<Direction, Integer>> facing = new LinkedHashMap<>();
        for (int i = 0; i < plazas.size(); i++) {
            BlockPos plaza = plazas.get(i).atY(0);
            for (Direction direction : DIRECTIONS) {
                for (int span = SectPlacement.MIN_DISTRICT_SPACING; span <= SectPlacement.MAX_DISTRICT_SPACING; span++) {
                    BlockPos center = plaza.relative(direction, span * 16);
                    if (occupied.contains(center)) break;
                    facing.computeIfAbsent(center, ignored -> new EnumMap<>(Direction.class)).put(direction.getOpposite(), i);
                }
            }
        }
        Map<BlockPos, List<Integer>> enclosed = new LinkedHashMap<>();
        facing.forEach((center, neighbors) -> {
            if (neighbors.size() >= 3) enclosed.put(center, List.copyOf(neighbors.values()));
        });
        return enclosed;
    }

    private static Map<BlockPos, Set<CornerNeighbors>> squareCorners(List<BlockPos> plazas) {
        Map<BlockPos, Integer> centers = new HashMap<>();
        for (int i = 0; i < plazas.size(); i++) centers.put(plazas.get(i).atY(0), i);
        Map<BlockPos, Set<CornerNeighbors>> candidates = new LinkedHashMap<>();
        for (BlockPos plaza : plazas) {
            BlockPos pivot = plaza.atY(0);
            for (int i = 0; i < plazas.size(); i++) {
                BlockPos eastWest = plazas.get(i);
                int span = Math.abs(eastWest.getX() - pivot.getX());
                if (eastWest.getZ() != pivot.getZ() || span < SectPlacement.MIN_DISTRICT_SPACING * 16 || span > SectPlacement.MAX_DISTRICT_SPACING * 16)
                    continue;
                for (int offset : new int[]{-span, span}) {
                    Integer northSouth = centers.get(pivot.offset(0, 0, offset));
                    BlockPos missing = eastWest.atY(0).offset(0, 0, offset);
                    if (northSouth != null && !centers.containsKey(missing))
                        candidates.computeIfAbsent(missing, ignored -> new LinkedHashSet<>()).add(new CornerNeighbors(i, northSouth));
                }
            }
        }
        return candidates;
    }

    private static boolean clearOfCenters(BlockPos center, List<BlockPos> plazas) {
        for (BlockPos plaza : plazas)
            if (Math.max(Math.abs(plaza.getX() - center.getX()), Math.abs(plaza.getZ() - center.getZ())) < SectPlacement.MIN_DISTRICT_SPACING * 16)
                return false;
        return true;
    }

    private static boolean conflicts(Road link, BlockPos center, List<BlockPos> plazas, List<Road> roads) {
        return conflicts(link, center, plazas, roads, List.of());
    }

    private static boolean conflicts(Road link, BlockPos center, List<BlockPos> plazas, List<Road> roads, List<BoundingBox> gate) {
        BoundingBox destination = platformBounds(center);
        List<BoundingBox> footprint = link.footprint(SectStairway.HALF_WIDTH);
        for (BoundingBox entrance : gate)
            if (intersects(destination, entrance) || footprint.stream().anyMatch(box -> intersects(box, entrance)))
                return true;
        for (int stage = 0; stage < plazas.size(); stage++) {
            BoundingBox platform = platformBounds(plazas.get(stage));
            if (stage != link.from() && stage != link.to() && footprint.stream().anyMatch(box -> intersects(box, platform)))
                return true;
        }
        for (Road road : roads)
            for (BoundingBox occupied : road.footprint(SectStairway.HALF_WIDTH))
                if (intersects(occupied, destination) || footprint.stream().anyMatch(box -> intersects(box, occupied)))
                    return true;
        return false;
    }

    private static boolean intersects(BoundingBox a, BoundingBox b) {
        return a.intersects(b.minX(), b.minZ(), b.maxX(), b.maxZ());
    }

    private static @Nullable Road cachedRoad(Map<Link, Optional<Road>> routes, int from, int to, BlockPos start, BlockPos end, Direction heading, Direction destinationExit, Ground ground, int minY, int maxY, boolean steepFallback) {
        Link key = new Link(from, to, start, end, heading, destinationExit);
        return routes.computeIfAbsent(key, ignored -> {
            if (destinationExit != heading.getOpposite())
                return Optional.ofNullable(SectLoops.connectExits(from, to, start, end, heading, destinationExit, ground, false));
            Road regular = road(from, to, start, end, heading, ground, minY, maxY);
            if (regular != null || !steepFallback) return Optional.ofNullable(regular);
            return Optional.ofNullable(steepRoad(from, to, start, end, heading, ground, false));
        }).orElse(null);
    }

    private static @Nullable Road steepRoad(int from, int to, BlockPos start, BlockPos end, Direction heading, Ground ground, boolean loop) {
        BlockPos first = start.relative(heading, PLAZA_RADIUS + 1);
        BlockPos last = end.relative(heading.getOpposite(), PLAZA_RADIUS + 1);
        ChunkPos owner = ChunkPos.containing(start);
        ChunkPos destination = ChunkPos.containing(end);
        Optional<SectStairway.Route> route = SectStairway.switchbacks(first, last, heading, ground,
                pos -> SectStairway.canReach(owner, pos) || SectStairway.canReach(destination, pos),
                path -> stairwaySplit(path, owner, destination, heading) != null);
        return route.map(path -> {
            RoadSplit split = stairwaySplit(path, owner, destination, heading);
            return new Road(from, to, heading, heading.getOpposite(), path.line(), route, split, loop, true);
        }).orElse(null);
    }

    static @Nullable RoadSplit stairwaySplit(SectStairway.Route route, ChunkPos from, ChunkPos to, Direction heading) {
        int first = RoadSplit.row(route.line().getFirst(), heading);
        int last = RoadSplit.row(route.line().getLast(), heading);
        int low = first + 3;
        int high = last - 4;
        for (SectStairway.Tread tread : route.surface()) {
            BlockPos pos = tread.position();
            int row = RoadSplit.row(pos, heading);
            if (!SectStairway.canReach(from, pos)) high = Math.min(high, row - 1);
            if (!SectStairway.canReach(to, pos)) low = Math.max(low, row);
        }
        int[] crossings = new int[last - first];
        BitSet landings = new BitSet(crossings.length);
        int previous = first;
        for (BlockPos tile : route.line().subList(1, route.line().size())) {
            int station = RoadSplit.row(tile, heading);
            if (station != previous) crossings[Math.min(station, previous) - first]++;
            else landings.set(Math.max(0, station - first - 3), Math.min(crossings.length, station - first + 3));
            previous = station;
        }
        int middle = (first + last) / 2;
        int best = Integer.MIN_VALUE;
        for (int row = low; row <= high; row++) {
            if (crossings[row - first] != 1 || landings.get(row - first)) continue;
            if (best == Integer.MIN_VALUE || Math.abs(row - middle) < Math.abs(best - middle)) best = row;
        }
        return best == Integer.MIN_VALUE ? null : new RoadSplit(heading, best);
    }

    private static boolean chance(long seed, int percent) {
        return Long.remainderUnsigned(RandomSupport.mixStafford13(seed), 100) < percent;
    }

    private static BlockPos samplePlatform(Map<BlockPos, Optional<BlockPos>> platforms, BlockPos center, Ground ground, int minY, int maxY) {
        return platforms.computeIfAbsent(center, pos -> Optional.ofNullable(platform(pos, ground, minY, maxY))).orElse(null);
    }

    private static boolean mayHoldPlatform(Map<BlockPos, Boolean> candidates, BlockPos center, Ground ground, int minY, int maxY) {
        return candidates.computeIfAbsent(center, pos -> SectTerraces.mayFit(platformBounds(pos), minY, maxY, ground));
    }

    private static BlockPos platform(BlockPos center, Ground ground, int minY, int maxY) {
        SectTerraces.Range range = SectTerraces.districtRange(platformBounds(center), 0, ground);
        int minimum = Math.max(minY, range.min());
        int maximum = Math.min(maxY, range.max());
        return minimum > maximum ? null : center.atY(Math.clamp(range.preferredHeight(), minimum, maximum));
    }

    static BoundingBox platformBounds(BlockPos center) {
        return BoundingBox.fromCorners(center, center).inflatedBy(PLAZA_RADIUS, 0, PLAZA_RADIUS);
    }

    private static @Nullable Road road(int from, int to, BlockPos start, BlockPos end, Direction direction, Ground ground, int minY, int maxY) {
        int centerDistance = (end.getX() - start.getX()) * direction.getStepX() + (end.getZ() - start.getZ()) * direction.getStepZ();
        BlockPos first = start.relative(direction, PLAZA_RADIUS + 1);
        BlockPos last = end.relative(direction.getOpposite(), PLAZA_RADIUS + 1);
        if (!start.atY(0).relative(direction, centerDistance).equals(end.atY(0))) {
            return SectStairway.bend(first, last, direction, ground)
                    .map(route -> new Road(from, to, direction, route.line(), Optional.of(route)))
                    .orElse(null);
        }
        int length = centerDistance - 2 * PLAZA_RADIUS - 1;
        List<BlockPos> straight = gradeRoad(first, end.getY(), length, direction, ground, minY, maxY,
                SectTerraces.DISTRICT_MAX_FILL + 2, true);
        if (straight.isEmpty() || Math.abs(start.getY() - end.getY()) >= 9) {
            Optional<SectStairway.Route> detour = SectStairway.plan(first, last, direction, ground, pos -> {
                int along = (pos.getX() - start.getX()) * direction.getStepX() + (pos.getZ() - start.getZ()) * direction.getStepZ();
                int across = (pos.getX() - start.getX()) * direction.getStepZ() + (pos.getZ() - start.getZ()) * direction.getStepX();
                return Math.abs(across) <= SectStairway.HALF_WIDTH || along > LOCAL_RADIUS && along < length + 2 * PLAZA_RADIUS + 1 - LOCAL_RADIUS;
            });
            if (detour.isPresent()) return new Road(from, to, direction, detour.get().line(), detour);
        }
        if (straight.isEmpty()) {
            ChunkPos owner = ChunkPos.containing(start);
            ChunkPos destination = ChunkPos.containing(end);
            Optional<SectStairway.Route> bypass = SectStairway.bypass(first, last, direction, ground,
                    pos -> SectStairway.canReach(owner, pos) || SectStairway.canReach(destination, pos),
                    path -> stairwaySplit(path, owner, destination, direction) != null);
            if (bypass.isPresent())
                return new Road(from, to, direction, direction.getOpposite(), bypass.get().line(), bypass,
                        stairwaySplit(bypass.get(), owner, destination, direction), false, false);
        }
        return straight.isEmpty() ? null : new Road(from, to, direction, straight, Optional.empty());
    }

    private static @Nullable Road approach(BlockPos center, Direction direction, Ground ground, int minY, int maxY) {
        BlockPos start = center.relative(direction, PLAZA_RADIUS + 1);
        BlockPos entry = start.relative(direction, APPROACH_LENGTH);
        BoundingBox bounds = SectTerraces.gateBounds(entry, direction);
        SectTerraces.Range range = SectTerraces.districtRange(bounds, center.getY(), ground);
        if (!range.fits()) return null;
        int deck = center.getY() + Math.clamp(range.preferredHeight(), range.min(), range.max());
        if (deck < minY || deck > maxY || Math.abs(deck - center.getY()) > (APPROACH_LENGTH - 1) / 2) return null;
        List<BlockPos> tiles = gradeRoad(start, deck, APPROACH_LENGTH, direction, ground, minY, maxY, 8);
        return tiles.isEmpty() ? null : new Road(0, -1, direction, tiles, Optional.empty());
    }

    public static List<BlockPos> gradeRoad(BlockPos start, int endY, int length, Direction direction, Ground ground, int minY, int maxY, int tolerance) {
        return gradeRoad(start, endY, length, direction, ground, minY, maxY, tolerance, false);
    }

    private static List<BlockPos> gradeRoad(BlockPos start, int endY, int length, Direction direction, Ground ground,
                                            int minY, int maxY, int tolerance, boolean followTerrain) {
        if (length <= 0) return List.of();
        int[] lower = new int[length];
        int[] upper = new int[length];
        boolean[] wet = new boolean[length];
        int[] land = followTerrain ? new int[length] : null;
        boolean crossing = false;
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
            if (land != null) land[row] = Math.floorDiv(high + low, 2);
            crossing |= wet[row];
            lower[row] = Math.max(minimumDeck, high - Math.min(tolerance, MAX_ROAD_CUT));
            upper[row] = Math.min(maxY, low + Math.min(tolerance, (followTerrain ? SectTerraces.DISTRICT_MAX_FILL : SectTerraces.MAX_FILL) + 2));
            // Even on a bridge, two successive rows cannot both change height.
            int fromStart = (row + 1) / 2;
            int fromEnd = (length - row) / 2;
            int reachableLow = Math.max(start.getY() - fromStart, endY - fromEnd);
            int reachableHigh = Math.min(start.getY() + fromStart, endY + fromEnd);
            if (Math.max(lower[row], reachableLow) > Math.min(upper[row], reachableHigh)) return List.of();
        }
        int[] heights = gradeDecks(lower, upper, wet, start.getY(), endY, minY, maxY, crossing ? null : land, null, false);
        List<BlockPos> path = new ArrayList<>(heights.length);
        for (int row = 0; row < heights.length; row++)
            path.add(start.relative(direction, row).atY(heights[row]));
        return List.copyOf(path);
    }

    public static int[] gradeDecks(int[] lower, int[] upper, boolean[] wet, int startY, int endY, int minY, int maxY) {
        return gradeDecks(lower, upper, wet, startY, endY, minY, maxY, null, null, false);
    }

    public static int[] gradeDryRoad(int[] lower, int[] upper, int[] steps, int[] land, int startY, int endY) {
        int length = lower.length;
        return gradeDecks(lower, upper, new boolean[length], startY, endY, Math.min(startY, endY) - length,
                Math.max(startY, endY) + length, land, steps, false);
    }

    public static int[] gradeCountyRoad(int[] lower, int[] upper, int[] steps, int[] land, boolean[] wet, int startY, int endY) {
        return gradeDecks(lower, upper, wet, startY, endY, Math.min(startY, endY), Math.max(startY, endY), land, steps, true);
    }

    private static int[] gradeDecks(int[] lower, int[] upper, boolean[] wet, int startY, int endY, int minY, int maxY,
                                    int @Nullable [] land, int @Nullable [] stepLimits, boolean followGround) {
        int length = wet.length;
        if (!pin(lower, upper, 0, startY) || !pin(lower, upper, length - 1, endY)) return new int[0];
        if (length == 1) return new int[]{startY};
        boolean crossing = false;
        for (boolean row : wet) crossing |= row;
        boolean rough = !crossing && stepLimits != null && Arrays.stream(stepLimits).anyMatch(step -> step == 2);
        // Water approaches can choose their step offset. Track the previous step to leave a flat row between rises.
        int states = crossing ? 2 : rough ? 3 : 1;
        long unreachable = Long.MAX_VALUE / 2;
        long stepCost = followGround ? 2 : 1L + length * (maxY - (long) minY + 2);
        byte[][] nextStep = new byte[length - 1][];
        long[] nextCosts = new long[states];
        for (int row = length - 2; row >= 0; row--) {
            int step = stepLimits == null ? (row + 1) % 2 == 0 ? 1 : 0 : stepLimits[row + 1];
            if (crossing) {
                if (!followGround) step = wet[row] && wet[row + 1] ? 0 : 1;
                else step = Math.min(1, step);
            }
            int nextLow = lower[row + 1];
            int nextHigh = upper[row + 1];
            lower[row] = Math.max(lower[row], nextLow - step);
            upper[row] = Math.min(upper[row], nextHigh + step);
            if (lower[row] > upper[row]) return new int[0];
            int linear = startY + (int) Math.round((endY - startY) * (double) row / (length - 1));
            int preferred = land == null ? linear : followGround ? land[row] : Math.clamp(land[row], linear - 2, linear + 2);
            long[] costs = new long[(upper[row] - lower[row] + 1) * states];
            nextStep[row] = new byte[costs.length];
            for (int height = lower[row]; height <= upper[row]; height++) {
                int index = (height - lower[row]) * states;
                for (int previous = 0; previous < states; previous++) {
                    int reach = previous == 0 ? step : rough && previous == 1 ? Math.min(step, 1) : 0;
                    long best = unreachable;
                    for (int next = Math.max(nextLow, height - reach); next <= Math.min(nextHigh, height + reach); next++) {
                        int rise = Math.abs(next - height);
                        long cost = nextCosts[(next - nextLow) * states + (states > 1 ? rise : 0)]
                                + rise * stepCost + (rise == 2 ? 10 : 0);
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
        if (nextCosts[0] >= unreachable) return new int[0];

        int[] heights = new int[length];
        int elevation = startY;
        int previous = 0;
        for (int row = 0; row < nextStep.length; row++) {
            heights[row] = elevation;
            int step = nextStep[row][(elevation - lower[row]) * states + previous];
            elevation += step;
            previous = states > 1 ? Math.abs(step) : 0;
        }
        heights[length - 1] = endY;
        return heights;
    }

    public static int waterSurface(BlockPos center, Direction direction, int halfWidth, Ground ground) {
        int water = Integer.MIN_VALUE;
        for (int offset = -halfWidth; offset <= halfWidth; offset++) {
            BlockPos column = center.relative(direction, offset);
            if (ground.waterDepth(column.getX(), column.getZ()) > 0)
                water = Math.max(water, ground.at(column.getX(), column.getZ()));
        }
        return water;
    }

    private static boolean pin(int[] lower, int[] upper, int row, int height) {
        if (height < lower[row] || height > upper[row]) return false;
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

        default boolean allowsCountyBridge(int x, int z) {
            return true;
        }

        default int roadHeight(int x, int z) {
            return this.at(x, z) + (this.waterDepth(x, z) > 0 ? 1 + BOAT_HEADROOM : 0);
        }
    }

    public record Road(int from, int to, Direction direction, Direction destinationExit, List<BlockPos> tiles,
                       Optional<SectStairway.Route> stairway, @Nullable RoadSplit split, boolean closesLoop,
                       boolean compact) {
        public Road(int from, int to, Direction direction, List<BlockPos> tiles, Optional<SectStairway.Route> stairway) {
            this(from, to, direction, direction.getOpposite(), tiles, stairway, null, false, false);
        }

        public Direction exit(int stage) {
            return this.from == stage ? this.direction : this.destinationExit;
        }

        public List<Turnoff> turnoffs() {
            if (this.stairway.isEmpty() || this.split != null) return List.of();
            BlockPos first = this.tiles.getFirst();
            BlockPos last = this.tiles.getLast();
            Direction side = this.direction.getClockWise();
            int across = (last.getX() - first.getX()) * side.getStepX() + (last.getZ() - first.getZ()) * side.getStepZ();
            if (across == 0) return List.of();
            if (across < 0) side = side.getOpposite();

            BlockPos front = endpointBend(this.tiles, this.direction);
            BlockPos back = endpointBend(this.tiles.reversed(), this.direction.getOpposite());
            return List.of(new Turnoff(front, side.getOpposite()), new Turnoff(back, side));
        }

        private static BlockPos endpointBend(List<BlockPos> tiles, Direction heading) {
            BlockPos first = tiles.getFirst();
            for (int i = 1; i < tiles.size(); i++) {
                if (!first.atY(0).relative(heading, i).equals(tiles.get(i).atY(0))) return tiles.get(i - 1);
            }
            throw new IllegalArgumentException("A staggered road must turn between its endpoints");
        }

        public List<BoundingBox> footprint(int halfWidth) {
            if (this.stairway.isEmpty()) {
                return List.of(strip(this.tiles.getFirst(), this.tiles.getLast(), this.direction, halfWidth));
            }
            if (this.compact) halfWidth = Math.min(halfWidth, 2);
            List<BoundingBox> bounds = new ArrayList<>();
            int first = 0;
            Direction heading = this.direction;
            for (int i = 1; i < this.tiles.size(); i++) {
                BlockPos current = this.tiles.get(i - 1);
                BlockPos next = this.tiles.get(i);
                Direction step = Direction.getNearest(next.getX() - current.getX(), 0, next.getZ() - current.getZ(), heading);
                if (step != heading) {
                    bounds.add(strip(this.tiles.get(first), current, heading, halfWidth));
                    bounds.add(BoundingBox.fromCorners(current, current).inflatedBy(halfWidth, 0, halfWidth));
                    first = i - 1;
                    heading = step;
                }
            }
            bounds.add(strip(this.tiles.get(first), this.tiles.getLast(), heading, halfWidth));
            return bounds;
        }

        static BoundingBox strip(BlockPos first, BlockPos last, Direction heading, int halfWidth) {
            Direction side = heading.getClockWise();
            return BoundingBox.fromCorners(first.relative(side, -halfWidth), last.relative(side, halfWidth));
        }
    }

    public record RoadSplit(Direction heading, int lastFirstRow) {
        static int row(BlockPos pos, Direction heading) {
            return pos.getX() * heading.getStepX() + pos.getZ() * heading.getStepZ();
        }

        public boolean firstHalf(BlockPos pos) {
            return row(pos, this.heading) <= this.lastFirstRow;
        }
    }

    public record Turnoff(BlockPos center, Direction outward) {
    }

    public record Plan(Direction direction, boolean mountain, List<BlockPos> plazas, List<Road> roads, Road approach,
                       int plazaCountBeforeCorners) {
    }

    private record CornerNeighbors(int eastWest, int northSouth) {
    }

    private record Link(int from, int to, BlockPos start, BlockPos end, Direction heading, Direction destinationExit) {
    }
}
