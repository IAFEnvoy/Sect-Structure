package com.iafenvoy.mxt.sect.world.dimension.geography;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.SEA;

/**
 * A temporary drainage raster. Only the selected, block-space channels survive planning.
 */
final class RiverDrainage {
    private final CultivationRealmPlan.Continent land;
    private final DomainGrid initial;
    private final int step, half, side;
    private final int[] neighbors;
    private final double[] height, runoff, length;
    private final int[] next, stem, order;
    private final BitSet channelLand = new BitSet();
    private int count;

    RiverDrainage(CultivationRealmPlan.Continent land, DomainGrid initial) {
        this.initial = initial;
        this.land = land;
        int extent = land.site.reach() - CultivationRealmPlan.ISLAND_BELT;
        this.step = Math.max(32, 16 * Math.ceilDiv(extent, 320 * 16));
        this.half = Math.ceilDiv(extent, this.step) + 1;
        this.side = this.half * 2 + 1;
        this.neighbors = new int[]{-1, 1, -this.side, this.side, -this.side - 1, -this.side + 1, this.side - 1, this.side + 1};
        int cells = this.side * this.side;
        this.height = new double[cells];
        this.runoff = new double[cells];
        this.length = new double[cells];
        this.next = new int[cells];
        this.stem = new int[cells];
        this.order = new int[cells];
        Arrays.fill(this.next, -1);
        Arrays.fill(this.stem, -1);
    }

    private Point point(int cell) {
        return new Point((cell % this.side - this.half) * this.step, (cell / this.side - this.half) * this.step);
    }

    Network plan() {
        this.route();
        List<Integer> mouths = new LinkedList<>();
        for (int i = this.count - 1; i >= 0; i--) {
            int cell = this.order[i], receiver = this.next[cell];
            if (this.runoff[receiver] == 0) {
                mouths.add(cell);
                continue;
            }
            this.runoff[receiver] += this.runoff[cell];
            boolean diagonal = cell % this.side != receiver % this.side && cell / this.side != receiver / this.side;
            double span = this.length[cell] + this.step * (diagonal ? Math.sqrt(2) : 1);
            if (this.channelLand.get(cell) && span > this.length[receiver]) {
                this.length[receiver] = span;
                this.stem[receiver] = cell;
            }
        }
        double area = this.count * (double) this.step * this.step;
        int basinLimit = Math.clamp((int) Math.ceil(Math.sqrt(area) / 2900), 1, 18);
        double branchArea = Math.max(180_000, area / 150);
        double branchLength = Math.clamp(Math.sqrt(area) / 23, 540, 2400);
        return this.channels(this.selectChannels(mouths, basinLimit, branchArea, branchLength));
    }

    private BitSet selectChannels(List<Integer> mouths, int basinLimit, double branchArea, double branchLength) {
        mouths.sort(Comparator.<Integer>comparingDouble(cell -> this.runoff[cell]).reversed());
        BitSet selected = new BitSet(this.next.length);
        int basins = 0;
        for (int mouth : mouths) {
            if (!this.channelLand.get(mouth)) continue;
            if (basins > 0 && (this.runoff[mouth] < branchArea || this.length[mouth] < branchLength)) continue;
            selected.set(mouth);
            if (++basins == basinLimit) break;
        }
        // The longest upstream path continues each trunk. Side catchments must also have a
        // substantial independent run before the confluence, so a single wet cell is never a twig.
        for (int i = 0; i < this.count; i++) {
            int cell = this.order[i], receiver = this.next[cell];
            if (selected.get(receiver) && this.channelLand.get(cell) && (this.stem[receiver] == cell
                    || this.runoff[cell] >= branchArea && this.length[cell] >= branchLength))
                selected.set(cell);
        }
        return selected;
    }

    private void route() {
        double[] filled = new double[this.height.length];
        Arrays.fill(filled, Double.POSITIVE_INFINITY);
        for (int cell = 0; cell < this.height.length; cell++) {
            Point p = this.point(cell);
            int x = (int) p.x, z = (int) p.z;
            double coast = this.land.coast(x, z);
            if (coast < 0) continue;
            DomainGrid.Sample domain = this.land.domainAt(this.initial, x, z, coast);
            double floor = this.land.naturalFloor(x, z, coast, domain);
            this.height[cell] = floor + .0018 * coast;
            if (floor < CultivationRealmPlan.MAX_RIVER_LEVEL + 8) this.channelLand.set(cell);
            this.runoff[cell] = (double) this.step * this.step * switch (domain.theme()) {
                case DESERT -> .55;
                case FROZEN -> 1.15;
                default -> 1;
            };
        }
        PriorityQueue<Integer> flood = new PriorityQueue<>(Comparator.<Integer>comparingDouble(i -> filled[i]).thenComparingInt(i -> i));
        for (int cell = 0; cell < this.height.length; cell++) {
            if (this.runoff[cell] == 0) continue;
            for (int offset : this.neighbors) {
                int shore = cell + offset;
                if (this.runoff[shore] != 0 || Double.isFinite(filled[shore])) continue;
                Point p = this.point(shore);
                filled[shore] = this.land.mainland.isLake((int) p.x, (int) p.z) ? CultivationRealmPlan.INLAND_LAKE_LEVEL : SEA;
                flood.add(shore);
            }
        }
        // Priority flood from every receiving water body. A tiny rise across filled flats
        // gives D8 a deterministic spill path and makes reverse pop order topological.
        while (!flood.isEmpty()) {
            int cell = flood.remove();
            if (this.runoff[cell] > 0) {
                this.order[this.count++] = cell;
                // Runoff still crosses filled depressions, but leave deep closed hollows to the
                // lake planner instead of excavating their spillway down to the hollow floor.
                if (filled[cell] - this.height[cell] > 9) this.channelLand.clear(cell);
                double steepest = 0;
                for (int d = 0; d < 8; d++) {
                    int neighbor = cell + this.neighbors[d];
                    double slope = (filled[cell] - filled[neighbor]) * (d < 4 ? 1 : Math.sqrt(.5));
                    if (slope > steepest) {
                        steepest = slope;
                        this.next[cell] = neighbor;
                    }
                }
            }
            for (int offset : this.neighbors) {
                int neighbor = cell + offset;
                if (this.runoff[neighbor] == 0 || Double.isFinite(filled[neighbor])) continue;
                filled[neighbor] = Math.max(this.height[neighbor], filled[cell] + .0001);
                flood.add(neighbor);
            }
        }
    }

    private Network channels(BitSet selected) {
        ArrayList<Segment> segments = new ArrayList<>();
        ArrayList<Station> springs = new ArrayList<>();
        ArrayList<Outlet> outlets = new ArrayList<>();
        Station[] stations = new Station[this.next.length];
        ArrayList<Station> receivers = new ArrayList<>();
        double[] seaDistance = new double[this.next.length], sinceJunction = new double[this.next.length];
        byte[] inflows = new byte[this.next.length];
        for (int cell = selected.nextSetBit(0); cell >= 0; cell = selected.nextSetBit(cell + 1))
            inflows[this.next[cell]]++;
        for (int i = 0; i < this.count; i++) {
            int cell = this.order[i];
            if (!selected.get(cell)) continue;
            int receiver = this.next[cell], stemCell = this.stem[cell];
            boolean source = stemCell < 0 || !selected.get(stemCell);
            Point here = this.point(cell), there = this.point(receiver);
            // Ease interior bends towards the middle of their two neighbors. All tributaries
            // reference the same adjusted station at their confluence.
            if (!source && selected.get(receiver)) {
                Point eased = here.towards(there.towards(this.point(stemCell), .5), .42);
                if (this.land.coast(eased.x, eased.z) >= 0) here = eased;
            }
            double width = Math.min(28, 4 + 4.3 * Math.log1p(this.runoff[cell] / 900_000));
            Station downstream = stations[receiver];
            double distance = seaDistance[receiver];
            double joinDistance = selected.get(receiver) ? sinceJunction[receiver] : Double.POSITIVE_INFINITY;
            if (inflows[receiver] > 1) joinDistance = 0;
            if (downstream == null) {
                Outlet outlet = this.outlet(here, there, width);
                outlets.add(outlet);
                downstream = new Station(outlet.shore, width, outlet.level);
                receivers.add(downstream);
                distance = outlet.level == SEA ? 0 : Double.POSITIVE_INFINITY;
            }
            Point start = downstream.point;
            double span = start.distance(here);
            int steps = Math.max(1, (int) Math.ceil(span / 14));
            double nx = (here.z - start.z) / span, nz = (start.x - here.x) / span;
            double bend = selected.get(receiver) ? this.valleyBend(start.towards(here, .5), span, nx, nz) : 0;
            double startWidth = downstream.width;
            for (int k = 1; k <= steps; k++) {
                double t = k / (double) steps;
                Point p = start.towards(here, t);
                double offset = 4 * t * (1 - t) * bend;
                p = new Point(p.x + nx * offset, p.z + nz * offset);
                double section = downstream.point.distance(p);
                double w = startWidth + (width - startWidth) * t;
                boolean levelWater = source && (1 - t) * span < 26 || joinDistance < 3 * startWidth;
                Station upstream = new Station(p, w, 0);
                segments.add(new Segment(downstream, upstream, section, distance, levelWater));
                downstream = upstream;
                distance += section;
                joinDistance += section;
            }
            stations[cell] = downstream;
            seaDistance[cell] = distance;
            sinceJunction[cell] = joinDistance;
            if (source) springs.add(downstream);
        }
        return new Network(this.roundChannels(segments, springs, receivers), List.copyOf(springs), List.copyOf(outlets), List.copyOf(receivers));
    }

    private List<Segment> roundChannels(List<Segment> segments, List<Station> springs, List<Station> mouths) {
        Map<Station, Station> upstream = new IdentityHashMap<>();
        for (Segment edge : segments) {
            if (upstream.containsKey(edge.low)) upstream.put(edge.low, null);
            else upstream.put(edge.low, edge.high);
        }
        for (Station mouth : mouths) upstream.remove(mouth);
        for (Station spring : springs) upstream.remove(spring);

        // Ease bends over several stations before fitting levels. Junctions keep one shared point,
        // and straight approaches to a receiving body or source pool keep their original alignment.
        List<Segment> interior = segments.stream().filter(edge -> !edge.levelWater && edge.distanceFromSea >= 144 && !mouths.contains(edge.low) && upstream.get(edge.high) != null).toList();
        Point[] moved = new Point[interior.size()];
        for (int pass = 0; pass < 4; pass++) {
            for (int i = 0; i < interior.size(); i++) {
                Segment edge = interior.get(i);
                Point a = edge.low.point, b = edge.high.point, c = upstream.get(edge.high).point;
                double ab = a.distance(b), bc = b.distance(c);
                Point center = a.towards(c, ab / (ab + bc));
                Point eased = b.towards(center, .42);
                moved[i] = this.land.coast(eased.x, eased.z) > 2 ? eased : b;
            }
            for (int i = 0; i < interior.size(); i++) interior.get(i).high.point = moved[i];
        }
        return segments.stream().map(edge -> new Segment(edge.low, edge.high, edge.low.point.distance(edge.high.point),
                edge.distanceFromSea, edge.levelWater)).toList();
    }

    static void fitLevels(Network network, CultivationRealmPlan.Continent land) {
        for (Segment edge : network.segments) {
            Station low = edge.low, high = edge.high;
            double nx = (high.point.z - low.point.z) / edge.length, nz = (low.point.x - high.point.x) / edge.length;
            int cap = bankCeiling(land, high.point, high.width, nx, nz);
            // A saddle halfway between samples also caps the interpolated surface.
            int midCap = bankCeiling(land, low.point.towards(high.point, .5), high.width, nx, nz);
            high.ceiling = Math.min(cap, midCap + Math.max(0, midCap - low.ceiling));
            high.level = high.ceiling;
            low.level = Math.min(low.level, midCap);
            if (edge.distanceFromSea < 144) {
                double rise = Math.max(0, edge.distanceFromSea + edge.length - 32) * .075;
                high.level = Math.min(high.level, SEA + (int) rise);
            }
        }
        // A low headwater limits every reach below it, including its receiving trunk.
        for (Segment edge : network.segments.reversed())
            edge.low.level = Math.min(edge.low.level, edge.high.level);
        // Outlets retain the standing water level. Work back upstream for grade and spring lips.
        for (Station mouth : network.mouths) mouth.level = mouth.ceiling;
        for (Segment edge : network.segments) {
            int rise = edge.high.ceiling - edge.low.ceiling;
            int allowed = edge.levelWater ? 0 : rise >= 6 ? rise : (int) Math.ceil(edge.length * .22);
            edge.high.level = Math.clamp(edge.high.level, edge.low.level, edge.low.level + allowed);
        }
    }

    private Outlet outlet(Point here, Point there, double width) {
        Point dry = here, wet = there;
        for (int k = 0; k < 14; k++) {
            Point mid = dry.towards(wet, .5);
            if (this.land.coast(mid.x, mid.z) < 0) wet = mid;
            else dry = mid;
        }
        int level = this.land.mainland.isLake((int) Math.round(wet.x), (int) Math.round(wet.z)) ? CultivationRealmPlan.INLAND_LAKE_LEVEL : SEA;
        double span = here.distance(there);
        return new Outlet(wet, (there.x - here.x) / span, (there.z - here.z) / span, width, level);
    }

    // Interpolate coarse cells with a quadratic bend towards the local valley floor.
    private double valleyBend(Point middle, double span, double nx, double nz) {
        double bend = 0, best = Double.POSITIVE_INFINITY;
        for (int j = -2; j <= 2; j++) {
            double offset = j * span * .09;
            int x = (int) Math.round(middle.x + nx * offset), z = (int) Math.round(middle.z + nz * offset);
            double coast = this.land.coast(x, z);
            if (coast < 0) continue;
            double cost = this.land.naturalFloor(x, z, coast, this.land.domainAt(this.initial, x, z, coast)) + .022 * Math.abs(offset);
            if (cost < best) {
                best = cost;
                bend = offset;
            }
        }
        return bend;
    }

    private static int bankCeiling(CultivationRealmPlan.Continent land, Point p, double width, double nx, double nz) {
        double floor = Double.POSITIVE_INFINITY;
        for (int i = -2; i <= 2; i++) {
            double offset = Integer.signum(i) * (width + (Math.abs(i) == 2 ? 22 : 3));
            int x = (int) Math.round(p.x + offset * nx), z = (int) Math.round(p.z + offset * nz);
            double ground = land.naturalFloor(x, z);
            floor = Math.min(floor, ground);
        }
        return Math.clamp((int) Math.floor(floor) - 1, SEA, CultivationRealmPlan.MAX_RIVER_LEVEL);
    }

    record Point(double x, double z) {
        double distance(Point other) {
            return Math.hypot(this.x - other.x, this.z - other.z);
        }

        Point towards(Point other, double fraction) {
            return new Point(this.x + (other.x - this.x) * fraction, this.z + (other.z - this.z) * fraction);
        }
    }

    static final class Station {
        Point point;
        final double width;
        int ceiling;
        int level;

        Station(Point point, double width, int ceiling) {
            this.point = point;
            this.width = width;
            this.ceiling = ceiling;
            this.level = ceiling;
        }
    }

    record Segment(Station low, Station high, double length, double distanceFromSea, boolean levelWater) {
        double projection(int x, int z) {
            Point a = this.low.point, b = this.high.point;
            return Math.clamp(((x - a.x) * (b.x - a.x) + (z - a.z) * (b.z - a.z)) / (this.length * this.length), 0, 1);
        }

        double distance(int x, int z, double t) {
            Point a = this.low.point, b = this.high.point;
            return Math.hypot(x - a.x - t * (b.x - a.x), z - a.z - t * (b.z - a.z));
        }

        boolean waterfall() {
            return this.high.level - this.low.level >= 6;
        }
    }

    record Outlet(Point shore, double dx, double dz, double width, int level) {
    }

    record Network(List<Segment> segments, List<Station> springs, List<Outlet> outlets, List<Station> mouths) {
    }
}
