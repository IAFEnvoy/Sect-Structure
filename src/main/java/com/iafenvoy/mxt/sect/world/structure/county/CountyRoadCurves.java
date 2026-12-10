package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

final class CountyRoadCurves {
    private static final double MAX_TURN_COS = Math.cos(Math.toRadians(67.5));

    private CountyRoadCurves() {
    }

    static double distance(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    static double length(List<BlockPos> path) {
        double length = 0;
        for (int i = 1; i < path.size(); i++) length += distance(path.get(i - 1), path.get(i));
        return length;
    }

    static boolean reasonable(List<BlockPos> path) {
        if (path.size() < 2) return false;
        // The configured range filters county centers. Gates and terrain detours need their own length budget.
        return length(path) <= 1.45 * distance(path.getFirst(), path.getLast()) + 128;
    }

    static boolean gentle(List<BlockPos> path) {
        for (int i = 1; i + 1 < path.size(); i++) {
            BlockPos a = path.get(i - 1), b = path.get(i), c = path.get(i + 1);
            if (turnCos(a, b, c) < MAX_TURN_COS) return false;
        }
        return true;
    }

    static List<BlockPos> openCorners(List<BlockPos> path) {
        if (path.size() < 3) return path;
        List<BlockPos> result = new ArrayList<>();
        result.add(path.getFirst());
        for (int i = 1; i + 1 < path.size(); i++) {
            BlockPos a = path.get(i - 1), b = path.get(i), c = path.get(i + 1);
            if (turnCos(a, b, c) >= MAX_TURN_COS) {
                append(result, b);
                continue;
            }
            double reach = Math.min(24, Math.min(distance(a, b), distance(b, c)) * .4);
            if (reach < 2) return List.of();
            append(result, toward(b, a, reach));
            append(result, toward(b, c, reach));
        }
        append(result, path.getLast());
        return gentle(result) ? result : List.of();
    }

    private static double turnCos(BlockPos a, BlockPos b, BlockPos c) {
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        double ex = c.getX() - b.getX(), ez = c.getZ() - b.getZ();
        double length = Math.hypot(dx, dz) * Math.hypot(ex, ez);
        return length == 0 ? -1 : (dx * ex + dz * ez) / length;
    }

    private static BlockPos toward(BlockPos from, BlockPos to, double reach) {
        double t = reach / distance(from, to);
        return from.offset((int) Math.round(t * (to.getX() - from.getX())), -from.getY(), (int) Math.round(t * (to.getZ() - from.getZ())));
    }

    static List<BlockPos> round(List<BlockPos> path) {
        return round(path, 16);
    }

    static List<BlockPos> round(List<BlockPos> path, int maxRadius) {
        if (path.size() < 3) return path;
        List<BlockPos> rounded = new ArrayList<>();
        rounded.add(path.getFirst());
        for (int i = 1; i < path.size() - 1; i++) {
            BlockPos a = path.get(i - 1), b = path.get(i), c = path.get(i + 1);
            double before = distance(a, b), after = distance(b, c);
            double radius = Math.min(maxRadius, Math.min(before, after) * .36);
            double dot = (b.getX() - a.getX()) * (c.getX() - b.getX()) + (b.getZ() - a.getZ()) * (c.getZ() - b.getZ());
            if (radius < 2 || dot > .975 * before * after) {
                append(rounded, b);
                continue;
            }
            double startX = b.getX() + (a.getX() - b.getX()) * radius / before;
            double startZ = b.getZ() + (a.getZ() - b.getZ()) * radius / before;
            double endX = b.getX() + (c.getX() - b.getX()) * radius / after;
            double endZ = b.getZ() + (c.getZ() - b.getZ()) * radius / after;
            int steps = Math.clamp((int) Math.ceil(radius / 2), 2, 7);
            for (int step = 0; step <= steps; step++) {
                double t = (double) step / steps, u = 1 - t;
                append(rounded, new BlockPos((int) Math.round(u * u * startX + 2 * u * t * b.getX() + t * t * endX), 0, (int) Math.round(u * u * startZ + 2 * u * t * b.getZ() + t * t * endZ)));
            }
        }
        append(rounded, path.getLast());
        return rounded;
    }

    private static void append(List<BlockPos> path, BlockPos next) {
        if (!path.getLast().atY(0).equals(next.atY(0))) path.add(next);
    }
}
