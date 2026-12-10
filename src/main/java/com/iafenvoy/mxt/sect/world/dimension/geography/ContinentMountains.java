package com.iafenvoy.mxt.sect.world.dimension.geography;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.smooth;

/**
 * The mainland spine and shorter ranges share their crest geometry with domain growth.
 */
final class ContinentMountains {
    private final double scale, cos, sin, phase;
    private final List<Range> ranges;

    ContinentMountains(CultivationRealmPlan.Continent land, Random random) {
        this.scale = land.size;
        this.cos = Math.cos(land.angle);
        this.sin = Math.sin(land.angle);
        this.phase = land.phase;
        List<Range> ranges = new ArrayList<>();
        int count = Math.clamp(1 + land.site.domainCount() / 6, 1, 7);
        for (int i = 0; i < count; i++) {
            double best = 0, cx = 0, cz = 0;
            // In reference-size coordinates, find distinct inland footholds on either side
            // of the primary spine. Inlets and fragmentation can limit the number that fit.
            for (int j = 0; j < 120; j++) {
                double x = random.nextDouble(-18000, 18000), z = random.nextDouble(-18000, 18000);
                double inland = land.coast(x * this.scale, z * this.scale) / this.scale;
                if (inland < 600) continue;
                double separation = Math.abs(this.spineSide(x, z));
                for (Range range : ranges)
                    separation = Math.min(separation, Math.hypot(x - range.x, z - range.z));
                double score = Math.min(separation, 7000) * smooth(inland / 2100);
                if (score > best) {
                    best = score;
                    cx = x;
                    cz = z;
                }
            }
            if (best < 1500) continue;
            double angle = land.angle + random.nextDouble(-1.15, 1.15);
            ranges.add(new Range(cx, cz, Math.cos(angle), Math.sin(angle), random.nextDouble(3000, 5600),
                    random.nextDouble(600, 1000), random.nextDouble(90, 125), random.nextDouble() * Math.TAU));
        }
        this.ranges = List.copyOf(ranges);
    }

    private double spineSide(double x, double z) {
        double u = x * this.cos + z * this.sin, v = z * this.cos - x * this.sin;
        return u - 1550 * Math.sin(v / 2700 + this.phase) - 400 * Math.sin(v / 810);
    }

    double height(double blockX, double blockZ) {
        double x = blockX / this.scale, z = blockZ / this.scale;
        double v = blockZ * this.cos - blockX * this.sin;
        double crest = 76 + 64 * smooth(Math.abs(Math.sin(v / 520 + this.phase)));
        double height = crest * smooth(1 - Math.abs(this.spineSide(x, z)) / 1160);
        for (Range range : this.ranges) height = Math.max(height, range.height(x, z));
        return height;
    }

    /**
     * Height of the crossed divide, in blocks. A low saddle is cheaper than a high crest.
     */
    double crossedCrest(int ax, int az, int bx, int bz) {
        double x = ax / this.scale, z = az / this.scale, xx = bx / this.scale, zz = bz / this.scale;
        double mx = (x + xx) * .5, mz = (z + zz) * .5;
        double height = 0;
        if ((this.spineSide(x, z) >= 0) != (this.spineSide(xx, zz) >= 0)) {
            double v = (mz * this.cos - mx * this.sin) * this.scale;
            height = 76 + 64 * smooth(Math.abs(Math.sin(v / 520 + this.phase)));
        }
        for (Range range : this.ranges) {
            double crest = range.height(mx, mz);
            if (crest > height && (range.side(x, z) >= 0) != (range.side(xx, zz) >= 0)) height = crest;
        }
        return height;
    }

    private record Range(double x, double z, double cos, double sin, double halfLength, double width,
                         double peak, double phase) {
        private double side(double x, double z) {
            double dx = x - this.x, dz = z - this.z;
            double along = (dx * this.cos + dz * this.sin) / this.halfLength;
            return dz * this.cos - dx * this.sin - this.bend(along);
        }

        private double bend(double along) {
            return this.width * (.7 * Math.sin(3.8 * along + this.phase) + .25 * Math.sin(8 * along - this.phase));
        }

        private double height(double x, double z) {
            double dx = x - this.x, dz = z - this.z;
            double along = (dx * this.cos + dz * this.sin) / this.halfLength;
            double across = dz * this.cos - dx * this.sin;
            if (Math.abs(along) >= 1 || Math.abs(across) >= 2 * this.width) return 0;
            double side = Math.abs(across - this.bend(along)) / this.width;
            if (side >= 1) return 0;
            double saddle = .64 + .36 * smooth(Math.abs(Math.sin(5 * along + this.phase)));
            return this.peak * saddle * smooth((1 - Math.abs(along)) / .38) * smooth(1 - side);
        }
    }
}
