package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.base.Suppliers;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.Random;
import java.util.function.Supplier;

/**
 * Overlapping land masses, sea inlets and four octaves of shoreline displacement. Distances are in
 * blocks.
 */
final class MainlandShape {
    private record Ellipse(double x, double z, double a, double b, double cos, double sin) {
        Ellipse(double x, double z, double a, double b, double angle) {
            this(x, z, a, b, Math.cos(angle), Math.sin(angle));
        }

        double distance(double x, double z) {
            double dx = x - this.x, dz = z - this.z;
            double u = (dx * this.cos + dz * this.sin) / this.a, v = (dz * this.cos - dx * this.sin) / this.b;
            return (1 - Math.sqrt(u * u + v * v)) * Math.min(this.a, this.b);
        }
    }

    private final Ellipse[] masses, inlets;
    private final SimplexNoise[] octaves = new SimplexNoise[4];
    private final double scale;
    private final int bound;
    private final Supplier<InlandLakes> lakes;

    MainlandShape(Random random, double size) {
        this.scale = 12500 * size;
        this.bound = (int) Math.ceil(1.85 * this.scale);
        double angle = random.nextDouble() * Math.TAU;
        this.masses = new Ellipse[random.nextInt(3, 6)];
        this.masses[0] =
                new Ellipse(0, 0, random.nextDouble(.88, 1.13), random.nextDouble(.48, .72), angle);
        for (int i = 1; i < this.masses.length; i++) {
            Ellipse parent = this.masses[random.nextInt(i)];
            double direction = random.nextDouble() * Math.TAU, length = random.nextDouble(.50, .80);
            double x = parent.x + .70 * length * Math.cos(direction),
                    z = parent.z + .70 * length * Math.sin(direction);
            double divisor = Math.max(1, Math.hypot(x, z) / .94);
            this.masses[i] =
                    new Ellipse(
                            x / divisor,
                            z / divisor,
                            length,
                            random.nextDouble(.32, .54),
                            direction);
        }
        int bays = random.nextInt(1, 4);
        this.inlets = new Ellipse[bays + (random.nextBoolean() ? 1 : 0)];
        for (int i = 0; i < bays; i++) {
            double direction = angle + random.nextDouble() * Math.TAU;
            this.inlets[i] =
                    new Ellipse(
                            1.14 * Math.cos(direction),
                            1.14 * Math.sin(direction),
                            random.nextDouble(.68, .98),
                            random.nextDouble(.12, .26),
                            direction + random.nextDouble(-.31, .31));
        }
        if (this.inlets.length > bays) {
            this.inlets[bays] =
                    new Ellipse(.36 * Math.cos(angle), .36 * Math.sin(angle), .17, .09, angle + .7);
        }
        XoroshiroRandomSource source = new XoroshiroRandomSource(random.nextLong());
        for (int i = 0; i < this.octaves.length; i++) this.octaves[i] = new SimplexNoise(source);
        this.lakes = Suppliers.memoize(() -> new InlandLakes(this, -this.bound, this.bound, -this.bound, this.bound));
    }

    boolean isLake(int x, int z) {
        return this.withinLakeBounds(x, z) && this.lakes.get().isLake(this, x, z);
    }

    boolean nearLake(int x, int z) {
        return this.withinLakeBounds(x, z) && this.lakes.get().nearLake(x, z);
    }

    private boolean withinLakeBounds(int x, int z) {
        return Math.abs(x) <= this.bound && Math.abs(z) <= this.bound;
    }

    // Each ellipse is 1-Lipschitz. Smooth maximum has convex gradient weights.
    // For vanilla 2D simplex the three corners each contribute at most 70 * sqrt(2) / 16 to the
    // gradient.
    double errorWithin(double radius) {
        double error = radius, amplitude = .145 * this.scale, frequency = 1.47 / this.scale;
        for (int i = 0; i < this.octaves.length; i++) {
            error += amplitude * Math.min(2.1, 19 * frequency * radius);
            amplitude *= .48;
            frequency *= 2.05;
        }
        return error;
    }

    private static double join(double a, double b, double k) {
        double h = Math.max(0, k - Math.abs(a - b));
        return Math.max(a, b) + h * h / (4 * k);
    }

    double coast(double x, double z) {
        double u = x / this.scale, v = z / this.scale;
        double land = this.masses[0].distance(u, v);
        for (int i = 1; i < this.masses.length; i++) land = join(land, this.masses[i].distance(u, v), .14);
        double inlet = -4;
        for (Ellipse cut : this.inlets) inlet = Math.max(inlet, cut.distance(u, v));
        double noise = 0, amplitude = .145, frequency = 1.47;
        for (SimplexNoise octave : this.octaves) {
            noise +=
                    amplitude
                            * octave.getValue(octave.xo + u * frequency, octave.yo + v * frequency);
            amplitude *= .48;
            frequency *= 2.05;
        }
        double distance = -join(-land - noise, inlet - .38 * noise, .045);
        double radial = Math.sqrt(u * u + v * v);
        // Keep a dry interior and an open sea margin inside the continent's reserved envelope.
        return this.scale * Math.clamp(distance, .12 - radial, 1.84 - radial);
    }

    boolean openWater(double x, double z, double half) {
        double d = this.coast(x, z);
        if (d < -this.errorWithin(half * Math.sqrt(2))) return true;
        if (d >= 0 || half <= 32) return false;
        double h = half * .5;
        return this.openWater(x - h, z - h, h)
                && this.openWater(x + h, z - h, h)
                && this.openWater(x - h, z + h, h)
                && this.openWater(x + h, z + h, h);
    }

    double outerShore(double dx, double dz) {
        double sea = this.bound;
        for (double radius = sea - 256; ; radius = Math.max(0, radius - 256)) {
            if (this.coast(radius * dx, radius * dz) >= 0) {
                double land = radius;
                for (int i = 0; i < 9; i++) {
                    double mid = (land + sea) * .5;
                    if (this.coast(mid * dx, mid * dz) >= 0) land = mid;
                    else sea = mid;
                }
                return (land + sea) * .5;
            }
            sea = radius;
        }
    }
}
