package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Reuses the graded pavement of a nearby parallel road and fits a branch at either end.
 */
public final class CountyRoadMerge {
    private static final int BASE_HALF_WIDTH = SectStairway.COUNTY_ROAD_HALF_WIDTH;
    private static final int SHARED_HALF_WIDTH = 4;
    private static final int WIDTH_STEP_ROWS = 5, JUNCTION_EDGE_REACH = 6;
    static final int MAX_SEPARATION = 32;
    static final int JUNCTION_REACH = 640;
    private static final int BUCKET_SHIFT = 5, SAMPLE = 4, MIN_LENGTH = 52, TAPER = 16;
    private static final int GATE_SHARE_REACH = 3072, JUNCTION_STEP = 24;
    private static final int BRANCH_LOOKAHEAD = 144;
    private static final double MERGE_ANGLE = 45, TARGET_BRANCH_ANGLE = 60, MAX_BRANCH_ANGLE = 67.5;

    private CountyRoadMerge() {
    }

    public record Path(List<BlockPos> waypoints, SectStairway.Route road, BoundingBox bounds) {
        public Path(List<BlockPos> waypoints, SectStairway.Route road) {
            this(List.copyOf(waypoints), road, BoundingBox.encapsulatingPositions(road.line()).orElseThrow());
        }
    }

    public record Overlap(int first, int last, int otherFirst, int otherLast) {
        int length() {
            return Math.min(this.last - this.first, Math.abs(this.otherLast - this.otherFirst));
        }
    }

    private record Sample(int index, int direction) {
    }

    private record Branch(List<BlockPos> waypoints, SectStairway.Route road, int anchor) {
    }

    private record Junction(int trunk, int follower, int bridgeSavings, double angle, double gain) {
    }

    private record ForecastFork(int anchor, int leg, BlockPos point, double rank) {
    }

    static Optional<List<BlockPos>> forecast(List<BlockPos> follower, List<BlockPos> trunk, int oldWaterCost,
                                             ToIntFunction<List<BlockPos>> waterCost) {
        ArrayList<ForecastFork> forks = new ArrayList<>();
        double shared = 0;
        for (int anchor = 1; anchor + 1 < trunk.size(); anchor++) {
            BlockPos landing = trunk.get(anchor);
            shared += CountyRoadCurves.distance(trunk.get(anchor - 1), landing);
            if (shared < MIN_LENGTH || shared > GATE_SHARE_REACH) continue;
            double removed = 0;
            for (int leg = 1; leg < follower.size(); leg++) {
                BlockPos start = follower.get(leg - 1), end = follower.get(leg);
                double length = CountyRoadCurves.distance(start, end);
                int samples = Math.max(1, (int) Math.ceil(length / 32));
                for (int step = 1; step < samples; step++) {
                    double t = step / (double) samples;
                    BlockPos split = start.offset((int) Math.round((end.getX() - start.getX()) * t), 0,
                            (int) Math.round((end.getZ() - start.getZ()) * t));
                    double lengthToExit = CountyRoadCurves.distance(landing, split);
                    if (lengthToExit < 12 || lengthToExit > JUNCTION_REACH) continue;
                    double gain = Math.min(shared, removed + t * length) - 1.3 * lengthToExit;
                    if (gain < 36 || shared > removed + t * length + lengthToExit * .25) continue;
                    double angle = branchAngle(landing, trunk.get(anchor + 1), split);
                    if (angle > MAX_BRANCH_ANGLE || !CountyRoadCurves.gentle(List.of(trunk.get(anchor - 1), landing, split, end)))
                        continue;
                    forks.add(new ForecastFork(anchor, leg, split, gain - 6 * Math.abs(TARGET_BRANCH_ANGLE - angle)));
                }
                removed += length;
            }
        }
        forks.sort(Comparator.comparingDouble(ForecastFork::rank).reversed());
        for (ForecastFork fork : forks.stream().limit(8).toList()) {
            ArrayList<BlockPos> path = new ArrayList<>(trunk.subList(0, fork.anchor() + 1));
            path.add(fork.point());
            path.addAll(follower.subList(fork.leg(), follower.size()));
            if (!CountyRoadCurves.reasonable(path)) continue;
            int cost = waterCost.applyAsInt(path);
            if (cost != Integer.MAX_VALUE && cost <= oldWaterCost)
                return Optional.of(List.copyOf(path));
        }
        return Optional.empty();
    }

    static Optional<Path> fromSections(List<CountyRoadFallbacks.Section> sections, BlockPos from, BlockPos to,
                                       Collection<SectStairway.Tread> surface) {
        HashMap<BlockPos, List<CountyRoadFallbacks.Section>> byEnd = new HashMap<>();
        for (CountyRoadFallbacks.Section section : sections) {
            if (section.treads().isEmpty() || section.treads().getFirst().dock()) return Optional.empty();
            byEnd.computeIfAbsent(section.from(), _ -> new ArrayList<>()).add(section);
            byEnd.computeIfAbsent(section.to(), _ -> new ArrayList<>()).add(section);
        }
        if (sections.isEmpty() || !byEnd.containsKey(from) || !byEnd.containsKey(to)
                || byEnd.values().stream().anyMatch(ends -> ends.size() > 2)) return Optional.empty();
        Map<BlockPos, SectStairway.Tread> treads = new HashMap<>();
        for (SectStairway.Tread tread : surface) treads.put(tread.position().atY(0), tread);
        List<BlockPos> waypoints = new ArrayList<>(List.of(from));
        List<BlockPos> line = new ArrayList<>(List.of(from));
        BlockPos current = from;
        CountyRoadFallbacks.Section previous = null;
        for (int i = 0; i < sections.size(); i++) {
            List<CountyRoadFallbacks.Section> choices = byEnd.getOrDefault(current, List.of());
            CountyRoadFallbacks.Section section = null;
            for (CountyRoadFallbacks.Section choice : choices) {
                if (choice == previous) continue;
                section = choice;
                break;
            }
            if (section == null) return Optional.empty();
            boolean forward = section.from().equals(current);
            for (AtlasRoadSegment segment : forward ? section.trace() : section.trace().reversed()) {
                if (!appendLeg(waypoints, line, treads, segment, forward)) return Optional.empty();
            }
            current = forward ? section.to() : section.from();
            if (!line.getLast().equals(current)) return Optional.empty();
            previous = section;
        }
        if (!current.equals(to)) return Optional.empty();
        return Optional.of(new Path(waypoints, new SectStairway.Route(List.copyOf(line), List.copyOf(surface))));
    }

    private static boolean appendLeg(List<BlockPos> waypoints, List<BlockPos> line, Map<BlockPos, SectStairway.Tread> treads,
                                     AtlasRoadSegment segment, boolean forward) {
        if (segment.ferry()) return false;
        int x = forward ? segment.fromX() : segment.toX(), z = forward ? segment.fromZ() : segment.toZ();
        int dx = (forward ? segment.toX() : segment.fromX()) - x, dz = (forward ? segment.toZ() : segment.fromZ()) - z;
        BlockPos last = line.getLast();
        if (last.getX() != x || last.getZ() != z) return false;
        int rows = Math.max(Math.abs(dx), Math.abs(dz));
        for (int i = 1; i <= rows; i++) {
            // Reversed half-grid ties must use the original centreline's rounding.
            double t = (forward ? i : rows - i) / (double) rows;
            BlockPos at = new BlockPos(segment.fromX() + (int) Math.round((segment.toX() - segment.fromX()) * t), 0,
                    segment.fromZ() + (int) Math.round((segment.toZ() - segment.fromZ()) * t));
            SectStairway.Tread tread = treads.get(at);
            if (tread == null || Math.abs(tread.position().getY() - line.getLast().getY()) > 2) return false;
            line.add(tread.position());
        }
        if (rows > 0) waypoints.add(line.getLast());
        return true;
    }

    static boolean nearby(BoundingBox first, BoundingBox second) {
        return first.intersects(second.minX() - MAX_SEPARATION, second.minZ() - MAX_SEPARATION,
                second.maxX() + MAX_SEPARATION, second.maxZ() + MAX_SEPARATION);
    }

    public static Optional<Overlap> overlap(Path follower, Path trunk) {
        return overlap(follower, trunk, MAX_SEPARATION, 1);
    }

    static Optional<Overlap> bridgeOverlap(Path follower, Path trunk) {
        if (bridgeCost(follower) == 0 || bridgeCost(trunk) == 0) return Optional.empty();
        return overlap(follower, trunk, 112, 8);
    }

    private static Optional<Overlap> overlap(Path follower, Path trunk, int separation, int height) {
        List<BlockPos> first = follower.road().line(), second = trunk.road().line();
        Map<Long, List<Integer>> buckets = new HashMap<>();
        for (int i = 0; i < second.size(); i += SAMPLE) {
            BlockPos pos = second.get(i);
            buckets.computeIfAbsent(bucket(pos.getX() >> BUCKET_SHIFT, pos.getZ() >> BUCKET_SHIFT), _ -> new ArrayList<>()).add(i);
        }
        Overlap best = null;
        int start = 0, otherStart = 0, previous = 0, direction = 0;
        for (int i = 0; i < first.size(); i += SAMPLE) {
            Sample match = nearest(first, i, second, buckets, separation, height);
            if (match == null) {
                direction = 0;
                continue;
            }
            int advance = (match.index() - previous) * match.direction();
            if (match.direction() != direction || advance < 0 || advance > SAMPLE * 3) {
                start = i;
                otherStart = match.index();
                direction = match.direction();
            }
            previous = match.index();
            int length = Math.min(i - start, Math.abs(previous - otherStart));
            if (length >= MIN_LENGTH && (best == null || length > best.length()))
                best = new Overlap(start, i, otherStart, previous);
        }
        return Optional.ofNullable(best);
    }

    private static @Nullable Sample nearest(List<BlockPos> line, int index, List<BlockPos> other, Map<Long, List<Integer>> buckets,
                                            int separation, int height) {
        BlockPos pos = line.get(index), tangent = tangent(line, index);
        int sectorX = pos.getX() >> BUCKET_SHIFT, sectorZ = pos.getZ() >> BUCKET_SHIFT;
        int bestDistance = separation * separation + 1;
        int radius = Math.ceilDiv(separation, 1 << BUCKET_SHIFT);
        Sample best = null;
        for (int x = sectorX - radius; x <= sectorX + radius; x++)
            for (int z = sectorZ - radius; z <= sectorZ + radius; z++)
                for (int candidate : buckets.getOrDefault(bucket(x, z), List.of())) {
                    BlockPos otherPos = other.get(candidate);
                    int dx = pos.getX() - otherPos.getX(), dz = pos.getZ() - otherPos.getZ();
                    int distance = dx * dx + dz * dz;
                    if (distance >= bestDistance || Math.abs(pos.getY() - otherPos.getY()) > height) continue;
                    BlockPos otherTangent = tangent(other, candidate);
                    int dot = tangent.getX() * otherTangent.getX() + tangent.getZ() * otherTangent.getZ();
                    if (dot * dot < 0.8 * tangent.distSqr(BlockPos.ZERO) * otherTangent.distSqr(BlockPos.ZERO))
                        continue;
                    best = new Sample(candidate, Integer.signum(dot));
                    bestDistance = distance;
                }
        return best;
    }

    private static long bucket(int x, int z) {
        return (long) x << 32 | Integer.toUnsignedLong(z);
    }

    private static BlockPos tangent(List<BlockPos> line, int row) {
        return line.get(Math.min(line.size() - 1, row + 2 * SAMPLE)).atY(0)
                .subtract(line.get(Math.max(0, row - 2 * SAMPLE)).atY(0));
    }

    private static boolean atEitherEnd(BlockPos gate, List<BlockPos> line) {
        return gate.equals(line.getFirst()) || gate.equals(line.getLast());
    }

    public static Optional<Path> joinAtGate(Path follower, Path trunk, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        return joinAtGate(follower, trunk, terrain, clear, _ -> true);
    }

    static Optional<Path> joinAtGate(Path follower, Path trunk, SectTerrain.Ground terrain, Predicate<BlockPos> clear,
                                     Predicate<Path> accept) {
        List<BlockPos> followerLine = follower.road().line();
        List<BlockPos> trunkLine = trunk.road().line();
        boolean reverse = !atEitherEnd(followerLine.getFirst(), trunkLine);
        BlockPos gate = reverse ? followerLine.getLast() : followerLine.getFirst();
        if (!atEitherEnd(gate, trunkLine)) return Optional.empty();
        return joinAtCounty(follower, trunk, reverse, !gate.equals(trunkLine.getFirst()), terrain, clear, accept);
    }

    static Optional<Path> joinAtCounty(Path follower, Path trunk, boolean reverse, boolean reverseTrunk,
                                       SectTerrain.Ground terrain, Predicate<BlockPos> clear, Predicate<Path> accept) {
        Path branch = reverse ? reversed(follower) : follower;
        Path main = reverseTrunk ? reversed(trunk) : trunk;
        BlockPos gate = main.road().line().getFirst();
        if (!sameApproach(main.road().line(), branch.road().line())) return Optional.empty();
        Map<BlockPos, SectStairway.Tread> mainPaving = pavement(main);
        Map<BlockPos, SectStairway.Tread> branchPaving = pavement(branch);
        List<Junction> junctions = junctions(main.road().line(), branch.road().line(), mainPaving, branchPaving);
        Predicate<BlockPos> dry = pos -> clear.test(pos) && terrain.waterDepth(pos.getX(), pos.getZ()) == 0;
        Map<Integer, Integer> tried = new HashMap<>();
        int attempts = 0;
        for (Junction junction : junctions) {
            if (tried.merge(junction.trunk() / 96, 1, Integer::sum) > 3) continue;
            if (attempts++ == 24) break;
            Branch exit = fork(main, branch, junction, mainPaving, branchPaving, terrain, dry);
            if (exit == null) continue;
            Optional<Path> merged = combine(gateBranch(gate, 0), exit, main, mainPaving, terrain, clear);
            if (reverse) merged = merged.map(CountyRoadMerge::reversed);
            if (merged.filter(accept).isPresent()) return merged;
        }
        return Optional.empty();
    }

    private static boolean sameApproach(List<BlockPos> main, List<BlockPos> branch) {
        BlockPos first = main.getFirst(), second = branch.getFirst();
        BlockPos center = first.offset((second.getX() - first.getX()) / 2, 0, (second.getZ() - first.getZ()) / 2);
        return branchAngle(center, main.get(Math.min(main.size() - 1, BRANCH_LOOKAHEAD)),
                branch.get(Math.min(branch.size() - 1, BRANCH_LOOKAHEAD))) < MERGE_ANGLE;
    }

    private static List<Junction> junctions(List<BlockPos> main, List<BlockPos> branch,
                                            Map<BlockPos, SectStairway.Tread> mainPaving, Map<BlockPos, SectStairway.Tread> branchPaving) {
        int limit = Math.min(GATE_SHARE_REACH, branch.size() - TAPER - 4);
        if (limit < MIN_LENGTH) return List.of();
        int[] bridge = bridgeCosts(branch, branchPaving, limit);
        int trunkLimit = Math.min(GATE_SHARE_REACH, main.size() - TAPER - 4);
        List<Integer> anchors = landings(main, mainPaving, trunkLimit);
        ArrayList<Junction> junctions = new ArrayList<>();
        for (int row : landings(branch, branchPaving, limit)) {
            BlockPos split = branch.get(row);
            int reach = Math.min(JUNCTION_REACH, Math.max(96, row / 2));
            for (int anchor : anchors) {
                BlockPos landing = main.get(anchor);
                double length = CountyRoadCurves.distance(landing, split);
                if (length < 12 || length > reach || Math.abs(landing.getY() - split.getY()) > length * .27) continue;
                if (anchor > row + length * .25) continue;
                double angle = branchAngle(landing, main.get(anchor + TAPER), branch.get(row - TAPER));
                double gain = Math.min(anchor, row) - 1.30 * length;
                if (angle <= MAX_BRANCH_ANGLE && gain + bridge[row] >= 36)
                    junctions.add(new Junction(anchor, row, bridge[row], angle, gain));
            }
        }
        junctions.sort(Comparator.comparingInt(Junction::bridgeSavings).reversed()
                .thenComparing(junction -> junction.angle() < TARGET_BRANCH_ANGLE)
                .thenComparingDouble(junction -> Math.abs(junction.angle() - TARGET_BRANCH_ANGLE))
                .thenComparing(Comparator.comparingDouble(Junction::gain).reversed())
                .thenComparingInt(Junction::trunk).thenComparingInt(Junction::follower));
        return junctions;
    }

    private static double branchAngle(BlockPos origin, BlockPos a, BlockPos b) {
        double dx = a.getX() - origin.getX(), dz = a.getZ() - origin.getZ();
        double ex = b.getX() - origin.getX(), ez = b.getZ() - origin.getZ();
        double length = Math.hypot(dx, dz) * Math.hypot(ex, ez);
        if (length == 0) return 0;
        return Math.toDegrees(Math.acos(Math.clamp((dx * ex + dz * ez) / length, -1, 1)));
    }

    private static List<Integer> landings(List<BlockPos> line, Map<BlockPos, SectStairway.Tread> pavement, int limit) {
        List<Integer> anchors = new ArrayList<>();
        for (int start = 64; start <= limit; start += JUNCTION_STEP) {
            for (int i = start; i <= Math.min(start + JUNCTION_STEP - 1, limit); i++) {
                if (!flatLanding(line, i, pavement)) continue;
                anchors.add(i);
                break;
            }
        }
        return anchors;
    }

    private static @Nullable Branch fork(Path trunk, Path follower, Junction junction,
                                         Map<BlockPos, SectStairway.Tread> trunkPaving, Map<BlockPos, SectStairway.Tread> followerPaving,
                                         SectTerrain.Ground terrain, Predicate<BlockPos> dry) {
        List<BlockPos> main = trunk.road().line();
        List<BlockPos> branch = follower.road().line();
        int anchor = junction.trunk(), split = junction.follower();
        List<BlockPos> controls = List.of(main.get(anchor), branch.get(split - TAPER).atY(0), branch.get(split));
        List<BlockPos> opened = CountyRoadCurves.openCorners(controls);
        if (opened.isEmpty()) return null;
        List<BlockPos> curve = CountyRoadCurves.round(opened);
        Optional<SectStairway.Route> connector = SectStairway.fitCountySurfaceRoad(curve, terrain, dry, 0, false);
        if (connector.isEmpty()) return null;
        List<BlockPos> tail = branch.subList(split, branch.size());
        Map<BlockPos, SectStairway.Tread> surface = sectionPavement(tail, followerPaving);
        if (!addPavement(surface, connector.get().surface(), trunkPaving)) return null;
        ArrayList<BlockPos> waypoints = new ArrayList<>(curve);
        append(waypoints, section(follower, split, branch.size() - 1));
        ArrayList<BlockPos> line = new ArrayList<>(connector.get().line());
        append(line, tail);
        Path path = path(waypoints, line, surface);
        return new Branch(path.waypoints(), path.road(), anchor);
    }

    private static boolean flatLanding(List<BlockPos> line, int row, Map<BlockPos, SectStairway.Tread> pavement) {
        int y = line.get(row).getY();
        for (int i = row - 3; i <= row + 3; i++) {
            BlockPos pos = line.get(i);
            SectStairway.Tread tread = pavement.get(pos.atY(0));
            if (pos.getY() != y || tread == null || tread.bridge() || tread.walkway() || tread.roughStep() != 0)
                return false;
        }
        return true;
    }

    private static Path reversed(Path path) {
        return new Path(path.waypoints().reversed(), new SectStairway.Route(path.road().line().reversed(), path.road().surface()), path.bounds());
    }

    static int bridgeCost(Path path) {
        if (path.road().surface().stream().noneMatch(SectStairway.Tread::bridge)) return 0;
        List<BlockPos> line = path.road().line();
        return bridgeCosts(line, pavement(path), line.size() - 1)[line.size() - 1];
    }

    private static int[] bridgeCosts(List<BlockPos> line, Map<BlockPos, SectStairway.Tread> pavement, int limit) {
        int[] costs = new int[limit + 1];
        int cost = 0;
        boolean crossing = false;
        for (int i = 0; i <= limit; i++) {
            SectStairway.Tread tread = pavement.get(line.get(i).atY(0));
            boolean bridge = tread != null && tread.bridge();
            if (bridge)
                cost += CountyRoadDetours.BRIDGE_ROW_COST + (crossing ? 0 : CountyRoadDetours.BRIDGE_START_COST);
            costs[i] = cost;
            crossing = bridge;
        }
        return costs;
    }

    static boolean reducesBridgeWork(Path follower, Path trunk, Path merged, boolean requireSavings) {
        Set<BlockPos> shared = new HashSet<>();
        for (SectStairway.Tread tread : trunk.road().surface())
            if (tread.bridge()) shared.add(tread.position());
        int old = newBridgeCost(follower, shared), remaining = newBridgeCost(merged, shared);
        return requireSavings ? remaining < old : remaining <= old;
    }

    private static int newBridgeCost(Path path, Set<BlockPos> existing) {
        Set<BlockPos> newDeck = new HashSet<>();
        for (SectStairway.Tread tread : path.road().surface())
            if (tread.bridge() && !existing.contains(tread.position())) newDeck.add(tread.position());
        if (newDeck.isEmpty()) return 0;
        int cost = 0;
        boolean crossing = false;
        for (BlockPos point : path.road().line()) {
            boolean bridge = newDeck.contains(point);
            if (bridge)
                cost += CountyRoadDetours.BRIDGE_ROW_COST + (crossing ? 0 : CountyRoadDetours.BRIDGE_START_COST);
            crossing = bridge;
        }
        return cost;
    }

    public static Optional<Path> join(Path follower, Path trunk, Overlap overlap, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        return join(follower, trunk, overlap, terrain, clear, SectStairway.MAX_COUNTY_BRIDGE_LENGTH);
    }

    static Optional<Path> join(Path follower, Path trunk, Overlap overlap, SectTerrain.Ground terrain, Predicate<BlockPos> clear,
                               int maxBridge) {
        int direction = Integer.signum(overlap.otherLast() - overlap.otherFirst());
        Map<BlockPos, SectStairway.Tread> pavement = pavement(trunk);
        List<BlockPos> followerLine = follower.road().line();
        int before = Math.max(8, overlap.first());
        int after = Math.min(followerLine.size() - 9, overlap.last());
        int trunkLast = trunk.road().line().size() - 1;
        Branch entry = atSameGate(followerLine.getFirst(), trunk, direction > 0 ? 0 : trunkLast, overlap.first());
        if (entry == null)
            entry = branch(follower, trunk, before, overlap.otherFirst(), direction, true, pavement, terrain, clear, maxBridge);
        Branch exit = atSameGate(followerLine.getLast(), trunk, direction > 0 ? trunkLast : 0, followerLine.size() - 1 - overlap.last());
        if (exit == null)
            exit = branch(follower, trunk, after, overlap.otherLast(), -direction, false, pavement, terrain, clear, maxBridge);
        if (entry == null || exit == null || (exit.anchor() - entry.anchor()) * direction < 12) return Optional.empty();

        return combine(entry, exit, trunk, pavement, terrain, clear);
    }

    private static Optional<Path> combine(Branch entry, Branch exit, Path trunk, Map<BlockPos, SectStairway.Tread> pavement,
                                          SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        int first = Math.min(entry.anchor(), exit.anchor()), last = Math.max(entry.anchor(), exit.anchor());
        List<BlockPos> shared = trunk.road().line().subList(first, last + 1);
        Map<BlockPos, SectStairway.Tread> surface = sectionPavement(shared, pavement);
        for (Branch branch : List.of(entry, exit))
            if (!addPavement(surface, branch.road().surface(), pavement)) return Optional.empty();
        boolean forward = entry.anchor() <= exit.anchor();
        List<BlockPos> line = new ArrayList<>(entry.road().line());
        append(line, forward ? shared : shared.reversed());
        append(line, exit.road().line());
        List<BlockPos> waypoints = new ArrayList<>(entry.waypoints());
        List<BlockPos> middle = section(trunk, first, last);
        append(waypoints, forward ? middle : middle.reversed());
        append(waypoints, exit.waypoints());
        if (!CountyRoadCurves.reasonable(waypoints)) return Optional.empty();
        widen(shared, pavement, surface, terrain, clear);
        for (Branch branch : List.of(entry, exit)) {
            if (branch.road().surface().isEmpty()) continue;
            roundJunctionEdge(trunk.road().line().get(branch.anchor()), branch, pavement, surface, terrain, clear);
        }
        return Optional.of(path(waypoints, line, surface));
    }

    private static Map<BlockPos, SectStairway.Tread> pavement(Path path) {
        Map<BlockPos, SectStairway.Tread> surface = new HashMap<>();
        for (SectStairway.Tread tread : path.road().surface()) surface.put(tread.position().atY(0), tread);
        return surface;
    }

    private static Map<BlockPos, SectStairway.Tread> sectionPavement(List<BlockPos> line, Map<BlockPos, SectStairway.Tread> pavement) {
        Map<BlockPos, SectStairway.Tread> surface = new HashMap<>();
        for (BlockPos pos : line) {
            for (int x = -BASE_HALF_WIDTH; x <= BASE_HALF_WIDTH; x++)
                for (int z = -BASE_HALF_WIDTH; z <= BASE_HALF_WIDTH; z++) {
                    BlockPos column = pos.offset(x, 0, z).atY(0);
                    SectStairway.Tread tread = pavement.get(column);
                    if (tread != null && tread.position().getY() == pos.getY()) surface.put(column, tread);
                }
        }
        return surface;
    }

    private static boolean addPavement(Map<BlockPos, SectStairway.Tread> surface, Iterable<SectStairway.Tread> addition,
                                       Map<BlockPos, SectStairway.Tread> trunk) {
        for (SectStairway.Tread tread : addition) {
            BlockPos column = tread.position().atY(0);
            SectStairway.Tread main = trunk.get(column);
            if (main != null && !sameSurface(main, tread))
                return false;
            SectStairway.Tread previous = surface.putIfAbsent(column, main == null ? tread : main);
            if (previous != null && !previous.position().equals(tread.position())) return false;
        }
        return true;
    }

    private static boolean sameSurface(SectStairway.Tread a, SectStairway.Tread b) {
        return a.position().equals(b.position()) && a.bridge() == b.bridge() && a.walkway() == b.walkway()
                && a.roughStep() == b.roughStep();
    }

    private static Path path(List<BlockPos> waypoints, List<BlockPos> line, Map<BlockPos, SectStairway.Tread> surface) {
        List<SectStairway.Tread> treads = surface.values().stream().sorted(Comparator.comparing(SectStairway.Tread::position)).toList();
        return new Path(waypoints, new SectStairway.Route(List.copyOf(line), treads));
    }

    private static @Nullable Branch atSameGate(BlockPos endpoint, Path trunk, int row, int gap) {
        return gap <= 12 && endpoint.equals(trunk.road().line().get(row))
                ? gateBranch(endpoint, row) : null;
    }

    private static Branch gateBranch(BlockPos gate, int row) {
        return new Branch(List.of(gate), new SectStairway.Route(List.of(gate), List.of()), row);
    }

    private static void widen(List<BlockPos> line, Map<BlockPos, SectStairway.Tread> pavement,
                              Map<BlockPos, SectStairway.Tread> surface, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        int[] extra = new int[line.size()];
        for (int i = 2; i < line.size() - 2; i++) {
            BlockPos center = line.get(i);
            if (line.get(i - 2).getY() != center.getY() || line.get(i + 2).getY() != center.getY()) continue;
            Direction side = across(line, i);
            SectStairway.Tread leftEdge = pavement.get(center.relative(side, BASE_HALF_WIDTH).atY(0));
            SectStairway.Tread rightEdge = pavement.get(center.relative(side, -BASE_HALF_WIDTH).atY(0));
            if (!sameLevel(leftEdge, center) || !sameLevel(rightEdge, center)) continue;
            for (int lane = BASE_HALF_WIDTH + 1; lane <= SHARED_HALF_WIDTH; lane++) {
                BlockPos left = center.relative(side, lane), right = center.relative(side, -lane);
                if (!canWiden(left, side, pavement, surface, terrain, clear)
                        || !canWiden(right, side.getOpposite(), pavement, surface, terrain, clear)) break;
                extra[i]++;
            }
        }

        // A single blocked row or stair limits nearby widths too, so shoulders do not grow isolated lobes.
        int reach = (SHARED_HALF_WIDTH - BASE_HALF_WIDTH) * WIDTH_STEP_ROWS;
        for (int i = 0; i < line.size(); i++) {
            int width = extra[i];
            for (int offset = 1; offset <= reach && width > 0; offset++) {
                int before = i >= offset ? extra[i - offset] : 0;
                int after = i + offset < extra.length ? extra[i + offset] : 0;
                width = Math.min(width, Math.min(before, after) + (offset - 1) / WIDTH_STEP_ROWS);
            }
            BlockPos center = line.get(i);
            Direction side = across(line, i);
            for (int lane = BASE_HALF_WIDTH + 1; lane <= BASE_HALF_WIDTH + width; lane++) {
                addShoulder(surface, center.relative(side, lane));
                addShoulder(surface, center.relative(side, -lane));
            }
        }
    }

    private static Direction across(List<BlockPos> line, int row) {
        BlockPos direction = tangent(line, row);
        return Math.abs(direction.getX()) >= Math.abs(direction.getZ()) ? Direction.SOUTH : Direction.EAST;
    }

    private static void roundJunctionEdge(BlockPos junction, Branch branch, Map<BlockPos, SectStairway.Tread> trunk,
                                          Map<BlockPos, SectStairway.Tread> surface, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        Set<BlockPos> incoming = new HashSet<>();
        for (SectStairway.Tread tread : branch.road().surface()) {
            BlockPos pos = tread.position();
            if (pos.distSqr(junction) <= (JUNCTION_EDGE_REACH + 1) * (JUNCTION_EDGE_REACH + 1))
                incoming.add(pos.atY(0));
        }
        List<BlockPos> corners = new ArrayList<>();
        for (int dx = -JUNCTION_EDGE_REACH; dx <= JUNCTION_EDGE_REACH; dx++) {
            for (int dz = -JUNCTION_EDGE_REACH; dz <= JUNCTION_EDGE_REACH; dz++) {
                if (dx * dx + dz * dz > JUNCTION_EDGE_REACH * JUNCTION_EDGE_REACH) continue;
                BlockPos at = junction.offset(dx, 0, dz), column = at.atY(0);
                if (surface.containsKey(column) || trunk.containsKey(column)) continue;
                for (Direction in : Direction.Plane.HORIZONTAL) {
                    BlockPos main = column.relative(in);
                    if (!sameLevel(trunk.get(main), at)) continue;
                    for (Direction side : List.of(in.getClockWise(), in.getCounterClockWise())) {
                        BlockPos branchEdge = column.relative(side);
                        if (incoming.contains(branchEdge) && !trunk.containsKey(branchEdge)
                                && sameLevel(surface.get(branchEdge), at)
                                && sameLevel(surface.getOrDefault(main.relative(side), trunk.get(main.relative(side))), at)
                                && canWiden(at, in.getOpposite(), trunk, surface, terrain, clear)
                                && canWiden(at, side.getOpposite(), trunk, surface, terrain, clear)) corners.add(at);
                    }
                }
            }
        }
        corners.forEach(pos -> addShoulder(surface, pos));
    }

    private static void addShoulder(Map<BlockPos, SectStairway.Tread> surface, BlockPos pos) {
        surface.putIfAbsent(pos.atY(0), new SectStairway.Tread(pos, null, -1, false, 0, false, false, false, false, true));
    }

    private static boolean sameLevel(SectStairway.@Nullable Tread edge, BlockPos center) {
        return edge != null && !edge.rail() && !edge.bridge() && !edge.walkway() && edge.rise() == null
                && edge.roughStep() == 0 && edge.position().getY() == center.getY();
    }

    private static boolean canWiden(BlockPos at, Direction out, Map<BlockPos, SectStairway.Tread> pavement,
                                    Map<BlockPos, SectStairway.Tread> surface, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        BlockPos column = at.atY(0);
        SectStairway.Tread existing = pavement.getOrDefault(column, surface.get(column));
        if (existing != null) return sameLevel(existing, at);
        int y = terrain.at(at.getX(), at.getZ());
        BlockPos shoulder = at.relative(out);
        return clear.test(column) && terrain.waterDepth(at.getX(), at.getZ()) == 0
                && at.getY() - terrain.at(shoulder.getX(), shoulder.getZ()) <= 2
                && at.getY() <= y + 2 && at.getY() >= y - SectStairway.COUNTY_SURFACE_CUT;
    }

    private static @Nullable Branch branch(Path follower, Path trunk, int split, int target, int direction, boolean entry,
                                           Map<BlockPos, SectStairway.Tread> pavement, SectTerrain.Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        List<BlockPos> prefix = entry ? section(follower, 0, split) : section(follower, split, follower.road().line().size() - 1);
        List<BlockPos> center = trunk.road().line();
        for (int inset = TAPER; inset <= TAPER + 24; inset += 2 * SAMPLE) {
            int anchor = target + direction * inset;
            if (anchor < 6 || anchor >= center.size() - 6) continue;
            if (!flatLanding(center, anchor, pavement)) continue;
            BlockPos landing = center.get(anchor);
            List<BlockPos> controls = new ArrayList<>(prefix);
            controls.add(entry ? controls.size() : 0, landing);
            List<BlockPos> opened = CountyRoadCurves.openCorners(controls);
            if (opened.isEmpty()) continue;
            for (List<BlockPos> path : List.of(CountyRoadCurves.round(opened), CountyRoadCurves.round(opened, 4))) {
                Optional<SectStairway.Route> road = SectStairway.fitCountySurfaceRoad(path, terrain, clear, maxBridge, false);
                if (road.isPresent() && road.get().surface().stream().allMatch(tread -> {
                    SectStairway.Tread existing = pavement.get(tread.position().atY(0));
                    return existing == null || sameSurface(existing, tread)
                            && (!existing.rail() || existing.position().distSqr(landing) > 9);
                })) return new Branch(List.copyOf(path), road.get(), anchor);
            }
        }
        return null;
    }

    private static List<BlockPos> section(Path path, int start, int end) {
        List<BlockPos> waypoints = path.waypoints();
        List<BlockPos> result = new ArrayList<>();
        result.add(path.road().line().get(start));
        int index = 0;
        for (int i = 1; i < waypoints.size(); i++) {
            BlockPos from = waypoints.get(i - 1), to = waypoints.get(i);
            index += Math.max(Math.abs(to.getX() - from.getX()), Math.abs(to.getZ() - from.getZ()));
            if (index >= end) break;
            if (index > start) result.add(path.road().line().get(index));
        }
        result.add(path.road().line().get(end));
        return result;
    }

    private static void append(List<BlockPos> path, List<BlockPos> next) {
        path.addAll(path.getLast().equals(next.getFirst()) ? next.subList(1, next.size()) : next);
    }
}
