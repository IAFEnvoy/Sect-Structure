package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;

import java.util.*;
import java.util.function.Predicate;

/**
 * Snap incident road ends together in XZ, keeping county entrances fixed.
 */
final class CountyRoadSnapping {
    static final int REACH = 32;

    static void snap(Map<BlockPos, Set<BlockPos>> neighbors, Set<BlockPos> fixed, Map<BlockPos, Long> ids,
                     Predicate<BlockPos> dry) {
        List<BlockPos> anchors = new ArrayList<>();
        ids.forEach((p, id) -> {
            if (!CountyRoads.isJunction(id)) anchors.add(p);
        });
        anchors.sort(BlockPos::compareTo);
        List<BlockPos> endpoints = neighbors.keySet().stream().filter(p -> p.getY() == 0
                        && (fixed.contains(p) || neighbors.get(p).size() >= 3)
                        && (!ids.containsKey(p) || CountyRoads.isJunction(ids.get(p))))
                .sorted(Comparator.<BlockPos>comparingInt(p -> neighbors.get(p).size()).reversed().thenComparing(BlockPos::compareTo))
                .toList();
        Map<BlockPos, BlockPos> replacements = new HashMap<>();
        for (BlockPos point : endpoints) {
            BlockPos nearest = null;
            double best = REACH * REACH;
            for (BlockPos anchor : anchors) {
                double distance = point.distSqr(anchor);
                if (distance > best || distance == best && nearest != null || !dryBetween(point, anchor, dry)) continue;
                nearest = anchor;
                best = distance;
            }
            if (nearest == null) anchors.add(point);
            else replacements.put(point, nearest);
        }
        if (replacements.isEmpty()) return;
        for (BlockPos point : endpoints) {
            BlockPos anchor = replacements.get(point);
            if (anchor == null) continue;
            Set<BlockPos> adjacent = neighbors.remove(point);
            Set<BlockPos> shared = neighbors.computeIfAbsent(anchor, _ -> new TreeSet<>());
            for (BlockPos next : adjacent) {
                neighbors.get(next).remove(point);
                if (next.equals(anchor)) continue;
                neighbors.get(next).add(anchor);
                shared.add(next);
            }
            fixed.remove(point);
            fixed.add(anchor);
        }
    }

    private static boolean dryBetween(BlockPos a, BlockPos b, Predicate<BlockPos> dry) {
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        int steps = Math.max(1, Math.max(Math.abs(dx), Math.abs(dz)));
        for (int i = 0; i <= steps; i++)
            if (!dry.test(a.offset((int) Math.round((double) dx * i / steps), 0, (int) Math.round((double) dz * i / steps))))
                return false;
        return true;
    }
}
