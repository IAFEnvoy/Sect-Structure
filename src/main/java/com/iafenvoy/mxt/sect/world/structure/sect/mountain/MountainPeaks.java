package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.objects.Object2DoubleLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.core.BlockPos;

import java.util.*;

/**
 * Phase 1: building cluster suitability and network accessibility are evaluated together.
 */
public final class MountainPeaks {
    private static final int SHORTLIST = 30, MIN_GAP = 100;
    private static final double W_CONNECT = .0045;

    private MountainPeaks() {
    }

    public static Optional<Selection> select(TerrainView view, BlockPos root, int reach, double scale, int wanted, long seed) {
        return select(view, root, reach, scale, wanted, seed, Set.of(), new HashMap<>());
    }

    static Optional<Selection> select(TerrainView view, BlockPos root, int reach, double scale, int wanted, long seed, Set<BlockPos> unbuildable, Map<Pair, Double> estimates) {
        if (wanted < 1) throw new IllegalArgumentException("No peaks requested");
        int nearby = Math.min(reach, (int) Math.round(280 * Math.sqrt(scale)));
        List<Cluster> candidates = scatter(view, root, nearby, seed, unbuildable);
        if (candidates.isEmpty()) return Optional.empty();
        List<Cluster> flat = candidates.stream().filter(p -> !p.mountain).toList();
        if (flat.size() >= wanted && !view.mountainSite(root.getX(), root.getZ())) candidates = flat;
        List<Cluster> pool = candidates.stream().sorted(Comparator.comparingDouble((Cluster peak) -> rank(peak, root)).reversed()).toList();
        List<Cluster> shortlist = new ArrayList<>();
        for (Cluster p : pool) {
            if (shortlist.stream().anyMatch(q -> planarDistance(p.pos, q.pos) < 25)) continue;
            shortlist.add(p);
            if (shortlist.size() == SHORTLIST) break;
        }
        List<Cluster> best = new ArrayList<>();
        for (Cluster p : shortlist) {
            if (best.stream().allMatch(q -> compatible(p, q))) best.add(p);
            if (best.size() == wanted) break;
        }
        int count = best.size();
        double initial = objective(view, root, count, best, estimates), score = initial;
        List<Cluster> current = new ArrayList<>(best);
        double currentScore = initial;
        Random random = new Random(seed ^ 0x0ac3181b929d1c6fL);
        for (int i = 0; i < 680; i++) {
            int index = random.nextInt(count);
            Cluster next = shortlist.get(random.nextInt(shortlist.size()));
            Cluster old = current.get(index);
            if (old == next || current.stream().anyMatch(p -> p != old && !compatible(p, next))) continue;
            current.set(index, next);
            double proposed = objective(view, root, count, current, estimates);
            if (proposed > score) {
                best = new ArrayList<>(current);
                score = proposed;
            }
            double cooling = .45 * (1 - i / 680.0) + .01;
            if (proposed >= currentScore || random.nextDouble() < Math.exp((proposed - currentScore) / cooling))
                currentScore = proposed;
            else current.set(index, old);
        }
        List<Cluster> group = List.copyOf(best);
        Cluster main = group.stream().max(Comparator.comparingDouble(p -> p.merit() + (p.radius - 18) * .25
                - .00032 * p.shapeCost - group.stream().filter(q -> q != p)
                .mapToDouble(q -> connection(view, p, q, estimates)).average().orElse(0) * .006)).orElseThrow();
        int mainRadius = (int) Math.ceil(main.radius * 1.3);
        long peakBudget = 0;
        Object2DoubleMap<Cluster> costs = new Object2DoubleLinkedOpenHashMap<>();
        for (Cluster p : best) {
            // Include the stepped apron and construction clearance. This allocation is never increased downstream.
            int r = p == main ? mainRadius : p.radius;
            int y = p.pos.getY();
            peakBudget += 2L * shapeCost(view, p.pos.getX(), p.pos.getZ(), y, (int) Math.ceil(r * 1.2)) + (long) r * r * 4;
            costs.put(p, best.stream().filter(q -> q != p).mapToDouble(q -> connection(view, p, q, estimates)).sum());
        }
        return Optional.of(new Selection(List.copyOf(candidates), List.copyOf(best), main, mainRadius,
                peakBudget + 9_000L + count * 16_000L, 13_000L + count * 3_300L, 18_000L + count * 15_000L,
                initial, score, Collections.unmodifiableMap(costs), best.stream().noneMatch(Cluster::mountain)));
    }

    // Bridson active list. Restart on disconnected dry patches; rejected sites never occupy a disk.
    private static List<Cluster> scatter(TerrainView view, BlockPos root, int reach, long seed, Set<BlockPos> excluded) {
        Random random = new Random(seed ^ 0x7a293bb40fa90d13L);
        ArrayList<BlockPos> active = new ArrayList<>();
        ArrayList<Cluster> plots = new ArrayList<>();
        for (int starts = 0; starts < 96 && plots.size() < SHORTLIST; ) {
            int index = active.isEmpty() ? -1 : random.nextInt(active.size());
            if (index < 0) starts++;
            BlockPos center = index < 0 ? root : active.get(index);
            boolean accepted = false;
            for (int i = 0; i < (index < 0 ? 1 : 24); i++) {
                double angle = random.nextDouble() * Math.TAU;
                double distance = index < 0 ? (starts == 1 ? 0 : reach * Math.sqrt(random.nextDouble())) : MIN_GAP * Math.sqrt(1 + 3 * random.nextDouble());
                int x = center.getX() + (int) Math.round(Math.cos(angle) * distance);
                int z = center.getZ() + (int) Math.round(Math.sin(angle) * distance);
                BlockPos point = new BlockPos(x, 0, z);
                if (planarDistance(point, root) > reach || excluded.contains(point)
                        || !view.contains(x - 30, z - 30) || !view.contains(x + 30, z + 30)
                        || plots.stream().anyMatch(p -> planarDistance(point, p.pos) < MIN_GAP)) continue;
                int span = view.mountainRelief(x, z);
                boolean mountain = span > 0;
                int ground = view.sample(x, z), relief = 0, total = 0;
                for (int a = -16; a <= 16; a += 8)
                    for (int b = -16; b <= 16; b += 8) {
                        int y = view.sample(x + a, z + b);
                        if (view.fluid(x + a, z + b) >= y) relief = Integer.MAX_VALUE;
                        relief = Math.max(relief, Math.abs(ground - y));
                        total += y;
                    }
                if (relief > (mountain ? 32 : 6)) continue;
                // Keep the existing Poisson sequence independent of the new noise-only heights.
                if (mountain) random.nextInt(7);
                // Blend the original crest with its near shoulder. Wider relief sets the prominence.
                double base = Math.max(ground, (ground + total / 25.0) * .5);
                double rise = 44.0 * span / (span + 30.0);
                int target = mountain ? Math.min(view.maxY() - 40, (int) Math.round(base + rise)) : ground;
                plots.add(new Cluster(point.atY(target), ground, 19, mountain, relief,
                        Math.abs(target - ground) * 19 * 19 + relief * 100));
                active.add(point);
                accepted = true;
                break;
            }
            if (!accepted && index >= 0) active.remove(index);
        }
        return List.copyOf(plots);
    }

    static int median(TerrainView view, int x, int z, int radius) {
        int[] values = new int[(2 * radius + 1) * (2 * radius + 1)];
        int count = 0;
        for (int dz = -radius; dz <= radius; dz++)
            for (int dx = -radius; dx <= radius; dx++)
                if (dx * dx + dz * dz <= radius * radius) values[count++] = view.sample(x + dx, z + dz);
        Arrays.sort(values, 0, count);
        return values[count / 2];
    }

    static int shapeCost(TerrainView view, int x, int z, int y, int radius) {
        int amount = 0;
        for (int dz = -radius; dz <= radius; dz++)
            for (int dx = -radius; dx <= radius; dx++)
                if (dx * dx + dz * dz <= radius * radius) amount += Math.abs(y - view.sample(x + dx, z + dz));
        return amount;
    }

    private static boolean compatible(Cluster a, Cluster b) {
        return planarDistance(a.pos, b.pos) >= Math.max(MIN_GAP, 1.6 * (a.radius + b.radius));
    }

    private static double rank(Cluster peak, BlockPos root) {
        return peak.merit() - planarDistance(peak.pos, root) * .004;
    }

    private static double objective(TerrainView view, BlockPos root, int count, List<Cluster> set, Map<Pair, Double> estimates) {
        double result = 0;
        for (int i = 0; i < set.size(); i++) {
            result += rank(set.get(i), root);
            for (int j = 0; j < i; j++)
                result -= W_CONNECT * connection(view, set.get(i), set.get(j), estimates) / Math.max(1, count - 1);
        }
        return result;
    }

    private static double connection(TerrainView view, Cluster a, Cluster b, Map<Pair, Double> estimates) {
        return estimates.computeIfAbsent(a.pos.compareTo(b.pos) < 0 ? new Pair(a.pos, b.pos) : new Pair(b.pos, a.pos),
                pair -> planarDistance(pair.a, pair.b) + 1.35 * Math.abs(pair.a.getY() - pair.b.getY()));
    }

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
        PriorityQueue<Search> queue = new PriorityQueue<>(Comparator.comparingDouble(Search::priority).thenComparingInt(Search::index));
        costs[start] = 0;
        queue.add(new Search(start, 0, 0));
        while (!queue.isEmpty()) {
            Search at = queue.remove();
            if (at.cost != costs[at.index]) continue;
            if (at.index == end) {
                if (!trace) return new Coarse(List.of(), at.cost);
                ArrayList<BlockPos> path = new ArrayList<>();
                for (int j = end; ; j = parents[j]) {
                    int x = x0 + j % w, z = z0 + j / w;
                    path.add(new BlockPos(view.x(x), view.height(x, z), view.z(z)));
                    if (j == start) break;
                }
                return new Coarse(List.copyOf(path.reversed()), at.cost);
            }
            int x = at.index % w, z = at.index / w, y = view.height(x + x0, z + z0);
            for (int dz = -1; dz <= 1; dz++)
                for (int dx = -1; dx <= 1; dx++) {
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

    public record Cluster(BlockPos pos, int ground, int radius, boolean mountain, int relief, int shapeCost) {
        double merit() {
            return (this.mountain ? 1.25 : 1) - .025 * this.relief - this.shapeCost * .000008;
        }
    }

    public record Selection(List<Cluster> candidates, List<Cluster> peaks, Cluster main, int mainRadius,
                            long peakBudget, long facilityBudget, long roadBudget, double initialScore,
                            double objective, Map<Cluster, Double> connectionCost, boolean plains) {
    }

    record Pair(BlockPos a, BlockPos b) {
    }

    public record Coarse(List<BlockPos> points, double cost) {
    }

    private record Search(int index, double cost, double priority) {
    }
}
