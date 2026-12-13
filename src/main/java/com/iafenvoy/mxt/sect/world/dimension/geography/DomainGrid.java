package com.iafenvoy.mxt.sect.world.dimension.geography;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Seeded domains expand across ridges and the planned drainage network.
 */
final class DomainGrid {
    private static final int BASE_STEP = 256, HALF = CultivationRealmPlan.MAINLAND_LIMIT / BASE_STEP + 3;
    private static final int WIDTH = HALF * 2 + 1, SIZE = WIDTH * WIDTH;
    private final int step;
    private final long centerX, centerZ;
    private final int[] seeds;
    private final double[] riverDistance;
    private final Int2ObjectMap<List<RiverDrainage.Segment>> boundaryRivers = new Int2ObjectOpenHashMap<>();
    private final CultivationRealmPlan.DomainCenter[] centers;
    private final int[] owner = new int[SIZE];
    private final double[] relief = new double[SIZE];
    private final CultivationRealmPlan.Theme[] themes;
    private final CultivationRealmPlan.Zone[] forbiddenZones;
    private final int[] @Nullable [] forbiddenBorders;

    DomainGrid(CultivationRealmPlan.Continent land, Random random) {
        this.riverDistance = null;
        this.forbiddenBorders = null;
        this.centerX = land.site.centerX();
        this.centerZ = land.site.centerZ();
        this.step = (int) Math.ceil(BASE_STEP * land.size);
        double[] coast = new double[SIZE], ridge = new double[SIZE], river = new double[SIZE];
        for (int i = 0; i < SIZE; i++) {
            coast[i] = land.coast(this.x(i), this.z(i));
            ridge[i] = land.ridge(this.x(i), this.z(i));
            river[i] = land.lowlandCorridor(this.x(i), this.z(i));
        }
        int count = land.site.domainCount();
        this.seeds = this.selectSeeds(land, random, coast, ridge, river, count);
        this.themes = this.assignThemes(this.seeds, random);
        this.forbiddenZones = new CultivationRealmPlan.Zone[count];
        if (count > 1) {
            ArrayList<CultivationRealmPlan.Zone> palette = new ArrayList<>(CultivationRealmPlan.Zone.FORBIDDEN_ZONES);
            Collections.shuffle(palette, random);
            int next = 0;
            for (int id = 0; id < count; id++)
                if (this.themes[id] == CultivationRealmPlan.Theme.FORBIDDEN)
                    this.forbiddenZones[id] = palette.get(next++ % palette.size());
        }
        this.grow(land, this.seeds, coast, ridge, river, null);
        this.centers = this.landCenters(land.site, count, coast);
        this.shapeBorders(count, coast, ridge, river);
    }

    // Reuse the same settlement-independent climate seeds. Only the second expansion owns
    // the final borders. Every accepted channel contributes real crossings to its travel costs.
    DomainGrid(CultivationRealmPlan.Continent land, DomainGrid initial, RiverDrainage.Network network) {
        this.centerX = initial.centerX;
        this.centerZ = initial.centerZ;
        this.step = initial.step;
        this.seeds = initial.seeds;
        this.themes = initial.themes;
        this.forbiddenZones = initial.forbiddenZones;
        double[] coast = new double[SIZE], ridge = new double[SIZE], riverDistance = new double[SIZE];
        this.riverDistance = riverDistance;
        Arrays.fill(riverDistance, Double.POSITIVE_INFINITY);
        for (int i = 0; i < SIZE; i++) {
            coast[i] = land.coast(this.x(i), this.z(i));
            ridge[i] = land.ridge(this.x(i), this.z(i));
        }
        double[] crossings = this.riverCrossings(network, riverDistance);
        this.grow(land, this.seeds, coast, ridge, riverDistance, crossings);
        this.centers = this.landCenters(land.site, this.seeds.length, coast);
        this.shapeBorders(this.seeds.length, coast, ridge, riverDistance);
        this.indexBoundaryRivers(network);
        this.forbiddenBorders = this.indexForbiddenBorders();
    }

    // Store the four forward grid edges. Reverse travel reads the very same entry.
    private static final int[] FORWARD = {1, WIDTH - 1, WIDTH, WIDTH + 1};

    private double[] riverCrossings(RiverDrainage.Network network, double[] riverDistance) {
        double[] barriers = new double[SIZE * 4];
        for (RiverDrainage.Segment segment : network.segments()) {
            RiverDrainage.Point a = segment.low().point;
            RiverDrainage.Point b = segment.high().point;
            int left = Math.max(1, HALF + (int) Math.floor(Math.min(a.x(), b.x()) / this.step) - 1);
            int right = Math.min(WIDTH - 2, HALF + (int) Math.ceil(Math.max(a.x(), b.x()) / this.step) + 1);
            int top = Math.max(1, HALF + (int) Math.floor(Math.min(a.z(), b.z()) / this.step) - 1);
            int bottom = Math.min(WIDTH - 2, HALF + (int) Math.ceil(Math.max(a.z(), b.z()) / this.step) + 1);
            for (int row = top; row <= bottom; row++)
                for (int col = left; col <= right; col++) {
                    int cell = row * WIDTH + col;
                    int x = this.x(cell), z = this.z(cell);
                    riverDistance[cell] = Math.min(riverDistance[cell], segment.distance(x, z, segment.projection(x, z)));
                    for (int d = 0; d < FORWARD.length; d++) {
                        int other = cell + FORWARD[d];
                        if (!crosses(a, b, x, z, this.x(other) - x, this.z(other) - z)) continue;
                        int edge = cell * 4 + d;
                        barriers[edge] = Math.max(barriers[edge], this.step * (7 + .8 * segment.low().width));
                    }
                }
        }
        return barriers;
    }

    private void indexBoundaryRivers(RiverDrainage.Network network) {
        for (RiverDrainage.Segment segment : network.segments()) {
            RiverDrainage.Point a = segment.low().point;
            RiverDrainage.Point b = segment.high().point;
            int left = HALF + (int) Math.floor(Math.min(a.x(), b.x()) / this.step) - 1;
            int right = HALF + (int) Math.floor(Math.max(a.x(), b.x()) / this.step) + 1;
            int top = HALF + (int) Math.floor(Math.min(a.z(), b.z()) / this.step) - 1;
            int bottom = HALF + (int) Math.floor(Math.max(a.z(), b.z()) / this.step) + 1;
            for (int row = top; row <= bottom; row++)
                for (int col = left; col <= right; col++) {
                    int cell = row * WIDTH + col, id = this.owner[cell];
                    if (id != this.owner[cell + 1] || id != this.owner[cell + WIDTH] || id != this.owner[cell + WIDTH + 1])
                        this.boundaryRivers.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(segment);
                }
        }
    }

    private static boolean crosses(RiverDrainage.Point a, RiverDrainage.Point b, int x, int z, int dx, int dz) {
        double rx = b.x() - a.x(), rz = b.z() - a.z(), determinant = dx * rz - dz * rx;
        if (determinant == 0) return false;
        double ax = a.x() - x, az = a.z() - z;
        double alongGrid = (ax * rz - az * rx) / determinant;
        double alongRiver = (ax * dz - az * dx) / determinant;
        return alongGrid >= 0 && alongGrid <= 1 && alongRiver >= 0 && alongRiver <= 1;
    }

    private int[] selectSeeds(CultivationRealmPlan.Continent land, Random random, double[] coast, double[] ridge, double[] river, int count) {
        int first = random.nextInt(SIZE);
        int[] candidates = new int[SIZE];
        int available = 0;
        for (int offset = 0; offset < SIZE; offset++) {
            int i = (first + offset) % SIZE;
            if (coast[i] >= 1400 * land.size && Math.abs(river[i]) >= 350 * land.size && ridge[i] <= 55)
                candidates[available++] = i;
        }
        if (available < count) {
            available = 0;
            for (int offset = 0; offset < SIZE; offset++) {
                int i = (first + offset) % SIZE;
                if (coast[i] >= 0) candidates[available++] = i;
            }
        }
        int[] seeds = new int[count];
        int[] separation = new int[available];
        Arrays.fill(separation, Integer.MAX_VALUE);
        for (int n = 0; n < count; n++) {
            int best = 0;
            for (int i = 1; i < available; i++)
                if (separation[i] > separation[best]) best = i;
            int seed = candidates[best];
            seeds[n] = seed;
            for (int i = 0; i < available; i++) {
                int cell = candidates[i];
                int dx = cell % WIDTH - seed % WIDTH, dz = cell / WIDTH - seed / WIDTH;
                separation[i] = Math.min(separation[i], dx * dx + dz * dz);
            }
        }
        return seeds;
    }

    // Snap each dry-land centroid onto its own land. A crescent domain can wrap around a bay or another domain.
    private CultivationRealmPlan.DomainCenter[] landCenters(CultivationRealmPlan.Site site, int count, double[] coast) {
        double[] cx = new double[count], cz = new double[count];
        int[] cells = new int[count];
        for (int i = 0; i < SIZE; i++) {
            int id = this.owner[i];
            if (id < 0 || coast[i] < 0) continue;
            cx[id] += this.x(i);
            cz[id] += this.z(i);
            cells[id]++;
        }
        for (int id = 0; id < count; id++) {
            cx[id] /= cells[id];
            cz[id] /= cells[id];
        }
        int[] nearest = new int[count];
        double[] distance = new double[count];
        Arrays.fill(distance, Double.POSITIVE_INFINITY);
        for (int i = 0; i < SIZE; i++) {
            int id = this.owner[i];
            if (id < 0 || coast[i] < 0) continue;
            double dx = this.x(i) - cx[id], dz = this.z(i) - cz[id], squared = dx * dx + dz * dz;
            if (squared < distance[id]) {
                distance[id] = squared;
                nearest[id] = i;
            }
        }
        CultivationRealmPlan.DomainCenter[] result = new CultivationRealmPlan.DomainCenter[count];
        for (int id = 0; id < count; id++)
            result[id] = new CultivationRealmPlan.DomainCenter(site.centerX() + this.x(nearest[id]), site.centerZ() + this.z(nearest[id]), this.step * Math.sqrt(cells[id] / Math.PI));
        return result;
    }

    CultivationRealmPlan.DomainCenter center(int id) {
        return this.centers[id];
    }

    List<CultivationRealmPlan.Theme> themes() {
        return List.of(this.themes);
    }

    CultivationRealmPlan.Zone forbiddenZone(int id) {
        return this.forbiddenZones[id];
    }

    private CultivationRealmPlan.Theme[] assignThemes(int[] seeds, Random random) {
        int count = seeds.length;
        CultivationRealmPlan.Theme[] result = new CultivationRealmPlan.Theme[count];
        Arrays.fill(result, CultivationRealmPlan.Theme.TEMPERATE);
        if (count == 1) return result;
        int firstForbidden = random.nextInt(count);
        result[firstForbidden] = CultivationRealmPlan.Theme.FORBIDDEN;
        double angle = random.nextDouble() * Math.TAU;
        double cx = Math.cos(angle), cz = Math.sin(angle);
        Integer[] order = new Integer[count - 1];
        int next = 0;
        for (int i = 0; i < count; i++) if (i != firstForbidden) order[next++] = i;
        // Reserve more small domains on larger continents. Draw without replacement before assigning climates.
        int maximum = Math.max(1, count / 8);
        int additional = maximum == 1 ? 0 : random.nextInt(Math.max(2, Math.ceilDiv(maximum, 2)), maximum + 1) - 1;
        for (int i = 0; i < additional; i++) {
            int pick = random.nextInt(i, order.length);
            Integer id = order[pick];
            order[pick] = order[i];
            order[i] = id;
            result[id] = CultivationRealmPlan.Theme.FORBIDDEN;
        }
        Arrays.sort(order, additional, order.length, Comparator.comparingDouble(i -> cx * this.x(seeds[i]) + cz * this.z(seeds[i])));
        for (int i = 0; i < count / 4; i++) {
            result[order[additional + i]] = CultivationRealmPlan.Theme.FROZEN;
            result[order[order.length - 1 - i]] = CultivationRealmPlan.Theme.DESERT;
        }
        return result;
    }

    private void grow(CultivationRealmPlan.Continent land, int[] seeds, double[] coast, double[] ridge, double[] river, double @Nullable [] crossings) {
        Arrays.fill(this.owner, -1);
        double[] costs = new double[SIZE];
        Arrays.fill(costs, Double.POSITIVE_INFINITY);
        PriorityQueue<Visit> queue = new PriorityQueue<>(Comparator.comparingDouble(Visit::cost).thenComparingInt(Visit::cell));
        for (int i = 0; i < seeds.length; i++) {
            this.owner[seeds[i]] = i;
            costs[seeds[i]] = 0;
            queue.add(new Visit(seeds[i], 0));
        }
        while (!queue.isEmpty()) {
            Visit next = queue.remove();
            int a = next.cell;
            if (next.cost != costs[a]) continue;
            for (int d = 0; d < 8; d++) {
                int edge = d % 4;
                int offset = d < 4 ? FORWARD[edge] : -FORWARD[edge];
                int b = a + offset;
                // The shore mask has a full cell of padding within the grid.
                if (b < 0 || b >= SIZE || coast[b] < -2 * this.step) continue;
                double crossing;
                if (crossings != null) crossing = crossings[4 * Math.min(a, b) + edge];
                else
                    crossing = Math.signum(river[a]) != Math.signum(river[b]) && Math.abs(river[a]) + Math.abs(river[b]) < 2 * this.step ? 1800 : 0;
                double distance = offset == 1 || offset == -1 || Math.abs(offset) == WIDTH ? this.step : this.step * Math.sqrt(2);
                double crest = land.mountains.crossedCrest(this.x(a), this.z(a), this.x(b), this.z(b));
                double pass = this.step * 11 * CultivationRealmPlan.smooth((crest - 35) / 85);
                double travel = distance * (1 + (ridge[a] + ridge[b]) / 130) + 7 * Math.abs(ridge[a] - ridge[b])
                        + pass + crossing + Math.max(0, -coast[b]) * 3;
                double cost = next.cost + travel * this.themes[this.owner[a]].travelCost;
                if (cost >= costs[b]) continue;
                costs[b] = cost;
                this.owner[b] = this.owner[a];
                queue.add(new Visit(b, cost));
            }
        }
    }

    private void shapeBorders(int count, double[] coast, double[] ridge, double[] river) {
        int[] passes = new int[count * count];
        Arrays.fill(passes, -1);
        double[] scores = new double[passes.length];
        Arrays.fill(scores, Double.POSITIVE_INFINITY);
        for (int i = 0; i < SIZE - WIDTH; i++) {
            if (this.owner[i] < 0) continue;
            for (int j = 0; j < 2; j++) {
                int b = i + (j == 0 ? 1 : WIDTH);
                if (this.owner[b] < 0 || this.owner[i] == this.owner[b]) continue;
                int pair = Math.min(this.owner[i], this.owner[b]) * count + Math.max(this.owner[i], this.owner[b]);
                double score = ridge[i] + Math.max(0, 200 - coast[i]);
                if (score < scores[pair]) {
                    scores[pair] = score;
                    passes[pair] = i;
                }
                // Natural barriers already carry the boundary. Add low spurs only in open country.
                double riverClearance = this.riverDistance == null ? Math.abs(river[i]) / 125
                        : (Math.min(river[i], river[b]) / this.step - 1) / 1.5;
                double spur = 35 * CultivationRealmPlan.smooth(riverClearance) * CultivationRealmPlan.smooth(1 - ridge[i] / 85);
                this.relief[i] = Math.max(this.relief[i], spur);
                this.relief[b] = Math.max(this.relief[b], spur);
            }
        }
        for (int pass : passes) {
            if (pass < 0) continue;
            for (int dz = -2; dz <= 2; dz++)
                for (int dx = -2; dx <= 2; dx++) {
                    int cell = pass + dz * WIDTH + dx;
                    if (cell >= 0 && cell < SIZE)
                        this.relief[cell] *= CultivationRealmPlan.smooth(Math.hypot(dx, dz) / 2.4);
                }
        }
    }

    private int[][] indexForbiddenBorders() {
        BitSet cells = new BitSet(SIZE);
        for (int i = 0; i < SIZE; i++) {
            if (!this.forbidden(this.owner[i])) continue;
            int x = i % WIDTH, z = i / WIDTH;
            for (int row = Math.max(1, z - 2); row <= Math.min(WIDTH - 3, z + 1); row++)
                for (int col = Math.max(1, x - 2); col <= Math.min(WIDTH - 3, x + 1); col++)
                    cells.set(row * WIDTH + col);
        }
        int[][] borders = new int[SIZE][];
        int[] masks = new int[this.themes.length];
        for (int cell = cells.nextSetBit(0); cell >= 0; cell = cells.nextSetBit(cell + 1)) {
            Arrays.fill(masks, 0);
            for (int z = 0; z < 4; z++)
                for (int x = 0; x < 4; x++) {
                    int id = this.owner[cell + (z - 1) * WIDTH + x - 1];
                    if (id >= 0) masks[id] |= 1 << (4 * z + x);
                }
            int count = 0;
            for (int mask : masks) if (mask != 0) count++;
            if (count < 2) continue;
            int[] votes = new int[count];
            for (int id = 0, n = 0; id < masks.length; id++)
                if (masks[id] != 0) votes[n++] = id << 16 | masks[id];
            borders[cell] = votes;
        }
        return borders;
    }

    private boolean forbidden(int id) {
        return id >= 0 && this.themes[id] == CultivationRealmPlan.Theme.FORBIDDEN;
    }

    private int x(int cell) {
        return (cell % WIDTH - HALF) * this.step;
    }

    private int z(int cell) {
        return (cell / WIDTH - HALF) * this.step;
    }

    double distanceToChannel(int x, int z) {
        if (this.riverDistance == null) return Double.POSITIVE_INFINITY;
        int cell = (Math.floorDiv(z, this.step) + HALF) * WIDTH + Math.floorDiv(x, this.step) + HALF;
        return Math.min(Math.min(this.riverDistance[cell], this.riverDistance[cell + 1]),
                Math.min(this.riverDistance[cell + WIDTH], this.riverDistance[cell + WIDTH + 1]));
    }

    Sample sample(int x, int z, int blockX, int blockZ) {
        int cell = (Math.floorDiv(z, this.step) + HALF) * WIDTH + Math.floorDiv(x, this.step) + HALF;
        double u = Math.floorMod(x, this.step) / (double) this.step, v = Math.floorMod(z, this.step) / (double) this.step;
        double tx = CultivationRealmPlan.smooth(u), tz = CultivationRealmPlan.smooth(v);
        // Barycentric voting gives a single shared border to the overview, biome and surface even inside a grid cell.
        int a = cell, b = tx >= tz ? cell + 1 : cell + WIDTH, c = cell + WIDTH + 1;
        double wa = 1 - Math.max(tx, tz), wb = Math.abs(tx - tz), wc = Math.min(tx, tz);
        double relief = this.relief[a] * wa + this.relief[b] * wb + this.relief[c] * wc;
        int oa = this.owner[a], ob = this.owner[b], oc = this.owner[c];
        double desert = this.themeWeight(CultivationRealmPlan.Theme.DESERT, oa, wa, ob, wb, oc, wc);
        double frost = this.themeWeight(CultivationRealmPlan.Theme.FROZEN, oa, wa, ob, wb, oc, wc);
        // When the two banks have competing owners, vote using the corners on this bank.
        // Interior domains still span ordinary waterways when both sides have the same owner.
        List<RiverDrainage.Segment> nearby = this.boundaryRivers.get(cell);
        // Retain the original owners at grid nodes, including one-node domains.
        double rounding = .85;
        if (nearby != null && (oa != ob || oa != oc)) {
            RiverDrainage.Segment closest = null;
            double nearest = this.step * .85;
            for (RiverDrainage.Segment segment : nearby) {
                double t = segment.projection(blockX, blockZ);
                double d = segment.distance(blockX, blockZ, t);
                if (d < nearest) {
                    nearest = d;
                    closest = segment;
                }
            }
            if (closest != null) {
                RiverDrainage.Point start = closest.low().point;
                RiverDrainage.Point end = closest.high().point;
                // Evaluate the bank side in unwarped block space. The corner IDs still belong
                // to the same coarse grid used for both the atlas and the terrain sampler.
                double nx = start.z() - end.z(), nz = end.x() - start.x();
                double side = (blockX - start.x()) * nx + (blockZ - start.z()) * nz;
                double across = CultivationRealmPlan.smooth(nearest / (.85 * this.step));
                rounding *= across;
                if (side * ((this.x(a) - start.x()) * nx + (this.z(a) - start.z()) * nz) < 0) wa *= across;
                if (side * ((this.x(b) - start.x()) * nx + (this.z(b) - start.z()) * nz) < 0) wb *= across;
                if (side * ((this.x(c) - start.x()) * nx + (this.z(c) - start.z()) * nz) < 0) wc *= across;
            }
        }
        int id = dominant(oa, wa, ob, wb, oc, wc);
        int[] votes = this.forbiddenBorders == null ? null : this.forbiddenBorders[cell];
        if (votes != null && rounding > 0 && id >= 0) {
            int rounded = roundedOwner(votes, u, v, rounding, oa, wa, ob, wb, oc, wc);
            if (this.forbidden(id) || this.forbidden(rounded)) id = rounded;
        }
        // A coastal outcrop separated from the mainland can fall outside every flooded grid triangle.
        if (id < 0) {
            long best = Long.MAX_VALUE;
            for (int i = 0; i < this.centers.length; i++) {
                long dx = this.centers[i].x() - this.centerX - x, dz = this.centers[i].z() - this.centerZ - z;
                long distance = dx * dx + dz * dz;
                if (distance < best) {
                    best = distance;
                    id = i;
                }
            }
        }
        return new Sample(id, this.themes[id], relief, desert, frost);
    }

    // A cubic B-spline convolves each domain's occupancy over the surrounding 4x4 nodes.
    // Store one 16-bit mask per competing owner so the common interior needs no extra sampling.
    private static int roundedOwner(int[] votes, double u, double v, double rounding,
                                    int a, double wa, int b, double wb, int c, double wc) {
        double[] x = cubicWeights(u), z = cubicWeights(v);
        double best = -1;
        int result = -1;
        for (int vote : votes) {
            int id = vote >>> 16;
            int nodes = vote & 0xffff;
            double score = 0;
            while (nodes != 0) {
                int node = Integer.numberOfTrailingZeros(nodes);
                score += x[node & 3] * z[node >>> 2];
                nodes &= nodes - 1;
            }
            double bank = (a == id ? wa : 0) + (b == id ? wb : 0) + (c == id ? wc : 0);
            score = bank + (score - bank) * rounding;
            if (score > best) {
                best = score;
                result = id;
            }
        }
        return result;
    }

    private static double[] cubicWeights(double t) {
        double other = 1 - t;
        double end = other * other * other / 6, start = t * t * t / 6;
        double next = (4 - 6 * other * other) / 6 + 3 * end;
        return new double[]{end, 1 - end - next - start, next, start};
    }

    private static int dominant(int a, double wa, int b, double wb, int c, double wc) {
        if (a == b) {
            wa += wb;
            wb = 0;
        }
        if (a == c) {
            wa += wc;
            wc = 0;
        } else if (b == c) {
            wb += wc;
            wc = 0;
        }
        if (a < 0) wa = -1;
        if (b < 0) wb = -1;
        if (c < 0) wc = -1;
        return wa >= wb && wa >= wc ? a : wb >= wc ? b : c;
    }

    private double themeWeight(CultivationRealmPlan.Theme theme, int a, double wa, int b, double wb, int c, double wc) {
        return (a >= 0 && this.themes[a] == theme ? wa : 0)
                + (b >= 0 && this.themes[b] == theme ? wb : 0)
                + (c >= 0 && this.themes[c] == theme ? wc : 0);
    }

    private record Visit(int cell, double cost) {
    }

    record Sample(int id, CultivationRealmPlan.Theme theme, double relief, double desertWeight, double frostWeight) {
    }
}
