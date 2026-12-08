package com.iafenvoy.mxt.sect.atlas.model;

import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class AtlasVillageRoads {
    private static final int APPROACH_REACH = 40;

    private AtlasVillageRoads() {
    }

    private record End(int x, int z, int dx, int dz) {
        long key() {
            return ChunkPos.pack(this.x, this.z);
        }

        boolean faces(int x, int z) {
            return this.dx * (double) x + this.dz * (double) z > .25 * Math.hypot(this.dx, this.dz) * Math.hypot(x, z);
        }
    }

    static List<AtlasRoadSegment> connect(List<AtlasRoadSegment> trace, Collection<AtlasFootprint> villages) {
        if (trace.size() < 2 || villages.isEmpty()) return trace;
        Map<Long, End> open = new LinkedHashMap<>();
        Set<Long> paired = new HashSet<>();
        for (AtlasRoadSegment segment : trace) {
            int dx = segment.toX() - segment.fromX(), dz = segment.toZ() - segment.fromZ();
            if (dx == 0 && dz == 0) continue;
            if (segment.ferry()) {
                paired.add(ChunkPos.pack(segment.fromX(), segment.fromZ()));
                paired.add(ChunkPos.pack(segment.toX(), segment.toZ()));
                continue;
            }
            add(open, paired, new End(segment.fromX(), segment.fromZ(), -dx, -dz));
            add(open, paired, new End(segment.toX(), segment.toZ(), dx, dz));
        }
        open.keySet().removeAll(paired);
        if (open.size() < 2) return trace;
        ArrayList<AtlasRoadSegment> display = new ArrayList<>(trace);
        for (AtlasFootprint village : villages) {
            List<End> nearby = open.values().stream().filter(end -> nearVillage(end, village)).toList();
            End first = null, last = null;
            double closest = Double.POSITIVE_INFINITY;
            for (int i = 0; i < nearby.size(); i++) {
                End a = nearby.get(i);
                for (int j = i + 1; j < nearby.size(); j++) {
                    End b = nearby.get(j);
                    int dx = b.x() - a.x(), dz = b.z() - a.z();
                    double distance = Math.hypot(dx, dz);
                    if (distance >= closest || !a.faces(dx, dz) || !b.faces(-dx, -dz) || !crossesVillage(a, dx, dz, village, distance))
                        continue;
                    closest = distance;
                    first = a;
                    last = b;
                }
            }
            if (first == null) continue;
            display.add(new AtlasRoadSegment(first.x(), first.z(), last.x(), last.z()));
            open.remove(first.key());
            open.remove(last.key());
        }
        return List.copyOf(display);
    }

    private static void add(Map<Long, End> open, Set<Long> paired, End end) {
        if (open.putIfAbsent(end.key(), end) != null) paired.add(end.key());
    }

    private static boolean nearVillage(End end, AtlasFootprint village) {
        return end.x() >= village.minX() - APPROACH_REACH && end.x() <= village.maxX() + APPROACH_REACH
                && end.z() >= village.minZ() - APPROACH_REACH && end.z() <= village.maxZ() + APPROACH_REACH;
    }

    private static boolean crossesVillage(End from, int dx, int dz, AtlasFootprint village, double distance) {
        int left = village.minX() + 3, right = village.maxX() - 3;
        int top = village.minZ() + 3, bottom = village.maxZ() - 3;
        if (dx == 0 && (from.x() < left || from.x() > right) || dz == 0 && (from.z() < top || from.z() > bottom)) return false;
        double xNear = dx == 0 ? 0 : ((dx > 0 ? left : right) - from.x()) / (double) dx;
        double xFar = dx == 0 ? 1 : ((dx > 0 ? right : left) - from.x()) / (double) dx;
        double zNear = dz == 0 ? 0 : ((dz > 0 ? top : bottom) - from.z()) / (double) dz;
        double zFar = dz == 0 ? 1 : ((dz > 0 ? bottom : top) - from.z()) / (double) dz;
        double entry = Math.max(xNear, zNear), exit = Math.min(xFar, zFar);
        return entry > 0 && exit < 1 && (exit - entry) * distance >= 8;
    }
}
