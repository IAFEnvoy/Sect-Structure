package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.google.common.collect.LinkedListMultimap;
import com.google.common.collect.ListMultimap;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoutes.*;
import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTopology.*;

/**
 * Final alignment in planning coordinates. The preliminary network still owns building orientation.
 */
public final class MountainRoadLayout {
    private final TerrainView terrain;
    private final LongSet protectedSites;
    private final Long2IntMap floors = new Long2IntLinkedOpenHashMap();
    private final List<Seam> seams = new ArrayList<>();
    private final ListMultimap<Node, BlockPos> exits = LinkedListMultimap.create();
    private final Long2IntMap claims = new Long2IntOpenHashMap();

    MountainRoadLayout(TerrainView terrain, List<MountainEarthworks.Site> sites, LongSet protectedSites) {
        this.terrain = terrain;
        this.protectedSites = protectedSites;
        for (MountainEarthworks.Site site : sites) {
            for (MountainWorks.Run run : site.runs())
                switch (run.material()) {
                    case COURTYARD, COURTYARD_CAP, TERRACE, PAVING ->
                            this.floors.put(ChunkPos.pack(run.x(), run.z()), run.high());
                    default -> {
                    }
                }
        }
        for (MountainEarthworks.Site site : sites) {
            MountainEarthworks.Building b = site.building();
            if (b == null || site.node().type() == Type.JUNCTION || !site.localApproach().isEmpty()) continue;
            // grade() yields the original road footprint. Restore that part of the rim even
            // if the final approach moves to another side of this building.
            int radius = Math.max(2, MountainTerraceRailings.rim(site.kind(), b));
            BoundingBox box = b.bounds();
            for (int x = box.minX() - radius; x <= box.maxX() + radius; x++)
                for (int z = box.minZ() - radius; z <= box.maxZ() + radius; z++) {
                    long k = ChunkPos.pack(x, z);
                    if (protectedSites.contains(k) || site.kind() == MountainFacilities.Kind.GROTTO) continue;
                    this.floors.put(k, b.door().getY());
                    this.seams.add(new Seam(new BlockPos(x, b.door().getY(), z)));
                }
            this.exits.putAll(site.node(), this.perimeter(b.door().relative(b.outward())));
        }
    }

    List<Seam> seams(List<Route> routes) {
        // Only measure from the original footprint. Infill must never seed a new row.
        Long2ObjectMap<Seam> joins = new Long2ObjectLinkedOpenHashMap<>();
        this.seams.forEach(p -> joins.put(key(p.top()), p));
        for (Route route : routes)
            for (int i = 0; i < route.path().size(); i++) {
                Point point = route.path().get(i);
                if (point.layer() != Layer.GROUND || point.bank() != null) continue;
                int y = point.pos().getY();
                treadColumns(route.path(), i, (x, z, _) -> {
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        BlockPos edge = new BlockPos(x, y, z);
                        for (int gap = 1; gap <= 2; gap++) {
                            BlockPos p = edge.relative(side, gap);
                            if (this.protectedSites.contains(key(p)) || !this.terrain.contains(p.getX(), p.getZ()))
                                break;
                            int h = this.floors.getOrDefault(key(p.relative(side)), Integer.MIN_VALUE);
                            if (h == Integer.MIN_VALUE) continue;
                            if (Math.abs(h - y) <= 8 && this.terrain.fluid(p.getX(), p.getZ()) <= Math.min(h, y)) {
                                // Keep the lower course flush with the courtyard and face the upper one in stone.
                                if (gap == 2) joins.putIfAbsent(key(p), new Seam(p.atY(h)));
                                BlockPos lip = edge.relative(side);
                                joins.putIfAbsent(key(lip), Math.abs(h - y) <= 1 ? new Seam(lip.atY(h)) : new Seam(lip.atY(Math.max(y, h)), Math.min(y, h)));
                            }
                            break;
                        }
                    }
                });
            }
        return List.copyOf(joins.values());
    }

    // Local walks influenced plot selection. Replace their construction runs only after all plots are final.
    List<MountainEarthworks.Site> localWalks(List<MountainEarthworks.Site> sites, MountainRoadMaterials materials) {
        List<MountainEarthworks.Site> result = new ArrayList<>();
        for (MountainEarthworks.Site site : sites) {
            List<BlockPos> walk = site.localApproach();
            if (walk.size() < 3) {
                result.add(site);
                continue;
            }
            List<Point> original = walk.stream().map(p -> new Point(p, Layer.GROUND, Grade.TRAIL)).toList();
            List<Point> path = this.approach(original, this.perimeter(walk.getFirst()));
            path = this.approach(path.reversed(), this.perimeter(walk.getLast())).reversed();
            if (path.size() >= walk.size()) {
                result.add(site);
                continue;
            }
            LongSet old = new LongOpenHashSet();
            for (MountainWorks.Run r : site.runs())
                if (r.material() == MountainWorks.Material.PATH || r.material() == MountainWorks.Material.WALKWAY)
                    old.add(ChunkPos.pack(r.x(), r.z()));
            List<MountainWorks.Run> runs = new ArrayList<>();
            for (MountainWorks.Run r : site.runs()) if (!old.contains(ChunkPos.pack(r.x(), r.z()))) runs.add(r);
            Edge edge = new Edge(site.node(), site.node(), Grade.TRAIL, new MountainPeaks.Coarse(walk, 0));
            Route route = new Route(edge, path, 0);
            for (MountainWorks.Run r : MountainRoadworks.paving(this.terrain, List.of(route), materials, this.protectedSites, 0)) {
                long k = ChunkPos.pack(r.x(), r.z());
                if (!this.protectedSites.contains(k) || old.contains(k)) runs.add(r);
            }
            if (MountainWorks.volume(runs) > site.volume()) result.add(site);
            else {
                this.claim(route, 1);
                result.add(new MountainEarthworks.Site(site.node(), site.kind(), site.building(), List.copyOf(runs), path.stream().map(Point::pos).toList()));
            }
        }
        return result;
    }

    private static long key(BlockPos p) {
        return ChunkPos.pack(p.getX(), p.getZ());
    }

    private boolean floor(BlockPos p) {
        return this.floors.getOrDefault(key(p), Integer.MIN_VALUE) == p.getY();
    }

    // Only a face-connected walk from the actual threshold makes a rim a legal destination.
    private List<BlockPos> perimeter(BlockPos start) {
        if (!this.floor(start)) return List.of();
        List<BlockPos> rim = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty()) {
            BlockPos p = queue.removeFirst();
            boolean edge = false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = p.relative(side);
                if (this.floor(next)) {
                    if (seen.add(next)) queue.addLast(next);
                } else if (!this.protectedSites.contains(key(next))) edge = true;
            }
            if (edge) rim.add(p);
        }
        return rim;
    }

    private void claim(Route route, int delta) {
        for (int i = 0; i < route.path().size(); i++)
            treadColumns(route.path(), i, (x, z, _) -> {
                long k = ChunkPos.pack(x, z);
                this.claims.put(k, this.claims.get(k) + delta);
            });
    }

    List<Route> align(List<Route> routes, Port gate) {
        this.claims.clear();
        LongSet junctions = new LongOpenHashSet();
        // Earthworks leaves the gate plaza's original road footprint for paving.
        // Pin the full approach, including centers whose shoulders touch the apron.
        if (gate != null) {
            BlockPos plaza = gate.pos().relative(gate.outward(), 4);
            int reach = 5 + Grade.MAIN.width / 2;
            for (int dx = -reach; dx <= reach; dx++)
                for (int dz = -reach; dz <= reach; dz++)
                    junctions.add(key(plaza.offset(dx, 0, dz)));
        }
        for (Route route : routes) {
            this.claim(route, 1);
            if (route.edge().a().type() == Type.JUNCTION) junctions.add(key(route.path().getFirst().pos()));
            if (route.edge().b().type() == Type.JUNCTION) junctions.add(key(route.path().getLast().pos()));
        }
        List<Route> result = new ArrayList<>();
        for (Route route : routes) {
            this.claim(route, -1);
            List<Point> path = this.approach(this.bridges(route.path()), this.exits.get(route.edge().a()));
            path = this.approach(path.reversed(), this.exits.get(route.edge().b())).reversed();
            path = this.grade(path);
            path = this.bridgeApproach(path, this.exits.get(route.edge().a()), junctions);
            path = this.bridgeApproach(path.reversed(), this.exits.get(route.edge().b()), junctions).reversed();
            path = this.straighten(path, junctions);
            path = this.hillside(path, junctions);
            this.cutBanks(path, junctions);
            Route aligned = new Route(route.edge(), List.copyOf(path), route.cost());
            this.claim(aligned, 1);
            result.add(aligned);
        }
        return result;
    }

    // The noise pass raises the shoulder of an accepted court after the original
    // terrain survey. Look across the route, not forward at the far abutment.
    private void cutBanks(List<Point> path, LongSet junctions) {
        Direction[] banks = new Direction[path.size()];
        for (int i = 1; i + 1 < path.size(); i++) {
            Point point = path.get(i);
            BlockPos p = point.pos();
            if (point.layer() == Layer.TUNNEL || junctions.contains(key(p)) || this.protectedSites.contains(key(p))
                    || this.claims.get(key(p)) > 0 || this.terrain.fluid(p.getX(), p.getZ()) > this.terrain.sample(p.getX(), p.getZ()))
                continue;
            BlockPos before = path.get(Math.max(0, i - 4)).pos(), after = path.get(Math.min(i + 4, path.size() - 1)).pos();
            int dx = Math.abs(before.getX() - after.getX()), dz = Math.abs(before.getZ() - after.getZ());
            // A diagonal span crossing a bank is not running alongside it.
            if (Math.max(dx, dz) < 2 * Math.min(dx, dz)) continue;
            Direction side = dx > dz ? Direction.NORTH : Direction.WEST;
            boolean left = this.raisedBank(p, side), right = this.raisedBank(p, side.getOpposite());
            if (left != right) banks[i] = left ? side : side.getOpposite();
        }
        for (int start = 1; start < banks.length - 1; ) {
            int end = start + 1;
            while (end < banks.length && banks[end] == banks[start]) end++;
            if (banks[start] != null && end - start >= 4)
                for (int i = start; i < end; i++) {
                    Point old = path.get(i);
                    Grade width = old.grade() == Grade.MAIN ? Grade.BRANCH : old.grade();
                    path.set(i, new Point(old.pos(), old.layer(), width, banks[start]));
                }
            start = end;
        }
    }

    private boolean raisedBank(BlockPos p, Direction side) {
        for (int offset = 1; offset <= 9; offset++) {
            BlockPos q = p.relative(side, offset);
            int floor = this.floors.getOrDefault(key(q), Integer.MIN_VALUE);
            if (floor != Integer.MIN_VALUE) return floor >= p.getY() + 2 && floor <= p.getY() + SectHeightMap.NEAR;
            if (offset <= 3 && this.terrain.contains(q.getX(), q.getZ())
                    && this.terrain.sample(q.getX(), q.getZ()) >= p.getY() + 2) return true;
        }
        return false;
    }

    // Keep the secondary straight-span decision on the reserved corridor, before moving any approach.
    private List<Point> bridges(List<Point> path) {
        LongSet corridor = new LongOpenHashSet();
        for (int i = 1; i + 1 < path.size(); i++) {
            if (path.get(i - 1).layer() != Layer.GROUND || this.locked(path.get(i)) || path.get(i + 1).layer() != Layer.GROUND)
                continue;
            treadColumns(path, i, (x, z, _) -> corridor.add(ChunkPos.pack(x, z)));
        }
        corridor.removeAll(this.protectedSites);
        List<Point> result = new ArrayList<>();
        for (int i = 0; i < path.size(); ) {
            Point bank = path.get(i);
            result.add(bank);
            int end = i + 1;
            while (end + 1 < path.size() && !this.locked(path.get(end)) && corridor.contains(key(path.get(end).pos())))
                end++;
            if (end - i >= 4 && bank.layer() == Layer.GROUND && path.get(end).layer() == Layer.GROUND) {
                MountainSurfaceRoad.Span span = MountainSurfaceRoad.Span.plan(List.of(bank.pos().below(), path.get(end).pos().below()),
                        p -> corridor.contains(key(p)) ? this.terrain.sample(p.getX(), p.getZ()) : Integer.MAX_VALUE);
                if (span != null) {
                    List<BlockPos> line = span.points();
                    for (BlockPos p : line.subList(1, line.size() - 1))
                        result.add(new Point(p.above(), Layer.BRIDGE, bank.grade()));
                    i = end;
                    continue;
                }
            }
            result.addAll(path.subList(i + 1, end));
            i = end;
        }
        return result;
    }

    // Some ground guides become viaducts only when the road is paved. Resolve the
    // whole span after grading so local slope adjustments cannot reintroduce elbows.
    private List<Point> bridgeApproach(List<Point> path, List<BlockPos> rim, LongSet junctions) {
        if (rim.isEmpty() || path.getFirst().grade() != Grade.MAIN) return path;
        int end = 0, high = 0;
        for (; end < path.size() - 1; end++) {
            Point t = path.get(end);
            if (t.layer() != Layer.GROUND) break;
            // Other roads may fan out from the same threshold. Preserve every branch
            // socket even within that common apron.
            if (junctions.contains(key(t.pos())) || end > t.grade().width && this.claims.get(key(t.pos())) > 0) break;
            if (MountainRoadworks.highAboveGround(this.terrain, t, this.protectedSites)) high++;
        }
        if (high < MountainValleyBridges.MIN_SPAN) return path;
        Point anchor = path.get(end);
        if (anchor.layer() != Layer.GROUND) return path;
        List<BlockPos> sorted = new ArrayList<>(rim);
        sorted.sort(Comparator.comparingDouble(p -> MountainPeaks.planarDistance(p, anchor.pos())));
        for (BlockPos p : sorted) {
            int span = distance(p, anchor.pos());
            double length = MountainPeaks.planarDistance(p, anchor.pos());
            if (span > end || length < MountainValleyBridges.MIN_SPAN || length > MountainValleyBridges.MAX_SPAN
                    || Math.abs(p.getY() - anchor.pos().getY()) * 2 > length) continue;
            List<Point> line = new ArrayList<>(span + 1);
            int suspended = 0;
            for (int i = 0; i <= span; i++) {
                BlockPos at = MountainValleyBridges.linePoint(p, anchor.pos(), i, span);
                Point ground = new Point(at, Layer.GROUND, anchor.grade());
                if (i > 0 && i < span && MountainRoadworks.highAboveGround(this.terrain, ground, this.protectedSites)) {
                    suspended++;
                    line.add(new Point(at, Layer.BRIDGE, anchor.grade()));
                } else line.add(ground);
            }
            if (suspended * 2 < span || !this.clearBridge(line)) continue;
            line.addAll(path.subList(end + 1, path.size()));
            return line;
        }
        return path;
    }

    private boolean clearBridge(List<Point> line) {
        int r = line.getFirst().grade().width / 2;
        for (int i = 0; i < line.size(); i++) {
            BlockPos p = line.get(i).pos();
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    int x = p.getX() + dx, z = p.getZ() + dz;
                    long k = ChunkPos.pack(x, z);
                    if (!this.terrain.contains(x, z)) return false;
                    if (this.claims.get(k) > 0 && i + 2 * r + 1 < line.size()) return false;
                    if (this.protectedSites.contains(k)) {
                        if (i > r + 1 || this.floors.getOrDefault(k, Integer.MIN_VALUE) != p.getY()) return false;
                    } else if (this.terrain.sample(x, z) >= p.getY() || this.terrain.fluid(x, z) >= p.getY())
                        return false;
                }
        }
        return true;
    }

    // A single chord can hit a courtyard even when both sides of it have a clear run.
    // Keep the original grade at each step and only straighten monotone intervals:
    // a switchback that supplies extra climbing distance must keep that distance.
    private List<Point> straighten(List<Point> path, LongSet junctions) {
        List<Point> result = new ArrayList<>(path);
        for (int start = 0; start + 5 < path.size(); start++) {
            Point first = path.get(start);
            if (!this.movable(first, junctions)) continue;
            int end = start;
            while (end + 1 < path.size() && end - start < MountainValleyBridges.MAX_SPAN) {
                Point next = path.get(end + 1);
                if (!this.movable(next, junctions) || distance(first.pos(), next.pos()) != end + 1 - start) break;
                end++;
            }
            for (; end >= start + 5; end--) {
                BlockPos a = first.pos(), b = path.get(end).pos();
                if (a.getX() == b.getX() || a.getZ() == b.getZ()) break;
                if (!this.clearChord(path, start, end)) continue;
                for (int i = start + 1; i < end; i++) {
                    Point old = path.get(i);
                    BlockPos p = MountainValleyBridges.linePoint(a, b, i - start, end - start);
                    result.set(i, new Point(p.atY(old.pos().getY()), old.layer(), old.grade()));
                }
                start = end - 1;
                break;
            }
        }
        return result;
    }

    // Work downhill, leaving junctions and actual spans untouched. A valley has
    // ground below both banks, whereas a descent reaches the foot of the slope.
    private List<Point> hillside(List<Point> path, LongSet junctions) {
        List<Point> result = new ArrayList<>();
        for (int i = 0; i < path.size(); ) {
            if (!this.movable(path.get(i), junctions)) {
                result.add(path.get(i++));
                continue;
            }
            int end = i + 1;
            while (end < path.size() && this.movable(path.get(end), junctions)) end++;
            List<Point> run = path.subList(i, end);
            boolean reverse = run.getFirst().pos().getY() < run.getLast().pos().getY();
            List<Point> downhill = reverse ? run.reversed() : run;
            List<Point> folded = this.switchback(downhill, junctions);
            result.addAll(reverse ? folded.reversed() : folded);
            i = end;
        }
        return result;
    }

    private List<Point> switchback(List<Point> run, LongSet junctions) {
        if (run.size() < 26 || run.size() > MountainValleyBridges.MAX_SPAN || run.getFirst().grade() == Grade.TRAIL)
            return run;
        BlockPos top = run.get(2).pos(), foot = run.get(run.size() - 3).pos();
        int drop = top.getY() - foot.getY();
        if (drop < 12 || drop * 4 < run.size() || distance(top, foot) != run.size() - 5) return run;
        int bottom = this.terrain.sample(foot.getX(), foot.getZ());
        if (Math.abs(bottom - foot.getY()) > MountainRoadworks.MAX_ROAD_FILL) return run;
        int suspended = 0;
        for (Point point : run) {
            BlockPos p = point.pos();
            int ground = this.terrain.sample(p.getX(), p.getZ());
            if (ground < bottom - 6 || this.terrain.fluid(p.getX(), p.getZ()) > ground) return run;
            if (p.getY() - ground > MountainRoadworks.MAX_ROAD_FILL) suspended++;
        }
        if (suspended < 8) return run;

        List<Point> best = null;
        int bestCost = Integer.MAX_VALUE;
        for (Direction along : Direction.Plane.HORIZONTAL) {
            int length = (foot.getX() - top.getX()) * along.getStepX() + (foot.getZ() - top.getZ()) * along.getStepZ();
            int across = distance(top, foot) - length;
            if (length < 0 || across < 18) continue;
            Direction down = along.getAxis() == Direction.Axis.X
                    ? (foot.getZ() > top.getZ() ? Direction.SOUTH : Direction.NORTH)
                    : (foot.getX() > top.getX() ? Direction.EAST : Direction.WEST);
            // Survey both possible contour axes. An elevated junction can sit
            // well outside the bank, so first try a short return towards higher ground.
            for (int inset : new int[]{0, 10, 14, 18})
                for (int reach : new int[]{18, 24, 30, 36})
                    for (int spacing : new int[]{8, 12, 16}) {
                        int back = Math.min(12, length / 2);
                        if (length < 18 || reach < back + 10 || reach > length + 6) continue;
                        int bend = spacing - inset;
                        int lower = bend + 10;
                        if (lower > across - 6) continue;
                        BlockPos start = top.relative(down.getOpposite(), inset);
                        BlockPos a = start.relative(along, reach), b = a.relative(down, spacing);
                        BlockPos c = start.relative(down, spacing).relative(along, back);
                        BlockPos d = c.relative(down, 10), e = foot.relative(down.getOpposite(), across - lower);
                        List<BlockPos> turns = new ArrayList<>();
                        turns.add(top);
                        if (inset > 0) {
                            turns.add(top.relative(along, 5));
                            turns.add(start.relative(along, 5));
                        }
                        turns.addAll(List.of(a, b, c, d, e));
                        if (across - lower >= 20) turns.add(e.relative(down, 14));
                        turns.add(foot);
                        List<Point> trial = this.hillsideFlights(turns, junctions);
                        if (trial == null) continue;
                        int cost = trial.size(), high = 0;
                        for (Point point : trial) {
                            BlockPos p = point.pos();
                            int gap = p.getY() - this.terrain.sample(p.getX(), p.getZ());
                            if (gap > MountainRoadworks.MAX_ROAD_FILL) high++;
                            cost += Math.abs(gap) + gap * gap;
                        }
                        // Favor traverses parallel to the local contours over
                        // runs that take the fall line straight down the bank.
                        cost += 12 * (this.relief(start.relative(along, 5), a)
                                + this.relief(b, c) + this.relief(d, e));
                        if (high >= suspended || cost >= bestCost) continue;
                        bestCost = cost;
                        best = trial;
                    }
        }
        if (best == null) return run;
        List<Point> result = new ArrayList<>(run.subList(0, 2));
        result.addAll(best);
        result.addAll(run.subList(run.size() - 2, run.size()));
        return result;
    }

    private int relief(BlockPos a, BlockPos b) {
        return Math.abs(this.terrain.sample(a.getX(), a.getZ()) - this.terrain.sample(b.getX(), b.getZ()));
    }

    private List<Point> hillsideFlights(List<BlockPos> turns, LongSet junctions) {
        BlockPos from = turns.getFirst(), foot = turns.getLast();
        // Work back from the foot. Leave both ends of each flight level,
        // and reserve at least two horizontal steps per block of descent.
        int[] target = new int[turns.size()];
        target[target.length - 1] = foot.getY();
        for (int i = turns.size() - 2; i >= 0; i--) {
            BlockPos p = turns.get(i);
            if (!this.terrain.contains(p.getX(), p.getZ())) return null;
            int limit = (distance(p, turns.get(i + 1)) - 2) / 2;
            int natural = this.terrain.sample(p.getX(), p.getZ());
            // Start descending before the bank drops away, instead of
            // following a small uphill bump at the end of a long traverse.
            int lead = Math.min(2, Math.max(0, natural - target[i + 1]) / 3);
            target[i] = Math.clamp(natural - lead, target[i + 1], target[i + 1] + limit);
        }
        List<Point> result = new ArrayList<>();
        for (int i = 1; i < turns.size(); i++) {
            BlockPos to = turns.get(i);
            int length = distance(from, to);
            int low = from.getY() - (length - 2) / 2;
            if (i == turns.size() - 1 && low > foot.getY()) return null;
            to = to.atY(Math.clamp(target[i], low, from.getY()));
            List<Point> flight = flights(List.of(from, to), Grade.BRANCH);
            if (flight == null) return null;
            for (Point point : flight) {
                BlockPos p = point.pos();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos q = p.relative(side);
                    if (!this.terrain.contains(q.getX(), q.getZ()) || this.claims.get(key(q)) > 0
                            || this.protectedSites.contains(key(q)) || junctions.contains(key(q))
                            || this.terrain.fluid(q.getX(), q.getZ()) >= p.getY())
                        return null;
                }
                if (!this.movable(point, junctions) || !this.terrain.contains(p.getX(), p.getZ())) return null;
                int ground = this.terrain.sample(p.getX(), p.getZ());
                if (ground - p.getY() > 4 || this.terrain.fluid(p.getX(), p.getZ()) > ground
                        || p.getY() - ground > MountainRoadworks.MAX_PIER_DEPTH) return null;
            }
            result.addAll(flight.subList(result.isEmpty() ? 0 : 1, flight.size()));
            from = to;
        }
        return result;
    }

    private boolean movable(Point point, LongSet junctions) {
        long k = key(point.pos());
        return !this.locked(point) && !junctions.contains(k) && !this.protectedSites.contains(k);
    }

    private boolean clearChord(List<Point> path, int start, int end) {
        BlockPos a = path.get(start).pos(), b = path.get(end).pos();
        int r = path.get(start).grade().width / 2;
        for (int i = start + 1; i < end; i++) {
            Point old = path.get(i);
            BlockPos p = MountainValleyBridges.linePoint(a, b, i - start, end - start).atY(old.pos().getY());
            if (p.equals(old.pos())) continue;
            if (distance(p, old.pos()) > 16) return false;
            boolean elevated = MountainRoadworks.highAboveGround(this.terrain, old, this.protectedSites);
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    int x = p.getX() + dx, z = p.getZ() + dz;
                    long k = ChunkPos.pack(x, z);
                    if (!this.terrain.contains(x, z) || this.claims.get(k) > 0 || this.protectedSites.contains(k))
                        return false;
                    int gap = p.getY() - this.terrain.sample(x, z);
                    if (this.terrain.fluid(x, z) >= p.getY() || (elevated ? gap < 1 || gap > MountainRoadworks.MAX_PIER_DEPTH
                            : gap < -2 || gap > MountainRoadworks.MAX_ROAD_FILL)) return false;
                }
        }
        return true;
    }

    private boolean locked(Point p) {
        return p.layer() != Layer.GROUND || this.claims.get(key(p.pos())) > 0;
    }

    // Join the reserved backbone with a short, axis-aligned approach. Keep every branch socket.
    private List<Point> approach(List<Point> path, List<BlockPos> rim) {
        if (rim.isEmpty() || path.size() < 3) return path;
        int end = 0;
        while (end + 1 < path.size() && end < 64 && !this.locked(path.get(end))) end++;
        Grade grade = path.getFirst().grade();
        int saving = 0, splice = 0;
        List<Point> best = null;
        for (int i = end; i > saving + 1; i--) {
            Point anchor = path.get(i);
            if (anchor.layer() != Layer.GROUND) continue;
            for (BlockPos p : rim) {
                int length = distance(p, anchor.pos());
                if (length == 0 || i - length <= saving || Math.abs(p.getY() - anchor.pos().getY()) * 2 > length)
                    continue;
                for (boolean xFirst : new boolean[]{true, false}) {
                    BlockPos turn = xFirst ? new BlockPos(anchor.pos().getX(), p.getY(), p.getZ()) : new BlockPos(p.getX(), p.getY(), anchor.pos().getZ());
                    List<Point> trial = flights(List.of(p, turn, anchor.pos()), grade);
                    if (trial == null || !this.clear(trial)) continue;
                    saving = i - length;
                    splice = i;
                    best = trial;
                    break;
                }
            }
        }
        if (best == null) return path;
        best.addAll(path.subList(splice + 1, path.size()));
        return best;
    }

    private boolean clear(List<Point> path) {
        for (int i = 0; i < path.size(); i++) {
            BlockPos p = path.get(i).pos();
            int x = p.getX(), z = p.getZ(), r = path.get(i).grade().width / 2;
            for (int dz = -r; dz <= r; dz++)
                for (int dx = -r; dx <= r; dx++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    int u = x + dx, v = z + dz;
                    if (!this.terrain.contains(u, v)) return false;
                    long k = ChunkPos.pack(u, v);
                    if (this.claims.get(k) > 0 && i + r + 1 < path.size()) return false;
                    if (this.protectedSites.contains(k)) {
                        if (this.floors.getOrDefault(k, Integer.MIN_VALUE) != p.getY()) return false;
                    } else if (Math.abs(this.terrain.sample(u, v) - p.getY()) > 4 || this.terrain.fluid(u, v) > p.getY())
                        return false;
                }
        }
        return true;
    }

    private static int distance(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ());
    }

    // Reserve level turns first. Distribute the rise over the remaining straight runs.
    public static List<Point> flights(List<BlockPos> corners, Grade grade) {
        int radius = grade.width / 2;
        List<BlockPos> line = new ArrayList<>();
        BitSet steps = new BitSet();
        line.add(corners.getFirst());
        for (int i = 1; i < corners.size(); i++) {
            BlockPos a = corners.get(i - 1), b = corners.get(i);
            int length = distance(a, b);
            int dx = Integer.signum(b.getX() - a.getX()), dz = Integer.signum(b.getZ() - a.getZ());
            if (dx != 0 && dz != 0) throw new IllegalArgumentException("A stair flight must follow a single axis");
            for (int j = 1; j <= length; j++) {
                if (j > radius && j <= length - radius) steps.set(line.size());
                line.add(a.offset(j * dx, 0, j * dz));
            }
        }
        int base = corners.getFirst().getY(), rise = corners.getLast().getY() - base;
        int count = steps.cardinality();
        if (Math.abs(rise) > count) return null;
        List<Point> result = new ArrayList<>();
        int progress = 0;
        for (int i = 0; i < line.size(); i++) {
            if (steps.get(i)) progress++;
            int y = base + Integer.signum(rise) * ((Math.abs(rise) * progress + count / 2) / Math.max(1, count));
            result.add(new Point(line.get(i).atY(y), Layer.GROUND, grade));
        }
        return result;
    }

    private List<Point> grade(List<Point> path) {
        List<Point> result = new ArrayList<>();
        for (int i = 0; i < path.size(); ) {
            int end = i;
            while (end < path.size() && !this.locked(path.get(end)) && !this.protectedSites.contains(key(path.get(end).pos())))
                end++;
            if (end == i) result.add(path.get(i++));
            else {
                // Bound each survey window so one distant bend cannot pin an entire mountain face.
                while (i + 28 < end) {
                    List<Point> part = this.slope(path.subList(i, i + 21));
                    result.addAll(part.subList(0, part.size() - 1));
                    i += 20;
                }
                result.addAll(this.slope(path.subList(i, end)));
                i = end;
            }
        }
        return result;
    }

    private boolean follows(List<Point> trial, List<Point> path) {
        for (int i = 0; i < path.size(); i++) {
            BlockPos p = trial.get(i).pos(), old = path.get(i).pos();
            if (Math.abs(p.getY() - old.getY()) > 5 || distance(p, old) > 14) return false;
            int r = trial.get(i).grade().width / 2;
            for (int x = p.getX() - r; x <= p.getX() + r; x++)
                for (int z = p.getZ() - r; z <= p.getZ() + r; z++) {
                    long k = ChunkPos.pack(x, z);
                    if (!this.terrain.contains(x, z)) return false;
                    if (this.claims.get(k) > 0 || this.protectedSites.contains(k)) {
                        // Retain the already approved shoulder at a shared socket.
                        if (Math.abs(p.getY() - old.getY()) > 0 || Math.abs(x - old.getX()) + Math.abs(z - old.getZ()) > r)
                            return false;
                    }
                    int delta = p.getY() - this.terrain.sample(x, z);
                    if (Math.abs(x - p.getX()) + Math.abs(z - p.getZ()) <= r
                            && (delta < -16 || delta > 32 || this.terrain.fluid(x, z) > p.getY())) return false;
                }
        }
        return true;
    }

    private List<Point> slope(List<Point> path) {
        BlockPos a = path.getFirst().pos(), b = path.getLast().pos();
        Grade grade = path.getFirst().grade();
        int rise = Math.abs(a.getY() - b.getY());
        if (rise < 2 || path.size() < 5) return path;
        boolean alongX = Math.abs(a.getX() - b.getX()) >= Math.abs(a.getZ() - b.getZ());
        Direction side = alongX ? Direction.SOUTH : Direction.EAST;
        int run = alongX ? Math.abs(a.getX() - b.getX()) : Math.abs(a.getZ() - b.getZ());
        if (2 * rise > distance(a, b) && run >= grade.width + 2) {
            // Parallel flights separated by a broad, horizontal return across the hillside.
            int reach = Math.max(grade.width + 2, rise + grade.width);
            for (int sign : new int[]{1, -1}) {
                BlockPos c = a.relative(side, sign * reach);
                BlockPos d = alongX ? new BlockPos(b.getX(), b.getY(), c.getZ()) : new BlockPos(c.getX(), b.getY(), b.getZ());
                List<Point> fold = flights(List.of(a, c, d, b), grade);
                if (fold != null && distance(c, d) >= grade.width + 2 && distance(d, b) >= grade.width + 2 && this.clear(fold))
                    return fold;
            }
        }
        // Try both faces of the slope, then move the bend inside the corridor.
        int minor = distance(a, b) - run;
        if (minor >= grade.width && path.size() == distance(a, b) + 1) {
            for (boolean xFirst : new boolean[]{true, false}) {
                BlockPos elbow = xFirst ? new BlockPos(b.getX(), 0, a.getZ()) : new BlockPos(a.getX(), 0, b.getZ());
                List<Point> trial = flights(List.of(a, elbow, b), grade);
                if (trial != null && this.follows(trial, path)) return trial;
            }
            for (boolean xFirst : new boolean[]{true, false}) {
                int x = (a.getX() + b.getX()) >> 1, z = (a.getZ() + b.getZ()) >> 1;
                BlockPos c = xFirst ? new BlockPos(x, 0, a.getZ()) : new BlockPos(a.getX(), 0, z);
                BlockPos d = xFirst ? new BlockPos(x, 0, b.getZ()) : new BlockPos(b.getX(), 0, z);
                List<Point> trial = flights(List.of(a, c, d, b), grade);
                if (trial != null && this.follows(trial, path)) return trial;
            }
        }
        // A constrained tail near a junction should not force every preceding tread to turn.
        if (minor >= grade.width && path.size() > 14) {
            int mid = path.size() / 2;
            List<Point> before = this.slope(path.subList(0, mid + 1));
            List<Point> after = this.slope(path.subList(mid, path.size()));
            List<Point> joined = new ArrayList<>(before);
            joined.addAll(after.subList(1, after.size()));
            return joined;
        }
        List<BlockPos> turns = new ArrayList<>();
        turns.add(a);
        for (int i = 1; i + 1 < path.size(); i++) {
            BlockPos p = path.get(i).pos(), prev = path.get(i - 1).pos(), next = path.get(i + 1).pos();
            if ((p.getX() == prev.getX()) != (p.getX() == next.getX())) turns.add(p);
        }
        turns.add(b);
        List<Point> smooth = flights(turns, grade);
        if (smooth == null) return path;
        for (int i = 0; i < path.size(); i++)
            if (Math.abs(path.get(i).pos().getY() - smooth.get(i).pos().getY()) > 2) return path;
        return smooth;
    }

    record Seam(BlockPos top, int base) {
        Seam(BlockPos top) {
            this(top, top.getY());
        }
    }
}
