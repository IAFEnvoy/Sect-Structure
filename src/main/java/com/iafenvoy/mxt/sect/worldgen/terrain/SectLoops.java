package com.iafenvoy.mxt.sect.worldgen.terrain;

import com.iafenvoy.mxt.sect.worldgen.road.SectStairway;
import com.iafenvoy.mxt.sect.worldgen.structure.SectPlacement;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerrain.Road;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerrain.RoadSplit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

final class SectLoops {
    private static final int WIDTH = SectStairway.HALF_WIDTH;
    private static final int MIN_LEG_LENGTH = 2 * WIDTH + 3, MAX_LENGTH = 16 * SectPlacement.MAX_DISTRICT_SPACING;
    private static final int CROSS_BRANCH_MAX_LENGTH = MAX_LENGTH + 64, CROSS_BRANCH_PREFERENCE = 48;
    private static final long LOOP_SALT = 0xd20fa37b9108ac4dL;

    private SectLoops() {
    }

    static SectTerrain.Plan close(SectTerrain.Plan plan, long seed, SectTerrain.Ground ground, Predicate<SectTerrain.Plan> allowed) {
        List<BoundingBox> occupied = new ArrayList<>();
        plan.plazas().stream().map(SectTerrain::platformBounds).forEach(occupied::add);
        SectTerrain.Road approach = plan.approach();
        occupied.addAll(SectTerrain.entranceFootprint(approach));
        for (SectTerrain.Road road : plan.roads()) occupied.addAll(road.footprint(WIDTH));

        List<EnumSet<Direction>> exits = occupiedExits(plan);
        List<SectTerrain.Road> roads = new ArrayList<>(plan.roads());
        // Accepted roads only remove options. Test each candidate once in the same order for every district.
        for (Candidate candidate : candidates(plan.plazas(), exits, branchRoots(plan), seed ^ LOOP_SALT)) {
            if (exits.get(candidate.from()).contains(candidate.departure()) || exits.get(candidate.to()).contains(candidate.destinationExit()))
                continue;
            BlockPos from = plan.plazas().get(candidate.from());
            BlockPos to = plan.plazas().get(candidate.to());
            Road road = candidate.footprint().stream().noneMatch(box -> overlaps(occupied, box))
                    ? connect(candidate, from, to, ground, true) : null;
            if (road == null) road = connectHillside(candidate, from, to, ground, occupied);
            if (road == null) continue;
            roads.add(road);
            SectTerrain.Plan closed = new SectTerrain.Plan(plan.direction(), plan.mountain(), plan.plazas(), List.copyOf(roads), approach, plan.plazaCountBeforeCorners());
            if (allowed.test(closed)) {
                plan = closed;
                occupied.addAll(road.footprint(WIDTH));
                exits.get(candidate.from()).add(candidate.departure());
                exits.get(candidate.to()).add(candidate.destinationExit());
            } else roads.removeLast();
        }
        return plan;
    }

    private static boolean overlaps(List<BoundingBox> occupied, BoundingBox box) {
        return occupied.stream().anyMatch(other -> other.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()));
    }

    private static @Nullable Road connectHillside(Candidate candidate, BlockPos fromPlaza, BlockPos toPlaza,
                                                  SectTerrain.Ground ground, List<BoundingBox> occupied) {
        BlockPos start = candidate.waypoints().getFirst(), end = candidate.waypoints().getLast();
        int rise = Math.abs(start.getY() - end.getY());
        if (rise < 3 || rise > 15 || candidate.length() > 96) return null;
        ChunkPos from = ChunkPos.containing(fromPlaza), to = ChunkPos.containing(toPlaza);
        Predicate<BlockPos> clear = pos -> (SectStairway.canReach(from, pos) || SectStairway.canReach(to, pos))
                && occupied.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        Optional<SectStairway.Route> compact = SectStairway.compactLink(candidate.waypoints(), ground, clear);
        RoadSplit split = compact.map(route -> candidate.split(route, from, to, 2)).orElse(null);
        if (split == null && candidate.waypoints().size() == 2) {
            Direction heading = candidate.departure();
            compact = SectStairway.shortSwitchbacks(start, end, heading, ground, clear,
                    route -> SectTerrain.stairwaySplit(route, from, to, heading) != null);
            split = compact.map(route -> SectTerrain.stairwaySplit(route, from, to, heading)).orElse(null);
        }
        return split == null ? null : new Road(candidate.from(), candidate.to(), candidate.departure(),
                candidate.destinationExit(), compact.orElseThrow().line(), compact, split, true, true);
    }

    static @Nullable Road connectStraight(List<BlockPos> plazas, int from, int to, Direction departure, SectTerrain.Ground ground) {
        return connectExits(from, to, plazas.get(from), plazas.get(to), departure, departure.getOpposite(), ground, true);
    }

    static @Nullable Road connectExits(int from, int to, BlockPos fromPlaza, BlockPos toPlaza, Direction departure, Direction destinationExit, SectTerrain.Ground ground, boolean loop) {
        BlockPos start = fromPlaza.relative(departure, SectTerrain.PLAZA_RADIUS + 1);
        BlockPos end = toPlaza.relative(destinationExit, SectTerrain.PLAZA_RADIUS + 1);
        Candidate candidate = candidate(from, to, start, end, departure, destinationExit, MAX_LENGTH);
        return candidate == null ? null : connect(candidate, fromPlaza, toPlaza, ground, loop);
    }

    private static @Nullable Road connect(Candidate candidate, BlockPos fromPlaza, BlockPos toPlaza, SectTerrain.Ground ground, boolean loop) {
        ChunkPos from = ChunkPos.containing(fromPlaza);
        ChunkPos to = ChunkPos.containing(toPlaza);
        Optional<SectStairway.Route> route = SectStairway.connect(candidate.waypoints(), ground, pos -> SectStairway.canReach(from, pos) || SectStairway.canReach(to, pos));
        if (route.isEmpty()) return null;
        RoadSplit split = candidate.split(route.get(), from, to, WIDTH);
        return split == null ? null : new Road(candidate.from(), candidate.to(), candidate.departure(), candidate.destinationExit(), route.get().line(), route, split, loop, false);
    }

    static List<EnumSet<Direction>> occupiedExits(SectTerrain.Plan plan) {
        List<EnumSet<Direction>> occupiedExits = new ArrayList<>(plan.plazas().size());
        for (BlockPos ignored : plan.plazas()) occupiedExits.add(EnumSet.noneOf(Direction.class));
        occupiedExits.get(plan.approach().from()).add(plan.approach().direction());
        for (SectTerrain.Road road : plan.roads()) {
            occupiedExits.get(road.from()).add(road.direction());
            occupiedExits.get(road.to()).add(road.destinationExit());
        }
        return occupiedExits;
    }

    private static int[] branchRoots(SectTerrain.Plan plan) {
        int[] roots = new int[plan.plazas().size()];
        for (Road road : plan.roads()) {
            if (road.closesLoop() || road.to() < SectPlacement.MAIN_DISTRICT_COUNT) continue;
            roots[road.to()] = road.from() < SectPlacement.MAIN_DISTRICT_COUNT ? road.to() : roots[road.from()];
        }
        return roots;
    }

    private static boolean crossesBranches(int[] roots, int from, int to) {
        return roots[from] != 0 && roots[to] != 0 && roots[from] != roots[to];
    }

    private static List<Candidate> candidates(List<BlockPos> plazas, List<EnumSet<Direction>> occupiedExits, int[] roots, long seed) {
        List<Candidate> candidates = new ArrayList<>();
        for (int from = 0; from < plazas.size(); from++) {
            for (int to = from + 1; to < plazas.size(); to++) {
                boolean crossBranch = crossesBranches(roots, from, to);
                int maxLength = crossBranch ? CROSS_BRANCH_MAX_LENGTH : MAX_LENGTH;
                int maxCenterDistance = maxLength + 2 * (SectTerrain.PLAZA_RADIUS + 1);
                BlockPos first = plazas.get(from);
                BlockPos last = plazas.get(to);
                if (Math.abs(first.getX() - last.getX()) + Math.abs(first.getZ() - last.getZ()) > maxCenterDistance)
                    continue;
                // Alternate exits and bends share one 75% roll for this pair of plazas.
                if (RandomSupport.mixStafford13(seed ^ first.atY(0).asLong() ^ Long.rotateLeft(last.atY(0).asLong(), 32)) >>> 62 == 0)
                    continue;
                for (Direction departure : Direction.Plane.HORIZONTAL) {
                    if (occupiedExits.get(from).contains(departure)) continue;
                    BlockPos start = first.relative(departure, SectTerrain.PLAZA_RADIUS + 1);
                    for (Direction destinationExit : Direction.Plane.HORIZONTAL) {
                        if (occupiedExits.get(to).contains(destinationExit)) continue;
                        BlockPos end = last.relative(destinationExit, SectTerrain.PLAZA_RADIUS + 1);
                        Candidate candidate = candidate(from, to, start, end, departure, destinationExit, maxLength);
                        if (candidate != null) candidates.add(candidate);
                        else if (departure == destinationExit.getOpposite())
                            addStaggeredCandidates(candidates, from, to, start, end, departure, maxLength);
                        else if (crossBranch && departure == destinationExit)
                            addSameSideCandidates(candidates, from, to, start, end, departure, maxLength);
                    }
                }
            }
        }
        candidates.sort(Comparator.comparingInt(candidate -> candidate.length() - (crossesBranches(roots, candidate.from(), candidate.to()) ? CROSS_BRANCH_PREFERENCE : 0)));
        return candidates;
    }

    private static void addStaggeredCandidates(List<Candidate> candidates, int from, int to, BlockPos start, BlockPos end, Direction heading, int maxLength) {
        int along = distance(start, end, heading);
        int across = Math.abs(distance(start, end, heading.getClockWise()));
        if (along < 2 * MIN_LEG_LENGTH || across < MIN_LEG_LENGTH || along + across > maxLength) return;
        for (int offset : new int[]{0, -8, 8}) {
            int firstLeg = along / 2 + offset;
            int lastLeg = along - firstLeg;
            if (firstLeg < MIN_LEG_LENGTH || lastLeg < MIN_LEG_LENGTH) continue;
            BlockPos firstTurn = start.relative(heading, firstLeg).atY(0);
            BlockPos lastTurn = end.relative(heading.getOpposite(), lastLeg).atY(0);
            candidates.add(new Candidate(from, to, heading, heading.getOpposite(), List.of(start, firstTurn, lastTurn, end), along + across));
        }
    }

    private static void addSameSideCandidates(List<Candidate> candidates, int from, int to, BlockPos start, BlockPos end, Direction exit, int maxLength) {
        int along = distance(start, end, exit);
        int across = Math.abs(distance(start, end, exit.getClockWise()));
        if (across < MIN_LEG_LENGTH) return;
        // Keep the turn and its roadside lots within the outer district's reserved reach.
        for (int extension = MIN_LEG_LENGTH; extension <= MIN_LEG_LENGTH + 6; extension += 6) {
            int length = Math.abs(along) + across + 2 * extension;
            if (length > maxLength) break;
            BlockPos firstTurn = start.relative(exit, extension + Math.max(along, 0)).atY(0);
            BlockPos lastTurn = end.relative(exit, extension + Math.max(-along, 0)).atY(0);
            candidates.add(new Candidate(from, to, exit, exit, List.of(start, firstTurn, lastTurn, end), length));
        }
    }

    private static @Nullable Candidate candidate(int from, int to, BlockPos start, BlockPos end, Direction departure, Direction destinationExit, int maxLength) {
        int length = Math.abs(end.getX() - start.getX()) + Math.abs(end.getZ() - start.getZ());
        if (length < MIN_LEG_LENGTH || length > maxLength) return null;
        if (departure.getAxis() == destinationExit.getAxis()) {
            if (departure != destinationExit.getOpposite() || !start.relative(departure, length).atY(0).equals(end.atY(0)))
                return null;
            return new Candidate(from, to, departure, destinationExit, List.of(start, end), length);
        }
        BlockPos corner = departure.getAxis() == Direction.Axis.X ? new BlockPos(end.getX(), 0, start.getZ()) : new BlockPos(start.getX(), 0, end.getZ());
        if (distance(start, corner, departure) < MIN_LEG_LENGTH || distance(end, corner, destinationExit) < MIN_LEG_LENGTH)
            return null;
        return new Candidate(from, to, departure, destinationExit, List.of(start, corner, end), length);
    }

    private static int distance(BlockPos start, BlockPos end, Direction heading) {
        return RoadSplit.row(end, heading) - RoadSplit.row(start, heading);
    }

    private static Direction heading(BlockPos start, BlockPos end) {
        return Direction.getNearest(end.getX() - start.getX(), 0, end.getZ() - start.getZ(), Direction.NORTH);
    }

    private record Candidate(int from, int to, Direction departure, Direction destinationExit, List<BlockPos> waypoints,
                             int length) {
        List<BoundingBox> footprint() {
            List<BoundingBox> bounds = new ArrayList<>(2 * this.waypoints.size() - 3);
            for (int i = 1; i < this.waypoints.size(); i++) {
                BlockPos start = this.waypoints.get(i - 1);
                BlockPos end = this.waypoints.get(i);
                if (i > 1) bounds.add(BoundingBox.fromCorners(start, start).inflatedBy(WIDTH, 0, WIDTH));
                bounds.add(SectTerrain.Road.strip(start, end, heading(start, end), WIDTH));
            }
            return bounds;
        }

        @Nullable RoadSplit split(SectStairway.Route route, ChunkPos from, ChunkPos to, int halfWidth) {
            RoadSplit best = null;
            int distanceToMiddle = Integer.MAX_VALUE;
            int traversed = 0;
            for (int i = 1; i < this.waypoints.size(); i++) {
                BlockPos start = this.waypoints.get(i - 1);
                BlockPos end = this.waypoints.get(i);
                Direction heading = heading(start, end);
                int first = RoadSplit.row(start, heading);
                int last = RoadSplit.row(end, heading);
                // Keep the entire corner under one owner. Treads beyond either district's reference range fix the seam limits.
                int low = first + halfWidth + 1;
                int high = last - halfWidth - 1;
                // A seam along a leg must not split another leg of the same route.
                for (int j = 0; j < i - 1; j++)
                    low = Math.max(low, RoadSplit.row(this.waypoints.get(j), heading) + halfWidth);
                for (int j = i + 1; j < this.waypoints.size(); j++)
                    high = Math.min(high, RoadSplit.row(this.waypoints.get(j), heading) - halfWidth - 1);
                if (low > high) {
                    traversed += last - first;
                    continue;
                }
                for (SectStairway.Tread tread : route.surface()) {
                    BlockPos pos = tread.position();
                    int row = RoadSplit.row(pos, heading);
                    if (!SectStairway.canReach(from, pos)) high = Math.min(high, row - 1);
                    if (!SectStairway.canReach(to, pos)) low = Math.max(low, row);
                }
                if (low <= high) {
                    int middle = first + this.length / 2 - traversed;
                    int seam = Math.clamp(middle, low, high);
                    if (Math.abs(seam - middle) < distanceToMiddle) {
                        best = new RoadSplit(heading, seam);
                        distanceToMiddle = Math.abs(seam - middle);
                    }
                }
                traversed += last - first;
            }
            return best;
        }
    }
}
