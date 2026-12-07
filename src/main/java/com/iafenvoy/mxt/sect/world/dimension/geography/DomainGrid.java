package com.iafenvoy.mxt.sect.world.dimension.geography;

import java.util.*;

/**
 * All domains, including smaller forbidden lands, grow together over the same ridges and river.
 */
final class DomainGrid {
    private static final int BASE_STEP = 256, HALF = CultivationRealmPlan.MAINLAND_LIMIT / BASE_STEP + 3;
    private static final int WIDTH = HALF * 2 + 1, SIZE = WIDTH * WIDTH;
    private final int step;
    private final long centerX, centerZ;
    private final CultivationRealmPlan.DomainCenter[] centers;
    private final int[] owner = new int[SIZE];
    private final double[] relief = new double[SIZE];
    private final CultivationRealmPlan.Theme[] themes;
    private final CultivationRealmPlan.Zone[] forbiddenZones;

    DomainGrid(CultivationRealmPlan.Continent land, Random random) {
        this.centerX = land.site.centerX();
        this.centerZ = land.site.centerZ();
        this.step = (int) Math.ceil(BASE_STEP * land.size);
        double[] coast = new double[SIZE], ridge = new double[SIZE], river = new double[SIZE];
        for (int i = 0; i < SIZE; i++) {
            coast[i] = land.coast(this.x(i), this.z(i));
            ridge[i] = land.ridge(this.x(i), this.z(i));
            river[i] = land.river(this.x(i), this.z(i));
        }
        int count = land.site.domainCount();
        int[] seeds = this.selectSeeds(land, random, coast, ridge, river, count);
        this.themes = this.assignThemes(seeds, random);
        this.forbiddenZones = new CultivationRealmPlan.Zone[count];
        if (count > 1) {
            ArrayList<CultivationRealmPlan.Zone> palette = new ArrayList<>(CultivationRealmPlan.Zone.FORBIDDEN_ZONES);
            Collections.shuffle(palette, random);
            int next = 0;
            for (int id = 0; id < count; id++)
                if (this.themes[id] == CultivationRealmPlan.Theme.FORBIDDEN)
                    this.forbiddenZones[id] = palette.get(next++ % palette.size());
        }
        this.grow(seeds, coast, ridge, river);
        this.centers = this.landCenters(land.site, count, coast);
        this.shapeBorders(count, coast, ridge, river);
    }

    private int[] selectSeeds(CultivationRealmPlan.Continent land, Random random, double[] coast,
                              double[] ridge, double[] river, int count) {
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
        for (int id = 0; id < count; id++) {
            result[id] = new CultivationRealmPlan.DomainCenter(site.centerX() + this.x(nearest[id]), site.centerZ() + this.z(nearest[id]),
                    this.step * Math.sqrt(cells[id] / Math.PI));
        }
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

    private record Visit(int cell, double cost) {
    }

    private void grow(int[] seeds, double[] coast, double[] ridge, double[] river) {
        Arrays.fill(this.owner, -1);
        double[] costs = new double[SIZE];
        Arrays.fill(costs, Double.POSITIVE_INFINITY);
        PriorityQueue<Visit> queue = new PriorityQueue<>(Comparator.comparingDouble(Visit::cost).thenComparingInt(Visit::cell));
        for (int i = 0; i < seeds.length; i++) {
            this.owner[seeds[i]] = i;
            costs[seeds[i]] = 0;
            queue.add(new Visit(seeds[i], 0));
        }
        int[] steps = {-WIDTH, -1, 1, WIDTH, -WIDTH - 1, -WIDTH + 1, WIDTH - 1, WIDTH + 1};
        while (!queue.isEmpty()) {
            Visit next = queue.remove();
            int a = next.cell;
            if (next.cost != costs[a]) continue;
            for (int offset : steps) {
                int b = a + offset;
                // The shore mask has a full cell of padding within the grid.
                if (b < 0 || b >= SIZE || coast[b] < -2 * this.step) continue;
                boolean crossesChannel = Math.signum(river[a]) != Math.signum(river[b]) && Math.abs(river[a]) + Math.abs(river[b]) < 2 * this.step;
                double distance = offset == 1 || offset == -1 || Math.abs(offset) == WIDTH ? this.step : this.step * Math.sqrt(2);
                double travel = distance * (1 + ridge[b] / 110) + 4 * Math.abs(ridge[a] - ridge[b])
                        + (crossesChannel ? 1800 : 0) + Math.max(0, -coast[b]) * 3;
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
                double spur = 35 * CultivationRealmPlan.smooth(Math.abs(river[i]) / 125) * CultivationRealmPlan.smooth(1 - ridge[i] / 85);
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

    private int x(int cell) {
        return (cell % WIDTH - HALF) * this.step;
    }

    private int z(int cell) {
        return (cell / WIDTH - HALF) * this.step;
    }

    record Sample(int id, CultivationRealmPlan.Theme theme, double relief, double desertWeight) {
    }

    Sample sample(int x, int z) {
        int cell = (Math.floorDiv(z, this.step) + HALF) * WIDTH + Math.floorDiv(x, this.step) + HALF;
        double tx = CultivationRealmPlan.smooth(Math.floorMod(x, this.step) / (double) this.step);
        double tz = CultivationRealmPlan.smooth(Math.floorMod(z, this.step) / (double) this.step);
        // Barycentric voting gives a single shared border to the overview, biome and surface even inside a grid cell.
        int a = cell, b = tx >= tz ? cell + 1 : cell + WIDTH, c = cell + WIDTH + 1;
        double wa = 1 - Math.max(tx, tz), wb = Math.abs(tx - tz), wc = Math.min(tx, tz);
        int oa = this.owner[a], ob = this.owner[b], oc = this.owner[c];
        int id = dominant(oa, wa, ob, wb, oc, wc);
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
        double desert = this.desertWeight(oa, wa) + this.desertWeight(ob, wb) + this.desertWeight(oc, wc);
        return new Sample(id, this.themes[id], this.relief[a] * wa + this.relief[b] * wb + this.relief[c] * wc, desert);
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

    private double desertWeight(int id, double weight) {
        return id >= 0 && this.themes[id] == CultivationRealmPlan.Theme.DESERT ? weight : 0;
    }
}
