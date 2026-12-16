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
                if (point.layer() != Layer.GROUND) continue;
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

    List<Route> align(List<Route> routes) {
        this.claims.clear();
        routes.forEach(r -> this.claim(r, 1));
        List<Route> result = new ArrayList<>();
        for (Route route : routes) {
            this.claim(route, -1);
            List<Point> path = this.approach(this.bridges(route.path()), this.exits.get(route.edge().a()));
            path = this.approach(path.reversed(), this.exits.get(route.edge().b())).reversed();
            Route aligned = new Route(route.edge(), List.copyOf(this.grade(path)), route.cost());
            this.claim(aligned, 1);
            result.add(aligned);
        }
        return result;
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
