package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;

import java.util.*;

/** Phase 1: peak morphology and network accessibility are evaluated together. */
public final class MountainPeaks {
    public static final float MAX_SLOPE = 3.0f;
    public static final double MIN_RESIDUAL = .25;
    private static final int SHORTLIST = 30;
    private static final int MIN_GAP = 54;
    public static final int MIN_FLANKS = 4, MIN_FLANK_DROP = 8;
    private static final int MIN_RADIUS = 12;
    private static final double W_CONNECT = .0045;

    private MountainPeaks() {}

    public record Peak(BlockPos pos, int summit, int radius, float slope, double form, int shapeCost,
                       double residual, int flanks, int flankDrop) {
        double merit() { return this.form * 3.2 - this.shapeCost * .00025 + this.residual * 2.1; }
    }

    public record Selection(List<Peak> candidates, List<Peak> peaks, Peak main, int mainRadius,
                            long peakBudget, long facilityBudget, long roadBudget, double initialScore,
                            double objective, Map<Peak, Double> connectionCost, boolean plains) {}

    public static Optional<Selection> select(TerrainView view, BlockPos root, int reach, double scale, int wanted, long seed) {
        return select(view, root, reach, scale, wanted, seed, Set.of(), new HashMap<>());
    }

    static Optional<Selection> select(TerrainView view, BlockPos root, int reach, double scale, int wanted, long seed,
                                      Set<BlockPos> unbuildable, Map<Pair, Double> estimates) {
        if (wanted < 1) throw new IllegalArgumentException("No peaks requested");
        int nearby = Math.min(reach, (int) Math.round(280 * Math.sqrt(scale)));
        List<Peak> candidates = candidates(view, root, Math.min(reach, nearby + 28), scale).stream()
                .filter(p -> !unbuildable.contains(p.pos.atY(0)) && planarDistance(p.pos, root) <= nearby).toList();
        var distinct = new ArrayList<Peak>();
        int minimum = Math.min(3, wanted);
        for (Peak candidate : candidates) {
            if (distinct.stream().allMatch(p -> compatible(candidate, p))) distinct.add(candidate);
            if (distinct.size() == minimum) break;
        }
        boolean plains = distinct.size() < minimum;
        if (plains) {
            var centers = plains(view, root, nearby, wanted, seed, unbuildable);
            if (centers.size() > distinct.size()) candidates = centers;
            else plains = false;
        }
        if (candidates.isEmpty()) return Optional.empty();
        var pool = candidates.stream().sorted(Comparator.comparingDouble((Peak peak) -> rank(peak, root)).reversed()).toList();
        var shortlist = new ArrayList<Peak>();
        for (Peak p : pool) {
            if (shortlist.stream().anyMatch(q -> planarDistance(p.pos, q.pos) < 25)) continue;
            shortlist.add(p);
            if (shortlist.size() == SHORTLIST) break;
        }
        var best = new ArrayList<Peak>();
        for (Peak p : shortlist) {
            if (best.stream().noneMatch(q -> !compatible(p, q))) best.add(p);
            if (best.size() == wanted) break;
        }
        int count = best.size();
        double initial = objective(view, root, count, best, estimates), score = initial;
        var current = new ArrayList<>(best);
        double currentScore = initial;
        Random random = new Random(seed ^ 0x0ac3181b929d1c6fL);
        for (int i = 0; i < 680; i++) {
            int index = random.nextInt(count);
            Peak next = shortlist.get(random.nextInt(shortlist.size()));
            Peak old = current.get(index);
            if (old == next || current.stream().anyMatch(p -> p != old && !compatible(p, next))) continue;
            current.set(index, next);
            double proposed = objective(view, root, count, current, estimates);
            if (proposed > score) {
                best = new ArrayList<>(current);
                score = proposed;
            }
            double cooling = .45 * (1 - i / 680.0) + .01;
            if (proposed >= currentScore || random.nextDouble() < Math.exp((proposed - currentScore) / cooling)) currentScore = proposed;
            else current.set(index, old);
        }
        var group = List.copyOf(best);
        Peak main = group.stream().max(Comparator.comparingDouble((Peak p) -> p.merit() + (p.radius - 18) * .25
                - .00032 * p.shapeCost - group.stream().filter(q -> q != p)
                .mapToDouble(q -> connection(view, p, q, estimates)).average().orElse(0) * .006)).orElseThrow();
        int mainRadius = (int) Math.ceil(main.radius * 1.3);
        long peakBudget = 0;
        var costs = new LinkedHashMap<Peak, Double>();
        for (Peak p : best) {
            // Include the stepped apron and construction clearance. This allocation is never increased downstream.
            int r = p == main ? mainRadius : p.radius;
            int y = p == main ? hallLevel(view, p, r) : p.pos.getY();
            peakBudget += 2L * shapeCost(view, p.pos.getX(), p.pos.getZ(), y, (int) Math.ceil(r * 1.2)) + (long) r * r * 4;
            costs.put(p, best.stream().filter(q -> q != p).mapToDouble(q -> connection(view, p, q, estimates)).sum());
        }
        return Optional.of(new Selection(List.copyOf(candidates), List.copyOf(best), main, mainRadius,
                peakBudget + 9_000L + count * 16_000L, 13_000L + count * 3_300L, 18_000L + count * 15_000L,
                initial, score, Collections.unmodifiableMap(costs), plains));
    }

    // Seeded Poisson disk by dart throwing. Score dry, broad plots using the same
    // coarse survey as the summit solver; no heightmap or chunk generation here.
    private static List<Peak> plains(TerrainView view, BlockPos root, int reach, int wanted, long seed, Set<BlockPos> excluded) {
        var random = new Random(seed ^ 0x7a293bb40fa90d13L);
        var plots = new ArrayList<Peak>();
        int gap = 88;
        for (int i = 0; i < 1200 && plots.size() < Math.min(SHORTLIST, wanted * 4); i++) {
            int dx = random.nextInt(-reach, reach + 1), dz = random.nextInt(-reach, reach + 1);
            if (dx * dx + dz * dz > reach * reach) continue;
            int x = root.getX() + dx, z = root.getZ() + dz;
            if (!view.contains(x - 26, z - 26) || !view.contains(x + 26, z + 26)) continue;
            var point = new BlockPos(x, 0, z);
            if (excluded.contains(point) || plots.stream().anyMatch(p -> planarDistance(point, p.pos) < gap)) continue;
            int y = median(view, x, z, 16), relief = 0;
            for (int a = -16; a <= 16; a += 8) for (int b = -16; b <= 16; b += 8) {
                int ground = view.sample(x + a, z + b);
                if (view.fluid(x + a, z + b) >= ground) relief = 99;
                relief = Math.max(relief, Math.abs(y - ground));
            }
            if (relief > 5) continue;
            float slope = view.slope(view.cellX(x), view.cellZ(z));
            plots.add(new Peak(point.atY(y), y, 19, slope, 1 - relief / 10.0,
                    shapeCost(view, x, z, y, 19), 0, 0, 0));
        }
        return List.copyOf(plots);
    }

    public static List<Peak> candidates(TerrainView view, BlockPos root, int reach, double scale) {
        var found = new ArrayList<Peak>();
        int small = Math.clamp((int) Math.round(MIN_RADIUS * Math.sqrt(scale)), MIN_RADIUS, 16);
        for (int z = 2; z < view.sizeZ() - 2; z++) for (int x = 2; x < view.sizeX() - 2; x++) {
            int wx = view.x(x), wz = view.z(z), h = view.height(x, z);
            if (Math.abs(wx - root.getX()) > reach - 28 || Math.abs(wz - root.getZ()) > reach - 28
                    || !view.contains(wx - 44, wz - 44) || !view.contains(wx + 44, wz + 44)
                    || h >= view.maxY() - 18 || h < view.minY() + 30 || view.clearable(x, z)
                    || view.water(x, z) > h || !maximum(view, x, z, h)) continue;
            float slope = 0, erosion = 0;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                slope += view.slope(x + dx, z + dz) / 9;
                erosion += view.erosion(x + dx, z + dz) / 9;
            }
            if (slope > Math.min(MAX_SLOPE, 1.75f)) continue;
            int r = Math.max(small, gentleReach(view, x, z));
            int[] flanks = flanks(view, wx, wz);
            if (h - flanks[MIN_FLANKS - 1] < MIN_FLANK_DROP + 1) continue;
            int median = median(view, wx, wz, r);
            Peak best = null;
            for (int y = Math.min(h - 1, median + 1); y >= Math.max(h - 12, median - 5); y--) {
                int fall = y - flanks[MIN_FLANKS - 1];
                if (fall < MIN_FLANK_DROP) continue;
                int ring = (int) (r * 1.5), total = 0, left = 0;
                for (int dz = -ring; dz <= ring; dz++) for (int dx = -ring; dx <= ring; dx++) {
                    int square = dx * dx + dz * dz;
                    if (square > ring * ring) continue;
                    int volume = Math.max(0, view.sample(wx + dx, wz + dz) - y);
                    total += volume;
                    if (square > r * r) left += volume;
                }
                if (total == 0 || left < 20 || left < total * MIN_RESIDUAL) continue;
                int shape = shapeCost(view, wx, wz, y, r);
                if (shape > r * r * 28) continue;
                double altitude = (double) (h - view.minY()) / (view.maxY() - view.minY());
                double form = altitude + .40 * (1 - slope / MAX_SLOPE) - .18 * erosion
                        + Math.min(fall, 32) * .015 + Math.min(h - flanks[5], 36) * .006;
                int descending = 0;
                for (int flank : flanks) if (y - flank >= MIN_FLANK_DROP) descending++;
                Peak peak = new Peak(new BlockPos(wx, y, wz), h, r, slope, form, shape, (double) left / total, descending, fall);
                if (best == null || peak.merit() > best.merit()) best = peak;
            }
            if (best != null) found.add(best);
        }
        return found;
    }

    // The fourth-lowest flank is a terrain visibility test, not just another local maximum.
    // A broad ridge with a small summit bump does not pass if its neighbors stay at roof height.
    private static int[] flanks(TerrainView view, int x, int z) {
        int[] heights = new int[8];
        for (int i = 0; i < heights.length; i++) {
            double angle = Math.PI * i / 4;
            int shoulder = view.sample(x + (int) Math.round(Math.cos(angle) * 32), z + (int) Math.round(Math.sin(angle) * 32));
            int apron = view.sample(x + (int) Math.round(Math.cos(angle) * 44), z + (int) Math.round(Math.sin(angle) * 44));
            heights[i] = (shoulder + apron) / 2;
        }
        Arrays.sort(heights);
        return heights;
    }

    static int hallLevel(TerrainView view, Peak peak, int radius) {
        return Math.max(peak.pos.getY(), median(view, peak.pos.getX(), peak.pos.getZ(), radius));
    }

    private static int gentleReach(TerrainView view, int x, int z) {
        // BFS of the connected gentle summit patch, measured in the same four-block grid.
        final int radius = 5, diameter = 2 * radius + 1;
        boolean[] seen = new boolean[diameter * diameter];
        int[] queue = new int[seen.length];
        int center = radius + radius * diameter;
        queue[0] = center;
        seen[center] = true;
        int tail = 1;
        for (int head = 0; head < tail; head++) {
            int q = queue[head], qx = q % diameter, qz = q / diameter;
            for (int d = 0; d < 4; d++) {
                int dx = qx + (d == 0 ? -1 : d == 1 ? 1 : 0), dz = qz + (d == 2 ? -1 : d == 3 ? 1 : 0);
                int i = dx + dz * diameter;
                if (dx < 0 || dx >= diameter || dz < 0 || dz >= diameter || seen[i]) continue;
                if (view.slope(x + dx - radius, z + dz - radius) > 1.6) continue;
                seen[i] = true;
                queue[tail++] = i;
            }
        }
        return Math.min(22, (int) Math.round(Math.sqrt(tail / Math.PI) * TerrainView.CELL));
    }

    private static boolean maximum(TerrainView view, int x, int z, int y) {
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
            int other = view.height(x + dx, z + dz);
            if (other > y || other == y && (dz < 0 || dz == 0 && dx < 0)) return false;
        }
        return true;
    }

    static int median(TerrainView view, int x, int z, int radius) {
        int[] values = new int[(2 * radius + 1) * (2 * radius + 1)];
        int count = 0;
        for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++)
            if (dx * dx + dz * dz <= radius * radius) values[count++] = view.sample(x + dx, z + dz);
        Arrays.sort(values, 0, count);
        return values[count / 2];
    }

    static int shapeCost(TerrainView view, int x, int z, int y, int radius) {
        int amount = 0;
        for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++)
            if (dx * dx + dz * dz <= radius * radius) amount += Math.abs(y - view.sample(x + dx, z + dz));
        return amount;
    }

    private static boolean compatible(Peak a, Peak b) {
        return planarDistance(a.pos, b.pos) >= Math.max(MIN_GAP, 1.6 * (a.radius + b.radius));
    }

    private static double rank(Peak peak, BlockPos root) {
        return peak.merit() - planarDistance(peak.pos, root) * .004;
    }

    private static double objective(TerrainView view, BlockPos root, int count, List<Peak> set, Map<Pair, Double> estimates) {
        double result = 0;
        for (int i = 0; i < set.size(); i++) {
            result += rank(set.get(i), root);
            for (int j = 0; j < i; j++) result -= W_CONNECT * connection(view, set.get(i), set.get(j), estimates) / Math.max(1, count - 1);
        }
        return result;
    }

    record Pair(BlockPos a, BlockPos b) {}

    private static double connection(TerrainView view, Peak a, Peak b, Map<Pair, Double> estimates) {
        return estimates.computeIfAbsent(a.pos.compareTo(b.pos) < 0 ? new Pair(a.pos, b.pos) : new Pair(b.pos, a.pos),
                pair -> coarse(view, pair.a, pair.b, false).cost);
    }

    public record Coarse(List<BlockPos> points, double cost) {}
    private record Search(int index, double cost, double priority) {}

    static Coarse coarse(TerrainView view, BlockPos a, BlockPos b, boolean trace) {
        int ax = view.cellX(a.getX()), az = view.cellZ(a.getZ()), bx = view.cellX(b.getX()), bz = view.cellZ(b.getZ());
        int margin = Math.clamp((int) (planarDistance(a, b) / 20), 6, 22);
        int x0 = Math.max(0, Math.min(ax, bx) - margin), z0 = Math.max(0, Math.min(az, bz) - margin);
        int w = Math.min(view.sizeX() - 1, Math.max(ax, bx) + margin) - x0 + 1;
        int h = Math.min(view.sizeZ() - 1, Math.max(az, bz) + margin) - z0 + 1;
        int start = ax - x0 + (az - z0) * w, end = bx - x0 + (bz - z0) * w;
        double[] costs = new double[w * h];
        Arrays.fill(costs, Double.POSITIVE_INFINITY);
        int[] parents = trace ? new int[w * h] : null;
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Search::priority).thenComparingInt(Search::index));
        costs[start] = 0;
        queue.add(new Search(start, 0, 0));
        while (!queue.isEmpty()) {
            Search at = queue.remove();
            if (at.cost != costs[at.index]) continue;
            if (at.index == end) {
                if (!trace) return new Coarse(List.of(), at.cost);
                var path = new ArrayList<BlockPos>();
                for (int j = end; ; j = parents[j]) {
                    int x = x0 + j % w, z = z0 + j / w;
                    path.add(new BlockPos(view.x(x), view.height(x, z), view.z(z)));
                    if (j == start) break;
                }
                return new Coarse(List.copyOf(path.reversed()), at.cost);
            }
            int x = at.index % w, z = at.index / w, y = view.height(x + x0, z + z0);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, nz = z + dz;
                if ((dx == 0 && dz == 0) || nx < 0 || nx >= w || nz < 0 || nz >= h) continue;
                int i = nx + nz * w, ix = nx + x0, iz = nz + z0;
                int ny = view.height(ix, iz), delta = Math.abs(y - ny);
                double step = TerrainView.CELL * (dx == 0 || dz == 0 ? 1 : Math.sqrt(2)) + 1.35 * delta + Math.max(0, delta - 5) * 2;
                if (view.water(ix, iz) > ny) step += 16;
                double next = at.cost + step;
                if (next >= costs[i]) continue;
                costs[i] = next;
                if (parents != null) parents[i] = at.index;
                int rx = Math.abs(bx - ix), rz = Math.abs(bz - iz);
                // The eight-neighbor grid pays at least octile distance plus the net climb.
                // Preserve the original tie order for traced guides used by later routing.
                double lower = trace ? Math.sqrt(rx * rx + rz * rz) * TerrainView.CELL
                        : (Math.max(rx, rz) + (Math.sqrt(2) - 1) * Math.min(rx, rz)) * TerrainView.CELL
                        + 1.35 * Math.abs(ny - view.height(bx, bz));
                queue.add(new Search(i, next, next + lower));
            }
        }
        throw new IllegalStateException("Connected coarse grid exhausted");
    }

    static double planarDistance(BlockPos a, BlockPos b) {
        return Math.hypot((double) a.getX() - b.getX(), (double) a.getZ() - b.getZ());
    }
}
