package com.iafenvoy.mxt.sect.screen.atlas;

import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.screen.atlas.SectMapRoads.Point;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.LinkedList;
import java.util.List;

final class SectMapContours {
    private static final int SIZE = SectMapChart.ELEVATION_SIDE;
    private static final int INTERVAL = 16;

    static List<Line> trace(byte[] data) {
        if (data.length != SectMapChart.ELEVATION_BYTES) return List.of();
        ShortBuffer height = ByteBuffer.wrap(data).asShortBuffer();
        List<Line> result = new LinkedList<>();
        for (int z = 0; z < SIZE - 1; z++)
            for (int x = 0; x < SIZE - 1; x++) {
                int i = z * SIZE + x;
                int nw = height.get(i), ne = height.get(i + 1), se = height.get(i + SIZE + 1), sw = height.get(i + SIZE);
                int min = Math.min(Math.min(nw, ne), Math.min(se, sw));
                int max = Math.max(Math.max(nw, ne), Math.max(se, sw));
                for (int level = (Math.floorDiv(min, INTERVAL) + 1) * INTERVAL; level <= max; level += INTERVAL) {
                    // A tiny offset keeps vertices exactly on a contour from producing duplicate zero-length lines.
                    double sample = level - .01;
                    double u = x * 2 + .5, v = z * 2 + .5;
                    Point north = cross(nw, ne, sample, u, v, true);
                    Point east = cross(ne, se, sample, u + 2, v, false);
                    Point south = cross(sw, se, sample, u, v + 2, true);
                    Point west = cross(nw, sw, sample, u, v, false);
                    boolean index = level % (INTERVAL * 4) == 0;
                    if (north != null && east != null && south != null && west != null) {
                        boolean aroundNorthwest = (nw >= sample) != (nw + ne + se + sw >= sample * 4);
                        result.add(new Line(north, aroundNorthwest ? west : east, index));
                        result.add(new Line(south, aroundNorthwest ? east : west, index));
                    } else {
                        Point first = null;
                        for (Point point : new Point[]{north, east, south, west}) {
                            if (point == null) continue;
                            if (first == null) first = point;
                            else result.add(new Line(first, point, index));
                        }
                    }
                }
            }
        return List.copyOf(result);
    }

    private static Point cross(int from, int to, double height, double x, double z, boolean horizontal) {
        if ((from >= height) == (to >= height)) return null;
        double t = 2 * (height - from) / (to - from);
        return horizontal ? new Point(x + t, z) : new Point(x, z + t);
    }

    record Line(Point from, Point to, boolean index) {
    }
}
