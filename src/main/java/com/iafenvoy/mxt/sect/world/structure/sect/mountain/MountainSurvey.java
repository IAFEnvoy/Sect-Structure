package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.*;
import java.util.function.Predicate;

final class MountainSurvey {
    private static final int VALLEY_CELL = 8;
    private final SectTerrain.Ground ground;
    private final Map<Long, Site> sites = new HashMap<>();

    MountainSurvey(SectTerrain.Ground ground) {
        this.ground = ground;
    }

    record Site(int relief, int shoulder, int slope) {
        boolean highland() {
            return this.relief >= 5 || this.shoulder >= 4;
        }

        double buildingScore() {
            return Math.clamp(this.relief, -6, 12) * .35 + Math.min(this.shoulder, 16) * .15 - .55 * this.slope;
        }
    }

    record Valley(BlockPos center, int area, boolean riverside, double score) {
        boolean market() {
            return this.area >= 4 * 256;
        }
    }

    List<Valley> valleys(BlockPos preferred, int radius, Predicate<BlockPos> dry, Predicate<BlockPos> freshwater) {
        int r = Math.ceilDiv(radius, VALLEY_CELL), size = 2 * r + 1;
        BlockPos[] cells = new BlockPos[size * size];
        for (int z = -r; z <= r; z++) {
            for (int x = -r; x <= r; x++) {
                if (x * x + z * z > r * r) continue;
                BlockPos p = preferred.offset(x * VALLEY_CELL, 0, z * VALLEY_CELL);
                int y = this.ground.at(p.getX(), p.getZ());
                Site site = this.at(p);
                if (site.slope() <= 6 && site.relief() <= -2 && dry.test(p))
                    cells[(z + r) * size + x + r] = p.atY(y);
            }
        }
        ArrayList<Valley> valleys = new ArrayList<>();
        int[] queue = new int[cells.length];
        boolean[] queued = new boolean[cells.length];
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == null || queued[i]) continue;
            ArrayList<BlockPos> members = new ArrayList<>();
            int head = 0, tail = 1;
            queue[0] = i;
            queued[i] = true;
            while (head < tail) {
                int index = queue[head++];
                BlockPos point = cells[index];
                members.add(point);
                if (index % size > 0) tail = enqueue(cells, queued, queue, tail, index - 1, point);
                if (index % size < size - 1) tail = enqueue(cells, queued, queue, tail, index + 1, point);
                if (index >= size) tail = enqueue(cells, queued, queue, tail, index - size, point);
                if (index < cells.length - size) tail = enqueue(cells, queued, queue, tail, index + size, point);
            }
            if (members.size() < 6) continue;
            double x = members.stream().mapToInt(BlockPos::getX).average().orElseThrow();
            double z = members.stream().mapToInt(BlockPos::getZ).average().orElseThrow();
            BlockPos center = members.stream().min(Comparator.comparingDouble(p ->
                    Math.hypot(x - p.getX(), z - p.getZ()) + 2 * this.at(p).slope())).orElseThrow();
            boolean riverside = false;
            for (int bearing = 0; bearing < 8 && !riverside; bearing++) {
                double angle = bearing * Math.TAU / 8;
                for (int distance : new int[]{8, 16, 24, 32, 40, 48}) {
                    if (freshwater.test(center.offset((int) Math.round(distance * Math.cos(angle)), 0,
                            (int) Math.round(distance * Math.sin(angle))))) {
                        riverside = true;
                        break;
                    }
                }
            }
            double score = Math.hypot(center.getX() - preferred.getX(), center.getZ() - preferred.getZ())
                    + 3 * this.at(center).slope() - Math.min(30, members.size());
            valleys.add(new Valley(center, members.size() * VALLEY_CELL * VALLEY_CELL, riverside, score));
        }
        valleys.sort(Comparator.comparingDouble(Valley::score));
        return valleys;
    }

    static BlockPos saddle(BlockPos preferred, BlockPos lower, BlockPos upper, SectTerrain.Ground ground,
                           Predicate<BlockPos> dry) {
        double bearing = Math.atan2(upper.getZ() - lower.getZ(), upper.getX() - lower.getX());
        int dx = (int) Math.round(9 * Math.cos(bearing)), dz = (int) Math.round(9 * Math.sin(bearing));
        BlockPos best = preferred;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int u = -2; u <= 2; u++) {
            for (int v = -3; v <= 3; v++) {
                int x = preferred.getX() + dx * u - dz * v, z = preferred.getZ() + dz * u + dx * v;
                int y = ground.at(x, z);
                BlockPos trial = new BlockPos(x, y, z);
                if (y < lower.getY() - 5 || y > upper.getY() - 8 || !dry.test(trial)) continue;
                int along = Math.max(Math.abs(y - ground.at(x + dx, z + dz)), Math.abs(y - ground.at(x - dx, z - dz)));
                int cross = Math.min(ground.at(x - dz, z + dx), ground.at(x + dz, z - dx)) - y;
                int pass = Math.max(0, cross);
                double score = 2 * along - Math.min(12, pass) + .18 * Math.hypot(x - preferred.getX(), z - preferred.getZ());
                if (score < bestCost) {
                    best = trial;
                    bestCost = score;
                }
            }
        }
        return best;
    }

    private static int enqueue(BlockPos[] cells, boolean[] queued, int[] queue, int tail, int index, BlockPos from) {
        if (!queued[index] && cells[index] != null && Math.abs(cells[index].getY() - from.getY()) <= 3) {
            queued[index] = true;
            queue[tail++] = index;
        }
        return tail;
    }

    Site at(BlockPos center) {
        int x = center.getX(), z = center.getZ();
        return this.sites.computeIfAbsent(ChunkPos.pack(x, z), ignored -> this.sample(x, z));
    }

    private Site sample(int x, int z) {
        int groundY = this.ground.at(x, z);
        int sum = 0, shoulder = 0, low = groundY, high = groundY;
        for (int direction = 0; direction < 8; direction++) {
            double angle = direction * Math.TAU / 8;
            int near = this.ground.at(x + (int) Math.round(10 * Math.cos(angle)), z + (int) Math.round(10 * Math.sin(angle)));
            int far = this.ground.at(x + (int) Math.round(42 * Math.cos(angle)), z + (int) Math.round(42 * Math.sin(angle)));
            sum += far;
            shoulder = Math.max(shoulder, groundY - far);
            low = Math.min(low, near);
            high = Math.max(high, near);
        }
        return new Site(groundY - Math.floorDiv(sum, 8), shoulder, high - low);
    }
}
