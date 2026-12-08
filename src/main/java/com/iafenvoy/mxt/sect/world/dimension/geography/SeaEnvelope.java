package com.iafenvoy.mxt.sect.world.dimension.geography;

import java.util.List;

/**
 * A padded perimeter around the mainland and its islands, including the bays between them.
 */
final class SeaEnvelope {
    private static final int DIRECTIONS = 128;
    private static final double STEP = Math.TAU / DIRECTIONS;
    private final double[] radii = new double[DIRECTIONS];
    private final double innerRadius;

    SeaEnvelope(MainlandShape mainland, List<CultivationRealmPlan.Island> islands,
                double padding, double islandShelfWidth, int reach) {
        double[] x = new double[DIRECTIONS], z = new double[DIRECTIONS];
        double[] shore = new double[DIRECTIONS], support = new double[DIRECTIONS];
        for (int i = 0; i < DIRECTIONS; i++) {
            x[i] = Math.cos(i * STEP);
            z[i] = Math.sin(i * STEP);
            shore[i] = mainland.outerShore(x[i], z[i]);
        }
        // Each supporting line lies beyond every sampled shore and every island shelf.
        for (int i = 0; i < DIRECTIONS; i++) {
            double extent = 0;
            for (int j = 0; j < DIRECTIONS; j++)
                extent = Math.max(extent, shore[j] * (x[i] * x[j] + z[i] * z[j]));
            for (CultivationRealmPlan.Island island : islands)
                extent = Math.max(extent, island.x() * x[i] + island.z() * z[i] + island.radius() + islandShelfWidth);
            support[i] = extent + padding;
        }
        double nearest = reach;
        for (int i = 0; i < DIRECTIONS; i++) {
            double radius = reach - 16;
            for (int j = 0; j < DIRECTIONS; j++) {
                double projection = x[i] * x[j] + z[i] * z[j];
                if (projection > 0) radius = Math.min(radius, support[j] / projection);
            }
            this.radii[i] = radius;
            nearest = Math.min(nearest, radius);
        }
        this.innerRadius = nearest;
    }

    double distance(int x, int z, double radius) {
        double direction = Math.atan2(z, x) / STEP;
        int start = (int) Math.floor(direction);
        double a = this.radii[Math.floorMod(start, DIRECTIONS)];
        double b = this.radii[Math.floorMod(start + 1, DIRECTIONS)];
        return radius - (a + (b - a) * (direction - start));
    }

    boolean outside(int x, int z) {
        double radius = Math.hypot(x, z);
        return radius >= this.innerRadius && this.distance(x, z, radius) >= 0;
    }
}
